// M6: `minOutVal + outRange * value` evaluates left to right as (min + range) * v,
// so [200, 5000] mapped to 0..5000 and inverted ranges went negative.
// Input: cc value 0..127 (normalised to 0..1 before mapping).
TestI8TMixerFixControllerRange : UnitTest {
	cmOut {|range, cc|
		var cm = ControllerManager(nil), t = I8TMixerTestTarget.new;
		cm.map((name: \m6knob, protocol: \midi, type: \cc), t, \cutoff, range);
		cm.set((name: \m6knob), cc, 0);
		^t.last(\cutoff)
	}

	deviceOut {|range, cc|
		var d = Device.newCopyArgs(), t = I8TMixerTestTarget.new;
		d.slotPut(\controllers, IdentityDictionary[
			\m6knob -> (target: t, key: \cutoff, range: range, protocol: "midi")
		]);
		d.set((name: \m6knob), cc);
		^t.last(\cutoff)
	}

	test_controllerManager_mapsRange {
		this.assertFloatEquals(this.cmOut([200, 5000], 0), 200, "cc 0 -> 200");
		this.assertFloatEquals(this.cmOut([200, 5000], 127), 5000, "cc 127 -> 5000");
		this.assertFloatEquals(this.cmOut([200, 5000], 63.5), 2600, "cc 63.5 -> 2600");
		this.assertFloatEquals(this.cmOut([5000, 200], 0), 5000, "inverted cc 0 -> 5000");
		this.assertFloatEquals(this.cmOut([5000, 200], 127), 200, "inverted cc 127 -> 200");
	}

	test_device_mapsRange {
		this.assertFloatEquals(this.deviceOut([200, 5000], 0), 200, "cc 0 -> 200");
		this.assertFloatEquals(this.deviceOut([200, 5000], 127), 5000, "cc 127 -> 5000");
		this.assertFloatEquals(this.deviceOut([5000, 200], 0), 5000, "inverted cc 0 -> 5000");
		this.assertFloatEquals(this.deviceOut([5000, 200], 127), 200, "inverted cc 127 -> 200");
	}
}
