// w1b-mixer item 5 (plan PLAN-i8t-sequencer-core-2026-11-21 step M1, invariant I6).
// The mixer's rebuild ends with a /sync and counts a tree epoch. On the matching /synced:
// ackedEpoch := treeEpoch and mixer.changed(\rebuilt, epoch). While a rebuild is in flight a
// further ServerTree run sends nothing, so a double Cmd-. sends ONE rebuild bundle (it sent two).
// The fake server never answers: the trap acks by hand (I8TMixerTestTrapAddr.ackSync / *ack).
TestI8TMixerFixRebuiltSignal : I8TMixerTestCase {

	tearDown {
		I8TMixerTestTrapAddr.ackSync = true;
		super.tearDown;
	}

	// log entries that re-create the mixer's master group (a ParGroup: /p_new): one per rebuild bundle
	rebuildBundles {
		var id = main.mixer.masterGroup.nodeID;
		^I8TMixerTestTrapAddr.log.select {|e|
			e[2].any {|m| m.isArray and: { I8TMixerTestTrapAddr.isCmd(m, 63, "/p_new") } and: { m[1] == id } }
		}
	}

	// let any earlier rebuild's ack land, then start from a clean log
	settle { 0.3.wait; I8TMixerTestTrapAddr.resetLog }

	test_doubleCmdPeriod_oneRebuildBundle {
		this.settle;
		I8TMixerTestEnv.fake.freeAll;
		I8TMixerTestEnv.fake.freeAll;
		0.5.wait;
		this.assertEquals(this.rebuildBundles.size, 1, "double Cmd-.: one rebuild bundle");
		this.assert(main.mixer.treeReady, "the acked epoch is the tree epoch after the ack");
	}

	test_synced_setsAckedEpoch_andFiresRebuilt {
		var mx = main.mixer, before, ids, got = List.new, ctl;
		this.settle;
		I8TMixerTestTrapAddr.ackSync = false;
		before = mx.treeEpoch;
		ctl = SimpleController(mx).put(\rebuilt, {|obj, what, epoch| got.add(epoch) });
		I8TMixerTestEnv.fake.freeAll;
		0.3.wait;
		ids = I8TMixerTestTrapAddr.syncIDs;
		this.assertEquals(ids.size, 1, "the rebuild bundle carries one /sync");
		this.assert(this.rebuildBundles.first[2].last == ["/sync", ids.first], "the /sync is the bundle's last message");
		this.assertEquals(mx.treeEpoch, before + 1, "the rebuild bumps the tree epoch");
		this.assert(mx.treeReady.not, "not ready before the /synced");
		I8TMixerTestTrapAddr.ack(ids.first + 1000, I8TMixerTestEnv.fake.addr);
		this.assert(mx.treeReady.not and: { got.isEmpty }, "another /synced id changes nothing");
		I8TMixerTestTrapAddr.ack(ids.first, I8TMixerTestEnv.fake.addr);
		this.assertEquals(mx.ackedEpoch, mx.treeEpoch, "the /synced acks the epoch");
		this.assertEquals(got.asArray, [mx.treeEpoch], "\\rebuilt fires once with the epoch");
		I8TMixerTestTrapAddr.ack(ids.first, I8TMixerTestEnv.fake.addr);
		this.assertEquals(got.size, 1, "a repeated /synced does not fire again");
		// acked: the next Cmd-. rebuilds again
		I8TMixerTestTrapAddr.resetLog;
		I8TMixerTestEnv.fake.freeAll;
		0.3.wait;
		this.assertEquals(this.rebuildBundles.size, 1, "after the ack the next Cmd-. rebuilds");
		I8TMixerTestTrapAddr.ack(I8TMixerTestTrapAddr.syncIDs.last, I8TMixerTestEnv.fake.addr);
		ctl.remove;
	}

	// a /synced that never comes stops blocking after 2 s
	test_lostSynced_expires {
		var mx = main.mixer;
		this.settle;
		I8TMixerTestTrapAddr.ackSync = false;
		I8TMixerTestEnv.fake.freeAll;
		0.3.wait;
		I8TMixerTestEnv.fake.freeAll;
		0.3.wait;
		this.assertEquals(this.rebuildBundles.size, 1, "a run while the rebuild is in flight sends nothing");
		2.wait;
		I8TMixerTestEnv.fake.freeAll;
		0.3.wait;
		this.assertEquals(this.rebuildBundles.size, 2, "after 2 s without /synced the next Cmd-. rebuilds");
		I8TMixerTestTrapAddr.ack(I8TMixerTestTrapAddr.syncIDs.last, I8TMixerTestEnv.fake.addr);
		this.assert(mx.treeReady, "the late rebuild's /synced acks it");
	}
}
