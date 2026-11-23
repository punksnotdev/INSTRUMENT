// Child scenario for TestI8TMixerFixBootNoRebuild (run via I8TMixerTestEnv.runChild).
// Freeing INSTRUMENT (I8TMain:free -> I8TMixer:free) must leave no ServerTree / ServerBoot
// entry of its mixer behind. Posts the entry counts before and after.
I8TMixerTestEnv.scenario("mixerFreeHooks", {|i|
	var s = i.server, count;
	count = {|cls| (cls.objects !? {|o| o.at(s) } ? []).size };
	"I8T-HOOKS before boot % tree %".format(count.(ServerBoot), count.(ServerTree)).postln;
	i.free;
	"I8T-HOOKS after boot % tree %".format(count.(ServerBoot), count.(ServerTree)).postln;
});
