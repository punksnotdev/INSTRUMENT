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
	// the parts of a real Cmd-. that matter here: CmdPeriod frees every non-permanent OSCFunc,
	// the server frees all nodes and runs ServerTree (the mixers' rebuilds)
	panic = {
		CmdPeriod.objects.copy.do {|o| if( o.isKindOf(AbstractResponderFunc) ) { o.cmdPeriod } };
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

	"I8T-SCENARIO limiterAsync finished".postln;
	0.exit;
}).play(AppClock);
