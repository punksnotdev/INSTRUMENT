// Regression tests for the synth-player fixes (P1-P10).
// Everything runs against a never-booted fake server whose NetAddr is an
// I8TTestTrapAddr: every OSC message is logged, nothing is sent.
// Run headless with Tests/Core/Instruments/runSynthTests.scd.
TestI8TSynthPlayerFixes : UnitTest {
	classvar <main, <fake, <gated, <perc, <fxDef, keyCount = 0;
	var created;

	*setupMain {
		if(main.notNil) { ^main };
		fake = I8TTestTrapAddr.fakeServer;
		Server.default = fake;
		Server.local = fake;
		SynthDef.synthDefDir = Platform.defaultTempDir +/+ "i8t-synth-tests/";
		File.mkdir(SynthDef.synthDefDir);
		I8TTestTrapAddr.resetLog;
		gated = SynthDef(\i8tTestGate, {|out=0, freq=440, amp=0.1, gate=1, cutoff=1000|
			Out.ar(out, LPF.ar(Saw.ar(freq), cutoff) * EnvGen.kr(Env.asr(0.01, 1, 0.1), gate, doneAction: 2) * amp ! 2)
		}).add;
		perc = SynthDef(\i8tTestPerc, {|out=0, freq=440, amp=0.1, cutoff=1000|
			Out.ar(out, LPF.ar(Saw.ar(freq), cutoff) * EnvGen.kr(Env.perc(0.01, 0.1), doneAction: 2) * amp ! 2)
		}).add;
		fxDef = SynthDef(\i8tTestFx, {|inBus=0, outBus=0, room=0.5|
			ReplaceOut.ar(outBus, FreeVerb.ar(In.ar(inBus, 2), 0.5, room))
		}).add;
		main = I8TMain(fake);
		I8TNode.graph = main;
		^main
	}

	setUp {
		this.class.setupMain;
		I8TTestTrapAddr.resetLog;
	}

	tearDown {
		main.stop;
		main.tempo = 120;
		// drop what this test added so later tests' main.play does not restart it
		(created ? []).do {|key|
			var node = main.nodes[key];
			if(node.notNil) { node.remove; main.nodes.removeAt(key) };
			main.sequencer.sequencerTracks.removeAt(key);
		};
		created = nil;
	}

	// a fresh instrument key per test so tracks never collide
	newKey {|base|
		var key;
		keyCount = keyCount + 1;
		key = (base ++ keyCount).asSymbol;
		created = created.add(key);
		^key
	}

	newPlayer {|def|
		var key = this.newKey("p");
		main.put(key, def);
		^main.nodes[key]
	}

	// tracks start on the next bar (quant = time signature beats): wait for it, then `beats` more
	waitBarThen {|beats|
		var bar = main.sequencer.timeSignature.beats;
		(((bar - (main.clock.beats % bar)) + beats) / main.clock.tempo + 0.05).wait;
	}

	// a poly SynthPlayer with no sequencer involvement
	rawPlayer {|def| ^I8TSynthPlayer.new(def, def.name.asSymbol, main) }

	defIDs {|defName|
		^I8TTestTrapAddr.sNews.select({|e| e[2][1].asSymbol == defName }).collect({|e| e[2][2] })
	}

	// every /s_new of `defName` has a later-stamped gate-0 /n_set for the same node
	checkAllReleased {|defName, label|
		var news = I8TTestTrapAddr.sNews.select({|e| e[2][1].asSymbol == defName });
		var offs = I8TTestTrapAddr.gateOffs;
		var unreleased = news.reject {|n|
			offs.any {|o| (o[2][1] == n[2][2]) and: { (o[0] + (o[1] ? 0)) > (n[0] + (n[1] ? 0)) } }
		};
		this.assert(news.size > 0, "% : notes were created (%)".format(label, news.size));
		this.assert(unreleased.isEmpty, "% : % of % notes released".format(label, news.size - unreleased.size, news.size));
	}

	lastSNewArg {|argName|
		var m = I8TTestTrapAddr.sNews.last;
		var k;
		if(m.isNil) { ^nil };
		m = m[2];
		k = m.indexOf(argName);
		^k !? { m[k + 1] }
	}

	noteEvent {|val, dur = 0.25| ^(val: val, amplitude: 0.5, duration: dur) }

	// ---------------------------------------------------------------- P1
	test_p1_gatedNotesAreReleasedAtFastTempo {
		var p = this.newPlayer(gated);
		main.tempo = 160;
		p.note("0 2 4 5");
		p.speed(4);
		main.play;
		this.waitBarThen(4);
		main.stop;
		1.wait;
		this.checkAllReleased(\i8tTestGate, "tempo 160 speed 4");
	}

	test_p1_gatedNotesAreReleasedAtSlowTempo {
		var p = this.newPlayer(gated);
		main.tempo = 90;
		p.note("0 2");
		main.play;
		this.waitBarThen(4);
		main.stop;
		2.wait;
		this.checkAllReleased(\i8tTestGate, "tempo 90");
	}

	test_p1_releaseIsSentWithServerLatency {
		// a note in the sequencer's time (R70: a live note's is a plain message, TestI8TMixerFixLiveNotes)
		var p = this.rawPlayer(gated);
		main.clock.sched(0, { p.trigger(\note, this.noteEvent(0, 0.1)); nil });
		0.5.wait;
		this.assert(I8TTestTrapAddr.gateOffs.size == 1, "one gate-0 sent");
		this.assert(I8TTestTrapAddr.gateOffs.every {|e| e[1].notNil }, "gate-0 is sent as a timestamped bundle");
	}

	// R1: a release goes only to a synth the NodeWatcher still holds (not started yet or
	// running); one that already sent /n_end (self-freeing def) gets no gate-0.
	// The watcher is fed /n_go and /n_end by hand, the way scsynth would.
	lastNewNode {
		var id = I8TTestTrapAddr.sNews.last[2][2];
		^NodeWatcher.newFrom(fake).nodes[id]
	}

	test_r1_releaseSkipsEndedButReachesPendingAndRunningNodes {
		var p = this.rawPlayer(gated), w = NodeWatcher.newFrom(fake), pending, running, ended, offsTo;
		offsTo = {|n| I8TTestTrapAddr.gateOffs.count {|e| e[2][1] == n.nodeID } };
		p.trigger(\note, this.noteEvent(0, 0.1));
		pending = this.lastNewNode;                        // never gets /n_go: shorter than latency
		p.trigger(\note, this.noteEvent(2, 0.1));
		running = this.lastNewNode; w.n_go(running);
		p.trigger(\note, this.noteEvent(4, 0.1));
		ended = this.lastNewNode; w.n_go(ended); w.n_end(ended);   // freed itself before its release
		p.trigger(\trigger, (val: 1, duration: 0.1));
		w.n_go(this.lastNewNode); w.n_end(this.lastNewNode);
		0.6.wait;
		this.assert(pending.notNil and: { running.notNil }, "synths are registered with the NodeWatcher on creation");
		this.assertEquals(offsTo.(pending), 1, "release sent to a node not started yet");
		this.assertEquals(offsTo.(running), 1, "release sent to a running node");
		this.assertEquals(offsTo.(ended), 0, "no release to a node that already ended");
		this.assertEquals(I8TTestTrapAddr.gateOffs.size, 2, "\\trigger path: no release to an ended node either");
	}

	// ---------------------------------------------------------------- P2
	test_p2_perNoteCostDoesNotGrowAndNoCollectionGrows {
		var p = this.rawPlayer(perc);
		var sizes, before, after, first, last, grown;
		sizes = { p.class.instVarNames.collect({|n| var v = p.instVarAt(n); if(v.isKindOf(Collection)) { [n, v.size] } }).select(_.notNil) };
		20.do { p.trigger(\trigger, (val: 1)) };
		before = sizes.value;
		first = { 500.do { p.trigger(\trigger, (val: 1)) } }.bench(false);
		4000.do { p.trigger(\trigger, (val: 1)) };
		last = { 500.do { p.trigger(\trigger, (val: 1)) } }.bench(false);
		after = sizes.value;
		"  P2 timing: first 500 notes % ms, last 500 % ms".format((first * 1000).round(0.1), (last * 1000).round(0.1)).postln;
		grown = after.select {|a| var b = before.detect {|x| x[0] == a[0] }; b.notNil and: { a[1] > b[1] } };
		this.assert(grown.isEmpty, "no player collection grows with note count (grew: %)".format(grown));
		this.assert(last < ((first * 3) + 0.05), "per-note cost flat: first 500 % ms, last 500 % ms".format((first * 1000).round(0.1), (last * 1000).round(0.1)));
	}

	// ---------------------------------------------------------------- P3
	test_p3_sequencedOctaveStringIsCoerced {
		var p = this.rawPlayer(perc), err;
		p.trigger(\octave, (val: "3"));
		this.assertEquals(p.octave, 3.0, "octave from parser string");
		p.trigger(\octave, (val: "r"));
		this.assertEquals(p.octave, 3.0, "rest leaves octave alone");
		p.trigger(\octave, (val: "x"));
		this.assertEquals(p.octave, 3.0, "non-numeric octave ignored");
		try { p.trigger(\note, this.noteEvent(0)) } {|e| err = e.errorString };
		this.assert(err.isNil, "note after sequenced octave does not throw (%)".format(err));
		this.assertFloatEquals(this.lastSNewArg(\freq), 36.midicps, "note plays at octave 3", 0.01);
	}

	test_p3_octaveTrackSurvivesSequencing {
		var p = this.newPlayer(perc);
		main.tempo = 120;
		p.seq(\octave, "3 5");
		p.note("0 2");
		main.play;
		this.waitBarThen(2);
		I8TTestTrapAddr.resetLog;
		this.waitBarThen(2);
		main.stop;
		this.assert(p.octave.isKindOf(Number), "octave is a number (%)".format(p.octave.class));
		this.assert(this.defIDs(\i8tTestPerc).size > 0, "notes still play after octave steps (% in the sampled window)".format(this.defIDs(\i8tTestPerc).size));
	}

	// ---------------------------------------------------------------- P4
	test_p4_constructionDoesNotLeakAudioBuses {
		var b, i0, i1;
		b = Bus.audio(fake, 2); i0 = b.index; b.free;
		50.do { this.rawPlayer(perc) };
		b = Bus.audio(fake, 2); i1 = b.index; b.free;
		this.assertEquals(i1, i0, "audio bus allocator does not advance across 50 constructions");
	}

	// ---------------------------------------------------------------- P5
	test_p5_synthPlayerRestKeepsParameter {
		var p = this.rawPlayer(perc);
		p.trigger(\cutoff, (val: "500"));
		p.trigger(\cutoff, (val: "r"));
		p.trigger(\cutoff, (val: \r));
		p.trigger(\cutoff, (val: nil));
		p.trigger(\note, this.noteEvent(0));
		this.assertEquals(this.lastSNewArg(\cutoff), 500.0, "rest does not turn cutoff into 0");
	}

	// R2: \synthdef, \key and \scale steps skip the parser's "r" too
	test_r2_synthdefKeyScaleRestsAreSkipped {
		var p = this.rawPlayer(perc), scaleBefore;
		p.trigger(\synthdef, (val: "r"));
		this.assert(p.synthdef === perc, "synthdef rest keeps the synthdef (%)".format(p.synthdef));
		p.trigger(\key, (val: "D"));
		scaleBefore = p.scaleOverride.copy;
		p.trigger(\key, (val: "r"));
		p.trigger(\scale, (val: "r"));
		p.trigger(\key, (val: nil));
		this.assertEquals(p.scaleOverride, scaleBefore, "key/scale rests leave the scale alone");
		p.trigger(\note, this.noteEvent(0));
		this.assertFloatEquals(this.lastSNewArg(\freq), 50.midicps, "note still in D", 0.01);
	}

	test_r5_onlyNilAndRAreRests {
		var p = this.rawPlayer(perc);
		this.assertEquals([nil, "r", \r, "rest", \rest, 0, "0", "R"].collect {|v| p.isRestValue(v) },
			[true, true, true, false, false, false, false, false], "SynthPlayer.isRestValue");
		this.assertEquals([nil, "r", \r, "rest", \rest, 0].collect {|v| I8TTestProxySpy.spy.isRestValue(v) },
			[true, true, true, false, false, false], "Proxy.isRestValue");
	}

	test_p5_proxyRestIsNotSent {
		var p = I8TTestProxySpy.spy;
		p.trigger(\cutoff, (val: "500"));
		p.trigger(\cutoff, (val: "r"));
		p.trigger(\cutoff, (val: nil));
		this.assertEquals(p.proxy.log.asArray, [[\cutoff, 500.0]], "only the numeric value reaches proxy.set");
	}

	test_p5_synthTriggerSendsNumbersAndSkipsRests {
		var s = I8TSynth.before(this.newKey("fx"), Group(fake), fxDef, [\inBus, 20, \outBus, 20]);
		var sets;
		I8TTestTrapAddr.resetLog;
		s.trigger(\room, (val: "0.1"));
		s.trigger(\room, (val: "r"));
		s.trigger(\room, (val: 0.7));
		sets = I8TTestTrapAddr.nSets.collect({|e| e[2].last });
		this.assert(sets.every(_.isKindOf(Number)), "n_set values are Numbers (%)".format(sets.collect(_.class)));
		this.assertEquals(sets.asArray, [0.1, 0.7], "n_set values are numbers and rests are skipped");
		s.free;
	}

	// ---------------------------------------------------------------- P6
	test_p6_triggerPathReleasesGatedSynths {
		var p = this.rawPlayer(gated);
		5.do { p.trigger(\trigger, (val: 1, duration: 0.1)) };
		1.wait;
		this.checkAllReleased(\i8tTestGate, "trigger x5 on gated def");
		this.assertEquals(I8TTestTrapAddr.gateOffs.size, 5, "one release per hit");
	}

	test_p6_triggerPathLeavesOneShotsAlone {
		var p = this.rawPlayer(perc);
		5.do { p.trigger(\trigger, (val: 1, duration: 0.1)) };
		1.wait;
		this.assertEquals(this.defIDs(\i8tTestPerc).size, 5, "5 one-shots created");
		this.assertEquals(I8TTestTrapAddr.gateOffs.size, 0, "no gate messages for a one-shot def");
	}

	// ---------------------------------------------------------------- P7
	test_p7_synthPlayerTriggerPatternShorthand {
		var p = this.newPlayer(perc), err;
		try { p.trigger("1 0") } {|e| err = e.errorString };
		this.assert(err.isNil, "i.x.trigger(\"1 0\") does not throw (%)".format(err));
		this.assert(main.sequencer.sequencerTracks[p.name].parameterTracks[\trigger].notNil, "trigger pattern is sequenced");
	}

	test_p7_proxyTriggerPatternShorthand {
		var np = NodeProxy.audio(fake, 2), key = this.newKey("lead"), p, err;
		np.source = {|freq=440, amp=0.1, t_trig=0| SinOsc.ar(freq) * amp ! 2 };
		main.put(key, np);
		p = main.nodes[key];
		this.assert(p.isKindOf(Proxy), "proxy created");
		try { p.trigger("1 0") } {|e| err = e.errorString };
		this.assert(err.isNil, "proxy.trigger(\"1 0\") does not throw (%)".format(err));
		this.assert(main.sequencer.sequencerTracks[p.name].parameterTracks[\trigger].notNil, "trigger pattern is sequenced");
	}

	// ---------------------------------------------------------------- P8
	test_p8_synthKeepsItsSynthdef {
		var s = I8TSynth.before(this.newKey("fx"), Group(fake), fxDef, []);
		this.assert(s.synthdef === fxDef, "I8TSynth.synthdef is the given def (%)".format(s.synthdef));
		s.free;
	}

	test_p8_fxSetWithoutFxSynthDoesNotThrow {
		var p = this.rawPlayer(perc), err;
		try { p.trigger(\fxSet, (val: 0.5)) } {|e| err = e.errorString };
		this.assert(err.isNil, "fxSet step with no fxSynth does not throw (%)".format(err));
	}

	// ---------------------------------------------------------------- P9
	test_p9_freedFxSynthStopsSequencing {
		var key = this.newKey("fx");
		var s = I8TSynth.before(key, Group(fake), fxDef, [\inBus, 20, \outBus, 20]);
		var id = s.synth.nodeID, sent;
		s.setupSequencer(main.sequencer);
		main.tempo = 240;
		s.seq(\room, "0.1 0.5 0.9");
		main.play;
		this.waitBarThen(3);
		sent = I8TTestTrapAddr.nSets.count {|e| e[2][1] == id };
		this.assert(sent > 0, "sequenced param reaches the live node (%)".format(sent));
		s.free;
		I8TTestTrapAddr.resetLog;
		this.waitBarThen(3);
		sent = I8TTestTrapAddr.nSets.count {|e| e[2][1] == id };
		main.stop;
		this.assertEquals(sent, 0, "no /n_set to the freed node");
		this.assert(main.sequencer.sequencerTracks[key].parameterTracks[\room].notNil, "patterns are kept");
	}

	test_p9_recreatedFxSynthKeepsSequencing {
		var key = this.newKey("fx");
		var s = I8TSynth.before(key, Group(fake), fxDef, [\inBus, 20, \outBus, 20]), s2, id2, sent;
		s.setupSequencer(main.sequencer);
		main.tempo = 240;
		s.seq(\room, "0.1 0.5 0.9");
		main.play;
		this.waitBarThen(1);
		// what I8TChannel does on fx re-evaluation: free the old, create and register the new
		s.free;
		s2 = I8TSynth.before(key, Group(fake), fxDef, [\inBus, 20, \outBus, 20]);
		s2.setupSequencer(main.sequencer);
		id2 = s2.synth.nodeID;
		I8TTestTrapAddr.resetLog;
		this.waitBarThen(3);
		sent = I8TTestTrapAddr.nSets.count {|e| e[2][1] == id2 };
		main.stop;
		s2.free;
		this.assert(sent > 0, "the replacement fx synth keeps receiving the sequenced param (%)".format(sent));
	}

	// R3: fx freed while playing, INSTRUMENT stopped, fx re-created: its track stays stopped
	test_r3_recreatedFxSynthStaysStoppedWhileInstrumentIsStopped {
		var key = this.newKey("fx");
		var s = I8TSynth.before(key, Group(fake), fxDef, [\inBus, 20, \outBus, 20]), s2, id2, sent;
		s.setupSequencer(main.sequencer);
		main.tempo = 240;
		s.seq(\room, "0.1 0.5 0.9");
		main.play;
		this.waitBarThen(1);
		s.free;
		main.stop;
		s2 = I8TSynth.before(key, Group(fake), fxDef, [\inBus, 20, \outBus, 20]);
		s2.setupSequencer(main.sequencer);
		id2 = s2.synth.nodeID;
		I8TTestTrapAddr.resetLog;
		this.waitBarThen(3);
		sent = I8TTestTrapAddr.nSets.count {|e| e[2][1] == id2 };
		s2.free;
		this.assertEquals(sent, 0, "no sequenced /n_set while INSTRUMENT is stopped");
	}

	// ---------------------------------------------------------------- P11
	// Proxy.hasControl / controlSize without try (a caught error corrupts the caller's operands in sclang 3.13)
	proxyWith {|source|
		var np = NodeProxy.audio(fake, 2), p = I8TTestProxySpy.spy;
		if( source.notNil ) { np.source = source };
		p.proxy_(np);
		^p
	}

	test_p11_controlQueriesOnProxyWithoutSource {
		var p = this.proxyWith(nil);
		this.assertEquals("%-%".format(p.hasControl(\notes), p.controlSize(\freqs)), "false-1", "no source: no controls, size 1");
	}

	test_p11_controlQueriesOnSourceWithoutControls {
		var p = this.proxyWith({ SinOsc.ar(440) ! 2 });
		this.assertEquals("%-%".format(p.hasControl(\notes), p.controlSize(\freqs)), "false-1", "source without controls");
	}

	test_p11_controlQueriesOnNormalProxy {
		var p = this.proxyWith({|notes = #[60, 64, 67], freqs = #[1, 2, 3], t_trig = 0| SinOsc.ar(freqs).sum * 0.1 ! 2 });
		this.assertEquals("%-%-%".format(p.hasControl(\notes), p.controlSize(\notes), p.controlSize(\freqs)), "true-3-3", "array controls found with their sizes");
	}

	test_p11_controlQueriesOnObjectWithoutControlNames {
		var p = I8TTestProxySpy.spy;   // fake proxy: does not respond to controlNames
		this.assertEquals("%-%".format(p.hasControl(\notes), p.controlSize(\freqs)), "false-1", "no controlNames: nothing thrown, caller's operands intact");
	}

	// controlNames yields an entry whose .name throws: the old try caught it mid-collect, which
	// corrupted the operands of the calling expression ("%".format(...) -> 'format' not understood)
	test_p11_throwingControlEntryDoesNotCorruptCaller {
		var p = I8TTestProxySpy.spy, result, err;
		p.proxy_(I8TTestBadControlsProxy.new);
		try { result = "%-%".format(p.hasControl(\notes), p.controlSize(\freqs)) } {|e| err = e.errorString };
		this.assert(err.isNil, "no error in the calling expression (%)".format(err));
		this.assertEquals(result, "false-1", "bad entries are ignored");
		err = nil;
		try { p.setChord([60, 64]) } {|e| err = e.errorString };
		this.assert(err.isNil, "setChord does not throw (%)".format(err));
		this.assertEquals(p.proxy.log.asArray, [[\t_trig, 1, \note, 60, \freq, 60.midicps]], "setChord falls back to the root");
	}

	test_p11_setChordSetsNotesAndFreqs {
		var p = this.proxyWith({|notes = #[60, 64, 67], freqs = #[1, 2, 3], t_trig = 0| SinOsc.ar(freqs).sum * 0.1 ! 2 });
		var fakeP = I8TTestProxySpy.spy;
		p.setChord([60, 64, 67]);
		this.assertEquals(p.proxy.get(\notes), [60, 64, 67], "\\notes set");
		this.assertEquals(p.proxy.get(\freqs).round(0.01), [60, 64, 67].midicps.round(0.01), "\\freqs set");
		fakeP.setChord([60, 64]);
		this.assertEquals(fakeP.proxy.log.asArray, [[\t_trig, 1, \note, 60, \freq, 60.midicps]], "no array control: root on \\note/\\freq");
	}

	// ---------------------------------------------------------------- P10
	test_p10_ampSetterRejectsNonNumbers {
		var p = this.rawPlayer(perc), err;
		p.amp = 0.5;
		p.amp = "loud";
		try { p.trigger(\trigger, (val: 1)); p.trigger(\note, this.noteEvent(0)) } {|e| err = e.errorString };
		this.assert(err.isNil, "notes after amp = \"loud\" do not throw (%)".format(err));
		this.assertFloatEquals(this.lastSNewArg(\amp), 0.25, "amp kept its previous value", 0.0001);
		p.amp("0.4");
		p.trigger(\note, this.noteEvent(0));
		this.assertFloatEquals(this.lastSNewArg(\amp), 0.2, "numeric string amp accepted", 0.0001);
	}

	test_p10_ampSetBeforeAnySynthDoesNotThrow {
		var p = this.rawPlayer(perc), err;
		try { p.amp = 0.3 } {|e| err = e.errorString };
		this.assert(err.isNil, "amp = 0.3 on a fresh player does not throw (%)".format(err));
	}

	test_p10_nonNumericAmpParameterIsIgnoredAtUse {
		var p = this.rawPlayer(perc), err;
		p.set(\amp, "loud");
		try { p.trigger(\trigger, (val: 1)); p.trigger(\note, this.noteEvent(0)) } {|e| err = e.errorString };
		this.assert(err.isNil, "notes after set(\\amp, \"loud\") do not throw (%)".format(err));
	}

	test_p10_octaveSetterRejectsNonNumbers {
		var p = this.rawPlayer(perc), err;
		p.octave = 3;
		p.octave = "x";
		this.assertEquals(p.octave, 3, "non-numeric octave keeps previous value");
		p.octave = "5";
		this.assertEquals(p.octave, 5.0, "numeric string octave accepted");
		p.octave = nil;
		this.assertEquals(I8TSynthPlayer.defaultOctave, 4, "one default octave constant");
		this.assertEquals(p.octave, I8TSynthPlayer.defaultOctave, "nil octave falls back to the default");
		try { p.trigger(\note, this.noteEvent(0)) } {|e| err = e.errorString };
		this.assert(err.isNil, "note after octave = nil does not throw (%)".format(err));
		this.assertFloatEquals(this.lastSNewArg(\freq), 48.midicps, "note plays at default octave", 0.01);
	}

	// ---------------------------------------------------------------- R24 (round 11-28)
	// `?` and `|` resolve once per play (I8TStepResolver). Rates are counted over N plays of
	// one step with a fixed seed, so each run is deterministic; the tolerance 0.03 is about
	// 3.8 standard deviations at p = 0.5, N = 4000 (sd = sqrt(0.25 / 4000) = 0.0079), so it
	// still holds if the draw order changes.
	r24Step {|step| ^if( step.isKindOf(String) ) { I8TParser.parse(step, 1)[0][0] } { step } }

	// [fraction of plays that made a synth, Dictionary amp -> count]
	r24Play {|p, step, n = 4000, seed = 2411|
		var played = 0, amps = Dictionary.new, e = this.r24Step(step);
		thisThread.randSeed = seed;
		n.do {
			I8TTestTrapAddr.resetLog;
			p.trigger(\trigger, e);
			if( I8TTestTrapAddr.sNews.notEmpty ) {
				var a = this.lastSNewArg(\amp);
				played = played + 1;
				amps[a] = (amps[a] ? 0) + 1;
			};
		};
		^[played / n, amps]
	}

	test_r24_maybePlaysOnceAtTheStatedRate {
		var p = this.rawPlayer(perc);
		[0.1, 0.25, 0.5, 0.75, 0.9].do {|prob|
			var r = this.r24Play(p, "1?" ++ prob);
			this.assertFloatEquals(r[0], prob, "\"1?%\" plays at % (got %)".format(prob, prob, r[0]), 0.03);
		};
		this.assertFloatEquals(this.r24Play(p, "1?")[0], 0.5, "bare \"1?\" plays half the steps", 0.03);
	}

	// the double check before R24: trigger skipped the step when probability > rand, then
	// doOperation played it when rand < probability. It only stayed hidden because the parser
	// hands the probability over as a String ("0.5" > 0.3 is false). A numeric probability
	// played (1 - p) * p: 25% for p = 0.5 (measured on df76ec9).
	test_r24_numericProbabilityIsAppliedOnce {
		var p = this.rawPlayer(perc);
		var step = (val: (operation: \maybe, probability: 0.5, val: "1"), amplitude: 0.5, duration: 1);
		var r = this.r24Play(p, step);
		this.assertFloatEquals(r[0], 0.5, "probability 0.5 (a Float) plays half the steps (got %)".format(r[0]), 0.03);
		// no probability given: 0.5, as the parser's bare `?`
		r = this.r24Play(p, (val: (operation: \maybe, val: "1"), amplitude: 0.5, duration: 1));
		this.assertFloatEquals(r[0], 0.5, "a \\maybe with no probability plays half the steps (got %)".format(r[0]), 0.03);
	}

	test_r24_orPicksOneAlternativeEachPlay {
		var p = this.rawPlayer(perc), r = this.r24Play(p, "1|0.5"), r3;
		this.assertEquals(r[0], 1, "\"1|0.5\" plays every step");
		this.assertEquals(r[1].keys.as(Set), Set[1.0, 0.5], "\"1|0.5\" sends only its two amps (%)".format(r[1]));
		this.assertFloatEquals((r[1][0.5] ? 0) / 4000, 0.5, "\"1|0.5\" picks each half the time", 0.03);
		// a third alternative used to stay glued to the second ("0.5|0.2" coerces to 0.5)
		r3 = this.r24Play(p, "1|0.5|0.2");
		this.assertEquals(r3[1].keys.as(Set), Set[1.0, 0.5, 0.2], "\"1|0.5|0.2\" sends its three amps (%)".format(r3[1]));
		[1.0, 0.5, 0.2].do {|a|
			this.assertFloatEquals((r3[1][a] ? 0) / 4000, 1/3, "\"1|0.5|0.2\" picks % a third of the time".format(a), 0.03);
		};
	}

	// "1?|0.5": the `?` wraps the `|` (the parser nests them); before R24 the `?` was dropped
	test_r24_nestedMaybeAndOrBothApply {
		var p = this.rawPlayer(perc), r = this.r24Play(p, "1?|0.5");
		this.assertFloatEquals(r[0], 0.5, "\"1?|0.5\" plays half the steps (got %)".format(r[0]), 0.03);
		this.assertEquals(r[1].keys.as(Set), Set[1.0, 0.5], "\"1?|0.5\" sends its two amps (%)".format(r[1]));
	}

	// r24PlainOsc captured on df76ec9 (main, before R24) with the same test code; the target group is "g"
	*r24PlainOscMain { ^"[ [ 9, \"i8tTestPerc\", 0, 0, \"g\", \"t_trig\", 1, \"amp\", 1.0, \"out\", nil ], [ 9, \"i8tTestPerc\", 1, 0, \"g\", \"t_trig\", 1, \"amp\", 0.5, \"out\", nil ], [ 9, \"i8tTestPerc\", 2, 0, \"g\", \"t_trig\", 1, \"amp\", 1.0, \"out\", nil ], [ 9, \"i8tTestPerc\", 3, 0, \"g\", \"t_trig\", 1, \"amp\", 1.0, \"out\", nil ], [ 9, \"i8tTestPerc\", 4, 0, \"g\", \"t_trig\", 1, \"amp\", 0.3, \"out\", nil ], [ 9, \"i8tTestPerc\", 5, 0, \"g\", \"t_trig\", 1, \"amp\", 1.0, \"out\", nil, \"cutoff\", 800.0 ], [ 9, \"i8tTestPerc\", 6, 0, \"g\", \"t_trig\", 1, \"freq\", 130.8127826503, \"note\", 48.0, \"amp\", 0.5, \"out\", nil, \"cutoff\", 800.0 ], [ 9, \"i8tTestPerc\", 7, 0, \"g\", \"t_trig\", 1, \"freq\", 155.56349186104, \"note\", 51.0, \"amp\", 0.5, \"out\", nil, \"cutoff\", 800.0 ], [ 9, \"i8tTestPerc\", 8, 0, \"g\", \"t_trig\", 1, \"freq\", 195.99771799087, \"note\", 55.0, \"amp\", 0.5, \"out\", nil, \"cutoff\", 800.0 ] ]" }

	// untouched == main: steps without `?` or `|` send the OSC df76ec9 sent (node IDs
	// normalised) and draw no random number
	r24PlainOsc {
		var p = this.rawPlayer(perc), out = List.new, ids = IdentityDictionary.new;
		var norm = {|id| ids[id] ?? { ids[id] = ids.size; ids[id] } };
		I8TTestTrapAddr.resetLog;
		[[\trigger, "1 0.5 r 0 1x2 0.3*2"], [\cutoff, "200 800 r"], [\trigger, "1"], [\note, "0 3 r 7"]].do {|pair|
			I8TParser.parse(pair[1], 1)[0].do {|e| p.trigger(pair[0], e) };
		};
		I8TTestTrapAddr.messages.do {|e|
			var m = e[2].copy;
			case
			{ I8TTestTrapAddr.isCmd(m, 9, "/s_new") } { m[2] = norm.(m[2]); m[4] = "g" }
			{ I8TTestTrapAddr.isCmd(m, 15, "/n_set") } { m[1] = norm.(m[1]) };
			out.add(m.collect {|x| if( x.isKindOf(Symbol) ) { x.asString } { x } });
		};
		^out.asArray
	}

	test_r24_plainStepsUntouched {
		var a, b, osc;
		thisThread.randSeed = 77; a = 1.0.rand;
		thisThread.randSeed = 77;
		osc = this.r24PlainOsc;
		b = 1.0.rand;
		this.assertEquals(b, a, "plain steps draw no random number");
		this.assertEquals(osc.cs, this.class.r24PlainOscMain, "plain steps send the OSC main sent");
	}

	// ---------------------------------------------------------------- R24 fix round (R66, 12-05)
	// A probability that is no number warns and plays at 0.5 (before: "abc" and a typo like
	// "o.5" read as 0, so the step never played); one outside 0..1 warns and is clamped. Each
	// offending probability warns once per session, so each test that counts warnings resets them
	// first (an earlier test may have warned the same string). The resolver's methods go through
	// tryPerform so the tree without the fix fails these tests instead of stopping at an error.
	r24ResetWarnings { I8TStepResolver.tryPerform(\resetWarnings) }
	r24Warns { ^I8TStepResolver.tryPerform(\warnCount) ? -1 }
	r24LastWarning { ^I8TStepResolver.tryPerform(\lastWarning).asString }
	r24Maybe {|probability, val = "1"| ^(val: (operation: \maybe, probability: probability, val: val), amplitude: 0.5, duration: 1) }

	// n plays of one step through I8TGuard, as the track plays it: [fraction that made a synth, errors]
	r24PlayGuarded {|p, step, n = 4000, seed = 2411|
		var played = 0, errs = 0, e = this.r24Step(step);
		thisThread.randSeed = seed;
		n.do {
			var r;
			I8TTestTrapAddr.resetLog;
			r = I8TGuard.run({ p.trigger(\trigger, e) });
			if( r[1].notNil ) { errs = errs + 1 };
			if( I8TTestTrapAddr.sNews.notEmpty ) { played = played + 1 };
		};
		^[played / n, errs]
	}

	test_r24_malformedProbabilityWarnsAndPlaysHalf {
		var p = this.rawPlayer(perc);
		this.r24ResetWarnings;
		// "1?0/0": the parser hands over "-nan"
		[["1?abc", "\"abc\""], ["1?o.5", "\"o.5\""], ["1?0.5.5", "\"0.5.5\""], ["1?0,5", "\"0,5\""], ["1?0/0", "\"-nan\""],
			[this.r24Maybe("x"), "\"x\""], [this.r24Maybe(\x), "'x'"], [this.r24Maybe(0/0), "nan"],
			// a line break or space inside it, or before it: a line of the string that is a number is not enough
			["1?o.5\n1 1", "o.5\n1".cs], ["1?0.9\n1 1", "0.9\n1".cs], ["1?\n1 1", "\n1".cs], ["1?0.9\t1", "0.9\t1".cs],
			[this.r24Maybe("abc\n0.9"), "abc\n0.9".cs], [this.r24Maybe("0.9\nabc"), "0.9\nabc".cs],
			[this.r24Maybe("0.9 1"), "0.9 1".cs], [this.r24Maybe(" 0.9"), " 0.9".cs], [this.r24Maybe("0.9 "), "0.9 ".cs]].do {|c|
			var before = this.r24Warns, r = this.r24Play(p, c[0]);
			this.assertFloatEquals(r[0], 0.5, "probability % plays half the steps (got %)".format(c[1], r[0]), 0.03);
			this.assertEquals(this.r24Warns - before, 1, "probability % warns once in 4000 plays".format(c[1]));
			this.assert(this.r24LastWarning.contains(c[1]) and: { this.r24LastWarning.contains("0.5") },
				"the warning names % and 0.5 (%)".format(c[1], this.r24LastWarning));
		};
	}

	test_r24_outOfRangeProbabilityWarnsAndIsClamped {
		var p = this.rawPlayer(perc);
		this.r24ResetWarnings;
		// "1?1/0" and "1?-1/0": the parser hands over "inf" and "-inf"
		[["1?2", 1, "\"2\""], ["1?1.5", 1, "\"1.5\""], ["1?1/0", 1, "\"inf\""], ["1?-1", 0, "\"-1\""], ["1?-0.5", 0, "\"-0.5\""],
			["1?-1/0", 0, "\"-inf\""], [this.r24Maybe(3), 1, "3"], [this.r24Maybe(-0.25), 0, "-0.25"], [this.r24Maybe(inf), 1, "inf"]].do {|c|
			var before = this.r24Warns, r = this.r24Play(p, c[0], 400);
			this.assertEquals(r[0], c[1], "probability % plays % of the steps (got %)".format(c[2], c[1], r[0]));
			this.assertEquals(this.r24Warns - before, 1, "probability % warns once in 400 plays".format(c[2]));
			this.assert(this.r24LastWarning.contains(c[2]) and: { this.r24LastWarning.contains("clamped to %".format(c[1].asFloat)) },
				"the warning names % and the clamp to % (%)".format(c[2], c[1].asFloat, this.r24LastWarning));
		};
		// the clamp itself: the rate alone cannot tell 2 from 1
		this.assertEquals(["2", "inf", "-1", "-inf", 3, -0.25].collect {|x| I8TStepResolver.probability(x) }, [1.0, 1.0, 0.0, 0.0, 1.0, 0.0],
			"out-of-range probabilities clamp to 0..1");
	}

	// untouched == main for a well-formed probability: no warning, the stated rate
	test_r24_validProbabilityDoesNotWarn {
		var p = this.rawPlayer(perc), before, probs;
		this.r24ResetWarnings;
		before = this.r24Warns;
		probs = ["1?", "1?0", "1?1", "1?0.5", "1?1/4", "1?.5", "1?+0.5", "1?1/100000", this.r24Maybe(0), this.r24Maybe(1), this.r24Maybe(0.3), this.r24Maybe(nil),
			// with spaces after it, and at the end of a line of a multi-line pattern (the line break stays on the step)
			"1?0.25 ", "1?0.25  1", "1?0.25\n 1 1", "1?0.25\n", "1?0.25\r\n 1", "1?0.25\n\n\t 1", "(1 0.5)x2?0.25\n 1", "1?1/4\n1"]
			.collect {|s| this.r24Play(p, s, 50); I8TStepResolver.probability(this.r24Step(s).val.probability) };
		this.assertEquals(this.r24Warns - before, 0, "well-formed probabilities do not warn (%)".format(this.r24LastWarning));
		this.assertEquals(probs, [0.5, 0.0, 1.0, 0.5, 0.25, 0.5, 0.5, 0.00001, 0.0, 1.0, 0.3, 0.5] ++ (0.25 ! 8), "well-formed probabilities read as stated");
	}

	// the number check the fallback hangs on (String:asFloat reads "abc" as 0 and "0.5.5" as 0.5)
	test_r24_probabilityNumberCheck {
		var yes = ["0", "1", "0.5", ".5", "5.", "+1", "-0", "007", "1e-05", "2E+3", "inf", "-inf", "nan", "-nan",
			"0.5\n", "0.5\r\n", "0.5\n\t", "inf\n"];
		var no = ["", "abc", "o.5", "0.5.5", "0,5", "0.5e", "1e", ".", "+", "-", "e5", " 1", "1 ", "infinity", "0x1", "1/4", "Inf",
			"o.5\n1", "abc\n0.5", "0.5\nabc", "0.5\n1", "0.5 1", "0.5\t1", "0.5\r1", "\n0.5", "\t0.5", "0.5 \n", "0.5\n ", "\n", "inf\nabc", "abc\nnan"];
		this.assertEquals(yes.reject {|s| I8TStepResolver.tryPerform(\isNumberString, s) == true }, [], "these are numbers");
		this.assertEquals(no.reject {|s| I8TStepResolver.tryPerform(\isNumberString, s) == false }, [], "these are not numbers");
	}

	// once per offending probability per session (coordinator, 12-05: no warning every cycle), through
	// I8TGuard as the track plays
	test_r24_probabilityWarnsOncePerSession {
		var p = this.rawPlayer(perc), before;
		this.r24ResetWarnings;
		before = this.r24Warns;
		// a malformed step that keeps playing: 8 cycles, each at a later logical time
		8.do { this.r24PlayGuarded(p, "1?abc", 50); 0.01.wait };
		this.assertEquals(this.r24Warns - before, 1, "\"1?abc\" played 8 cycles warns once");
		// a different offending probability warns once more, then stays quiet too
		4.do { this.r24PlayGuarded(p, "1?2", 50); 0.01.wait };
		this.r24PlayGuarded(p, "1?abc", 50);
		this.assertEquals(this.r24Warns - before, 2, "a different bad probability warns once more (2 in all)");
		// resetWarnings re-arms them
		this.r24ResetWarnings;
		this.r24PlayGuarded(p, "1?abc", 50);
		this.r24PlayGuarded(p, "1?abc", 50);
		this.assertEquals(this.r24Warns - before, 3, "after resetWarnings, \"1?abc\" warns again, once");
	}

	// nil or empty alternatives and hand-built operations: a rest, never a throw. Before, "|1"
	// ([nil, "1"]) threw asFloat on half the plays, and these hand-built steps threw on every play;
	// a \maybe with no val played nothing on main (df76ec9), and does again.
	test_r24_emptyAlternativesAndOddOperationsRest {
		var p = this.rawPlayer(perc), step = {|v| (val: v, amplitude: 0.5, duration: 1) };
		[["|1", 1/2, "\"|1\""], ["1||0.5", 2/3, "\"1||0.5\""], ["1|0.5|", 2/3, "\"1|0.5|\""],
			[step.((operation: \or)), 0, "(operation: \\or)"], [step.((operation: \or, val: [])), 0, "(operation: \\or, val: [])"],
			[step.((operation: \or, val: "1")), 1, "(operation: \\or, val: \"1\")"],
			[step.((operation: \maybe, probability: 1)), 0, "(operation: \\maybe, probability: 1)"],
			[step.((operation: \maybe, probability: 1, val: "")), 0, "(operation: \\maybe, probability: 1, val: \"\")"],
			// an empty array is empty too (the synth threw on it: 'if' on a non-Boolean)
			[step.((operation: \or, val: [[]])), 0, "(operation: \\or, val: [[]])"], [step.((operation: \or, val: [[], "1"])), 1/2, "(operation: \\or, val: [[], \"1\"])"],
			[step.((operation: \maybe, probability: 1, val: [])), 0, "(operation: \\maybe, probability: 1, val: [])"],
			[step.((operation: \maybe, probability: 1, val: (operation: \or, val: [[]]))), 0, "(operation: \\maybe, probability: 1, val: (operation: \\or, val: [[]]))"]].do {|c|
			var r = this.r24PlayGuarded(p, c[0]);
			this.assertEquals(r[1], 0, "% never throws (% errors in 4000 plays)".format(c[2], r[1]));
			this.assertFloatEquals(r[0], c[1], "% plays % of the steps (got %)".format(c[2], c[1].round(0.001), r[0]), 0.03);
		};
	}

	// end to end, pattern String to synth: a group `?` after a repeat plays every slot at p. The
	// repeat shares its steps, and the parser wrapped a shared step once per slot, so a step
	// repeated k times resolved k maybes and played at p^k ("(1 0.5)x2?0.5" at 0.25).
	test_r24_maybeOnARepeatPlaysEachSlotAtTheStatedRate {
		var p = this.rawPlayer(perc);
		[["(1 0.5)x2?0.5", 4, 0.5], ["(1 0.5)x3?0.5", 6, 0.5], ["(1 0.5)x3?0.9", 6, 0.9]].do {|c|
			var steps = I8TPattern(c[0]).pattern, played = 0 ! c[1], amps = { Set.new } ! c[1];
			this.assertEquals(steps.size, c[1], "% has % slots".format(c[0], c[1]));
			thisThread.randSeed = 2411;
			4000.do { steps.do {|e, i|
				I8TTestTrapAddr.resetLog;
				p.trigger(\trigger, e);
				if( I8TTestTrapAddr.sNews.notEmpty ) { played[i] = played[i] + 1; amps[i].add(this.lastSNewArg(\amp)) };
			} };
			(played / 4000).do {|r, i| this.assertFloatEquals(r, c[2], "%: slot % plays at % (got %)".format(c[0], i, c[2], r), 0.03) };
			this.assertEquals(amps, { |i| Set[[1.0, 0.5].wrapAt(i)] } ! c[1], "%: each slot sends its own amp".format(c[0]));
		};
	}

}

// Proxy with a fake NodeProxy that records set calls
I8TTestProxySpy : Proxy {
	*spy { ^this.raw.spyInit }
	*raw {|maxSize = 0| _BasicNew ^this.primitiveFailed }
	spyInit {
		proxy = I8TTestFakeNodeProxy.new;
		octave = 4;
	}
}

// fake proxy whose controlNames contains an entry that throws on .name
I8TTestBadControlsProxy : I8TTestFakeNodeProxy {
	controlNames { ^[I8TTestBadControl.new] }
}
I8TTestBadControl { name { ^nil.foo } }

I8TTestFakeNodeProxy {
	var <log;
	*new { ^super.new.init }
	init { log = List.new }
	set {|... args| log.add(args) }
}
