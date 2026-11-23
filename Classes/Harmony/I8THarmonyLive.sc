// Live (stochastic) mode: the counterpoint voices choose each vertical at play time,
// from rule-weighted probabilities given what was played on the previous step.
// No look-ahead, so cadences are best-effort. The melody stays fixed.
//
// The voices are sent as Events whose `val` is an I8THarmonyLiveNote: the instrument turns it
// into a number (parseNote -> asFloat) when the step plays, which is when the choice is made.
I8THarmonyLive : I8THarmonyResult {

	var <cands, rng, <played, <>maxPlayed = 2048;
	var curStep, curBeats, current, path, keep, strictModes;

	// nil when the request is refused as too large (R14, already warned)
	*newFrom {|job, args, seed, rng|
		^super.new.initLive(job, args, seed, rng);
	}

	initLive {|job, args_, seed_, rng_|
		var relaxedList = List.new, levels;
		kind = job[\kind];
		ctx = job[\ctx];
		args = args_;
		seed = seed_;
		rng = rng_;
		scale = job[\scale];
		cantusIndex = job[\cantus];
		keep = job[\keep];
		this.prRhythm(job[\events]);

		// every step needs at least one candidate: relax single-step rules if needed
		levels = [[], I8THarmony.tiers[2], I8THarmony.tiers[1], I8THarmony.tiers[0]];
		strictModes = ctx[\modes].copy;
		ctx[\refusal] = nil;
		levels.do {|level|
			var opts;
			if( ctx[\refusal].isNil and: { cands.isNil or: { cands.any(_.isEmpty) } } ) {
				relaxedList.addAll(I8THarmony.prDemote(ctx[\modes], level));
				opts = job[\options].value(ctx);
				// R14: refusal rules 1 and 2 of the phrase mode, from the option sizes (plan §3.2). Rule 3
				// bounds the search, and live mode runs none, so it does not apply here.
				ctx[\refusal] = I8THarmony.prCheckSizes(ctx, opts, false);
				if( ctx[\refusal].isNil ) { cands = I8THarmony.prBuild(ctx, opts) };
			};
		};
		// refused up front like the phrase mode, at any level: warn, nothing is sent
		if( ctx[\refusal].notNil ) { ^I8THarmony.prRefuse(ctx) };
		ctx[\searchModes] = ctx[\modes];
		relaxed = relaxedList.asArray;
		if( relaxed.notEmpty ) { "I8THarmony live: relaxed %".format(relaxed).warn };

		played = List.new;
		path = List.new;
		voices = job[\nv].collect {|v|
			job[\events].collect {|e, s|
				var k = keep.indexOf(s);
				case
				{ k.isNil } { \r }
				{ v == cantusIndex } { e[\val] }
				{ I8THarmonyLiveNote(this, v, k) }
			}
		};
		hits = [];
		violations = [];
	}

	// Events for voice k; counterpoint voices carry live notes
	events {|k, offset = 0|
		^voices[k].collect {|n, s|
			var val = case
			{ n.isKindOf(I8THarmonyLiveNote) } { I8THarmonyLiveNote(this, n.voice, n.step, offset) }
			{ n.isNumber } { n + offset }
			{ n };
			this.prEvent(val, s)
		};
	}

	chords {|which, offset = 0|
		which = which ?? { (0..(voices.size - 1)) };
		^durations.collect {|d, s|
			var notes = which.collect {|v| voices[v][s] };
			this.prEvent(notes.every {|n| n.isNumber or: { n.isKindOf(I8THarmonyLiveNote) } }.if({
				notes.collect {|n| n.isNumber.if({ n + offset }, { I8THarmonyLiveNote(this, n.voice, n.step, offset) }) }
			}, { \r }), s)
		};
	}

	// the note voice `v` plays at (non-rest) step k. A new vertical is chosen once per step:
	// when the step changes, or (inside the sequencer) when the logical time moves on.
	noteAt {|v, k|
		var now = thisThread.isKindOf(Routine).if({ thisThread.beats }, { nil });
		if( current.isNil or: { k != curStep } or: { now.notNil and: { curBeats.notNil } and: { (now - curBeats).abs > 0.001 } } ) {
			this.advance(k);
			curBeats = now;
		};
		^current[0][v];
	}

	// choose the vertical for step k from the previous one
	advance {|k|
		var prev = (k == 0 or: { current.isNil } or: { k != ((curStep ? -1) + 1) }).if({ nil }, { current });
		if( prev.isNil ) { path = List.new };
		// prev is nil at the start of a pass (or after a jump): then only single-step rules apply
		current = I8THarmony.prLiveChoose(ctx, cands, k, prev, path, rng);
		curStep = k;
		path.add(current);
		if( path.size > 4 ) { path.removeAt(0) };
		played.add([k, current]);
		if( played.size > maxPlayed ) { played.removeAt(0) };
		^current;
	}

	// run the phrase `passes` times without the sequencer (for testing / previewing)
	simulate {|passes = 10|
		passes.do { ctx[\steps].do {|k| this.advance(k) } };
		^this.stats;
	}

	// the last complete pass as plain voices (\r for rests), or nil
	lastPass {
		var start = played.size - ctx[\steps], pass;
		if( start < 0 ) { ^nil };
		pass = played.copyRange(start, played.size - 1);
		if( pass.collect(_[0]) != (0..(ctx[\steps] - 1)) ) { ^nil };
		^voices.collect {|line, v|
			line.collect {|n, s| var k = keep.indexOf(s); k.isNil.if({ \r }, { pass[k][1][0][v] }) }
		};
	}

	// rule statistics over what has been played (strict rule set)
	stats {
		var list = List.new, steps = 0, clean = 0, prev, byRule = (), result, sctx;
		sctx = ctx.copy;
		sctx[\modes] = strictModes;
		played.do {|entry|
			var k = entry[0], cand = entry[1], before = list.size, hard;
			I8THarmony.prUnary(sctx, cand, k, list);
			if( prev.notNil and: { prev[0] == (k - 1) } ) {
				I8THarmony.prPair(sctx, prev[1], cand, k, list);
			};
			hard = list.copyRange(before, list.size - 1).select(_[\hard]);
			hard.do {|h| byRule[h[\rule]] = (byRule[h[\rule]] ? 0) + 1 };
			steps = steps + 1;
			if( hard.isEmpty ) { clean = clean + 1 };
			prev = entry;
		};
		result = (steps: steps, cleanSteps: clean, cleanRatio: (steps > 0).if({ clean / steps }, { 1 }),
			violations: byRule);
		^result;
	}

	ok { ^this.stats[\cleanSteps] == this.stats[\steps] }

	summary {
		var st = this.stats;
		^"% live #% · %% voices · % steps · seed % · played % steps, % clean".format(
			kind, id ? "-", scale !? { scale[\name] ++ " · " } ? "", voices.size, this.steps, seed,
			st[\steps], "%\\%".format((st[\cleanRatio] * 100).round(0.1))
		);
	}

	report {
		var st = this.stats, str = this.summary ++ "\n";
		st[\violations].keysValuesDo {|r, n| str = str ++ "  ! % x%\n".format(r, n) };
		str.postln;
		^str;
	}
}


// A note that is decided when it is played (see I8THarmonyLive).
I8THarmonyLiveNote {
	var <conductor, <voice, <step, <offset;

	*new {|conductor, voice, step, offset = 0|
		^super.newCopyArgs(conductor, voice, step, offset);
	}

	value { ^conductor.noteAt(voice, step) + offset }
	asFloat { ^this.value.asFloat }
	asInteger { ^this.value.asInteger }
	isRest { ^false }

	printOn {|stream| stream << "live(v" << voice << "@" << step << ")" }
}
