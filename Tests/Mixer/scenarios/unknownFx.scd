// Child scenario for TestI8TMixerFixUnknownFx (run via I8TMixerTestEnv.runChild).
Routine({
	var i = I8TMixerTestEnv.setup;
	0.3.wait;
	i[\a] = \snare;
	"I8T-SCENARIO begin".postln;
	i[\a].channel.setFxChain(\revreb);
	"I8T-SCENARIO end".postln;
	0.exit;
}).play(AppClock);
