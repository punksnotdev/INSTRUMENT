// M1: I8TChannel:free with no argument recursed forever (fxChain[\channel] is the
// channel itself). Runs in a child sclang under a timeout so a regression fails
// instead of hanging the runner.
TestI8TMixerFixFree : I8TMixerTestCase {
	test_channelFree_returns {
		var r = I8TMixerTestEnv.runChild("channelFree", 90);
		this.assert(r.output.contains("I8T-SCENARIO channelFree returned") and: { r.exit == 0 },
			"channel.free returns (child exit=%)".format(r.exit));
	}
}
