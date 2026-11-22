// w1b-mixer sub-item fxSet: I8TChannel:fxSet(name, parameter, value) only accepted a
// plain Synth, but the fx chain holds I8TSynths, so it never set anything. It now sets
// the control through I8TSynth:set (which also keeps the value for the Cmd-. rebuild).
TestI8TMixerFixChannelFxSet : I8TMixerTestCase {

	setsOf {|id, param| ^I8TMixerTestTrapAddr.nSets.select {|m| (m[1] == id) and: { m.drop(2).clump(2).any {|p| (p[0] == param) or: { p[0] == param.asString } } } } }

	test_channelFxSet_setsTheFx {
		var k = this.putNode(\cfxs, \kick).channel, fx, id, sets;
		k.setFxChain(\reverb);
		fx = k.fx[\reverb];
		this.assert(fx.isKindOf(I8TSynth), "reverb in the chain");
		id = fx.synth.nodeID;
		I8TMixerTestTrapAddr.resetLog;
		k.fxSet(\reverb, \room, 0.9);
		sets = this.setsOf(id, \room);
		this.assertEquals(sets.size, 1, "one /n_set room to the reverb (%)".format(sets.collect(_.cs)));
		this.assertFloatEquals(fx.userParams[\room] ? -1, 0.9, "value kept for the rebuild");

		// a non-number, or an fx the channel lacks, still sends nothing
		I8TMixerTestTrapAddr.resetLog;
		k.fxSet(\reverb, \room, "x");
		k.fxSet(\nope, \room, 0.5);
		this.assert(I8TMixerTestTrapAddr.nSets.isEmpty, "bad value / unknown fx send nothing");
		k.setFxChain(nil);
	}
}
