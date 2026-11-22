// w1b-mixer item 3: ServerTree runs on every boot as well as after Cmd-.. The mixer's
// rebuild (R10 pt3) then re-created its old node IDs on a freshly booted server, whose
// reset allocator hands the same IDs out again (collisions). After a boot the mixer is
// stale: it never rebuilds again, not even on a later Cmd-., and warns once.
// The boot is driven as ServerStatusWatcher:prFinalizeBoot does it: ServerBoot.run, then initTree.
TestI8TMixerFixBootNoRebuild : I8TMixerTestCase {

	createdIDs {
		var ids = List.new;
		I8TMixerTestTrapAddr.messages.do {|m|
			if( I8TMixerTestTrapAddr.isCmd(m, 9, "/s_new") ) { ids.add(m[2]) };
			if( I8TMixerTestTrapAddr.isCmd(m, 21, "/g_new") or: { I8TMixerTestTrapAddr.isCmd(m, 63, "/p_new") } ) {
				m.drop(1).clump(3).do {|t| ids.add(t[0]) }
			};
		};
		^ids
	}

	mixerIDs {|mx| ^[main.parGroup, mx.masterGroup, mx.mixNodeGroup, mx.groupsNodeGroup, mx.fxNodeGroup].collect(_.nodeID)
		++ mx.master.collect {|ch| ch.outSynth.nodeID } }

	test_serverBoot_doesNotRebuild {
		var mx = main.mixer, ids, hit;
		I8TMixerTestTrapAddr.resetLog;
		ServerBoot.run(I8TMixerTestEnv.fake);
		I8TMixerTestEnv.fake.initTree;
		0.5.wait;
		ids = this.createdIDs;
		hit = this.mixerIDs(mx).select {|id| ids.includes(id) };
		this.assert(hit.isEmpty, "boot: no old mixer node re-created (%)".format(hit));

		// a later Cmd-. on the rebooted server must not rebuild either
		I8TMixerTestTrapAddr.resetLog;
		I8TMixerTestEnv.fake.freeAll;
		0.5.wait;
		ids = this.createdIDs;
		hit = this.mixerIDs(mx).select {|id| ids.includes(id) };
		this.assert(hit.isEmpty, "Cmd-. after the boot: no old mixer node re-created (%)".format(hit));

		// the shared test main keeps working for the other tests
		mx.instVarPut(\stale, nil);
	}

	test_free_removesServerHooks {
		var r = I8TMixerTestEnv.runChild("mixerFreeHooks", 180), before, after;
		before = r.output.findRegexp("I8T-HOOKS before boot ([0-9]+) tree ([0-9]+)");
		after = r.output.findRegexp("I8T-HOOKS after boot ([0-9]+) tree ([0-9]+)");
		this.assertEquals(r.exit, 0, "child exits cleanly " ++ I8TMixerTestEnv.childInfo(r));
		// the fake server carries one ServerBoot entry that is not the mixer's (measured on the base): compare counts
		this.assert(before.size >= 3 and: { after.size >= 3 }, "hook counts posted " ++ I8TMixerTestEnv.childInfo(r));
		if( before.size >= 3 and: { after.size >= 3 } ) {
			this.assertEquals(after[1][1].asInteger, before[1][1].asInteger - 1, "freeing INSTRUMENT removes its ServerBoot entry");
			this.assertEquals(before[2][1].asInteger, 1, "one ServerTree entry while INSTRUMENT lives");
			this.assertEquals(after[2][1].asInteger, 0, "freeing INSTRUMENT removes its ServerTree entry");
		};
	}
}
