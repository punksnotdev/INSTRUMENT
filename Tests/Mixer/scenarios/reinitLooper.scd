// Child scenario for TestI8TMixerFixLooperReinit (run via I8TMixerTestEnv.runChild).
// After a Cmd-. style re-init (first main killed, new I8TMain, I8TNode.graph NOT
// updated), a looper added to the new main must record through the new sequencer.
Routine({
	var i1 = I8TMixerTestEnv.setup, i2, lp, err;
	0.3.wait;
	i1.kill;
	i2 = I8TMain(I8TMixerTestEnv.fake);
	0.3.wait;
	"I8T-SCENARIO graphIsOld=%".format(I8TNode.graph === i1).postln;
	try { i2[\loop1] = Looper(0); lp = i2[\loop1]; lp.rec } {|e| err = e.errorString };
	"I8T-SCENARIO error=%".format(err).postln;
	"I8T-SCENARIO newSeq=% oldSeq=%".format(
		lp !? { i2.sequencer.slotAt(\loopers)[lp].notNil },
		lp !? { i1.sequencer.slotAt(\loopers)[lp].notNil }).postln;
	0.exit;
}).play(AppClock);
