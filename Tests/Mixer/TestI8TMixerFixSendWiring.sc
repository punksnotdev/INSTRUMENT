// R17 (sends): a channel's inputsSynth (which mixes sends from addSource into the
// channel) was created before the channel's bus and inSynth existed: outBus nil
// and target nil, so it sat before the server's default group, outside the mixer,
// and every send was silent. Judged from the /s_new the fake server received.
TestI8TMixerFixSendWiring : I8TMixerTestCase {

	// the /s_new that created node id (nil if none was logged since setUp)
	sNewOf {|id| ^I8TMixerTestTrapAddr.sNews.detect {|m| m[2] == id } }

	argOf {|m, key| var k = m.indexOf(key) ?? { m.indexOf(key.asString) }; ^k !? { m[k + 1] } }

	checkInputs {|label, ch|
		var m = this.sNewOf(ch.inputsSynth.nodeID);
		this.assert(m.notNil, "% inputsSynth /s_new logged".format(label));
		if(m.notNil) {
			this.assertEquals(this.argOf(m, \inBus), ch.inputsBus.index, "% inputsSynth reads inputsBus".format(label));
			this.assertEquals(this.argOf(m, \outBus), ch.bus.index, "% inputsSynth writes the channel bus".format(label));
			// addAction 2 = addBefore, target = inSynth: inside the channel's group
			this.assertEquals(m[3], 2, "% inputsSynth addAction is addBefore".format(label));
			this.assertEquals(m[4], ch.inSynth.nodeID, "% inputsSynth placed before inSynth".format(label));
		};
	}

	test_inputsSynth_insideChannel {
		var k = this.putNode(\swk, \kick).channel;
		this.checkInputs("instrument channel", k);
	}

	test_send_reachesTargetBus {
		var a = this.putNode(\swa, \kick), rev, readers;
		main.mixer.fx.perform(\swrev_, \reverb);
		rev = main.mixer.fx.at(\swrev);
		a.send(rev);
		// the listener (it already worked before the fix)
		this.assert(I8TMixerTestTrapAddr.sNews.any {|m|
			(this.argOf(m, \inBus) == a.channel.bus.index) and: { this.argOf(m, \outBus) == rev.inputsBus.index }
		}, "send listener writes the target's inputsBus");
		// the rest of the chain: whatever reads the target's inputsBus writes the target's bus
		readers = I8TMixerTestTrapAddr.sNews.select {|m| this.argOf(m, \inBus) == rev.inputsBus.index };
		this.assertEquals(readers.size, 1, "one synth reads the target's inputsBus");
		this.assert(readers.every {|m| this.argOf(m, \outBus) == rev.bus.index },
			"the inputsBus reader writes the target's bus (got outBus %)".format(readers.collect {|m| this.argOf(m, \outBus) }));
		main.mixer.fx.perform(\swrev_, nil);
	}

	test_fxChannel_inputsSynth_insideChannel {
		var rev;
		main.mixer.fx.perform(\swrev2_, \reverb);
		rev = main.mixer.fx.at(\swrev2);
		this.checkInputs("fx channel", rev);
		main.mixer.fx.perform(\swrev2_, nil);
	}
}
