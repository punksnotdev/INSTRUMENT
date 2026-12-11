// Tests for I8THarmony (counterpoint, voice leading, harmonization, live mode, API).
// Pure language: no server is booted or contacted. The API tests use a real Sequencer with a
// stand-in `main` (its own TempoClock and a server stub that only runs bundle functions).
// Run headless: QT_QPA_PLATFORM=offscreen sclang Tests/Harmony/runHarmonyTests.scd
TestI8THarmony : UnitTest {

	classvar <fux = "D F E D G F A G F E D";
	classvar <major = "C E F G E A G E F E D C";
	classvar <aeolian = "A C B D C E F E D C B A";
	classvar clock; // one clock for all API tests, never stopped (stopping clocks right before exit can crash sclang)

	var fakeMain, sequencer, wasPosting;

	setUp {
		wasPosting = I8THarmony.post;
		I8THarmony.post = false;
	}

	tearDown {
		I8THarmony.post = wasPosting;
		fakeMain = nil;
	}

	// ------------------------------------------------------------ helpers

	// independent of I8THarmony's own rule code: parallel/contrary perfects, dissonance against the bass,
	// voice ranges. `voices` low -> high, rests skipped.
	independentCheck {|voices, ranges|
		var keep = (0..(voices[0].size - 1)).select {|s| voices.every {|v| v[s].isNumber } };
		var vs = voices.collect {|v| v[keep] }, problems = List.new, n = keep.size;
		n.do {|s|
			(vs.size - 1).do {|k|
				var ic = (vs[k + 1][s] - vs[0][s]).abs % 12;
				if( [1, 2, 5, 6, 10, 11].includes(ic) ) { problems.add("dissonance step % voice %: ic %".format(s, k + 1, ic)) };
			};
			ranges !? {
				vs.do {|v, i| if( (v[s] < ranges[i][0]) or: { v[s] > ranges[i][1] } ) { problems.add("range step % voice %".format(s, i)) } };
			};
			if( s > 0 ) {
				vs.size.do {|i|
					(vs.size - 1 - i).do {|kk|
						var j = i + 1 + kk;
						var a = (vs[j][s - 1] - vs[i][s - 1]).abs % 12, b = (vs[j][s] - vs[i][s]).abs % 12;
						var moved = (vs[i][s] != vs[i][s - 1]) and: { vs[j][s] != vs[j][s - 1] };
						if( moved and: { a == b } and: { (a == 0) or: { a == 7 } } ) {
							problems.add("parallel % step % voices %-%".format(a, s, i, j));
						};
					};
				};
			};
		};
		^problems;
	}

	assertClean {|r, label|
		var indep = this.independentCheck(r.voices, r.ctx[\ranges]);
		this.assert(r.violations.isEmpty, "% : no rule violations %".format(label, r.violations.collect(_[\text])), false);
		this.assert(r.relaxed.isEmpty, "% : nothing relaxed %".format(label, r.relaxed), false);
		this.assert(indep.isEmpty, "% : independent check %".format(label, indep), false);
		^(r.violations.isEmpty and: { indep.isEmpty });
	}

	makeMain {
		fakeMain = (
			clock: clock ?? { clock = TempoClock.new(2) },
			server: (latency: 0.05, makeBundle: {|self, latency, func| func.value })
		);
		sequencer = Sequencer.new(fakeMain);
		fakeMain[\sequencer] = sequencer;
	}

	makeInstrument {|name|
		var inst = I8TInstrument.new;
		inst.name = name;
		inst.setupSequencer(sequencer);
		^inst;
	}

	noteEvents {|inst|
		^sequencer.sequencerTracks[inst.name].parameterTracks[\note].newSequenceInfo.asArray;
	}

	// ------------------------------------------------------------ counterpoint

	test_fuxDorian_allVoiceCounts_aboveBelowMiddle {
		var all = true;
		[2, 3, 4].do {|nv|
			[\below, \above, \middle].do {|cp|
				4.do {|seed|
					var r = I8THarmony.counterpoint(fux, nv, cantus: cp, seed: seed);
					all = all and: { this.assertClean(r, "fux % voices cantus % seed %".format(nv, cp, seed)) };
				};
			};
		};
		this.assert(all, "Fux D-dorian: zero violations for 2-4 voices, cantus below/above/middle");
	}

	test_fuxDorian_twoVoices_classicShape {
		var r = I8THarmony.counterpoint(fux, 2, seed: 11), cp = r.voices[1], cf = r.voices[0];
		this.assertEquals(r.scale[\name], "D dorian", "scale inferred as D dorian");
		this.assert([0, 7].includes((cp[0] - cf[0]).abs % 12), "starts on a perfect consonance");
		this.assertEquals((cp.last - cf.last).abs % 12, 0, "ends on unison/octave");
		this.assertEquals(cp[cp.size - 2] % 12, 1, "penultimate is the raised leading tone C#");
		this.assertEquals(cp.last - cp[cp.size - 2], 1, "leading tone resolves up");
	}

	test_otherCantus_majorAndAeolian {
		var all = true;
		[major, aeolian].do {|m|
			[2, 3, 4].do {|nv|
				[\below, \above].do {|cp|
					3.do {|seed|
						all = all and: { this.assertClean(I8THarmony.counterpoint(m, nv, cantus: cp, seed: seed), "% %v %".format(m, nv, cp)) };
					};
				};
			};
		};
		this.assert(all, "major and aeolian cantus: zero violations");
	}

	test_rangesAreRespected {
		var r = I8THarmony.counterpoint(fux, 3, ranges: [[9, 21], [17, 31]], seed: 3);
		this.assertClean(r, "explicit ranges");
		this.assert(r.voices[1].every {|n| (n >= 9) and: { n <= 21 } }, "voice 1 inside [9, 21]");
		this.assert(r.voices[2].every {|n| (n >= 17) and: { n <= 31 } }, "voice 2 inside [17, 31]");
	}

	test_seed_sameSeedSameResult_differentSeedsDiffer {
		var a = I8THarmony.counterpoint(fux, 3, seed: 1234);
		var b = I8THarmony.counterpoint(fux, 3, seed: 1234);
		var others = (1..6).collect {|s| I8THarmony.counterpoint(fux, 3, seed: s).voices };
		this.assertEquals(a.voices, b.voices, "same seed -> same voices");
		this.assertEquals(a.seed, 1234, "result keeps its seed");
		this.assertEquals(a.input, fux, "result keeps its input");
		this.assert(others.asSet.size > 1, "different seeds give different results");
		this.assert(I8THarmony.counterpoint(fux).seed.isNumber, "random seed is recorded");
	}

	test_restsPassThroughToAllVoices {
		var r = I8THarmony.counterpoint("D F r E:2 D", 3, seed: 1);
		r.voices.do {|v| this.assertEquals(v[2], \r, "rest at step 2") };
		this.assertEquals(r.events(1)[3][\duration], 2.0, "durations follow the melody");
		this.assertClean(r, "melody with a rest");
	}

	test_inputFormats {
		var names = I8THarmony.counterpoint("D F E D", seed: 1).melody;
		var numbers = I8THarmony.counterpoint([2, 5, 4, 2], seed: 1).melody;
		var degrees = I8THarmony.counterpoint([0, 2, 1, 0], scale: "D dorian", degrees: true, seed: 1).melody;
		var octaves = I8THarmony.counterpoint("D5 C5 E5 D5", seed: 1).melody;
		this.assertEquals(names, [2, 5, 4, 2], "note names");
		this.assertEquals(numbers, [2, 5, 4, 2], "semitone array");
		this.assertEquals(degrees, [2, 5, 4, 2], "scale degrees in D dorian");
		this.assertEquals(octaves, [14, 12, 16, 14], "note names with octaves");
	}

	test_scaleAndKeyResolution {
		this.assertEquals(I8THarmony.resolveScale("D dorian")[\name], "D dorian");
		this.assertEquals(I8THarmony.resolveScale(\dorian, "E")[\name], "E dorian");
		this.assertEquals(I8THarmony.resolveScale(nil, "Dm")[\name], "D natural minor");
		this.assertEquals(I8THarmony.resolveScale(nil, "Bb")[\name], "Bb major");
		this.assertEquals(I8THarmony.resolveScale(Scale.phrygian, 4)[\name], "E phrygian");
		this.assertEquals(I8THarmony.resolveScale(nil, nil, [0, 4, 5, 7, 4, 9, 7, 4, 5, 4, 2, 0])[\name], "C ionian", "infer major");
		this.assertEquals(I8THarmony.resolveScale(nil, nil, [9, 0, 11, 9])[\name], "A aeolian", "infer minor");
	}

	test_fictaCanBeTurnedOff {
		var r = I8THarmony.counterpoint(fux, 2, ficta: false, seed: 11);
		this.assert(r.voices.flat.select(_.isNumber).every {|n| [1, 6, 8].includes(n % 12).not }, "no C#, F#, G# without ficta");
		this.assertClean(r, "ficta: false");
	}

	test_phrygianHasNoFicta {
		var r = I8THarmony.counterpoint("E C D C A A G E F E", 2, seed: 2);
		this.assertEquals(r.scale[\name], "E phrygian");
		this.assert(r.voices[1].every {|n| n % 12 != 3 }, "no D# in phrygian");
		this.assertClean(r, "phrygian");
	}

	// ------------------------------------------------------------ generation

	test_cantusGeneration_followsFuxRules {
		8.do {|seed|
			var r = I8THarmony.cantus(10, \dorian, seed: seed), v = r.voices[0];
			var moves = v.differentiate.drop(1);
			this.assertEquals(v.first, 2, "starts on D");
			this.assertEquals(v.last, 2, "ends on D");
			this.assertEquals(v[v.size - 2], 4, "2-1 ending");
			this.assert(moves.every {|m| (m != 0) and: { [6, 9, 10, 11].includes(m.abs).not } and: { m.abs <= 12 } }, "no repeats or bad leaps %".format(v));
			this.assert(v.occurrencesOf(v.maxItem) == 1, "single climax %".format(v));
			this.assert(r.violations.isEmpty, "no violations");
		};
	}

	test_generateCantusAndCounterpoint {
		var r = I8THarmony.counterpoint(nil, 3, length: 9, seed: 7);
		this.assertEquals(r.steps, 9, "generated cantus has the requested length");
		this.assertEquals(r.melody, r.args[\generatedCantus], "melody is the generated cantus");
		this.assertClean(r, "generated");
		this.assertEquals(I8THarmony.counterpoint(nil, 3, length: 9, seed: 7).voices, r.voices, "reproducible");
	}

	// ------------------------------------------------------------ voice leading / harmonize

	test_voicelead_progressions {
		var progs = [
			[C(0, \M), C(5, \M), C(7, \M), C(0, \M)],
			[C(0, \m), C(5, \m), C(7, \M7), C(8, \M), C(2, \dim), C(7, \M), C(0, \m)],
			[C(0, \M), C(9, \m), C(2, \m7), C(7, \M7), C(0, \M)]
		];
		progs.do {|p, i|
			[3, 4].do {|nv|
				var r = I8THarmony.voicelead(p, nv, seed: i);
				var indep = this.independentCheck(r.voices).reject {|s| s.beginsWith("dissonance") };
				this.assert(r.violations.isEmpty, "progression % (%v): no violations %".format(i, nv, r.violations.collect(_[\text])), false);
				this.assert(indep.isEmpty, "progression % (%v): no parallels %".format(i, nv, indep), false);
				r.voices.flop.do {|notes, s|
					var pcs = p[s].chord.collect {|n| n % 12 };
					this.assert(notes.every {|n| pcs.includes(n % 12) }, "step %: chord tones only".format(s), false);
				};
			};
		};
		this.assert(true, "voicelead progressions checked");
	}

	test_voicelead_explicitInversionIsKept_nilIsFree {
		var r = I8THarmony.voicelead([C(0, \M, 1), C(5, \M, 2), C(7, \M, 0), C(0, \M)], seed: 1);
		this.assertEquals(r.voices[0][0] % 12, 4, "C/E: bass E");
		this.assertEquals(r.voices[0][1] % 12, 0, "F/C: bass C");
		this.assertEquals(r.voices[0][2] % 12, 7, "explicit root position G: bass G");
		this.assert(C(0, \M).inversion.isNil, "C() without inversion leaves it free");
		this.assertEquals(C(0, \M).chord, [0, 4, 7, 12], "C() without inversion still plays root position");
		this.assertEquals(C(0, [4, 7, 11]).chord, [0, 4, 7, 11], "custom intervals (docs example)");
	}

	test_harmonize_majorAndMinor {
		var a = I8THarmony.harmonize("E D C D E E E D D E G G E D C", seed: 1);
		var b = I8THarmony.harmonize("A B C B A G# A", key: "Am", seed: 1);
		[a, b].do {|r, i|
			var indep = this.independentCheck(r.voices).reject {|s| s.beginsWith("dissonance") };
			this.assert(r.violations.isEmpty, "harmonize %: no violations %".format(i, r.violations.collect(_[\text])));
			this.assert(indep.isEmpty, "harmonize %: no parallels %".format(i, indep));
			this.assertEquals(r.voices.last, r.melody, "melody is the top voice");
			this.assertEquals(r.voices[0].last % 12, r.scale[\root], "ends with the tonic in the bass");
		};
	}

	// ------------------------------------------------------------ rule checker / overrides

	test_checker_catchesKnownBadExamples {
		var has = {|voices, rule, args|
			I8THarmony.performKeyValuePairs(\check, [\voices, voices] ++ (args ? [])).any {|v| v[\rule] == rule and: { v[\hard] } }
		};
		this.assert(has.([[0, 2, 0], [7, 9, 12]], \parallelFifths), "parallel fifths");
		this.assert(has.([[0, 2, 0], [12, 14, 16]], \parallelOctaves), "parallel octaves");
		this.assert(has.([[12, 5], [24, 29]], \parallelOctaves), "contrary octaves");
		this.assert(has.([[0, 0, 0], [12, 14, 12]], \dissonance), "major second against the bass");
		this.assert(has.([[0, 0, 0], [12, 17, 12]], \dissonance), "fourth against the bass");
		this.assert(has.([[0, 2, 0], [4, 9, 12]], \hiddenPerfects), "hidden fifth (similar motion into a 5th)");
		this.assert(has.([[0, 2, 0], [9, 3, 12]], \badLeaps, [\cantus, 0]), "tritone leap");
		this.assert(has.([[0, 5, 4, 2, 0], [4, 7, 7, 11, 12]], \cadence, [\cantus, 0, \scale, "C major"]).not, "proper cadence passes");
		this.assert(has.([[2, 4, 2], [9, 7, 14]], \cadence, [\cantus, 0, \scale, "D dorian"]), "missing cadence");
		this.assert(has.([[7, 9, 12], [0, 4, 0]], \crossing).not, "voices are sorted (low -> high) before checking");
		this.assert(has.([[0, 4, 7], [7, 9, 4]], \crossing), "voice crossing");
		this.assert(I8THarmony.check(I8THarmony.counterpoint(fux, 3, seed: 5).voices, cantus: 0, scale: "D dorian").select(_[\hard]).isEmpty,
			"generated output passes the public checker");
	}

	test_overrides_takeEffect {
		var fifths = {|r| r.hits.count {|h| h[\rule] == \parallelFifths } };
		var r = I8THarmony.counterpoint(fux, 2, rules: (parallelFifths: -10, perfectInterior: false), seed: 1);
		var bad = [[0, 2, 0], [7, 9, 12]];
		this.assert(fifths.(r) > 0, "a negative weight asks for parallel fifths (% found)".format(fifths.(r)));
		this.assert(I8THarmony.check(bad, rules: (parallelFifths: false)).any {|v| v[\rule] == \parallelFifths }.not,
			"parallelFifths: false -> not reported");
		this.assert(I8THarmony.check(bad, rules: (parallelFifths: \soft)).any {|v| v[\rule] == \parallelFifths and: { v[\hard].not } },
			"parallelFifths: \\soft -> reported as soft");
		this.assert(I8THarmony.counterpoint(fux, 2, rules: (stepwise: 0, leapRecovery: false), seed: 1).ctx[\modes][\stepwise].isNil,
			"weight 0 turns a rule off");
		this.assert(I8THarmony.counterpoint(fux, 2, rules: (unison: \hard), seed: 1).ctx[\modes][\unison] == \hard,
			"a soft rule can be made hard");
	}

	test_strictness_and_relaxation {
		var r = I8THarmony.counterpoint(fux, 2, strictness: 0.5, seed: 1);
		var impossible;
		this.assert(r.ctx[\modes][\cadence] != \hard, "strictness 0.5 turns tier-2 rules into penalties");
		this.assert(r.ctx[\modes][\parallelFifths] == \hard, "strictness 0.5 keeps the core rules hard");
		// a counterpoint voice squeezed into one note cannot follow the rules: relax and still answer
		impossible = I8THarmony.counterpoint(fux, 2, ranges: [[9, 9]], seed: 1);
		this.assert(impossible.relaxed.notEmpty, "relaxed rules are reported");
		this.assertEquals(impossible.voices[1].size, 11, "a best attempt is returned");
		this.assert(impossible.violations.notEmpty, "the broken rules are listed");
	}

	// ------------------------------------------------------------ live mode

	test_liveMode_mostlyRuleAbiding {
		var stats = [2, 3, 4].collect {|nv|
			var live = I8THarmony.counterpoint(fux, nv, mode: \live, seed: nv);
			var st = live.simulate(40);
			"  live % voices: % of % steps clean, violations %".format(nv, st[\cleanSteps], st[\steps], st[\violations]).postln;
			st
		};
		stats.do {|st| this.assert(st[\cleanRatio] >= 0.85, "live mode clean ratio % >= 0.85".format(st[\cleanRatio].round(0.001))) };
	}

	test_liveMode_notesAreChosenAtPlayTime {
		var live = I8THarmony.counterpoint(fux, 2, mode: \live, seed: 1);
		var ev = live.events(1), passes;
		this.assert(ev[0][\val].isKindOf(I8THarmonyLiveNote), "voice events carry live notes");
		this.assertEquals(live.events(0).collect(_[\val]), [2, 5, 4, 2, 7, 5, 9, 7, 5, 4, 2], "melody stays fixed");
		passes = 6.collect { ev.collect {|e| e[\val].asFloat } };
		this.assert(passes.every {|p| p.every(_.isNumber) }, "live notes become numbers");
		this.assert(passes.asSet.size > 1, "each pass is chosen anew");
		this.assert(live.lastPass.notNil, "the last pass can be inspected");
		// contract with the note pipeline: parseNote falls back to asFloat for non-strings
		this.assert(I8TInstrument.new.parseNote(ev[0][\val]).isNumber, "I8TInstrument:parseNote resolves a live note");
	}

	// ------------------------------------------------------------ live-coding API

	test_api_instrumentAgainstTrack {
		var cantus, alto, r, events;
		this.makeMain;
		cantus = this.makeInstrument(\cantusT);
		alto = this.makeInstrument(\altoT);
		cantus.note(fux);
		r = alto.counterpoint(cantus, seed: 5);
		events = this.noteEvents(alto);
		this.assertEquals(events.size, 11, "alto got 11 notes");
		this.assertEquals(events.collect(_[\val]), r.voices[1], "alto plays the counterpoint voice");
		this.assertEquals(r.melody, [2, 5, 4, 2, 7, 5, 9, 7, 5, 4, 2], "melody read from the cantus track");
		this.assertClean(r, "instrument vs track");
	}

	test_api_octaveCompensation {
		var cantus, alto, r;
		this.makeMain;
		cantus = this.makeInstrument(\cantusO);
		alto = this.makeInstrument(\altoO);
		cantus.octave = 5;
		cantus.note(fux);
		r = alto.counterpoint(cantus, seed: 5);
		this.assertEquals(this.noteEvents(alto).collect(_[\val]), r.voices[1] + 12, "alto at octave 4 is shifted up to match a cantus at octave 5");
	}

	test_api_severalVoicesOnOneInstrumentBecomeChords {
		var cantus, pad, r, events;
		this.makeMain;
		cantus = this.makeInstrument(\cantusC);
		pad = this.makeInstrument(\padC);
		cantus.note(fux);
		r = pad.counterpoint(cantus, voices: 3, seed: 2);
		events = this.noteEvents(pad);
		this.assert(events.every {|e| e[\val].isArray and: { e[\val].size == 2 } }, "chords of the 2 counterpoint voices");
	}

	test_api_groupSpreadsMelodyAndVoices {
		var g, a, b, c, r;
		this.makeMain;
		a = this.makeInstrument(\gA); b = this.makeInstrument(\gB); c = this.makeInstrument(\gC);
		g = InstrumentGroup.new;
		g.put(\v2, b); g.put(\v1, a); g.put(\v3, c);
		r = g.counterpoint("D F E D G F A G F E D", seed: 3);
		this.assertEquals(r.numVoices, 3, "3 members -> melody + 2 voices");
		this.assertEquals(this.noteEvents(a).collect(_[\val]), r.melody, "first member (by key) plays the melody");
		this.assertEquals(this.noteEvents(b).collect(_[\val]), r.counterpoints[0], "second member: lower counterpoint");
		this.assertEquals(this.noteEvents(c).collect(_[\val]), r.counterpoints[1], "third member: upper counterpoint");
		r = g.voicelead([(val: C(0, \M), duration: 2), C(5, \M), C(7, \M), C(0, \M)], seed: 1);
		this.assertEquals(this.noteEvents(a).collect(_[\duration]), [2.0, 1.0, 1.0, 1.0], "voicelead durations");
		this.assertEquals(this.noteEvents(a).collect(_[\val]), r.voices[0], "voicelead: first member gets the bass");
		r = g.harmonize("E D C D C", seed: 1);
		this.assertEquals(this.noteEvents(a).collect(_[\val]), r.melody, "harmonize: first member gets the melody");
	}

	test_api_historyRecallNext {
		var alto, r1, r2, r3, h;
		this.makeMain;
		alto = this.makeInstrument(\altoH);
		r1 = alto.counterpoint(fux, seed: 1);
		r2 = alto.counterpoint(fux, seed: 2);
		h = alto.harmony;
		this.assertEquals(h.size, 2, "two results stored");
		this.assertEquals(h.last, r2, "latest is last");
		this.assertEquals(h.at(-1), r1, "relative access");
		this.assertEquals(h.at(r1.id), r1, "access by id");
		h.recall(r1.id);
		this.assertEquals(this.noteEvents(alto).collect(_[\val]), r1.voices[1], "recall re-sends an older result");
		r3 = h.next;
		this.assertEquals(h.size, 3, "next adds a new result");
		this.assert(r3.seed != r2.seed, "next uses a new seed");
		this.assertEquals(r3.input, fux, "next keeps the input");
		r3.speed(2);
		this.assertEquals(this.noteEvents(alto).first[\duration], 0.5, "speed is forwarded to the pattern");
		this.assertEquals(h.next.playSpeed, 2, "speed is kept by next");
		this.assertEquals(this.noteEvents(alto).first[\duration], 0.5, "speed re-applied after next");
		25.do {|i| alto.counterpoint(fux, seed: i) };
		this.assertEquals(h.size, I8THarmony.historySize, "history is capped");
	}

	test_api_generateAndLiveOnGroup {
		var g, a, b, r;
		this.makeMain;
		a = this.makeInstrument(\lA); b = this.makeInstrument(\lB);
		g = InstrumentGroup.new;
		g.put(\a, a); g.put(\b, b);
		r = g.counterpoint(length: 8, seed: 4);
		this.assertEquals(this.noteEvents(a).size, 8, "generated cantus sent to the first member");
		r = g.counterpoint(fux, mode: \live, seed: 4);
		this.assert(this.noteEvents(b).every {|e| e[\val].isKindOf(I8THarmonyLiveNote) }, "live notes sent to the second member");
	}

	// R14: oversized requests are refused up front (before building the candidates). The refusal
	// warns and returns nil, in phrase and in live mode; it never throws into the live session.
	test_R14_oversizedRequestIsRefusedFast {
		var wide = [[-24, 12], [-12, 24], [0, 36], [12, 48]];
		[\phrase, \live].do {|mode|
			var t0 = Main.elapsedTime, res, err;
			#res, err = I8TGuard.run({ I8THarmony.counterpoint(fux, 4, strictness: 0, ranges: wide, seed: 1, mode: mode) });
			this.assert(err.isNil, "%: no error thrown (%)".format(mode, err !? { err.errorString }));
			this.assert(res.isNil, "%: refused, nothing returned (%)".format(mode, res.class));
			this.assert((Main.elapsedTime - t0) < 2, "%: refused before searching (% s)".format(mode, (Main.elapsedTime - t0).round(0.01)));
		};
	}

	// R14: a refused request sent to an instrument leaves its notes alone, and does not throw
	test_R14_refusalOnInstrumentKeepsNotes {
		var alto, before, res, err;
		this.makeMain;
		alto = this.makeInstrument(\r14alto);
		alto.counterpoint(fux, seed: 1);
		before = this.noteEvents(alto).collect {|e| e[\val] };
		[\phrase, \live].do {|mode|
			#res, err = I8TGuard.run({ alto.counterpoint(fux, 4, strictness: 0, ranges: [[-24, 12], [-12, 24], [0, 36], [12, 48]], seed: 1, mode: mode) });
			this.assert(err.isNil and: { res.isNil }, "%: refused quietly (% %)".format(mode, res.class, err !? { err.errorString }));
			this.assertEquals(this.noteEvents(alto).collect {|e| e[\val] }, before, "%: the instrument keeps its notes".format(mode));
		};
	}

	// ------------------------------------------------------------ note names: one source of truth

	// I8THarmony reads note strings exactly as I8TScale.parseNote (the instruments' parser) does: every
	// name, upper and lower case, no octave and octaves -1..10, in melodies and in comma chords.
	// Before, harmony had its own table with one-digit octaves: c-1 was 0 and C10 was -48.
	test_noteNamesAgreeWithI8TScale {
		var names = ["Cb", "C", "C#", "Db", "D", "D#", "Eb", "E", "E#", "Fb", "F", "F#", "Gb", "G", "G#", "Ab", "A", "A#", "Bb", "B", "B#"];
		var strs = List.new, bad, chord, melody;
		names.do {|n|
			[n, n[0].toLower.asString ++ n.drop(1)].do {|nn|
				strs.add(nn);
				(-1..10).do {|o| strs.add(nn ++ o.asString) };
			};
		};
		bad = strs.reject {|x| I8THarmony.parseNote(x) == I8TScale.parseNote(x) };
		this.assertEquals(bad.size, 0, "% names agree, differ: %".format(strs.size,
			bad.keep(8).collect {|x| "% harmony % scale %".format(x, I8THarmony.parseNote(x), I8TScale.parseNote(x)) }));
		this.assertEquals(I8THarmony.parseNote(\Eb3), I8TScale.parseNote(\Eb3), "a Symbol");
		this.assertEquals(I8THarmony.parseNote(3.5), 3.5, "a number passes through");
		chord = "c-1,f#-1,G10,bb3";
		this.assertEquals(I8THarmony.prChordNotes(chord), chord.split($,).collect {|x| I8TScale.parseNote(x) }, "a comma chord");
		this.assertEquals(I8THarmony.prNoteValue(chord, nil), chord.split($,).collect {|x| I8TScale.parseNote(x) }.maxItem, "a comma chord in a melody: its top note");
		melody = I8THarmony.parseMelody(["c-1", "C10", "f#-1"]).collect(_[\val]);
		this.assertEquals(melody, ["c-1", "C10", "f#-1"].collect {|x| I8TScale.parseNote(x) }, "melody notes");
	}

	// ------------------------------------------------------------ R14 planned work limit (plan §3.1)

	// limits for one test: set, run, restore (also when an assertion inside fails)
	withLimits {|limits, func|
		var old = limits.keys.collect {|k| [k, I8THarmony.perform(k)] };
		var res, err;
		limits.keysValuesDo {|k, v| I8THarmony.perform(k.asSetter, v) };
		#res, err = I8TGuard.run(func);
		old.do {|kv| I8THarmony.perform(kv[0].asSetter, kv[1]) };
		err !? { err.throw };
		^res
	}

	// the plan holds: pair + history evaluations <= the planned bound <= maxWork, the beam is never
	// narrowed, and the plan is a pure function of the candidate counts (re-planning gives the same)
	assertInsidePlan {|r, label, maxWork|
		var u = r.ctx[\units], p = r.ctx[\plan];
		this.assert(u.notNil and: { p.notNil }, "%: units and plan are recorded".format(label));
		if( u.notNil and: { p.notNil } ) {
			this.assert((u[\pair] + u[\hist]) <= p[\bound], "%: pair + hist % <= bound %".format(label, u[\pair] + u[\hist], p[\bound]));
			this.assert(p[\bound] <= (maxWork ? I8THarmony.maxWork), "%: bound % <= maxWork %".format(label, p[\bound], maxWork ? I8THarmony.maxWork));
			this.assertEquals(r.ctx[\searchNarrowed], false, "%: the beam was never narrowed".format(label));
			this.assertEquals(I8THarmony.prPlan(p[\sizes], p[\budget], I8THarmony.minCandidates, I8THarmony.maxCandidates, I8THarmony.beamWidth)[\cap],
				p[\cap], "%: the cap follows from the counts alone".format(label));
		};
	}

	// R14 (R34): at the default limits every request shape stays inside its planned bound
	test_R14_plannedBoundHolds {
		this.withLimits((timeBudget: 1e6), {
			[
				["fux 3", { I8THarmony.counterpoint(fux, 3, seed: 2) }],
				["fux 4 middle", { I8THarmony.counterpoint(fux, 4, cantus: \middle, seed: 2) }],
				["major 4 s0.5", { I8THarmony.counterpoint(major, 4, strictness: 0.5, seed: 2) }],
				["voicelead 4", { I8THarmony.voicelead([C(0, \m), C(5, \m), C(7, \M7), C(8, \M), C(2, \dim), C(7, \M), C(0, \m)], 4, seed: 2) }],
				["harmonize 4", { I8THarmony.harmonize("E D C D E E E D D E G G E D C", 4, seed: 2) }]
			].do {|x| this.assertInsidePlan(x[1].value, x[0]) };
		});
	}

	// R14 (R34): a small maxWork lowers the planned cap instead of narrowing the search mid-way
	// (w2-parser narrowed the beam to one path once the count passed maxWork). Same seed, same
	// result and the same counts every time.
	test_R14_smallWorkBoundPlansTheCap {
		var runs = this.withLimits((timeBudget: 1e6, maxWork: 20000), {
			3.collect {
				var r = I8THarmony.counterpoint(fux, 4, seed: 5);
				this.assertInsidePlan(r, "maxWork 20000", 20000);
				[r.voices, r.cost, r.ctx[\units].atAll([\unary, \pair, \hist]), r.ctx[\plan][\cap]]
			}
		});
		this.assertEquals(runs.asSet.size, 1, "3 runs, one result (%)".format(runs.collect(_.drop(1))));
		this.assert(runs[0][3] < I8THarmony.maxCandidates, "the cap was planned below maxCandidates (%)".format(runs[0][3]));
		this.assertEquals(runs[0][0].size, 4, "a complete result");
	}

	// R14 (R34): the default limits finish the large strictness-0 4-voice request inside the plan,
	// without the wall-clock net, so its result does not depend on load
	test_R14_largeRequestStaysInsideTheWorkBound {
		var r = this.withLimits((timeBudget: 1e6), { I8THarmony.counterpoint(fux, 4, strictness: 0, seed: 1) });
		this.assert(r.notNil and: { r.voices.size == 4 }, "a result");
		r !? { this.assertInsidePlan(r, "fux 4 strictness 0") };
	}

	// pruning keeps the `cap` cheapest by single-step cost; ties go to the earlier candidate
	test_R14_pruneOrderIsCostThenPosition {
		var c = [[\a, nil, 2], [\b, nil, 1], [\c, nil, 2], [\d, nil, 1], [\e, nil, 0], [\f, nil, 1]];
		this.assertEquals(I8THarmony.prPrune(c, 3).collect(_[0]), [\e, \b, \d], "cap 3");
		this.assertEquals(I8THarmony.prPrune(c, 5).collect(_[0]), [\e, \b, \d, \f, \a], "cap 5");
		this.assertEquals(I8THarmony.prPrune(c, 6), c, "nothing pruned at the size");
	}

	// the soft-extension share is its own constant: changing maxWork never changes the candidates
	test_R14_softShareIsIndependentOfMaxWork {
		var counts = [200000, 100000].collect {|w|
			this.withLimits((timeBudget: 1e6, maxWork: w), {
				var r = I8THarmony.counterpoint(fux, 4, strictness: 0, seed: 1);
				[r.ctx[\units][\unary], r.ctx[\plan][\sizes], r.ctx[\reduced]]
			})
		};
		this.assertEquals(counts[0], counts[1], "same raw verticals and candidates at maxWork 200000 and 100000");
	}

	// maxWork is a budget for the whole request: relaxation levels share it. The impossible request
	// below searches at several levels; under any maxWork, all levels together stay inside it, and
	// a level the budget left cannot cover is refused (a warning, nil, no error).
	test_R14_relaxationLevelsShareTheWorkBudget {
		var full = this.withLimits((timeBudget: 1e6), { I8THarmony.counterpoint(fux, 2, ranges: [[9, 9]], seed: 1) });
		var total = full.ctx[\units][\pair] + full.ctx[\units][\hist];
		this.assert(full.relaxed.notEmpty, "the request needs relaxing");
		this.assert(total <= I8THarmony.maxWork, "all levels together inside maxWork (%)".format(total));
		[total - 1, (total / 2).floor, 1000].do {|w|
			var r, err;
			#r, err = I8TGuard.run({ this.withLimits((timeBudget: 1e6, maxWork: w), { I8THarmony.counterpoint(fux, 2, ranges: [[9, 9]], seed: 1) }) });
			this.assert(err.isNil, "maxWork %: no error thrown (%)".format(w, err !? { err.errorString }));
			r !? {
				this.assert((r.ctx[\units][\pair] + r.ctx[\units][\hist]) <= w, "maxWork %: all levels together inside it (%)".format(w, r.ctx[\units][\pair] + r.ctx[\units][\hist]));
			};
		};
	}

	// guard: when pruning drops every path that keeps the hard rules, the search is re-planned once
	// with up to twice the cap before relaxing. Measured 2026-11-21 (probe1): with the cap forced to
	// 2, fux below with 2 voices finds no strict path at K = 2 and a strict one at K = 4.
	test_R14_prunedDeadEndRetriesWithTwiceTheCap {
		var r = this.withLimits((timeBudget: 1e6, minCandidates: 1, maxCandidates: 2), { I8THarmony.counterpoint(fux, 2, seed: 0) });
		this.assertEquals(r.ctx[\plan][\retried], true, "re-planned");
		this.assertEquals(r.ctx[\plan][\cap], 4, "with twice the cap");
		this.assert(r.relaxed.isEmpty, "a strict result, nothing relaxed (%)".format(r.relaxed));
	}

	// R14: past the time budget the beam narrows and the best result so far is returned
	test_R14_timeBudgetReturnsBestSoFar {
		var old = I8THarmony.timeBudget, r;
		I8THarmony.timeBudget = 0;
		r = I8THarmony.counterpoint(fux, 3, seed: 1);
		I8THarmony.timeBudget = old;
		this.assert(r.ctx[\searchNarrowed] == \time, "the search narrowed at the budget (%)".format(r.ctx[\searchNarrowed]));
		this.assertEquals(r.voices.size, 3, "a complete result is still returned");
		this.assertEquals(r.voices[0].size, 11, "every step has notes");
	}

	// ------------------------------------------------------------ R14 refusal from the option sizes (plan §3.2)

	// a counterpoint whose generated cantus is refused is refused too: nil and a warning, no error.
	// Before: the nested cantus run returned nil and prPrepare sent it `voices` ("'voices' not understood").
	test_R14_refusedGeneratedCantusIsRefusedQuietly {
		[\phrase, \live].do {|mode|
			var res, err;
			#res, err = I8TGuard.run({ this.withLimits((maxTuples: 10), { I8THarmony.counterpoint(nil, 2, length: 8, seed: 3, mode: mode) }) });
			this.assert(err.isNil and: { res.isNil }, "%: refused quietly (% %)".format(mode, res.class, err !? { err.errorString }));
		};
		this.assertEquals(this.withLimits((maxTuples: 10), { I8THarmony.plan(\counterpoint, (length: 8, seed: 3)) })[\rule], \cantus, "plan names the cantus");
	}

	// plan() gives the sizes before anything is built, and the build checks exactly U raw verticals
	test_R14_planGivesTheBuildSizeBeforeBuilding {
		this.withLimits((timeBudget: 1e6), {
			[
				[\counterpoint, (melody: fux, voices: 3, seed: 2)],
				[\counterpoint, (melody: fux, voices: 4, cantus: \middle, seed: 2)],
				[\counterpoint, (melody: major, voices: 4, strictness: 0, seed: 2)],
				[\voicelead, (chords: [C(0, \m), C(5, \m), C(7, \M7), C(8, \M), C(2, \dim), C(7, \M), C(0, \m)], voices: 4, seed: 2)],
				[\harmonize, (melody: "E D C D E E E D D E G G E D C", voices: 4, seed: 2)],
				[\cantus, (length: 9, seed: 2)]
			].do {|x|
				var p = I8THarmony.plan(x[0], x[1]), r = I8THarmony.run(x[0], x[1].copy);
				var label = "% %v".format(x[0], x[1][\voices]);
				this.assertEquals(p[\refused], false, "%: not refused".format(label));
				this.assertEquals(p[\sizes].sum, p[\U], "%: U is the sum of the step sizes".format(label));
				this.assert(r.relaxed.isEmpty, "%: nothing relaxed (one level built)".format(label));
				this.assertEquals(r.ctx[\units][\unary], p[\U], "%: the build checked U raw verticals".format(label));
			};
		});
	}

	// each rule just under and just over its limit, through plan() and the call itself
	test_R14_refusalRulesAtTheirLimits {
		var p = I8THarmony.plan(\counterpoint, (melody: fux, voices: 3, seed: 1));
		var big = p[\sizes].maxItem, u = p[\U], steps = p[\sizes].size;
		var minWork = (steps - 1) * (I8THarmony.minCandidates.squared + (I8THarmony.beamWidth * I8THarmony.minCandidates));
		// mustRun false: rule 3 only bounds the smallest search; at exactly that budget the search may
		// still need relaxing, which the budget then refuses (no error either way)
		var at = {|limits, rule, label, mustRun = true|
			var q, r, err;
			q = this.withLimits(limits, { I8THarmony.plan(\counterpoint, (melody: fux, voices: 3, seed: 1)) });
			this.assertEquals(q[\rule], rule, "%: plan rule % (%)".format(label, rule, q[\rule]));
			#r, err = I8TGuard.run({ this.withLimits(limits.copy.put(\timeBudget, 1e6), { I8THarmony.counterpoint(fux, 3, seed: 1) }) });
			this.assert(err.isNil, "%: no error (%)".format(label, err !? { err.errorString }));
			if( rule.notNil ) {
				this.assert(r.isNil, "%: refused, nil (%)".format(label, r.class));
			};
			if( rule.isNil and: { mustRun } ) {
				this.assert(r.notNil, "%: runs".format(label));
				r !? { this.assertEquals(r.ctx[\units][\unary], u, "%: unary == U".format(label)) };
			};
		};
		this.assertEquals(p[\rule], nil, "default limits: not refused");
		at.((maxTuples: big), nil, "rule 1 at maxTuples = largest step %".format(big));
		at.((maxTuples: big - 1), 1, "rule 1 one below");
		at.((maxBuild: u), nil, "rule 2 at maxBuild = U %".format(u));
		at.((maxBuild: u - 1), 2, "rule 2 one below");
		at.((maxWork: minWork), nil, "rule 3 at maxWork = % (the smallest search)".format(minWork), false);
		at.((maxWork: minWork - 1), 3, "rule 3 one below");
	}

	// the refusals of the plan's edge battery (plan §3.2 table): 132 steps with 4 voices is over
	// maxBuild (rule 2), with 2 voices it fits; the wide-range strictness-0 request is rule 1
	test_R14_edgeRequestsRefusedByTheRightRule {
		var long = {|n| (fux ++ " ").dup(n).join.stripWhiteSpace };
		var wide = [[-24, 12], [-12, 24], [0, 36], [12, 48]];
		var t0 = Main.elapsedTime, p;
		p = I8THarmony.plan(\counterpoint, (melody: long.(12), voices: 4, seed: 0));
		this.assertEquals(p[\rule], 2, "132 steps, 4 voices: rule 2 (U %)".format(p[\U]));
		this.assert(p[\U] > I8THarmony.maxBuild, "its U is over maxBuild");
		this.assertEquals(I8THarmony.plan(\counterpoint, (melody: long.(12), voices: 2, seed: 0))[\rule], nil, "132 steps, 2 voices: fits");
		this.assertEquals(I8THarmony.plan(\counterpoint, (melody: long.(6), voices: 4, seed: 0))[\rule], nil, "66 steps, 4 voices: fits");
		this.assertEquals(I8THarmony.plan(\counterpoint, (melody: fux, voices: 4, strictness: 0, ranges: wide, seed: 0))[\rule], 1, "wide ranges, strictness 0: rule 1");
		this.assertEquals(I8THarmony.plan(\counterpoint, (melody: fux, voices: 4, ranges: wide, seed: 0))[\rule], 2, "wide ranges, strictness 1: rule 2");
		this.assert((Main.elapsedTime - t0) < 2, "five plans without building (% s)".format((Main.elapsedTime - t0).round(0.01)));
	}

	// maxBuild is shared by the relaxation levels: the impossible request builds at several levels,
	// and under a maxBuild that covers only some of them it stops (nil, a warning) inside the budget
	test_R14_relaxationLevelsShareTheBuildBudget {
		var full = this.withLimits((timeBudget: 1e6), { I8THarmony.counterpoint(fux, 2, ranges: [[9, 9]], seed: 1) });
		var first = I8THarmony.plan(\counterpoint, (melody: fux, voices: 2, ranges: [[9, 9]], seed: 1))[\U];
		var total = full.ctx[\units][\unary];
		this.assert(total > first, "several levels built (% > %)".format(total, first));
		[total, total - 1, first].do {|b|
			var r, err;
			#r, err = I8TGuard.run({ this.withLimits((timeBudget: 1e6, maxBuild: b), { I8THarmony.counterpoint(fux, 2, ranges: [[9, 9]], seed: 1) }) });
			this.assert(err.isNil, "maxBuild %: no error (%)".format(b, err !? { err.errorString }));
			if( b == total ) { this.assert(r.notNil, "maxBuild % (all levels): a result".format(b)) } {
				this.assert(r.isNil, "maxBuild %: stopped before a level it cannot cover (%)".format(b, r.class));
			};
		};
	}

	// ------------------------------------------------------------ R14 the search as a job that pauses (plan §3.4)

	// limits of I8THarmonyJob for one test: set, run, restore
	withJobLimits {|limits, func|
		var old = limits.keys.collect {|k| [k, I8THarmonyJob.perform(k)] };
		var res, err;
		limits.keysValuesDo {|k, v| I8THarmonyJob.perform(k.asSetter, v) };
		#res, err = I8TGuard.run(func);
		old.do {|kv| I8THarmonyJob.perform(kv[0].asSetter, kv[1]) };
		err !? { err.throw };
		^res
	}

	// T1: the clock decides when a slice ends, never what is computed. Blocking (default slices),
	// sliced at every clock read (sliceTime 0) and sliced with a stall injector (0-5 ms of busy
	// wall time on every 50th unit; every 500th on the larger request, to keep the test short) give
	// the same voices, cost and unit counts.
	test_R14_slicedSearchGivesTheSameResult {
		[
			["fux 4", { I8THarmony.counterpoint(fux, 4, seed: 3) }, 50],
			["major 4 strictness 0", { I8THarmony.counterpoint(major, 4, strictness: 0, seed: 3) }, 500]
		].do {|x|
			var every = x[2], burn = {|n|
				var t;
				if( (n % every) == 0 ) {
					t = Main.elapsedTime + (((n div: every) % 6) / 1000);
					while { Main.elapsedTime < t } { };
				};
			};
			var get = {|r| [r.voices, r.cost, r.ctx[\units].atAll([\unary, \pair, \hist]), r.ctx[\plan][\cap]] };
			var runs = this.withLimits((timeBudget: 1e6), {
				var blocking = x[1].value, sliced, stalled;
				sliced = this.withJobLimits((sliceTime: 0), x[1]);
				stalled = this.withJobLimits((sliceTime: 0.004, onTick: burn), x[1]);
				this.assert(sliced.ctx[\slices] > 10, "%: sliceTime 0 pauses often (% slices)".format(x[0], sliced.ctx[\slices]));
				this.assert(stalled.ctx[\slices] > 1, "%: the stalled run pauses (% slices)".format(x[0], stalled.ctx[\slices]));
				[blocking, sliced, stalled].collect(get)
			});
			this.assertEquals(runs[1], runs[0], "%: sliced == blocking".format(x[0]));
			this.assertEquals(runs[2], runs[0], "%: stalled == blocking".format(x[0]));
		};
	}

	// an error thrown inside a slice comes back through I8TGuard: the job is \failed, keeps the
	// error, and the interpreter carries on. Through the engine call it is rethrown, as before.
	test_R14_errorInsideASliceFailsTheJob {
		var job, res, err;
		this.withJobLimits((sliceTime: 0), {
			job = I8THarmonyJob({|j| 100.do { j.tick(true) }; Error("boom inside a slice").throw; \never });
			job.resume;
			this.assertEquals(job.state, \paused, "first slice paused");
			job.block;
		});
		this.assertEquals(job.state, \failed, "the job failed");
		this.assert(job.error.notNil and: { job.error.errorString.contains("boom inside a slice") }, "it keeps the error (%)".format(job.error !? { job.error.errorString }));
		this.assertEquals(job.done, true, "done");
		this.assertEquals(1 + 1, 2, "the interpreter carries on");
		#res, err = I8TGuard.run({ this.withJobLimits((onTick: {|k| if( k == 500 ) { Error("boom at unit 500").throw } }), { I8THarmony.counterpoint(fux, 3, seed: 1) }) });
		this.assert(res.isNil and: { err.notNil and: { err.errorString.contains("boom at unit 500") } }, "the engine call rethrows it (%)".format(err !? { err.errorString }));
		this.assertEquals(I8THarmony.counterpoint(fux, 3, seed: 1).voices.size, 3, "the next call works");
	}

	// cancel stops a paused job; a job never yields the caller's thread (tick outside its routine)
	test_R14_jobCancelAndTickOutsideItsRoutine {
		var job;
		this.withJobLimits((sliceTime: 0), {
			job = I8THarmonyJob({|j| 1000.do { j.tick(true) }; \finished });
			job.resume;
		});
		this.assertEquals(job.state, \paused, "paused after one slice");
		job.cancel;
		this.assertEquals(job.state, \cancelled, "cancelled");
		job.resume;
		this.assertEquals(job.state, \cancelled, "resume after cancel does nothing");
		this.withJobLimits((sliceTime: 0), { 20.do { job.tick(true) } });
		this.assert(true, "tick from outside the routine returns");
		this.withJobLimits((sliceTime: 0), {
			job = I8THarmonyJob({|j| 1000.do { j.tick(true) }; \finished });
			job.block;
		});
		this.assertEquals([job.state, job.result], [\done, \finished], "the blocking driver finishes");
		this.assert(job.slices > 100, "in many slices (%)".format(job.slices));
	}

	// T1 source invariant: no clock in I8THarmony.sc (build, plan, search). The deadline lives in
	// I8THarmonyJob; timeBudget is only declared, set to safetyNetSeconds and handed to the job.
	test_R14_noClockReadsInI8THarmony {
		var code = File.readAllString(I8THarmony.filenameSymbol.asString).split($\n).collect {|l|
			var i = l.find("//"); i.notNil.if({ l.keep(i) }, { l })
		};
		var lines = {|word| code.selectIndices {|l| l.contains(word) } };
		this.assertEquals(lines.("Main.elapsedTime"), [], "no Main.elapsedTime");
		this.assertEquals(lines.("elapsedTime"), [], "no elapsedTime");
		this.assertEquals(lines.("deadline"), [], "no deadline");
		this.assertEquals(lines.("timeBudget").size, 3, "timeBudget only declared, initialised and handed to the job (lines %)".format(lines.("timeBudget") + 1));
	}

	// T2: the queue selection in the build keeps the same set as sort + keep (prPrune), on a cost
	// list with many ties, in the original order
	test_R14_buildSelectionKeepsThePruneSet {
		var rnd = Routine({ loop { 1.0.rand.yield } }).randSeed_(7);
		var c = 1452.collect {|i| [i, nil, (rnd.next * 60).round(0.5)] };
		[1, 8, 64, 128, 500].do {|n|
			var sel = I8THarmony.prSelectCheapest(nil, c, n), byPrune = I8THarmony.prPrune(c, n);
			this.assertEquals(sel.size, n, "n %: n kept".format(n));
			this.assertEquals(sel.collect(_[0]), byPrune.collect(_[0]).sort, "n %: the prune set, in original order".format(n));
			// k < n: the build keeps 2 * maxCandidates + 1 so that every cap is below its size
			[1, 7, 8, 63, 64, n - 1].select {|k| (k < n) and: { k >= 1 } }.asSet.do {|k|
				this.assertEquals(I8THarmony.prPrune(sel, k), I8THarmony.prPrune(c, k), "n %: prune to % after selecting".format(n, k));
			};
		};
		this.assertEquals(I8THarmony.prSelectCheapest(nil, c.keep(10), 64), c.keep(10), "fewer than n: unchanged");
	}

	// the doubling guard can ask for 2 * maxCandidates; the build keeps one more, so that pruning the
	// kept list orders it by cost exactly as pruning the full list did. Values: the same request on
	// plan commit 2 (3102ae3, before selection in the build), measured 2026-11-22 (c3/guard-base.log).
	// Keeping exactly 2 * maxCandidates changed 18 of the 108 guard-probe results (c3/guard-nofix.log),
	// this one among them (pair 125, hist 396, a different upper voice).
	test_R14_doublingGuardSeesTheFullPruneOrder {
		var r = this.withLimits((timeBudget: 1e6, minCandidates: 1, maxCandidates: 2), { I8THarmony.counterpoint(aeolian, 2, seed: 0) });
		this.assertEquals(r.ctx[\plan][\retried], true, "re-planned");
		this.assertEquals(r.ctx[\plan][\cap], 4, "at twice the cap = 2 * maxCandidates");
		this.assertEquals(r.voices, [[9, 0, 11, 2, 0, 4, 5, 4, 2, 0, 11, 9], [9, 16, 14, 11, 12, 11, 9, 7, 11, 12, 20, 21]], "the commit-2 voices");
		this.assertEquals(r.ctx[\units].atAll([\unary, \pair, \hist]), [122, 123, 401], "the commit-2 unit counts");
	}

	// ------------------------------------------------------------ review of da680a8 (i8t-review 2026-11-22)

	// the wall-clock net is 30 s by default (ASSUMED, FB Q1 open: plan §6's minimal safe version), a
	// named class variable. At 5 s it changed results under load (12 of 24 requests, i8t-review).
	test_R14_safetyNetIs30Seconds {
		this.assertEquals(I8THarmony.safetyNetSeconds, 30, "safetyNetSeconds");
		this.assertEquals(I8THarmony.timeBudget, I8THarmony.safetyNetSeconds, "timeBudget defaults to it");
	}

	// rule 3 bounds the search; live mode runs none, so it does not refuse there. 803 steps with 2
	// voices: (803 - 1) * 256 = 205312 > maxWork 200000, so phrase mode refuses it by rule 3.
	test_R14_rule3DoesNotApplyInLiveMode {
		var long = (fux ++ " ").dup(73).join.stripWhiteSpace, live, phrase, err;
		this.assertEquals(I8THarmony.parseMelody(long).size, 803, "803 steps");
		this.assertEquals(I8THarmony.plan(\counterpoint, (melody: long, voices: 2, seed: 1))[\rule], 3, "phrase plan: rule 3");
		#phrase, err = I8TGuard.run({ I8THarmony.counterpoint(long, 2, seed: 1) });
		this.assert(err.isNil and: { phrase.isNil }, "phrase mode refuses it quietly (% %)".format(phrase.class, err !? { err.errorString }));
		#live, err = I8TGuard.run({ I8THarmony.counterpoint(long, 2, seed: 1, mode: \live) });
		this.assert(err.isNil, "live: no error (%)".format(err !? { err.errorString }));
		this.assert(live.isKindOf(I8THarmonyLive), "live mode accepts it (%)".format(live.class));
		live !? { this.assertEquals(live.cands.size, 803, "candidates for every step") };
	}

	// purely numeric strings are numbers, uncapped, as before 59bd026; note names still go to I8TScale
	test_R14_numericStringsAreNumbers {
		this.assertEquals(I8THarmony.parseNote("200"), 200.0, "\"200\"");
		this.assertEquals(I8THarmony.parseNote("-3.5"), -3.5, "\"-3.5\"");
		this.assertEquals(I8THarmony.parseNote("7"), 7.0, "\"7\"");
		this.assertEquals(I8THarmony.parseMelody("200 7").collect(_[\val]), [200.0, 7.0], "in a melody");
		this.assertEquals(I8THarmony.parseNote("C44"), I8TScale.parseNote("C44"), "a note name: I8TScale");
		this.assertEquals(I8THarmony.parseNote(\Eb3), I8TScale.parseNote(\Eb3), "a Symbol note name: I8TScale");
	}

	// prPlan keeps inside the budget it is given: 11 steps of 100 candidates, beam 24, budget 20000.
	// bound(K) = 10 K^2 + 240 K: K = 34 gives 19720 <= 20000, K = 35 gives 20650.
	test_R14_planStaysInsideTheBudgetItIsGiven {
		var sizes = 100 ! 11, p = I8THarmony.prPlan(sizes, 20000, 8, 64, 24), q = I8THarmony.prPlan(sizes, 1e6, 8, 64, 24);
		this.assertEquals(p[\cap], 34, "the largest K inside the budget");
		this.assertEquals(p[\bound], 19720, "its bound");
		this.assert(p[\bound] <= 20000, "bound <= budget");
		this.assertEquals(p[\fits], true, "fits");
		this.assertEquals(q[\cap], 64, "a large budget: maxK");
		this.assertEquals(I8THarmony.prPlan(sizes, 1000, 8, 64, 24)[\fits], false, "below the smallest search: does not fit");
	}

	// ------------------------------------------------------------ fast engine, commit 1: compiled rules
	// PLAN-i8t-harmony-fast-2026-11-27 §5.1.1 / §6 row 1: I8THarmonyRules replaces prUnary / prPair / prHist
	// in the build and the search; the results stay byte-identical to main (df76ec9).

	fastSpec { ^(PathName(this.class.filenameSymbol.asString).pathOnly ++ "harmony-fast-requests.scd").load }

	// (a) the build and the search call no reference rule (they use the compiled ones); the rule report
	// and I8THarmony.check still do. Red on main: its build calls prUnary and its search prPair / prHist.
	test_fast_searchCallsNoReferenceRule {
		var reqs = [
			[\counterpoint, (melody: fux, voices: 4, seed: 0)],
			[\counterpoint, (melody: fux, voices: 3, strictness: 0, seed: 0)],
			[\harmonize, (melody: "E D C D E E E D D E G G E D C", voices: 4, seed: 0)],
			[\voicelead, (chords: [C(0, \M), C(9, \m), C(2, \m7), C(7, \M7), C(0, \M)], voices: 4, seed: 0)],
			[\cantus, (length: 10, scale: \dorian, seed: 0, voices: 1)],
			[\counterpoint, (melody: fux, voices: 2, ranges: [[9, 9]], seed: 1)] // relaxes: several levels
		];
		reqs.do {|q|
			var counted, plain;
			I8THarmonyCounting.resetCounts;
			counted = I8THarmonyCounting.run(q[0], q[1].copy);
			this.assertEquals(I8THarmonyCounting.counts, (unary: 0, pair: 0, hist: 0),
				"% %: no prUnary / prPair / prHist call in build or search".format(q[0], q[1][\voices]));
			plain = I8THarmony.run(q[0], q[1].copy);
			this.assertEquals(counted.voices, plain.voices, "% %: same voices".format(q[0], q[1][\voices]));
			this.assertEquals(counted.cost, plain.cost, "% %: same cost".format(q[0], q[1][\voices]));
		};
		// the counter counts: the rule check still runs the reference rules
		I8THarmonyCounting.resetCounts;
		I8THarmonyCounting.check([[2, 5, 4, 2], [9, 9, 7, 9]]);
		this.assert(I8THarmonyCounting.counts[\unary] > 0 and: { I8THarmonyCounting.counts[\pair] > 0 }
			and: { I8THarmonyCounting.counts[\hist] > 0 }, "check uses the reference rules (%)".format(I8THarmonyCounting.counts));
	}

	// (b) property: the compiled rules equal the reference on every raw vertical, on every pair of the
	// built lattice (each step pruned to its 16 cheapest) and on 300 random history paths per shape, at
	// the strict level and with every hard rule demoted (soft branches). Exact: same value and class.
	// The history paths are compared twice: with the candidates as built (they carry their imperfect-
	// interval mask) and stripped to [notes, meta, cost] (I8THarmonyRules:maskOf computes the mask).
	// One shape sets the history rules \hard: prHist adds nothing for them, at the strict level.
	test_fast_rulesEqualTheReference {
		var odd = (stepwise: 0.3, contraryMotion: 0.7, parallelThirds: 0.3, leapRecovery: 0.1, perfectInterior: 0.15, repeatedNotes: 0.7, oscillation: 0.3);
		var shapes = [
			[\counterpoint, (melody: fux, voices: 2, seed: 0)],
			[\counterpoint, (melody: fux, voices: 4, seed: 0)],
			[\counterpoint, (melody: major, voices: 3, cantus: \middle, seed: 0)],
			[\counterpoint, (melody: aeolian, voices: 3, cantus: \above, rules: odd, seed: 0)],
			[\counterpoint, (melody: fux, voices: 3, ficta: false, seed: 0)],
			[\harmonize, (melody: "E D C D E E E D D E G G E D C", voices: 4, rules: (progression: 0.3, stepwise: 0.3), seed: 0)],
			[\voicelead, (chords: [C(0, \M), C(9, \m), C(2, \m7), C(7, \M7), C(0, \M)], voices: 4, rules: (leapRecovery: 0.1), seed: 0)],
			[\cantus, (length: 10, scale: \dorian, rules: (oscillation: 0.3), seed: 0, voices: 1)],
			[\counterpoint, (melody: fux, voices: 3, rules: (leapRecovery: \hard, oscillation: \hard, parallelThirds: \hard), seed: 0)]
		];
		var tally = (unary: 0, pair: 0, hist: 0, bad: List.new), rng = Routine({ loop { 1.0.rand.yield } }).randSeed_(11);
		shapes.do {|q| this.fastCompareShape(q, false, tally, rng); this.fastCompareShape(q, true, tally, rng) };
		this.assert(tally[\bad].isEmpty, "compiled == reference: % verticals, % pairs, % histories; % mismatches %".format(
			tally[\unary], tally[\pair], tally[\hist], tally[\bad].size, tally[\bad].keep(3)));
		this.assert((tally[\unary] > 10000) and: { tally[\pair] > 10000 } and: { tally[\hist] == 5400 },
			"enough cases (% / % / %)".format(tally[\unary], tally[\pair], tally[\hist]));
	}

	fastSame {|a, b| ^(a == b) and: { a.class == b.class } }

	// one shape of test_fast_rulesEqualTheReference (its own method: shallow frames, loops without closures)
	fastCompareShape {|q, demote, tally, rng|
		var job = I8THarmony.prPrepare(q[0], q[1].copy, Routine({ loop { 1.0.rand.yield } }).randSeed_(0));
		var ctx = job[\ctx], opts, rules, cands, label, bad = tally[\bad], t, i, j, k, set, tuples, notes, a, b, x, y, path, n;
		if( demote ) { I8THarmony.prDemote(ctx[\modes], ctx[\modes].keys.asArray) };
		label = "% % demoted %".format(q[0], q[1][\voices], demote);
		opts = job[\options].value(ctx);
		rules = I8THarmonyRules(ctx);
		t = 0;
		while { t < opts.size } {
			k = 0;
			while { k < opts[t].size } {
				set = opts[t][k]; tuples = set[0].allTuples; i = 0;
				while { i < tuples.size } {
					notes = tuples[i];
					x = rules.unary(notes, set[1], t); y = I8THarmony.prUnary(ctx, [notes, set[1], 0], t);
					if( this.fastSame(x, y).not ) { bad.add("% unary t% % : % vs %".format(label, t, notes, x, y)) };
					i = i + 1;
				};
				tally[\unary] = tally[\unary] + tuples.size;
				k = k + 1;
			};
			t = t + 1;
		};
		// the lattice: the engine's build, unless the engine refuses the request by rule 1 (a step over
		// maxTuples raw verticals: the demoted voicelead, 756,059 per step). Then, as before the
		// voice-by-voice build, the first 16,384 raw verticals of each option set (allTuples' limit).
		if( I8THarmony.prSizes(opts).maxItem > I8THarmony.maxTuples ) {
			cands = opts.collect {|sets, tt|
				sets.collect {|s|
					s[0].allTuples.select {|nn| (ctx[\modes][\crossing] != \hard) or: { nn == nn.copy.sort } }
					.collect {|nn| [nn, s[1], rules.unary(nn, s[1], tt), rules.mask(nn)] }.select {|c| c[2].notNil }
				}.flatten(1)
			};
		} {
			cands = I8THarmony.prBuild(ctx, opts, nil);
		};
		cands = cands.collect {|c| I8THarmony.prPrune(c, 16) };
		t = 1;
		while { t < cands.size } {
			i = 0;
			while { i < cands[t - 1].size } {
				a = cands[t - 1][i]; j = 0;
				while { j < cands[t].size } {
					b = cands[t][j];
					x = rules.pair(a, b, t); y = I8THarmony.prPair(ctx, a, b, t);
					if( this.fastSame(x, y).not ) { bad.add("% pair t% % % : % vs %".format(label, t, a[0], b[0], x, y)) };
					j = j + 1;
				};
				tally[\pair] = tally[\pair] + cands[t].size;
				i = i + 1;
			};
			t = t + 1;
		};
		300.do {
			t = (rng.next * (cands.size - 1)).floor.asInteger + 1;
			n = (rng.next * t.min(4)).floor.asInteger + 1; // 1 .. 4 steps before t
			path = List.new; i = n;
			while { i > 0 } { path.add(cands[t - i][(rng.next * cands[t - i].size).floor.asInteger]); i = i - 1 };
			b = cands[t][(rng.next * cands[t].size).floor.asInteger];
			x = rules.hist(path, b); y = I8THarmony.prHist(ctx, path, b, t);
			if( this.fastSame(x, y).not ) { bad.add("% hist t% : % vs %".format(label, t, x, y)) };
			x = rules.hist(path.collect {|p| p.keep(3) }, b.keep(3)); // no masks: maskOf computes them
			if( this.fastSame(x, y).not ) { bad.add("% hist, no masks, t% : % vs %".format(label, t, x, y)) };
			tally[\hist] = tally[\hist] + 1;
		};
	}

	// compiled once per relaxation level: prRules keeps the compiled rules while ctx[\modes] is unchanged
	// and compiles them again when prDemote changed the modes (in place) for the next level
	test_fast_rulesCompiledOncePerRelaxationLevel {
		var rng = Routine({ loop { 1.0.rand.yield } }).randSeed_(0);
		var ctx = I8THarmony.prPrepare(\counterpoint, (melody: fux, voices: 3, seed: 0), rng)[\ctx];
		var r1 = I8THarmony.prRules(ctx), r2, r3;
		this.assert(I8THarmony.prRules(ctx) === r1, "same modes: the same compiled rules");
		I8THarmony.prDemote(ctx[\modes], I8THarmony.tiers[2]);
		r2 = I8THarmony.prRules(ctx);
		this.assert(r2 !== r1, "the modes changed: compiled again");
		this.assert(r2.matches(ctx) and: { r1.matches(ctx).not }, "the new rules match the new modes");
		r3 = I8THarmony.prRules(ctx);
		this.assert(r3 === r2, "and kept for the rest of that level");
	}

	// main's lines (harmony-fast-main-df76ec9.txt), one per request of fastSpec
	fastTable {
		var dir = PathName(this.class.filenameSymbol.asString).pathOnly;
		^File.readAllString(dir ++ "harmony-fast-main-df76ec9.txt").split($\n).reject {|l| l.isEmpty or: { l.beginsWith("#") } }
	}

	// a line's result columns (voices, cost and its class, relaxed rules, search cap, planned cap): all but
	// the rule-evaluation counts (field 4); a refused or failed line whole
	fastResult {|line| var f = line.split($|); ^(f.size == 7).if({ f.removeAt(4); f }, { f }) }

	// (c) the frozen table: main's own results (df76ec9, captured 2026-11-28 by the harmony-fast lane) for
	// the plan's 92-request battery and the extras of harmony-fast-requests.scd. The result columns must
	// be byte-identical (voices, cost to 17 digits and its class, relaxed rules, search cap, planned
	// cap). The rule-evaluation counts are performance numbers (coordinator ruling, 12-05): their
	// differences from main are posted, not required (test_fast_budgetChargeIsMains pins the charge
	// where it decides a result). This is also the "untouched = main" pin: no request changes.
	test_fast_frozenMainResults {
		var spec = this.fastSpec, table = this.fastTable;
		var diffs = List.new, counts = List.new, made = (unary: 0, pair: 0, hist: 0), charged = (unary: 0, pair: 0, hist: 0);
		this.assertEquals(table.size, spec[\requests].size, "one stored line per request");
		spec[\requests].do {|req, i|
			var r, err, line, f, g;
			#r, err = I8TGuard.run({ I8THarmony.run(req[1], req[2].copy) });
			line = err.isNil.if({ spec[\line].value(req[0], r) }, { "%|ERROR %".format(req[0], err.errorString) });
			if( this.fastResult(line) != this.fastResult(table[i]) ) { diffs.add(req[0]) };
			f = line.split($|); g = table[i].split($|);
			if( (f.size == 7) and: { g.size == 7 } and: { f[4] != g[4] } ) { counts.add("% % -> %".format(req[0], g[4], f[4])) };
			r !? { [\unary, \pair, \hist].do {|k|
				made[k] = made[k] + (r.ctx[\evals] !? { r.ctx[\evals][k] } ? 0);
				charged[k] = charged[k] + r.ctx[\units][k];
			} };
		};
		this.assert(diffs.isEmpty, "% of % requests: main's results; different: %".format(table.size - diffs.size, table.size, diffs.keep(5)));
		"TestI8THarmony frozen table: % of % lines with main's unit counts%; rules evaluated % (units charged %)".format(
			table.size - counts.size, table.size, counts.isEmpty.if({ "" }, { " (" ++ counts.keep(5).join(", ") ++ ")" }), made, charged).postln;
	}

	// what the work budget is charged (ctx[\units]) does not change with the faster build and search: a
	// relaxation level plans its cap and checks refusal rule 3 with what the earlier levels left, so a
	// different charge could change a result. The requests that relax (and one that does not), against
	// main's counts in the frozen table.
	test_fast_budgetChargeIsMains {
		var spec = this.fastSpec, table = this.fastTable;
		[\x_relax_2v_s0, \x_relax_2v_s1, \x_relax_3v_s0, \x_relax_3v_s1, \cp_fux_4v_below_s0].do {|name|
			var i = spec[\requests].detectIndex {|q| q[0] == name }, req = spec[\requests][i];
			var r = I8THarmony.run(req[1], req[2].copy);
			this.assertEquals(spec[\line].value(name, r).split($|)[4], table[i].split($|)[4], "%: main's units".format(name));
			if( name.asString.contains("relax") ) { this.assert(r.relaxed.notEmpty, "%: it relaxes (several levels)".format(name)) };
		};
	}

	// ------------------------------------------------------------ fast engine, commit 2: voice-by-voice build, step classes
	// PLAN-i8t-harmony-fast-2026-11-27 §5.1.2-3 / §6 row 2 (its build and step-class half; the Array
	// tables, successor rows and queue selection are the next commit).

	// (a) the build judges only verticals that can pass the hard crossing and dissonance rules: a 4-voice
	// strict request asks the compiled single-step rule about at most 1,000 complete verticals (plan:
	// 833 measured, against main's 11,452 raw verticals). The budget is still charged every raw vertical.
	test_fast_buildJudgesFewVerticals {
		var r;
		I8THarmonyCounting.resetCounts;
		r = I8THarmonyCounting.counterpoint(fux, 4, seed: 0);
		this.assert(I8THarmonyCounting.ruleCalls[\unary] <= 1000, "fux, 4 voices, strict: % verticals judged (at most 1000)".format(I8THarmonyCounting.ruleCalls[\unary]));
		this.assertEquals(r.ctx[\evals] !? { r.ctx[\evals][\unary] }, I8THarmonyCounting.ruleCalls[\unary], "ctx[\\evals] counts them");
		this.assertEquals(r.ctx[\units][\unary], 11452, "units: every raw vertical, as main");
	}

	// (b) no limit on the raw verticals of a step: allTuples stopped at 16,384 without a warning (its
	// default maxTuples). One option set of 141 x 141 pitches with every rule off: all 19,881, in
	// allTuples order.
	test_fast_buildHasNoTupleLimit {
		var ctx = I8THarmony.prContext(\counterpoint, 1, 2, nil, nil, nil, false, nil, 1, nil), voices = [(0..140), (0..140)], cands;
		ctx[\modes] = ();
		cands = I8THarmony.prBuild(ctx, [[[voices, nil]]], nil);
		this.assertEquals(cands[0].size, 19881, "every raw vertical is a candidate (%)".format(cands[0].size));
		this.assertEquals(ctx[\candCounts], [19881], "the full count");
		this.assertEquals(ctx[\units][\unary], 19881, "and the budget charged for it");
		this.assert(cands[0].collect(_[0]) == voices.allTuples(100000), "in allTuples order");
	}

	// the voice-by-voice build gives the list that judging every raw vertical with prUnary gives (the
	// order filter when crossing is hard): the same verticals, in the same order, the same costs (value
	// and class), each with its imperfect-interval mask. Shapes for each mix of hard / soft crossing and
	// dissonance, chord metas (harmonize, voicelead) and the cantus.
	test_fast_buildEqualsJudgingEveryVertical {
		var shapes = [
			[\counterpoint, (melody: fux, voices: 4, seed: 0)],
			[\counterpoint, (melody: fux, voices: 3, strictness: 0, seed: 0)],
			[\counterpoint, (melody: major, voices: 4, cantus: \middle, strictness: 0.5, seed: 0)],
			[\counterpoint, (melody: aeolian, voices: 3, cantus: \above, rules: (crossing: \soft), seed: 0)],
			[\counterpoint, (melody: fux, voices: 3, rules: (dissonance: 2), seed: 0)],
			[\harmonize, (melody: "E D C D E E E D D E G G E D C", voices: 4, seed: 0)],
			[\voicelead, (chords: [C(0, \M), C(9, \m), C(2, \m7), C(7, \M7), C(0, \M)], voices: 4, seed: 0)],
			[\cantus, (length: 10, scale: \dorian, seed: 0, voices: 1)]
		];
		var bad = List.new, n = 0;
		shapes.do {|q|
			var job = I8THarmony.prPrepare(q[0], q[1].copy, Routine({ loop { 1.0.rand.yield } }).randSeed_(0));
			var ctx = job[\ctx], opts = job[\options].value(ctx), ordered = ctx[\modes][\crossing] == \hard, rules = I8THarmony.prRules(ctx);
			opts.do {|sets, t|
				sets.do {|set|
					var built = I8THarmony.prTuples(ctx, set[0], t, set[1], ordered), ref = List.new;
					set[0].allTuples(1000000).do {|notes|
						var u;
						if( ordered.not or: { notes == notes.copy.sort } ) {
							u = I8THarmony.prUnary(ctx, [notes, set[1], 0], t);
							u !? { ref.add([notes, u, u.class, rules.mask(notes)]) };
						};
					};
					n = n + ref.size;
					if( built.collect {|c| [c[0], c[2], c[2].class, c[3]] } != ref.asArray ) { bad.add("% % t%".format(q[0], q[1][\voices], t)) };
					if( built.any {|c| c[1] !== set[1] } ) { bad.add("% % t% meta".format(q[0], q[1][\voices], t)) };
				};
			};
		};
		this.assert(bad.isEmpty, "built == every raw vertical judged: % candidates compared; different: %".format(n, bad.keep(5)));
		this.assert(n > 5000, "enough candidates (%)".format(n));
	}

	// step classes: steps with the same options and place in the phrase share one built list (the same
	// object) and are built once. fux has 8 classes in 11 steps (the first D, the penultimate E, the last
	// D, and F E D G A inside), and twice fux has the same 8: it judges no more verticals. Transitions
	// between the same two classes share their pair results: fewer pairs evaluated than charged.
	test_fast_stepClassesShareTheBuild {
		var fux2 = fux ++ " " ++ fux, one, two, rOne, rTwo, job, ctx, cands, classes;
		I8THarmonyCounting.resetCounts;
		rOne = I8THarmonyCounting.counterpoint(fux, 4, seed: 0);
		one = I8THarmonyCounting.ruleCalls.copy;
		I8THarmonyCounting.resetCounts;
		rTwo = I8THarmonyCounting.counterpoint(fux2, 4, seed: 0);
		two = I8THarmonyCounting.ruleCalls.copy;
		this.assertEquals(rOne.ctx[\stepClasses] !? { rOne.ctx[\stepClasses].asSet.size }, 8, "fux: 8 step classes");
		this.assertEquals(rTwo.ctx[\stepClasses] !? { rTwo.ctx[\stepClasses].asSet.size }, 8, "twice fux: the same 8");
		this.assertEquals(two[\unary], one[\unary], "twice fux judges no more verticals (% and %)".format(one[\unary], two[\unary]));
		this.assert(two[\pair] < rTwo.ctx[\units][\pair], "pair results shared: % evaluated, % charged".format(two[\pair], rTwo.ctx[\units][\pair]));
		this.assertEquals(rTwo.ctx[\units][\unary], I8THarmony.plan(\counterpoint, (melody: fux2, voices: 4, seed: 0))[\U], "the budget is charged every raw vertical of every step (U)");
		job = I8THarmony.prPrepare(\counterpoint, (melody: fux, voices: 3, seed: 0), Routine({ loop { 1.0.rand.yield } }).randSeed_(0));
		ctx = job[\ctx];
		cands = I8THarmony.prBuild(ctx, job[\options].value(ctx), nil);
		classes = ctx[\stepClasses] ? (0..(cands.size - 1));
		this.assert(cands.every {|c, t| cands.every {|d, u| (classes[t] == classes[u]) == (c === d) } }, "one list per class (%)".format(classes));
	}

	// the pair results of two transitions between the same two lists are shared only when both end on the
	// last step or neither does (the cadence and ficta rules read whether t is the last step). fux, 2
	// voices: the search with steps 4 and 5 given the lists of steps 9 and 10 (the same objects) makes
	// the same pair evaluations and finds the same path as the search with copies of them (a transition
	// 4 -> 5 that took the results of 9 -> 10 would evaluate fewer pairs, with the cadence rule applied).
	test_fast_pairTablesKeepTheLastStepApart {
		var job = I8THarmony.prPrepare(\counterpoint, (melody: fux, voices: 2, seed: 0), Routine({ loop { 1.0.rand.yield } }).randSeed_(0));
		var ctx = job[\ctx], built = I8THarmony.prBuild(ctx, job[\options].value(ctx), nil), same, copied, search;
		search = {|cands|
			var before = ctx[\evals][\pair], r = I8THarmony.prBeam(ctx, cands, Routine({ loop { 1.0.rand.yield } }).randSeed_(3), 64);
			[r !? { [r[0].collect(_[0]), r[1]] }, ctx[\evals][\pair] - before]
		};
		same = built.copy; same[4] = built[9]; same[5] = built[10];
		copied = built.copy; copied[4] = built[9].copy; copied[5] = built[10].copy;
		same = search.(same); copied = search.(copied);
		this.assert(copied[0].notNil, "the copies find a path");
		this.assertEquals(same[0], copied[0], "shared lists: the same path and cost");
		this.assertEquals(same[1], copied[1], "shared lists: the same pairs evaluated (%)".format(copied[1]));
	}
}

