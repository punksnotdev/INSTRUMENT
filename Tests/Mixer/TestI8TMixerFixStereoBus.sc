// R17 (d): the mixer bus (what the master channels read, and what channels write
// to once their outbus is assigned) was 1 channel. audioBus reads and writes 2,
// so the right side spilled into whatever bus was allocated next.
TestI8TMixerFixStereoBus : I8TMixerTestCase {

	argOf {|m, key| var k = m.indexOf(key) ?? { m.indexOf(key.asString) }; ^k !? { m[k + 1] } }

	test_mixerBus_isStereo {
		this.assertEquals(main.mixer.bus.numChannels, 2, "mixer bus has 2 channels");
	}

	// no other channel's bus may start on the mixer bus's second channel
	test_mixerBus_rightChannel_notShared {
		var right = main.mixer.bus.index + 1;
		var k = this.putNode(\sbk, \kick).channel;
		var others = main.mixer.liveChannels.asArray.collect {|ch|
			[ch.bus, ch.inputsBus, ch.inbus].select(_.isKindOf(Bus))
		}.flatten.reject {|b| b.index == main.mixer.bus.index };
		this.assert(others.every {|b| (right < b.index) or: { right > (b.index + b.numChannels - 1) } },
			"bus % (mixer bus right channel) is not part of any channel bus".format(right));
	}
}
