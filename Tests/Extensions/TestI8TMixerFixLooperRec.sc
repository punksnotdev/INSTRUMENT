// M9: every Looper rec allocated a new 60 s buffer without freeing the old one,
// overwrote recSynths[layer] without freeing it, and Synth(\loopWrite) had no
// target so it went to Server.default.
TestI8TMixerFixLooperRec : I8TMixerTestCase {
	test_recTwice_freesOldBufferAndSynth_targetsGroup {
		var lp = Looper(0), buf1, bufnum1, writes, freed;
		I8TMixerTestTrapAddr.resetLog;
		lp.recordBuffer(0);
		buf1 = lp.buffers[0];
		bufnum1 = buf1.bufnum; // Buffer:free nils bufnum
		lp.recordBuffer(0);
		writes = I8TMixerTestTrapAddr.sNews.select {|m| m[1].asSymbol == \loopWrite };
		freed = I8TMixerTestTrapAddr.freedIDs;
		this.assertEquals(writes.size, 2, "two loopWrite synths");
		this.assert(I8TMixerTestTrapAddr.bufFreed.includes(bufnum1), "first buffer freed");
		this.assert(writes.size == 2 and: { freed.includes(writes[0][2]) }, "first rec synth freed");
		this.assert(writes.notEmpty and: { writes.every {|m| m[4] == lp.group.nodeID } }, "loopWrite targets the looper group");
		this.assert(lp.buffers[0] !== buf1, "layer holds the new buffer");
	}
}
