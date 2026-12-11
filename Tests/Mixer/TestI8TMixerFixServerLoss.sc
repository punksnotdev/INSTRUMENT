// Crash-rebuild step 1 (DESIGN-i8t-crash-rebuild-2026-12-05 §0, §5): after scsynth quit, crashed
// or rebooted while sclang lived, the old main kept working against the new server. Its sequencer
// kept firing notes into the old groups, and channel / FX / send setters kept sending /n_set, /s_new
// and /n_free to node IDs the new server hands out again (every login resets the allocators).
// Now the first loss signal (ServerQuit; Server:quit's newAllocators once hasBooted is false, as
// with notify off; failing both, ServerBoot) holds the sequencer through its public panic, makes
// the mixer stale, and from then on the mixer side only stores state. A second signal does nothing.
// A ServerBoot on the scsynth the mixer was built on (the same Server:pid) is not a loss, and a
// newAllocators on another one is, hasBooted or not.
// Each case builds its own main on its own fake server (I8TServerLossAddr), so the loss signals
// reach no other main; I8TServerLossModel judges the OSC that server logged.
TestI8TMixerFixServerLoss : I8TMixerTestCase {
	classvar count = 0;
	// made-up scsynth pids, above Linux's largest (2 ** 22): no process can have one
	classvar pidA = 40000001, pidB = 40000002;
	var made; // the fixtures this test built (disposed in tearDown)

	tearDown {
		(made ? []).do {|f| this.dispose(f) };
		made = nil;
		super.tearDown;
	}

	// a main on its own fake server, playing kick "1 1 1 1" fast (a bar is 0.25 s), with a send into
	// an fx channel, an fx on the kick's channel and its amp set. spy (main.sequencer) counts panics.
	// pid: the server's scsynth process (nil: one sclang did not start)
	fresh {|pid|
		var trap = I8TServerLossAddr("127.0.0.1", 57998), s, m, k, rev, f;
		count = count + 1;
		s = Server(("i8tLoss" ++ count).asSymbol, trap);
		s.addr = trap;
		s.latency = 0.2;
		s.statusWatcher.notified = true;
		s.statusWatcher.serverRunning = true;
		s.statusWatcher.slotPut(\sampleRate, 48000);
		s.instVarPut(\pid, pid);
		m = I8TMain(s, true);
		m.mode = "test";
		m.tempo = 960;
		m.put(\slk, \kick);
		// a second instrument, made now: making one sends a /g_new of its own (I8TSynthInstrument:init,
		// not the mixer); sweep gives it a new channel after the loss
		m.put(\slk2, \kick);
		k = m.nodes[\slk];
		m.mixer.fx.perform(\slrev_, \reverb);
		rev = m.mixer.fx.at(\slrev);
		k.send(rev);
		k.channel.setFxChain(\delay1);
		k.channel.setAmp(0.7);
		k.seq("1 1 1 1");
		f = (server: s, trap: trap, main: m, kick: k, ch: k.channel, rev: rev, spy: I8TLossSeqSpy(m.sequencer));
		m.instVarPut(\sequencer, f.spy);
		made = made.add(f);
		^f
	}

	dispose {|f|
		var m = f.main;
		if( m.sequencer === f.spy ) { m.instVarPut(\sequencer, f.spy.real) };
		m.kill;
		m.clock.clear;
		CmdPeriod.remove(m);
	}

	// notes of the kick: /s_new at the head (addAction 0) of its channel's group; the channel's own
	// synths go to its tail or next to each other
	notes {|f, from = 0| ^I8TServerLossModel.messagesOf(f.trap.log.drop(from)).count {|m|
		I8TMixerTestTrapAddr.isCmd(m, 9, "/s_new") and: { m[3] == 0 } and: { m[4] == f.ch.getchannelGroup.nodeID } } }

	// what a boot after the loss does, in the order SC does it: the login's clientID_ resets the
	// allocators (hasBooted is already true then), then ServerStatusWatcher:prFinalizeBoot runs
	// ServerBoot and initTree (ServerTree)
	boot {|f|
		var s = f.server;
		s.statusWatcher.notified = true;
		s.statusWatcher.serverRunning = true;
		s.newAllocators;
		ServerBoot.run(s);
		s.initTree;
		0.3.wait;
	}

	// every mixer-side setter and change a performer could make on the stale main
	sweep {|f|
		var m = f.main, ch = f.ch, rev = f.rev;
		// the delay1 made before the loss (until setFxChain below replaces it)
		ch.fxSet(\delay1, \wet, 0.3);
		ch.fxChain.set(\delay, 0.5);
		ch.setAmp(0.3);
		ch.setPan(-0.5);
		ch.set(\low, 2);
		ch.setEq(\high, -3);
		ch.connect(rev);
		ch.disconnect;
		ch.toggle(\eq);
		ch.toggle(\eq);
		ch.free(\locut);
		ch.setup(\locut);
		ch.setBus(ch.getBus);
		ch.setFxChain(\reverb);
		ch.fxSet(\reverb, \room, 0.4);
		ch.fxChain.set(\room, 0.2);
		ch.setFxChain(nil);
		f.kick.send(rev, false);
		f.kick.send(rev);
		m.mixer.fx.perform(\slnew_, \delay1);
		// the second instrument's channel killed, and a new one made for it (I8TMixer:addChannel)
		m.mixer.instVarAt(\channels)[\slk2].kill;
		m.mixer.addChannel(m.nodes[\slk2]).setAmp(0.5);
		m.mixer.limiter.level_(-6);
	}

	// after mark (the loss): nothing names a node made before it, nothing is created (no note: the
	// sequencer is held; no mixer node), the mixer is stale, the sequencer panicked exactly once
	judge {|f, mark, label|
		var model = I8TServerLossModel(f.trap.log, mark);
		this.assert(model.oldIDs.size > 20, "%: the model saw the main's nodes (% IDs)".format(label, model.oldIDs.size));
		this.assert(model.hits.isEmpty, "%: no command names a node of the old server (% hits, e.g. %)".format(label, model.hits.size, model.hits.keep(8)));
		this.assert(model.creations.isEmpty, "%: nothing is created after the loss: no note, no mixer node (% e.g. %)".format(label, model.creations.size, model.creations.keep(8)));
		this.assert(f.main.mixer.isStale, "%: the mixer is stale".format(label));
		this.assert(f.main.mixer.treeReady.not, "%: its tree is not ready".format(label));
		this.assert(f.spy.real.isPanicked == true, "%: the sequencer is held".format(label));
		this.assertEquals(f.spy.panics, 1, "%: one panic, however many loss signals".format(label));
	}

	// a crash with notify on: Server:prOnServerProcessExit calls ServerStatusWatcher:quit, which runs
	// ServerQuit. The boot that follows (its ServerBoot) is a second signal: no second panic
	test_crash_holdsAndGates {
		var f = this.fresh, mark;
		1.wait;
		this.assert(this.notes(f) > 0, "crash: the kick plays before the loss");
		mark = f.trap.log.size;
		f.server.statusWatcher.quit(watchShutDown: false);
		this.sweep(f);
		0.6.wait;
		this.boot(f);
		this.sweep(f);
		0.6.wait;
		this.judge(f, mark, "crash");
	}

	// s.quit with notify on: ServerQuit, then Server:quit's newAllocators (a second signal)
	test_quit_holdsAndGates {
		var f = this.fresh, mark;
		1.wait;
		mark = f.trap.log.size;
		f.server.quit(watchShutDown: false);
		this.sweep(f);
		0.6.wait;
		this.judge(f, mark, "quit");
	}

	// s.quit with notify off: no ServerQuit (serverRunning was already false), only the quit's
	// newAllocators, with hasBooted false. Then a boot of the same server (a second signal)
	test_quitNotifyOffThenBoot_holdsAndGates {
		var f = this.fresh, mark, quitRan = false, qf = { quitRan = true };
		1.wait;
		mark = f.trap.log.size;
		ServerQuit.add(qf, f.server);
		f.server.statusWatcher.notified = false;
		f.server.quit(watchShutDown: false);
		ServerQuit.remove(qf, f.server);
		this.assert(quitRan.not, "notify off: no ServerQuit ran (the newAllocators is the only signal)");
		this.sweep(f);
		0.6.wait;
		this.boot(f);
		this.sweep(f);
		0.6.wait;
		this.judge(f, mark, "quitNotifyOff");
	}

	// nothing was noticed at the loss (a crash with notify off), then the server boots: ServerBoot
	// is the fallback
	test_bootOnly_holdsAndGates {
		var f = this.fresh, mark;
		1.wait;
		mark = f.trap.log.size;
		this.boot(f);
		this.sweep(f);
		0.6.wait;
		this.judge(f, mark, "bootOnly");
	}

	// review L1: SC runs ServerBoot again on a HEALTHY server when a /status.reply lands between
	// s.notify_(true) and its /done: the login resets the allocators, then ServerBoot and ServerTree
	// run, as at a boot, but scsynth is the same process (Server:pid unchanged). Not a loss, and
	// neither is a second one: the main keeps playing, its setters and limiter reach their nodes
	test_bootOnTheSameProcess_isNotALoss {
		var f = this.fresh(pidA), m = f.main, mark, model, w;
		1.wait;
		w = m.lastWarning;
		2.do { this.boot(f) };
		this.assert(m.mixer.isStale.not, "same pid: the mixer is not stale");
		this.assert(m.mixer.treeReady, "same pid: its tree is ready (ServerTree rebuilt it)");
		this.assertEquals(f.spy.panics, 0, "same pid: no panic");
		mark = f.trap.log.size;
		f.ch.setAmp(0.25);
		m.mixer.limiter.level_(-6);
		0.6.wait;
		model = I8TServerLossModel(f.trap.log, mark);
		this.assert(this.notes(f, mark) > 0, "same pid: the kick keeps playing");
		this.assert(model.hits.includesEqual("/n_set %".format(f.ch.outSynth.nodeID)), "same pid: setAmp reaches its outSynth (%)".format(model.hits.keep(4)));
		this.assert(model.hits.includesEqual("/n_set %".format(m.mixer.limiter.synth.nodeID)), "same pid: level_ reaches the limiter (%)".format(model.hits.keep(4)));
		mark = f.trap.log.size;
		m.play;
		0.6.wait;
		this.assert(m.lastWarning === w, "same pid: i.play is not refused (%)".format(m.lastWarning));
		this.assert(this.notes(f, mark) > 0, "same pid: the kick plays after i.play");
	}

	// the other ServerBoots are a loss: another scsynth (another pid), or one sclang did not start
	// (pid nil), at the boot, when the mixer was built, or both (bootOnly). ServerBoot alone: the
	// login's newAllocators that comes first would tell the changed pids already (the test below)
	test_bootOnAnotherProcess_holdsAndGates {
		[[pidA, pidB], [pidA, nil], [nil, pidA]].do {|p|
			var f = this.fresh(p[0]), mark;
			1.wait;
			mark = f.trap.log.size;
			f.server.instVarPut(\pid, p[1]);
			ServerBoot.run(f.server);
			f.server.initTree;
			0.3.wait;
			this.sweep(f);
			0.6.wait;
			this.judge(f, mark, "boot, pid % -> %".format(*p));
		};
	}

	// s.quit: scsynth takes a moment to exit, so its pid is still there when the only signal comes
	// (notify off: the quit's newAllocators). A loss all the same
	test_quitWhileTheProcessStillExits_holdsAndGates {
		var f = this.fresh(pidA), mark;
		1.wait;
		mark = f.trap.log.size;
		f.server.statusWatcher.notified = false;
		f.server.quit(watchShutDown: false);
		this.assertEquals(f.server.pid, pidA, "quit, same pid: the pid is unchanged");
		this.sweep(f);
		0.6.wait;
		this.judge(f, mark, "quit, same pid");
	}

	// review L3: a crash and a boot with notify off run no ServerQuit, newAllocators or ServerBoot.
	// Turning notify on again logs in (newAllocators, hasBooted true): the pid tells it
	test_allocatorResetOnAnotherProcess_holdsAndGates {
		[[pidA, pidB], [pidA, nil]].do {|p|
			var f = this.fresh(p[0]), mark;
			1.wait;
			mark = f.trap.log.size;
			f.server.instVarPut(\pid, p[1]);
			f.server.newAllocators;
			this.sweep(f);
			0.6.wait;
			this.judge(f, mark, "newAllocators, pid % -> %".format(*p));
		};
	}

	// the same on the scsynth it was built on (the notify off / on of the pin below, with a pid): not a loss
	test_allocatorResetOnTheSameProcess_isNotALoss {
		var f = this.fresh(pidA);
		f.server.newAllocators;
		this.assert(f.main.mixer.isStale.not, "newAllocators, same pid: the mixer is not stale");
		this.assertEquals(f.spy.panics, 0, "newAllocators, same pid: no panic");
	}

	// review L5: two gates the sweep does not reach (one test each, so each one's removal is red):
	// an instrument put on a stale channel sets the out of its last synth...
	test_staleSetInput_sendsNothing {
		var f = this.fresh, mark, note;
		1.wait;
		f.server.statusWatcher.quit(watchShutDown: false);
		mark = f.trap.log.size;
		note = f.kick.synth;
		this.assert(I8TServerLossModel(f.trap.log, mark).oldIDs.includes(note.nodeID), "setInput: the kick's last synth is a node of the old server");
		f.ch.setInput(f.kick);
		this.assert(f.ch.getInput === f.kick, "setInput: the input is set");
		this.judge(f, mark, "setInput");
	}

	// ... and freeFxChain frees its FX
	test_staleFreeFxChain_sendsNothing {
		var f = this.fresh, mark, fx;
		1.wait;
		f.server.statusWatcher.quit(watchShutDown: false);
		mark = f.trap.log.size;
		fx = f.ch.fxChain[\delay1].synth;
		this.assert(I8TServerLossModel(f.trap.log, mark).oldIDs.includes(fx.nodeID), "freeFxChain: the delay is a node of the old server");
		f.ch.freeFxChain;
		this.judge(f, mark, "freeFxChain");
	}

	// pin (as on main): newAllocators from Server:clientID_ on a server that keeps running
	// (s.notify_(false); s.notify_(true): hasBooted stays true) is not a loss. The main keeps
	// playing, and its setters still reach their nodes
	test_allocatorResetOnARunningServer_isNotALoss {
		var f = this.fresh, mark, model;
		1.wait;
		f.server.newAllocators;
		mark = f.trap.log.size;
		f.ch.setAmp(0.25);
		0.6.wait;
		model = I8TServerLossModel(f.trap.log, mark);
		this.assert(f.main.mixer.isStale.not, "running server: the mixer is not stale");
		this.assertEquals(f.spy.panics, 0, "running server: no panic");
		this.assert(this.notes(f, mark) > 0, "running server: the kick keeps playing");
		this.assert(model.hits.includesEqual("/n_set %".format(f.ch.outSynth.nodeID)), "running server: setAmp reaches its outSynth (%)".format(model.hits.keep(4)));
	}

	// pin (as on main): Cmd-. is unchanged. I8TMain:cmdPeriod panics once, the mixer stays fresh and
	// rebuilds under the same node IDs, a setter reaches its node, and i.play resumes the kick (R51)
	// without the stale main's warning
	test_cmdPeriod_isUnchanged {
		var f = this.fresh, s, m, mark, model, w;
		1.wait;
		s = f.server; m = f.main;
		mark = f.trap.log.size;
		m.cmdPeriod;
		m.mixer.limiter.cmdPeriod;
		s.freeAll;
		0.5.wait;
		model = I8TServerLossModel(f.trap.log, mark);
		this.assert(m.mixer.isStale.not, "Cmd-.: the mixer is not stale");
		this.assert(m.mixer.treeReady, "Cmd-.: the rebuild is acked");
		this.assertEquals(f.spy.panics, 1, "Cmd-.: one panic (I8TMain's), none from the mixer");
		this.assert(model.creations.includesEqual("/p_new %".format(m.mixer.masterGroup.nodeID)), "Cmd-.: the rebuild re-creates masterGroup under its ID");
		this.assertEquals(this.notes(f, mark), 0, "Cmd-.: held, no note");
		mark = f.trap.log.size;
		f.ch.setAmp(0.2);
		model = I8TServerLossModel(f.trap.log, mark);
		this.assert(model.hits.includesEqual("/n_set %".format(f.ch.outSynth.nodeID)), "Cmd-.: setAmp reaches its outSynth");
		w = m.lastWarning;
		m.play;
		this.assert(m.lastWarning === w, "Cmd-.: i.play warns nothing (%)".format(m.lastWarning));
		1.wait;
		this.assert(this.notes(f, mark) > 0, "Cmd-.: i.play resumes the kick");
	}

	// brief item 4 (lane hold2): on a stale main i.play stays held, and sends nothing: resuming would
	// play into the old groups. It warns once (R7): an i.play while the server is down warns, a second
	// one after the reboot (same stale main) does not
	test_playAfterLoss_staysHeldAndWarnsOnce {
		var f = this.fresh, m = f.main, mark, w, from;
		1.wait;
		this.assert(this.notes(f) > 0, "playAfterLoss: the kick plays before the loss");
		mark = f.trap.log.size;
		f.server.statusWatcher.quit(watchShutDown: false);
		w = m.lastWarning;
		m.play;
		this.assert(m.lastWarning !== w and: { m.lastWarning.asString.contains("i.kill; i = INSTRUMENT()") },
			"playAfterLoss: i.play on the stale main warns (%)".format(m.lastWarning));
		w = m.lastWarning;
		0.6.wait;
		this.boot(f);
		from = f.trap.log.size;
		m.play;
		this.assert(m.lastWarning === w, "playAfterLoss: a second i.play does not warn again (%)".format(m.lastWarning));
		0.6.wait;
		this.assertEquals(f.trap.log.size - from, 0, "playAfterLoss: after the reboot i.play sends nothing (%)".format(I8TServerLossModel.messagesOf(f.trap.log.drop(from)).keep(6)));
		this.judge(f, mark, "playAfterLoss");
	}

	// a stale channel's kill gives no bus back: Server:quit's newAllocators started the allocator over,
	// so an old index now starts a block someone else holds, and Bus:free would free that one
	test_staleKill_returnsNoBus {
		var f = this.fresh, s, held, next;
		1.wait;
		s = f.server;
		s.statusWatcher.notified = false;
		s.quit(watchShutDown: false);
		s.statusWatcher.notified = true;
		s.statusWatcher.serverRunning = true;
		held = Array.fill(24, { Bus.audio(s, 2) });
		f.rev.kill;
		f.ch.kill;
		next = Array.fill(6, { Bus.audio(s, 2) });
		this.assert(next.every {|b| held.any {|h| h.index == b.index }.not },
			"no new bus takes an index another one still holds (% vs %)".format(next.collect(_.index), held.collect(_.index)));
		this.assert(f.main.mixer.isStale, "the quit made the mixer stale");
	}

	// kill takes the mixer's new hooks off: ServerQuit and the newAllocators registration
	test_killRemovesTheLossHooks {
		var f = this.fresh, s = f.server, mx = f.main.mixer, quits, before;
		quits = { (ServerQuit.objects !? {|o| o.at(s) } ? []).size };
		this.assert(NotificationCenter.registrationExists(s, \newAllocators, mx), "the mixer listens for newAllocators");
		before = quits.value;
		f.main.kill;
		this.assert(NotificationCenter.registrationExists(s, \newAllocators, mx).not, "kill: no newAllocators registration left");
		this.assertEquals(before - quits.value, 2, "kill takes two ServerQuit entries off: the mixer's and the limiter's");
		// a loss after the kill holds nothing (the spy is still main.sequencer)
		ServerQuit.run(s);
		this.assertEquals(f.spy.panics, 0, "kill: a later quit panics nothing");
		this.assert(mx.isStale.not, "kill: a later quit does not touch the killed mixer");
	}
}

