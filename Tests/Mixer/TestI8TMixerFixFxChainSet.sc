// M8: I8TFXChain:set also hit the \channel entry, so i.a.fx.set(\amp, 0.2)
// changed the channel volume.
TestI8TMixerFixFxChainSet : I8TMixerTestCase {
	test_fxSet_doesNotTouchChannel {
		var ch = this.putNode(\m8a, \snare).channel, fx, outID, sets;
		ch.setFxChain(\reverb);
		fx = ch.fxChain.values.detect(_.isKindOf(I8TSynth));
		this.assert(fx.notNil, "fx set up");
		outID = ch.outSynth.nodeID;
		I8TMixerTestTrapAddr.resetLog;
		ch.fxChain.set(\amp, 0.2);
		sets = I8TMixerTestTrapAddr.nSets;
		this.assert(sets.any {|m| m[1] == outID }.not, "no /n_set on the channel outSynth");
		this.assert(fx.notNil and: { sets.any {|m| m[1] == fx.synth.nodeID } }, "fx synth was set");
	}
}
