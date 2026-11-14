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

	// R1: kill must not free buses a connected source still writes to (the
	// allocator hands them straight to the next channel).
	test_killConnectedTarget_repointsSource {
		var a = this.putNode(\r1a, \kick).channel, b = this.putNode(\r1b, \snare).channel;
		var rev, dly, owned, outSets, effective, held;
		main.mixer.fx.perform(\r1rev_, \reverb);
		rev = main.mixer.fx.at(\r1rev);
		a.connect(rev);
		rev.send(b);
		main.mixer.fx.perform(\r1rev_, nil);
		main.mixer.fx.perform(\r1dly_, \delay1);
		dly = main.mixer.fx.at(\r1dly);
		owned = [dly.inputsBus, dly.inbus, dly.bus].collect(_.index);
		outSets = I8TMixerTestTrapAddr.nSets.select {|m| m[1] == a.outSynth.nodeID and: { m.includes(\outBus) } };
		effective = outSets.last !? {|m| m[m.indexOf(\outBus) + 1] };
		this.assert(effective.notNil and: { owned.includes(effective).not },
			"a.outSynth does not write to dly's buses (outBus % vs %)".format(effective, owned));
		held = [a, b, dly].collect {|c| [c.outbus, c.inbus, c.bus, c.inputsBus, c.firstOutbus] }.flatten.select(_.isKindOf(Bus));
		this.assert(held.every {|bus| bus.index.notNil }, "no live channel holds a freed Bus");
		main.mixer.fx.perform(\r1dly_, nil);
	}
}
