// Child scenario for TestI8TMixerFixProxyNoPost (run via I8TMixerTestEnv.runChild).
// Phases are fenced by marker lines; the test counts "input not a nodeproxy" between them.
I8TMixerTestEnv.scenario("proxyNoPost", {|i|
	var np = NodeProxy.audio(i.server, 2), np2 = NodeProxy.audio(i.server, 2);
	np.source = { SinOsc.ar(440) * 0.1 };
	"I8T-PHASE put".postln;
	i[\pxNoPost] = np;
	"I8T-PHASE direct".postln;
	Proxy(np2);
	"I8T-PHASE error".postln;
	Proxy(3);
	"I8T-PHASE done".postln;
	np.clear; np2.clear;
	"I8T-SCENARIO end".postln;
});
