// Review follow-up: after Cmd-. and a new INSTRUMENT(), Looper rec/start/stop went
// through main.sequencer, and main is I8TNode.graph (the killed first main), so rec
// registered in the old sequencer and recording never started. Runs in a child
// sclang because it kills the main the other tests share.
TestI8TMixerFixLooperReinit : I8TMixerTestCase {
	test_recAfterReinit_usesNewSequencer {
		var r = I8TMixerTestEnv.runChild("reinitLooper", 180);
		this.assertEquals(r.exit, 0, "child exits 0 " ++ I8TMixerTestEnv.childInfo(r));
		this.assert(r.output.contains("I8T-SCENARIO graphIsOld=true"), "graph still points at the first main");
		this.assert(r.output.contains("I8T-SCENARIO error=nil"), "add + rec do not throw");
		this.assert(r.output.contains("I8T-SCENARIO newSeq=true oldSeq=false"), "rec registered in the new sequencer only");
	}
}
