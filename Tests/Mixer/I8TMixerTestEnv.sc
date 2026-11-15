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
		SynthDef.synthDefDir = this.tmpDir +/+ "synthdefs/";
		File.mkdir(SynthDef.synthDefDir);
		// load this checkout's synthdefs (not the installed extension's)
		I8TSynthLoader.synthsLoaded = nil;
		I8TSynthLoader().loadSynths(this.repoRoot +/+ "Sounds/SynthDefs/*");
		I8TSynthLoader.synthsLoaded.name = 'root';
		I8TMixerTestTrapAddr.resetLog;
		main = I8TMain(fake);
		^main
	}

	// Per-process scratch dir (synthdefs, child confs), removed when sclang exits.
	// Per process because several runners (other lanes, combined trees) share
	// this host's temp dir and would otherwise overwrite each other's child conf.
	*tmpDir {
		var dir = Platform.defaultTempDir +/+ "i8t-mixer-tests" +/+ thisProcess.pid.asString;
		if(File.exists(dir).not) {
			File.mkdir(dir);
			ShutDown.add({ ("rm -rf " ++ dir.shellQuote).systemCmd });
		};
		^dir
	}

	// Body of a child scenario (Tests/Mixer/scenarios/*.scd): sets up the fake
	// main, runs func (no waits inside), and always exits: 0 when func returns,
	// 1 on an error, 2 from a watchdog, each with an I8T-SCENARIO line saying why.
	*scenario {|name, func, seconds = 60|
		SystemClock.sched(seconds, { "I8T-SCENARIO % watchdog".format(name).postln; 2.exit });
		Routine({
			var i = this.setup;
			0.3.wait;
			try {
				func.value(i);
				"I8T-SCENARIO % finished".format(name).postln;
				0.exit;
			} {|e|
				"I8T-SCENARIO % error %".format(name, e.errorString).postln;
				1.exit;
			};
		}).play(AppClock);
	}

	// short context for assert messages about a child run
	*childInfo {|r| ^"[exit %, tail: %]".format(r.exit, r.output.keep(-600).replace("\n", " | ")) }

	*repoRoot { ^this.filenameSymbol.asString.dirname.dirname.dirname }

	// audio bus channels currently allocated on the fake server
	*busChannels { ^fake.audioBusAllocator.blocks.collect(_.size).sum }

	// Runs Tests/Mixer/scenarios/<name>.scd in a separate headless sclang under
	// `timeout`, so a hang or crash fails the test instead of the runner, and the
	// child's post window can be inspected. Returns (exit: Integer, output: String).
	*runChild {|name, seconds = 120|
		var conf = this.tmpDir +/+ "child-" ++ name ++ ".yaml";
		var script = this.repoRoot +/+ "Tests/Mixer/scenarios" +/+ name ++ ".scd";
		var out, exit, f;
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
