// M9: every Looper rec allocated a new 60 s buffer without freeing the old one,
// overwrote recSynths[layer] without freeing it, and Synth(\loopWrite) had no
// target so it went to Server.default.
TestI8TMixerFixLooperRec : I8TMixerTestCase {
	test_recTwice_freesOldBufferAndSynth_targetsGroup {
		var lp = this.newLooper(0), buf1, bufnum1, writes, freed;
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

	// R2: re-recording a layer while it plays must not free (and so hand out
	// again) the buffer the running loopRead still reads.
	test_reRecWhilePlaying_keepsPlayingBuffer {
		var lp = this.newLooper(0), play, bufnum0;
		lp.recordBuffer(0);
		lp.durations[0] = 2;
		lp.performStart(0);
		play = lp.playSynths[0];
		bufnum0 = lp.buffers[0].bufnum;
		I8TMixerTestTrapAddr.resetLog;
		lp.recordBuffer(0);
		this.assert(I8TMixerTestTrapAddr.bufFreed.includes(bufnum0).not, "playing buffer not freed by re-rec");
		this.assert(lp.buffers[0].bufnum != bufnum0, "new recording gets a different bufnum");
		lp.performStop(0);
		play.changed(\n_end); // the fake server sends no /n_end: simulate the release finishing
		this.assert(I8TMixerTestTrapAddr.bufFreed.includes(bufnum0), "old buffer freed once the play synth ended");
		this.assert(lp.playSynths[0].isNil, "ended play synth forgotten");
	}
}
