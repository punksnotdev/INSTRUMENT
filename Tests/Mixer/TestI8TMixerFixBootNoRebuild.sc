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

	// review LOW3: after a boot the mixer is stale, but treeReady stayed true (no rebuild bumped the
	// epoch, so ackedEpoch == treeEpoch). A stale mixer's tree is never ready.
	test_serverBoot_treeNotReady {
		var mx = main.mixer;
		0.3.wait; // let an earlier rebuild's ack land
		this.assert(mx.treeReady, "ready before the boot");
		ServerBoot.run(I8TMixerTestEnv.fake);
		I8TMixerTestEnv.fake.initTree;
		0.3.wait;
		this.assert(mx.isStale, "stale after the boot");
		this.assert(mx.treeReady.not, "not ready while stale (acked % tree %)".format(mx.ackedEpoch, mx.treeEpoch));
		mx.instVarPut(\stale, nil);
		this.assert(mx.treeReady, "ready again once no longer stale");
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

	// i8t-review MED1: the warning said "Re-create INSTRUMENT()", but INSTRUMENT() returns the same
	// stale singleton. It must name a command that gives a working mixer, and that command must work.
	test_rebootWarning_namesWorkingCommand {
		var r = I8TMixerTestEnv.runChild("rebootRecover", 120), warn, boot, rec, cmd;
		warn = r.output.findRegexp("WARNING: INSTRUMENT: the server \\(re\\)booted[^\n]*");
		boot = r.output.findRegexp("I8T-RR afterBoot stale=([a-z]+)");
		rec = r.output.findRegexp("I8T-RR recovered stale=([a-z]+) newMixer=([a-z]+)");
		cmd = r.output.findRegexp("I8T-RR afterCmdPeriod rebuilt=([a-z]+)");
		this.assertEquals(r.exit, 0, "child exits cleanly " ++ I8TMixerTestEnv.childInfo(r));
		this.assert(warn.size >= 1 and: { warn[0][1].contains("i.kill; i = INSTRUMENT()") },
			"reboot warning names `i.kill; i = INSTRUMENT()` (%)".format(warn !? { warn[0] !? { warn[0][1] } }));
		this.assert(boot.size >= 2 and: { boot[1][1] == "true" }, "mixer stale after the boot " ++ I8TMixerTestEnv.childInfo(r));
		this.assert(rec.size >= 3 and: { rec[1][1] == "false" } and: { rec[2][1] == "true" },
			"the named command gives a new, non-stale mixer " ++ I8TMixerTestEnv.childInfo(r));
		this.assert(cmd.size >= 2 and: { cmd[1][1] == "true" }, "the new mixer rebuilds on Cmd-. " ++ I8TMixerTestEnv.childInfo(r));
	}
}
