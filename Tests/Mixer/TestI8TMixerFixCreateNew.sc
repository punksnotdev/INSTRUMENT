// w1b-mixer item 4 (createNew): each mixer registered its rebuild per server and the newest
// replaced the older, so a second main made with I8TMain(server, true) took the Cmd-. rebuild
// away from the first (its mixer stayed silent after Cmd-.). Now each mixer registers its own
// hooks, and I8TMain:kill frees the mixer, removing them, so a killed main never rebuilds.
TestI8TMixerFixCreateNew : I8TMixerTestCase {
	test_createNew_bothRebuild_killRemovesHooks {
		var r = I8TMixerTestEnv.runChild("createNewKill", 180), o, before, after;
		o = r.output;
		this.assertEquals(r.exit, 0, "child exits 0 " ++ I8TMixerTestEnv.childInfo(r));
		this.assert(o.contains("I8T-CN both first=true second=true"), "Cmd-. rebuilds both mains' mixers " ++ I8TMixerTestEnv.childInfo(r));
		before = o.findRegexp("hooks before kill tree=([0-9]+) boot=([0-9]+)");
		after = o.findRegexp("hooks after kill tree=([0-9]+) boot=([0-9]+)");
		this.assert(before.size >= 3 and: { after.size >= 3 }, "hook counts posted");
		if( before.size >= 3 and: { after.size >= 3 } ) {
			this.assertEquals(after[1][1].asInteger, before[1][1].asInteger - 1, "kill removes the killed main's ServerTree entry");
			this.assertEquals(after[2][1].asInteger, before[2][1].asInteger - 1, "kill removes the killed main's ServerBoot entry");
		};
		this.assert(o.contains("I8T-CN afterKill first=true killed=false"), "after the kill only the live main rebuilds " ++ I8TMixerTestEnv.childInfo(r));
	}
}
