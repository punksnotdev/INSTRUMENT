// M4: I8TChannel:kill freed its synths but not channelGroup, bus, inbus or
// inputsBus, and left group fx running (+1 group, +6 bus channels per
// `i.fx.rev = \reverb; i.fx.rev = nil`).
TestI8TMixerFixKill : I8TMixerTestCase {
	test_fxChannelCycles_returnBusesAndGroups {
		var base = I8TMixerTestEnv.busChannels, groups, freed;
		10.do {
			main.mixer.fx.perform(\m4rev_, \reverb);
			main.mixer.fx.perform(\m4rev_, nil);
		};
		this.assertEquals(I8TMixerTestEnv.busChannels, base, "bus channels back to baseline after 10 cycles");
		groups = I8TMixerTestTrapAddr.gNews.collect {|m| m[1] };
		freed = I8TMixerTestTrapAddr.freedIDs;
		this.assertEquals(groups.size, 10, "one channel group per cycle");
		this.assert(groups.every {|id| freed.includes(id) }, "every channel group was freed");
	}

	test_killTwice_noThrowNoDoubleFree {
		var base = I8TMixerTestEnv.busChannels, ch, groupFx, err;
		ch = main.mixer.addFxChain(\m4twice, \reverb);
		ch.setGroupFxChain(\reverb);
		groupFx = ch.fxChain[\groupFx_0];
		this.assert(groupFx.notNil, "group fx was set up");
		try { ch.kill; ch.kill } {|e| err = e.errorString };
		main.mixer.fx.rm(\m4twice);
		this.assert(err.isNil, "kill twice does not throw (%)".format(err));
		this.assertEquals(I8TMixerTestEnv.busChannels, base, "bus channels back to baseline");
		this.assert(groupFx.notNil and: { I8TMixerTestTrapAddr.freedIDs.includes(groupFx.synth.nodeID) },
			"group fx synth freed");
		this.assert(ch.fxChain.keys.reject(_ == \channel).isEmpty, "fx chain emptied");
	}
}
