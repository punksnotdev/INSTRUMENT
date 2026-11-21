// Child scenario for TestI8TMixerFixReinit (run via I8TMixerTestEnv.runChild).
// After a Cmd-. style re-init (first main killed, new I8TMain, I8TNode.graph NOT
// updated), killing an fx channel must re-point writers in the NEW mixer.
I8TMixerTestEnv.scenario("reinitMain", {|i1|
	var i2, a, ra, dd, out;
	i1.kill;
	i2 = I8TMain(I8TMixerTestEnv.fake);
	"I8T-SCENARIO graphIsOld=%".format(I8TNode.graph === i1).postln;
	i2[\a] = \kick; a = i2[\a].channel;
	i2.mixer.fx.perform(\ra_, \reverb); ra = i2.mixer.fx.at(\ra);
	a.connect(ra);
	I8TMixerTestTrapAddr.resetLog;
	i2.mixer.fx.perform(\ra_, nil);
	dd = i2.mixer.addFxChain(\dd, \delay1);
	out = I8TMixerTestTrapAddr.nSets.select {|m| m[1] == a.outSynth.nodeID and: { m.includes(\outBus) } }.last;
	out = out !? { out[out.indexOf(\outBus) + 1] };
	"I8T-SCENARIO aOut=% currentOut=% mixerBus=% toMixer=% ddIn=% collide=%".format(out, a.currentOutIndex,
		i2.mixer.bus.index, (out == i2.mixer.bus.index) and: { a.currentOutIndex == i2.mixer.bus.index }, dd.inbus.index,
		[out, a.currentOutIndex].includes(dd.inbus.index)).postln;
});
