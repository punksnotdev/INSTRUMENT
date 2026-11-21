// Voices on one instrument (docs/features/multichannel-voices.md, mode C).
// Same fake server and main as TestI8TSynthPlayerFixes (every OSC message is
// logged by I8TTestTrapAddr, nothing is sent). Run headless with
// Tests/Core/Instruments/runSynthTests.scd.
// I8TSynthVoice is checked by class name so this file still compiles without it.
TestI8TVoices : UnitTest {
	classvar keyCount = 0;
	var main, created;

	setUp {
		main = TestI8TSynthPlayerFixes.setupMain;
		I8TTestTrapAddr.resetLog;
	}

	tearDown {
		main.stop;
		(created ? []).do {|key|
			var prefix = key.asString ++ ".";
			var keys = [key] ++ main.nodes.keys.select {|k| k.asString.beginsWith(prefix) }.asArray;
			keys.do {|k|
				var node = main.nodes[k];
				if(node.notNil) { node.remove; main.nodes.removeAt(k) };
				main.sequencer.sequencerTracks.removeAt(k);
			};
		};
		created = nil;
	}

	newPlayer {|def|
		var key;
		keyCount = keyCount + 1;
		key = ("v" ++ keyCount).asSymbol;
		created = created.add(key);
		main.put(key, def);
		^main.nodes[key]
	}

	noteEvent {|val = 0| ^(val: val, amplitude: 0.5, duration: 0.25) }

	cmds {|num, name| ^I8TTestTrapAddr.messages.select {|e| I8TTestTrapAddr.isCmd(e[2], num, name) } }
	argOf {|msg, argName| var k = msg.indexOf(argName); ^k !? { msg[k + 1] } }

	// C1: voices are made without a channel; a voice's synth goes into the parent's channel
	test_c1_voiceSynthPlaysInParentChannel {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), v1, news, m;
		var groupID = p.group.nodeID, out = p.outbus.index;
		this.assert(p.channel.notNil and: { p.group === p.channel.getchannelGroup }, "pad has a channel and plays in its group");
		I8TTestTrapAddr.resetLog;
		p.voices = 3;
		this.assertEquals(p.voices, 3, "voices = 3");
		this.assertEquals(this.cmds(21, "/g_new").size, 0, "no /g_new: no group or channel made for the voices");
		this.assertEquals(I8TTestTrapAddr.sNews.size, 0, "no /s_new: no channel synth made for the voices");
		[1, 2].do {|k|
			var key = (p.name.asString ++ "." ++ k).asSymbol;
			this.assert(main.sequencer.sequencerTracks[key].notNil, "sequencer track %".format(key));
			this.assert(main.nodes[key] === p.voice(k), "node % is voice(%)".format(key, k));
		};
		this.assert(p.voice(0) === p, "voice(0) is the instrument");
		v1 = p.voice(1);
		this.assertEquals(v1.class.name, \I8TSynthVoice, "voice(1) is an I8TSynthVoice");
		this.assert(v1.channel === p.channel, "voice(1) reports pad's channel");

		I8TTestTrapAddr.resetLog;
		v1.trigger(\note, this.noteEvent);
		news = I8TTestTrapAddr.sNews;
		this.assertEquals(news.size, 1, "one /s_new from voice(1)");
		m = news.first !? { news.first[2] } ? [];
		this.assertEquals(m[1].asSymbol, \i8tTestGate, "voice(1) plays pad's synth");
		this.assertEquals(m[3], 0, "add action 0 (head)");
		this.assertEquals(m[4], groupID, "target = pad's channel group");
		this.assertEquals(this.argOf(m, \out), out, "out = pad's channel inbus");
	}

	// C1: the synth is instrument-wide (i.pad = \other, a sequenced \synthdef, from any voice)
	test_c1_synthIsSharedByVoices {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), lastDef;
		lastDef = {|player|
			I8TTestTrapAddr.resetLog;
			player.trigger(\note, this.noteEvent);
			I8TTestTrapAddr.sNews.last !? {|e| e[2][1].asSymbol }
		};
		p.voices = 2;
		main.put(p.name, TestI8TSynthPlayerFixes.perc);
		this.assert(main.nodes[p.name] === p, "same player after i.pad = <other synth>");
		this.assertEquals(lastDef.(p.voice(1)), \i8tTestPerc, "voice(1) follows i.pad = <other synth>");
		p.voice(1).trigger(\synthdef, (val: \i8tTestGate));
		this.assertEquals(lastDef.(p), \i8tTestGate, "a \\synthdef step on voice(1) sets pad's synth");
		this.assertEquals(lastDef.(p.voice(1)), \i8tTestGate, "and voice(1)'s");
	}

	// C1: R7 stand-in for a voice that does not exist; bad counts change nothing
	test_c1_outOfRangeVoiceAndBadCounts {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), r, before;
		p.voices = 2;
		r = p.voice(7);
		this.assertEquals(r.class.name, \I8TMissing, "voice(7) is a stand-in");
		this.assert(main.lastWarning.asString.contains("2 voices, 0..1"), "warning names the range: %".format(main.lastWarning));
		I8TTestTrapAddr.resetLog;
		r.note("0").x(2);
		r.trigger(\note, this.noteEvent);
		this.assertEquals(I8TTestTrapAddr.sNews.size, 0, "the stand-in plays nothing");
		before = main.nodes.size;
		[0, 17, 2.5, \x, nil].do {|n|
			p.voices = n;
			this.assertEquals(p.voices, 2, "voices = % ignored".format(n.cs));
		};
		this.assertEquals(main.nodes.size, before, "no node added or removed");
	}

	// C1 after w2-known: fxSet on a voice goes through pad's fxSet (the hasControl filter on
	// pad's channel FX), typed or sequenced; only FX controls are sent
	test_c1_voiceFxSetUsesParentFxChain {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), v1, fx, sets;
		// a test FX passed as a SynthDef (this fake main has no FX library loaded)
		var roomFx = SynthDef(\i8tTestRoomFx, {|inBus = 0, outBus = 0, room = 0.5|
			ReplaceOut.ar(outBus, In.ar(inBus, 2) * room)
		}).add;
		p.channel.setFxChain(roomFx);
		fx = p.channel.fxChain.values.detect(_.isKindOf(I8TSynth));
		this.assert(fx.notNil and: { fx.hasControl(\room) }, "an FX with a room control on pad's channel");
		p.voices = 2;
		v1 = p.voice(1);
		sets = {|param| I8TTestTrapAddr.nSets.select {|e| e[2][1] == fx.synth.nodeID }
			.collect {|e| e[2].drop(2).clump(2) }.flatten(1).select {|kv| kv[0].asSymbol == param } };
		I8TTestTrapAddr.resetLog;
		v1.fxSet(\room, 0.3);
		this.assert(sets.(\room).any {|kv| kv[1] == 0.3 }, "voice(1).fxSet(\\room, 0.3) reaches pad's FX (%)".format(I8TTestTrapAddr.nSets));
		I8TTestTrapAddr.resetLog;
		v1.trigger(\fxSet, (room: 0.2, val: 1, dur: 1));
		this.assert(sets.(\room).any {|kv| kv[1] == 0.2 }, "a sequenced fxSet step on voice(1) reaches pad's FX");
		this.assertEquals(sets.(\val).size + sets.(\dur).size, 0, "the step's own keys are not sent");
	}

	// C1: a voice sequences on its own track and plays into the parent's channel
	test_c1_sequencedVoicePlays {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), key, bar, news;
		var groupID = p.group.nodeID;
		p.voices = 2;
		key = (p.name.asString ++ ".1").asSymbol;
		p.voice(1).note("0 2");
		this.assert(main.sequencer.sequencerTracks[key].parameterTracks[\note].notNil, "voice(1)'s note pattern is on track %".format(key));
		this.assert(main.sequencer.sequencerTracks[p.name].parameterTracks[\note].isNil, "pad's own track has no note pattern");
		I8TTestTrapAddr.resetLog;
		main.play;
		bar = main.sequencer.timeSignature.beats;
		(((bar - (main.clock.beats % bar)) + 2) / main.clock.tempo + 0.05).wait;
		main.stop;
		news = I8TTestTrapAddr.sNews.select {|e| e[2][1].asSymbol == \i8tTestGate };
		this.assert(news.size >= 2, "voice(1) played (% notes)".format(news.size));
		this.assert(news.every {|e| e[2][4] == groupID }, "every note in pad's channel group");
	}
}
