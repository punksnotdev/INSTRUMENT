// Child scenario for TestI8TMixerFixLooperReinit (run via I8TMixerTestEnv.runChild).
// After a Cmd-. style re-init (first main killed, new I8TMain, I8TNode.graph NOT
// updated), a looper added to the new main must record through the new sequencer.
I8TMixerTestEnv.scenario("reinitLooper", {|i1|
	var i2, lp;
	i1.kill;
	i2 = I8TMain(I8TMixerTestEnv.fake);
	"I8T-SCENARIO graphIsOld=%".format(I8TNode.graph === i1).postln;
	i2[\loop1] = Looper(0);
	lp = i2[\loop1];
	lp.rec;
	"I8T-SCENARIO error=nil".postln;
	"I8T-SCENARIO newSeq=% oldSeq=%".format(
		i2.sequencer.slotAt(\loopers)[lp].notNil,
		i1.sequencer.slotAt(\loopers)[lp].notNil).postln;
});
