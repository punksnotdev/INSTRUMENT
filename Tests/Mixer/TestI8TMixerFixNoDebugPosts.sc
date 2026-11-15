// M12: debug postln calls fired during normal operation (channel group creation,
// channel.group_, Looper rec/start/stop). Checked in a child sclang's post output.
TestI8TMixerFixNoDebugPosts : I8TMixerTestCase {
	test_normalOperation_postsNoDebugLines {
		var r = I8TMixerTestEnv.runChild("noDebugPosts", 180);
		this.assertEquals(r.exit, 0, "child exits 0 " ++ I8TMixerTestEnv.childInfo(r));
		this.assert(r.output.contains("I8T-SCENARIO end"), "scenario ran to the end");
		["new channel group", "channel group CHANGE", "Duration:", "performRec", "performStart", "performStop"].do {|s|
			this.assert(r.output.contains(s).not, "no '%' post".format(s));
		};
	}
}
