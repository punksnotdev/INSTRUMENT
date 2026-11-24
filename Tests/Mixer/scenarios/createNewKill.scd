// Child script for TestI8TMixerFixCreateNew (run via I8TMixerTestEnv.runChild).
// A second main made with createNew must not take the Cmd-. rebuild from the first: both
// mixers rebuild. Killing a main removes its ServerTree / ServerBoot entries at once (I8TMain:kill
// calls mixer.free) and it no longer rebuilds. Not a .scenario: it needs waits for the ServerTree runs.
SystemClock.sched(90, { "I8T-SCENARIO createNewKill watchdog".postln; 2.exit });
Routine({
	var i = I8TMixerTestEnv.setup, fake = I8TMixerTestEnv.fake, m2, rebuilt, count, own, tf, bf;
	rebuilt = {|mx| I8TMixerTestTrapAddr.messages.select {|m|
		I8TMixerTestTrapAddr.isCmd(m, 63, "/p_new") or: { I8TMixerTestTrapAddr.isCmd(m, 21, "/g_new") } }
		.collect {|m| m.drop(1).clump(3).collect(_.first) }.flatten.includes(mx.masterGroup.nodeID) };
	count = {|cls| (cls.objects !? {|o| o.at(fake) } ? []).size };
	// entries of cls that are one of the given functions
	own = {|cls, fs| (cls.objects !? {|o| o.at(fake) } ? []).count {|f| fs.any {|g| g === f } } };
	0.3.wait;
	m2 = I8TMain(fake, true);
	0.3.wait;
	I8TMixerTestTrapAddr.resetLog;
	fake.freeAll; 0.8.wait;
	"I8T-CN both first=% second=%".format(rebuilt.(i.mixer), rebuilt.(m2.mixer)).postln;
	"I8T-CN hooks before kill tree=% boot=%".format(count.(ServerTree), count.(ServerBoot)).postln;
	tf = m2.mixer.instVarAt(\treeFunc); bf = m2.mixer.instVarAt(\bootFunc);
	"I8T-CN killed mixer's hooks before kill tree=% boot=%".format(own.(ServerTree, [tf]), own.(ServerBoot, [bf])).postln;
	m2.kill;
	"I8T-CN hooks after kill tree=% boot=%".format(count.(ServerTree), count.(ServerBoot)).postln;
	"I8T-CN killed mixer's hooks after kill tree=% boot=%".format(own.(ServerTree, [tf]), own.(ServerBoot, [bf])).postln;
	I8TMixerTestTrapAddr.resetLog;
	fake.freeAll; 0.8.wait;
	"I8T-CN afterKill first=% killed=%".format(rebuilt.(i.mixer), rebuilt.(m2.mixer)).postln;
	"I8T-CN hooks after Cmd-. tree=% boot=%".format(count.(ServerTree), count.(ServerBoot)).postln;
	// I8TMain:free after kill calls mixer.free a second time: harmless, the live main keeps its hooks
	m2.free;
	"I8T-CN hooks after free tree=% boot=%".format(count.(ServerTree), count.(ServerBoot)).postln;
	"I8T-SCENARIO createNewKill finished".postln;
	0.exit;
}).play(AppClock);
