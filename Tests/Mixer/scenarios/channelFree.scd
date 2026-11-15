// Child scenario for TestI8TMixerFixFree (run via I8TMixerTestEnv.runChild).
// I8TChannel:free with no argument must return instead of recursing forever.
Routine({
	var i = I8TMixerTestEnv.setup;
	0.3.wait;
	i[\kick] = \kick;
	i[\kick].channel.free;
	"I8T-SCENARIO channelFree returned".postln;
	0.exit;
}).play(AppClock);