// A NetAddr that never touches the network (port 57998, not the mixer tests' 57999). It logs every
// message in its own log, as [elapsedTime, bundleTime (nil = plain msg), msgs], and answers each
// /sync with a /synced 0.05 s later, as I8TMixerTestTrapAddr does.
I8TServerLossAddr : NetAddr {
	var <log;
	*new {|hostname = "127.0.0.1", port = 57998| ^super.new(hostname, port).initLoss }
	initLoss { log = List.new }
	sendMsg {|... args| this.rec(nil, [args]) }
	sendBundle {|time ... msgs| this.rec(time, msgs) }
	sendClumpedBundles {|time ... msgs| this.rec(time, msgs) }
	sendRaw {|raw| log.add([Main.elapsedTime, \raw, []]) }
	sendStatusMsg { }
	sync {|condition, bundles, latency| }
	rec {|time, msgs|
		log.add([Main.elapsedTime, time, msgs]);
		msgs.do {|m|
			if( m.isArray and: { I8TMixerTestTrapAddr.isCmd(m, 52, "/sync") } ) {
				AppClock.sched(0.05, { I8TMixerTestTrapAddr.ack(m[1], this); nil });
			};
		};
	}
}

// Judges a server loss from an I8TServerLossAddr log, as a server would see it: the server process
// changes at the loss (index mark of the log). Every node the log created before it (/s_new, /g_new,
// /p_new) lived on the old process, and the new one hands those IDs out again, so after the loss a
// command naming one (as its node or its target) reaches another node, or fails. hits: those
// commands ("/n_set 1003"); creations: every node created after the loss except SC's default group
// (initTree's /g_new 1); other: commands that name no node (not judged).
I8TServerLossModel {
	classvar names;
	var <oldIDs, <hits, <creations, <other;

	*new {|log, mark| ^super.new.init(log, mark) }

	*messagesOf {|entries| var out = List.new; entries.do {|e| e[2].do {|m| if( m.isArray ) { out.add(m) } } }; ^out }

	*name {|m|
		names = names ?? { IdentityDictionary.newFrom([9, "/s_new", 10, "/n_trace", 11, "/n_free", 12, "/n_run",
			14, "/n_map", 15, "/n_set", 16, "/n_setn", 17, "/n_fill", 18, "/n_before", 19, "/n_after",
			21, "/g_new", 22, "/g_head", 23, "/g_tail", 24, "/g_freeAll", 44, "/s_get", 45, "/s_getn",
			46, "/n_query", 48, "/n_mapn", 50, "/g_deepFree", 62, "/n_order", 63, "/p_new"]) };
		^if( m[0].isNumber ) { names[m[0].asInteger] ? m[0].asString } {
			if( m[0].asString.first == $/ ) { m[0].asString } { "/" ++ m[0].asString } }
	}

	// [IDs the command creates, other IDs it names], or nil when it names no node
	*ids {|m|
		var name = this.name(m), args = m.drop(1);
		^case
		{ name == "/s_new" } { [[m[2]], [m[4]]] }
		{ name == "/g_new" or: { name == "/p_new" } } { var t = args.clump(3); [t.collect {|x| x[0] }, t.collect {|x| x[2] }] }
		{ ["/n_free", "/g_freeAll", "/g_deepFree", "/n_query", "/n_before", "/n_after", "/g_head", "/g_tail"].includesEqual(name) } { [[], args] }
		{ name == "/n_run" } { [[], args.clump(2).collect {|x| x[0] }] }
		{ ["/n_set", "/n_setn", "/n_map", "/n_mapn", "/n_fill", "/n_trace", "/s_get", "/s_getn"].includesEqual(name) } { [[], [m[1]]] }
		{ name == "/n_order" } { [[], m.drop(2)] }
		{ nil }
	}

	init {|log, mark|
		oldIDs = IdentitySet.new; hits = List.new; creations = List.new; other = List.new;
		this.class.messagesOf(log.keep(mark)).do {|m| this.class.ids(m) !? {|i| oldIDs.addAll(i[0]) } };
		this.class.messagesOf(log.drop(mark)).do {|m|
			var i = this.class.ids(m), name = this.class.name(m);
			if( i.isNil ) { other.add(name) } {
				(i[0] ++ i[1]).select {|id| oldIDs.includes(id) }.do {|id| hits.add("% %".format(name, id)) };
				i[0].do {|id| if( id != 1 ) { creations.add("% %".format(name, id)) } };
			};
		};
	}
}

// main.sequencer for the tests above: counts panics and passes everything on to the real sequencer
I8TLossSeqSpy {
	var <real, <panics = 0;
	*new {|real| ^super.new.initSpy(real) }
	initSpy {|real_| real = real_ }
	panic { panics = panics + 1; ^real.panic }
	stop {|... args| ^real.performList(\stop, args) }
	doesNotUnderstand {|selector ... args| ^real.performList(selector, args) }
}
