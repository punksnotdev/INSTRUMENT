// I8THarmony: rule-based counterpoint, voice leading and harmonization.
//
// Pure language (no server). Pitches are semitones relative to C at the instrument's
// octave (the same values `.note` uses: 0 = C, 2 = D, 14 = D one octave up).
//
// Engine entry points (class methods), each returning an I8THarmonyResult
// (or an I8THarmonyLive in mode: \live):
//
//   I8THarmony.counterpoint(melody, voices, ...)   counterpoint against a melody (cantus firmus);
//                                                   melody nil = generate a cantus first
//   I8THarmony.voicelead([C(0,\m), C(5,\m), ...])  voice-lead a chord progression
//   I8THarmony.harmonize(melody, voices, ...)      choose chords for a melody and voice-lead them
//   I8THarmony.cantus(length, scale)               generate a Fux-style cantus firmus
//   I8THarmony.check(voices, ...)                  list rule violations of any set of voices
//
// Live-coding front end: Sequenceable:counterpoint / voicelead / harmonize / harmony
// (see extSequenceableHarmony.sc).
//
// Search (R14, beam search): candidate verticals per step are filtered by the hard single-step
// rules and, when a step has more than the planned cap K, pruned to the K cheapest by their
// single-step cost (ties: the earlier candidate).
// A backward pass marks which verticals can still reach the end without breaking a hard two-step
// rule, then a beam of beamWidth partial paths moves forward step by step (selection perturbed by
// seeded Gumbel noise, so seeds still vary the result); the cheapest complete path is kept. Every
// hard rule is a one- or two-step rule, so when no step is pruned (all strict requests measured so
// far) a strict solution is always found if one exists. If none exists, hard rules are relaxed
// into heavy penalties tier by tier (with a warning) and the best attempt is returned.
// Rules (PLAN-i8t-harmony-fast-2026-11-27 §5.1.1): the build and the search evaluate the single-step,
// two-step and history rules through I8THarmonyRules, compiled once per relaxation level from
// ctx[\modes] and equal to prUnary / prPair / prHist on every input. Those stay the reference: the
// rule report (prCheckPath), check and the live mode's choice use them.
// Build and step classes (same plan, §5.1.2-3): a vertical is built voice by voice, bass first, and a
// partial vertical that already breaks the hard crossing or hard dissonance rule is not completed, so
// the candidate lists are the ones judging every raw vertical gives, in the same order, without the
// 16,384-tuple limit of allTuples. Steps with the same voice options and the same place in the phrase
// (first, penultimate, last or inside) are one step class: built once, sharing one candidate list,
// and transitions between the same two classes share their pair results. The work budget is charged
// as before (every raw vertical of every step, every pair each transition asks for), so plans and
// refusals are unchanged; ctx[\evals] counts the rule evaluations actually made.
// Bounds (R14 / R34; plan PLAN-i8t-harmony-bounded-2026-11-21 §3.1):
//   - refusal (plan §3.2): the voice options of every step are listed first, and from their sizes
//     alone (n[t] = raw verticals at step t, U = sum of n[t]) a request is refused before anything
//     is built when (1) some n[t] > maxTuples, (2) U > maxBuild, or (3) (steps - 1) *
//     (minCandidates^2 + beamWidth * minCandidates) > maxWork. maxBuild, like maxWork, is a budget
//     for the whole request: a relaxation level is checked against what the earlier ones left.
//     A refusal warns (naming the rule and the numbers) and returns nil, in phrase and live mode;
//     it never throws. I8THarmony.plan(kind, args) gives the sizes and the verdict without building;
//   - planned work limit, so the same seed gives the same result under any load. Candidate
//     building drops the soft range / scale extensions of a step whose raw verticals exceed
//     softShare / steps (prReducedOptions). Before the search starts, prPlan picks the cap K
//     (minCandidates..maxCandidates) from the candidate counts C[t] alone, the largest K with
//       bound(K) = sum_t min(C[t],K) * min(C[t+1],K)  +  beamWidth * sum_{t>=1} min(C[t],K)
//     inside what is left of maxWork. bound(K) is the most pair-rule plus history-rule
//     evaluations the search can make (the beam only asks for pairs inside the pruned sets), so
//     the search runs with that K and the full beam to the end: nothing narrows mid-search and
//     nothing in build, plan or search reads the clock. maxWork is a budget for the whole request:
//     a relaxation level plans with what the earlier levels left, and a level that cannot fit even
//     minCandidates is refused. If pruning left no path that keeps the hard rules, the search is
//     re-planned once with up to twice the cap (inside the budget) before relaxing.
//     The counts are kept per kind in ctx[\units] (unary, pair, hist) and the plan in ctx[\plan];
//   - the search as a job that pauses (plan §3.4, I8THarmonyJob): the solve runs in the job's
//     Routine and ticks once per unit; the job reads the clock and yields between slices. run uses
//     the blocking driver (every slice at once), so results and timing behave as a direct call.
//     Nothing in build, plan or search reads the clock. Selection without long sorts: the build
//     keeps the 2 * maxCandidates + 1 cheapest per step (a bounded queue; the plan and its doubling
//     guard use at most 2 * maxCandidates), and the beam keeps its beamWidth best expansions as they come;
//   - wall-clock safety net only: timeBudget seconds from the first slice of the solve (candidate
//     building included), held and checked by the job (pastDeadline) between beam steps, so
//     building and the backward pass are not cut short (both are bounded by the planned limit).
//     ASSUMED (FB Q1 open): it behaves as on w2-parser, but fires at 30 s instead of 5 s
//     (safetyNetSeconds; plan §6, the minimal safe version). When it fires the beam narrows to one
//     path and the best result so far is returned with a warning (ctx[\searchNarrowed] = \time);
//     only then does the result depend on the host. It covers the whole solve, relaxation levels
//     included: a level that starts after it runs narrowed from its first step.
//     Phrase mode only: mode \live does no search (it picks each vertical as it plays), so
//     timeBudget, the plan and the prune cap never apply there; its candidate
//     building still goes through prReducedOptions (softShare) and the refusal.

