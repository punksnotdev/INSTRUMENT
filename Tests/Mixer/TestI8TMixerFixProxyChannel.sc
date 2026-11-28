// L13(d) (round 2026-11-27, lane 2): Proxies on mixer channels, LAZY. SYSTEM's rule (quoted):
// "a channel is created only on the first send/connect/non-preset fx/i.x.channel; INSTRUMENT
// internal reads must not trigger it." Once it exists, the proxy's audio (its monitor) plays
// into the channel's inbus, at the head of the channel's group, as a synth instrument's synths do.
// Also old item 4b: a Proxy that took over a synth's channel (R15) now plays through it.
// Judged from the OSC the fake server logged (I8TMixerTestTrapAddr).
TestI8TMixerFixProxyChannel : I8TMixerTestCase {
	var proxies;

	tearDown {
		(proxies ? []).do {|p| p.clear };
		proxies = nil;
		super.tearDown;
	}

	makeProxy {
		var p = NodeProxy.audio(main.server, 2);
		p.source = { SinOsc.ar(\freq.kr(440)) * \amp.kr(0.1) };
		proxies = proxies.add(p);
		^p
	}

	// what a channel costs: live channels, audio bus channels, /g_new + /s_new logged since reset
	counts {
		^[
			main.mixer.liveChannels.size,
			I8TMixerTestEnv.busChannels,
			I8TMixerTestTrapAddr.gNews.size + I8TMixerTestTrapAddr.sNews.size
		]
	}

	// /s_new of the monitor's link synths ("system_link_audio_<n>"): [out, groupID] each
	linkNews {
		^I8TMixerTestTrapAddr.sNews.select {|m| m[1].asString.beginsWith("system_link_audio") }
			.collect {|m| var a = m.drop(5).clump(2), o = a.detect {|p| p[0].asString == "out" }; [o !? { o[1] }, m[4]] }
	}

	// /g_new placements logged: [id, addAction, target] each
	groupNews {
		var out = List.new;
		I8TMixerTestTrapAddr.gNews.do {|m| m.drop(1).clump(3).do {|t| out.add(t) } };
		^out
	}

	// the last placement the OSC since reset gave each group: id -> [addAction, target]
	// (/g_new, /p_new; /g_head is [0, group], /g_tail [1, group])
	placements {
		var out = IdentityDictionary.new, is = {|m, n, c| I8TMixerTestTrapAddr.isCmd(m, n, c) };
		I8TMixerTestTrapAddr.messages.do {|m|
			case
			{ is.(m, 21, "/g_new") or: { is.(m, 63, "/p_new") } } { m.drop(1).clump(3).do {|t| out[t[0]] = [t[1], t[2]] } }
			{ is.(m, 22, "/g_head") } { m.drop(1).clump(2).do {|t| out[t[1]] = [0, t[0]] } }
			{ is.(m, 23, "/g_tail") } { m.drop(1).clump(2).do {|t| out[t[1]] = [1, t[0]] } };
		};
		^out
	}

	// every out value the OSC since reset gave link synths of group gid or any /n_set "out"
	outsSent {|gid|
		var outs = Set.new;
		this.linkNews.do {|l| if( l[1] == gid ) { outs.add(l[0]) } };
		I8TMixerTestTrapAddr.nSets.do {|m| m.drop(2).clump(2).do {|p| if( p[0].asString == "out" ) { outs.add(p[1]) } } };
		^outs
	}

	// px's monitor plays into ch's inbus (both sides) from a group the OSC put at the head of
	// the channel's group (made there, or moved there: MED-1)
	assertPlaysInto {|ch, label, px|
		var mon = px.proxy.monitor, in = Set[ch.inbus.index, ch.inbus.index + 1], gid;
		this.assert(mon.notNil and: { mon.isPlaying }, "%: the monitor plays".format(label));
		if( mon.isNil or: { mon.group.isNil } ) { ^this };
		gid = mon.group.nodeID;
		this.assertEquals(this.placements[gid], [0, ch.getchannelGroup.nodeID],
			"%: its group is at the head of the channel's group".format(label));
		this.assertEquals(mon.outs.flat.asSet, in, "%: it writes the channel's inbus (%)".format(label, ch.inbus.index));
		this.assert(in.isSubsetOf(this.outsSent(gid)), "%: the server was told so (got %)".format(label, this.outsSent(gid)));
	}

	// px's monitor writes bus 0 / 1 again, from the default group (where a bare play puts it)
	assertBackOnBus0 {|px, label|
		var mon = px.proxy.monitor, gid;
		this.assert(mon.notNil and: { mon.isPlaying }, "%: the monitor plays".format(label));
		if( mon.isNil or: { mon.group.isNil } ) { ^this };
		gid = mon.group.nodeID;
		this.assertEquals(this.placements[gid] !? {|pl| pl[1] }, main.server.defaultGroup.nodeID,
			"%: its group is in the default group".format(label));
		this.assertEquals(mon.outs.flat.asSet, Set[0, 1], "%: it writes bus 0".format(label));
		this.assert(Set[0, 1].isSubsetOf(this.outsSent(gid)), "%: the server was told so (got %)".format(label, this.outsSent(gid)));
	}

	// groups alive on the server, as the OSC logged since setUp builds them (a freed group
	// takes its subgroups with it; a group made before setUp counts as alive)
	liveGroups {|onlyMonitors = false| ^this.liveGroupParents(onlyMonitors).size }

	// live group id -> its parent's id
	liveGroupParents {|onlyMonitors = false|
		var parent = IdentityDictionary.new, groups = List.new, dead = IdentitySet.new;
		var is = {|m, n, c| I8TMixerTestTrapAddr.isCmd(m, n, c) };
		I8TMixerTestTrapAddr.messages.do {|m|
			case
			{ is.(m, 21, "/g_new") or: { is.(m, 63, "/p_new") } } {
				m.drop(1).clump(3).do {|t| parent[t[0]] = if( t[1] < 2 ) { t[2] } { parent[t[2]] }; groups.add(t[0]); dead.remove(t[0]) }
			}
			{ is.(m, 22, "/g_head") or: { is.(m, 23, "/g_tail") } } { m.drop(1).clump(2).do {|t| parent[t[1]] = t[0] } }
			{ is.(m, 18, "/n_before") or: { is.(m, 19, "/n_after") } } { m.drop(1).clump(2).do {|t| parent[t[0]] = parent[t[1]] } }
			{ is.(m, 11, "/n_free") } { m.drop(1).do {|id| dead.add(id) } };
		};
		// a monitor's group: one a link synth was placed in
		if( onlyMonitors ) { groups = groups.select {|id| this.linkNews.any {|l| l[1] == id } } };
		^groups.asSet.select({|id|
			var p = id, n = 0, alive = true;
			while { alive and: { p.notNil } and: { n < 1000 } } { if( dead.includes(p) ) { alive = false }; p = parent[p]; n = n + 1 };
			alive
		}).asArray.collectAs({|id| id -> parent[id] }, IdentityDictionary)
	}

	// live groups added by n more steps after one warm-up step (the steady state a session lives in)
	groupGrowth {|step, n = 5, onlyMonitors = false|
		var g0;
		step.value; 0.3.wait;
		g0 = this.liveGroups(onlyMonitors);
		n.do { step.value; 0.1.wait };
		0.4.wait;
		^this.liveGroups(onlyMonitors) - g0
	}

	putProxy {|key| var p = this.makeProxy; this.putNode(key, p); ^main.nodes[key] }

	// ------------------------------------------------------------ untouched

	test_untouchedProxyAllocatesNoChannel {
		var p = this.makeProxy, before;
		I8TMixerTestTrapAddr.resetLog;
		before = this.counts;
		this.putNode(\pxUntouched, p);
		this.assert(main.nodes[\pxUntouched].isKindOf(Proxy), "(setup) i.pxUntouched is a Proxy");
		this.assertEquals(this.counts, before, "no channel, bus or node for an untouched proxy");
		this.assert(main.nodes[\pxUntouched].channelIfAny.isNil, "it has no channel");
		this.assert(I8TMixerTestTrapAddr.messages.isEmpty, "nothing sent at all (got %)".format(I8TMixerTestTrapAddr.messages));
	}

	// every INSTRUMENT read path a session runs leaves the channel count as it was. Each step
	// runs on its own (I8TGuard, waits between the guarded parts): one that throws (on main a
	// Proxy has no disconnect) fails as itself and every later step still runs
	test_internalReadsMakeNoChannel {
		var px = this.putProxy(\pxReads), check, before, kp;
		var dummy = main.mixer.addFxChain(\pxReadsFx);
		before = this.counts.keep(2);
		// parts: functions (guarded) and numbers (waits)
		check = {|label ... parts|
			parts.do {|part|
				if( part.isNumber ) { part.wait } {
					var err = I8TGuard.run(part)[1];
					this.assert(err.isNil, "%: runs (got %)".format(label, err !? { err.errorString }));
				};
			};
			this.assertEquals(this.counts.keep(2), before, "%: no channel made".format(label));
			this.assert(I8TGuard.run({ px.channelIfAny.isNil })[0] == true, "%: the proxy still has no channel".format(label));
		};
		check.("keys / nodes / at / getter", { main.keys; main.nodes; main.at(\pxReads); main.pxReads });
		check.("print / respondsTo", { px.printString; px.respondsTo(\channel); px.class });
		check.("listSynths / displayTracks", { main.listSynths; main.displayTracks });
		check.("mixer dumps", { main.mixer.getChannels; main.mixer.getChannel(\pxReads); main.mixer.at(\pxReads); main.mixer.liveChannels; main.mixer.getMasterChannels });
		check.("fx / amp getters", { px.fx; px.amp });
		check.("disconnect", { px.disconnect(dummy) });
		check.("seq / trigger", { px.seq("1 0 1 0"); px.trigger(\freq, 330); px.set(\freq, 220) });
		check.("highlight's read (I8THl.sc:434)", {
			var track = main.sequencer.sequencerTracks[\pxReads];
			track !? { track.parameterTracks !? {|t| t[\trigger] } };
		});
		check.("play / pause / stop", { main.play }, 0.1, { main.pause; main.stop });
		check.("save / restore", { main.play; main.clear(\pxSnap, true); main.restore(\pxSnap, true); main.clear(nil, true); main.restore(nil, true); main.stop });
		check.("Cmd-. rebuild", { main.cmdPeriod; I8TMixerTestEnv.fake.freeAll }, 0.5, { main.mixer.rebuild }, 0.3);
		check.("R31 resume (Cmd-. then i.play)", { main.play }, 0.1, { main.cmdPeriod; I8TMixerTestEnv.fake.freeAll }, 0.3, { main.play }, 0.2, { main.stop });
		// (the R32 replace path's read: test_r32_untouchedProxyReplacedMakesNoChannel)
		kp = this.makeProxy;
		before = this.counts.keep(2);
		check.("a proxy named kick... (setupNode's locut path)", { this.putNode(\pxkickReads, kp) });
		this.assert(I8TGuard.run({ main.nodes[\pxkickReads].channelIfAny.isNil })[0] == true, "the kick proxy has no channel");
	}

	// ------------------------------------------------------------ the four triggers

	test_eachTriggerMakesExactlyOneChannel {
		var target = main.mixer.addFxChain(\pxTrigFx);
		[
			\send -> {|px| px.send(target) },
			\connect -> {|px| px.connect(target) },
			\fx -> {|px| px.fx = \chorus },
			\channel -> {|px| px.channel }
		].do {|a|
			var px = this.putProxy(("pxTrig_" ++ a.key).asSymbol), before, once;
			before = this.counts.keep(2);
			a.value.value(px);
			once = this.counts.keep(2);
			this.assert(px.channelIfAny.isKindOf(I8TChannel), "%: the proxy has a channel".format(a.key));
			this.assertEquals(once[0], before[0] + 1, "%: exactly one channel more".format(a.key));
			this.assert(once[1] > before[1], "%: its buses are allocated".format(a.key));
			a.value.value(px);
			this.assertEquals(this.counts.keep(2), once, "%: twice = once".format(a.key));
			this.assert(px.channel === px.channelIfAny, "%: i.x.channel returns that channel".format(a.key));
		};
	}

	test_triggersDoWhatTheySay {
		var target = main.mixer.addFxChain(\pxDoFx), px;
		px = this.putProxy(\pxDoSend); px.send(target);
		this.assert(target.instVarAt(\listenerSources).values.includes(px.channelIfAny), "send: the target listens to the proxy's channel");
		px = this.putProxy(\pxDoConnect); px.connect(target);
		this.assertEquals(px.channelIfAny.currentOutIndex, target.inbus.index, "connect: the channel writes the target's inbus");
		px = this.putProxy(\pxDoFx); px.fx = \chorus;
		this.assert(px.channelIfAny.fx[\chorus].notNil, "fx: chorus is on the channel");
		px.fx = nil;
		this.assert(px.channelIfAny.fx[\chorus].isNil, "fx = nil clears it again");
	}

	// ASSUMED (minimal): proxy presets, functions, an unknown name and an invalid target are not triggers
	test_nonTriggersMakeNoChannel {
		var px = this.putProxy(\pxNoTrig), before = this.counts.keep(2);
		px.fx = "reverb.large"; px.fx = \lpf; px.fx = [\hpf, \distortion]; px.fx = {|in| in * 0.5 };
		px.fx = "no_such_fx_zz"; px.fx = [\chorus, \reverb]; px.fx = nil; px.fx = false;
		px.send(nil); px.connect(123); px.send(px);
		this.assertEquals(this.counts.keep(2), before, "no channel made");
		this.assert(px.channelIfAny.isNil, "the proxy has no channel");
	}

	// ------------------------------------------------------------ audio through the channel

	test_monitoringProxyPlaysThroughTheChannel {
		var px = this.putProxy(\pxAudio), ch, gid;
		px.proxy.play;
		gid = px.proxy.monitor.group.nodeID;
		I8TMixerTestTrapAddr.resetLog;
		ch = px.channel;
		this.assertPlaysInto(ch, "a monitoring proxy, on its trigger", px);
		this.assert(this.linkNews.isEmpty and: { px.proxy.monitor.group.nodeID == gid }, "its group is moved: no transient group or link synths (reviewer LOW 4)");
		this.assertEquals(ch.input, px, "the channel's input is the proxy");
	}

	test_silentProxyIsNotStartedButItsNextPlayGoesThrough {
		var px = this.putProxy(\pxAudioLater), ch;
		I8TMixerTestTrapAddr.resetLog;
		ch = px.channel;
		this.assert(this.linkNews.isEmpty, "a proxy that is not monitoring is not started (ASSUMED)");
		I8TMixerTestTrapAddr.resetLog;
		px.proxy.play;
		this.assertPlaysInto(ch, "its next .play", px);
	}

	// ------------------------------------------------------------ R15 / R32

	test_r15_synthToProxyKeepsTheChannelAndPlaysThroughIt {
		var ch, live, p = this.makeProxy, px;
		this.putNode(\pxSwap, \kick);
		ch = main.nodes[\pxSwap].channel;
		live = main.mixer.liveChannels.size;
		p.play;
		I8TMixerTestTrapAddr.resetLog;
		main.put(\pxSwap, p);
		this.assert(main.nodes[\pxSwap].isKindOf(Proxy), "(setup) now a Proxy");
		this.assert(main.nodes[\pxSwap].channelIfAny === ch, "synth -> proxy: same channel");
		this.assertPlaysInto(ch, "synth -> proxy (old item 4b)", main.nodes[\pxSwap]);
		I8TMixerTestTrapAddr.resetLog;
		px = main.nodes[\pxSwap];
		main.put(\pxSwap, \kick);
		this.assert(main.nodes[\pxSwap].channel === ch, "proxy -> synth: same channel again");
		this.assertEquals(main.mixer.liveChannels.size, live, "no channel added or lost");
		this.assertBackOnBus0(px, "proxy -> synth: the old proxy's monitor");
	}

	test_r15_lazyChannelGoesToTheNextSynth {
		var px = this.putProxy(\pxSwapLazy), ch, live;
		ch = px.channel;
		live = main.mixer.liveChannels.size;
		main.put(\pxSwapLazy, \kick);
		this.assert(main.nodes[\pxSwapLazy].channel === ch, "proxy -> synth: the synth takes the proxy's channel");
		this.assertEquals(main.mixer.liveChannels.size, live, "no channel added");
		main.put(\pxSwapLazy, this.makeProxy);
		this.assert(main.nodes[\pxSwapLazy].channelIfAny === ch, "synth -> proxy: back to the proxy");
	}

	test_r15_untouchedProxyToSynthMakesTheSynthsChannelOnly {
		var before, fresh, over, px;
		I8TMixerTestTrapAddr.resetLog;
		this.putNode(\pxSwapFresh, \kick);
		fresh = I8TMixerTestTrapAddr.gNews.size;
		px = this.putProxy(\pxSwapNo);
		before = main.mixer.liveChannels.size;
		I8TMixerTestTrapAddr.resetLog;
		main.put(\pxSwapNo, \kick);
		over = I8TMixerTestTrapAddr.gNews.size;
		this.assertEquals(main.mixer.liveChannels.size, before + 1, "one channel, the synth's (as on main)");
		// R15 reads the old proxy's channel to hand it over: that read must not make one
		// (made, then handed to the synth, the count above would still be +1)
		this.assertEquals(over, fresh, "the swap sends the /g_new a fresh name does");
		this.assert(px.channelIfAny.isNil, "the old proxy got no channel");
		// a channel made by that read is handed to the synth and leaves the OSC count alone (the
		// /g_new above): what it leaves behind is the proxy's monitor, routed to it and back
		this.assert(px.proxy.monitor.isNil, "the old proxy was never routed (no monitor made)");
	}

	// R15 also covers a Proxy replaced by another Proxy (setupNode: a new Proxy is a type change)
	test_r15_proxyToProxyKeepsTheChannel {
		var old = this.putProxy(\pxPxSwap), ch, live, nu;
		old.proxy.play;
		ch = old.channel;
		live = main.mixer.liveChannels.size;
		I8TMixerTestTrapAddr.resetLog;
		main.put(\pxPxSwap, this.makeProxy);
		nu = main.nodes[\pxPxSwap];
		this.assert(nu !== old and: { nu.isKindOf(Proxy) }, "(setup) a new Proxy");
		this.assert(nu.channelIfAny === ch and: { ch.input === nu }, "the new proxy has the old one's channel");
		this.assert(old.channelIfAny.isNil, "the old proxy holds none");
		this.assertEquals(main.mixer.liveChannels.size, live, "no channel added or lost");
		this.assertBackOnBus0(old, "the old proxy's monitor");
	}

	test_r15_untouchedProxyToProxyMakesNoChannel {
		var before, nu;
		this.putProxy(\pxPxSwapNo);
		nu = this.makeProxy; // (a NodeProxy.audio allocates its own bus)
		before = this.counts.keep(2);
		main.put(\pxPxSwapNo, nu);
		this.assertEquals(this.counts.keep(2), before, "no channel made");
		this.assert(main.nodes[\pxPxSwapNo].channelIfAny.isNil, "the new proxy has no channel");
	}

	test_r32_replacedProxysChannelIsFreed {
		var px = this.putProxy(\pxR32), ch;
		px.proxy.play;
		ch = px.channel;
		I8TMixerTestTrapAddr.resetLog;
		main.put(\pxR32, (a: \kick));
		this.assert(ch.getchannelGroup.isNil and: { main.mixer.liveChannels.includes(ch).not }, "the proxy's channel is freed");
		this.assertBackOnBus0(px, "its monitor leaves the freed inbus for bus 0");
		this.assert(px.channelIfAny.isNil, "the old proxy holds no channel");
	}

	// R32 reads the old instrument's channel to free it: for an untouched proxy that read must
	// not make one (it would be made and killed: one more /g_new than over a fresh name)
	test_r32_untouchedProxyReplacedMakesNoChannel {
		var fresh, over, px;
		I8TMixerTestTrapAddr.resetLog;
		main.put(\pxR32Fresh, (a: \kick)); created = created.add(\pxR32Fresh);
		fresh = I8TMixerTestTrapAddr.gNews.size;
		px = this.putProxy(\pxR32No);
		I8TMixerTestTrapAddr.resetLog;
		main.put(\pxR32No, (b: \kick));
		over = I8TMixerTestTrapAddr.gNews.size;
		this.assertEquals(over, fresh, "replacing an untouched proxy by a group sends what a fresh name does");
		this.assert(px.channelIfAny.isNil, "the old proxy got no channel");
	}

	// ------------------------------------------------------------ MED-1: no orphan monitor groups
	// JITLib's Monitor makes a new group on each group change and only releases the old one's
	// synths (InBus.sc playNToBundle): every path that moves a proxy's monitor must leave as
	// many live groups as the same steps leave on a proxy with no channel (main-like)

	leakCase {|key, step, withChannel|
		var px = this.putProxy(key);
		px.proxy.play;
		if( withChannel ) { px.channel };
		^this.groupGrowth({ step.value(px, key) })
	}

	test_med1_playStopRePutLeaveNoGroups {
		[
			"stop / play" -> {|px| px.proxy.stop; 0.05.wait; px.proxy.play },
			"bare play" -> {|px| px.proxy.play },
			"play(0)" -> {|px| px.proxy.play(0) },
			"same-proxy re-put" -> {|px, key| main.put(key, px.proxy) }
		].do {|a, i|
			var base = this.leakCase(("pxLeakB" ++ i).asSymbol, a.value, false);
			var with = this.leakCase(("pxLeakC" ++ i).asSymbol, a.value, true);
			this.assertEquals(base, 0, "%: no channel (main-like) leaves no group (baseline)".format(a.key));
			this.assertEquals(with, base, "%: with a channel, the baseline's live groups".format(a.key));
		};
	}

	// R15 swaps move the monitor out of the channel and back in. Monitor groups only: each
	// proxy -> synth also leaves the synth player's own group (not this item's; see report)
	test_med1_swapsLeaveNoGroups {
		var p = this.makeProxy, growth, ch;
		p.play;
		this.putNode(\pxLeakSwap, p);
		ch = main.nodes[\pxLeakSwap].channel;
		growth = this.groupGrowth({ main.put(\pxLeakSwap, \kick); 0.1.wait; main.put(\pxLeakSwap, p) }, 5, true);
		this.assertEquals(growth, 0, "proxy -> synth -> proxy: no monitor group left behind per swap");
		this.assert(main.nodes[\pxLeakSwap].channelIfAny === ch, "(the proxy is on the same channel)");
		main.put(\pxLeakSwap, \kick);
		0.4.wait;
		this.assertEquals(this.liveGroupParents(true).select {|parent| parent == ch.getchannelGroup.nodeID }.size, 0,
			"proxy -> synth: no monitor group left in the channel's group");
	}

	// a quantized proxy: its bare play's bundle waits for the grid, so the moves do too (a move
	// sent first would reach the server before the group it moves); out and back in again
	// still ends in the channel
	test_med1_quantizedProxyMovesOnItsGrid {
		var px = this.putProxy(\pxQuant), ch;
		px.proxy.quant = 0.5;
		px.proxy.play;
		ch = px.channel;
		1.wait;
		I8TMixerTestTrapAddr.resetLog;
		px.proxy.play;
		main.put(\pxQuant, px.proxy);
		1.2.wait;
		this.assertPlaysInto(ch, "quantized bare play + same-proxy re-put", main.nodes[\pxQuant]);
		this.assert(I8TMixerTestTrapAddr.log.every {|e| e[1].notNil or: { e[2].every {|m| [22, 23].includes(m[0]).not } } },
			"every move goes in a timed bundle");
	}

	// ------------------------------------------------------------ Cmd-.

	test_lazyChannelSurvivesCmdPeriod {
		var px = this.putProxy(\pxCmd), ch, ids, epoch, eqM, fxIDs, order, rebuilt = false, ctl;
		px.proxy.play;
		px.fx = [\chorus, \resonz];
		ch = px.channelIfAny;
		ch.addFx("ringMod(freq:300)");
		ch.set(\low, 0.8);
		fxIDs = [\chorus, \resonz, \ringMod].collect {|k| ch.fx[k].synth.nodeID };
		ids = [ch.getchannelGroup.nodeID, ch.inSynth.nodeID, ch.outSynth.nodeID];
		epoch = main.mixer.treeEpoch;
		ctl = SimpleController(main.mixer).put(\rebuilt, { rebuilt = true });
		I8TMixerTestTrapAddr.resetLog;
		I8TMixerTestEnv.fake.freeAll;
		0.5.wait;
		ctl.remove;
		this.assert(main.mixer.treeEpoch == (epoch + 1) and: { main.mixer.ackedEpoch == main.mixer.treeEpoch }, "one rebuild, acked");
		this.assert(rebuilt, "the mixer signalled \\rebuilt");
		this.assert(this.groupNews.any {|t| t[0] == ids[0] }, "the channel's group is re-created under its node ID");
		order = I8TMixerTestTrapAddr.sNews.collect(_[2]);
		this.assert(ids.drop(1).every {|id| order.includes(id) }, "in / out synths re-created");
		this.assert(fxIDs.every {|id| order.includes(id) } and: { fxIDs.collect {|id| order.indexOf(id) } == fxIDs.collect {|id| order.indexOf(id) }.sort },
			"fx re-created in the order they were added");
		eqM = I8TMixerTestTrapAddr.sNews.detect {|m| m[2] == ch.instVarAt(\eq).nodeID };
		this.assert(eqM.notNil and: { eqM.drop(5).clump(2).any {|p| (p[0].asString == "low") and: { p[1] == 0.8 } } }, "eq low kept");
		this.assert(I8TMixerTestTrapAddr.sNews.detect {|m| m[2] == fxIDs[2] } !? {|m| m.drop(5).clump(2).any {|p| (p[0].asString == "freq") and: { p[1] == 300 } } } ? false,
			"ringMod's inline freq kept");
		// the proxy itself is silent after Cmd-. (as on main); its next play goes into the channel again
		I8TMixerTestTrapAddr.resetLog;
		px.proxy.play;
		this.assertPlaysInto(ch, "after Cmd-., the proxy's next .play", px);
	}

	// ------------------------------------------------------------ feature untouched

	// a session that never triggers a proxy channel sends what the same session without the
	// proxy sends (commands and synthdefs; node IDs differ between the runs)
	test_untouchedFeatureSendsWhatMainSends {
		var session, shape, a, b;
		shape = { I8TMixerTestTrapAddr.messages.collect {|m| [m[0].asString, if( I8TMixerTestTrapAddr.isCmd(m, 9, "/s_new") ) { m[1].asString }] } };
		session = {|tag, withProxy|
			var k, fxc;
			if( withProxy ) { this.makeProxy };
			I8TMixerTestTrapAddr.resetLog;
			k = this.putNode(("pxSess_k" ++ tag).asSymbol, \kick);
			if( withProxy ) { this.putNode(("pxSess_p" ++ tag).asSymbol, proxies.last); main.nodes[("pxSess_p" ++ tag).asSymbol].fx; main.mixer.liveChannels };
			fxc = main.mixer.addFxChain(("pxSessFx" ++ tag).asSymbol);
			k.fx = \chorus;
			k.channel.set(\low, 0.7);
			k.send(fxc);
			shape.value
		};
		a = session.("A", false);
		b = session.("B", true);
		this.assertEquals(b, a, "same OSC shape with an untouched proxy as without");
	}
}
