// Regression tests for the live-coding API fixes (I8TMain, Sequenceable,
// InstrumentGroup, I8TPattern). Each test builds its own I8TMain on the
// headless fake server (Tests/Utilities/I8THeadless.sc): nothing is booted,
// no OSC leaves the process. Run via Tests/runAllHeadless.scd, which calls
// I8THeadless.setup first.
TestI8TApiFixes : UnitTest {

	var main, caught;

	setUp {
		main = I8THeadless.makeMain;
		main.clock.tempo = 16; // 4 beats/bar -> 0.25 s per bar
	}

	tearDown {
		I8THeadless.disposeMain(main);
		main = nil;
	}

	// ------------------------------------------------------------ helpers

	bar { ^0.25 }

	ptrack {|name, param = \trigger|
		var t = main.sequencer.sequencerTracks[name];
		^t !? { t.parameterTracks[param] }
	}

	routineAlive {|r| ^r.notNil and: { r.state != 6 } }

	trackAlive {|name, param = \trigger|
		^this.routineAlive(this.ptrack(name, param) !? { |p| p.slotAt(\routine) })
	}

	// /g_new messages the fake server swallowed since the last clearLog
	groupsCreated {
		^I8THeadless.netAddr.log.count {|e|
			var msgs = if( e[0] == \bundle ) { e[1].drop(1) } { [e[1]] };
			msgs.any {|m| m.isArray and: { [21, "/g_new", '/g_new'].includes(m[0]) } }
		}
	}

	// an instrument at `key` that counts its \trigger events
	countingPlayer {|key|
		main.put(key, I8TCrashPlayer(I8THeadless.synthDef(main, \test), main_: main).crashOn_(inf));
		^main[key]
	}

	// by class name, so the tests compile (and fail on behaviour) without I8TFailedSeq
	isAbsorber {|x| ^x.class.name == \I8TFailedSeq }

	// run func, return the error it threw or nil
	// Run func, return (and keep in `caught`) the error it threw, or nil.
	// Call it as a statement and assert on `caught` afterwards: in sclang 3.13 an
	// error caught by a try after unwinding through a collect frame corrupts the
	// caller's stack when the try-containing call sits in argument position.
	threw {|func| caught = nil; try { func.value } {|err| caught = err }; ^caught }

	// ------------------------------------------------------------ A1 / A20 I8TPattern

	test_A1_pattern_nanAndInfDurations_becomeOne {
		["1:0/0", "1:a/b", "(1 2):0/0", "1:1/0", "1 1:0/0 1"].do {|str|
			var p = I8TPattern(str);
			this.assert(p.pattern.every {|e| e.duration.isNaN.not and: { e.duration.abs != inf } and: { e.duration >= 0 } },
				"% has only finite durations (got %)".format(str.cs, p.pattern.collect(_.duration)));
			this.assert(p.totalDuration.isNaN.not and: { p.totalDuration.abs != inf }, "% total duration finite".format(str.cs));
		};
		this.assertEquals(I8TPattern("1:2 1").pattern.collect(_.duration), [2.0, 1], "valid durations untouched");
	}

	// a hang would stop the whole run (timeout); event counts show both tracks play
	test_A1_nanDurationTrack_keepsInterpreterAndOthersRunning {
		var a = this.countingPlayer(\a), b = this.countingPlayer(\b);
		main.a.seq("1 1 1 1");
		main.b.seq("1:0/0");
		(this.bar * 4).wait;
		this.assert(a.calls > 0, "other track fires (% events)".format(a.calls));
		this.assert(b.calls > 0, "NaN-duration track fires as duration 1 (% events)".format(b.calls));
		// "1:0/0" plays as one step of duration 1, like a's "1 1 1 1" steps
		this.assert(b.calls <= (a.calls * 2 + 2), "NaN-duration track fires at the rate of a duration-1 step (b % vs a %)".format(b.calls, a.calls));
	}

	test_A20_pattern_nilElements_areRests {
		var p = I8TPattern([nil, 1, nil]);
		this.assertEquals(p.pattern.collect(_.val), [\r, 1, \r], "nil -> \\r");
	}

	test_A20_seqWithNil_trackSurvives {
		main.a = "test";
		main.a.seq(["1", nil]);
		main.b = "test";
		main.b.seq([nil]);
		(this.bar * 3).wait;
		this.assert(this.trackAlive(\a), "[\"1\", nil] track alive after 3 bars");
		this.assert(this.trackAlive(\b), "[nil] track alive after 3 bars");
	}

	test_A20_goWithString_isIgnored_tracksSurvive {
		main.a = "test";
		main.a.seq("1 0 1 0");
		(this.bar * 1.5).wait;
		this.threw { main.go("x") };
		this.assert(caught.isNil, "i.go(\"x\") does not throw");
		this.threw { main.a.go("x") };
		this.assert(caught.isNil, "i.a.go(\"x\") does not throw");
		(this.bar * 3).wait;
		this.assert(this.trackAlive(\a), "track alive after i.go(\"x\")");
		this.threw { main.go(4) };
		this.assert(caught.isNil, "numeric go still works");
	}

	// ------------------------------------------------------------ A2 / A3 clear / restore

	test_A2_restoreWithoutClear_keepsBeatRoutineAndFunctions {
		var count = 0, before;
		main.every(1, { count = count + 1 });
		(this.bar * 1.5).wait;
		this.threw { main.restore };
		this.assert(caught.isNil, "i.restore without clear does not throw");
		before = count;
		(this.bar * 2).wait;
		this.assert(this.routineAlive(main.sequencer.beatRoutine), "beat routine alive");
		this.assert(count > before, "every() function still fires (% -> %)".format(before, count));
	}

	test_A2_restoreUnknownOrNeverStoredName_doesNotThrow {
		this.threw { main.restore(\nope) };
		this.assert(caught.isNil, "restore(\\nope) with no storage");
		this.threw { main.restore("a") };
		this.assert(caught.isNil, "restore(\"a\") with no storage");
		main.clear(\b);
		this.threw { main.restore(\nope) };
		this.assert(caught.isNil, "restore of unknown name with storage");
		(this.bar * 1).wait;
		this.assert(this.routineAlive(main.sequencer.beatRoutine), "beat routine alive");
	}

	test_A3_secondClear_keepsSnapshot_restoreBringsTrackBack {
		main.a = "test";
		main.a.seq("1 0 1 0");
		(this.bar * 1.5).wait;
		main.clear;
		main.clear;
		(this.bar * 2).wait; // R9: clear / restore act on the next bar line
		this.assert(main.sequencer.sequencerTracks[\a].playing != true, "cleared track stopped");
		main.restore;
		(this.bar * 2).wait;
		this.assertEquals(main.sequencer.sequencerTracks[\a].playing, true, "unnamed: restore after two clears brings the track back");
	}

	test_A3_secondNamedClear_keepsSnapshot {
		main.a = "test";
		main.a.seq("1 0 1 0");
		(this.bar * 1.5).wait;
		main.clear(\s);
		main.clear(\s);
		(this.bar * 2).wait; // R9: clear / restore act on the next bar line
		this.assert(main.sequencer.sequencerTracks[\a].playing != true, "named: cleared track stopped");
		main.restore(\s);
		(this.bar * 2).wait;
		this.assertEquals(main.sequencer.sequencerTracks[\a].playing, true, "named: restore after two clears brings the track back");
	}

	// ------------------------------------------------------------ A16 / A4 tempo

	test_A16_tempoRejectsNilStringZeroNegative {
		main.tempo = 1920;
		[nil, "abc", 0, -120, inf, 0/0].do {|v|
			this.threw { main.tempo = v };
			this.assert(caught.isNil, "tempo = % does not throw".format(v.cs));
			this.assertFloatEquals(main.tempo, 1920, "tempo = % keeps the current tempo".format(v.cs));
		};
		main.tempo = "960";
		this.assertFloatEquals(main.tempo, 960, "numeric String accepted");
		main.tempo = 1920;
		this.assertFloatEquals(main.tempo, 1920, "number accepted");
	}

	test_A4_bpmSetter_changesTempo {
		main.bpm = 140;
		this.assertFloatEquals(main.tempo, 140, "i.bpm = 140 sets the tempo");
		this.assertFloatEquals(main.bpm, 140, "i.bpm reads it back");
	}

	// ------------------------------------------------------------ A5 pause

	test_A5_pause_marksInstrumentNotPlaying {
		main.a = "test";
		main.a.seq("1 0 1 0");
		main.a.pause;
		this.assertEquals(main.a.playing, false, "i.a.pause -> playing false");
		main.a.play;
		this.assertEquals(main.a.playing, true, "i.a.play -> playing true");
	}

	// ------------------------------------------------------------ A6 / A7 groups

	test_A6_groupPutOnStoppedMember_restartsIt {
		var member;
		main.g = (a: 'test');
		member = main.g.dictionary[\a];
		member.seq("1 0 1 0");
		main.g.stop(\a);
		this.threw { main.g.put(\a, member) };
		this.assert(caught.isNil, "put on a stopped member does not throw");
		this.assertEquals(member.playing, true, "stopped member plays again");
	}

	test_A7_groupSpeedZero_isRejected_membersKeepFiniteSpeed {
		var member, speeds;
		main.g = (a: 'test');
		member = main.g.dictionary[\a];
		member.seq("1 0 1 0");
		main.g.speed(0);
		main.g.speed(-1);
		main.g.speed(1/1000);
		speeds = main.sequencer.sequencerTracks[member.name].parameterTracks.collect(_.speed).values;
		this.assert(speeds.every {|v| v.isNaN.not and: { v.abs != inf } and: { v > 0 } }, "member speeds finite and > 0 (%)".format(speeds));
		this.assertFloatEquals(main.g.groupSpeed, 1/32, "tiny speed clamped to 1/32");
		main.g.speed(2);
		this.assertFloatEquals(main.g.groupSpeed, 2, "group speed 2 accepted");
	}

	// ------------------------------------------------------------ A8 / A10 / A19 put

	test_A8_userAddedSynthDef_makesSynthPlayer {
		SynthDef(\i8tTestUserLead, {|out = 0, gate = 1, amp = 0.1|
			Out.ar(out, SinOsc.ar(440) * amp * EnvGen.kr(Env.perc, gate, doneAction: 2) ! 2)
		}).add; // Server.default is the fake server: nothing is sent anywhere
		main.lead = \i8tTestUserLead;
		this.assert(main[\lead].isKindOf(I8TSynthPlayer), "i.lead = \\userDef is a SynthPlayer (got %)".format(main[\lead].class));
		this.assert(main[\lead] !== main, "i.lead is not the main object");
	}

	test_A8_unknownSynthName_storesNothing {
		var r = main.bass = \typoSynth;
		this.assert(r.isNil, "assignment returns nil");
		this.assert(main[\bass].isNil, "i.bass stays nil (got %)".format(main[\bass].class));
		main.k2 = "nopeSynth";
		this.assert(main[\k2].isNil, "string name: i.k2 stays nil");
		this.assert(main.nodes[\bass].isNil, "no node registered");
		main.bass = \typoSynth;
		this.assert(main.lastWarning.asString.contains("no synth or folder named 'typoSynth'"), "A19 warning names the synth (%)".format(main.lastWarning));
	}

	test_A8_folderName_stillMakesSynthPlayer {
		main.k = "test";
		this.assert(main[\k].isKindOf(I8TSynthPlayer), "folder name -> SynthPlayer");
		main.k2 = 'test';
		this.assert(main[\k2].isKindOf(I8TSynthPlayer), "folder symbol -> SynthPlayer");
	}

	test_A10_reassigningSynth_reusesThePlayer {
		var old, oldChannel;
		main.k = "test";
		main.k.seq("1 0 1 0");
		old = main.k;
		oldChannel = old.channel;
		I8THeadless.netAddr.clearLog;
		main.k = "test2";
		this.assertEquals(this.groupsCreated, 0, "no new synth group allocated on re-assignment");
		this.assert(main.k === old, "i.k = \"test2\" keeps the same player");
		this.assertEquals(main.k.synthdef.name.asSymbol, I8THeadless.synthDef(main, \test2).name.asSymbol, "synthdef swapped");
		this.assert(main.k.channel === oldChannel, "same mixer channel");
		this.assertEquals(main.nodes[\k], old, "nodes[\\k] unchanged");
		(this.bar * 2).wait;
		this.assert(this.trackAlive(\k), "pattern keeps playing");
	}

	// ------------------------------------------------------------ A9 group array re-evaluation

	test_A9_reevaluateUnchangedGroupArray {
		var g, e;
		main.drums = [\test, \test2];
		g = main.drums;
		main.drums.seq("1 0 1 0");
		e = try { main.drums = [\test, \test2]; nil } {|err| err };
		this.assert(e.isNil, "re-evaluating the same array does not throw (%)".format(e !? { e.errorString }));
		this.assert(main.drums === g, "same group object");
		this.assertEquals(main.drums.keys.size, 2, "still 2 members");
		this.assert(main.drums.dictionary.values.every(_.isKindOf(I8TSynthPlayer)), "members are SynthPlayers");
	}

	test_A9_reevaluateChangedGroupArray {
		var names, e;
		main.drums = [\test, \test2];
		main.drums.seq("1 0 1 0");
		e = try { main.drums = [\test3, \test2, \test4]; nil } {|err| err };
		this.assert(e.isNil, "re-evaluating a changed array does not throw (%)".format(e !? { e.errorString }));
		this.assertEquals(main.drums.keys.size, 3, "3 members");
		names = main.drums.dictionary.keys.asArray.sort.collect {|k| main.drums.dictionary[k].synthdef.name.asSymbol };
		this.assertEquals(names, [\test3, \test2, \test4].collect {|n| I8THeadless.synthDef(main, n).name.asSymbol }, "members swapped to the new synths in order");
		(this.bar * 2).wait;
		this.assert(this.routineAlive(main.sequencer.barRoutine), "bar routine alive");
	}

	// ------------------------------------------------------------ A11 single symbol / chord patterns

	test_A11_symbolAndChordPatterns_play {
		main.k = "test";
		this.threw { main.k.note(\C) };
		this.assert(caught.isNil, "note(\\C) does not throw");
		this.assertEquals(this.ptrack(\k, \note).newSequenceInfo.asArray.collect(_[\val]), [\C], "note(\\C) is a one-step pattern");
		this.threw { main.k.chord(\Cm) };
		this.assert(caught.isNil, "chord(\\Cm) does not throw");
		this.threw { main.k.note(C(0, \m)) };
		this.assert(caught.isNil, "note(C(0, \\m)) does not throw");
		(this.bar * 3).wait;
		this.assert(this.trackAlive(\k, \note), "note track plays");
		this.assert(this.trackAlive(\k, \chord), "chord track plays");
	}

	test_A11_unsupportedPattern_warnsAndReturnsThis {
		var r;
		main.k = "test";
		// prSeq, not seq: seq's try (A13) would hide an A11 regression
		r = this.threw { main.k.prSeq(\amp, (a: 1)) };
		this.assert(r.isNil, "prSeq(\\amp, an Event) warns instead of throwing (%)".format(r !? { r.errorString }));
		this.assert(this.ptrack(\k, \amp).isNil, "no \\amp track created");
		r = this.threw { main.k.prSeq(\note, \C) };
		this.assert(r.isNil, "prSeq(\\note, \\C) does not throw (%)".format(r !? { r.errorString }));
		r = main.k.seq(\amp, Object.new);
		this.assert(this.isAbsorber(r), "returns an I8TFailedSeq");
	}

	// ------------------------------------------------------------ A12 transforms before seq

	test_A12_transformsBeforeSeq_warnAndReturnThis {
		main.k = "test";
		[\reverse, \mirror, \mirror1, \mirror2, \pyramid, \random, \maybe, \rotate, \shift, \lace, \permute, \transport, \waitBefore, \x].do {|sel|
			var r, e = this.threw { r = main.k.perform(sel, 1) };
			this.assert(e.isNil, "k.% before seq does not throw (%)".format(sel, e !? { e.errorString }));
		};
		this.assert(main.k.reverse === main.k, "returns the instrument");
		this.assertEquals(main.k.duration, 0, "duration with no pattern is 0");
		main.k.seq("1 0 0");
		this.threw { main.k.reverse };
		this.assert(caught.isNil, "reverse after seq still works");
	}

	// ------------------------------------------------------------ A13 seq never throws

	test_A13_throwingPattern_warnsKeepsTrackAndReturnsThis {
		var r, e;
		main.k = "test";
		main.k.seq("1 0 1 0");
		(this.bar * 1.5).wait;
		e = this.threw { r = main.k.seq(this.badPattern) };
		this.assert(e.isNil, "seq with a pattern that throws does not throw (%)".format(e !? { e.errorString }));
		this.assert(this.isAbsorber(r), "seq returns an I8TFailedSeq");
		(this.bar * 2).wait;
		this.assert(this.trackAlive(\k), "previous pattern keeps playing");
		this.assertEquals(this.ptrack(\k).newSequenceInfo.asArray.collect(_[\val]).size, 4, "previous pattern untouched");
	}

	// ------------------------------------------------------------ A15 clock

	test_A15_clockRejectsZeroNegativeNonNumber {
		main.k = "test";
		main.k.seq("1 0 1 0");
		main.k.clock = 2;
		[0, -1, nil, "2", 1000].do {|v|
			var e = this.threw { main.k.clock = v };
			this.assert(e.isNil, "clock = % does not throw (%)".format(v.cs, e !? { e.errorString }));
			this.assertEquals(main.k.clock, 2, "clock = % keeps clock 2".format(v.cs));
		};
		this.threw { main.k.setClock(0) };
		this.assert(caught.isNil, "setClock(0) does not throw");
		main.k.clock = 4;
		this.assertEquals(main.k.clock, 4, "valid clock accepted");
	}

	// ------------------------------------------------------------ A17 repeat

	test_A17_repeatInfNegativeString_rejected_hugeClamped {
		var reps = { this.ptrack(\k).sequence.last.parameters[\repeat] };
		main.k = "test";
		main.k.seq("1 0 1 0").x(2);
		[inf, -1, "2", 0/0].do {|v|
			this.threw { main.k.x(v) };
			this.assert(caught.isNil, "x(%) does not throw".format(v.cs));
			this.assertEquals(reps.value, 2, "x(%) keeps repeat 2".format(v.cs));
		};
		main.k.x(1e6);
		this.assertEquals(reps.value, Sequenceable.maxRepeat, "x(1e6) clamped");
		main.k.x(3);
		this.assertEquals(reps.value, 3, "x(3) accepted");
	}

	// ------------------------------------------------------------ A18 multi-pattern without parameter

	test_A18_multiPatternWithoutParameter_warnsInsteadOfHanging {
		var r, e;
		main.k = "test";
		main.k.seq("1 0 1 0");
		e = this.threw { r = main.k.seq([["1 0"], ["1 1"]]) };
		this.assert(e.isNil, "does not throw (%)".format(e !? { e.errorString }));
		this.assert(this.isAbsorber(r), "returns an I8TFailedSeq");
		(this.bar * 2).wait;
		this.assert(this.trackAlive(\k), "previous pattern keeps playing");
	}

	// ------------------------------------------------------------ R2 chained calls after a failed seq

	badPattern { ^[TestI8TThrowingChord.raw] }

	vals {|name| ^this.ptrack(name).newSequenceInfo.asArray.collect(_[\val]) }

	test_R2_failedSeq_chainedReverse_leavesPlayingPatternAlone {
		var before;
		main.k = "test";
		main.k.seq("1 2 3 4");
		before = this.vals(\k);
		main.k.seq(this.badPattern).reverse;
		this.assertEquals(this.vals(\k), before, "playing pattern not reversed");
		main.k.seq(\amp, (a: 1)).reverse.x(5).speed(2);
		this.assertEquals(this.vals(\k), before, "unsupported pattern: whole chain swallowed");
		main.k.seq("1 2 3 4").reverse;
		this.assertEquals(this.vals(\k), before.reverse, "a successful seq chains normally");
	}

	test_R2_failedSeq_chainedX_leavesRepeatAlone {
		var reps = { this.ptrack(\k).sequence.last.parameters[\repeat] };
		main.k = "test";
		main.k.seq("1 2 3 4").x(2);
		main.k.seq(this.badPattern).x(5);
		this.assertEquals(reps.value, 2, "x(5) chained after a failed seq ignored");
		main.k.seq(this.badPattern).speed(4);
		this.assert(this.ptrack(\k).sequence.last.parameters[\speed] != 4, "speed chained after a failed seq ignored");
	}

	// Q5: only the chain is swallowed; the next statements apply
	test_Q5_failedSeq_nextStatementsApply {
		var r, reps = { this.ptrack(\k).sequence.last.parameters[\repeat] }, before;
		main.k = "test";
		main.k.seq("1 2 3 4");
		before = this.vals(\k);
		r = main.k.seq(this.badPattern);
		this.assert(this.isAbsorber(r), "a failed seq returns an I8TFailedSeq (got %)".format(r.class));
		main.k.x(4);
		this.assertEquals(reps.value, 4, "i.k.x(4) as the next statement applies");
		main.k.reverse;
		this.assertEquals(this.vals(\k).keep(4), before.reverse, "i.k.reverse applies");
		main.k.speed = 2;
		this.assertEquals(this.ptrack(\k).sequence.last.parameters[\speed], 2.0, "i.k.speed = 2 applies");
	}

	test_Q5_groupAndProxyChains_areSwallowed {
		var member, r, fmBefore, memberBefore, bad, e;
		main.g = (a: 'test');
		member = main.g.dictionary[\a];
		main.g.seq("1 2 3 4");
		memberBefore = this.vals(member.name);
		bad = this.badPattern;
		// before 66e2abb the group seq (collect) died here with 'put' not understood
		e = try { r = main.g.seq(bad); nil } {|err| err };
		this.assert(e.isNil, "group seq(bad) does not throw (%)".format(e !? { e.errorString }));
		this.assert(this.isAbsorber(r), "group seq(bad) returns an I8TFailedSeq (got %)".format(r.class));
		e = try { main.g.seq(bad).reverse.x(3); nil } {|err| err };
		this.assert(e.isNil, "group chain does not throw (%)".format(e !? { e.errorString }));
		this.assertEquals(this.vals(member.name), memberBefore, "member pattern untouched");
		main.k = "test";
		main.k.fm.seq("1 2 3");
		fmBefore = this.ptrack(\k, \fm).sequence.last.parameters[\repeat];
		r = main.k.fm.seq(this.badPattern);
		this.assert(this.isAbsorber(r), "proxy seq(bad) returns an I8TFailedSeq (got %)".format(r.class));
		main.k.fm.seq(this.badPattern).x(3);
		this.assertEquals(this.ptrack(\k, \fm).sequence.last.parameters[\repeat], fmBefore, "proxy chain x(3) swallowed");
	}

	// ------------------------------------------------------------ Q1 / Q2 / Q3 / Q4 / nit

	test_Q1_removedMember_staysStoppedOnMainPlayAndRestore {
		var member;
		main.play;
		main.drums = [\test, \test2, \test3];
		main.drums.seq("1 0 1 0");
		member = main.drums.dictionary[2];
		main.drums = [\test, \test2];
		main.stop;
		main.play;
		this.assertEquals(member.playing, false, "i.stop; i.play does not restart a removed member");
		main.clear;
		main.restore;
		this.assertEquals(member.playing, false, "i.clear; i.restore does not restart it either");
		this.assertEquals(main.drums.dictionary[0].playing, true, "kept members play");
	}

	test_Q2_groupAsNewMember_isSkipped_keepsItsName {
		var e;
		main.hats = (a: 'test');
		main.small = [\test];
		e = try { main.small = [\test, main.hats]; nil } {|err| err };
		this.assert(e.isNil, "does not throw (%)".format(e !? { e.errorString }));
		this.assertEquals(main.hats.name, \hats, "i.hats keeps its name");
		this.assert(main.nodes[\small_1].isNil, "no nodes entry for the skipped member");
		this.assert(main.lastWarning.asString.contains("is a group"), "warns (%)".format(main.lastWarning));
	}

	// Q3 / Q4 / nit while the library reloads (see test_R7_libraryNamesWhileLoading_neverThrow)
	test_Q3Q4_loaderWindow_hintAndNoWrongResolution {
		var settled = I8TSynthLoader.synthsLoaded, names = [\test, \strings, \cymbal, \violin];
		var settledDefs, m, folder;
		settledDefs = names.collect {|n| main.put(("s_" ++ n).asSymbol, n); main[("s_" ++ n).asSymbol] !? { |p| p.synthdef } };
		protect {
			I8TSynthLoader.synthsLoaded = nil;
			folder = I8TSynthLoader().loadSynths(I8THeadless.root +/+ "Sounds/SynthDefs/*");
			folder.name = 'root';
			m = I8THeadless.makeMain;
			names.do {|n, idx|
				var key = ("w_" ++ n).asSymbol, p;
				m.put(key, n);
				p = m[key];
				this.assert(p.isNil or: { p.synthdef.name == settledDefs[idx].tryPerform(\name) },
					"% resolves to the settled def or not at all (window % vs settled %)".format(n, p !? { p.synthdef.name }, settledDefs[idx].tryPerform(\name)));
			};
			m.put(\w_typo, \kick);
			this.assert(m[\w_typo].notNil or: { m.lastWarning.asString.contains("may still be loading") },
				"unresolved library name hints that the library may still be loading (%)".format(m.lastWarning));
			m.put(\w_none, \i8tNoSuchSynth);
			this.assert(m.lastWarning.asString.contains("no synth or folder named 'i8tNoSuchSynth'"), "a name found nowhere gets the plain warning (%)".format(m.lastWarning));
			this.assert(m.lastWarning.asString.contains("may still be loading").not, "... without the loading hint");
			1.wait;
		} {
			I8THeadless.disposeMain(m);
			I8TSynthLoader.synthsLoaded = settled;
		};
	}

	// V4: the hint depends on the folder tree, not on time
	test_V4_settledTypo_getsNoLoadingHint {
		main.k = \i8tTypoSynthName;
		this.assert(main.lastWarning.asString.contains("no synth or folder named 'i8tTypoSynthName'"), "plain warning (%)".format(main.lastWarning));
		this.assert(main.lastWarning.asString.contains("may still be loading").not, "no loading hint for a typo once loaded");
	}

	test_nit_groupOfOnlyUnresolvableNames_isNotRegistered {
		var name = this.storedDef;
		main.bad = [name];
		this.assert(main.groups[\bad].isNil, "no group registered");
		this.assert(main.lastWarning.asString.contains("could be created"), "warns (%)".format(main.lastWarning));
		main.empty = ();
		this.assert(main.groups[\empty].notNil, "an explicitly empty group is still allowed");
	}

	// ------------------------------------------------------------ R7 stored defs / loader window

	storedDef {
		// .store: SynthDescLib then holds a SynthDesc whose .def is an empty,
		// nameless SynthDef (SynthDef.synthDefDir is redirected by I8THeadless)
		SynthDef(\i8tTestStored, {|out = 0, gate = 1, amp = 0.1|
			Out.ar(out, SinOsc.ar * amp * EnvGen.kr(Env.asr, gate, doneAction: 2) ! 2)
		}).store;
		^\i8tTestStored
	}

	test_R7_storedDef_put_warnsInsteadOfThrowing {
		var name = this.storedDef, e;
		e = try { main.s = name; nil } {|err| err };
		this.assert(e.isNil, "i.s = <stored def> does not throw (%)".format(e !? { e.errorString }));
		this.assert(main[\s].isNil, "nothing stored");
		this.assert(main.lastWarning.asString.contains("was stored, not added"), "specific warning (%)".format(main.lastWarning));
	}

	test_R7_storedDef_inGroup_warnsInsteadOfThrowing {
		var name = this.storedDef, e, before;
		e = try { main.g1 = [name]; nil } {|err| err };
		this.assert(e.isNil, "group create with a stored def does not throw (%)".format(e !? { e.errorString }));
		this.assert(main[\g1].isNil or: { main[\g1].dictionary.values.every {|m| m.synthdef.notNil and: { m.synthdef.name.notNil } } },
			"no member with a nameless synthdef");
		main.g2 = [\test];
		before = main.g2.dictionary[0].synthdef;
		e = try { main.g2 = [name]; nil } {|err| err };
		this.assert(e.isNil, "group update with a stored def does not throw (%)".format(e !? { e.errorString }));
		this.assert(main.g2.dictionary[0].synthdef === before, "member keeps its synth");
	}

	// i = INSTRUMENT(); i.kick = 'kick' in one block: the loader's refs are
	// built by a Task 0.1-0.4 s later. Reproduce by reloading the library and
	// assigning every top-level name before that Task has run.
	test_R7_libraryNamesWhileLoading_neverThrow {
		var settled = I8TSynthLoader.synthsLoaded, names, fresh, m, thrown = List.new, players = 0, folder;
		names = settled.keys.asArray.select {|k| main.synthLoader.validateFolderName(k) or: { main.synthLoader.validateSynthName(k) } };
		protect {
			I8TSynthLoader.synthsLoaded = nil;
			folder = I8TSynthLoader().loadSynths(I8THeadless.root +/+ "Sounds/SynthDefs/*");
			folder.name = 'root';
			m = I8THeadless.makeMain; // no wait: refs not built yet
			names.do {|n, idx|
				var key = ("w" ++ idx).asSymbol;
				var e = try { m.put(key, n); nil } {|err| err };
				if( e.notNil ) { thrown.add("% (%)".format(n, e.errorString)) };
				if( m[key].isKindOf(I8TSynthPlayer) ) { players = players + 1 };
			};
			("R7 loader window: % names, % SynthPlayers, % threw".format(names.size, players, thrown.size)).postln;
			this.assert(thrown.isEmpty, "no library name throws while loading (% threw: %)".format(thrown.size, thrown.keep(3)));
			this.assert(players > 0, "some names already resolve while loading (%)".format(players));
			1.wait; // let the reload's Task finish before restoring
		} {
			I8THeadless.disposeMain(m);
			I8TSynthLoader.synthsLoaded = settled;
		};
	}

	// ------------------------------------------------------------ R8 removed members stay removed

	test_R8_removedGroupMember_doesNotComeBackOnPlay {
		var member;
		main.drums = [\test, \test2, \test3];
		main.drums.seq("1 0 1 0");
		member = main.drums.dictionary[2];
		main.drums = [\test, \test2];
		this.assertEquals(member.playing, false, "removed member stopped");
		main.drums.stop;
		main.drums.play;
		this.assertEquals(member.playing, false, "group play does not restart the removed member");
		main.drums = [\test, \test2, \test4];
		this.assert(main.drums.childrenStopped[2] != true, "stopped flag cleared on re-add");
		this.assertEquals(main.drums.dictionary[2].playing, true, "re-added member plays");
		this.assertEquals(main.drums.dictionary[2].synthdef.name.asSymbol, I8THeadless.synthDef(main, \test4).name.asSymbol, "re-added member uses the new synth");
	}

	// ------------------------------------------------------------ R9 group member that is a group

	test_R9_groupAsMember_doesNotNilTheSynthdef {
		var before, e;
		main.hats = (a: 'test');
		main.drums = [\test, \test2];
		before = main.drums.dictionary[1].synthdef;
		e = try { main.drums = [\test, main.hats]; nil } {|err| err };
		this.assert(e.isNil, "does not throw (%)".format(e !? { e.errorString }));
		this.assert(main.drums.dictionary[1].synthdef === before, "member keeps its synthdef (got %)".format(main.drums.dictionary[1].synthdef));
		this.assert(main.lastWarning.asString.contains("left as it was"), "warns (%)".format(main.lastWarning));
	}

	// ------------------------------------------------------------ R10 folder without its own synth

	test_R10_folderWithOnlySubfolders_saysSo {
		var name = main.synthLoader.synths.keys.detect {|k|
			var f = main.synthLoader.getFolderByName(k);
			f.notNil and: { f.getMainSynthDef.isNil }
		};
		this.assert(name.notNil, "found a folder with no synth of its own");
		if( name.notNil ) {
			main.c = name;
			this.assert(main[\c].isNil, "nothing stored");
			this.assert(main.lastWarning.asString.contains("has no synth of its own"), "folder warning (%)".format(main.lastWarning));
		};
	}

	// ------------------------------------------------------------ V2 seq in operand position

	// the injected error unwinds through I8TPattern.init's collect
	test_V2_failedSeq_inOperandPosition_leavesCallerIntact {
		var bad = this.badPattern, before, e, x, y, z, w;
		main.k = "test";
		main.k.seq("1 2 3 4");
		before = this.vals(\k);

		e = try { w = main.k.seq(bad).x(5).reverse; nil } {|err| err };
		this.assert(e.isNil, "(a) chain: no stray error (%)".format(e !? { e.errorString }));
		this.assert(this.isAbsorber(w), "(a) chain returns the absorber (%)".format(w.class));

		e = try { x = [main.k.seq(bad), 7]; nil } {|err| err };
		this.assert(e.isNil, "(b) array literal: no stray error (%)".format(e !? { e.errorString }));
		this.assert(x.notNil and: { this.isAbsorber(x[0]) } and: { x[1] == 7 }, "(b) [seq(bad), 7] is [absorber, 7] (%)".format(x));

		e = try { y = "% %".format(1, main.k.seq(bad).class); nil } {|err| err };
		this.assert(e.isNil, "(b) format: no stray error (%)".format(e !? { e.errorString }));
		this.assertEquals(y, "1 I8TFailedSeq", "(b) format result");

		e = try { z = [1, 2].collect {|n| main.k.seq(bad) }; nil } {|err| err };
		this.assert(e.isNil, "(c) inside collect: no stray error (%)".format(e !? { e.errorString }));
		this.assert(z.notNil and: { z.every {|v| this.isAbsorber(v) } }, "(c) collect gives absorbers (%)".format(z));

		this.assertEquals(this.vals(\k), before, "playing pattern untouched");
	}

	// ------------------------------------------------------------ W1 / W2 absorber paths

	test_W1_nilAndMissingPatterns_swallowTheChain {
		var reps = { this.ptrack(\k).sequence.last.parameters[\repeat] }, before;
		main.k = "test";
		main.k.seq("1 2 3 4").x(2);
		before = this.vals(\k);
		main.k.seq(\amp).x(9);
		this.assertEquals(reps.value, 2, "seq(\\amp).x(9) leaves repeat at 2");
		main.k.seq(nil).reverse;
		this.assertEquals(this.vals(\k), before, "seq(nil).reverse leaves the pattern");
		main.k.seq(Object.new).x(3);
		this.assertEquals(reps.value, 2, "seq(Object.new).x(3) leaves repeat at 2");
	}

	test_W2_storedAbsorber_forwardsNonChainCalls {
		var p, d;
		main.k = "test";
		main.k.seq("1 2 3 4");
		p = main.k.seq(this.badPattern);
		p.seq("5 6");
		this.assertEquals(this.vals(\k).collect(_.asString), ["5", "6"], "p.seq(\"5 6\") reaches the instrument");
		p.stop;
		this.assertEquals(main.k.playing, false, "p.stop stops the instrument");
		p.play;
		this.assertEquals(main.k.playing, true, "p.play plays it");
		d = p.duration;
		this.assert(d.isNumber, "p.duration is the instrument's (%)".format(d));
		p.x(7);
		this.assert(this.ptrack(\k).sequence.last.parameters[\repeat] != 7, "p.x(7) is still swallowed");
	}

	// X1: a forwarded call that returns the instrument keeps the absorber in the chain
	test_X1_forwardedCallsDoNotHandTheChainBack {
		var reps = { this.ptrack(\k).sequence.last.parameters[\repeat] }, bad = this.badPattern, p;
		main.k = "test";
		main.k.seq("1 2 3 4").x(2);
		main.k.seq(bad).at(0).x(9);
		this.assertEquals(reps.value, 2, "seq(bad).at(0).x(9)");
		main.k.seq(bad)[0].x(9);
		this.assertEquals(reps.value, 2, "seq(bad)[0].x(9)");
		main.k.seq(bad).amp_(0.5).x(9);
		this.assertEquals(reps.value, 2, "seq(bad).amp_(0.5).x(9)");
		main.k.seq(bad).fx_(\reverb).x(9);
		this.assertEquals(reps.value, 2, "seq(bad).fx_(\\reverb).x(9)");
		p = main.k.seq(bad);
		p.seq("7 8").x(3);
		this.assertEquals(this.vals(\k).collect(_.asString).keep(2), ["7", "8"], "p.seq(\"7 8\") applies");
		this.assertEquals(reps.value, 3, "p.seq(\"7 8\").x(3) applies");
	}

	// Z1: the shorthands hand the chain back only when they created a pattern
	test_Z1_shorthandsWithoutANewPattern_keepTheChainSwallowed {
		var reps = { this.ptrack(\k).sequence.last.parameters[\repeat] }, bad = this.badPattern, p, member, gReps, before;
		// the pattern event playing before each chain must keep repeat 2. (With the
		// synth lane's P7, trigger("1 0") creates a new pattern, and the chain then
		// rightly continues on that new one: only the old event is checked.)
		var playing = { main.k.seq("1 2 3 4").x(2); this.ptrack(\k).sequence.last };
		var ev;
		main.k = "test";
		ev = playing.value;
		main.k.seq(bad).trigger("1 0").x(9);
		this.assertEquals(ev.parameters[\repeat], 2, "seq(bad).trigger(\"1 0\").x(9)");
		ev = playing.value;
		main.k.seq(bad).trigger.x(9);
		this.assertEquals(ev.parameters[\repeat], 2, "seq(bad).trigger.x(9)");
		this.assertEquals(reps.value, 2, "seq(bad).trigger.x(9): no new pattern either");
		ev = playing.value;
		main.k.seq(bad).note.x(9);
		this.assertEquals(ev.parameters[\repeat], 2, "seq(bad).note.x(9)");
		this.assertEquals(reps.value, 2, "seq(bad).note.x(9): trigger repeat unchanged");
		main.g = (a: 'test');
		member = main.g.dictionary[\a];
		main.g.seq("1 2");
		gReps = { main.sequencer.sequencerTracks[member.name].parameterTracks[\trigger].sequence.last.parameters[\repeat] };
		before = gReps.value;
		main.g.seq(bad).fx(\reverb).x(9);
		this.assertEquals(gReps.value, before, "group seq(bad).fx(\\reverb).x(9)");
		p = main.k.seq(bad);
		p.seq("5 6").x(3);
		this.assertEquals(reps.value, 3, "p.seq(\"5 6\").x(3) applies");
		p = main.k.seq(bad);
		p.note("0 4").x(2);
		this.assertEquals(this.ptrack(\k, \note).sequence.last.parameters[\repeat], 2, "p.note(\"0 4\").x(2) applies");
	}

	// ------------------------------------------------------------ chores (f) transpose

	// transpose is the right spelling of transport; transport stays and does the same. A line
	// evaluated twice leaves what it leaves once (seq makes the pattern again); a bare transpose
	// moves the pattern again, as transport always did. The transport values are main's
	// (measured 12-05 on 1b814f0): they pin the untouched name.
	test_f_transposeDoesWhatTransportDoes {
		var vals = {|param| this.ptrack(\k, param).newSequenceInfo.asArray.collect(_[\val]) }, r, before;
		main.k = "test";
		// notes: n semitones
		main.k.note("0 2 3 5").transport(3);
		this.assertEquals(vals.(\note), [3, 5, 6, 8], "transport(3) moves notes 3 semitones (as on main)");
		r = main.k.note("0 2 3 5").transpose(3);
		this.assertEquals(vals.(\note), [3, 5, 6, 8], "note(..).transpose(3) == note(..).transport(3)");
		this.assert(r === main.k, "transpose returns the instrument, so it chains");
		main.k.note("0 2 3 5").transpose(3);
		this.assertEquals(vals.(\note), [3, 5, 6, 8], "the line evaluated twice == once");
		main.k.transpose(2);
		this.assertEquals(vals.(\note), [5, 7, 8, 10], "a bare transpose(2) moves the pattern again");
		main.k.transport(-2);
		this.assertEquals(vals.(\note), [3, 5, 6, 8], "transport and transpose move the same pattern");
		// degrees: n scale steps, accidentals kept
		main.k.degree("0 2b 4,6").transport(1);
		this.assertEquals(vals.(\degree), ["1", "3b", "5,7"], "transport(1) on degrees (as on main)");
		main.k.degree("0 2b 4,6").transpose(1);
		this.assertEquals(vals.(\degree), ["1", "3b", "5,7"], "transpose(1) == transport(1) on degrees");
		main.k.degree("0 2b 4,6").transpose(1);
		this.assertEquals(vals.(\degree), ["1", "3b", "5,7"], "degrees: the line evaluated twice == once");
		// before any seq: a warning, nothing thrown, the instrument returned (as transport)
		main.j = "test";
		this.threw { r = main.j.transpose(2) };
		this.assert(caught.isNil and: { r === main.j }, "transpose before seq: no throw, returns the instrument (%)".format(caught !? { caught.errorString }));
		// after a failed seq the chained transpose is swallowed: the playing pattern stays
		main.k.note("0 2 3 5");
		before = vals.(\note);
		main.k.seq(\note, Object.new).transpose(5);
		this.assertEquals(vals.(\note), before, "seq(bad).transpose(5) leaves the playing pattern alone");
		main.k.seq(\note, Object.new).transport(5);
		this.assertEquals(vals.(\note), before, "seq(bad).transport(5) too (as on main)");
	}
}

// a chord whose I8TPattern conversion throws (injects an error inside seq).
// Not an Array subclass overriding isString: that throws from inside
// primitives that print/format the array and corrupted the caller's frame.
TestI8TThrowingChord : I8TChord {
	*raw {|maxSize = 0| _BasicNew ^this.primitiveFailed }
	isLazy { Error("TestI8TThrowingChord: injected").throw }
}