I8THarmony {

	classvar <ruleInfo, <tiers, <kindDefaults, <progressionCosts, <fuxModes;
	classvar <histories, <>historySize = 20, <>post = true;
	classvar <>demotedWeight = 20, <>samples = 16; // samples: unused since R14 (kept for old code that sets it)
	classvar <>beamWidth = 24, <>maxTuples = 50000; // R14 defaults
	// the wall-clock safety net, in seconds. ASSUMED (FB Q1 open): the plan's minimal safe version
	// (PLAN-i8t-harmony-bounded-2026-11-21 §6), 30 s so that it cannot fire before the planned work
	// limit on the loads measured: a 5 s net changed results under load (measured by i8t-review
	// 2026-11-22, 15 busy loops on sclang's core: 12 of 24 requests, fux 4 voices strictness 0 seed 0
	// cost 27.5 -> 54.5; with the net off all 24 equalled idle at 5.4-10.6 s per request).
	classvar <safetyNetSeconds = 30, <>timeBudget;
	// planned work limit (see the header). ASSUMED (FB Q3 open): the plan's option A, maxCandidates 64,
	// maxWork 200000 pair + history evaluations per request. Basis (quoted, plan §4): K <= 64 matched the
	// uncapped quality inside seed noise for 60% of the work.
	classvar <>maxCandidates = 64, <>minCandidates = 8, <>maxWork = 200000;
	// raw verticals per request above which prReducedOptions drops soft extensions (divided by the steps).
	// Its own constant so that changing maxWork never changes which candidates exist (= maxWork / 4 before).
	classvar <>softShare = 50000;
	// raw verticals per request (all relaxation levels), checked from the option sizes before anything
	// is built (refusal rule 2, plan §3.2). ASSUMED (FB Q3 open): the plan's 120000.
	classvar <>maxBuild = 120000;
	classvar idCounter = 0;

	*initClass {

		histories = IdentityDictionary.new;
		timeBudget = safetyNetSeconds;

		ruleInfo = (
			// single-step (vertical) rules
			dissonance: "only consonances against the bass (unison, 3rds, 5th, 6ths, octave); upper voices may also form 4ths and the tritone of a 6/3",
			crossing: "voices keep their order (no voice crossing)",
			range: "each voice stays inside its range",
			diatonic: "notes belong to the scale (the raised leading tone is allowed at the cadence when ficta is on)",
			startPerfect: "start on a perfect consonance (cantus: start on the tonic)",
			finalPerfect: "end on a perfect consonance with the bass on the final (harmonize: tonic chord in root position)",
			chordTones: "voice-leading/harmonizing: every note belongs to the chord",
			completeChord: "voice-leading/harmonizing: root, third and any 7th are present (the 5th may be left out)",
			doubling: "never double a chord 7th, an added note or the leading tone",
			inversion: "voice-leading: an explicit C() inversion fixes the bass",
			unison: "avoid unisons inside the phrase",
			spacing: "adjacent upper voices within an octave, bass to tenor within a 12th",
			perfectInterior: "prefer imperfect consonances (3rds, 6ths) inside the phrase",
			omitFifth: "prefer complete chords (leaving out the 5th costs a little)",
			doubledThird: "avoid doubling the third",
			rootPosition: "when the inversion is free, prefer root position (6/4 costs most)",
			startTonic: "harmonize: start on the tonic chord",
			// two-step rules
			parallelFifths: "no parallel (or contrary) fifths",
			parallelOctaves: "no parallel (or contrary) octaves or unisons",
			hiddenPerfects: "no similar motion into a perfect interval (2 voices: always; more voices: outer voices with a leap in the upper one)",
			badLeaps: "no tritone, 7th, major 6th, descending minor 6th, augmented 2nd or leap beyond an octave",
			voiceOverlap: "a voice never moves past the previous note of its neighbour",
			cadence: "a voice rises by step (semitone with ficta) into the final; cantus: 2-1 ending; harmonize: V, vii or IV before the last chord",
			ficta: "at the cadence the step below the final is raised (musica ficta) and the leading tone resolves up",
			stepwise: "prefer steps; bigger leaps cost more",
			contraryMotion: "prefer contrary or oblique motion against the melody (outer voices when there is none)",
			repeatedNotes: "avoid repeating a note",
			progression: "harmonize: prefer strong chord progressions (I-IV, ii-V, V-I...)",
			// longer-range rules (always soft)
			leapRecovery: "after a leap of a 4th or more, move by step the other way; no two leaps the same way",
			parallelThirds: "no more than 3 parallel 3rds/6ths in a row",
			climax: "a single highest note per voice (a generated cantus also reaches at least a 4th above the final)",
			oscillation: "avoid going back to the note of two steps before (a-b-a)"
		);

		// strictness / relaxation tiers (index 0 is relaxed last)
		tiers = [
			[\dissonance, \crossing, \range, \diatonic, \parallelFifths, \parallelOctaves, \chordTones, \completeChord, \inversion, \repeatedNotes],
			[\badLeaps, \startPerfect, \finalPerfect, \cadence],
			[\hiddenPerfects, \voiceOverlap, \ficta, \doubling]
		];

		kindDefaults = (
			counterpoint: (
				dissonance: \hard, crossing: \hard, range: \hard, diatonic: \hard,
				parallelFifths: \hard, parallelOctaves: \hard, hiddenPerfects: \hard,
				badLeaps: \hard, voiceOverlap: \hard,
				startPerfect: \hard, finalPerfect: \hard, cadence: \hard, ficta: \hard,
				stepwise: 1, contraryMotion: 1, leapRecovery: 2, parallelThirds: 2,
				repeatedNotes: 2, climax: 2, unison: 3, perfectInterior: 0.5, spacing: 2, oscillation: 1
			),
			voicelead: (
				chordTones: \hard, completeChord: \hard, doubling: \hard, inversion: \hard,
				crossing: \hard, range: \hard,
				parallelFifths: \hard, parallelOctaves: \hard, hiddenPerfects: \hard,
				badLeaps: \hard, voiceOverlap: \hard,
				omitFifth: 1, doubledThird: 1, rootPosition: 1,
				stepwise: 1, contraryMotion: 0.5, leapRecovery: 1, spacing: 2
			),
			harmonize: (
				chordTones: \hard, completeChord: \hard, doubling: \hard,
				crossing: \hard, range: \hard, diatonic: \hard,
				parallelFifths: \hard, parallelOctaves: \hard, hiddenPerfects: \hard,
				badLeaps: \hard, voiceOverlap: \hard,
				finalPerfect: \hard, cadence: \hard,
				omitFifth: 1, doubledThird: 1, rootPosition: 1, startTonic: 3, progression: 1,
				stepwise: 1, contraryMotion: 0.5, leapRecovery: 1, spacing: 2
			),
			cantus: (
				diatonic: \hard, range: \hard, badLeaps: \hard, repeatedNotes: \hard,
				startPerfect: \hard, finalPerfect: \hard, cadence: \hard,
				stepwise: 1, leapRecovery: 2, climax: 3, oscillation: 3
			)
		);

		// harmonize: cost of moving from scale-degree triad (row) to triad (column); 0 = I ... 6 = vii
		progressionCosts = [
			[2,   0,   1,   0,   0,   0,   1  ], // I
			[2,   2,   2,   1,   0,   1,   0  ], // ii
			[2,   1,   2,   0,   1,   0,   2  ], // iii
			[0,   0,   2,   2,   0,   1,   1  ], // IV
			[0,   2,   1.5, 2.5, 2,   0,   1  ], // V
			[1.5, 0,   1,   0,   1,   2,   1  ], // vi
			[0,   2,   1,   2,   1.5, 1.5, 2  ]  // vii
		];

		// modes used when a cantus is generated without a scale (Fux's six finals on the white keys)
		fuxModes = [[\dorian, 2], [\phrygian, 4], [\lydian, 5], [\mixolydian, 7], [\aeolian, 9], [\ionian, 0]];
	}


	// ---------------------------------------------------------------- public API

	*counterpoint {|melody, voices = 2, scale, key, cantus = \below, ranges, rules, strictness = 1, seed, ficta = true, degrees = false, length, mode = \phrase|
		^this.run(\counterpoint, (
			melody: melody, voices: voices, scale: scale, key: key, cantus: cantus, ranges: ranges,
			rules: rules, strictness: strictness, seed: seed, ficta: ficta, degrees: degrees,
			length: length, mode: mode
		));
	}

	*voicelead {|chords, voices = 4, ranges, rules, strictness = 1, seed, mode = \phrase|
		^this.run(\voicelead, (
			chords: chords, voices: voices, ranges: ranges, rules: rules,
			strictness: strictness, seed: seed, mode: mode
		));
	}

	*harmonize {|melody, voices = 4, scale, key, cantus = \above, ranges, rules, strictness = 1, seed, ficta = true, degrees = false, mode = \phrase|
		^this.run(\harmonize, (
			melody: melody, voices: voices, scale: scale, key: key, cantus: cantus, ranges: ranges,
			rules: rules, strictness: strictness, seed: seed, ficta: ficta, degrees: degrees, mode: mode
		));
	}

	*cantus {|length = 8, scale, key, rules, seed|
		^this.run(\cantus, (length: length, scale: scale, key: key, rules: rules, seed: seed, voices: 1));
	}

	// list rule violations of `voices` (arrays of semitones, any order; rests \r skipped).
	// Returns an Array of Events (rule:, step:, voices:, hard:, count:, text:). Hard ones first.
	// `cantus`: index (into `voices`) of the given melody, which is exempt from melodic rules.
	*check {|voices, scale, key, cantus, rules, ranges, ficta = true, kind = \counterpoint, chords|
		var order, sorted, steps, keep, ctx, path, info, metas, c = cantus, list;
		voices = voices.collect {|v| v.asArray };
		keep = (0..(voices[0].size - 1)).select {|s| voices.every {|v| v[s].isNumber } };
		order = (0..(voices.size - 1)).sort {|a, b|
			voices[a][keep].mean <= voices[b][keep].mean
		};
		sorted = order.collect {|i| voices[i][keep].collect(_.round.asInteger) };
		if( c.isKindOf(Symbol) ) {
			c = switch(c, \below, { order[0] }, \above, { order.last }, { nil });
		};
		c = c !? { order.indexOf(c) };
		steps = keep.size;
		path = steps.collect {|s| [sorted.collect {|v| v[s] }, nil, 0] };
		if( kind == \voicelead ) {
			metas = this.prChordMetas(chords ? [], sorted.size)[keep];
			path.do {|cand, s| cand[1] = metas[s] };
		};
		info = this.resolveScale(scale, key, c.notNil.if({ sorted[c] }, { sorted.flat }));
		ctx = this.prContext(kind, steps, sorted.size, c, ranges, info, ficta, rules, 1,
			c.notNil.if({ sorted[c] }, { sorted[0] }));
		list = this.prCheckPath(ctx, path);
		^list.select(_[\hard]) ++ list.reject(_[\hard]);
	}

	// default rule set for a kind, with descriptions
	*rules {|kind = \counterpoint|
		var defaults = kindDefaults[kind];
		defaults.keys.asArray.sort.do {|r|
			"%: % — %".format(r, defaults[r], ruleInfo[r]).postln;
		};
		^defaults;
	}

	*historyFor {|receiver|
		var h = histories[receiver];
		if( h.isNil ) {
			h = I8THarmonyHistory(receiver);
			histories[receiver] = h;
		};
		^h;
	}


	// ---------------------------------------------------------------- scale / key

	// The ONE place where scale and key are looked up.
	// scale: Scale, Symbol (\dorian), String ("D dorian", "Dm", "F#"), Array of semitone degrees, or nil.
	// key: "D", "Dm", 'Bb', a pitch class number, or nil. Missing parts are inferred from `pitches`.
	// Returns (root:, degrees:, pcs:, name:, inferred:).
	*resolveScale {|scale, key, pitches, context|
		var root, quality, degrees, name, s, parts, tokens, inferred = false, best;

		// explicit args win, then the instrument/group/global scale (I8TScale), then inference from `pitches`
		#scale, key = this.prScaleFallback(scale, key, context);

		parts = this.prParseKey(key);
		root = parts[0]; quality = parts[1];
		// a bare key ("D") without a scale means major
		if( scale.isNil and: { root.notNil } ) { quality = quality ? \major };

		case
		{ scale.isKindOf(Scale) } {
			degrees = scale.semitones; name = scale.name;
			if( scale.pitchesPerOctave != 12 ) {
				"I8THarmony: % has % pitches per octave; rounding to 12-tone semitones".format(scale.name, scale.pitchesPerOctave).warn;
				degrees = (degrees * (12 / scale.pitchesPerOctave)).round.asInteger;
			};
		}
		{ scale.isKindOf(Array) } { degrees = scale.asInteger; name = "custom" }
		{ scale.isKindOf(Symbol) or: { scale.isKindOf(String) } } {
			tokens = scale.asString.split($ ).reject(_.isEmpty);
			if( tokens.size >= 2 ) {
				parts = this.prParseKey(tokens[0]);
				root = parts[0] ? root;
				s = Scale.at(tokens[1].asSymbol);
			} {
				s = Scale.at(tokens[0].asSymbol);
				if( s.isNil ) {
					parts = this.prParseKey(tokens[0]);
					if( parts[0].notNil ) {
						root = parts[0];
						s = Scale.at((parts[1] ? \major));
					};
				};
			};
			if( s.isNil ) { Error("I8THarmony: unknown scale %".format(scale.asCompileString)).throw };
			degrees = s.semitones.round.asInteger; name = s.name;
		};

		if( degrees.isNil and: { quality.notNil } ) {
			s = Scale.at(quality); degrees = s.semitones.asInteger; name = s.name;
		};

		if( degrees.isNil or: { root.isNil } ) {
			best = this.prInferScale(pitches ? [], root, degrees);
			root = best[0];
			if( degrees.isNil ) { degrees = best[1]; name = best[2] };
			inferred = true;
		};

		degrees = degrees.collect {|d| d.round.asInteger };
		^(
			root: root,
			degrees: degrees,
			pcs: degrees.collect {|d| (d + root) % 12 },
			name: "% %".format(this.noteName(root), name.asString.toLower),
			inferred: inferred
		);
	}

	// Fill in a missing scale/key from `context` (an instrument or group: its own scale, its group's or the
	// global one) or from the global key (i.key / i.scale), but only if something actually set one.
	//   no scale, no key  -> the whole context scale
	//   scale, no key     -> the context root (a scale spec with its own root, e.g. "D dorian", still wins)
	//   key given         -> unchanged
	*prScaleFallback {|scale, key, context|
		var s;
		if( key.notNil ) { ^[scale, key] };
		s = context.notNil.if({ context.tryPerform(\scaleIfSet) }, { I8TScale.globalIfSet });
		if( s.isNil ) { ^[scale, key] };
		^[scale ?? { s.harmonySpec }, s.root];
	}

	*noteName {|pc|
		^["C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B"][pc.round.asInteger % 12];
	}

	// "D" -> [2, nil], "Dm" -> [2, \minor], "Bb major" -> [10, \major], 7 -> [7, nil]
	*prParseKey {|key|
		var str, letters, pc, rest, quality;
		if( key.isNil ) { ^[nil, nil] };
		if( key.isNumber ) { ^[key.round.asInteger % 12, nil] };
		str = key.asString.stripWhiteSpace;
		if( str.isEmpty ) { ^[nil, nil] };
		letters = (c: 0, d: 2, e: 4, f: 5, g: 7, a: 9, b: 11);
		pc = letters[str[0].toLower.asString.asSymbol];
		if( pc.isNil ) { ^[nil, nil] };
		rest = str.drop(1);
		while { rest.notEmpty and: { (rest[0] == $#) or: { rest[0] == $b } } } {
			pc = pc + if( rest[0] == $#, 1, -1 );
			rest = rest.drop(1);
		};
		rest = rest.stripWhiteSpace;
		quality = case
		{ rest.isEmpty } { nil }
		{ (rest == "m") or: { rest == "min" } or: { rest == "minor" } } { \minor }
		{ (rest == "M") or: { rest == "maj" } or: { rest == "major" } } { \major }
		{ Scale.at(rest.asSymbol).notNil } { rest.asSymbol }
		{ ^[nil, nil] };
		^[pc % 12, quality];
	}

	// choose root/mode so that the pitches fit; prefer the last note as final, few accidentals,
	// and major/minor over the other modes. Returns [root, degrees, name].
	*prInferScale {|pitches, root, degrees|
		var pcs = pitches.select(_.isNumber).collect {|p| p.round.asInteger % 12 };
		var modes = [
			[\ionian, Scale.major.semitones, 0], [\aeolian, Scale.minor.semitones, 0],
			[\dorian, Scale.dorian.semitones, 1], [\mixolydian, Scale.mixolydian.semitones, 1],
			[\phrygian, Scale.phrygian.semitones, 2], [\lydian, Scale.lydian.semitones, 2]
		];
		var last = pcs.last ? 0, first = pcs.first ? 0, best, bestScore = inf;
		if( degrees.notNil ) { modes = [[\custom, degrees, 0]] };
		(root.notNil.if({ [root] }, { (0..11) })).do {|r|
			modes.do {|m|
				var spcs = m[1].collect {|d| (d.round.asInteger + r) % 12 };
				var outside = pcs.count {|pc| spcs.includes(pc).not };
				var acc = spcs.count {|pc| [1, 3, 6, 8, 10].includes(pc) };
				var rootScore = case { r == last } { 0 } { r == first } { 1 } { 3 };
				var score = (outside * 100) + (rootScore * 10) + (acc * 2) + m[2];
				if( score < bestScore ) { bestScore = score; best = [r, m[1], m[0]] };
			};
		};
		^best;
	}


	// ---------------------------------------------------------------- input parsing

	// parse a melody (String, Array, Sequenceable) into Events (val: semitones or \r, duration:, amplitude:, rel:)
	*parseMelody {|input|
		var raw, parser = { |v| this.prNoteValue(v, input) };
		raw = case
		{ input.isKindOf(Sequenceable) } { this.prReadTrack(input) }
		{ input.isString } { I8TPattern(input).pattern }
		{ input.isKindOf(Symbol) } { I8TPattern(input.asString).pattern }
		{ input.isArray } {
			input.collect {|v|
				if( v.isKindOf(Event) ) { v } { (val: v, duration: 1) }
			}
		}
		{ input.isNumber } { [(val: input, duration: 1)] }
		{ Error("I8THarmony: can't read a melody from %".format(input.class)).throw };

		^raw.collect {|e|
			(
				val: parser.(e[\val]),
				duration: (e[\duration] ? 1).asFloat,
				amplitude: e[\amplitude],
				rel: e[\rel]
			)
		};
	}

	// note name or number -> semitones ("D" = 2, "D5" = 14, "Bb3" = -2, "c-1" = -60). Note strings go
	// to I8TScale.parseNote, the one note table (I8TInstrument:parseNote uses it too); numbers pass
	// through unchanged and any other value is read as a number.
	*parseNote {|raw|
		if( raw.isNumber ) { ^raw };
		// a purely numeric string ("200", "-3.5") is a number, uncapped, as before 59bd026
		if( "^-?[0-9]+(\\.[0-9]+)?$".matchRegexp(raw.asString.stripWhiteSpace) ) { ^raw.asString.asFloat };
		if( raw.isString or: { raw.isKindOf(Symbol) } ) { ^I8TScale.parseNote(raw) };
		^raw.asString.asFloat;
	}

	// one melody value -> semitones (top note of a chord) or \r
	*prNoteValue {|v, source|
		var parse = {|x|
			if( source.respondsTo(\parseNote) ) { source.parseNote(x) } { this.parseNote(x) }
		};
		case
		{ v.isNil } { ^\r }
		{ (v == \r) or: { v == "r" } or: { v == \rest } } { ^\r }
		{ v.isKindOf(I8TChord) } { ^v.chord !? { |c| c.last } ? \r }
		{ v.isArray and: { v.isString.not } } {
			v = v.collect {|x| this.prNoteValue(x, source) }.select(_.isNumber);
			^v.isEmpty.if({ \r }, { v.maxItem });
		}
		{ v.isString and: { v.includes($,) } } {
			v = v.split($,).reject(_.isEmpty).collect {|x| parse.(x) };
			^v.maxItem;
		}
		{ v.isNumber } { ^v }
		{ ^parse.(v) };
	}

	// the current note timeline of another track (repeats and speeds applied)
	*prReadTrack {|track|
		var st, pt, info, events = List.new, kind = \note;
		st = track.sequencer !? {|s| s.sequencerTracks[track.name] };
		pt = st !? {|t| t.parameterTracks[\note] };
		info = pt !? {|p| p.newSequenceInfo };
		if( info.isNil or: { info.size == 0 } ) {
			pt = st !? {|t| t.parameterTracks[\degree] };
			info = pt !? {|p| p.newSequenceInfo };
			kind = \degree;
		};
		if( info.isNil or: { info.size == 0 } ) {
			Error("I8THarmony: % has no notes sequenced".format(track.name)).throw;
		};
		// values as the track plays them (its key root, scale degrees, roman numerals), in semitones above C
		info.do {|e|
			if( track.respondsTo(\resolvePitches) and: { e.isKindOf(Event) } ) {
				e = e.copy;
				e[\val] = track.resolvePitches(e[\val], kind) ?? { \r };
			};
			events.add(e);
		};
		^events.asArray;
	}

	// chords for voicelead: C/I8TChord, arrays of semitones, comma strings, \r, Events (val:, duration:)
	*prParseChords {|chords|
		var list;
		if( chords.isString ) {
			list = I8TPattern(chords).pattern.collect {|e|
				(val: this.prChordNotes(e[\val]), duration: e[\duration] ? 1, amplitude: e[\amplitude])
			};
			^list;
		};
		^chords.asArray.collect {|c|
			if( c.isKindOf(Event) ) {
				(val: this.prChordNotes(c[\val]), chord: c[\val], duration: (c[\duration] ? 1).asFloat, amplitude: c[\amplitude])
			} {
				(val: this.prChordNotes(c), chord: c, duration: 1)
			}
		};
	}

	*prChordNotes {|c|
		case
		{ c.isNil or: { c == \r } or: { c == "r" } } { ^\r }
		{ c.isKindOf(I8TChord) } { ^c }
		{ c.isString } {
			^c.split($,).reject(_.isEmpty).collect {|x| this.parseNote(x).round.asInteger }
		}
		{ c.isArray } { ^c.collect {|x| this.prNoteValue(x).round.asInteger } }
		{ Error("I8THarmony: can't read a chord from %".format(c)).throw };
	}

	// chord meta data per step: (pcs:, rootPc:, third:, fifth:, sevenths:, required:, bassPc:)
	*prChordMetas {|chords, nv|
		^chords.collect {|c|
			var val = c.isKindOf(Event).if({ c[\val] }, { c });
			var root, ivs, notes, bassPc, meta, third, fifth, sevenths, added, required;
			if( val == \r ) { nil } {
				if( val.isKindOf(I8TChord) ) {
					notes = val.chord;
					root = val.note.round.asInteger % 12;
					bassPc = val.inversion.notNil.if({ notes.first.round.asInteger % 12 }, { nil });
				} {
					notes = val.asArray.sort;
					root = notes.first % 12;
					bassPc = root;
				};
				ivs = notes.collect {|n| (n.round.asInteger - root) % 12 }.asSet.asArray.sort;
				third = ivs.detect {|i| (i == 3) or: { i == 4 } } ?? { ivs.detect {|i| (i == 2) or: { i == 5 } } };
				fifth = ivs.includes(7).if({ 7 }, { nil });
				sevenths = ivs.select {|i| (i == 10) or: { i == 11 } or: { (i == 9) and: { ivs.includes(6) } } };
				added = ivs.reject {|i| [0, third, 7, 6, 8].includes(i) or: { sevenths.includes(i) } };
				required = ivs.reject {|i| i == 7 };
				while { required.size > nv and: { added.notEmpty } } {
					required = required.reject {|i| i == added.last }; added = added.drop(-1);
				};
				if( required.size > nv ) { required = [0, third].select(_.notNil).keep(nv) };
				(
					pcs: ivs.collect {|i| (i + root) % 12 },
					rootPc: root,
					third: third !? { (third + root) % 12 },
					fifth: fifth !? { (fifth + root) % 12 },
					noDouble: (sevenths ++ added).collect {|i| (i + root) % 12 },
					required: required.collect {|i| (i + root) % 12 },
					bassPc: bassPc,
					degree: nil
				)
			}
		};
	}


	// ---------------------------------------------------------------- running

	*run {|kind, args|
		var seed = args[\seed] ?? { 1000000.rand };
		var rng = Routine({ loop { 1.0.rand.yield } }).randSeed_(seed);
		var job, result, solver;

		args = args.copy;
		args[\seed] = seed;
		job = this.prPrepare(kind, args, rng);
		if( job.isNil ) { ^nil }; // refused while preparing (a generated cantus), already warned

		if( args[\mode] == \live ) {
			result = I8THarmonyLive.newFrom(job, args, seed, rng);
		} {
			// the solve as a job that pauses (plan §3.4), run here by the blocking driver: same result
			// as a direct call. An error inside a slice is rethrown to the caller, as before.
			solver = I8THarmonyJob({ this.prSolve(job, rng) }, timeBudget);
			job[\ctx][\solver] = solver;
			solver.block;
			job[\ctx][\solver] = nil;
			job[\ctx][\slices] = solver.slices;
			if( solver.state == \failed ) { solver.error.throw };
			result = solver.result;
			// refused (R14): prSolve warned; nothing is built or sent
			result !? { result = I8THarmonyResult.newFrom(job, result, args, seed) };
		};
		^result;
	}

	// The sizes of a request, without building or searching it (plan §3.2): `args` as for the engine
	// call of `kind` (counterpoint: (melody:, voices:, ...)). Returns
	//   (sizes: raw verticals per step, U: their sum, refused: Boolean, rule: nil | 1 | 2 | 3 | \cantus, check:)
	// for the request as given (no relaxation). A counterpoint without a melody generates its cantus
	// first (a small search of its own, as the call does); \cantus means that one was refused.
	*plan {|kind, args|
		var seed, rng, job, opts, refusal;
		args = (args ? ()).copy;
		seed = args[\seed] ?? { 1000000.rand };
		rng = Routine({ loop { 1.0.rand.yield } }).randSeed_(seed);
		args[\seed] = seed;
		job = this.prPrepare(kind, args, rng);
		if( job.isNil ) { ^(sizes: nil, U: nil, refused: true, rule: \cantus) };
		opts = job[\options].value(job[\ctx]);
		refusal = this.prCheckSizes(job[\ctx], opts);
		^(sizes: job[\ctx][\sizeCheck][\sizes], U: job[\ctx][\sizeCheck][\U], refused: refusal.notNil,
			rule: refusal !? { refusal[\rule] }, check: job[\ctx][\sizeCheck]);
	}

	// build the context and the voice-option function (prVoiceOptions / prChordOptions) for a kind
	*prPrepare {|kind, args, rng|
		var s, k, events, steps, nv, c, info, melody, ranges, ctx, metas, keep, options, final, gen;

		nv = (args[\voices] ? 2).asInteger;

		if( kind != \voicelead ) {
			#s, k = this.prScaleFallback(args[\scale], args[\key], args[\context]);
			args[\scale] = s; args[\key] = k;
		};

		case
		{ kind == \cantus } {
			info = this.prCantusScale(args, rng);
			steps = (args[\length] ?? { 8 + (rng.next * 5).floor }).asInteger.max(3);
			events = steps.collect { (val: 0, duration: 1) };
			keep = (0..(steps - 1));
			nv = 1; c = nil;
			ranges = [[info[\root] - 5, info[\root] + 12]];
			ctx = this.prContext(\cantus, steps, 1, nil, ranges, info, false, args[\rules], 1, nil);
			ctx[\tonic] = info[\root];
			// the scale step above the final (a semitone in phrygian)
			ctx[\supertonic] = info[\root] + info[\degrees].select(_ > 0).minItem;
			options = { |ctx| this.prVoiceOptions(ctx, nil) };
		}
		{ kind == \voicelead } {
			nv = nv.clip(2, 4);
			events = this.prParseChords(args[\chords]);
			keep = (0..(events.size - 1)).select {|s| events[s][\val] != \r };
			steps = keep.size;
			metas = this.prChordMetas(events[keep].collect(_[\val]), nv);
			ranges = this.prRanges(args[\ranges], nv, nil, nil, \voicelead);
			ctx = this.prContext(\voicelead, steps, nv, nil, ranges, nil, false, args[\rules], args[\strictness] ? 1, nil);
			options = { |ctx| this.prChordOptions(ctx, metas, nil) };
		}
		{
			// counterpoint / harmonize
			if( args[\melody].isNil and: { kind == \counterpoint } ) {
				// generate a cantus first (its own seed comes from this rng, so it's reproducible)
				melody = this.run(\cantus, (
					length: args[\length], scale: args[\scale], key: args[\key], context: args[\context],
					seed: (rng.next * 1000000).floor.asInteger
				));
				// the cantus was refused (already warned): so is this request (run and the live mode return nil)
				if( melody.isNil ) { ^nil };
				args[\generatedCantus] = melody.voices[0];
				args[\scale] = args[\scale] ?? { melody.scale[\name] };
				events = melody.voices[0].collect {|n| (val: n, duration: 1) };
			} {
				events = this.parseMelody(args[\melody] ?? { args[\source] });
			};
			if( args[\degrees] == true ) {
				info = this.resolveScale(args[\scale] ?? { (args[\key].isNil).if({ \major }, { nil }) }, args[\key] ?? { 0 }, []);
				events.do {|e|
					if( e[\val].isNumber ) {
						e[\val] = this.degreeToSemitone(e[\val], info);
					};
				};
			};
			if( events.any {|e| e[\val].isNumber and: { e[\val].frac != 0 } } ) {
				"I8THarmony: microtonal melody notes are rounded to semitones for the analysis".warn;
			};
			keep = (0..(events.size - 1)).select {|s| events[s][\val].isNumber };
			if( keep.isEmpty ) { Error("I8THarmony: the melody has no notes").throw };
			melody = events[keep].collect {|e| e[\val].round.asInteger };
			steps = melody.size;
			info = info ?? { this.resolveScale(args[\scale], args[\key], melody) };
			nv = nv.clip(2, 4);
			c = this.prCantusIndex(args[\cantus] ?? { (kind == \harmonize).if(\above, \below) }, nv);
			ranges = this.prRanges(args[\ranges], nv, c, melody, kind);
			ctx = this.prContext(kind, steps, nv, c, ranges, info, args[\ficta] != false, args[\rules], args[\strictness] ? 1, melody);
			if( kind == \harmonize ) {
				gen = this.prTriads(ctx);
				options = { |ctx| this.prChordOptions(ctx, nil, gen) };
			} {
				options = { |ctx| this.prVoiceOptions(ctx, melody) };
			};
		};

		^(kind: kind, ctx: ctx, options: options, events: events, keep: keep,
			steps: steps, nv: nv, cantus: c, scale: info, melody: melody);
	}

	*prCantusScale {|args, rng|
		var m, finals = (ionian: 0, major: 0, dorian: 2, phrygian: 4, lydian: 5, mixolydian: 7, aeolian: 9, minor: 9);
		if( args[\scale].isNil and: { args[\key].isNil } ) {
			m = fuxModes[(rng.next * fuxModes.size).floor.asInteger];
			^this.resolveScale(m[0], m[1], []);
		};
		// a bare mode name gets its white-key final (\dorian -> D), otherwise C
		^this.resolveScale(args[\scale] ?? { \major }, args[\key] ?? {
			args[\scale].isKindOf(Symbol).if({ finals[args[\scale]] ? 0 }, { 0 })
		}, []);
	}

	*degreeToSemitone {|d, info|
		var size = info[\degrees].size, i = d.round.asInteger;
		^info[\root] + info[\degrees].wrapAt(i) + (12 * (i / size).floor.asInteger) + (d - d.round);
	}

	*prCantusIndex {|cantus, nv|
		^case
		{ cantus.isNumber } { cantus.asInteger.clip(0, nv - 1) }
		{ cantus == \above } { nv - 1 }
		{ cantus == \middle } { (nv - 1).div(2) }
		{ cantus == \below } { 0 }
		{ "I8THarmony: cantus must be \\below, \\above, \\middle or an index; using \\below".warn; 0 };
	}

	// default voice ranges (low -> high). Counterpoint: a 10th per voice, stacked a 5th apart
	// around the melody. Voicelead/harmonize: SATB-like around 0 (= C4), shifted to the melody.
	*prRanges {|ranges, nv, c, melody, kind|
		var result, lo, hi, mid, satb, shift;
		if( ranges.notNil ) {
			ranges = ranges.collect {|r| [r[0].round.asInteger, r[1].round.asInteger] };
			if( c.notNil and: { ranges.size == (nv - 1) } ) {
				ranges = ranges.insert(c, [melody.minItem, melody.maxItem]);
			};
			if( ranges.size != nv ) {
				Error("I8THarmony: ranges needs % (or % without the melody) [low, high] pairs".format(nv, nv - 1)).throw;
			};
			^ranges;
		};
		if( kind == \counterpoint ) {
			lo = melody.minItem; hi = melody.maxItem; mid = (lo + hi) / 2;
			^nv.collect {|v|
				var k = v - c;
				if( k == 0 ) { [lo, hi] } { [(mid + (7 * k) - 8).round.asInteger, (mid + (7 * k) + 8).round.asInteger] }
			};
		};
		// around the register C() chords use (0 = C at the instrument's octave)
		satb = switch(nv,
			2, { [[-12, 4], [4, 19]] },
			3, { [[-12, 4], [-3, 12], [4, 19]] },
			{ [[-12, 4], [-5, 9], [0, 14], [5, 19]] }
		);
		if( melody.notNil ) {
			mid = (melody.minItem + melody.maxItem) / 2;
			shift = (mid - satb[c].mean).round.asInteger;
			satb = satb.collect {|r| r + shift };
			satb[c] = [melody.minItem, melody.maxItem];
		};
		^satb;
	}

	*prContext {|kind, steps, nv, c, ranges, info, ficta, rules, strictness, melody|
		var ctx = (
			kind: kind, steps: steps, nv: nv, cantus: c, ranges: ranges,
			root: info !? { info[\root] }, pcs: info !? { info[\pcs] } ? (0..11),
			ficta: ficta, melody: melody
		);
		var final = melody !? { melody.last % 12 } ?? { ctx[\root] };
		var pcs = ctx[\pcs];
		ctx[\final] = final;
		if( kind == \harmonize ) { ctx[\final] = final = ctx[\root] };
		// musica ficta: raise the whole step below the final (not in phrygian, not when there is a leading tone already)
		if( ficta and: { final.notNil } and: { pcs.includes((final - 2) % 12) }
			and: { pcs.includes((final - 1) % 12).not } and: { pcs.includes((final + 1) % 12).not } ) {
			ctx[\fictaPc] = (final - 1) % 12;
		};
		ctx[\leadingPc] = final !? { (final - 1) % 12 };
		ctx[\modes] = this.prModes(kind, rules, strictness, ficta);
		// rule evaluations by kind, for the whole request (all relaxation levels): see the header. units is
		// what the work budget is charged (maxBuild, maxWork, the plan); evals is what the compiled rules
		// actually evaluated (fewer: the voice-by-voice build and the step classes skip repeated work)
		ctx[\units] = (unary: 0, pair: 0, hist: 0);
		ctx[\evals] = (unary: 0, pair: 0, hist: 0);
		^ctx;
	}

	// rule modes: \hard, a Number (soft weight) or absent (off)
	*prModes {|kind, rules, strictness = 1, ficta = true|
		var defaults = kindDefaults[kind], modes = ();
		defaults.keysValuesDo {|r, m| modes[r] = m };
		if( ficta.not ) { modes[\ficta] = nil };
		this.prDemote(modes, this.prStrictnessRules(strictness));
		rules !? {
			rules.keysValuesDo {|r, v|
				var d = defaults[r];
				if( ruleInfo[r].isNil ) {
					"I8THarmony: unknown rule '%'. Rules: %".format(r, ruleInfo.keys.asArray.sort).warn;
				} {
					modes[r] = case
					{ (v == false) or: { v == \off } } { nil }
					{ v == true } { d ? 1 }
					{ v == \hard } { \hard }
					{ v == \soft } { ((d == \hard) or: { d.isNil }).if({ demotedWeight }, { d }) }
					{ v.isNumber } { (v == 0).if({ nil }, { v.asFloat }) }
					{ "I8THarmony: rule % must be true, false, \\hard, \\soft or a number".format(r).warn; modes[r] };
				};
			};
		};
		^modes;
	}

	*prStrictnessRules {|s|
		^case
		{ s >= 1 } { [] }
		{ s >= (2/3) } { tiers[2] }
		{ s >= (1/3) } { tiers[2] ++ tiers[1] }
		{ tiers[2] ++ tiers[1] ++ tiers[0] };
	}

	*prDemote {|modes, list|
		var demoted = List.new;
		list.do {|r| if( modes[r] == \hard ) { modes[r] = demotedWeight; demoted.add(r) } };
		^demoted;
	}

	// solve with relaxation. Returns (path:, cost:, relaxed:, strictModes:), or nil when the
	// request is refused as too large (R14: a warning, never an error in the live session)
	*prSolve {|job, rng|
		var ctx = job[\ctx], strict = ctx[\modes].copy, relaxed = List.new, found, cands, levels, opts, stop = false;
		levels = [[], tiers[2], tiers[1], tiers[0], strict.keys.asArray];
		ctx[\refusal] = nil;
		levels.do {|level, li|
			if( found.isNil and: { stop.not } ) {
				relaxed.addAll(this.prDemote(ctx[\modes], level));
				opts = job[\options].value(ctx);
				// refuse up front, from the option sizes: the request as given (li == 0), or a relaxation that would be
				ctx[\refusal] = this.prCheckSizes(ctx, opts);
				if( ctx[\refusal].notNil ) {
					stop = true;
					if( li == 0 ) { ^this.prRefuse(ctx) };
				} {
					// 2 * maxCandidates is the most the plan and its doubling guard can ask for; one more,
					// so that a pruned step stays larger than any cap and prPrune still orders it by cost
					cands = this.prBuild(ctx, opts, (2 * maxCandidates.max(minCandidates)) + 1);
					if( cands.every(_.notEmpty) ) {
						found = this.prSearch(ctx, cands, rng);
						// the work budget left cannot cover the smallest search of these candidates
						if( ctx[\refusal].notNil ) {
							stop = true;
							if( li == 0 ) { ^this.prRefuse(ctx) };
						};
					};
				};
			};
		};
		if( found.isNil ) {
			if( ctx[\refusal].notNil ) { ^this.prRefuse(ctx, "no strict result, and relaxing the rules further") };
			Error("I8THarmony: no candidates at some step (check ranges / chords)").throw;
		};
		if( relaxed.notEmpty ) {
			"I8THarmony: no strictly correct % found; relaxed: %".format(job[\kind], relaxed.asArray).warn;
		};
		ctx[\searchModes] = ctx[\modes];
		ctx[\modes] = strict;
		^(path: found[0], cost: found[1], relaxed: relaxed.asArray, cands: cands);
	}


	// ---------------------------------------------------------------- candidates

	// Candidates are made in two passes (plan §3.2): the voice options of every step first (cheap:
	// a range filtered by scale or chord), checked against the three refusal rules from their sizes
	// alone (prCheckSizes), and only then built (prBuild: once per step class, voice by voice, through
	// the compiled single-step rules, I8THarmonyRules:unary == prUnary).
	// An option set is [voice options (one list of pitches per voice), chord meta or nil]; each step
	// has a list of them (one for counterpoint and cantus, one per chord choice for harmonize).

	// counterpoint / cantus: the scale notes in range per voice, melody fixed
	*prVoiceOptions {|ctx, melody|
		var modes = ctx[\modes], nv = ctx[\nv], c = ctx[\cantus], last = ctx[\steps] - 1;
		var hardRange = modes[\range] == \hard, hardDiatonic = modes[\diatonic] == \hard;
		^ctx[\steps].collect {|t|
			[[this.prReducedOptions(ctx, {|widen, inScale|
				nv.collect {|v|
					var r = ctx[\ranges][v], lo = r[0], hi = r[1];
					if( v == c ) { [melody[t]] } {
						if( widen ) { lo = lo - 7; hi = hi + 7 };
						(lo..hi).select {|p|
							inScale.not or: { ctx[\pcs].includes(p % 12) }
							or: { (p % 12 == ctx[\fictaPc]) and: { t == (last - 1) } }
						}
					}
				}
			}, hardRange.not, hardDiatonic.not), nil]]
		};
	}

	// voicelead / harmonize: chord tones in range, for each chord option
	*prChordOptions {|ctx, metas, triadsFor|
		var modes = ctx[\modes], nv = ctx[\nv], c = ctx[\cantus];
		var hardRange = modes[\range] == \hard, hardChord = modes[\chordTones] == \hard;
		^ctx[\steps].collect {|t|
			metas.notNil.if({ [metas[t]] }, { triadsFor.value(t) }).collect {|meta|
				[this.prReducedOptions(ctx, {|widen, inChord|
					nv.collect {|v|
						var r = ctx[\ranges][v], lo = r[0], hi = r[1];
						if( v == c ) { [ctx[\melody][t]] } {
							if( widen ) { lo = lo - 7; hi = hi + 7 };
							(lo..hi).select {|p| inChord.not or: { meta[\pcs].includes(p % 12) } }
						}
					}
				}, hardRange.not, hardChord.not), meta]
			}
		};
	}

	// raw verticals per step: n_t = sum over the option sets of the product of the voice option sizes
	*prSizes {|opts|
		^opts.collect {|sets| sets.collect {|set| set[0].inject(1) {|acc, o| acc * o.size } }.sum }
	}

	// the three refusal rules (plan §3.2), from the option sizes alone, before anything is built.
	// Returns nil (go ahead) or the refusal (rule: 1 | 2 | 3, and its numbers). maxBuild and maxWork
	// are budgets for the whole request: a relaxation level is checked against what the earlier
	// levels left (ctx[\units]).
	//   1. one step has more than maxTuples raw verticals;
	//   2. all steps together have more than what is left of maxBuild;
	//   3. even the smallest search (minCandidates per step) needs more than what is left of maxWork.
	// `search` false (live mode, which runs no search): rule 3 is not applied.
	*prCheckSizes {|ctx, opts, search = true|
		var sizes = this.prSizes(opts), units = ctx[\units], big = sizes.maxItem ? 0;
		var u = sizes.sum, buildLeft = maxBuild - units[\unary], workLeft = maxWork - (units[\pair] + units[\hist]);
		var minWork = (sizes.size - 1).max(0) * (minCandidates.squared + (beamWidth * minCandidates));
		var info = (sizes: sizes, U: u, step: sizes.indexOf(big), largest: big, buildLeft: buildLeft, workLeft: workLeft, minWork: minWork);
		ctx[\sizeCheck] = info;
		^case
		{ big > maxTuples } { info.put(\rule, 1) }
		{ u > buildLeft } { info.put(\rule, 2) }
		{ search and: { minWork > workLeft } } { info.put(\rule, 3) }
		{ nil };
	}

	// build the candidates of every step: the verticals that pass the hard single-step rules (compiled,
	// I8THarmonyRules == prUnary), as [notes, meta, one-step cost, imperfect mask], built voice by voice
	// (prTuples). Step classes (PLAN-i8t-harmony-fast-2026-11-27 §5.1.3): the single-step rules read of
	// a step only its option sets and whether it is the first, the penultimate or the last step, so
	// steps equal in those have equal candidates. Each class is built once and its steps share the
	// one list (the same object: prBeam shares their pruned lists and pair results by it);
	// ctx[\stepClasses] holds the class of every step.
	// `keep` (phrase mode: 2 * maxCandidates + 1; the plan and its doubling guard use at most 2 * maxCandidates):
	// only the `keep` cheapest candidates of a step are kept (prSelectCheapest), in their original
	// order, and ctx[\candCounts] holds the full count per step (what prPlan reads). nil keeps all
	// (live mode chooses among all of them at play time).
	// Every raw vertical of every step is still one unit (ctx[\units][\unary], what maxBuild budgets,
	// steps of one class included); ctx[\evals][\unary] counts the verticals the rules judged.
	*prBuild {|ctx, opts, keep|
		var ordered = ctx[\modes][\crossing] == \hard, steps = opts.size, last = steps - 1;
		var counts = Array.newClear(steps), classes = Array.newClear(steps), memo = Dictionary.new;
		var lists = List.new, sizes = List.new, cands;
		ctx[\units][\unary] = ctx[\units][\unary] + this.prSizes(opts).sum;
		cands = opts.collect {|sets, t|
			var key = [t == 0, t == (last - 1), t == last, sets].asCompileString, id = memo[key], list;
			if( id.isNil ) {
				list = List.new;
				sets.do {|set| list.addAll(this.prTuples(ctx, set[0], t, set[1], ordered)) };
				id = lists.size;
				memo[key] = id;
				sizes.add(list.size);
				lists.add(keep.isNil.if({ list.asArray }, { this.prSelectCheapest(ctx, list.asArray, keep) }));
			};
			classes[t] = id;
			counts[t] = sizes[id];
			lists[id]
		};
		ctx[\candCounts] = counts;
		ctx[\stepClasses] = classes;
		^cands
	}

	// the `n` cheapest candidates by (one-step cost, then position), in their original order: the same
	// set prPrune keeps, so prPrune(prSelectCheapest(c, n), k) == prPrune(c, k) for every k < n
	// (at k == n prPrune returns a list of size k unsorted, so the build keeps one more than any cap).
	// A bounded PriorityQueue (one put, at most one pop per candidate) finds the n-th smallest cost
	// without sorting; a pass in order then keeps the cheaper ones and the earliest ties at that cost.
	*prSelectCheapest {|ctx, cands, n|
		var pq, size = 0, edge, below, room, solver = ctx !? { ctx[\solver] };
		if( cands.size <= n ) { ^cands };
		pq = PriorityQueue.new;
		cands.do {|c|
			pq.put(c[2].neg, c);
			size = size + 1;
			if( size > n ) { pq.pop; size = size - 1 };
			solver !? { solver.tick };
		};
		edge = pq.topPriority.neg; // the largest cost kept
		below = cands.count {|c| c[2] < edge };
		room = n - below;
		solver !? { solver.tick(true) }; // count and select below are one pass each
		^cands.select {|c|
			(c[2] < edge) or: { (c[2] == edge) and: { room > 0 } and: { room = room - 1; true } }
		};
	}

	// R14 deterministic bound on candidate building: the voice options as the rules ask for them
	// (`make.(widen, inSet)`: widen = ranges +-7 when range is soft, inSet = only scale or chord
	// tones when that rule is hard). The request as given is what maxTuples refuses (see prTuples).
	// When it fits but has more raw verticals than its share of softShare (spread over the
	// steps), the soft extensions are dropped, first the widened ranges, then the
	// notes outside the scale / chord: they only carry penalties, and building every one of them
	// (prUnary each) is what made strictness 0 with 4 voices take seconds. A reduction that would
	// leave a voice without notes is skipped. Depends only on the request, never on the clock.
	*prReducedOptions {|ctx, make, softRange, softSet|
		var count = {|o| o.inject(1) {|acc, x| acc * x.size } };
		var opts = make.(softRange, softSet.not), share = (softShare / ctx[\steps].max(1)).floor, next;
		if( count.(opts) > maxTuples ) { ^opts };
		[[false, softSet.not], [false, true]].do {|f|
			if( count.(opts) > share ) {
				next = make.(f[0], f[1]);
				if( next.every(_.notEmpty) and: { count.(next) < count.(opts) } ) {
					opts = next; ctx[\reduced] = true;
				};
			};
		};
		^opts;
	}

	// the candidates of one option set (a list of pitches per voice), judged by the compiled single-step
	// rules (== prUnary), in allTuples order (the first voice slowest); each candidate carries its
	// imperfect-interval mask (I8THarmonyRules:mask) for the history rules. `ordered`: crossing is hard.
	// Built voice by voice, bass first (plan §5.1.2): a partial vertical that already breaks the hard
	// crossing rule or the hard dissonance rule is not completed, since prUnary rejects every vertical
	// that contains it. So the list equals judging every raw vertical, in the same order, and it is
	// complete: allTuples stopped at 16,384 raw verticals (its default maxTuples) without a warning.
	*prTuples {|ctx, options, t, meta, ordered|
		var out = List.new, solver = ctx[\solver], rules = this.prRules(ctx), evals = ctx[\evals];
		var hardDis = ctx[\modes][\dissonance] == \hard, nv = options.size, last = nv - 1;
		var notes = Array.newClear(nv), at = Array.fill(nv, 0), sizes = options.collect(_.size);
		var v = 0, p, ok, w, ic, u, kept, judged = 0;
		if( (nv == 0) or: { sizes.includes(0) } ) { ^[] };
		// depth first: at[v] is the option voice v tries; an exhausted voice moves the one below it on
		while { v >= 0 } {
			if( at[v] >= sizes[v] ) {
				at[v] = 0;
				v = v - 1;
				if( v >= 0 ) { at[v] = at[v] + 1 };
			} {
				p = options[v][at[v]];
				ok = true;
				if( v > 0 ) {
					if( ordered and: { p < notes[v - 1] } ) { ok = false };
					// prUnary's dissonance rule on the pairs this voice adds: consonant with the bass, and no
					// 2nd or 7th against the upper voices under it
					if( ok and: { hardDis } ) {
						ic = (p - notes[0]).abs % 12;
						if( (ic == 0) or: { ic == 3 } or: { ic == 4 } or: { ic == 7 } or: { ic == 8 } or: { ic == 9 } ) {
							w = 1;
							while { ok and: { w < v } } {
								ic = (p - notes[w]).abs % 12;
								if( (ic == 1) or: { ic == 2 } or: { ic == 10 } or: { ic == 11 } ) { ok = false };
								w = w + 1;
							};
						} { ok = false };
					};
				};
				if( ok ) {
					notes[v] = p;
					if( v < last ) { v = v + 1 } {
						judged = judged + 1;
						solver !? { solver.tick };
						u = rules.unary(notes, meta, t);
						if( u.notNil ) { kept = notes.copy; out.add([kept, meta, u, rules.mask(kept)]) };
						at[v] = at[v] + 1;
					};
				} { at[v] = at[v] + 1 };
			};
		};
		evals !? { evals[\unary] = evals[\unary] + judged };
		^out.asArray;
	}

	// the rules compiled from ctx[\modes] (I8THarmonyRules), once per relaxation level: kept in ctx and
	// compiled again only when the modes changed (prDemote changes them in place between levels)
	*prRules {|ctx|
		var r = ctx[\rules];
		if( r.isNil or: { r.matches(ctx).not } ) { r = I8THarmonyRules(ctx); ctx[\rules] = r };
		^r
	}

	// harmonize: diatonic triads (plus V / vii with the raised leading tone when ficta applies)
	// containing the melody note at each step
	*prTriads {|ctx|
		var root = ctx[\root], deg = ctx[\pcs].collect {|pc| (pc - root) % 12 }.sort, triads;
		if( deg.size != 7 ) { Error("I8THarmony: harmonize needs a 7-note scale").throw };
		triads = 7.collect {|d|
			var ivs = [deg[d], deg.wrapAt(d + 2) + (12 * ((d + 2) div: 7)), deg.wrapAt(d + 4) + (12 * ((d + 4) div: 7))];
			this.prTriadMeta(root, ivs, d, false)
		};
		if( ctx[\fictaPc].notNil ) {
			triads = triads ++ [
				this.prTriadMeta(root, [7, 11, 14], 4, true),
				this.prTriadMeta(root, [11, 14, 17], 6, true)
			];
			// the raised versions replace the diatonic V and vii
			triads.removeAt(6); triads.removeAt(4);
		};
		^{|t| triads.select {|m| m[\pcs].includes(ctx[\melody][t] % 12) } };
	}

	*prTriadMeta {|root, ivs, degree, ficta|
		var pcs = ivs.collect {|i| (i + root) % 12 };
		^(
			pcs: pcs, rootPc: pcs[0], third: pcs[1],
			fifth: (((ivs[2] - ivs[0]) % 12) == 7).if({ pcs[2] }, { nil }),
			noDouble: [], required: [pcs[0], pcs[1]] ++ ((((ivs[2] - ivs[0]) % 12) != 7).if({ [pcs[2]] }, { [] })),
			bassPc: nil, degree: degree, ficta: ficta
		);
	}


	// ---------------------------------------------------------------- search

	// refuse a request that is too large (R14, plan §3.2): fewer voices, narrower ranges or a higher
	// strictness. ctx[\refusal] names the rule (1, 2, 3 from prCheckSizes; \plan when the planned
	// search does not fit what is left of maxWork). Warns and returns nil (crash-proofing: a refusal
	// never throws into the live session).
	*prRefuse {|ctx, what = "the request"|
		var r = ctx[\refusal], p = r[\plan], why;
		why = switch(r[\rule],
			1, { "% candidate verticals at step % (rule 1: limit I8THarmony.maxTuples = % per step)".format(r[\largest], r[\step], maxTuples) },
			2, { "% candidate verticals in all, the largest step % (rule 2: % left of I8THarmony.maxBuild = %)".format(r[\U], r[\largest], r[\buildLeft], maxBuild) },
			3, { "% steps need at least % rule evaluations (rule 3: % left of I8THarmony.maxWork = %)".format(r[\sizes].size, r[\minWork], r[\workLeft], maxWork) },
			{ "% steps need at least % rule evaluations (% left of I8THarmony.maxWork = %)".format(p[\sizes].size, p[\bound], p[\budget], maxWork) }
		);
		"I8THarmony: % is too large: %. Use fewer notes or voices, narrower ranges or a higher strictness. Nothing was changed.".format(what, why).warn;
		^nil
	}

	// the planned cap (header, plan §3.1): the largest K in [minK, maxK] whose worst case fits
	// `budget` pair + history evaluations. Depends only on the candidate counts and the limits.
	*prPlan {|sizes, budget, minK, maxK, beam|
		var pairB = {|k| (sizes.size - 1).max(0).collect {|t| sizes[t].min(k) * sizes[t + 1].min(k) }.sum };
		var beamB = {|k| beam * sizes.drop(1).collect {|c| c.min(k) }.sum };
		var k = maxK.min(sizes.maxItem ? 1).max(minK);
		while { (k > minK) and: { (pairB.(k) + beamB.(k)) > budget } } { k = k - 1 };
		^(cap: k, pairBound: pairB.(k), beamBound: beamB.(k), bound: pairB.(k) + beamB.(k),
			budget: budget, sizes: sizes, fits: (pairB.(k) + beamB.(k)) <= budget)
	}

	// the `cap` cheapest candidates (single-step cost; ties: the earlier one), in that order.
	// A pure function of its input, so the kept set never depends on the sort algorithm.
	*prPrune {|cands, cap|
		if( cands.size <= cap ) { ^cands };
		^(0..(cands.size - 1)).sort {|a, b|
			(cands[a][2] < cands[b][2]) or: { (cands[a][2] == cands[b][2]) and: { a < b } }
		}.keep(cap).collect {|i| cands[i] };
	}

	// R14 beam search with the planned cap. Returns [path (Array of candidates), cost], or nil if no
	// path keeps all hard rules, or nil with ctx[\refusal] set (rule \plan) when the work budget left cannot
	// cover the smallest search.
	*prSearch {|ctx, cands, rng|
		var units = ctx[\units], used = units[\pair] + units[\hist], plan, found, retry;
		var sizes = ctx[\candCounts] ?? { cands.collect(_.size) }; // the full counts (prBuild keeps fewer)
		plan = this.prPlan(sizes, maxWork - used, minCandidates, maxCandidates, beamWidth);
		ctx[\plan] = plan;
		if( plan[\fits].not ) { ctx[\refusal] = (rule: \plan, plan: plan); ^nil };
		found = this.prBeam(ctx, cands, rng, plan[\cap]);
		// guard: pruning may have dropped the only paths that keep the hard rules. Re-plan once with
		// a cap up to twice as large, inside what is left of the budget (counts only: deterministic).
		if( found.isNil and: { sizes.maxItem > plan[\cap] } ) {
			retry = this.prPlan(sizes, maxWork - (units[\pair] + units[\hist]), plan[\cap] + 1, plan[\cap] * 2, beamWidth);
			if( retry[\fits] ) {
				retry[\retried] = true;
				ctx[\plan] = retry;
				found = this.prBeam(ctx, cands, rng, retry[\cap]);
			};
		};
		ctx[\searchWork] = (units[\pair] + units[\hist]) - used;
		^found
	}

	// the beam over the candidates pruned to `cap`.
	// Step classes (plan §5.1.3): steps that share one built list (prBuild) share its pruned list, and
	// transitions between the same two lists share their pair results, unless only one of them ends on
	// the last step (the two-step rules read of t only whether it is the last): the rules run once per
	// pair of such a transition class. Each transition still charges one unit for every pair it asks for
	// (its own cache, as before), so the work counted against maxWork is unchanged.
	*prBeam {|ctx, cands, rng, cap|
		var steps, cache, feas, beam, best, bestCost = inf, gumbel, narrowed = false, units = ctx[\units];
		var solver = ctx[\solver], rules = this.prRules(ctx); // compiled pair and history rules (== prPair, prHist)
		var evals = ctx[\evals] ?? { (unary: 0, pair: 0, hist: 0) }, built = cands, classOf = IdentityDictionary.new;
		var pruned = List.new, shared = Dictionary.new, tables;
		var pair = {|t, i, j|
			var d = cache[t], key = (i * 100000) + j, r = d[key], s;
			if( r.isNil ) {
				s = tables[t];
				r = s[key];
				if( r.isNil ) {
					r = rules.pair(cands[t - 1][i], cands[t][j], t) ? false;
					s[key] = r;
					evals[\pair] = evals[\pair] + 1;
					solver !? { solver.tick };
				};
				d[key] = r;
				units[\pair] = units[\pair] + 1;
			};
			if( r == false ) { nil } { r }
		};
		cands = built.collect {|c|
			var k = classOf[c];
			if( k.isNil ) { k = pruned.size; classOf[c] = k; pruned.add(this.prPrune(c, cap)) };
			pruned[k]
		};
		solver !? { solver.tick(true) }; // the prune sorts (at most 2 * maxCandidates per step class)
		ctx[\searchCap] = cap;
		steps = cands.size;
		cache = Array.fill(steps, { Dictionary.new });
		tables = Array.newClear(steps);
		(steps - 1).do {|k|
			var t = k + 1, key = (((classOf[built[t - 1]] * pruned.size) + classOf[built[t]]) * 2) + (t == (steps - 1)).binaryValue;
			tables[t] = shared[key] ?? { var d = Dictionary.new; shared[key] = d; d };
		};
		feas = Array.newClear(steps);
		feas[steps - 1] = Array.fill(cands[steps - 1].size, true);
		(steps - 1).do {|k|
			var t = steps - 2 - k;
			feas[t] = cands[t].collect {|cand, i|
				cands[t + 1].any {|next, j| feas[t + 1][j] and: { pair.(t + 1, i, j).notNil } }
			};
		};
		if( feas[0].includes(true).not ) { ^nil };

		// seeded Gumbel noise on the selection key: the beam keeps the cheapest paths, but which
		// of the near-equal ones survive depends on the seed (as the weighted walks did)
		gumbel = { (rng.next.clip(1e-12, 1 - 1e-12).log.neg).log.neg };
		// a beam state: [path (List of candidates), last index, cost]
		beam = List.new;
		cands[0].do {|cand, j|
			if( feas[0][j] ) { beam.add([List[cand], j, cand[2], cand[2] - gumbel.value]) };
		};
		beam = this.prKeep(beam, beamWidth);
		(steps - 1).do {|k|
			var t = k + 1, next = List.new, width, worst;
			// outer safety net only (depends on the host): the wall-clock budget, 30 s by default.
			// ASSUMED (FB Q1 open): as on w2-parser, best result so far with a warning.
			// (the job reads the clock and posts the warning; no job: no net)
			if( (narrowed == false) and: { solver.notNil and: { solver.pastDeadline(t, steps) } } ) {
				narrowed = \time;
			};
			width = (narrowed != false).if(1, beamWidth);
			if( narrowed != false ) { beam = this.prKeep(beam, 1, 2) };
			beam.do {|st|
				cands[t].do {|cand, j|
					var pc, c, key;
					if( feas[t][j] ) {
						pc = pair.(t, st[1], j);
						if( pc.notNil ) {
							units[\hist] = units[\hist] + 1; // one history check per expansion
							evals[\hist] = evals[\hist] + 1;
							solver !? { solver.tick };
							c = st[2] + cand[2] + pc + rules.hist(st[0], cand);
							key = c - gumbel.value;
							if( narrowed != false ) {
								next.add([st[0].copy.add(cand), j, c, key]);
							} {
								// bounded selection (plan §3.4): keep the beamWidth smallest keys as
								// they come; a path is copied only for a state that is kept
								if( next.size < width ) {
									next.add([st[0], j, c, key, cand]);
									if( next.size == width ) { worst = this.prWorst(next) };
								} {
									if( key < next[worst][3] ) {
										next[worst] = [st[0], j, c, key, cand];
										worst = this.prWorst(next);
									};
								};
							};
						};
					};
				};
			};
			// cannot happen with the backward pass, but never leave the beam empty
			if( next.isEmpty ) { ^nil };
			if( narrowed != false ) {
				beam = this.prKeep(next, width, 2);
			} {
				beam = this.prKeep(next.collect {|x| [x[0].copy.add(x[4]), x[1], x[2], x[3]] }, width);
			};
			solver !? { solver.tick(true) }; // prKeep sorts (at most beamWidth states)
		};
		beam.do {|st|
			var total = st[2] + this.prPhrase(ctx, st[0]);
			if( total < bestCost ) { bestCost = total; best = st[0].asArray };
		};
		ctx[\searchNarrowed] = narrowed; // false, or \time (the safety net)
		^[best, bestCost];
	}

	// the index of the state with the largest noisy key (the first one on ties)
	*prWorst {|states|
		var w = 0;
		states.do {|x, i| if( x[3] > states[w][3] ) { w = i } };
		^w
	}

	// the `n` beam states with the lowest value at `key` (3: noisy key, 2: true cost)
	*prKeep {|states, n, key = 3|
		^states.asArray.sort {|a, b| a[key] < b[key] }.keep(n).as(List);
	}

	// pick an index with probability ~ exp(-cost)
	*prPick {|costs, rng|
		var mn = costs.minItem, ws = costs.collect {|c| (mn - c).exp }, sum = ws.sum, r = rng.next * sum, acc = 0;
		ws.do {|w, i|
			acc = acc + w;
			if( r < acc ) { ^i };
		};
		^costs.size - 1;
	}

	// live: choose the next vertical from the previous one only (no look-ahead)
	*prLiveChoose {|ctx, cands, t, prev, path, rng|
		var opts = List.new, costs = List.new;
		cands[t].do {|cand|
			var pc = prev.isNil.if({ 0 }, { this.prPair(ctx, prev, cand, t) });
			if( pc.notNil ) { opts.add(cand); costs.add(cand[2] + pc + this.prHist(ctx, path, cand, t)) };
		};
		if( opts.isEmpty ) {
			cands[t].do {|cand|
				opts.add(cand);
				costs.add(cand[2] + this.prPair(ctx, prev, cand, t, nil, demotedWeight) + this.prHist(ctx, path, cand, t));
			};
		};
		^opts[this.prPick(costs, rng)];
	}


	// ---------------------------------------------------------------- rules

	*prViolation {|rule, step, voices, hard, count|
		^(rule: rule, step: step, voices: voices, hard: hard, count: count,
			text: "step %%: % (%) - %".format(
				step ? "-", voices.notNil.if({ ", voices " ++ voices.join("-") }, { "" }),
				rule, hard.if("hard", "soft"), ruleInfo[rule]
			));
	}

	// single-step rules. Returns the soft cost, or nil if a hard rule is broken
	// (unless `penalty` is given: then hard rules cost `penalty` each).
	*prUnary {|ctx, cand, t, collect, penalty|
		var modes = ctx[\modes], notes = cand[0], meta = cand[1], nv = notes.size;
		var last = ctx[\steps] - 1, kind = ctx[\kind], c = ctx[\cantus], bass = notes[0];
		var cost = 0, hard = false, interior = (t > 0) and: { t < last };
		var hit = {|rule, count = 1, voices|
			var m = modes[rule];
			if( m.notNil ) {
				if( m == \hard ) {
					if( penalty.notNil ) { cost = cost + (penalty * count) } {
						if( collect.isNil ) { ^nil };
						hard = true;
					};
				} { cost = cost + (m * count) };
				collect !? { collect.add(this.prViolation(rule, t, voices, m == \hard, count)) };
			};
		};
		var on = {|rule| modes[rule].notNil };
		var present = notes.collect {|n| n % 12 };

		if( on.(\crossing) ) {
			(nv - 1).do {|k| if( notes[k + 1] < notes[k] ) { hit.(\crossing, 1, [k, k + 1]) } };
		};
		if( on.(\range) ) {
			nv.do {|v|
				var r = ctx[\ranges] !? { ctx[\ranges][v] };
				if( (v != c) and: { r.notNil } and: { (notes[v] < r[0]) or: { notes[v] > r[1] } } ) { hit.(\range, 1, [v]) };
			};
		};
		if( on.(\diatonic) ) {
			nv.do {|v|
				var pc = notes[v] % 12;
				if( (v != c) and: { ctx[\pcs].includes(pc).not } ) {
					if( ((pc == ctx[\fictaPc]) and: { (t == (last - 1)) or: { meta.notNil and: { meta[\ficta] == true } } }).not ) {
						hit.(\diatonic, 1, [v]);
					};
				};
			};
		};
		if( on.(\dissonance) ) {
			(nv - 1).do {|k|
				var v = k + 1;
				if( [0, 3, 4, 7, 8, 9].includes((notes[v] - bass).abs % 12).not ) { hit.(\dissonance, 1, [0, v]) };
				(nv - 1 - v).do {|kk|
					var w = v + 1 + kk;
					if( [1, 2, 10, 11].includes((notes[w] - notes[v]).abs % 12) ) { hit.(\dissonance, 1, [v, w]) };
				};
			};
		};
		if( meta.notNil ) {
			if( on.(\chordTones) ) {
				nv.do {|v| if( (v != c) and: { meta[\pcs].includes(present[v]).not } ) { hit.(\chordTones, 1, [v]) } };
			};
			if( on.(\completeChord) ) {
				meta[\required].do {|pc| if( present.includes(pc).not ) { hit.(\completeChord, 1) } };
			};
			if( on.(\omitFifth) and: { meta[\fifth].notNil } and: { present.includes(meta[\fifth]).not } ) {
				hit.(\omitFifth, 1);
			};
			if( on.(\doubling) ) {
				(meta[\noDouble] ++ (meta[\pcs].includes(ctx[\leadingPc]) and: { kind == \harmonize }).if({ [ctx[\leadingPc]] }, { [] })).do {|pc|
					var n = present.occurrencesOf(pc);
					if( n > 1 ) { hit.(\doubling, n - 1) };
				};
			};
			if( on.(\doubledThird) and: { meta[\third].notNil } ) {
				if( present.occurrencesOf(meta[\third]) > 1 ) { hit.(\doubledThird, 1) };
			};
			if( on.(\inversion) and: { meta[\bassPc].notNil } and: { present[0] != meta[\bassPc] } ) {
				hit.(\inversion, 1, [0]);
			};
			if( on.(\rootPosition) and: { meta[\bassPc].isNil } and: { present[0] != meta[\rootPc] } ) {
				hit.(\rootPosition, (present[0] == meta[\fifth]).if(3, 1) * ((t == 0) or: { t == last }).if(3, 1), [0]);
			};
			if( on.(\startTonic) and: { t == 0 } and: { meta[\degree] != 0 } ) { hit.(\startTonic, 1) };
		};
		if( interior and: { on.(\unison) } ) {
			(nv - 1).do {|k| if( notes[k + 1] == notes[k] ) { hit.(\unison, 1, [k, k + 1]) } };
		};
		if( on.(\spacing) and: { nv > 1 } ) {
			if( nv == 2 ) {
				if( (notes[1] - notes[0]) > 16 ) { hit.(\spacing, 1, [0, 1]) };
			} {
				if( (notes[1] - notes[0]) > 19 ) { hit.(\spacing, 1, [0, 1]) };
				(nv - 2).do {|k| if( (notes[k + 2] - notes[k + 1]) > 12 ) { hit.(\spacing, 1, [k + 1, k + 2]) } };
			};
		};
		if( interior and: { on.(\perfectInterior) } ) {
			(nv - 1).do {|k| if( [0, 7].includes((notes[k + 1] - bass).abs % 12) ) { hit.(\perfectInterior, 1, [0, k + 1]) } };
		};
		if( (t == 0) and: { on.(\startPerfect) } ) {
			case
			{ kind == \cantus } { if( notes[0] != ctx[\tonic] ) { hit.(\startPerfect, 1, [0]) } }
			{ kind == \counterpoint } {
				if( nv == 2 ) {
					if( [0, 7].includes((notes[1] - notes[0]).abs % 12).not ) { hit.(\startPerfect, 1, [0, 1]) };
				};
				if( c.notNil and: { c != 0 } and: { ((notes[c] - bass).abs % 12) != 0 } ) { hit.(\startPerfect, 1, [0, c]) };
			};
		};
		if( (t == last) and: { on.(\finalPerfect) } ) {
			case
			{ kind == \cantus } { if( notes[0] != ctx[\tonic] ) { hit.(\finalPerfect, 1, [0]) } }
			{ kind == \counterpoint } {
				if( present[0] != ctx[\final] ) { hit.(\finalPerfect, 1, [0]) };
				(nv - 1).do {|k|
					var ic = (notes[k + 1] - bass).abs % 12;
					if( (nv == 2).if({ ic != 0 }, { [0, 7, 4].includes(ic).not }) ) { hit.(\finalPerfect, 1, [0, k + 1]) };
				};
			}
			{ kind == \harmonize } {
				if( (meta[\degree] != 0) or: { present[0] != meta[\rootPc] } ) { hit.(\finalPerfect, 1, [0]) };
			};
		};
		^hard.if({ nil }, { cost });
	}

	// two-step rules between verticals a (step t-1) and b (step t)
	*prPair {|ctx, a, b, t, collect, penalty|
		var modes = ctx[\modes], an = a[0], bn = b[0], nv = bn.size;
		var last = ctx[\steps] - 1, kind = ctx[\kind], c = ctx[\cantus], fp = ctx[\fictaPc];
		var cost = 0, hard = false;
		var hit = {|rule, count = 1, voices|
			var m = modes[rule];
			if( m.notNil ) {
				if( m == \hard ) {
					if( penalty.notNil ) { cost = cost + (penalty * count) } {
						if( collect.isNil ) { ^nil };
						hard = true;
					};
				} { cost = cost + (m * count) };
				collect !? { collect.add(this.prViolation(rule, t, voices, m == \hard, count)) };
			};
		};
		var on = {|rule| modes[rule].notNil };
		var stepVoice = {|v|
			(v != c) and: { (kind == \counterpoint) or: { kind == \cantus } or: { v != 0 } }
		};
		var contraryPair = {|i, j|
			c.notNil.if({ (i == c) or: { j == c } }, { (i == 0) and: { j == (nv - 1) } })
		};

		nv.do {|i|
			(nv - 1 - i).do {|k|
				var j = i + 1 + k;
				var ia = (an[j] - an[i]).abs % 12, ib = (bn[j] - bn[i]).abs % 12;
				var mi = bn[i] - an[i], mj = bn[j] - an[j];
				if( (mi != 0) and: { mj != 0 } ) {
					if( (ia == 7) and: { ib == 7 } ) { hit.(\parallelFifths, 1, [i, j]) };
					if( (ia == 0) and: { ib == 0 } ) { hit.(\parallelOctaves, 1, [i, j]) };
					if( mi.sign == mj.sign ) {
						if( ((ib == 0) or: { ib == 7 }) and: { ia != ib } and: { on.(\hiddenPerfects) } ) {
							if( (nv == 2) or: { (i == 0) and: { j == (nv - 1) } and: { mj.abs > 2 } } ) {
								hit.(\hiddenPerfects, 1, [i, j]);
							};
						};
						if( contraryPair.(i, j) ) { hit.(\contraryMotion, 1, [i, j]) };
					};
				};
				if( (j == (i + 1)) and: { on.(\voiceOverlap) } and: { (bn[j] < an[i]) or: { bn[i] > an[j] } } ) {
					hit.(\voiceOverlap, 1, [i, j]);
				};
			};
		};

		nv.do {|v|
			var mv = bn[v] - an[v], amv = mv.abs;
			if( v != c ) {
				if( on.(\badLeaps) ) {
					if( [6, 9, 10, 11].includes(amv) or: { amv > 12 } or: { mv == -8 } ) { hit.(\badLeaps, 1, [v]) };
					if( fp.notNil and: { ((mv == 3) and: { (bn[v] % 12) == fp }) or: { (mv == -3) and: { (an[v] % 12) == fp } } } ) {
						hit.(\badLeaps, 1, [v]);
					};
				};
				if( stepVoice.(v) and: { amv > 2 } ) {
					hit.(\stepwise, case { amv <= 4 } { 1 } { amv <= 7 } { 2 } { amv <= 12 } { 3 } { 4 }, [v]);
				};
				if( mv == 0 ) { hit.(\repeatedNotes, 1, [v]) };
			};
		};

		if( t == last ) {
			if( on.(\cadence) ) {
				case
				{ kind == \cantus } {
					if( an[0] != ctx[\supertonic] ) { hit.(\cadence, 1, [0]) };
				}
				{ kind == \counterpoint } {
					var steps = (ctx[\ficta] and: { fp.notNil }).if({ [1] }, { [1, 2] });
					if( nv.collect {|v| ((bn[v] % 12) == ctx[\final]) and: { steps.includes(bn[v] - an[v]) } }.includes(true).not ) {
						hit.(\cadence, 1);
					};
				}
				{ kind == \harmonize } {
					if( [3, 4, 6].includes(a[1][\degree]).not ) { hit.(\cadence, 1) };
				};
			};
			if( on.(\ficta) and: { fp.notNil } and: { kind == \counterpoint } ) {
				nv.do {|v|
					if( v != c ) {
						if( ((an[v] % 12) == ((ctx[\final] - 2) % 12)) and: { (bn[v] - an[v]) == 2 } ) { hit.(\ficta, 1, [v]) };
						if( ((an[v] % 12) == fp) and: { (bn[v] - an[v]) != 1 } ) { hit.(\ficta, 1, [v]) };
					};
				};
			};
		};

		if( on.(\progression) and: { a[1].notNil } and: { b[1].notNil } and: { a[1][\degree].notNil } ) {
			hit.(\progression, progressionCosts[a[1][\degree]][b[1][\degree]]);
		};

		^hard.if({ nil }, { cost });
	}

	// longer-range soft rules for `cand` at step t, given the previous candidates
	*prHist {|ctx, path, cand, t, collect|
		var modes = ctx[\modes], cost = 0, nv = cand[0].size, c = ctx[\cantus], kind = ctx[\kind], n = path.size;
		var hit = {|rule, count = 1, voices|
			var m = modes[rule];
			if( m.notNil ) {
				if( m != \hard ) { cost = cost + (m * count) };
				collect !? { collect.add(this.prViolation(rule, t, voices, m == \hard, count)) };
			};
		};
		if( (n >= 2) and: { modes[\leapRecovery].notNil } ) {
			nv.do {|v|
				var p2 = path[n - 2][0][v], p1 = path[n - 1][0][v], m1 = p1 - p2, m2 = cand[0][v] - p1;
				if( (v != c) and: { (kind != \voicelead and: { kind != \harmonize }) or: { v != 0 } } ) {
					case
					{ m1.abs >= 5 } {
						if( ((m2.sign == m1.sign.neg) and: { m2.abs <= 2 } and: { m2 != 0 }).not ) { hit.(\leapRecovery, 1, [v]) };
					}
					{ (m1.abs >= 3) and: { m2.abs >= 3 } and: { m1.sign == m2.sign } } { hit.(\leapRecovery, 1, [v]) };
				};
			};
		};
		if( (n >= 2) and: { modes[\oscillation].notNil } ) {
			nv.do {|v|
				if( (v != c) and: { cand[0][v] == path[n - 2][0][v] } and: { cand[0][v] != path[n - 1][0][v] } ) {
					hit.(\oscillation, 1, [v]);
				};
			};
		};
		if( (n >= 3) and: { modes[\parallelThirds].notNil } ) {
			nv.do {|i|
				(nv - 1 - i).do {|k|
					var j = i + 1 + k, run = 0, s = n, imperfect = {|notes| [3, 4, 8, 9].includes((notes[j] - notes[i]).abs % 12) };
					if( imperfect.(cand[0]) ) {
						run = 1;
						while { (s > 0) and: { imperfect.(path[s - 1][0]) } } { run = run + 1; s = s - 1 };
						if( run > 3 ) { hit.(\parallelThirds, 1, [i, j]) };
					};
				};
			};
		};
		^cost;
	}

	// whole-phrase soft rules
	*prPhrase {|ctx, path, collect|
		var modes = ctx[\modes], cost = 0, nv = path[0][0].size, c = ctx[\cantus], m = modes[\climax];
		if( m.notNil and: { (ctx[\kind] == \counterpoint) or: { ctx[\kind] == \cantus } } ) {
			nv.do {|v|
				var line, top, n;
				if( v != c ) {
					line = path.collect {|cand| cand[0][v] };
					top = line.maxItem; n = line.occurrencesOf(top);
					if( (ctx[\kind] == \cantus) and: { (top - ctx[\tonic]) < 5 } ) { n = n + 2 };
					if( n > 1 ) {
						if( m != \hard ) { cost = cost + (m * (n - 1)) };
						collect !? { collect.add(this.prViolation(\climax, nil, [v], m == \hard, n - 1)) };
					};
				};
			};
		};
		^cost;
	}

	// all violations of a path (Array of candidates) under ctx's modes
	*prCheckPath {|ctx, path|
		var list = List.new;
		path.do {|cand, t|
			this.prUnary(ctx, cand, t, list);
			if( t > 0 ) {
				this.prPair(ctx, path[t - 1], cand, t, list);
				this.prHist(ctx, path.keep(t), cand, t, list);
			};
		};
		this.prPhrase(ctx, path, list);
		^list.asArray;
	}


	// ---------------------------------------------------------------- live-coding front end

	// run `kind` for a Sequenceable receiver (instrument or group) and send the voices to it
	*prApply {|receiver, kind, args|
		var members, source, nv, result, assign = List.new, others, order, offset;

		if( receiver.isKindOf(InstrumentGroup) ) {
			members = receiver.dictionary.keys.asArray.sort.collect {|k| receiver.dictionary[k] }
			.select(_.isKindOf(Sequenceable));
			if( members.isEmpty ) { Error("I8THarmony: group % has no instruments".format(receiver.name)).throw };
		};

		if( args[\melody].isKindOf(Sequenceable) ) { source = args[\melody] };

		nv = args[\voices] ?? {
			if( members.notNil ) {
				members.size + ((source.notNil and: { kind != \voicelead }).asInteger)
			} {
				(kind == \counterpoint).if(2, 4)
			}
		};
		if( (nv > 4) or: { nv < 2 } ) {
			"I8THarmony: % supports 2-4 voices; using %".format(kind, nv.clip(2, 4)).warn;
			nv = nv.clip(2, 4);
		};

		args = args.copy;
		args[\voices] = nv;
		args[\context] = args[\context] ?? { receiver };
		result = this.run(kind, args);
		if( result.isNil ) { ^nil }; // refused (R14), already warned; the receiver keeps its notes

		// voices are absolute (semitones above C): compensate the octave difference to the source track
		// and the target's key root (which `.note` adds to numbers)
		offset = {|target|
			var so = source !? { source.tryPerform(\octave) }, to = target.tryPerform(\octave);
			var root = target.tryPerform(\keyRoot);
			(so.isNumber and: { to.isNumber }).if({ (so - to) * 12 }, { 0 })
			- (root.isNumber.if({ root }, { 0 }))
		};
		others = (0..(nv - 1)).reject {|v| v == result.cantusIndex };
		if( members.notNil ) {
			order = (source.isNil and: { result.cantusIndex.notNil }).if({ [result.cantusIndex] ++ others }, { others });
			members.do {|m, i| if( i < order.size ) { assign.add([m, [order[i]], offset.(m)]) } };
			if( members.size > order.size ) {
				"I8THarmony: % has more instruments than voices; the last ones are left alone".format(receiver.name).warn;
			};
		} {
			assign.add([receiver, others, offset.(receiver)]);
		};

		result.receiver = receiver;
		result.assign = assign.asArray;
		if( source.notNil ) { args[\melody] = source };
		result.args = args;
		idCounter = idCounter + 1;
		result.id = idCounter;
		result.apply;
		this.historyFor(receiver).add(result);
		if( post ) { result.summary.postln };
		^result;
	}

}
