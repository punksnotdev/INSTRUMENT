// Voices on one instrument (docs/features/multichannel-voices.md, mode C).
// Same fake server and main as TestI8TSynthPlayerFixes (every OSC message is
// logged by I8TTestTrapAddr, nothing is sent). Run headless with
// Tests/Core/Instruments/runSynthTests.scd.
// I8TSynthVoice is checked by class name so this file still compiles without it.
TestI8TVoices : UnitTest {
	classvar keyCount = 0, glideDef;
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

	// The OSC of a fixed script on an instrument that never has voices, with node IDs
	// replaced by their order of creation (\n0, \n1, ...), pad's group by \g, its outbus by \out.
	// Each entry: [plain message or bundle, msg]. Synchronous only (no gate release waits).
	untouchedScript {|p|
		var w = NodeWatcher.newFrom(main.server), go, ids = IdentityDictionary.new, norm;
		go = { I8TTestTrapAddr.sNews.last !? {|e| w.n_go(NodeWatcher.newFrom(main.server).nodes[e[2][2]]) } };
		I8TTestTrapAddr.resetLog;
		p.cutoff = 500;
		p.trigger(\note, this.noteEvent(0)); go.value;
		p.cutoff = 700;
		p.set(\cutoff, 750);
		p.amp = 0.3;
		p.trigger(\cutoff, (val: 800));
		p.trigger(\cutoff, (val: "900"));
		p.cutoff = nil;
		p.amp = nil;
		p.octave = 5;
		p.trigger(\note, this.noteEvent(2)); go.value;
		p.octave = nil;
		p.key = 'D';
		p.trigger(\degree, this.noteEvent(1)); go.value;
		p.key = nil;
		p.trigger(\trigger, (val: 1, duration: 0.25)); go.value;
		p.mode = \mono;
		p.trigger(\note, this.noteEvent(0)); go.value;
		p.trigger(\note, this.noteEvent(4));
		p.cutoff = 600;
		p.trigger(\note, (val: 4, amplitude: 0, duration: 0.25));
		p.stop;
		p.mode = \poly;
		norm = {|x|
			case
			{ x.isKindOf(Integer) and: { x == p.group.nodeID } } { \g }
			{ x.isKindOf(Integer) and: { ids[x].notNil } } { ids[x] }
			// a Float as text, so a literal compares exactly
			{ x.isKindOf(Float) } { ("f" ++ x.round(0.0001).asString).asSymbol }
			{ x.isKindOf(String) } { x.asSymbol }
			{ x }
		};
		^I8TTestTrapAddr.messages.collect {|e|
			var m = e[2].copy;
			if( I8TTestTrapAddr.isCmd(m, 9, "/s_new") ) { ids[m[2]] = ("n" ++ ids.size).asSymbol };
			[e[1].isNil.if(\msg, \bundle), this.normOut(m, norm, p.outbus.index)]
		}
	}

	// a golden's message with ids normalized by norm; the out bus index only right after an
	// \out key: a note number can equal it (note 48 did once another test took one more bus)
	normOut {|m, norm, outIndex|
		^m.collect {|x, k|
			if( (k > 0) and: { [Symbol, String].any {|c| m[k - 1].isKindOf(c) } } and: { m[k - 1].asString == "out" }
				and: { x == outIndex }, { \out }, { norm.(x) })
		}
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

	// ---------------------------------------------------------------- C2
	// what untouchedScript sends with the library of main 578158c: measured 2026-11-27 on this
	// fake server (a one-off script that runs untouchedScript on a fresh newPlayer and posts
	// each entry's .cs). Regenerate it the same way, from main's Classes, if main changes.
	// R70, an intended change: the script plays its notes by hand, so they are live and go out as
	// plain messages (main bundled each /s_new at server.latency). Their contents are main's.
	*untouchedGolden {
		^[
			[ 'msg', [ 9, 'i8tTestGate', 'n0', 0, 'g', 't_trig', 1, 'freq', 'f130.8128', 'note', 48, 'amp', 'f0.5', 'out', 'out', 'cutoff', 500 ] ],
			[ 'msg', [ 15, 'n0', 'cutoff', 700 ] ],
			[ 'msg', [ 15, 'n0', 'cutoff', 750 ] ],
			[ 'msg', [ 15, 'n0', 'amp', 'f0.3' ] ],
			[ 'msg', [ 15, 'n0', 'cutoff', 800 ] ],
			[ 'msg', [ 15, 'n0', 'cutoff', 'f900.0' ] ],
			[ 'msg', [ 9, 'i8tTestGate', 'n1', 0, 'g', 't_trig', 1, 'freq', 'f293.6648', 'note', 62, 'amp', 'f0.15', 'out', 'out', 'cutoff', 'f900.0' ] ],
			[ 'msg', [ 9, 'i8tTestGate', 'n2', 0, 'g', 't_trig', 1, 'freq', 'f164.8138', 'note', 52, 'amp', 'f0.15', 'out', 'out', 'cutoff', 'f900.0' ] ],
			[ 'msg', [ 9, 'i8tTestGate', 'n3', 0, 'g', 't_trig', 1, 'amp', 'f0.3', 'out', 'out', 'cutoff', 'f900.0' ] ],
			// bug 2 fix, the one intended change from main 578158c: the first mono note no
			// longer slides the poly \trigger synth n3 (main sent amp, gate 1, legato 0 and freq
			// to n3); it makes its own mono line n4, and the rest goes to n4 instead of n3.
			[ 'msg', [ 9, 'i8tTestGate', 'n4', 0, 'g', 't_trig', 1, 'freq', 'f130.8128', 'note', 48, 'amp', 'f0.15', 'rel', nil, 'legato', 0, 'out', 'out', 'cutoff', 'f900.0' ] ],
			[ 'msg', [ 15, 'n4', 'amp', 'f0.15' ] ],
			[ 'msg', [ 15, 'n4', 'gate', 1 ] ],
			// bug 3 fix: the glide's [ 15, 'n4', 'legato', nil ] is gone (i8tTestGate has no legato control)
			[ 'msg', [ 15, 'n4', 'freq', 'f164.8138' ] ],
			[ 'msg', [ 15, 'n4', 'cutoff', 600 ] ],
			[ 'msg', [ 15, 'n4', 'gate', 0 ] ]
		]
	}

	// feature untouched = main: an instrument without voices sends exactly what main sends;
	// one whose voices never play sends the same (the voices have no synth to follow)
	test_c2_untouchedPlayerSendsWhatMainSends {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), q, got;
		got = this.untouchedScript(p);
		this.assertEquals(got.size, this.class.untouchedGolden.size, "as many messages as main (%)".format(got));
		got.do {|e, i| this.assertEquals(e, this.class.untouchedGolden[i], "message % as on main".format(i)) };
		q = this.newPlayer(TestI8TSynthPlayerFixes.gated);
		q.voices = 3;
		got = this.untouchedScript(q);
		this.assertEquals(got, this.class.untouchedGolden, "with 3 silent voices: still what main sends");
	}

	// the last /s_new's value of argName, after f
	newArg {|argName, f| I8TTestTrapAddr.resetLog; f.value; ^I8TTestTrapAddr.sNews.last !? {|e| this.argOf(e[2], argName) } }
	// mark the last /s_new as running (what scsynth's /n_go does), so live .set reaches it
	goLast { I8TTestTrapAddr.sNews.last !? {|e| NodeWatcher.newFrom(main.server).n_go(NodeWatcher.newFrom(main.server).nodes[e[2][2]]) } }
	lastNodeOf {|v| ^v.synth !? {|s| s.nodeID } }
	nSetsOf {|param| ^I8TTestTrapAddr.nSets.select {|e| e[2].drop(2).clump(2).any {|kv| kv[0].asSymbol == param } } }

	// C2: a shared parameter reaches every voice that has not overridden it; = nil drops the override
	test_c2_voiceOverridesSharedParameter {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), cut, sets, ids;
		p.voices = 3;
		p.cutoff = 500;
		p.voice(1).cutoff = 900;
		cut = (0..2).collect {|k| this.newArg(\cutoff, { p.voice(k).trigger(\note, this.noteEvent) }) };
		this.assertEquals(cut, [500, 900, 500], "/s_new cutoff of voices 0, 1, 2");
		p.voice(1).cutoff = nil;
		this.assertEquals(this.newArg(\cutoff, { p.voice(1).trigger(\note, this.noteEvent) }), 500, "voice(1).cutoff = nil: back to 500");
		// live: one running synth per voice
		p.voice(1).cutoff = 900;
		(0..2).do {|k| p.voice(k).trigger(\note, this.noteEvent); this.goLast };
		ids = (0..2).collect {|k| this.lastNodeOf(p.voice(k)) };
		this.assertEquals(ids.asSet.size, 3, "three distinct last synths");
		I8TTestTrapAddr.resetLog;
		p.cutoff = 600;
		sets = this.nSetsOf(\cutoff).collect {|e| e[2][1] };
		this.assertEquals(sets.asSet, [ids[0], ids[2]].asSet, "/n_set cutoff to the last synth of voices 0 and 2 only");
		this.assert(this.nSetsOf(\cutoff).every {|e| this.argOf(e[2].drop(1), \cutoff) == 600 }, "with 600");
		I8TTestTrapAddr.resetLog;
		p.trigger(\cutoff, (val: 650));
		this.assertEquals(this.nSetsOf(\cutoff).collect {|e| e[2][1] }.asSet, [ids[0], ids[2]].asSet, "a sequenced cutoff step on pad: same fan-out");
		I8TTestTrapAddr.resetLog;
		p.voice(1).cutoff = nil;
		sets = this.nSetsOf(\cutoff);
		this.assertEquals(sets.collect {|e| [e[2][1], e[2][3]] }, [[ids[1], 650]], "dropping voice(1)'s override sets its synth back to the shared 650");
		I8TTestTrapAddr.resetLog;
		p.voice(2).trigger(\cutoff, (val: 300));
		this.assertEquals(this.nSetsOf(\cutoff).collect {|e| e[2][1] }, [ids[2]], "a sequenced step on voice(2) sets voice 2 only");
		this.assertEquals(this.newArg(\cutoff, { p.voice(2).trigger(\note, this.noteEvent) }), 300, "and is voice 2's override");
		this.assertEquals(this.newArg(\cutoff, { p.trigger(\note, this.noteEvent) }), 650, "pad keeps the shared 650");
	}

	// C2: amp, octave, key/scale and mode follow the same rule
	test_c2_ampOctaveKeyModeOverrides {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), v1, v2, amps, notes, ids, fsets;
		p.voices = 3;
		v1 = p.voice(1); v2 = p.voice(2);
		p.amp = 0.5;
		v1.amp = 0.2;
		amps = [p, v1, v2].collect {|v| this.newArg(\amp, { v.trigger(\note, this.noteEvent) }) };
		this.assertEquals(amps.collect(_.round(0.0001)), [0.25, 0.1, 0.25], "amp: shared 0.5, voice(1) 0.2 (note amp 0.5)");
		v1.amp = nil;
		this.assertEquals(this.newArg(\amp, { v1.trigger(\note, this.noteEvent) }).round(0.0001), 0.25, "voice(1).amp = nil: shared again");

		p.octave = 5;
		v2.octave = 3;
		notes = [p, v1, v2].collect {|v| this.newArg(\note, { v.trigger(\note, this.noteEvent) }) };
		this.assertEquals(notes, [60, 60, 36], "octave: shared 5, voice(2) 3");
		this.assertEquals([v1.octave, v2.octave], [5, 3], "octave getters");
		v2.octave = nil;
		this.assertEquals(this.newArg(\note, { v2.trigger(\note, this.noteEvent) }), 60, "voice(2).octave = nil: shared 5");
		this.assertEquals(v2.midiNotesFor(0), [60], "midiNotesFor uses the shared octave");
		p.octave = 4;

		p.key = 'D';
		v1.key = 'E';
		notes = [p, v1, v2].collect {|v| this.newArg(\note, { v.trigger(\degree, this.noteEvent(0)) }) };
		this.assertEquals(notes, [50, 52, 50], "key: shared D, voice(1) E");
		v1.scale = \minor;
		this.assertEquals(this.newArg(\note, { v1.trigger(\degree, this.noteEvent(2)) }), 55, "voice(1).scale = minor keeps its root E: degree 2 = G");
		this.assertEquals(this.newArg(\note, { v2.trigger(\degree, this.noteEvent(2)) }), 54, "voice(2) shares D major: degree 2 = F#");
		this.assert(v2.scaleIfSet.notNil and: { v2.scale.root == 2 }, "voice(2).scaleIfSet is pad's D");
		v1.key = nil;
		this.assertEquals(this.newArg(\note, { v1.trigger(\degree, this.noteEvent(0)) }), 50, "voice(1).key = nil: shared D again");
		p.key = nil;
		this.assert(v1.scaleIfSet.isNil, "nothing set anywhere: scaleIfSet nil");

		p.mode = \mono;
		v2.mode = \poly;
		this.assertEquals([v1.mode, v2.mode], [\mono, \poly], "mode: voice(1) inherits mono, voice(2) overrides poly");
		[p, v1].do {|v| v.trigger(\note, this.noteEvent(0)); this.goLast };
		ids = [p, v1].collect {|v| this.lastNodeOf(v) };
		I8TTestTrapAddr.resetLog;
		[p, v1].do {|v| v.trigger(\note, this.noteEvent(4)) };
		this.assertEquals(I8TTestTrapAddr.sNews.size, 0, "mono voices 0 and 1 glide: no /s_new");
		fsets = this.nSetsOf(\freq).collect {|e| e[2][1] };
		this.assertEquals(fsets.size, 2, "two /n_set freq");
		this.assertEquals(fsets.asSet, ids.asSet, "to two distinct nodes, one per voice");
		this.assertEquals(ids.asSet.size, 2, "two mono synths");
		I8TTestTrapAddr.resetLog;
		v2.trigger(\note, this.noteEvent(0)); v2.trigger(\note, this.noteEvent(4));
		this.assertEquals(I8TTestTrapAddr.sNews.size, 2, "poly voice(2): one /s_new per note");
		v2.mode = nil;
		this.assertEquals(v2.mode, \mono, "voice(2).mode = nil: inherits mono again");
		p.mode = \poly;
		this.assertEquals(v1.mode, \poly, "and follows pad");
	}

	// C2: every setter C2 adds or changes, set twice = set once (live synths running).
	// A value sends the same again; dropping an override (= nil) a second time sends nothing.
	test_c2_settersTwiceEqualOnce {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), v1, v2, state, twice;
		p.voices = 3;
		v1 = p.voice(1); v2 = p.voice(2);
		[p, v1, v2].do {|v| v.trigger(\note, this.noteEvent); this.goLast };
		state = { [p, v1, v2].collect {|v| [
			v.effectiveSynthParameters.asSortedArray, v.octave, v.mode,
			v.scale.root, v.scale.degrees, v.scaleIfSet.isNil, v.synth.nodeID
		] } ++ [this.voiceKeys(p), this.trackKeys(p)] };
		twice = {|label, again, f|
			var once, m1, m2;
			I8TTestTrapAddr.resetLog; f.value; once = state.value;
			m1 = I8TTestTrapAddr.messages.collect {|e| e[2] };
			I8TTestTrapAddr.resetLog; f.value;
			m2 = I8TTestTrapAddr.messages.collect {|e| e[2] };
			this.assertEquals(state.value, once, "% twice = once".format(label));
			this.assertEquals(m2, if( again == \same, { m1 }, { [] }), "% again sends % (once: %)".format(label, m2, m1));
		};
		twice.("pad.cutoff = 600 (fan-out)", \same, { p.cutoff = 600 });
		twice.("pad.set(\\cutoff, 610)", \same, { p.set(\cutoff, 610) });
		twice.("a cutoff step on pad", \same, { p.trigger(\cutoff, (val: 620)) });
		twice.("pad.amp = 0.4", \same, { p.amp = 0.4 });
		twice.("voice(1).cutoff = 900", \same, { v1.cutoff = 900 });
		twice.("voice(1).cutoff = nil", \none, { v1.cutoff = nil });
		twice.("voice(1).amp = 0.2", \same, { v1.amp = 0.2 });
		twice.("voice(1).amp = nil", \none, { v1.amp = nil });
		twice.("voice(2).octave = 3", \none, { v2.octave = 3 });
		twice.("voice(2).octave = nil", \none, { v2.octave = nil });
		twice.("voice(1).key = 'E'", \none, { v1.key = 'E' });
		twice.("voice(1).scale = minor", \none, { v1.scale = \minor });
		twice.("voice(1).key = nil", \none, { v1.key = nil });
		twice.("voice(2).mode = mono", \none, { v2.mode = \mono });
		twice.("voice(2).mode = nil", \none, { v2.mode = nil });
	}

	// LOW from the C1 review (review LOW 5 on C3: behavioural): the voice's fx / fx_ take
	// (pattern, test) like Sequenceable:fx and hand both to the parent. The parent's
	// I8TSynthInstrument:fx {|fx|} takes one argument, so `test` changes nothing there (as on
	// main): what is pinned is that voice(1).fx(def, test) stores and sends what the parent's
	// own fx(def, test) does on a plain instrument q, for test = nil and \test.
	test_c2_voiceFxKeepsTestArgument {
		var def = SynthDef(\i8tTestRoomFx, {|inBus = 0, outBus = 0, room = 0.5|
			ReplaceOut.ar(outBus, In.ar(inBus, 2) * room)
		}).add;
		var effect = {|target, owner, sel, test|
			var cmds;
			I8TTestTrapAddr.resetLog;
			target.perform(sel, def, test);
			cmds = I8TTestTrapAddr.messages.collect {|e| e[2][0].asString };
			[owner.channel.fxChain.values.collect {|x| x.tryPerform(\synthdef) !? {|d| d.name } ? x.class.name }, cmds]
		};
		[\fx, \fx_].do {|sel|
			[nil, \test].do {|test|
				var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), q = this.newPlayer(TestI8TSynthPlayerFixes.gated), got, want;
				p.voices = 2;
				got = effect.(p.voice(1), p, sel, test);
				want = effect.(q, q, sel, test);
				this.assert(want[0].size >= 1, "q.%(def, %) sets an FX chain (%)".format(sel, test.cs, want[0]));
				this.assertEquals(got, want, "voice(1).%(def, %) on pad = q.%(def, %): FX chain and OSC".format(sel, test.cs, sel, test.cs));
			};
		};
	}

	// ---------------------------------------------------------------- C3
	voiceTrack {|p, k| ^main.sequencer.sequencerTracks[(p.name.asString ++ "." ++ k).asSymbol] }
	// wait until `bars` bar lines have passed (no sub-bar timing is pinned: H1/M4/M5 will change it)
	waitBars {|bars = 1|
		var bar = main.sequencer.timeSignature.beats;
		(((bar - (main.clock.beats % bar)) + (bar * (bars - 1)) + 0.5) / main.clock.tempo + 0.05).wait;
	}
	gateNews { ^I8TTestTrapAddr.sNews.select {|e| e[2][1].asSymbol == \i8tTestGate } }

	// C3 (review LOW 4 on C1: 4 notes played after pad.stop): the parent's stop stops every voice
	test_c3_parentStopStopsVoices {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), before, after;
		p.voices = 3;
		p.voice(1).note("0 2 4 5");
		p.voice(2).note("7 5");
		main.play;
		this.waitBars(1);
		before = this.gateNews.size;
		this.assert(before >= 1, "the voices played before the stop (% notes)".format(before));
		p.stop;
		this.assert([1, 2].every {|k| this.voiceTrack(p, k).parameterTracks[\note].playing != true }, "pad.stop stops voice 1 and 2's note tracks");
		this.assert([1, 2].every {|k| p.voice(k).playing != true }, "and the voices are not playing");
		I8TTestTrapAddr.resetLog;
		this.waitBars(2);
		after = this.gateNews.size;
		this.assertEquals(after, 0, "no /s_new from any voice after pad.stop");
		p.play;
		this.assert([1, 2].every {|k| this.voiceTrack(p, k).parameterTracks[\note].playing == true }, "pad.play plays them again");
		I8TTestTrapAddr.resetLog;
		this.waitBars(1);
		this.assert(this.gateNews.size >= 1, "and they sound again (% notes)".format(this.gateNews.size));
		p.voice(2).stop;
		this.assert(this.voiceTrack(p, 2).parameterTracks[\note].playing != true and: {
			this.voiceTrack(p, 1).parameterTracks[\note].playing == true }, "voice(2).stop stops voice 2 only");
		main.stop;
	}

	// C3: pause, go, clock_ and setClock on the parent reach the voices
	test_c3_transportReachesVoices {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), tracks;
		p.voices = 3;
		[1, 2].do {|k| p.voice(k).note("0 2") };
		tracks = { [1, 2].collect {|k| this.voiceTrack(p, k) } };
		p.clock = 2;
		this.assertEquals(tracks.value.collect(_.speed), [2, 2], "pad.clock = 2 reaches the voices' tracks");
		p.setClock(0.5);
		this.assertEquals(tracks.value.collect(_.speed), [1, 1], "pad.setClock(0.5) too (0.5 x base 2)");
		p.clock = 1;
		p.clock = -3;
		this.assertEquals(tracks.value.collect(_.speed), [1, 1], "a bad clock changes no voice");
		main.play;
		this.waitBars(1);
		p.go(1, true);
		this.assertEquals(tracks.value.collect {|t| t.parameterTracks[\note].beats }, [1, 1], "pad.go(1, now: true) reaches the voices");
		p.pause;
		this.assert(tracks.value.every {|t| t.parameterTracks[\note].playing != true }, "pad.pause pauses the voices");
		this.assert([1, 2].every {|k| p.voice(k).playing == false }, "voices not playing after pause");
		main.stop;
	}

	// C3: i.play / i.stop reach each voice once (directly and through its parent): a running
	// voice track is not restarted, a mono voice is released once
	test_c3_mainTransportReachesEachVoiceOnce {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), v1, offs;
		p.voices = 2;
		v1 = p.voice(1);
		v1.note("0 2 4 5");   // a seq starts the stopped track itself (I8TSequencerTrack:addPattern)
		main.play;
		this.waitBars(1);
		main.stop;
		// from stopped tracks: a play makes a fresh routine; a second play would mark it for restart
		this.waitBars(1);
		main.play;
		this.assertEquals(this.voiceTrack(p, 1).parameterTracks[\note].pendingRestart == true, false, "i.play after i.stop plays voice 1 once (no pending restart)");
		this.assertEquals(this.voiceTrack(p, 1).parameterTracks[\note].playing, true, "and it plays");
		this.waitBars(1);
		main.stop;
		v1.mode = \mono;
		v1.trigger(\note, this.noteEvent(0)); this.goLast;
		I8TTestTrapAddr.resetLog;
		main.stop;
		offs = I8TTestTrapAddr.gateOffs.select {|e| e[2][1] == v1.synth.nodeID };
		this.assertEquals(offs.size, 1, "i.stop releases mono voice 1 once (%)".format(I8TTestTrapAddr.gateOffs));
	}

	// behaviour pin (as on C2): a voice made while i.play'ing plays. Not a guard test: the track
	// is played by createTrack (I8TSequencer:createTrack) whatever the voice's play does
	test_c3_voiceMadeWhilePlayingPlays {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated);
		main.play;
		p.voices = 2;
		this.assertEquals(this.voiceTrack(p, 1).playing, true, "voice 1's track plays");
		this.assertEquals(p.voice(1).playing, true, "and voice 1 is playing");
		main.stop;
	}

	// review MED-1 on C3: transport sequences at ONE logical time play every voice as a plain
	// instrument q plays (same counts: none silenced, none doubled). Each instrument has its
	// own pitch; notes are counted by /s_new freq over the next 2 bars.
	test_c3_transportAtOneTimeAsPlain {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), q = this.newPlayer(TestI8TSynthPlayerFixes.gated);
		var insts, freqs, count, tempo = main.tempo, run;
		p.voices = 3;
		insts = [q, p, p.voice(1), p.voice(2)];
		freqs = insts.collect {|i, k| this.newArg(\freq, { i.trigger(\note, this.noteEvent(k * 5)) }) };
		this.assert(freqs.asSet.size == 4 and: { freqs.every(_.notNil) }, "four distinct pitches %".format(freqs));
		insts.do {|i, k| i.note(Array.fill(4, k * 5).join(" ")) };
		main.stop;
		main.tempo = 240;
		count = { insts.collect {|i, k| this.gateNews.count {|e| this.argOf(e[2], \freq) == freqs[k] } } };
		// pre: running first (1 bar) or not; f: the calls, with no wait between them
		run = {|label, pre, f|
			var got;
			main.stop; 0.01.wait;
			if( pre ) { main.play; this.waitBars(1) };
			I8TTestTrapAddr.resetLog;
			f.value;
			this.waitBars(2);
			got = count.value;
			this.assert(got.every {|n| n == got[0] }, "%: q, pad, pad.1, pad.2 play % notes (%)".format(label, got[0], got));
			got[0]
		};
		[
			["main.play; p.pause; p.play", { main.play; p.pause; q.pause; p.play; q.play }],
			["main.play; main.pause; main.play", { main.play; main.pause; main.play }],
			["main.play; main.stop; main.play", { main.play; main.stop; main.play }],
			["main.play; p.stop; p.play", { main.play; p.stop; q.stop; p.play; q.play }],
			["main.play; main.play", { main.play; main.play }],
			["p.play; p.play", { p.play; q.play; p.play; q.play }],
			["main.play; p.pause; main.play", { main.play; p.pause; q.pause; main.play }]
		].do {|c| this.assert(run.(c[0], false, c[1]) > 0, "% sounds".format(c[0])) };
		[
			["playing: main.pause; main.play", { main.pause; main.play }],
			["playing: p.pause; p.play", { p.pause; q.pause; p.play; q.play }],
			["playing: Cmd-.; main.play", { main.cmdPeriod; main.play }],
			["playing: Cmd-.; main.stop; main.play", { main.cmdPeriod; main.stop; main.play }]
		].do {|c| this.assert(run.(c[0], true, c[1]) > 0, "% sounds".format(c[0])) };
		[
			["playing: main.stop; main.play; main.stop", { main.stop; main.play; main.stop }],
			["playing: p.stop; p.play; p.stop", { p.stop; q.stop; p.play; q.play; p.stop; q.stop }]
		].do {|c| this.assertEquals(run.(c[0], true, c[1]), 0, "% is silent".format(c[0])) };
		main.stop;
		main.tempo = tempo;
	}

	// review MED-2 on C3: each condition of the same-time skip (I8TSynthVoice:prTransport) is
	// needed; dropping any one of them changes what a voice does vs a plain instrument q
	test_c3_skipOnlyDropsANoOp {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), q = this.newPlayer(TestI8TSynthPlayerFixes.gated);
		var v1, pending, offs;
		p.voices = 2;
		v1 = p.voice(1);
		v1.note("0 2 4 5"); q.note("0 2 4 5");
		pending = {|i| main.sequencer.sequencerTracks[i.name].parameterTracks[\note].pendingRestart == true };
		main.stop; [p, q].do(_.stop);
		// pairing: two direct calls are two calls (the second marks a running track for restart)
		v1.play; v1.play; q.play; q.play;
		this.assertEquals([pending.(v1), pending.(q)], [true, true], "v1.play twice = q.play twice (restart pending)");
		main.stop; [p, q].do(_.stop);
		p.play; p.play; q.play; q.play;
		this.assertEquals([pending.(v1), pending.(q)], [true, true], "pad.play twice reaches voice 1 twice");
		main.stop; [p, q].do(_.stop);
		// track state: a pause in between (here the voice's own) leaves a play to run
		v1.play; v1.pause; p.play;
		this.assertEquals(this.voiceTrack(p, 1).parameterTracks[\note].playing, true, "v1.play; v1.pause; pad.play plays voice 1");
		main.stop; [p, q].do(_.stop);
		// selector: i.pause stops the track, not the voice; a stop after a play still runs
		v1.play; q.play; main.pause; p.stop; q.stop;
		this.assertEquals([v1.playing, q.playing], [false, false], "v1.play; i.pause; pad.stop stops voice 1 as q");
		// trigger: a mono synth made between the two stops is released by the second
		[v1, q].do {|i| i.mode = \mono };
		main.stop; [p, q].do(_.stop);
		offs = [v1, q].collect {|i|
			var id;
			0.01.wait;   // a new logical time: the stops above paired and marked nothing here
			i.stop;
			I8TTestTrapAddr.resetLog;
			i.trigger(\note, this.noteEvent(0)); this.goLast;
			id = i.synth.nodeID;
			if( i === v1, { p.stop }, { q.stop });
			I8TTestTrapAddr.gateOffs.count {|e| e[2][1] == id }
		};
		this.assertEquals(offs, [1, 1], "stop; trigger; pad.stop releases mono voice 1's new synth once, as q");
		// logical time: a direct stop, then the parent's stop a moment later (a play would race
		// the track's first note, whose trigger clears the mark): both release, as q's two stops
		offs = [v1, q].collect {|i|
			var id;
			0.01.wait;
			i.trigger(\note, this.noteEvent(0)); this.goLast;
			id = i.synth.nodeID;
			0.01.wait;
			I8TTestTrapAddr.resetLog;
			i.stop;
			0.05.wait;
			if( i === v1, { p.stop }, { q.stop });
			I8TTestTrapAddr.gateOffs.count {|e| e[2][1] == id }
		};
		this.assertEquals(offs, [2, 2], "v1.stop, then pad.stop a moment later: both release mono voice 1, as q");
		[v1, q].do {|i| i.mode = \poly };
		main.stop;
	}

	// review LOW 4 on C3: a shrink touches a removed voice's key (node, track) only while it is
	// the voice's: another node that took 'pad.2' over keeps playing, and keeps its node and track
	test_c3_shrinkLeavesAnotherNodesKey {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), k2, other, t;
		p.voices = 3;
		k2 = (p.name.asString ++ ".2").asSymbol;
		// a takeover as addNode does it (C4 will refuse such keys): another player moved onto
		// 'pad.2' takes the node and the track (Sequencer:createTrack sets the track's instrument)
		other = this.newPlayer(TestI8TSynthPlayerFixes.gated);
		main.nodes.removeAt(other.name); main.sequencer.sequencerTracks.removeAt(other.name);
		main.addNode(other, k2);
		this.assert(main.sequencer.sequencerTracks[k2].instrument === other, "the track is the other node's");
		this.assert(other.notNil and: { other !== p.voice(2) }, "another node owns %".format(k2));
		other.note("0 2 4 5");
		main.play;
		this.waitBars(1);
		t = main.sequencer.sequencerTracks[k2];
		this.assert(t.playing == true and: { t.parameterTracks[\note].playing == true }, "its track plays before the shrink");
		p.voices = 2;
		this.assertEquals(p.voices, 2, "3 -> 2");
		this.assert(main.nodes[k2] === other, "% is still the other node".format(k2));
		this.assert(main.sequencer.sequencerTracks[k2] === t, "with its track");
		this.assert(t.playing == true and: { t.parameterTracks[\note].playing == true }, "and its track still plays");
		this.assert(other.playing == true, "and the node is playing");
		I8TTestTrapAddr.resetLog;
		this.waitBars(1);
		this.assert(this.gateNews.size >= 1, "it still sounds after the shrink (% notes)".format(this.gateNews.size));
		main.stop;
	}

	// review LOW on c5cf3b2: a shrink stops each removed voice once (removeNode stops the node
	// itself): a removed mono voice's synth gets exactly one gate-0
	test_c3_shrinkReleasesMonoVoiceOnce {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), ids;
		p.voices = 3;
		main.play;
		ids = [1, 2].collect {|k|
			var v = p.voice(k);
			v.mode = \mono;
			v.trigger(\note, this.noteEvent(k)); this.goLast;
			v.synth.nodeID
		};
		0.01.wait;
		I8TTestTrapAddr.resetLog;
		p.voices = 1;
		this.assertEquals(ids.collect {|id| I8TTestTrapAddr.gateOffs.count {|e| e[2][1] == id } }, [1, 1],
			"3 -> 1 while playing: one gate-0 per removed mono voice's synth");
		main.stop;
	}

	// C3: voices = n below the count removes the top voices: node, track and patterns
	test_c3_shrinkRemovesVoices {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), v1, v2, k1, k2, news;
		k1 = (p.name.asString ++ ".1").asSymbol; k2 = (p.name.asString ++ ".2").asSymbol;
		p.voices = 3;
		v1 = p.voice(1); v2 = p.voice(2);
		v1.note("0 2 4 5"); v2.note("7 5 7 5");
		main.play;
		this.waitBars(1);
		p.voices = 2;
		this.assertEquals(p.voices, 2, "3 -> 2: two voices");
		this.assertEquals(this.voiceKeys(p), [k1], "only % left in nodes".format(k1));
		this.assertEquals(this.trackKeys(p), [p.name, k1].sort, "and in the sequencer");
		this.assert(p.voice(1) === v1, "voice(1) kept");
		this.assert(main.lastWarning.asString.contains(k2.asString), "a notice names the removed voice: %".format(main.lastWarning));
		this.assert(v2.playing != true, "the removed voice is stopped");
		p.voices = 1;
		this.assertEquals(p.voices, 1, "2 -> 1");
		this.assertEquals(this.voiceKeys(p), [], "no voice node left");
		this.assertEquals(this.trackKeys(p), [p.name], "no voice track left");
		this.assertEquals(p.voice(1).class.name, \I8TMissing, "voice(1) is a stand-in now");
		I8TTestTrapAddr.resetLog;
		this.waitBars(2);
		news = this.gateNews;
		this.assertEquals(news.size, 0, "no /s_new from the removed voices");
		// growing again makes fresh voices, without the old patterns
		p.voices = 3;
		this.assertEquals(this.voiceKeys(p), [k1, k2], "3 again");
		this.assert(p.voice(1) !== v1, "a new voice(1)");
		this.assert(main.sequencer.sequencerTracks[k1].parameterTracks[\note].isNil, "with no patterns");
		// 3 -> 1 in one step
		p.voices = 1;
		this.assertEquals([p.voices, this.voiceKeys(p), this.trackKeys(p)], [1, [], [p.name]], "3 -> 1 in one step");
		main.stop;
	}

	// C3 "feature untouched == main" pin: the transport C3 overrides, on an instrument that
	// never has voices, leaves the track state and sends the OSC that main (f1b482f) does.
	// No waits: each state is read right after the call (no timing pinned).
	untouchedTransport {|p|
		var t, log = List.new, mark;
		t = { main.sequencer.sequencerTracks[p.name] };
		mark = {|label| log.add([label, p.playing, t.value.speed, t.value.playing,
			t.value.parameterTracks[\note] !? {|n| [n.playing, n.beats, n.pendingRestart == true] },
			I8TTestTrapAddr.messages.size]) };
		I8TTestTrapAddr.resetLog;
		p.note("0 2 4 5"); mark.(\seq);
		p.clock = 2; mark.(\clock);
		p.setClock(0.5); mark.(\setClock);
		p.clock = -3; mark.(\badClock);
		p.go(1, true); mark.(\go);
		p.pause; mark.(\pause);
		p.play; mark.(\play);
		p.stop; mark.(\stop);
		main.play; mark.(\mainPlay);
		main.stop; mark.(\mainStop);
		p.mode = \mono;
		p.trigger(\note, this.noteEvent(0)); this.goLast; mark.(\mono);
		p.stop; mark.(\monoStop);
		p.mode = \poly;
		^log
	}
	*untouchedTransportGolden {
		// captured 2026-11-28 by running untouchedTransport on main f1b482f's Classes (git archive
		// into a scratch tree, headless sclang). [label, p.playing, track speed, track playing,
		// [note playing, beats, pendingRestart], OSC messages so far]
		^[
			[ 'seq', true, 1, true, [ true, 0, false ], 0 ],
			[ 'clock', true, 2, true, [ true, 0, true ], 0 ],
			[ 'setClock', true, 1.0, true, [ true, 0, true ], 0 ],
			[ 'badClock', true, 1.0, true, [ true, 0, true ], 0 ],
			[ 'go', true, 1.0, true, [ true, 1, false ], 0 ],
			[ 'pause', false, 1.0, false, [ false, 1, false ], 0 ],
			[ 'play', true, 1.0, true, [ true, 1, false ], 0 ],
			[ 'stop', false, 1.0, false, [ false, 1, false ], 0 ],
			[ 'mainPlay', true, 1.0, true, [ true, 1, false ], 0 ],
			[ 'mainStop', false, 1.0, false, [ false, 0, false ], 0 ],
			[ 'mono', false, 1.0, false, [ false, 0, false ], 1 ],
			[ 'monoStop', false, 1.0, false, [ false, 0, false ], 2 ]
		]
	}
	test_c3_untouchedTransportAsMain {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), got;
		got = this.untouchedTransport(p).asArray;
		this.assertEquals(got, this.class.untouchedTransportGolden, "a player without voices: transport as on main");
	}

	// C3: every setter C3 changes, set twice = set once
	test_c3_settersTwiceEqualOnce {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), state, twice;
		p.voices = 3;
		[1, 2].do {|k| p.voice(k).note("0 2") };
		state = { [
			p.voices, this.voiceKeys(p), this.trackKeys(p),
			this.trackKeys(p).collect {|k| main.sequencer.sequencerTracks[k] !? {|t| [t.speed, t.playing,
				t.parameterTracks[\note] !? {|n| [n.playing, n.beats, n.pendingRestart] }] } }
		] };
		twice = {|label, f|
			var once, m1, m2;
			I8TTestTrapAddr.resetLog; f.value; once = state.value; m1 = I8TTestTrapAddr.messages.size;
			f.value; m2 = I8TTestTrapAddr.messages.size - m1;
			this.assertEquals(state.value, once, "% twice = once".format(label));
			this.assert(m2 <= m1, "% again sends no more than once (% vs %)".format(label, m2, m1));
		};
		twice.("pad.clock = 2", { p.clock = 2 });
		twice.("pad.setClock(0.5)", { p.setClock(0.5) });
		twice.("pad.stop", { p.stop });
		twice.("pad.pause", { p.pause });
		twice.("pad.go(1, now)", { p.go(1, true) });
		twice.("pad.voices = 2 (shrink)", { p.voices = 2 });
		twice.("pad.voices = 1 (shrink)", { p.voices = 1 });
		main.stop;
	}

	// ---------------------------------------------------------------- C4
	// keys under p that look like its voices ('v7.1', ...) in the nodes and in the sequencer
	dotKeys {|p| var prefix = p.name.asString ++ "."; ^[this.voiceKeys(p),
		main.sequencer.sequencerTracks.keys.asArray.select {|k| k.asString.beginsWith(prefix) }.sort] }
	// a NodeProxy on the fake server (TestI8TW1Api:makeProxy: builds and takes a source headless)
	makeProxy {
		var np = NodeProxy.audio(main.server, 2);
		np.source = { SinOsc.ar(\freq.kr(440)) * \amp.kr(0.1) };
		^np
	}
	// the error `f` throws, or nil
	threw {|f| ^I8TGuard.run(f)[1] }

	// C4 (1), R11: i.pad = [..] over an instrument with voices leaves no 'pad.*' node or track,
	// no note from a voice afterwards, and one notice naming them. R32: pad's channel is freed;
	// the voices had none of their own (no channel made, and they report pad's)
	test_c4_r11DropsVoices {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), key = p.name, v1, v2, ch, live, err;
		live = main.mixer.liveChannels.size;
		p.voices = 3;
		v1 = p.voice(1); v2 = p.voice(2);
		ch = p.channel;
		this.assertEquals(main.mixer.liveChannels.size, live, "voices = 3 made no channel");
		this.assert(v1.channel === ch and: { v2.channel === ch }, "the voices report pad's channel");
		v1.note("0 2 4 5"); v2.mode = \mono; v2.note("7 5");
		main.play;
		this.waitBars(1);
		this.assert(this.gateNews.size > 0, "(setup) the voices sound (% notes)".format(this.gateNews.size));
		err = this.threw { main.put(key, [TestI8TSynthPlayerFixes.gated, TestI8TSynthPlayerFixes.perc]) };
		this.assert(err.isNil, "i.pad = [..] does not throw (%)".format(err.tryPerform(\errorString)));
		this.assert(main.groups[key].isKindOf(InstrumentGroup), "i.pad is now a group");
		this.assertEquals(this.dotKeys(p), [[], []], "no 'pad.*' node or track left");
		this.assert(main.nodes.values.includes(v1).not and: { main.nodes.values.includes(v2).not }, "i.play can't reach the voices");
		this.assert(v1.playing != true and: { v2.playing != true }, "the voices are stopped");
		this.assert(main.lastWarning.asString.contains("replaced")
			and: { [v1, v2].every {|v| main.lastWarning.asString.contains(v.name.asString) } },
			"one notice, naming the voices: %".format(main.lastWarning));
		this.assert(main.mixer.liveChannels.includes(ch).not and: { ch.getchannelGroup.isNil }, "R32: pad's channel is freed");
		// i.play after the replace reaches every node: a voice left in the nodes would sound again
		main.stop; I8TTestTrapAddr.resetLog; main.play;
		this.waitBars(2);
		this.assertEquals(this.gateNews.size, 0, "no /s_new from a voice after the replace and i.play");
		main.stop;
		// back to an instrument (an R11 the other way): the group and its members go
		main.put(key, TestI8TSynthPlayerFixes.gated);
	}

	// C4, R11 the other way: a group replaced by an instrument drops its members' voices too
	test_c4_r11GroupMembersDropVoices {
		var key, g, m, mk, err;
		keyCount = keyCount + 1; key = ("v" ++ keyCount).asSymbol; created = created.add(key);
		main.put(key, [TestI8TSynthPlayerFixes.gated, TestI8TSynthPlayerFixes.gated]);
		g = main.groups[key];
		m = g.dictionary.values.detect {|x| x.isKindOf(I8TSynthPlayer) };
		mk = (m.name.asString ++ ".1").asSymbol;
		m.voices = 2;
		this.assert(main.nodes[mk] === m.voice(1), "(setup) the member % has voice %".format(m.name, mk));
		err = this.threw { main.put(key, TestI8TSynthPlayerFixes.gated) };
		this.assert(err.isNil, "i.g = <synth> does not throw (%)".format(err.tryPerform(\errorString)));
		this.assert(main.nodes[key].isKindOf(I8TSynthPlayer) and: { main.groups[key].isNil }, "i.g is now an instrument");
		this.assertEquals(this.dotKeys(m), [[], []], "no '%.*' node or track left".format(m.name));
		this.assert(main.lastWarning.asString.contains(mk.asString), "the notice names it: %".format(main.lastWarning));
	}

	// C4, R11: the drop touches only keys the voices own (as the C3 shrink): another node that
	// took 'pad.2' over keeps its node and its track, and keeps playing
	test_c4_dropLeavesAnotherNodesKey {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), key = p.name, k1, k2, other, t;
		p.voices = 3;
		k1 = (key.asString ++ ".1").asSymbol; k2 = (key.asString ++ ".2").asSymbol;
		other = this.newPlayer(TestI8TSynthPlayerFixes.gated);
		main.nodes.removeAt(other.name); main.sequencer.sequencerTracks.removeAt(other.name);
		main.addNode(other, k2);
		created = created.add(k2);
		other.note("0 2 4 5");
		main.play;
		this.waitBars(1);
		t = main.sequencer.sequencerTracks[k2];
		main.put(key, [TestI8TSynthPlayerFixes.gated]);
		this.assert(main.nodes[k1].isNil and: { main.sequencer.sequencerTracks[k1].isNil }, "% (the voice's) is gone".format(k1));
		this.assert(main.nodes[k2] === other and: { main.sequencer.sequencerTracks[k2] === t }, "% keeps the other node and its track".format(k2));
		this.assert(t.playing == true and: { t.parameterTracks[\note].playing == true }, "and its track still plays");
		I8TTestTrapAddr.resetLog;
		this.waitBars(1);
		this.assert(this.gateNews.size >= 1, "it still sounds (% notes)".format(this.gateNews.size));
		main.stop;
		main.put(key, TestI8TSynthPlayerFixes.gated);
	}

	// C4, R11: each dropped voice is stopped once: a mono voice's synth gets one gate-0
	test_c4_dropReleasesMonoVoiceOnce {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), key = p.name, ids;
		p.voices = 3;
		main.play;
		ids = [1, 2].collect {|k|
			var v = p.voice(k);
			v.mode = \mono;
			v.trigger(\note, this.noteEvent(k)); this.goLast;
			v.synth.nodeID
		};
		0.01.wait;
		I8TTestTrapAddr.resetLog;
		main.put(key, [TestI8TSynthPlayerFixes.gated]);
		this.assertEquals(ids.collect {|id| I8TTestTrapAddr.gateOffs.count {|e| e[2][1] == id } }, [1, 1],
			"R11 while playing: one gate-0 per dropped mono voice's synth");
		main.stop;
		main.put(key, TestI8TSynthPlayerFixes.gated);
	}

	// C4, R15: synth player -> Proxy keeps the name, the channel and the track (patterns),
	// and drops the voices (a Proxy has none); Proxy -> synth player has nothing to drop
	test_c4_r15DropsVoicesKeepsNameAndChannel {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), key = p.name, np = this.makeProxy, v1, ch, track, q, err;
		p.voices = 3;
		v1 = p.voice(1);
		v1.note("0 2 4 5"); p.note("0");
		ch = p.channel; track = main.sequencer.sequencerTracks[key];
		main.play;
		this.waitBars(1);
		err = this.threw { main.put(key, np) };
		this.assert(err.isNil, "i.pad = <NodeProxy> does not throw (%)".format(err.tryPerform(\errorString)));
		q = main.nodes[key];
		this.assert(q.isKindOf(Proxy) and: { q.name == key }, "i.pad is a Proxy under the same name");
		this.assert(q.channel === ch and: { main.mixer.liveChannels.includes(ch) }, "R15: with the same, live, channel");
		this.assert(main.sequencer.sequencerTracks[key] === track and: { track.parameterTracks[\note].notNil }, "and the same track and patterns");
		this.assertEquals(this.dotKeys(p), [[], []], "no 'pad.*' node or track left");
		this.assert(v1.playing != true, "the voice is stopped");
		this.assert(main.lastWarning.asString.contains("carried over") and: { main.lastWarning.asString.contains(v1.name.asString) },
			"one notice, naming the voices: %".format(main.lastWarning));
		main.stop; I8TTestTrapAddr.resetLog; main.play;
		this.waitBars(2);
		this.assertEquals(this.gateNews.size, 0, "no /s_new from a voice after the swap and i.play");
		main.stop;
		main.put(key, TestI8TSynthPlayerFixes.gated);
		this.assert(main.nodes[key].isKindOf(I8TSynthPlayer) and: { main.nodes[key].voices == 1 }, "back to a synth: one voice");
		this.assert(main.nodes[key].channel === ch, "still the same channel");
		np.clear;
	}

	// C4 (2): put refuses a key with a '.' (a voice's key); nothing changes. A nil put (a lookup) is main's.
	test_c4_putRefusesDotKeys {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), k1, v1, t1, before, r, err;
		p.voices = 2;
		k1 = (p.name.asString ++ ".1").asSymbol; v1 = p.voice(1); t1 = main.sequencer.sequencerTracks[k1];
		before = [main.nodes.keys.asArray.sort, main.sequencer.sequencerTracks.keys.asArray.sort, main.groups.keys.asArray.sort];
		I8TTestTrapAddr.resetLog;
		err = this.threw { r = main.put(k1, TestI8TSynthPlayerFixes.perc) };
		this.assert(err.isNil and: { r.isNil }, "put('pad.1', <synth>) returns nil and does not throw (%)".format(err.tryPerform(\errorString)));
		this.assert(main.lastWarning.asString.contains(k1.asString) and: { main.lastWarning.asString.contains("'.'") },
			"one warning: %".format(main.lastWarning));
		this.assert(main.nodes[k1] === v1 and: { main.sequencer.sequencerTracks[k1] === t1 } and: { t1.instrument === v1 },
			"the voice keeps its node and track");
		this.assert(v1.synthdef.name.asSymbol == \i8tTestGate, "and pad's synth");
		r = main.put('c4nope.1', [TestI8TSynthPlayerFixes.gated]);
		this.assert(r.isNil, "put('x.1', [..]) is refused too");
		this.assertEquals([main.nodes.keys.asArray.sort, main.sequencer.sequencerTracks.keys.asArray.sort, main.groups.keys.asArray.sort],
			before, "no node, track or group added or removed");
		this.assertEquals(I8TTestTrapAddr.messages.size, 0, "no OSC sent");
		this.assert(main.put(k1, nil) === v1, "put('pad.1', nil) is a lookup, as on main");
		this.assert(main.put('c4nope.1', nil).isNil, "put('x.1', nil): nil, as on main");
	}

	// C4 (3): a group (or instrument) named voices is still a legal name (R8 refuses only I8TMain methods)
	test_c4_groupNamedVoicesAccepted {
		var err;
		created = created.add(\voices);
		err = this.threw { main.voices = [TestI8TSynthPlayerFixes.gated, TestI8TSynthPlayerFixes.perc] };
		this.assert(err.isNil, "i.voices = [..] does not throw (%)".format(err.tryPerform(\errorString)));
		this.assert(main.groups[\voices].isKindOf(InstrumentGroup), "i.voices is a group");
		this.assert(main.voices === main.groups[\voices], "and i.voices reads it back");
		main.voices = TestI8TSynthPlayerFixes.gated;
		this.assert(main.nodes[\voices].isKindOf(I8TSynthPlayer), "i.voices = <synth> is an instrument named voices");
	}

	// C4 (4): a Proxy has no voices: voices / voices = n / voice(k) warn once each and return a
	// do-nothing stand-in (R7), so i.p.voice(1).note("0") neither throws nor makes anything
	test_c4_proxyVoicesStub {
		var np = this.makeProxy, key, q, r, err, before, w;
		keyCount = keyCount + 1; key = ("v" ++ keyCount).asSymbol; created = created.add(key);
		main.put(key, np);
		q = main.nodes[key];
		this.assert(q.isKindOf(Proxy), "(setup) i.p is a Proxy");
		before = [main.nodes.keys.asArray.sort, main.sequencer.sequencerTracks.keys.asArray.sort,
			main.sequencer.sequencerTracks[key].parameterTracks.keys.asArray.sort];
		w = I8TMissing.warnCount;
		err = this.threw { r = q.voices_(2) };
		this.assert(err.isNil and: { r.class.name == \I8TMissing }, "i.p.voices = 2: a stand-in, no throw (%)".format(err.tryPerform(\errorString)));
		this.assert(main.lastWarning.asString.contains("only a synth instrument has voices"), "one warning: %".format(main.lastWarning));
		this.assert(q.parameters.isNil or: { q.parameters[\voices].isNil }, "no proxy control named voices was set");
		main.prWarn("(test mark)");
		err = this.threw { r = q.voice(1).note("0") };
		this.assert(err.isNil and: { r.class.name == \I8TMissing }, "i.p.voice(1).note(\"0\") is absorbed (%)".format(err.tryPerform(\errorString)));
		this.assert(main.lastWarning.asString.contains("voice(1)"), "with one warning: %".format(main.lastWarning));
		this.assertEquals(q.voices.class.name, \I8TMissing, "i.p.voices: a stand-in too");
		this.assertEquals([main.nodes.keys.asArray.sort, main.sequencer.sequencerTracks.keys.asArray.sort,
			main.sequencer.sequencerTracks[key].parameterTracks.keys.asArray.sort], before, "no node, track or pattern made");
		main.put(key, TestI8TSynthPlayerFixes.gated);
		np.clear;
	}

	// C4: set twice == set once (the refused put, the R11 and R15 replaces, the drop itself)
	test_c4_settersTwiceEqualOnce {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), key = p.name, k1, np = this.makeProxy, state, twice;
		state = { [main.nodes.keys.asArray.sort, main.sequencer.sequencerTracks.keys.asArray.sort,
			main.groups.keys.asArray.sort, (main.nodes[key] ? main.groups[key]).class.name] };
		twice = {|label, f|
			var once;
			f.value; once = state.value;
			f.value;
			this.assertEquals(state.value, once, "% twice = once".format(label));
		};
		p.voices = 3;
		k1 = (key.asString ++ ".1").asSymbol;
		twice.("put('pad.1', <synth>)", { main.put(k1, TestI8TSynthPlayerFixes.perc) });
		this.assertEquals(p.prDropVoices.size, 2, "prDropVoices drops 2");
		this.assertEquals(p.prDropVoices, [], "and again: none");
		p.voices = 3;
		twice.("i.pad = <NodeProxy> (R15)", { main.put(key, np) });
		main.put(key, TestI8TSynthPlayerFixes.gated);
		main.nodes[key].voices = 3;
		twice.("i.pad = [..] (R11)", { main.put(key, [TestI8TSynthPlayerFixes.gated]) });
		main.put(key, TestI8TSynthPlayerFixes.gated);
		np.clear;
	}

	// C4 "feature untouched == main" pin: an instrument without voices is replaced (R11 both
	// ways, R15 both ways) and refused (R8, a dotted key) with main's notices, state and OSC
	// commands. Ids differ by test order, so only the command of each message is kept.
	untouchedReplace {|key|
		var np = this.makeProxy, log = List.new, mark, norm;
		norm = {|x| x !? { x.asString.replace(key.asString, "K") } };
		mark = {|label|
			var item = main.nodes[key] ? main.groups[key];
			log.add([label, norm.(main.lastWarning), item.class.name,
				main.sequencer.sequencerTracks[key] !? {|t| t.parameterTracks.keys.asArray.sort },
				I8TTestTrapAddr.messages.collect {|e| e[2][0].asString }]);
			I8TTestTrapAddr.resetLog; main.prWarn("(test mark)");
		};
		I8TTestTrapAddr.resetLog; main.prWarn("(test mark)");
		main.put(key, TestI8TSynthPlayerFixes.gated); main.nodes[key].note("0 2"); mark.(\synth);
		main.put(key, [TestI8TSynthPlayerFixes.gated, TestI8TSynthPlayerFixes.perc]); mark.(\r11ToGroup);
		main.put(key, TestI8TSynthPlayerFixes.gated); main.nodes[key].note("0 2"); mark.(\r11ToSynth);
		main.put(key, np); mark.(\r15ToProxy);
		main.put(key, TestI8TSynthPlayerFixes.gated); mark.(\r15ToSynth);
		main.put(\play, TestI8TSynthPlayerFixes.gated); mark.(\r8);
		main.put(key, nil); mark.(\lookup);
		np.clear;
		^log
	}
	// captured 2026-11-28 by running untouchedReplace on 9efb787's Classes (git archive into a
	// scratch tree, headless sclang, I8T_TEST=c4_). [label, the step's notice (key as K; "(test
	// mark)": none), node or group class, track's pattern keys, OSC command of each message].
	// chores (e), 12-05: one more "11" after each new player's channel: the /n_free of the
	// group of its own that the channel took over (I8TMain:prAddChannel), measured on that tree.
	*untouchedReplaceGolden {
		^[
			[ 'synth', "(test mark)", 'I8TSynthPlayer', [ 'note' ], [ "21", "21", "9", "9", "9", "9", "9", "9", "11" ] ],
			[ 'r11ToGroup', "INSTRUMENT: i.K was an instrument and is replaced by a group; the old one is stopped and its patterns are not carried", 'InstrumentGroup', [  ], [ "21", "21", "9", "9", "9", "9", "9", "9", "11", "21", "21", "9", "9", "9", "9", "9", "9", "11", "21", "9", "9", "9", "9", "9", "9", "15", "15", "11", "11", "11", "11", "11", "11", "11" ] ],
			[ 'r11ToSynth', "INSTRUMENT: i.K was a group and is replaced by an instrument; the old one is stopped and its patterns are not carried", 'I8TSynthPlayer', [ 'note' ], [ "21", "21", "9", "9", "9", "9", "9", "9", "11", "11", "11", "11", "11", "11", "11", "11", "11", "11", "11", "11", "11", "11", "11" ] ],
			[ 'r15ToProxy', "INSTRUMENT: i.K is now a Proxy (was a I8TSynthPlayer); patterns carried over", 'Proxy', [ 'note' ], [  ] ],
			[ 'r15ToSynth', "INSTRUMENT: i.K is now a I8TSynthPlayer (was a Proxy); patterns carried over", 'I8TSynthPlayer', [ 'note' ], [ "21", "11" ] ],
			[ 'r8', "INSTRUMENT: 'play' is reserved (i.play is an INSTRUMENT method). Choose another name for the instrument.", 'I8TSynthPlayer', [ 'note' ], [  ] ],
			[ 'lookup', "(test mark)", 'I8TSynthPlayer', [ 'note' ], [  ] ]
		]
	}
	test_c4_untouchedReplaceAsMain {
		var key, got;
		keyCount = keyCount + 1; key = ("v" ++ keyCount).asSymbol; created = created.add(key);
		got = this.untouchedReplace(key).asArray;
		this.assertEquals(got, this.class.untouchedReplaceGolden, "replace without voices: as on main");
	}

	// ---------------------------------------------------------------- chores (d)
	// chores (d): i.free(i.pad) drops pad's voices with it, as C4 does on a replace. On main
	// (48a1efb) 'pad.1', 'pad.2' stayed in the nodes with their tracks, and i.play played them
	// again (measured 12-05, fake server). Each voice is stopped once (a mono voice: one gate-0).
	test_d_freeDropsVoices {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), key = p.name, v1, v2, id, err;
		p.voices = 3;
		v1 = p.voice(1); v2 = p.voice(2);
		v1.note("0 2 4 5");
		main.play;
		v2.mode = \mono;
		v2.trigger(\note, this.noteEvent(7)); this.goLast;
		id = v2.synth.nodeID;
		this.waitBars(1);
		this.assert(this.gateNews.size > 0, "(setup) the voices sound (% notes)".format(this.gateNews.size));
		I8TTestTrapAddr.resetLog;
		err = this.threw { main.free(p) };
		this.assert(err.isNil, "i.free(i.pad) does not throw (%)".format(err.tryPerform(\errorString)));
		this.assert(main.nodes[key].isNil and: { main.sequencer.sequencerTracks[key].isNil }, "pad's node and track are gone, as on main");
		this.assertEquals(this.dotKeys(p), [[], []], "no 'pad.*' node or track left");
		this.assert(main.nodes.values.includes(v1).not and: { main.nodes.values.includes(v2).not }, "i.play can't reach the voices");
		this.assert(v1.playing != true and: { v2.playing != true }, "the voices are stopped");
		this.assertEquals(I8TTestTrapAddr.gateOffs.count {|e| e[2][1] == id }, 1, "the mono voice's synth gets one gate-0");
		this.assertEquals(p.voices, 1, "pad keeps no voice");
		main.stop; I8TTestTrapAddr.resetLog; main.play;
		this.waitBars(2);
		this.assertEquals(this.gateNews.size, 0, "no /s_new from a voice after the free and i.play");
		main.stop;
	}

	// a group under a fresh key with 3 members; member 2 gets voices = 2 and voice 1 a pattern.
	// Returns [key, group, member 2, its voice 1]
	dGroupWithVoices {
		var key, g, m, v;
		keyCount = keyCount + 1; key = ("v" ++ keyCount).asSymbol; created = created.add(key);
		main.put(key, [TestI8TSynthPlayerFixes.gated, TestI8TSynthPlayerFixes.gated, TestI8TSynthPlayerFixes.gated]);
		g = main.groups[key];
		m = g.dictionary[2];
		m.voices = 2;
		v = m.voice(1);
		v.note("0 2 4 5");
		^[key, g, m, v]
	}

	// chores (d): a group update that leaves a member out keeps it in the nodes, stopped and
	// marked removed, so it comes back with its patterns (main). Its voices follow it: they stay
	// with it, stopped, i.play does not restart them while it is out, and they play again when it
	// is put back. On main (48a1efb) i.play restarted 'g_2.1' while g_2 stayed stopped (measured).
	test_d_groupUpdateLeftOutVoicesStayStopped {
		var key, g, m, v, err, trackOf;
		#key, g, m, v = this.dGroupWithVoices;
		trackOf = {|n| main.sequencer.sequencerTracks[n.name] };
		main.play;
		this.waitBars(1);
		this.assert(this.gateNews.size > 0, "(setup) the voice sounds (% notes)".format(this.gateNews.size));
		err = this.threw { main.put(key, [TestI8TSynthPlayerFixes.gated, TestI8TSynthPlayerFixes.gated]) };
		this.assert(err.isNil, "i.g = [a, b] does not throw (%)".format(err.tryPerform(\errorString)));
		this.assert(g.removedKeys.includes(2) and: { main.nodes[m.name] === m }, "(as main) the member is marked removed and kept");
		this.assert(main.nodes[v.name] === v and: { trackOf.(v).notNil } and: { trackOf.(v).parameterTracks[\note].notNil },
			"its voice stays with it, with its track and pattern");
		this.assert(trackOf.(v).playing != true, "and is stopped");
		main.stop; I8TTestTrapAddr.resetLog; main.play;
		this.waitBars(2);
		this.assert(trackOf.(v).playing != true, "i.play does not restart the left-out member's voice");
		this.assertEquals(this.gateNews.size, 0, "no /s_new from it after i.play");
		this.assert(trackOf.(m).playing != true, "(as main) nor the member");
		// put back: the member and its voice play again
		main.put(key, [TestI8TSynthPlayerFixes.gated, TestI8TSynthPlayerFixes.gated, TestI8TSynthPlayerFixes.gated]);
		this.assert(g.removedKeys.includes(2).not and: { m.voice(1) === v }, "member 2 is back, with its voice");
		I8TTestTrapAddr.resetLog;
		this.waitBars(2);
		this.assert(trackOf.(v).playing == true, "the voice plays again");
		this.assert(this.gateNews.size > 0, "and sounds (% notes)".format(this.gateNews.size));
		main.stop;
		// R11 back to an instrument: the members and their voices go (C4)
		main.put(key, TestI8TSynthPlayerFixes.gated);
		this.assert(main.nodes[v.name].isNil, "(cleanup) R11 dropped the voice");
	}

	// chores (d): i.restore after a clear taken while the voice played does not restart a voice
	// whose member a group update left out meanwhile (named and unnamed snapshots)
	test_d_restoreSkipsLeftOutMembersVoices {
		var key, g, m, v, trackOf;
		#key, g, m, v = this.dGroupWithVoices;
		trackOf = {|n| main.sequencer.sequencerTracks[n.name] };
		// unnamed first: a named snapshot holding the voice keeps it out of a later unnamed one
		[nil, \dsnap].do {|name|
			main.put(key, [TestI8TSynthPlayerFixes.gated, TestI8TSynthPlayerFixes.gated, TestI8TSynthPlayerFixes.gated]);
			main.play;
			this.waitBars(1);
			this.assert(trackOf.(v).playing == true, "(setup %) the voice plays".format(name));
			main.clear(name, true);
			main.put(key, [TestI8TSynthPlayerFixes.gated, TestI8TSynthPlayerFixes.gated]);
			main.restore(name, true);
			this.assert(trackOf.(v).playing != true, "restore(%) does not restart the left-out member's voice".format(name.cs));
			this.assert(trackOf.(m).playing != true, "(as main) nor the member (%)".format(name.cs));
			main.stop;
		};
		main.data.storage !? {|st| st.removeAt(\dsnap) };
		main.put(key, TestI8TSynthPlayerFixes.gated);
	}

	// chores (d): set twice == set once (free, the group update)
	test_d_twiceEqualsOnce {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), key, g, m, v, state, once;
		p.voices = 3;
		main.free(p);
		once = [main.nodes.keys.asArray.sort, main.sequencer.sequencerTracks.keys.asArray.sort];
		main.free(p);
		this.assertEquals([main.nodes.keys.asArray.sort, main.sequencer.sequencerTracks.keys.asArray.sort], once, "free twice = once");
		#key, g, m, v = this.dGroupWithVoices;
		main.play;
		state = { [main.nodes.keys.asArray.sort, main.sequencer.sequencerTracks.keys.asArray.sort, g.removedKeys.asArray,
			[m, v].collect {|n| main.sequencer.sequencerTracks[n.name].playing == true }] };
		main.put(key, [TestI8TSynthPlayerFixes.gated, TestI8TSynthPlayerFixes.gated]);
		once = state.value;
		main.put(key, [TestI8TSynthPlayerFixes.gated, TestI8TSynthPlayerFixes.gated]);
		this.assertEquals(state.value, once, "the update twice = once");
		main.stop;
		main.put(key, TestI8TSynthPlayerFixes.gated);
	}

	// chores (d) "feature untouched == main" pin: without voices, free and a group update (with
	// i.stop / i.play after it, and the member put back) give main's notices, state and OSC
	// commands. Keys are normalized to K; ids are dropped (they differ by test order).
	untouchedFreeUpdate {|key|
		var log = List.new, mark, norm, under;
		norm = {|x| x !? { x.asString.replace(key.asString, "K") } };
		under = {|keys| keys.asArray.select {|k| k.asString.beginsWith(key.asString) }.collect(norm).sort };
		mark = {|label|
			log.add([label, norm.(main.lastWarning), under.(main.nodes.keys), under.(main.sequencer.sequencerTracks.keys),
				under.(main.sequencer.sequencerTracks.keys.select {|k| main.sequencer.sequencerTracks[k].playing == true }),
				main.groups[key] !? {|g| g.removedKeys.asArray.sort },
				I8TTestTrapAddr.messages.collect {|e| e[2][0].asString }]);
			I8TTestTrapAddr.resetLog; main.prWarn("(test mark)");
		};
		I8TTestTrapAddr.resetLog; main.prWarn("(test mark)");
		main.put(key, TestI8TSynthPlayerFixes.gated); main.nodes[key].note("0 2"); mark.(\synth);
		main.free(main.nodes[key]); mark.(\free);
		main.put(key, [TestI8TSynthPlayerFixes.gated, TestI8TSynthPlayerFixes.gated, TestI8TSynthPlayerFixes.gated]); mark.(\group);
		main.put(key, [TestI8TSynthPlayerFixes.gated, TestI8TSynthPlayerFixes.gated]); mark.(\update);
		main.stop; main.play; mark.(\play);
		main.put(key, [TestI8TSynthPlayerFixes.gated, TestI8TSynthPlayerFixes.gated, TestI8TSynthPlayerFixes.gated]); mark.(\readd);
		main.stop;
		main.put(key, TestI8TSynthPlayerFixes.gated);
		^log
	}
	// captured 2026-12-05 by running untouchedFreeUpdate on 48a1efb Classes (the tree without the
	// (d) fix, headless sclang, I8T_TEST=test_d_). [label, notice ("(test mark)": none), node keys,
	// track keys, playing track keys, removed member keys, OSC command of each message].
	*untouchedFreeUpdateGolden {
		^[ [ 'synth', "(test mark)", [ "K" ], [ "K" ], [ "K" ], nil, [ "21", "21", "9", "9", "9", "9", "9", "9", "11" ] ], [ 'free', "(test mark)", [  ], [  ], [  ], nil, [  ] ], [ 'group', "(test mark)", [ "K_0", "K_1", "K_2" ], [ "K", "K_0", "K_1", "K_2" ], [ "K", "K_0", "K_1", "K_2" ], [  ], [ "21", "21", "9", "9", "9", "9", "9", "9", "11", "21", "21", "9", "9", "9", "9", "9", "9", "11", "21", "21", "9", "9", "9", "9", "9", "9", "11", "21", "9", "9", "9", "9", "9", "9", "15", "15", "15" ] ], [ 'update', "(test mark)", [ "K_0", "K_1", "K_2" ], [ "K", "K_0", "K_1", "K_2" ], [ "K", "K_0", "K_1" ], [ 2 ], [ "15", "15", "15" ] ], [ 'play', "(test mark)", [ "K_0", "K_1", "K_2" ], [ "K", "K_0", "K_1", "K_2" ], [ "K_0", "K_1" ], [ 2 ], [  ] ], [ 'readd', "(test mark)", [ "K_0", "K_1", "K_2" ], [ "K", "K_0", "K_1", "K_2" ], [ "K_0", "K_1", "K_2" ], [  ], [ "15", "15", "15" ] ] ]
	}
	test_d_untouchedFreeUpdateAsMain {
		var key, got;
		keyCount = keyCount + 1; key = ("v" ++ keyCount).asSymbol; created = created.add(key);
		got = this.untouchedFreeUpdate(key).asArray;
		this.assertEquals(got, this.class.untouchedFreeUpdateGolden, "free and group update without voices: as on main");
	}

	// ---------------------------------------------------------------- pre-existing bug 1
	// getPolyGateBeats: `gateDuration.isNil || (gateDuration.asFloat <= 0)` evaluates both sides,
	// so a note with no duration (nil.asFloat) threw before the 0.25 default was taken
	test_bug1_noDurationNoteDoesNotThrow {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), cases;
		cases = [
			["no duration key", (val: 0, amplitude: 0.5)],
			["duration 0", (val: 0, amplitude: 0.5, duration: 0)]
		];
		p.voices = 2;
		[p, p.voice(1)].do {|who, w|
			cases.do {|c|
				var r;
				I8TTestTrapAddr.resetLog;
				r = I8TGuard.run({ who.trigger(\note, c[1]) });
				this.assert(r[1].isNil, "voice %, %: trigger does not throw (%)".format(w, c[0], r[1].tryPerform(\errorString)));
				this.assertEquals(this.cmds(9, "/s_new").size, 1, "voice %, %: one /s_new".format(w, c[0]));
			};
		};
		this.assertFloatEquals((I8TGuard.run({ p.getPolyGateBeats((val: 0)) })[0] ? -1), 0.25 * 0.98, "no duration: the 0.25-beat default x legato 0.98", 1e-9);
		this.assertFloatEquals((I8TGuard.run({ p.getPolyGateBeats(nil) })[0] ? -1), 0.25 * 0.98, "no event: the same default", 1e-9);
	}

	// bug 1 "untouched == main" pin: with a duration, the gate length is what main computes
	// (duration or gateDuration, x event legato, else the synth's legato, else 0.98; at least 0.01)
	test_bug1_withDurationAsMain {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated);
		this.assertFloatEquals(p.getPolyGateBeats((duration: 1)), 0.98, "duration 1", 1e-9);
		this.assertFloatEquals(p.getPolyGateBeats((duration: 1, gateDuration: 0.5)), 0.49, "gateDuration wins", 1e-9);
		this.assertFloatEquals(p.getPolyGateBeats((duration: "0.5")), 0.49, "a String duration is read as a number", 1e-9);
		this.assertFloatEquals(p.getPolyGateBeats((duration: -1)), 0.25 * 0.98, "a negative duration takes the default", 1e-9);
		this.assertFloatEquals(p.getPolyGateBeats((duration: 2, legato: 0.5)), 1.0, "event legato", 1e-9);
		this.assertFloatEquals(p.getPolyGateBeats((duration: 0.001, legato: 0.1)), 0.01, "at least 0.01", 1e-9);
	}

	// ---------------------------------------------------------------- pre-existing bug 2
	// mono reused a \trigger synth: the \trigger step wrote its synth into the mono line's
	// slot, so the held mono synth was never released and the next note slid the trigger synth
	nodeOfLastNew { ^I8TTestTrapAddr.sNews.last !? {|e| e[2][2] } }
	setsTo {|id| ^I8TTestTrapAddr.nSets.select {|e| e[2][1] == id } }

	test_bug2_monoTriggerKeepsMonoLine {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), line, trig;
		p.mode = \mono;
		p.trigger(\note, this.noteEvent(0)); this.goLast;
		line = this.nodeOfLastNew;
		p.trigger(\trigger, (val: 1, duration: 0.25)); this.goLast;
		trig = this.nodeOfLastNew;
		this.assert(trig != line, "the trigger makes its own synth");
		I8TTestTrapAddr.resetLog;
		p.trigger(\note, this.noteEvent(4));
		this.assertEquals(this.cmds(9, "/s_new").size, 0, "the next mono note makes no synth");
		this.assert(this.setsTo(line).any {|e| e[2].includes(\freq) }, "it slides the mono line (freq to node %)".format(line));
		this.assertEquals(this.setsTo(trig).size, 0, "and leaves the trigger synth alone");
		I8TTestTrapAddr.resetLog;
		// mono tracks pressed keys: both notes need their note-off before the line is released
		[0, 4].do {|k| p.trigger(\note, (val: k, amplitude: 0, duration: 0.25)) };
		this.assert(I8TTestTrapAddr.gateOffs.any {|e| e[2][1] == line }, "the note-offs release the mono line");
		p.mode = \poly;
	}

	// review LOW on 82f3f92: a \trigger step with no synthdef makes no node (createSynth only
	// warns), so the mono line is not taken for the trigger's synth: it is not released, and
	// the next mono note still slides it. Whole-bar wait, no sub-bar timing pinned.
	test_bug2_nilSynthdefTriggerKeepsMonoLine {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), line, def = p.synthdef;
		p.mode = \mono;
		p.trigger(\note, this.noteEvent(0)); this.goLast;
		line = this.nodeOfLastNew;
		I8TTestTrapAddr.resetLog;
		p.prFollowSynthdef(nil);
		"@@NILTRIG-BEGIN".postln;
		p.trigger(\trigger, (val: 1, duration: 0.25));
		"@@NILTRIG-END".postln;
		p.prFollowSynthdef(def);
		this.assertEquals(this.cmds(9, "/s_new").size, 0, "a trigger with no synthdef makes no synth");
		this.waitBars(1);
		this.assertEquals(I8TTestTrapAddr.gateOffs.count {|e| e[2][1] == line }, 0, "the mono line gets no gate-0");
		I8TTestTrapAddr.resetLog;
		p.trigger(\note, this.noteEvent(4));
		this.assertEquals(this.cmds(9, "/s_new").size, 0, "the next mono note makes no synth");
		this.assert(this.setsTo(line).any {|e| e[2].includes(\freq) }, "it slides the mono line (node %)".format(line));
		[0, 4].do {|k| p.trigger(\note, (val: k, amplitude: 0, duration: 0.25)) };
		p.mode = \poly;
	}

	// a gated \trigger synth made in mono gets its release, as in poly (no stuck synth);
	// whole-bar wait, no sub-bar timing pinned
	test_bug2_monoTriggerIsReleased {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), trig;
		p.mode = \mono;
		I8TTestTrapAddr.resetLog;
		p.trigger(\trigger, (val: 1, duration: 0.25)); this.goLast;
		trig = this.nodeOfLastNew;
		this.waitBars(1);
		this.assert(I8TTestTrapAddr.gateOffs.any {|e| e[2][1] == trig }, "the trigger synth % is released".format(trig));
		p.mode = \poly;
	}

	// a \trigger synth left from poly is not adopted by the first mono note
	test_bug2_monoAfterPolyTriggerMakesOwnLine {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), trig;
		p.trigger(\trigger, (val: 1, duration: 0.25)); this.goLast;
		trig = this.nodeOfLastNew;
		p.mode = \mono;
		I8TTestTrapAddr.resetLog;
		p.trigger(\note, this.noteEvent(0));
		this.assertEquals(this.cmds(9, "/s_new").size, 1, "the first mono note makes its own synth");
		this.assertEquals(this.setsTo(trig).size, 0, "and does not set the trigger synth");
		p.mode = \poly;
	}

	// bug 2 "untouched == main" pin: a mono line with no \trigger step sends what main's
	// library (79080b7's I8TSynthPlayer) sends. Node IDs as their creation order (\n0, ...)
	monoScript {|p|
		var ids = IdentityDictionary.new, norm;
		I8TTestTrapAddr.resetLog;
		p.mode = \mono;
		p.trigger(\note, this.noteEvent(0)); this.goLast;
		p.trigger(\note, this.noteEvent(4));
		p.cutoff = 600;
		[0, 4].do {|k| p.trigger(\note, (val: k, amplitude: 0, duration: 0.25)) };
		p.trigger(\note, this.noteEvent(7)); this.goLast;
		p.stop;
		p.mode = \poly;
		norm = {|x|
			case
			{ x.isKindOf(Integer) and: { x == p.group.nodeID } } { \g }
			{ x.isKindOf(Integer) and: { ids[x].notNil } } { ids[x] }
			{ x.isKindOf(Float) } { ("f" ++ x.round(0.0001).asString).asSymbol }
			{ x.isKindOf(String) } { x.asSymbol }
			{ x }
		};
		^I8TTestTrapAddr.messages.collect {|e|
			var m = e[2].copy;
			if( I8TTestTrapAddr.isCmd(m, 9, "/s_new") ) { ids[m[2]] = ("n" ++ ids.size).asSymbol };
			this.normOut(m, norm, p.outbus.index)
		}.asArray
	}
	// captured 2026-11-28 on a git archive of 79080b7 (the class before the bug 2 fix); the
	// bug 2 class sent the same list. Bug 3 then removed one message (marked below)
	*monoGolden {
		^[
			[ 9, 'i8tTestGate', 'n0', 0, 'g', 't_trig', 1, 'freq', 'f130.8128', 'note', 48, 'amp', 'f0.5', 'rel', nil, 'legato', 0, 'out', 'out' ],
			[ 15, 'n0', 'amp', 'f0.5' ],
			[ 15, 'n0', 'gate', 1 ],
			// bug 3 fix: the glide's [ 15, 'n0', 'legato', nil ] is gone (i8tTestGate has no legato control)
			[ 15, 'n0', 'freq', 'f164.8138' ],
			[ 15, 'n0', 'cutoff', 600 ],
			[ 15, 'n0', 'gate', 0 ],
			[ 15, 'n0', 'amp', 'f0.5' ],
			[ 15, 'n0', 'gate', 1 ],
			[ 15, 'n0', 'legato', 0 ],
			[ 15, 'n0', 'freq', 'f195.9977' ],
			[ 15, 'n0', 'gate', 0 ]
		]
	}
	test_bug2_monoWithoutTriggerAsMain {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated);
		this.assertEquals(this.monoScript(p), this.class.monoGolden, "mono without a trigger: as on main");
	}

	// ---------------------------------------------------------------- pre-existing bug 3
	// mono glide (a note while another key is held) sent `legato` = the instrument's legato
	// parameter, nil when it was never set. Now: that parameter, else the synth's own
	// default, and no legato n_set when the synth has no legato control
	*glide {
		if( glideDef.isNil ) {
			TestI8TSynthPlayerFixes.setupMain;
			glideDef = SynthDef(\i8tTestGlide, {|out=0, freq=440, amp=0.1, gate=1, legato=0.3|
				Out.ar(out, Saw.ar(Lag2.kr(freq, legato)) * EnvGen.kr(Env.asr(0.01, 1, 0.1), gate, doneAction: 2) * amp ! 2)
			});
			glideDef.add;
		};
		^glideDef
	}
	legatoSetsTo {|id| ^this.setsTo(id).select {|e| e[2].includes(\legato) }.collect {|e| this.argOf(e[2], \legato) } }

	test_bug3_monoGlideSendsALegato {
		var p = this.newPlayer(this.class.glide), line, q, qline;
		p.mode = \mono;
		p.trigger(\note, this.noteEvent(0)); this.goLast;
		line = this.nodeOfLastNew;
		I8TTestTrapAddr.resetLog;
		p.trigger(\note, this.noteEvent(4));   // key 0 still held: a glide
		this.assertEquals(this.legatoSetsTo(line), [0.3], "the glide sends the synth's default legato 0.3, not nil");
		// a synth without a legato control: no legato message at the glide
		q = this.newPlayer(TestI8TSynthPlayerFixes.gated);
		q.mode = \mono;
		q.trigger(\note, this.noteEvent(0)); this.goLast;
		qline = this.nodeOfLastNew;
		I8TTestTrapAddr.resetLog;
		q.trigger(\note, this.noteEvent(4));
		this.assertEquals(this.legatoSetsTo(qline), [], "no legato control: no legato n_set (was nil)");
		this.assert(this.setsTo(qline).any {|e| e[2].includes(\freq) }, "and the glide still slides freq");
		[p, q].do {|x| x.mode = \poly };
	}

	// bug 3 "untouched == main" pin: with legato set on the instrument, the mono line sends
	// what main sends (captured on 82f3f92's class)
	// captured 2026-11-28 on a git archive of 82f3f92 (the class before the bug 3 fix);
	// the fixed class sends the same list (measured the same day)
	*monoLegatoGolden {
		^[
			[ 9, 'i8tTestGlide', 'n0', 0, 'g', 't_trig', 1, 'freq', 'f130.8128', 'note', 48, 'amp', 'f0.5', 'rel', nil, 'legato', 0, 'out', 'out', 'legato', 'f0.1' ],
			[ 15, 'n0', 'amp', 'f0.5' ],
			[ 15, 'n0', 'gate', 1 ],
			[ 15, 'n0', 'legato', 'f0.1' ],
			[ 15, 'n0', 'freq', 'f164.8138' ],
			[ 15, 'n0', 'cutoff', 600 ],
			[ 15, 'n0', 'gate', 0 ],
			[ 15, 'n0', 'amp', 'f0.5' ],
			[ 15, 'n0', 'gate', 1 ],
			[ 15, 'n0', 'legato', 0 ],
			[ 15, 'n0', 'freq', 'f195.9977' ],
			[ 15, 'n0', 'gate', 0 ]
		]
	}
	test_bug3_monoWithLegatoSetAsMain {
		var p = this.newPlayer(this.class.glide);
		p.legato = 0.1;
		this.assertEquals(this.monoScript(p), this.class.monoLegatoGolden, "mono with legato = 0.1: as on main");
	}

	// p2c (R51-B, coordinator call 11-28): after Cmd-., i.play restores only what was playing. A voice
	// stopped (or paused) by hand while panicked stays stopped, as a plain instrument q does. Before the
	// fix the fall-through i.play (i.stop before Cmd-., or Cmd-. then i.stop) played its parent, and the
	// parent passed the play on to it (reviewer on 9efb787: voice 2 played 8 notes, q 0).
	// Each instrument has its own pitch; notes are counted by /s_new freq over the 2 bars after the calls.
	test_p2c_handStoppedVoiceStaysStoppedAfterPanic {
		var p = this.newPlayer(TestI8TSynthPlayerFixes.gated), q = this.newPlayer(TestI8TSynthPlayerFixes.gated);
		var v1, v2, insts, freqs, count, tempo = main.tempo, run, got;
		p.voices = 3;
		v1 = p.voice(1); v2 = p.voice(2);
		insts = [q, p, v1, v2];
		freqs = insts.collect {|i, k| this.newArg(\freq, { i.trigger(\note, this.noteEvent(k * 5)) }) };
		this.assert(freqs.asSet.size == 4 and: { freqs.every(_.notNil) }, "four distinct pitches %".format(freqs));
		insts.do {|i, k| i.note(Array.fill(4, k * 5).join(" ")) };
		main.stop;
		main.tempo = 240;
		count = { insts.collect {|i, k| this.gateNews.count {|e| this.argOf(e[2], \freq) == freqs[k] } } };
		// fresh: from a stopped session, play 1 bar first; f: the calls; returns [q, pad, pad.1, pad.2]
		run = {|fresh, f|
			if( fresh ) { main.stop; 0.01.wait; main.play; this.waitBars(1) };
			I8TTestTrapAddr.resetLog;
			f.value;
			this.waitBars(2);
			count.value
		};
		// voice 2 and q are stopped (or paused) by hand while panicked: both stay silent, the others play
		[
			["i.stop; Cmd-.; stop by hand; i.play", { main.stop; main.cmdPeriod; v2.stop; q.stop; main.play }],
			["Cmd-.; i.stop; stop by hand; i.play", { main.cmdPeriod; main.stop; v2.stop; q.stop; main.play }],
			["i.stop; Cmd-.; pause by hand; i.play", { main.stop; main.cmdPeriod; v2.pause; q.pause; main.play }],
			["Cmd-.; stop by hand; i.play (resume path)", { main.cmdPeriod; v2.stop; q.stop; main.play }]
		].do {|c|
			got = run.(true, c[1]);
			this.assertEquals([got[0], got[3]], [0, 0], "%: q and pad.2 stay silent, as q (%)".format(c[0], got));
			this.assert(got[1] > 0 and: { got[1] == got[2] }, "%: pad and pad.1 play (%)".format(c[0], got));
		};
		// the hand stop holds for that one i.play only: Cmd-.; i.stop; i.play later plays every node
		got = run.(false, { main.cmdPeriod; main.stop; main.play });
		this.assert(got.every {|n| n == got[0] } and: { got[0] > 0 }, "a later Cmd-.; i.stop; i.play plays pad.2 as q (%)".format(got));
		// a hand play of the parent while panicked reaches voice 2, as q.play plays q
		got = run.(true, { main.stop; main.cmdPeriod; v2.stop; q.stop; p.play; q.play; main.play });
		this.assert(got.every {|n| n == got[0] } and: { got[0] > 0 }, "stop by hand, pad.play while panicked, i.play: pad.2 plays as q (%)".format(got));
		// after the i.play, pad.play reaches the hand-stopped voice 2 as q.play plays q
		run.(true, { main.stop; main.cmdPeriod; v2.stop; q.stop; main.play });
		got = run.(false, { p.play; q.play });
		this.assert(got[3] > 0 and: { got[3] == got[0] }, "then pad.play plays pad.2 as q.play plays q (%)".format(got));
		if( main.sequencer.isPanicked == true ) { main.play };
		main.stop;
		main.tempo = tempo;
	}
}
