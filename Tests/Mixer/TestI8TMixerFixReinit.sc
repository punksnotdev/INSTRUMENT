// Review B1 of b51fff4: instrument and fx channels were built without main_:, so
// they took main from I8TNode.graph, which keeps pointing at the first I8TMain.
// After a re-init the kill scan then searched the old mixer. Runs in a child
// sclang because it kills the main the other tests share.
TestI8TMixerFixReinit : I8TMixerTestCase {
	test_killAfterReinit_scansNewMixer {
		var r = I8TMixerTestEnv.runChild("reinitMain", 180);
		this.assertEquals(r.exit, 0, "child exits 0 " ++ I8TMixerTestEnv.childInfo(r));
		this.assert(r.output.contains("I8T-SCENARIO graphIsOld=true"), "graph still points at the first main");
		this.assert(r.output.contains("toMixer=true"), "a re-pointed to the new mixer's bus");
		this.assert(r.output.contains("collide=false"), "a does not write into the new fx inbus");
	}
}
