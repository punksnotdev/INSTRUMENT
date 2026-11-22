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
		fx = this.roomFxOn(p);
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

	// voice node keys of p, sorted ('v7.1', 'v7.2', ...)
	voiceKeys {|p| var prefix = p.name.asString ++ "."; ^main.nodes.keys.asArray.select {|k| k.asString.beginsWith(prefix) }.sort }
	trackKeys {|p| var n = p.name.asString; ^main.sequencer.sequencerTracks.keys.asArray.select {|k| k.asString.beginsWith(n) }.sort }

	// a test FX with a room control on p's channel (this fake main has no FX library loaded)
	roomFxOn {|p|
		var def = SynthDef(\i8tTestRoomFx, {|inBus = 0, outBus = 0, room = 0.5|
			ReplaceOut.ar(outBus, In.ar(inBus, 2) * room)
		}).add;
		p.channel.setFxChain(def);
		^p.channel.fxChain.values.detect(_.isKindOf(I8TSynth))
	}

	// C1 delta (review BLOCKER 1): voices = n with the current n is a no-op. Before the fix
	// (count..(n - 1)) counted DOWN ((2..1) = [2, 1]): 2 more voices, the old 'x.1' stranded.
	test_c1_voicesSameCountIsNoOp {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), v1, k1, before;
		k1 = (p.name.asString ++ ".1").asSymbol;
		p.voices = 1;
		this.assertEquals(p.voices, 1, "voices = 1 on a one-voice instrument: still 1");
		this.assertEquals(this.voiceKeys(p), [], "and no voice node made");
		p.voices = 2;
		v1 = p.voice(1);
		v1.note("0 2 4 5");
		main.play;
		0.3.wait;
		before = [this.voiceKeys(p), this.trackKeys(p)];
		p.voices = 2;
		this.assertEquals(p.voices, 2, "voices = 2 again while playing, after a seq on voice(1): still 2");
		this.assertEquals([this.voiceKeys(p), this.trackKeys(p)], before, "same voice nodes and tracks");
		this.assert(p.voice(1) === v1 and: { main.nodes[k1] === v1 }, "voice(1) is the live one, and is nodes[%]".format(k1));
		main.stop;
		this.assert(v1.playing != true, "main.stop reaches voice(1): nothing stranded");
		p.voices = 2;
		this.assertEquals(p.voices, 2, "voices = 2 again after stop: still 2");
		p.voices = 3;
		this.assertEquals(p.voices, 3, "voices = 3 then grows by one");
		this.assert(p.voice(1) === v1, "keeping voice(1)");
		this.assertEquals(this.voiceKeys(p).size, 2, "nodes x.1 and x.2");
	}

	// C1 delta (review MED 2): a sequenced \synthdef step leaves the parent a SynthDesc; voices still work
	test_c1_voicesAfterSynthdefStep {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), q, desc;
		p.trigger(\synthdef, (val: \i8tTestPerc));
		this.assertEquals(p.synthdef.class, SynthDesc, "after the step the parent holds a SynthDesc");
		p.voices = 3;
		this.assertEquals(p.voices, 3, "voices = 3 after a \\synthdef step");
		I8TTestTrapAddr.resetLog;
		p.voice(2).trigger(\note, this.noteEvent);
		this.assertEquals(I8TTestTrapAddr.sNews.last !? {|e| e[2][1].asSymbol }, \i8tTestPerc, "voice(2) plays the stepped synth");
		// a desc without its def (read from disk) can't make a voice: the warning names the def
		q = this.newPlayer(TestI8TSynthPlayerFixes.gated);
		desc = SynthDesc.new.name_(\i8tTestNoDef);
		q.synthdef_(desc);
		q.voices = 2;
		this.assertEquals(q.voices, 1, "no voice from a desc without a def");
		this.assert(main.lastWarning.asString.contains("i8tTestNoDef") and: { main.lastWarning.asString.contains("SynthDesc").not },
			"the warning names the def: %".format(main.lastWarning));
	}

	// C1 delta (coordinator sweep): every setter C1 adds or changes, set twice = set once
	test_c1_settersTwiceEqualOnce {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), v1, k1, fx, state, twice, made;
		fx = this.roomFxOn(p);
		k1 = (p.name.asString ++ ".1").asSymbol;
		// voice(1) is looked up on each call (it does not exist before the first voices = 2)
		state = {var pv1 = main.nodes[k1]; [
			p.voices, this.voiceKeys(p), this.trackKeys(p), main.nodes[p.name] === p,
			pv1, (pv1 !? {|v| p.voice(1) === v }),
			p.synthdef.name.asSymbol, pv1 !? {|v| v.synthdef.name.asSymbol },
			pv1 !? {|v| [v.group === p.group, v.outbus === p.outbus, v.channel === p.channel] },
			fx.userParams !? {|u| u[\room] }, p.channel.fxChain.size,
			main.sequencer.sequencerTracks[p.name].parameterTracks.keys.asArray.sort,
			main.sequencer.sequencerTracks[k1] !? {|t| t.parameterTracks.keys.asArray.sort }
		]};
		made = { this.cmds(9, "/s_new").size + this.cmds(21, "/g_new").size };
		twice = {|label, f|
			var once, m1, again, m2;
			I8TTestTrapAddr.resetLog; f.value; once = state.value;
			m1 = I8TTestTrapAddr.messages.collect {|e| e[2] };
			I8TTestTrapAddr.resetLog; f.value; again = state.value;
			m2 = I8TTestTrapAddr.messages.collect {|e| e[2] };
			this.assertEquals(again, once, "% twice = once".format(label));
			this.assert(made.value == 0, "% again makes no node".format(label));
			this.assertEquals(m2.size, m1.size, "% again sends what once sent (% vs %)".format(label, m2, m1));
		};
		// from one voice: once makes voice 1, twice must not make more
		twice.("voices = 2", { p.voices = 2 });
		v1 = p.voice(1);
		this.assertEquals(p.voices, 2, "voices = 2 twice from 1 gives 2");
		twice.("pad.synthdef = perc", { p.synthdef = TestI8TSynthPlayerFixes.perc });
		twice.("voice(1).synthdef = gated", { v1.synthdef = TestI8TSynthPlayerFixes.gated });
		twice.("a \\synthdef step on voice(1)", { v1.trigger(\synthdef, (val: \i8tTestPerc)) });
		twice.("i.pad = <synth> (setContent)", { main.put(p.name, TestI8TSynthPlayerFixes.gated) });
		twice.("voice(1).fxSet(\\room, 0.4)", { v1.fxSet(\room, 0.4) });
		twice.("an fxSet step on voice(1)", { v1.trigger(\fxSet, (room: 0.3, val: 1)) });
		twice.("voice(1).set(\\low, 0.5)", { v1.set(\low, 0.5) });
		twice.("voice(1).cutoff = 900", { v1.cutoff = 900 });
		twice.("voice(1) group_/outbus_/channel_ (no-ops)", { v1.group = nil; v1.outbus = nil; v1.channel = nil });
	}
}
