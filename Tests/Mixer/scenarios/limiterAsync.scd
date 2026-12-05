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
	var fresh, judge, ack, panic, cmdPeriod;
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

	"I8T-SCENARIO limiterAsync finished".postln;
	0.exit;
}).play(AppClock);
