// Test environment for the mixer / controller / looper regression tests.
// Builds ONE I8TMain on a never-booted fake server whose NetAddr is an
// I8TMixerTestTrapAddr: every OSC message is logged in-process, nothing is sent.
// Server.default and Server.local are pointed at the fake as well, because some
// code paths fall back to them. The real default server is never touched.
I8TMixerTestEnv {
	classvar <main, <fake;

	*setup {
		var trap;
		if(main.notNil) { ^main };
		trap = I8TMixerTestTrapAddr("127.0.0.1", 57999);
		fake = Server(\agentFake, trap);
		fake.addr = trap;
		fake.latency = 0.2;
		fake.statusWatcher.notified = true;
		fake.statusWatcher.serverRunning = true;
		fake.statusWatcher.slotPut(\sampleRate, 48000);
		Server.default = fake;
		Server.local = fake;
		SynthDescLib.global.servers = IdentitySet[fake];
		SynthDef.synthDefDir = Platform.defaultTempDir +/+ "i8t-mixer-tests/synthdefs/";
		File.mkdir(SynthDef.synthDefDir);
		// load this checkout's synthdefs (not the installed extension's)
		I8TSynthLoader.synthsLoaded = nil;
		I8TSynthLoader().loadSynths(this.repoRoot +/+ "Sounds/SynthDefs/*");
		I8TSynthLoader.synthsLoaded.name = 'root';
		I8TMixerTestTrapAddr.resetLog;
		main = I8TMain(fake);
		I8TNode.graph = main;
		^main
	}

	*repoRoot { ^this.filenameSymbol.asString.dirname.dirname.dirname }

	// audio bus channels currently allocated on the fake server
	*busChannels { ^fake.audioBusAllocator.blocks.collect(_.size).sum }

	// Runs Tests/Mixer/scenarios/<name>.scd in a separate headless sclang under
	// `timeout`, so a hang or crash fails the test instead of the runner, and the
	// child's post window can be inspected. Returns (exit: Integer, output: String).
	*runChild {|name, seconds = 120|
		var dir = Platform.defaultTempDir +/+ "i8t-mixer-tests";
		var conf = dir +/+ "child-conf.yaml";
		var script = this.repoRoot +/+ "Tests/Mixer/scenarios" +/+ name ++ ".scd";
		var out, exit, f;
		File.mkdir(dir);
		f = File(conf, "w");
		f.write("includePaths:\n");
		["Classes", "Extensions", "Tests"].do {|p| f.write("  - " ++ (this.repoRoot +/+ p) ++ "\n") };
		f.write("excludePaths: []\npostInlineWarnings: false\n");
		f.close;
		out = ("QT_QPA_PLATFORM=offscreen timeout % sclang -l % % 2>&1; echo I8T-EXIT=$?"
			.format(seconds, conf.shellQuote, script.shellQuote)).unixCmdGetStdOut;
		exit = out.findRegexp("I8T-EXIT=([0-9]+)");
		exit = if(exit.size >= 2) { exit[1][1].asInteger } { -1 };
		^(exit: exit, output: out)
	}
}

// Records every .set it receives (stand-in for an instrument in controller tests).
I8TMixerTestTarget {
	var <got;
	*new { ^super.new.init }
	init { got = List.new }
	set {|... args| got.add(args) }
	last {|param| var e = got.reverse.detect {|a| a[0] == param }; ^e !? { e[1] } }
}
