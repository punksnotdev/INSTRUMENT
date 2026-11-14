// M2: the documented `i.loop1 = Looper(0)` threw "nil.parGroup": the constructor
// chain runs Looper:init again with a nil main.
TestI8TMixerFixLooperNew : I8TMixerTestCase {
	test_looperNew_constructs {
		var lp, err;
		try { lp = Looper(0) } {|e| err = e.errorString };
		this.assert(err.isNil, "Looper(0) does not throw (%)".format(err));
		this.assert(lp.isKindOf(Looper), "Looper(0) returns a Looper");
		this.assert(lp !? { lp.group.isKindOf(AbstractGroup) } ? false, "looper has a group");
		this.assert(lp !? { lp.bus == 0 } ? false, "looper bus is 0");
	}

	test_putLooper_constructs {
		var node, err;
		try { node = this.putNode(\loopM2, Looper(0)) } {|e| err = e.errorString };
		this.assert(err.isNil, "i.loop1 = Looper(0) does not throw (%)".format(err));
		this.assert(node.isKindOf(Looper), "main holds the looper");
	}
}
