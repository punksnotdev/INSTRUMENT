// R70: live notes (MIDI, evaluated code) go out at once; notes in the sequencer's time keep the
// lookahead (server.latency); a note-off goes the way its note went; a MIDI noteOff never starts a note.
// Named TestI8TMixerFix* so Tests/Mixer/runMixerTests.scd picks it up. Fake server only (I8TMixerTestEnv).
TestI8TMixerFixLiveNotes : I8TMixerTestCase {
	classvar gated, keyCount = 0;
	var managers, savedSources, savedDestinations, savedLatency;

	setUp {
		super.setUp;
		gated = gated ?? {
			SynthDef(\i8tLiveGate, {|out = 0, freq = 440, amp = 0.1, gate = 1, legato = 0|
				Out.ar(out, SinOsc.ar(Lag.kr(freq, legato)) * EnvGen.kr(Env.asr(0.01, 1, 0.1), gate, doneAction: 2) * amp ! 2)
			}).add
		};
		managers = List.new;
		savedSources = MIDIClient.sources;
		savedDestinations = MIDIClient.destinations;
		savedLatency = main.server.latency;
		main.play;
	}

	tearDown {
		main.server.latency = savedLatency;
		main.clearSequencerFunctions;
		managers.do {|cm| cm.free };
		MIDIClient.i8tFake(savedSources, savedDestinations);
		super.tearDown;
	}

	// a gated instrument of the session; the log starts empty
	player {|mode|
		var p;
		keyCount = keyCount + 1;
		p = this.putNode(("live" ++ keyCount).asSymbol, gated);
		mode !? { p.mode = mode };
		I8TMixerTestTrapAddr.resetLog;
		^p
	}

	noteEvent {|val = 0, dur = 0.1| ^(val: val, amplitude: 0.5, duration: dur) }

	// the logged messages of a command: [time tag relative to now (nil: a plain message), message]
	sent {|num, name|
		var out = List.new;
		(I8TMixerTestTrapAddr.log ? []).do {|e|
			e[2].do {|m| if( m.isArray and: { I8TMixerTestTrapAddr.isCmd(m, num, name) } ) { out.add([e[1], m]) } }
		};
		^out
	}
	notes { ^this.sent(9, "/s_new").select {|e| e[1][1].asSymbol == \i8tLiveGate } }
	// the gate-offs of the notes logged since the log was cleared (an earlier test's may still come in)
	gateOffs {
		var ids = this.notes.collect {|e| e[1][2] };
		^this.sent(15, "/n_set").select {|e|
			var k = e[1].indexOf(\gate);
			k.notNil and: { e[1][k + 1] == 0 } and: { ids.includes(e[1][1]) }
		}
	}
	times {|list| ^list.collect(_[0]).asArray }

	// run func in a Routine on clock and wait for it (2 s at most)
	on {|clock, func|
		var done = false, n = 0;
		Routine({ func.value; done = true }).play(clock);
		while { done.not and: { n < 100 } } { 0.02.wait; n = n + 1 };
		this.assert(done, "the clock ran the code", false);
	}

	// a MIDI keyboard (source uid 9001) with its notes on the controller's \keys
	keyboard {
		var cm = ControllerManager(main);
		managers.add(cm);
		MIDIClient.i8tFake([MIDIEndPoint("LivePad", "LivePad MIDI 1", 9001)], []);
		cm.midi = true;
		cm.midi.client = I8TFakeMIDIClient.new;
		cm.midi.addDevices(["LivePad"], (livepad: (name: \livePad, outputs: (keys: (type: \note, channel: 0)))));
		^[cm, cm.midi.devices[\livepad].controllers[\keys]]
	}

	// ---------------------------------------------------------------- live: at once
	test_evaluatedNotesGoOutAtOnce {
		var p = this.player, m = this.player(\mono), v;
		p.voices = 2;
		v = p.voice(1);
		[
			[\note, { p.trigger(\note, this.noteEvent) }, 1],
			[\set, { p.set(\note, 0) }, 1],
			[\trigger, { p.trigger(\trigger, 1) }, 1],
			[\degree, { p.trigger(\degree, this.noteEvent) }, 1],
			[\chord, { p.trigger(\chord, this.noteEvent([0, 4, 7])) }, 3],
			[\mono, { m.trigger(\note, this.noteEvent) }, 1],
			[\voice, { v.trigger(\note, this.noteEvent) }, 1],
			[\start, { p.start }, 1],
		].do {|c|
			I8TMixerTestTrapAddr.resetLog;
			c[1].value;
			this.assertEquals(this.times(this.notes), nil ! c[2], "%: plain messages, no time tag".format(c[0]));
		};
	}

	test_midiNoteGoesOutAtOnce {
		var p = this.player, m = this.player(\mono), keys = this.keyboard;
		keys[0].map(keys[1], p, \note);
		keys[0].map(keys[1], m, \note);
		I8TMixerTestTrapAddr.resetLog;
		MIDIIn.doNoteOnAction(9001, 0, 12, 100);
		this.assertEquals(this.times(this.notes), [nil, nil], "a MIDI key plays a poly and a mono note, no time tag");
	}

	// a group passes a key on to its members
	test_groupNoteGoesOutAtOnce {
		var p = this.player, q = this.player, g = InstrumentGroup.new;
		g.put(\a, p); g.put(\b, q);
		I8TMixerTestTrapAddr.resetLog;
		g.set(\note, this.noteEvent);
		this.assertEquals(this.times(this.notes), [nil, nil], "both members, no time tag");
	}

	test_systemAndAppClockAreLive {
		var p = this.player;
		[SystemClock, AppClock].do {|clock| this.on(clock, { p.trigger(\note, this.noteEvent) }) };
		this.assertEquals(this.times(this.notes), [nil, nil], "SystemClock, AppClock: no time tag");
	}

	// ---------------------------------------------------------------- the sequencer's time: the lookahead
	test_clockRoutineKeepsTheLookahead {
		var p = this.player, m = this.player(\mono);
		this.on(main.clock, {
			p.trigger(\note, this.noteEvent);
			p.trigger(\trigger, 1);
			m.trigger(\note, this.noteEvent);
			I8TGuard.run({ p.trigger(\note, this.noteEvent) });
		});
		this.assertEquals(this.times(this.notes), [0.2, 0.2, 0.2, 0.2], "a Routine on i.clock: time tag at server.latency");
		I8TMixerTestTrapAddr.resetLog;
		main.clock.sched(0, { p.trigger(\note, this.noteEvent); nil });
		0.1.wait;
		this.assertEquals(this.times(this.notes), [0.2], "a function scheduled on i.clock too");
	}

	// ASSUMED: any TempoClock is musical time (fork and Routine:play use TempoClock.default)
	test_forkKeepsTheLookahead {
		var p = this.player;
		this.assert(main.clock !== TempoClock.default, "the session has a clock of its own");
		this.on(TempoClock.default, { p.trigger(\note, this.noteEvent) });
		this.assertEquals(this.times(this.notes), [0.2], "a Routine on TempoClock.default: time tag at server.latency");
	}

	test_everyAndWhenBodiesKeepTheLookahead {
		var p = this.player, q = this.player, ids;
		main.every(1, { p.trigger(\note, this.noteEvent) });
		main.when(main.sequencer.instVarAt(\beats) + 1, { q.trigger(\note, this.noteEvent) });
		1.5.wait;
		main.clearSequencerFunctions;
		ids = this.notes.collect {|e| e[1][4] };                  // the group each note went into
		this.assert(ids.includes(p.group.nodeID), "the every() body played");
		this.assert(ids.includes(q.group.nodeID), "the when() body played");
		this.assert(this.notes.every {|e| e[0] == 0.2 }, "all at server.latency (%)".format(this.times(this.notes)));
	}

	// sequenced OSC as on main: each step one bundle at server.latency, holding its /s_new; then its gate-off
	test_sequencedNotesAreUntouched {
		var p = this.player, log, seq, args;
		p.note("0 4");
		p.seq(\trigger, "1 1");
		((main.sequencer.timeSignature.beats * 2 / main.clock.tempo) + 0.5).wait;
		p.stop;
		0.5.wait;
		log = I8TMixerTestTrapAddr.log.select {|e| e[2].any {|m| m.isArray and: { I8TMixerTestTrapAddr.isCmd(m, 9, "/s_new") } } };
		this.assert(log.size >= 4, "steps played (%)".format(log.size));
		this.assert(log.every {|e| (e[1] == 0.2) and: { e[2].size == 1 } }, "each step: one bundle at 0.2 with one message");
		args = this.notes.collect {|e| e[1].drop(5).keep(6) }.asArray;
		seq = [[\t_trig, 1, \freq, 48.midicps, \note, 48], [\t_trig, 1, \freq, 52.midicps, \note, 52]];
		seq.do {|a| this.assert(args.any {|b| b == a }, "plays % (%)".format(a, args)) };
		this.assertEquals(this.gateOffs.size, this.notes.size, "every note is released");
		this.assert(this.gateOffs.every {|e| e[0] == 0.2 }, "every gate-off at 0.2");
	}

	// a bundle the caller opened collects the note, as on main
	test_noteInAnOpenBundleJoinsIt {
		var p = this.player;
		main.server.makeBundle(0.5, { p.trigger(\note, this.noteEvent) });
		this.assertEquals(this.times(this.notes), [0.5], "in the caller's bundle, at its time");
		0.2.wait;
		this.assertEquals(this.times(this.gateOffs), [0.2], "its release at server.latency, as on main");
	}

	// ---------------------------------------------------------------- the note-off goes like its note
	test_noteOffGoesLikeItsNote {
		var p = this.player;
		p.trigger(\note, this.noteEvent);
		p.trigger(\trigger, (val: 1, duration: 0.1));
		0.3.wait;
		this.assertEquals(this.times(this.gateOffs), [nil, nil], "live notes: plain gate-offs");
		I8TMixerTestTrapAddr.resetLog;
		this.on(main.clock, { p.trigger(\note, this.noteEvent); p.trigger(\trigger, (val: 1, duration: 0.1)) });
		0.3.wait;
		this.assertEquals(this.times(this.gateOffs), [0.2, 0.2], "notes on the clock: gate-offs at the lookahead");
	}

	// each note remembers its own way, whatever is played before its release
	test_noteOffFollowsItsOwnNote {
		var p = this.player, notes, offs;
		p.trigger(\note, this.noteEvent(0, 0.5));
		this.on(main.clock, { p.trigger(\note, this.noteEvent(1, 0.5)) });
		p.trigger(\note, this.noteEvent(2, 0.5));
		0.6.wait;
		notes = this.notes; offs = this.gateOffs;
		this.assertEquals(this.times(notes), [nil, 0.2, nil], "live, clock, live");
		notes.do {|n|
			var o = offs.select {|e| e[1][1] == n[1][2] };
			this.assertEquals(o.collect(_[0]).asArray, [n[0]], "node %: one gate-off, sent like its note".format(n[1][2]));
		};
	}

	// server.latency lowered while a note waits: its release still lands after its s_new
	test_noteOffKeepsTheLatencyOfItsNote {
		var p = this.player;
		this.on(main.clock, { p.trigger(\note, this.noteEvent) });
		main.server.latency = 0.01;
		0.3.wait;
		this.assertEquals(this.times(this.gateOffs), [0.2], "the release at the note's own 0.2, not 0.01");
	}

	// ---------------------------------------------------------------- FX
	// i.p.fx = ... then fx.set(...) in one block: the s_new first, so the set finds its node
	test_fxSynthGoesOutAtOnce {
		var p = this.player, fx, id, news;
		p.channel.setFxChain(\reverb);
		fx = p.channel.fxChain.values.detect(_.isKindOf(I8TSynth));
		fx.set(\room, 0.9);
		id = fx.synth.nodeID;
		news = this.sent(9, "/s_new").select {|e| e[1][2] == id };
		this.assertEquals(this.times(news), [nil], "the FX synth's s_new: no time tag");
	}

	// ---------------------------------------------------------------- MIDI noteOff
	test_noteOffWithAReleaseVelocityStartsNothing {
		var p = this.player, keys = this.keyboard, t = I8TMixerTestTarget.new;
		keys[0].map(keys[1], p, \note);
		MIDIIn.doNoteOnAction(9001, 0, 12, 100);
		this.assertEquals(this.notes.size, 1, "noteOn: one note");
		MIDIIn.doNoteOffAction(9001, 0, 12, 64);
		this.assertEquals(this.notes.size, 1, "noteOff velocity 64: no new note");
		keys[0].map(keys[1], t, \note);
		MIDIIn.doNoteOnAction(9001, 0, 12, 100);
		MIDIIn.doNoteOnAction(9001, 0, 12, 0);
		MIDIIn.doNoteOffAction(9001, 0, 12, 64);
		this.assertEquals(t.got.collect {|a| [a[1].val, a[1].amplitude] }.asArray, [[12, 100/127], [12, 0.0], [12, 0.0]],
			"noteOff = noteOn with velocity 0; noteOn as before");
	}

	test_monoNoteOffWithAReleaseVelocityReleases {
		var m = this.player(\mono), keys = this.keyboard;
		keys[0].map(keys[1], m, \note);
		MIDIIn.doNoteOnAction(9001, 0, 12, 100);
		m.synth.isPlaying = true;
		MIDIIn.doNoteOffAction(9001, 0, 12, 64);
		this.assertEquals(this.notes.size, 1, "no new note");
		this.assertEquals(this.times(this.gateOffs), [nil], "the line is released, at once");
	}
}
