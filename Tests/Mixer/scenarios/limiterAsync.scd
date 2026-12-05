// Child script for TestI8TMixerFixLimiterAsync (run via I8TMixerTestEnv.runChild). Review MED-1
// of 8775103: the limiter's node must end up with the client's level and bypass whatever the
// order of setters, Cmd-., double Cmd-. and createNew around the async /d_recv of its def.
// The fake server answers no /sync by itself here (ackSync false): I8TLimiterServerModel.ackAll
// is the moment the async commands finish. Each case builds its own main (createNew) and judges
// it with I8TLimiterServerModel; it posts "I8T-LA <case> <step> ok" or "... FAIL <why>".
// Not a .scenario: it needs waits for the ServerTree runs.
SystemClock.sched(100, { "I8T-SCENARIO limiterAsync watchdog".postln; 2.exit });
I8TMixerTestTrapAddr.ackSync = false;
Routine({
	var i = I8TMixerTestEnv.setup, fake = I8TMixerTestEnv.fake, acked = Set.new;
	var fresh, judge, ack, panic, cmdPeriod, oldID, says, afterReset, quitNotifyOff;
	0.3.wait;
	// a new main (createNew) and a model for its limiter; the log starts with its creation
	fresh = {
		var m;
		I8TMixerTestTrapAddr.resetLog;
		m = I8TMain(fake, true);
		[m, I8TLimiterServerModel(m.mixer.limiter.synth.nodeID, m.parGroup.nodeID, m.mixer.masterGroup.nodeID)]
	};
	judge = {|name, step, m, model|
		var why;
		model.feed;
		why = model.check(m.mixer.limiter);
		"I8T-LA % % %".format(name, step, if( why.isEmpty ) { "ok" } { "FAIL " ++ why }).postln;
	};
	ack = { I8TLimiterServerModel.ackAll(fake.addr, acked); 0.2.wait };
	// the parts of a real Cmd-. that matter here: CmdPeriod frees every non-permanent OSCFunc and
	// tells the limiters, the server frees all nodes and runs ServerTree (the mixers' rebuilds)
	// in a fork, so after this returns and before the next wait the rebuild has not run yet
	panic = {
		CmdPeriod.objects.copy.do {|o|
			if( o.isKindOf(AbstractResponderFunc) or: { o.isKindOf(I8TMasterLimiter) } ) { o.cmdPeriod }
		};
		fake.freeAll;
	};
	cmdPeriod = { panic.value; 0.5.wait };

	// 1. setters before the def is on the server, then the same values again, then a new one
	{
		var mm = fresh.value, m = mm[0], model = mm[1], lim = m.mixer.limiter;
		lim.level_(-6);
		lim.bypass_(true);
		ack.value;
		judge.("setters", "beforeDef", m, model);
		lim.level_(-6);
		lim.bypass_(true);
		judge.("setters", "repeat", m, model);
		lim.level_(-2);
		lim.bypass_(false);
		judge.("setters", "after", m, model);
		m.kill;
	}.value;

	// 2. Cmd-. before the def lands; a setter between the Cmd-. and the def
	{
		var mm = fresh.value, m = mm[0], model = mm[1], lim = m.mixer.limiter;
		lim.level_(-5);
		cmdPeriod.value;
		lim.bypass_(true);
		ack.value;
		judge.("cmdPeriodBeforeDef", "landed", m, model);
		cmdPeriod.value; ack.value;
		judge.("cmdPeriodBeforeDef", "nextCmdPeriod", m, model);
		m.kill;
	}.value;

	// 3. double Cmd-. before the def lands, then a double Cmd-. after it, with setters around them
	{
		var mm = fresh.value, m = mm[0], model = mm[1], lim = m.mixer.limiter;
		panic.value; panic.value; 0.8.wait;
		lim.level_(-7);
		ack.value;
		judge.("doubleCmdPeriod", "beforeDef", m, model);
		lim.bypass_(true);
		panic.value; panic.value; 0.8.wait;
		ack.value;
		judge.("doubleCmdPeriod", "afterDef", m, model);
		m.kill;
	}.value;

	// 4. createNew: two mains made back to back, each set before its def lands, then a Cmd-.
	{
		var a, b, ma, mb, ia, ib;
		I8TMixerTestTrapAddr.resetLog;
		ma = I8TMain(fake, true);
		mb = I8TMain(fake, true);
		a = I8TLimiterServerModel(ma.mixer.limiter.synth.nodeID, ma.parGroup.nodeID, ma.mixer.masterGroup.nodeID);
		b = I8TLimiterServerModel(mb.mixer.limiter.synth.nodeID, mb.parGroup.nodeID, mb.mixer.masterGroup.nodeID);
		ma.mixer.limiter.level_(-4);
		mb.mixer.limiter.bypass_(true);
		ack.value;
		judge.("createNew", "first", ma, a);
		judge.("createNew", "second", mb, b);
		cmdPeriod.value; ack.value;
		judge.("createNew", "firstAfterCmdPeriod", ma, a);
		judge.("createNew", "secondAfterCmdPeriod", mb, b);
		ma.kill; mb.kill;
	}.value;

	// 5. a main killed before its def lands makes no node
	{
		var mm = fresh.value, m = mm[0], model = mm[1];
		m.kill;
		ack.value;
		model.feed;
		"I8T-LA killBeforeDef node %".format(if( model.node.isNil ) { "ok" } { "FAIL a node was made" }).postln;
	}.value;

	// review of 4db9ca1 (MED): a killed main took its limiter node with it nowhere: it stayed at the
	// tail of the old masterGroup, ran last and clipped with settings nobody could reach.
	// 6. the reviewer's repro: kill after the node exists, then a new main
	{
		var mm = fresh.value, m = mm[0], model = mm[1], lim = m.mixer.limiter, m2, model2;
		lim.level_(-12);
		ack.value;
		judge.("killAfterDef", "made", m, model);
		m.kill;
		model.feed;
		"I8T-LA killAfterDef freed %".format(if( model.node.isNil ) { "ok" } { "FAIL the node is still there" }).postln;
		// a setter on the killed main's limiter sends nothing (its node is gone)
		lim.level_(-3); lim.bypass_(true);
		model.feed;
		"I8T-LA killAfterDef setterAfterKill %".format(if( model.failures.isEmpty ) { "ok" } { "FAIL " ++ model.failures.join("; ") }).postln;
		m2 = I8TMain(fake, true);
		model2 = I8TLimiterServerModel(m2.mixer.limiter.synth.nodeID, m2.parGroup.nodeID, m2.mixer.masterGroup.nodeID);
		m2.mixer.limiter.bypass_(true);
		ack.value;
		model.feed;
		judge.("killAfterDef", "newMain", m2, model2);
		"I8T-LA killAfterDef oneNode %".format(if( model.node.isNil and: { model2.node.notNil } ) { "ok" } { "FAIL old % new %".format(model.node.notNil, model2.node.notNil) }).postln;
		m2.kill;
	}.value;

	// 7. ten create/kill cycles, half killed after the node exists, half before the def lands;
	// then every /sync is answered: no limiter node may be left, and nothing may fail
	{
		var models = List.new, left, failed;
		I8TMixerTestTrapAddr.resetLog;
		10.do {|k|
			var m = I8TMain(fake, true);
			models.add(I8TLimiterServerModel(m.mixer.limiter.synth.nodeID, m.parGroup.nodeID, m.mixer.masterGroup.nodeID));
			m.mixer.limiter.level_(-12);
			if( k.even ) { ack.value };
			m.kill;
		};
		ack.value;
		models.do(_.feed);
		left = models.count {|mo| mo.node.notNil };
		failed = models.collect(_.failures).flatten;
		"I8T-LA killCycles nodes %".format(if( left == 0 ) { "ok" } { "FAIL % limiter nodes left".format(left) }).postln;
		"I8T-LA killCycles failures %".format(if( failed.isEmpty ) { "ok" } { "FAIL " ++ failed.join("; ") }).postln;
	}.value;

	// 8. a kill between a Cmd-. and its rebuild: no node comes back
	{
		var mm = fresh.value, m = mm[0], model = mm[1];
		ack.value;
		panic.value;
		m.kill;
		0.5.wait; ack.value;
		model.feed;
		"I8T-LA killInCmdPeriod node %".format(if( model.node.isNil and: { model.failures.isEmpty } ) { "ok" } { "FAIL node % %".format(model.node.notNil, model.failures.join("; ")) }).postln;
	}.value;

	// review of 4db9ca1 (LOW): a /synced landing between a Cmd-.'s /g_freeAll and the rebuild sent
	// an /s_new into the freed masterGroup ("FAILURE IN SERVER /s_new Group N not found"); the
	// rebuild carries the node instead
	// 9. the def lands right after the Cmd-. (before the next wait lets ServerTree run)
	{
		var mm = fresh.value, m = mm[0], model = mm[1], lim = m.mixer.limiter;
		lim.level_(-8);
		panic.value;
		I8TLimiterServerModel.ackAll(fake.addr, acked);
		0.5.wait; ack.value;
		judge.("syncedInCmdPeriod", "rebuilt", m, model);
		lim.bypass_(true);
		judge.("syncedInCmdPeriod", "after", m, model);
		m.kill;
	}.value;

	// review of b496c59 (MED-2): after the server quit or rebooted, the allocator hands the
	// limiter's node ID out again, and a stale main's kill sent /n_free to it (freeing an
	// unrelated node), its setters /n_set. After a quit or a (re)boot (ServerQuit, or the mixer
	// stale) no command may name the old ID; the setters only store the state.
	// oldID: the messages logged from index `from` on that name the node ID id
	oldID = {|from, id|
		var hits = List.new, log = I8TMixerTestTrapAddr.log ? [];
		(log.size - from).max(0).do {|k|
			log[from + k][2].do {|m|
				if( m.isArray and: {
					(I8TMixerTestTrapAddr.isCmd(m, 11, "/n_free") and: { m.drop(1).includes(id) })
					or: { I8TMixerTestTrapAddr.isCmd(m, 15, "/n_set") and: { m[1] == id } }
					or: { I8TMixerTestTrapAddr.isCmd(m, 9, "/s_new") and: { m[2] == id } }
				} ) { hits.add(m[0].asString) };
			};
		};
		hits
	};
	says = {|name, step, bad| "I8T-LA % % %".format(name, step, if( bad.isEmpty ) { "ok" } { "FAIL " ++ bad }).postln };
	// a node made, then reset (what the server did), then setters and a kill
	afterReset = {|name, reset|
		var mm = fresh.value, m = mm[0], model = mm[1], lim = m.mixer.limiter, id = lim.synth.nodeID, mark, hits;
		lim.level_(-6);
		ack.value;
		model.feed;
		says.(name, "made", if( model.node.notNil ) { "" } { "no node before the reset" });
		mark = I8TMixerTestTrapAddr.log.size;
		reset.value;
		lim.level_(-3); lim.bypass_(true);
		hits = oldID.(mark, id);
		says.(name, "setters", if( hits.isEmpty and: { lim.level == -3 and: { lim.bypass } } ) { "" } {
			"% to the old ID %; level % bypass %".format(hits, id, lim.level, lim.bypass) });
		mark = I8TMixerTestTrapAddr.log.size;
		m.kill;
		hits = oldID.(mark, id);
		says.(name, "kill", if( hits.isEmpty ) { "" } { "% to the old ID %".format(hits, id) });
	};
	// review round 4 of 41bf977 (MED-1): newAllocators also comes from Server:clientID_ on a
	// server that keeps running (s.notify_(false); s.notify_(true)). Its node is still there, so
	// the limiter must not forget it: a setter after it reaches the node, and kill frees it.
	// (the fake is booted: hasBooted true, as on a running server; round 5 resets only when it is false)
	// 10. the allocator reset on a running server, after the node exists
	{
		var mm = fresh.value, m = mm[0], model = mm[1], lim = m.mixer.limiter;
		lim.level_(-6);
		ack.value;
		judge.("allocKeeps", "made", m, model);
		fake.newAllocators;
		lim.level_(-3); lim.bypass_(true);
		judge.("allocKeeps", "setters", m, model);
		m.kill;
		model.feed;
		says.("allocKeeps", "kill", if( model.node.isNil and: { model.failures.isEmpty } ) { "" } {
			"node left % %".format(model.node.notNil, model.failures.join("; ")) });
	}.value;
	// 10b. the same while the def is pending: the node is made when the def lands, with the state
	{
		var mm = fresh.value, m = mm[0], model = mm[1], lim = m.mixer.limiter;
		fake.newAllocators;
		lim.level_(-5);
		ack.value;
		judge.("allocKeepsBeforeDef", "made", m, model);
		m.kill;
		model.feed;
		says.("allocKeepsBeforeDef", "kill", if( model.node.isNil and: { model.failures.isEmpty } ) { "" } {
			"node left % %".format(model.node.notNil, model.failures.join("; ")) });
	}.value;
	// 11. ServerQuit alone (the server process is gone: a quit or a crash)
	afterReset.("serverQuit", { ServerQuit.run(fake) });
	// 12. ServerBoot alone (a reboot: the mixer marks itself stale, which the limiter checks)
	afterReset.("serverBoot", { ServerBoot.run(fake) });
	// 13. a quit (or crash) while the def is still pending: the old server's /synced (if one
	// still came) makes no /s_new with the old ID; neither do a setter nor the kill
	{
		var mm = fresh.value, m = mm[0], lim = m.mixer.limiter, id = lim.synth.nodeID, mark, hits;
		mark = I8TMixerTestTrapAddr.log.size;
		ServerQuit.run(fake);
		ack.value;
		lim.level_(-4);
		m.kill;
		hits = oldID.(mark, id);
		says.("quitBeforeDef", "noOldID", if( hits.isEmpty ) { "" } { "% to the old ID %".format(hits, id) });
	}.value;
	// 13b. the same with a boot (the mixer stale) while the def is pending
	{
		var mm = fresh.value, m = mm[0], lim = m.mixer.limiter, id = lim.synth.nodeID, mark, hits;
		mark = I8TMixerTestTrapAddr.log.size;
		ServerBoot.run(fake);
		ack.value;
		lim.level_(-4);
		m.kill;
		hits = oldID.(mark, id);
		says.("bootBeforeDef", "noOldID", if( hits.isEmpty ) { "" } { "% to the old ID %".format(hits, id) });
	}.value;
	// 14. kill takes every hook the limiter registered off (review of b496c59, LOW): CmdPeriod,
	// ServerQuit, newAllocators. A leaked hook keeps the killed limiter alive and running on every Cmd-. / quit
	{
		var mm = fresh.value, m = mm[0], lim = m.mixer.limiter, hooks;
		hooks = {[
			["cmdPeriod", CmdPeriod.objects.includes(lim)],
			["serverQuit", (ServerQuit.objects.at(fake) ? []).includes(lim)],
			["newAllocators", NotificationCenter.registrationExists(fake, \newAllocators, lim)]
		]};
		ack.value;
		hooks.value.do {|h| says.("hooks", h[0] ++ "Registered", if( h[1] ) { "" } { "not registered" }) };
		m.kill;
		hooks.value.do {|h| says.("hooks", h[0] ++ "Removed", if( h[1] ) { "still registered after kill" } { "" }) };
	}.value;

	// review round 5 of 10f9b30 (MED): a quit with notify off. ServerStatusWatcher:serverRunning_
	// runs ServerQuit only on a change, and notify_(false) had already made serverRunning false, so
	// no ServerQuit comes; and when a DIFFERENT Server object boots on that port nothing marks the
	// mixer stale. Server:quit's newAllocators (hasBooted already false there) is then the only
	// signal: after it no command may name the old ID. quitNotifyOff: a quit as Server:quit does it
	// with notify off (the status watcher quits without a ServerQuit, then newAllocators); the
	// fake is made running again afterwards
	quitNotifyOff = {|then|
		var quitRan = false, qf = { quitRan = true };
		ServerQuit.add(qf, fake);
		fake.statusWatcher.notified = false;
		fake.quit(watchShutDown: false);
		ServerQuit.remove(qf, fake);
		then.value(quitRan);
		fake.statusWatcher.notified = true;
		fake.statusWatcher.serverRunning = true;
	};
	// 15. the main's limiter (the reviewer's A9: then another Server object boots on the port)
	{
		var mm = fresh.value, m = mm[0], model = mm[1], lim = m.mixer.limiter, id = lim.synth.nodeID, mark;
		lim.level_(-6);
		ack.value;
		model.feed;
		says.("quitNotifyOff", "made", if( model.node.notNil ) { "" } { "no node before the quit" });
		mark = I8TMixerTestTrapAddr.log.size;
		quitNotifyOff.({|quitRan|
			says.("quitNotifyOff", "noServerQuit", if( quitRan ) { "ServerQuit ran: not the notify-off quit" } { "" });
			lim.level_(-12.5); lim.bypass_(true);
			m.kill;
			says.("quitNotifyOff", "noOldID", oldID.(mark, id).collect {|h| "% to the old ID %".format(h, id) }.join("; "));
		});
	}.value;
	// 15b. a stand-alone (non-main) mixer, which has no ServerBoot hook (the reviewer's A7): notify
	// off, quit, then the same Server object boots (ServerBoot marks only the main's mixer stale)
	{
		var mm = fresh.value, m = mm[0], mx, lim, id, mark;
		mx = I8TMixer(m); mx.setupMaster;
		lim = mx.limiter; id = lim.synth.nodeID;
		lim.level_(-6);
		ack.value;
		mark = I8TMixerTestTrapAddr.log.size;
		quitNotifyOff.({|quitRan|
			ServerBoot.run(fake);
			lim.level_(-12.5); lim.bypass_(true);
			mx.free; m.kill;
			says.("quitNotifyOffStandalone", "noOldID", oldID.(mark, id).collect {|h| "% to the old ID %".format(h, id) }.join("; "));
		});
	}.value;

	"I8T-SCENARIO limiterAsync finished".postln;
	0.exit;
}).play(AppClock);
