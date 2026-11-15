// M11: an unknown fx name (i.a.fx = \revreb) was silently ignored.
// The warning goes to the post window, so the scenario runs in a child sclang.
TestI8TMixerFixUnknownFx : I8TMixerTestCase {
	test_unknownFx_warns {
		var r = I8TMixerTestEnv.runChild("unknownFx", 180), part;
		part = r.output.findRegexp("I8T-SCENARIO begin[\\s\\S]*I8T-SCENARIO end");
		part = if(part.notEmpty) { part[0][1] } { "" };
		this.assertEquals(r.exit, 0, "child exits 0 " ++ I8TMixerTestEnv.childInfo(r));
		this.assert(part.contains("WARNING") and: { part.contains("revreb") }, "warning names the unknown fx");
	}
}
