// L13(a) review MED-1 (8775103): the limiter's node was only created as the completion message
// of the async /d_recv of its def, so a level_ / bypass_ before that hit a missing node, the node
// then came up with the old state, and the set-twice guard turned a repeat into a no-op. Now the
// node is created only once the def is on the server, with the state as it is then, and the
// setters send /n_set only after that. Judged by a child (scenarios/limiterAsync.scd) whose fake
// server finishes async commands only when told to, through I8TLimiterServerModel.
TestI8TMixerFixLimiterAsync : I8TMixerTestCase {
	classvar result;

	run { ^result ?? { result = I8TMixerTestEnv.runChild("limiterAsync", 150) } }

	line {|name, step| ^this.run.output.findRegexp("I8T-LA % % ([^\n]*)".format(name, step)) }

	ok {|name, step|
		var m = this.line(name, step);
		this.assert(m.size >= 2 and: { m[1][1] == "ok" }, "% / %: % %".format(name, step,
			if( m.size >= 2 ) { m[1][1] } { "no line" }, I8TMixerTestEnv.childInfo(this.run)));
	}

	test_childFinishes {
		this.assertEquals(this.run.exit, 0, "child exits 0 " ++ I8TMixerTestEnv.childInfo(this.run));
		this.assert(this.run.output.contains("I8T-SCENARIO limiterAsync finished"), "child finished");
	}

	// level_ / bypass_ before the def lands: the node comes up with them, no /n_set fails;
	// the same values again send nothing and change nothing; a new value reaches the node
	test_settersBeforeTheDef { ["beforeDef", "repeat", "after"].do {|s| this.ok("setters", s) } }

	// R10: Cmd-. (and a setter after it) before the def lands
	test_cmdPeriodBeforeTheDef { ["landed", "nextCmdPeriod"].do {|s| this.ok("cmdPeriodBeforeDef", s) } }

	test_doubleCmdPeriod { ["beforeDef", "afterDef"].do {|s| this.ok("doubleCmdPeriod", s) } }

	test_createNew { ["first", "second", "firstAfterCmdPeriod", "secondAfterCmdPeriod"].do {|s| this.ok("createNew", s) } }

	// I8TMixer:free (I8TMain:kill) stops the wait: a killed main gets no limiter node later
	test_killBeforeTheDef { this.ok("killBeforeDef", "node") }

	// review of 4db9ca1 (MED): kill frees the limiter's node; a setter after it sends nothing; the
	// next main's limiter is then the only one (the reviewer's repro)
	test_killFreesTheNode { ["made", "freed", "setterAfterKill", "newMain", "oneNode"].do {|s| this.ok("killAfterDef", s) } }

	// ten create/kill cycles (killed after and before the def lands) leave no limiter node
	test_killCyclesLeaveNoNode { ["nodes", "failures"].do {|s| this.ok("killCycles", s) } }

	test_killBetweenCmdPeriodAndRebuild { this.ok("killInCmdPeriod", "node") }

	// review of 4db9ca1 (LOW): a /synced between a Cmd-.'s /g_freeAll and the rebuild makes no
	// /s_new into the freed group; the rebuild creates the node with the state
	test_syncedBetweenCmdPeriodAndRebuild { ["rebuilt", "after"].do {|s| this.ok("syncedInCmdPeriod", s) } }

	// review of b496c59 (MED-2): once the server quit or (re)booted, the limiter's node ID can
	// belong to another node. No /n_free (kill), /n_set (setters, which only store the state) or
	// /s_new names it any more, whichever signal came: ServerQuit, ServerBoot (the mixer stale)
	test_serverQuitForgetsTheNode { ["made", "setters", "kill"].do {|s| this.ok("serverQuit", s) } }
	test_serverBootForgetsTheNode { ["made", "setters", "kill"].do {|s| this.ok("serverBoot", s) } }
	// a quit or a boot while the def is pending: no node later under the old ID
	test_quitBeforeTheDef { this.ok("quitBeforeDef", "noOldID") }
	test_bootBeforeTheDef { this.ok("bootBeforeDef", "noOldID") }

	// review round 4 of 41bf977 (MED-1): an allocator reset on a server that keeps running
	// (Server:clientID_, e.g. s.notify_(false); s.notify_(true)) must not make the limiter forget
	// its node: a setter after it reaches the node, and kill frees it
	test_allocatorResetOnARunningServerKeepsTheNode { ["made", "setters", "kill"].do {|s| this.ok("allocKeeps", s) } }
	test_allocatorResetBeforeTheDefKeepsTheNode { ["made", "kill"].do {|s| this.ok("allocKeepsBeforeDef", s) } }

	// review round 5 of 10f9b30 (MED): a quit with notify off runs no ServerQuit (serverRunning was
	// already false), and another Server object booting on the port marks nothing stale. The
	// newAllocators of Server:quit (hasBooted false by then) must make the limiter forget its node:
	// no setter or kill names the old ID after it. The same for a stand-alone mixer (no ServerBoot
	// hook) after notify off, quit and a boot of the same Server object (review LOW, case A7)
	test_quitWithNotifyOffForgetsTheNode { ["made", "noServerQuit", "noOldID"].do {|s| this.ok("quitNotifyOff", s) } }
	test_quitWithNotifyOffStandaloneMixer { this.ok("quitNotifyOffStandalone", "noOldID") }

	// review of b496c59 (LOW): kill takes off every hook the limiter registered
	test_killRemovesTheHooks {
		["cmdPeriod", "serverQuit", "newAllocators"].do {|h|
			this.ok("hooks", h ++ "Registered");
			this.ok("hooks", h ++ "Removed");
		}
	}
}
