// Child scenario for TestI8TMixerFixUnknownFx (run via I8TMixerTestEnv.runChild).
I8TMixerTestEnv.scenario("unknownFx", {|i|
	i[\a] = \snare;
	"I8T-SCENARIO begin".postln;
	i[\a].channel.setFxChain(\revreb);
	"I8T-SCENARIO end".postln;
});
