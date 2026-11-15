// Child scenario for TestI8TMixerFixFree (run via I8TMixerTestEnv.runChild).
// I8TChannel:free with no argument must return instead of recursing forever.
I8TMixerTestEnv.scenario("channelFree", {|i|
	i[\kick] = \kick;
	i[\kick].channel.free;
	"I8T-SCENARIO channelFree returned".postln;
});
