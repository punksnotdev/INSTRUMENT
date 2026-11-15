// Child scenario for TestI8TMixerFixNoDebugPosts (run via I8TMixerTestEnv.runChild).
// Exercises the paths that used to post debug lines during normal operation.
Routine({
	var i = I8TMixerTestEnv.setup, lp, ch;
	0.3.wait;
	i[\a] = \snare;
	ch = i[\a].channel;
	try { ch.group = Group.basicNew(i.server, 4242) } {|e| ("I8T-SCENARIO error " ++ e.errorString).postln };
	lp = Looper(0);
	lp.performRec(0);
	lp.performStart(0);
	lp.performStop(0);
	"I8T-SCENARIO end".postln;
	0.exit;
}).play(AppClock);
