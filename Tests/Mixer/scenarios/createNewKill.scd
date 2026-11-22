// Child script for TestI8TMixerFixCreateNew (run via I8TMixerTestEnv.runChild).
// A second main made with createNew must not take the Cmd-. rebuild from the first: both
// mixers rebuild. Killing a main removes its ServerTree / ServerBoot entries and it no
// longer rebuilds; its hooks remove themselves at the next Cmd-. (removal at kill itself is
// DEFERRED until w1b-api lands: I8TMain is its file). Not a .scenario: it needs waits for the ServerTree runs.
SystemClock.sched(90, { "I8T-SCENARIO createNewKill watchdog".postln; 2.exit });
Routine({
	var i = I8TMixerTestEnv.setup, fake = I8TMixerTestEnv.fake, m2, rebuilt, count;
	rebuilt = {|mx| I8TMixerTestTrapAddr.messages.select {|m|
		I8TMixerTestTrapAddr.isCmd(m, 63, "/p_new") or: { I8TMixerTestTrapAddr.isCmd(m, 21, "/g_new") } }
		.collect {|m| m.drop(1).clump(3).collect(_.first) }.flatten.includes(mx.masterGroup.nodeID) };
	count = {|cls| (cls.objects !? {|o| o.at(fake) } ? []).size };
	0.3.wait;
	m2 = I8TMain(fake, true);
	0.3.wait;
	I8TMixerTestTrapAddr.resetLog;
	fake.freeAll; 0.8.wait;
	"I8T-CN both first=% second=%".format(rebuilt.(i.mixer), rebuilt.(m2.mixer)).postln;
	"I8T-CN hooks before kill tree=% boot=%".format(count.(ServerTree), count.(ServerBoot)).postln;
	m2.kill;
	"I8T-CN hooks after kill tree=% boot=%".format(count.(ServerTree), count.(ServerBoot)).postln;
	I8TMixerTestTrapAddr.resetLog;
	fake.freeAll; 0.8.wait;
	"I8T-CN afterKill first=% killed=%".format(rebuilt.(i.mixer), rebuilt.(m2.mixer)).postln;
	"I8T-CN hooks after Cmd-. tree=% boot=%".format(count.(ServerTree), count.(ServerBoot)).postln;
	"I8T-SCENARIO createNewKill finished".postln;
	0.exit;
}).play(AppClock);
