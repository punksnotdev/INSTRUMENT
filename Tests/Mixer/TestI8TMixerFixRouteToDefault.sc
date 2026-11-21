// R17 (g): disconnect / routeToDefault (also used when a connected target is
// killed) sent a channel to bus 0, the hardware out, bypassing the master, and
// left channel.outbus nil. Now it goes back to the bus the channel was built
// with: the mixer bus, or the hardware out for the master channels.
TestI8TMixerFixRouteToDefault : I8TMixerTestCase {

	lastOutSet {|ch|
		var m = I8TMixerTestTrapAddr.nSets.select {|m| m[1] == ch.outSynth.nodeID and: { m.includes(\outBus) } }.last;
		^m !? { m[m.indexOf(\outBus) + 1] }
	}

	test_disconnect_backToMixerBus {
		var k = this.putNode(\rdk, \kick).channel, rev, mb = main.mixer.bus.index;
		main.mixer.fx.perform(\rdrev_, \reverb);
		rev = main.mixer.fx.at(\rdrev);
		k.connect(rev);
		k.disconnect;
		this.assertEquals(this.lastOutSet(k), mb, "server: outSynth back on the mixer bus");
		this.assertEquals(k.outbus, main.mixer.bus, "outbus is the mixer bus again");
		this.assertEquals(k.currentOutIndex, mb, "currentOutIndex is the mixer bus");
		k.connect(rev);
		main.mixer.fx.perform(\rdrev_, nil);
		this.assertEquals(this.lastOutSet(k), mb, "killing the connected target re-points to the mixer bus");
	}

	test_master_routeToDefault_staysOnHardwareOut {
		var m = main.mixer.master[0], hw = main.server.outputBus.index;
		m.routeToDefault;
		this.assertEquals(this.lastOutSet(m), hw, "master outSynth stays on the hardware out");
		this.assertEquals(m.outbus, main.server.outputBus, "master outbus is the hardware out");
	}
}
