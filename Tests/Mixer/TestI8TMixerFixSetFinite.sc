// M10: I8TChannel:set sent non-finite values (inf, NaN) straight to the server.
TestI8TMixerFixSetFinite : I8TMixerTestCase {
	test_set_rejectsNonFinite {
		var ch = this.putNode(\m10a, \snare).channel, bad;
		I8TMixerTestTrapAddr.resetLog;
		[\amp, \pan, \low, \middle, \high].do {|p|
			[inf, -inf, 0/0, "inf"].do {|v| ch.set(p, v) };
		};
		bad = I8TMixerTestTrapAddr.nSets.select {|m| m.drop(2).any {|v| v.isNumber and: { v.isNaN or: { v.abs == inf } } } };
		this.assert(bad.isEmpty, "no non-finite /n_set sent (% sent)".format(bad.size));
		ch.set(\amp, 0.5);
		this.assert(I8TMixerTestTrapAddr.nSets.any {|m| m[1] == ch.outSynth.nodeID and: { m.includes(0.5) } },
			"finite amp still applied");
	}
}
