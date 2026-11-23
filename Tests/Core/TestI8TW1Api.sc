// Wave 1 lane L1 (API / naming): R7 typos, R8 reserved names, R11 name reuse,
// R12 group setters, R15 Proxy <-> SynthDef. Own fake-server main per test
// (Tests/Utilities/I8THeadless.sc): nothing is booted, no OSC leaves the process.
TestI8TW1Api : UnitTest {

	var main, caught;

	setUp {
		main = I8THeadless.makeMain;
		main.clock.tempo = 16; // 4 beats/bar -> 0.25 s per bar
	}

	tearDown {
		I8THeadless.disposeMain(main);
		main = nil;
	}

	bar { ^0.25 }

	// run func as a statement, keep the error it threw (or nil) in `caught`
	// (see TestI8TApiFixes:threw for why it must not sit in argument position)
	threw {|func| caught = nil; try { func.value } {|err| caught = err }; ^caught }

	// by class name, so this file compiles without the class under test
	isMissing {|x| ^x.class.name == \I8TMissing }

	trackCount { ^main.sequencer.sequencerTracks.size }

	// ------------------------------------------------------------ R7 typos

	test_r7_unknownInstrumentDoesNotThrow {
		var r, tracks, keys;
		main.k = "test";
		main.k.seq("1 0 1 0");
		tracks = this.trackCount;
		keys = main.keys.asArray.sort;
		this.threw { r = main.nope.seq("1 0 1 0") };
		this.assert(caught.isNil, "i.nope.seq(...) does not throw (got %)".format(caught.tryPerform(\errorString)));
		this.assert(this.isMissing(r), "i.nope.seq returns the stand-in (got %)".format(r.class));
		this.assert(main.lastWarning.asString.contains("nope"), "one warning names the typo: %".format(main.lastWarning));
		this.threw { main.nope.amp = 0.5; main.nope.fm.seq("1 2").x(2).speed(2); main.nope.stop; main.nope.play };
		this.assert(caught.isNil, "setters, parameter chains and transport on the stand-in do not throw");
		this.assertEquals(this.trackCount, tracks, "the stand-in registers no sequencer track");
		this.assertEquals(main.keys.asArray.sort, keys, "the stand-in adds no key to the main");
		this.assert(main.at(\nope).isNil, "i[\\nope] is still nil");
		(this.bar * 2).wait;
		this.assert(main.k.seq("1").class.name != \I8TMissing, "a real instrument is not replaced by the stand-in");
	}

	test_r7_closestName {
		main.kick = "test";
		main.kik;
		this.assert(main.lastWarning.asString.contains("did you mean 'kick'"), "suggests the closest name: %".format(main.lastWarning));
		main.zzzzzz;
		this.assert(main.lastWarning.asString.contains("did you mean").not, "no suggestion when nothing is close: %".format(main.lastWarning));
	}

	test_r7_standInHoldsOnlyTheName {
		var x = main.nope;
		this.assert(main[\nope].isNil, "i[\\nope].isNil still tells a missing name");
		this.assertEquals(x.slotAt(0), \nope, "the stand-in holds only the name, no instrument");
		this.assertEquals(x.class.instVarNames.size, 1, "the stand-in has no other state");
	}

	test_r7_failedAssignmentWarnsOnce {
		this.threw { main.k2 = "nopeSynth"; main.k2.seq("1") };
		this.assert(caught.isNil, "i.k2 = typo; i.k2.seq(...) does not throw");
		this.assert(main.lastWarning.asString.contains("nopeSynth"), "the warning that stays is the put's, naming the synth typo: %".format(main.lastWarning));
	}

	// review 2a: i.g.zz warned on every lookup (2000 lookups -> 2000 warnings); now once per
	// key per logical time, as i.nope does
	test_r7_groupTypoWarnsOncePerKeyPerTime {
		var c0, n;
		main.g = (a: 'test');
		c0 = I8TMissing.warnCount;
		2000.do { main.g.zz };
		n = I8TMissing.warnCount - c0;
		("2a warnings for 2000 lookups of i.g.zz: %".format(n)).postln;
		this.assertEquals(n, 1, "2000 lookups of i.g.zz in one evaluation warn once");
		main.g.yy.seq("1"); main.g.yy.amp = 0.5;
		this.assertEquals(I8TMissing.warnCount - c0, 2, "another typo key warns once on its own");
		this.assert(I8TMissing.lastWarning.asString.contains("yy"), "that warning names it: %".format(I8TMissing.lastWarning));
		0.01.wait;
		main.g.zz;
		this.assertEquals(I8TMissing.warnCount - c0, 3, "the same typo evaluated again later warns again");
		this.assert(main.g.zz.class.name == \I8TMissing, "the deduped lookup still returns the stand-in");
	}

	test_r7_unknownGroupMember {
		var r, a, before;
		main.g = (a: 'test');
		main.g.seq("1 0");
		a = main.g.dictionary[\a];
		before = a.tryPerform(\pattern);
		this.threw { r = main.g.zz.seq("1") };
		this.assert(caught.isNil, "i.g.zz.seq(...) does not throw (got %)".format(caught.tryPerform(\errorString)));
		this.assert(this.isMissing(r), "i.g.zz returns the stand-in");
		this.assert(I8TMissing.lastWarning.asString.contains("zz") and: { I8TMissing.lastWarning.asString.contains("'g'") },
			"warning names group and member: %".format(I8TMissing.lastWarning));
		this.assert(a.tryPerform(\pattern) === before, "the real member's pattern is untouched");
		this.assert(main.g.a === a, "a real member is still returned");
	}

	// ------------------------------------------------------------ R8 reserved names

	test_r8_engineAccessorsAreReadOnly {
		var seq = main.sequencer, mix = main.mixer, clk = main.clock, cm = main.controllerManager;
		this.threw { main.sequencer = "test"; main.mixer = "test"; main.clock = 2; main.controllerManager = nil };
		this.assert(caught.isNil, "assigning to an engine accessor does not throw (got %)".format(caught.tryPerform(\errorString)));
		this.assert(main.sequencer === seq, "i.sequencer = ... leaves the sequencer");
		this.assert(main.mixer === mix, "i.mixer = ... leaves the mixer");
		this.assert(main.clock === clk, "i.clock = ... leaves the clock");
		this.assert(main.controllerManager === cm, "i.controllerManager = ... leaves the controller manager");
		this.assert(main.lastWarning.asString.contains("reserved"), "a warning says the name is reserved: %".format(main.lastWarning));
		[\sequencer, \mixer, \clock, \controllerManager].do {|k|
			this.assert(main.at(k).isNil, "nothing is stored under '%' either".format(k));
		};
	}

	test_r8_methodNamesRefused {
		var tracks = this.trackCount;
		[\play, \stop, \server, \groups, \size, \tempo].do {|k|
			var r;
			this.threw { r = main.put(k, "test") };
			this.assert(caught.isNil, "i.% = \"test\" does not throw".format(k));
			this.assert(r.isNil, "i.% = \"test\" is refused".format(k));
			this.assert(main.at(k).isNil, "nothing stored under '%'".format(k));
			this.assert(main.lastWarning.asString.contains("'%' is reserved".format(k)), "warning names %: %".format(k, main.lastWarning));
		};
		this.assertEquals(this.trackCount, tracks, "no instrument was created for a reserved name");
		main.k = "test";
		this.assert(main.k.isKindOf(Sequenceable), "an ordinary name still works");
	}

	// ------------------------------------------------------------ R11 name reuse

	tracks { ^main.sequencer.sequencerTracks }

	test_r11_instrumentReplacedByGroup {
		var old;
		main.k = "test";
		main.k.seq("1 0 1 0");
		old = main.k;
		this.assert(this.tracks[\k].parameterTracks.notEmpty, "(setup) the instrument has a pattern");
		main.k = (a: 'test');
		this.assert(main.k.isKindOf(InstrumentGroup), "i.k is now the group (got %)".format(main.k.class));
		this.assert(main.nodes[\k].isNil, "the old instrument is unregistered from the nodes");
		this.assert(main.nodes.values.includes(old).not, "i.play can't reach the old instrument");
		this.assert(this.tracks[\k].instrument === main.k, "the track belongs to the group");
		this.assert(this.tracks[\k].parameterTracks.isEmpty, "the old patterns are not carried (got %)".format(this.tracks[\k].parameterTracks.keys));
		this.assert(main.lastWarning.asString.contains("replaced"), "one notice: %".format(main.lastWarning));
	}

	test_r11_groupReplacedByInstrument {
		var old;
		main.g = (a: 'test', b: 'test');
		main.g.seq("1 0");
		old = main.g;
		main.g = "test";
		this.assert(main.g.isKindOf(InstrumentGroup).not and: { main.g.isKindOf(Sequenceable) }, "i.g is now an instrument (got %)".format(main.g.class));
		this.assert(main.groups[\g].isNil, "the old group is unregistered");
		this.assert(main.nodes[\g_a].isNil and: { main.nodes[\g_b].isNil }, "its members are unregistered");
		this.assert(this.tracks[\g_a].isNil and: { this.tracks[\g_b].isNil }, "its members' tracks are gone");
		this.assert(this.tracks[\g].instrument === main.g, "the track belongs to the instrument");
		this.assert(this.tracks[\g].parameterTracks.isEmpty, "the group's patterns are not carried (got %)".format(this.tracks[\g].parameterTracks.keys));
		this.assert(main.lastWarning.asString.contains("replaced"), "one notice: %".format(main.lastWarning));
	}

	test_r11_failedReplacementKeepsTheOld {
		var old, pt;
		main.k = "test";
		main.k.seq("1 0");
		old = main.k;
		pt = this.tracks[\k].parameterTracks.copy;
		main.k = (a: 'nopeSynth');
		this.assert(main.k === old, "a group that can't be built leaves i.k as it was");
		this.assert(main.nodes[\k] === old and: { main.groups[\k].isNil }, "nothing was unregistered or added");
		this.assert(this.tracks[\k].instrument === old and: { this.tracks[\k].parameterTracks == pt }, "the old track and patterns are kept");
		this.assert(main.lastWarning.asString.contains("replaced").not, "no replace notice: %".format(main.lastWarning));
	}

	// ------------------------------------------------------------ R12 group setters

	test_r12_memberSetterReassignsThatMember {
		var a, b, bDef, want;
		main.ref = "test2";
		want = main.ref.synthdef.name.asSymbol; // what "test2" resolves to
		main.g = (a: 'test', b: 'test');
		a = main.g.dictionary[\a]; b = main.g.dictionary[\b];
		bDef = b.synthdef;
		this.assert(a.synthdef.name.asSymbol != want, "(setup) a does not play % yet".format(want));
		this.threw { main.g.a = "test2" };
		this.assert(caught.isNil, "i.g.a = \"test2\" does not throw (got %)".format(caught.tryPerform(\errorString)));
		this.assert(main.g.dictionary[\a] === a, "the member keeps its node (and its track)");
		this.assertEquals(a.synthdef.name.asSymbol, want, "member a now plays test2");
		this.assert(b.synthdef === bDef, "member b is untouched");
		this.assertEquals(main.g.keys.asArray.sort, [\a, \b], "no member is added or removed");
	}

	test_r12_memberSetterWithTypoLeavesMember {
		var a, def;
		main.g = (a: 'test');
		a = main.g.dictionary[\a];
		def = a.synthdef;
		this.threw { main.g.a = "nopeSynth" };
		this.assert(caught.isNil, "i.g.a = typo does not throw");
		this.assert(a.synthdef === def, "the member keeps its synth");
		this.assert(main.lastWarning.asString.contains("left as it was"), "one warning: %".format(main.lastWarning));
	}

	test_r12_otherSetterBroadcasts {
		main.g = (a: 'test', b: 'test');
		this.threw { main.g.cutoff = 500 };
		this.assert(caught.isNil, "i.g.cutoff = 500 does not throw (got %)".format(caught.tryPerform(\errorString)));
		[\a, \b].do {|k|
			var p = main.g.dictionary[k].parameters;
			this.assertEquals(p !? { p[\cutoff] }, 500, "member % got cutoff = 500".format(k));
		};
		this.assertEquals(main.g.keys.asArray.sort, [\a, \b], "no member named cutoff is added");
	}

	// ------------------------------------------------------------ R15 Proxy <-> SynthDef

	// a NodeProxy on the fake server (measured: builds and takes a source headless)
	makeProxy {
		var p = NodeProxy.audio(main.server, 2);
		p.source = { SinOsc.ar(\freq.kr(440)) * \amp.kr(0.1) };
		^p
	}

	test_r15_synthToProxyCarriesPatterns {
		var old, track, pts, p = this.makeProxy;
		main.k = "test";
		main.k.seq("1 0 1 0");
		old = main.k;
		track = this.tracks[\k];
		pts = track.parameterTracks.keys.copy;
		main.k = p;
		this.assert(main.k.isKindOf(Proxy), "i.k is now a Proxy (got %)".format(main.k.class));
		this.assert(main.nodes[\k] === main.k, "registered under the same name");
		this.assert(main.k.name == \k, "same name");
		this.assert(this.tracks[\k] === track and: { track.instrument === main.k }, "same track, now driving the proxy");
		this.assertEquals(track.parameterTracks.keys, pts, "the patterns are carried over");
		this.assert(old.playing != true, "the old player is stopped");
		this.assert(main.k.playing == true, "the new one plays, as the old one did");
		p.clear;
	}

	test_r15_proxyToSynthCarriesPatterns {
		var old, track, pts, p = this.makeProxy;
		main.k = p;
		main.k.seq("1 0 1 0");
		old = main.k;
		track = this.tracks[\k];
		pts = track.parameterTracks.keys.copy;
		main.k = "test";
		this.assert(main.k.isKindOf(I8TSynthPlayer), "i.k is now a synth player (got %)".format(main.k.class));
		this.assert(main.nodes[\k] === main.k and: { main.k.name == \k }, "same name, registered");
		this.assert(this.tracks[\k] === track and: { track.instrument === main.k }, "same track, now driving the synth");
		this.assertEquals(track.parameterTracks.keys, pts, "the patterns are carried over");
		this.assert(old.playing != true, "the old proxy instrument is stopped");
		this.assert(main.k.playing == true, "the new one plays, as the old one did");
		p.clear;
	}

	// ------------------------------------------------------------ R32-1 freed channel

	test_r32_groupReplacingInstrumentFreesItsChannel {
		var ch;
		main.k = "test";
		ch = main.k.channel;
		this.assert(ch.isKindOf(I8TChannel) and: { main.mixer.liveChannels.includes(ch) }, "(setup) the instrument has a live channel");
		main.k = (a: 'test');
		this.assert(main.mixer.liveChannels.includes(ch).not, "the old instrument's channel is freed");
		this.assert(ch.getchannelGroup.isNil, "the channel was killed");
		this.assert(main.k.dictionary[\a].channel.isKindOf(I8TChannel) and: { main.mixer.liveChannels.includes(main.k.dictionary[\a].channel) },
			"the group member has its own live channel");
	}

	// ------------------------------------------------------------ R10 pt1 + R9 wiring

	pt {|key| ^this.tracks[key].parameterTracks[\trigger] }

	test_r10_clockIsPermanent {
		this.assert(main.clock.permanent == true, "the main clock survives Cmd-. (permanent)");
	}

	test_r10_cmdPeriodPanicsAndPlayResumes {
		var k;
		main.k = "test";
		main.k.seq("1 0 1 0");
		k = main.k;
		(this.bar * 2).wait;
		this.assert(this.pt(\k).playing == true, "(setup) the track plays");
		main.doOnCmdPeriod; // what CmdPeriod.run does for each registered object
		this.assert(main.sequencer.isPanicked, "Cmd-. panics the sequencer");
		this.assert(this.pt(\k).playing != true, "the track is stopped");
		this.assert(main.k === k and: { main.nodes[\k] === k }, "the instrument survives (no kill)");
		this.assert(this.pt(\k).patterns.notEmpty, "its pattern survives");
		this.assert(main.clock.isRunning, "the clock still runs");
		main.play;
		this.assert(main.sequencer.isPanicked.not, "i.play resumes");
		(this.bar * 2).wait;
		this.assert(this.pt(\k).playing == true, "the track plays again after i.play");
	}

	// B1 (review): Cmd-. after i.stop / i.pause held nothing, and i.play then played nothing.
	// doOnCmdPeriod is what CmdPeriod.run does for the main; a real CmdPeriod.run would also
	// clear AppClock, which runs this test's routine.
	witnessAfter {|before|
		var w, c0;
		w = I8TCrashPlayer(I8THeadless.synthDef(main, \test), main_: main).crashOn_(inf);
		main.put(\w, w); main.w.seq("1 1 1 1");
		main.k = "test"; main.k.seq("1 0 1 0");
		(this.bar * 2).wait;
		before.value;
		(this.bar * 0.5).wait;
		c0 = w.calls;
		main.play;
		(this.bar * 2.2).wait;
		^w.calls - c0
	}

	test_b1_playAfterCmdPeriodPlaysWhatShouldPlay {
		var n = IdentityDictionary.new, k;
		[
			\stopPlay -> { main.stop },
			\cmdPlay -> { main.doOnCmdPeriod },
			\cmdStopPlay -> { main.doOnCmdPeriod; main.stop },
			\stopCmdPlay -> { main.stop; main.doOnCmdPeriod },
			\pauseCmdPlay -> { main.pause; main.doOnCmdPeriod },
			// a pattern added while panicked is held for resume: w must still play
			\stopCmdNewPlay -> { main.stop; main.doOnCmdPeriod; main.k2 = "test"; main.k2.seq("1") },
			// a node played by hand while panicked
			\stopCmdHandPlay -> { main.stop; main.doOnCmdPeriod; main.k.play }
		].do {|a|
			I8THeadless.disposeMain(main); main = I8THeadless.makeMain; main.clock.tempo = 16;
			n[a.key] = this.witnessAfter(a.value);
			this.assert(main.sequencer.isPanicked.not, "%: i.play leaves the panic".format(a.key));
		};
		n.keysValuesDo {|key, count| ("B1 % witness events in 2.2 bars after i.play: %".format(key, count)).postln };
		n.keysValuesDo {|key, count|
			this.assert(count >= 6 and: { count <= 9 }, "%: i.play plays one track's worth, 4 events/bar over 2.2 bars (got %, stop;play got %)".format(key, count, n[\stopPlay]));
		};
		// resume semantics kept: a node stopped by hand before Cmd-. stays stopped
		I8THeadless.disposeMain(main); main = I8THeadless.makeMain; main.clock.tempo = 16;
		n[\kStopCmdPlay] = this.witnessAfter({ main.k.stop; main.doOnCmdPeriod });
		this.assert(this.pt(\k).playing != true, "k.stop; Cmd-.; play: k stays stopped");
		this.assert(n[\kStopCmdPlay] >= 6 and: { n[\kStopCmdPlay] <= 9 }, "k.stop; Cmd-.; play: w resumes (got %)".format(n[\kStopCmdPlay]));
		("B1 k.stop; Cmd-.; play: witness %".format(n[\kStopCmdPlay])).postln;
	}

	// review B1': stop -> Cmd-. -> kc.seq(...) -> play. Only kc's trigger is held for resume;
	// skipping kc in the fall-through left its amp pattern off
	test_b1_twoPatternNodeComesBackWhole {
		var kc, w, c0, amp, trig;
		[\stop, \pause].do {|how|
			I8THeadless.disposeMain(main); main = I8THeadless.makeMain; main.clock.tempo = 16;
			w = I8TCrashPlayer(I8THeadless.synthDef(main, \test), main_: main).crashOn_(inf);
			main.put(\w, w); main.w.seq("1 1 1 1");
			kc = I8TCrashPlayer(I8THeadless.synthDef(main, \test), main_: main).crashOn_(inf);
			main.put(\kc, kc); main.kc.seq("1 1 1 1"); main.kc.seq(\amp, "0.2 0.4 0.6 0.8");
			(this.bar * 2).wait;
			main.perform(how); main.doOnCmdPeriod; main.kc.seq("1 1 1 1");
			(this.bar * 0.5).wait;
			c0 = [w.calls, kc.calls];
			main.play;
			(this.bar * 2.2).wait;
			amp = this.tracks[\kc].parameterTracks[\amp];
			trig = kc.calls - c0[1];
			("B1' %: Cmd-.; kc.seq; play: w % kc % amp playing %".format(how, w.calls - c0[0], trig, amp.playing)).postln;
			this.assert(amp.playing == true, "%: kc's amp pattern plays again".format(how));
			this.assert(trig >= 6 and: { trig <= 9 }, "%: kc's trigger plays once, not doubled (got %)".format(how, trig));
			this.assert((w.calls - c0[0]) >= 6, "%: w plays (got %)".format(how, w.calls - c0[0]));
		};
	}

	test_r9_goWiring {
		main.k = "test";
		main.k.seq("1 0 1 0");
		(this.bar * 2).wait;
		this.pt(\k).beats = 0;
		main.go(3);
		this.assertEquals(this.pt(\k).beats, 0, "i.go(3) waits for the bar line");
		(this.bar * 2).wait;
		this.assertEquals(this.pt(\k).beats, 3, "i.go(3) jumped on the bar line");
		main.go(1, true);
		this.assertEquals(this.pt(\k).beats, 1, "i.go(1, true) jumps now");
		main.k.go(2);
		this.assertEquals(this.pt(\k).beats, 1, "i.k.go(2) waits for the bar line");
		(this.bar * 2).wait;
		this.assertEquals(this.pt(\k).beats, 2, "i.k.go(2) jumped on the bar line");
		main.k.go(0, true);
		this.assertEquals(this.pt(\k).beats, 0, "i.k.go(0, true) jumps now");
	}

	test_r9_clearRestoreAtTheBar {
		main.k = "test";
		main.k.seq("1 0 1 0");
		(this.bar * 2).wait;
		main.clear;
		this.assert(main.isTrackPlaying(main.k), "i.clear: still playing until the bar line");
		(this.bar * 2).wait;
		this.assert(main.isTrackPlaying(main.k).not, "i.clear paused it on the bar line");
		main.restore;
		this.assert(main.isTrackPlaying(main.k).not, "i.restore: still paused until the bar line");
		(this.bar * 2).wait;
		this.assert(main.isTrackPlaying(main.k), "i.restore played it on the bar line");
		main.clear(\a, true);
		this.assert(main.isTrackPlaying(main.k).not, "i.clear(name, true) pauses now");
		main.restore(\a, true);
		this.assert(main.isTrackPlaying(main.k), "i.restore(name, true) plays now");
	}

	// ------------------------------------------------------------ wave 1b (lane w1b-api)

	// R31c follow-up: the group's ratio applies to each member track's pendingSpeed, so two
	// group speed changes in one bar compose (x2 then x2 = 4 on the bar line)
	test_w1b_groupSpeedChangesComposeInOneBar {
		var member, p;
		main.g = (a: 'test');
		member = main.g.dictionary[\a];
		member.seq("1 0 1 0");
		(this.bar * 1.5).wait;
		p = this.tracks[member.name].parameterTracks[\trigger];
		main.g.speed(2);
		main.g.speed(4);
		this.assertEquals(p.speed, 1, "before the bar the member plays at its current speed");
		this.assertEquals(p.pendingSpeed, 4, "x2 then x2 in one bar: pendingSpeed 4 (got %)".format(p.pendingSpeed));
		(this.bar * 1.2).wait;
		this.assertEquals(p.speed, 4, "on the bar line the member plays at 4 (got %)".format(p.speed));
	}

	// OSC the fake server swallowed during `bars` bars, counted from now
	sentDuring {|bars|
		var n0 = I8THeadless.sentCount;
		(this.bar * bars).wait;
		^I8THeadless.sentCount - n0
	}

	// R31d (Rodrigo 2026-11-20): while panicked, re-assigning an instrument, swapping it to or
	// from a NodeProxy (R15), and a new instrument seq'd, all sound at once (no resume needed)
	test_w1b_r31d_panickedAssignmentsSoundAtOnce {
		var n = IdentityDictionary.new, p, k;
		[
			\control -> [false, {}],
			\reassign -> [false, { main.k = "test" }],
			\synthToProxy -> [false, { main.k = p }],
			\proxyToSynth -> [true, { main.k = "test" }],
			\newInstrument -> [false, { main.k3 = "test"; main.k3.seq("1 1 1 1") }]
		].do {|a|
			I8THeadless.disposeMain(main); main = I8THeadless.makeMain; main.clock.tempo = 16;
			p = this.makeProxy;
			if( a.value[0], { main.k = p }, { main.k = "test" });
			main.k.seq("1 1 1 1");
			(this.bar * 2.2).wait;
			main.doOnCmdPeriod;
			(this.bar * 0.5).wait;
			a.value[1].value;
			n[a.key] = this.sentDuring(2);
			k = if( a.key == \newInstrument, \k3, \k );
			("W1B R31d %: OSC in 2 bars while panicked: %; % trigger playing %".format(a.key, n[a.key], k,
				this.tracks[k] !? { this.pt(k).playing })).postln;
			this.assert(main.sequencer.isPanicked, "%: still panicked (no resume)".format(a.key));
			if( a.key == \control, {
				this.assertEquals(n[a.key], 0, "control: nothing sounds while panicked");
			}, {
				this.assert(n[a.key] > 0, "%: sounds at once while panicked (got % OSC messages in 2 bars)".format(a.key, n[a.key]));
				this.assert(this.pt(k).playing == true, "%: its trigger track plays".format(a.key));
			});
			p.clear;
		};
	}

	// w and kc: counting players playing "1 1 1 1" (4 triggers a bar); kc also an amp pattern if amp
	twoPlayers {|amp = false|
		var w, kc;
		w = I8TCrashPlayer(I8THeadless.synthDef(main, \test), main_: main).crashOn_(inf);
		main.put(\w, w); main.w.seq("1 1 1 1");
		kc = I8TCrashPlayer(I8THeadless.synthDef(main, \test), main_: main).crashOn_(inf);
		main.put(\kc, kc); main.kc.seq("1 1 1 1");
		if( amp ) { main.kc.seq(\amp, "0.2 0.4 0.6 0.8") };
		^[w, kc]
	}

	// review MEDIUM: a node stopped while panicked stays out of what resume and i.play restart
	test_w1b_stopWhilePanickedIsRespected {
		var w, kc, c0, dw, dk;
		[
			\playingCmdStopPlay -> { main.doOnCmdPeriod; main.kc.stop; main.play },
			\stopCmdStopPlay -> { main.stop; main.doOnCmdPeriod; main.kc.stop; main.play },
			\pauseCmdStopPlay -> { main.pause; main.doOnCmdPeriod; main.kc.stop; main.play },
			\cmdCmdStopPlay -> { main.doOnCmdPeriod; main.doOnCmdPeriod; main.kc.stop; main.play }
		].do {|a|
			I8THeadless.disposeMain(main); main = I8THeadless.makeMain; main.clock.tempo = 16;
			# w, kc = this.twoPlayers;
			(this.bar * 2.2).wait;
			c0 = [w.calls, kc.calls];
			a.value.value;
			(this.bar * 2.2).wait;
			dw = w.calls - c0[0]; dk = kc.calls - c0[1];
			("W1B stop while panicked %: w % kc %".format(a.key, dw, dk)).postln;
			this.assertEquals(dk, 0, "%: kc (stopped while panicked) stays stopped".format(a.key));
			this.assert(dw >= 6 and: { dw <= 9 }, "%: w plays once, 4 a bar over 2.2 bars (got %)".format(a.key, dw));
			this.assert(main.sequencer.isPanicked.not, "%: i.play leaves the panic".format(a.key));
		};
	}

	// kc stopped (by hand, before or while panicked) then seq'd again while panicked: the seq plays
	// kc's trigger at once (R31d) and i.play doesn't double it. R10 + R31b ("S; Cmd-.; i.play" plays
	// as "S; i.play"): kc's other patterns (amp) play again after i.play, as after kc.stop; kc.seq;
	// i.play without a panic (\stopSeqPlay, the control: i.play plays every node)
	test_w1b_stoppedNodeSeqdWhilePanicked {
		var w, kc, c0, dw, dk, amp;
		[
			\stopSeqPlay -> { main.kc.stop; main.kc.seq("1 1 1 1") },
			\stopCmdSeqPlay -> { main.kc.stop; main.doOnCmdPeriod; main.kc.seq("1 1 1 1") },
			\cmdStopSeqPlay -> { main.doOnCmdPeriod; main.kc.stop; main.kc.seq("1 1 1 1") }
		].do {|a|
			I8THeadless.disposeMain(main); main = I8THeadless.makeMain; main.clock.tempo = 16;
			# w, kc = this.twoPlayers(true);
			(this.bar * 2.2).wait;
			a.value.value;
			(this.bar * 0.5).wait;
			c0 = [w.calls, kc.calls];
			main.play;
			(this.bar * 2.2).wait;
			dw = w.calls - c0[0]; dk = kc.calls - c0[1];
			amp = this.tracks[\kc].parameterTracks[\amp];
			("W1B stopped node seq'd while panicked %: w % kc % amp playing %".format(a.key, dw, dk, amp.playing)).postln;
			this.assert(dk >= 6 and: { dk <= 9 }, "%: kc's trigger plays once, not doubled (got %)".format(a.key, dk));
			this.assert(amp.playing == true, "%: kc's amp pattern plays again after i.play, as without Cmd-.".format(a.key));
			this.assert(dw >= 6 and: { dw <= 9 }, "%: w resumes once (got %)".format(a.key, dw));
		};
	}

	// ruling 4a (coordinator, ASSUMED): a group replaced by another kind of node frees its
	// members' mixer channels (as R32-1 frees a replaced instrument's)
	test_w1b_groupReplacedFreesItsMembersChannels {
		var chans;
		[\instrument -> { main.k = "test" }, \proxy -> { main.k = this.makeProxy }].do {|a|
			I8THeadless.disposeMain(main); main = I8THeadless.makeMain; main.clock.tempo = 16;
			main.k = (a: 'test', b: 'test');
			chans = [\a, \b].collect {|m| main.k.dictionary[m].channel };
			this.assert(chans.every {|ch| ch.isKindOf(I8TChannel) and: { main.mixer.liveChannels.includes(ch) } },
				"%: (setup) each member has a live channel".format(a.key));
			a.value.value;
			this.assert(main.k.isKindOf(InstrumentGroup).not, "%: i.k is no longer the group".format(a.key));
			chans.do {|ch, i|
				this.assert(main.mixer.liveChannels.includes(ch).not and: { ch.getchannelGroup.isNil },
					"%: member %'s channel is freed".format(a.key, [\a, \b][i]));
			};
			if( main.k.respondsTo(\proxy) ) { main.k.proxy.clear };
		};
	}

	// ruling 4b (coordinator, ASSUMED): a Synth <-> Proxy type change (R15) keeps the channel
	test_w1b_r15_typeChangeKeepsTheChannel {
		var ch, p = this.makeProxy, live;
		main.k = "test";
		main.k.seq("1 0 1 0");
		ch = main.k.channel;
		live = main.mixer.liveChannels.size;
		main.k = p;
		this.assert(main.k.channel === ch, "synth -> proxy: the proxy has the old channel (got %)".format(main.k.channel));
		this.assert(main.mixer.liveChannels.includes(ch), "the channel stays live");
		main.k = "test";
		this.assert(main.k.channel === ch, "proxy -> synth: the synth has the same channel again");
		this.assertEquals(main.mixer.liveChannels.size, live, "no channel added or lost over the round trip");
		p.clear;
	}

	// I8TMain.kill removes the main from CmdPeriod (re-inits piled up dead mains there)
	test_w1b_killRemovesTheCmdPeriodObject {
		var m = I8THeadless.makeMain;
		this.assert(CmdPeriod.objects.includes(m), "(setup) a new main is registered with CmdPeriod");
		m.kill;
		this.assert(CmdPeriod.objects.includes(m).not, "after kill it is not");
		I8THeadless.disposeMain(m);
	}
}
