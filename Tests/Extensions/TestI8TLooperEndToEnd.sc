// End-to-end Looper test through the real sequencer bar routine, on I8THeadless's
// fake server (nothing is booted; every OSC message is kept in memory).
//
// `i.loop1 = Looper(0)`, then for layers 0 and 1: rec -> bar -> start -> bar ->
// stop -> bar, then a re-record of layer 0 while it plays. Checked after every step:
// the looper state changes on the bar (not before), the bar routine is still
// playing, and the OSC: /b_alloc + loopWrite in the looper group on rec, the rec
// synth freed and a loopRead on the recorded buffer on start, the loopRead released
// on stop, and on a re-record the old buffer kept until its play synth's /n_end.
// The whole scenario runs again after a Cmd-. style re-init (first main killed,
// a new I8TMain, I8TNode.graph untouched, the looper re-added).
//
// Guards: b046e8e (processLoopers iterated with .do and killed the bar routine on
// the first rec) and 4529922 (after a re-init, Looper rec/start/stop went to the
// killed main's sequencer).
//
// The scenario kills the main it builds, so it runs in a child sclang
// (Tests/Extensions/scenarios/looperEndToEnd.scd), once per run; both test
// methods read its output.
TestI8TLooperEndToEnd : UnitTest {
	classvar result;

	*repoRoot { ^this.filenameSymbol.asString.dirname.dirname.dirname }

	// Runs the scenario in its own headless sclang under `timeout`, so a hang or a
	// crash fails the test instead of the runner. Returns (exit:, output:).
	*runChild {|seconds = 200|
		var root = this.repoRoot, stamp = Date.getDate.stamp ++ "_" ++ 1000000.rand;
		var dir = Platform.defaultTempDir +/+ "i8t-looper-e2e";
		var conf = dir +/+ "conf_%.yaml".format(stamp);
		var script = root +/+ "Tests/Extensions/scenarios/looperEndToEnd.scd";
		var out, exit;
		File.mkdir(dir);
		File.use(conf, "w", {|f|
			f.write("includePaths:\n");
			["Classes", "Extensions", "Tests"].do {|p| f.write("  - " ++ (root +/+ p) ++ "\n") };
			f.write("excludePaths: []\npostInlineWarnings: false\n");
		});
		out = ("I8T_SYNTHDEF_DIR=% QT_QPA_PLATFORM=offscreen timeout % sclang -l % % 2>&1; echo I8T-EXIT=$?"
			.format((dir +/+ "synthdefs").shellQuote, seconds, conf.shellQuote, script.shellQuote)).unixCmdGetStdOut;
		File.delete(conf);
		exit = out.findRegexp("I8T-EXIT=([0-9]+)");
		exit = if(exit.size >= 2) { exit[1][1].asInteger } { -1 };
		^(exit: exit, output: out)
	}

	*result {
		if(result.isNil) { result = this.runChild };
		^result
	}

	// assertion per scenario line of `phase`: every check reported, none failed
	checkPhase {|phase, expectedOk|
		var r = this.class.result;
		var lines = r.output.split($\n).select {|l| l.beginsWith("I8T-LOOPER " ++ phase ++ " ") };
		var oks = lines.select {|l| l.contains(" ok ") };
		var fails = lines.select {|l| l.contains(" FAIL ") };
		this.assert(r.output.contains("I8T-LOOPER-DONE"), "% scenario finished (child exit %)".format(phase, r.exit));
		fails.do {|l| this.assert(false, l) };
		this.assertEquals(fails.size, 0, "% checks failed".format(phase));
		this.assertEquals(oks.size, expectedOk, "% checks passed".format(phase));
	}

	test_firstMain_recStartStop_onTheBar {
		this.checkPhase("first", 50);
	}

	test_afterReinit_recStartStop_onTheBar {
		this.checkPhase("reinit", 52);
		this.assertEquals(this.class.result.exit, 0, "child exits 0");
	}
}
