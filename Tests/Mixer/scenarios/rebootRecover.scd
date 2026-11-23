// Child script for TestI8TMixerFixBootNoRebuild:test_rebootWarning_namesWorkingCommand (run via
// I8TMixerTestEnv.runChild). After a server (re)boot the mixer is stale and warns once; the command
// the warning names, `i.kill; i = INSTRUMENT()`, must give a main whose mixer is not stale and
// rebuilds on Cmd-.. Plain INSTRUMENT() returns the same stale singleton (posted for contrast).
// Not a .scenario: it needs waits for the ServerBoot / ServerTree runs.
SystemClock.sched(90, { "I8T-SCENARIO rebootRecover watchdog".postln; 2.exit });
Routine({
	var i = I8TMixerTestEnv.setup, fake = I8TMixerTestEnv.fake, old, rebuilt;
	rebuilt = {|mx| I8TMixerTestTrapAddr.messages.select {|m|
		I8TMixerTestTrapAddr.isCmd(m, 63, "/p_new") or: { I8TMixerTestTrapAddr.isCmd(m, 21, "/g_new") } }
		.collect {|m| m.drop(1).clump(3).collect(_.first) }.flatten.includes(mx.masterGroup.nodeID) };
	0.3.wait;
	old = i.mixer;
	ServerBoot.run(fake);
	fake.initTree;
	0.5.wait;
	"I8T-RR afterBoot stale=% plainSame=%".format(old.isStale, INSTRUMENT().mixer === old).postln;
	// the command the warning names
	i.kill; i = INSTRUMENT();
	"I8T-RR recovered stale=% newMixer=%".format(i.mixer.isStale, i.mixer !== old).postln;
	I8TMixerTestTrapAddr.resetLog;
	fake.freeAll; 0.8.wait;
	"I8T-RR afterCmdPeriod rebuilt=%".format(rebuilt.(i.mixer)).postln;
	"I8T-SCENARIO rebootRecover finished".postln;
	0.exit;
}).play(AppClock);
