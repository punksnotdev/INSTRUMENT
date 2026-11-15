// M1: I8TChannel:free with no argument recursed forever (fxChain[\channel] is the
// channel itself). Runs in a child sclang under a timeout so a regression fails
// instead of hanging the runner.
TestI8TMixerFixFree : I8TMixerTestCase {
	test_channelFree_returns {
		var r = I8TMixerTestEnv.runChild("channelFree", 180);
		this.assert(r.output.contains("I8T-SCENARIO channelFree returned") and: { r.exit == 0 },
			"channel.free returns " ++ I8TMixerTestEnv.childInfo(r));
	}

	// R4: after free(), setting fx again must not throw (fxChain was set to nil).
	test_fxAfterFree_doesNotThrow {
		var node = this.putNode(\r4e, \kick), ch = node.channel, fx, err;
		node.fx = \reverb;
		fx = ch.fxChain[\reverb];
		ch.free;
		this.assert(fx.notNil and: { I8TMixerTestTrapAddr.freedIDs.includes(fx.synth.nodeID) }, "fx synth freed");
		this.assert(ch.fxChain.notNil and: { ch.fxChain[\channel] === ch }, "fxChain kept with its channel entry");
		try { node.fx = \delay1 } {|e| err = e.errorString };
		this.assert(err.isNil, "fx after free() does not throw (%)".format(err));
	}
}
