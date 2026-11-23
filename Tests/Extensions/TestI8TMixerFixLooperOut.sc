// w1b item 1: loopRead was created without \out (default 0), so a looper played
// straight to the hardware out, past its channel and the master: i.volume, the
// channel strip and the master never reached it. It now writes its channel's inbus.
TestI8TMixerFixLooperOut : I8TMixerTestCase {

	argOf {|m, key| var k = m.indexOf(key) ?? { m.indexOf(key.asString) }; ^k !? { m[k + 1] } }

	loopReads { ^I8TMixerTestTrapAddr.sNews.select {|m| m[1].asSymbol == \loopRead } }

	test_loopRead_writesItsChannelInbus {
		var lp = this.putNode(\lpOut, this.newLooper(0)), ch = lp.channel, reads, m;
		this.assert(ch.isKindOf(I8TChannel), "the mixer gave the looper a channel");
		lp.recordBuffer(0);
		lp.durations[0] = 2;
		I8TMixerTestTrapAddr.resetLog;
		lp.performStart(0);
		reads = this.loopReads;
		this.assertEquals(reads.size, 1, "one loopRead");
		m = reads.first;
		this.assertEquals(m !? { this.argOf(m, \out) }, ch.inbus.index,
			"loopRead \\out is the channel's inbus (%), got %".format(ch.inbus.index, m !? { this.argOf(m, \out) }));
		// inSynth (tail of the channel group) reads that inbus, so loopRead must run before it
		this.assertEquals(m !? { m[4] }, ch.getchannelGroup.nodeID, "loopRead in the channel group");
		this.assertEquals(m !? { m[3] }, 0, "loopRead at the head of it (before inSynth)");
	}

	// a layer already playing when the looper is given an outbus follows it
	test_playingLayer_followsNewOutbus {
		var lp = this.newLooper(0), play, sets;
		lp.recordBuffer(0);
		lp.durations[0] = 2;
		lp.performStart(0);
		play = lp.playSynths[0];
		// (no \out arg means the def's default, 0)
		this.assertEquals(this.argOf(this.loopReads.last, \out) ? 0, 0, "stand-alone looper still plays to 0");
		I8TMixerTestTrapAddr.resetLog;
		lp.outbus = 40;
		sets = I8TMixerTestTrapAddr.nSets.select {|m| m[1] == play.nodeID and: { this.argOf(m, \out) == 40 } };
		this.assertEquals(sets.size, 1, "the playing loopRead is moved to the new outbus");
		lp.performStop(0);
	}
}
