// M2: the documented `i.loop1 = Looper(0)` threw "nil.parGroup": the constructor
// chain runs Looper:init again with a nil main.
TestI8TMixerFixLooperNew : I8TMixerTestCase {
	test_looperNew_constructs {
		var lp, err;
		try { lp = this.newLooper(0) } {|e| err = e.errorString };
		this.assert(err.isNil, "Looper(0) does not throw (%)".format(err));
		this.assert(lp.isKindOf(Looper), "Looper(0) returns a Looper");
		this.assert(lp !? { lp.group.isKindOf(AbstractGroup) } ? false, "looper has a group");
		this.assert(lp !? { lp.bus == 0 } ? false, "looper bus is 0");
	}

	test_putLooper_constructs {
		var node, err;
		try { node = this.putNode(\loopM2, this.newLooper(0)) } {|e| err = e.errorString };
		this.assert(err.isNil, "i.loop1 = Looper(0) does not throw (%)".format(err));
		this.assert(node.isKindOf(Looper), "main holds the looper");
	}

	// R5: the constructor chain used to run a full init twice (2 groups per Looper).
	test_looperNew_buildsOneGroup {
		var lp, base = I8TMixerTestEnv.busChannels;
		I8TMixerTestTrapAddr.resetLog;
		lp = this.newLooper(3);
		this.assertEquals(I8TMixerTestTrapAddr.gNews.size, 1, "one /g_new per Looper");
		this.assertEquals(lp.bus, 3, "bus argument kept");
		// at most the 2-channel fx bus I8TSynthInstrument allocated per instance
		// (another lane drops it); a second init would make it 4
		this.assert((I8TMixerTestEnv.busChannels - base) <= 2,
			"no more than 2 bus channels allocated (got %)".format(I8TMixerTestEnv.busChannels - base));
	}
}
