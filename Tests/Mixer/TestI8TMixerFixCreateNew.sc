// w1b-mixer item 4 (createNew): each mixer registered its rebuild per server and the newest
// replaced the older, so a second main made with I8TMain(server, true) took the Cmd-. rebuild
// away from the first (its mixer stayed silent after Cmd-.). Now each mixer registers its own
// hooks. I8TMain:kill calls mixer.free, so a killed main's hooks are gone at kill time (review item 4;
// they used to linger, inert, until the next Cmd-. or boot).
TestI8TMixerFixCreateNew : I8TMixerTestCase {
	test_createNew_bothRebuild_killRemovesHooks {
		var r = I8TMixerTestEnv.runChild("createNewKill", 180), o, before, after, ownBefore, ownAfter, afterFree;
		o = r.output;
		this.assertEquals(r.exit, 0, "child exits 0 " ++ I8TMixerTestEnv.childInfo(r));
		this.assert(o.contains("I8T-CN both first=true second=true"), "Cmd-. rebuilds both mains' mixers " ++ I8TMixerTestEnv.childInfo(r));
		before = o.findRegexp("I8T-CN hooks before kill tree=([0-9]+) boot=([0-9]+)");
		after = o.findRegexp("I8T-CN hooks after kill tree=([0-9]+) boot=([0-9]+)");
		ownBefore = o.findRegexp("killed mixer's hooks before kill tree=([0-9]+) boot=([0-9]+)");
		ownAfter = o.findRegexp("killed mixer's hooks after kill tree=([0-9]+) boot=([0-9]+)");
		this.assert([before, after, ownBefore, ownAfter].every {|m| m.size >= 3 }, "hook counts posted " ++ I8TMixerTestEnv.childInfo(r));
		if( [before, after, ownBefore, ownAfter].every {|m| m.size >= 3 } ) {
			this.assertEquals([ownBefore[1][1], ownBefore[2][1]].collect(_.asInteger), [1, 1], "the killed mixer had one ServerTree and one ServerBoot entry");
			this.assertEquals([ownAfter[1][1], ownAfter[2][1]].collect(_.asInteger), [0, 0], "kill removes the killed mixer's ServerTree and ServerBoot entries at once");
			this.assertEquals(after[1][1].asInteger, before[1][1].asInteger - 1, "kill removes exactly one ServerTree entry (the live main keeps its own)");
			this.assertEquals(after[2][1].asInteger, before[2][1].asInteger - 1, "kill removes exactly one ServerBoot entry");
		};
		afterFree = o.findRegexp("hooks after free tree=([0-9]+) boot=([0-9]+)");
		this.assert(afterFree.size >= 3 and: { (afterFree[1][1] == after[1][1]) and: { afterFree[2][1] == after[2][1] } },
			"I8TMain:free after kill removes nothing more (after kill %, after free %)".format(after.collect(_[1]), afterFree.collect(_[1])));
		this.assert(o.contains("I8T-CN afterKill first=true killed=false"), "after the kill only the live main rebuilds " ++ I8TMixerTestEnv.childInfo(r));
	}
}
