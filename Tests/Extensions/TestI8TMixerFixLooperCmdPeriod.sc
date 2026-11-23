// w1b-mixer item 4: Cmd-. frees the looper's synths. Its loopRead synths are registered,
// so NodeWatcher's Cmd-. clear forgets them (measured), but the loopWrite (recording) synth
// was not: recSynths kept the dead node, and stopRecording later freed it again.
// Cmd-. is driven as CmdPeriod does it for these objects: NodeWatcher.cmdPeriod, then freeAll.
TestI8TMixerFixLooperCmdPeriod : I8TMixerTestCase {
	test_cmdPeriod_forgetsRecSynth {
		var lp = this.newLooper(0), rec, recID;
		lp.recordBuffer(0);
		rec = lp.instVarAt(\recSynths)[0];
		this.assert(rec.isKindOf(Synth), "recording");
		recID = rec.nodeID;
		NodeWatcher.cmdPeriod;
		I8TMixerTestEnv.fake.freeAll;
		0.5.wait;
		this.assert(lp.instVarAt(\recSynths)[0].isNil, "Cmd-. forgets the dead loopWrite");
		this.assert(lp.durations[0].notNil, "the layer keeps the length recorded up to Cmd-.");
		I8TMixerTestTrapAddr.resetLog;
		lp.stopRecording(0);
		this.assert(I8TMixerTestTrapAddr.freedIDs.includes(recID).not, "stopRecording does not free the dead loopWrite again");
	}
}
