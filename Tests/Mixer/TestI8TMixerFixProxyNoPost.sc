// L13(d) item F1: creating a Proxy posted "input not a nodeproxy" twice (super.new's chain
// calls Proxy:init with no proxy before *new's own call). Only Proxy(x) with x not a
// NodeProxy reports it now, once. Checked in a child sclang's post output.
TestI8TMixerFixProxyNoPost : I8TMixerTestCase {
	var r;

	// occurrences of the message between two phase markers of the child's output
	countIn {|from, to|
		var out = r.output, a = out.find("I8T-PHASE " ++ from), b = out.find("I8T-PHASE " ++ to);
		if( a.isNil or: { b.isNil } or: { a > b } ) { ^nil };
		^out.copyRange(a, b - 1).findAll("input not a nodeproxy").size
	}

	test_proxyCreationPostsNothing_errorStillReports {
		r = I8TMixerTestEnv.runChild("proxyNoPost", 180);
		this.assertEquals(r.exit, 0, "child exits 0 " ++ I8TMixerTestEnv.childInfo(r));
		this.assert(r.output.contains("I8T-SCENARIO end"), "scenario ran to the end");
		this.assertEquals(this.countIn("put", "direct"), 0, "i[key] = NodeProxy posts no 'input not a nodeproxy'");
		this.assertEquals(this.countIn("direct", "error"), 0, "Proxy(aNodeProxy) posts no 'input not a nodeproxy'");
		this.assertEquals(this.countIn("error", "done"), 1, "Proxy(3) reports it, once");
	}
}
