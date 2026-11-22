// Headless runner for every test class that can run without a booted server.
// No server is booted; I8TUnitTest.main is an I8TMain on I8THeadless's fake
// server (it swallows all OSC in memory, see Tests/Utilities/I8THeadless.sc).
//
// sclang needs a class-library config that includes this checkout, e.g.
//   includePaths: [<repo>/Classes, <repo>/Extensions, <repo>/Tests]
// then:
//   QT_QPA_PLATFORM=offscreen timeout 300 sclang -l <conf.yaml> Tests/runAllHeadless.scd
// Exits 0 when everything that ran passed, 1 otherwise.
//
// Not run here, on purpose:
//   TestINSTRUMENT            boots Server(\TestINSTRUMENT) on the default address
//                             (localhost:57110 = the live-coding server). Its tearDown
//                             is only a driver for the I8TUnitTest classes below.
//   TestSequencerTiming.scd   s.waitForBoot on the default server.
(
var classes = [
	// pure-language
	TestI8TScale, TestI8THarmony, TestI8TControllerSpec, TestI8TParser,
	TestI8TGuard, TestI8THeadlessSweep, TestI8TTryInvariant,
	// need I8TUnitTest.main (fake-server I8TMain)
	TestI8TSequencer, TestI8TFolder, TestI8TSynthLoader, TestI8TMain,
	TestI8TChannel, TestI8TMixer, TestSynthPlayer, TestInstrumentGroup,
	TestInstrumentGroupManagement,
	// live-coding API fixes (own fake-server main per test)
	TestI8TApiFixes,
	// wave 1 lane L1 (API / naming)
	TestI8TW1Api,
];
// TestINSTRUMENT boots a server on the default address; TestAudio is a
// placeholder (assert(false)) for a routing check that needs a real server.
var skipped = [TestINSTRUMENT, TestAudio];
// Lane suites with their own environment (their own trapped fake server and
// I8TMain via I8TMain(fake), which returns the singleton): they fail when they
// share a process with the classes above, so each runs in a child sclang.
var childRunners = [
	"Tests/Core/Instruments/runSynthTests.scd",
	"Tests/Mixer/runMixerTests.scd",
	"Tests/Core/Sequencing/runSequencerTests.scd",
	"Tests/Extensions/runLooperE2E.scd",
];

// an uncaught error kills the Routine below; don't sit there until `timeout`
AppClock.sched(1500, { "runAllHeadless: watchdog fired (routine died or hung)".postln; 2.exit });

Routine({
	var rows = List.new, allOk = true, t0 = Main.elapsedTime, main, unlisted;

	I8THeadless.setup;
	main = I8THeadless.makeMain(false);
	I8TUnitTest.main = main;

	UnitTest.reportPasses = false;

	classes.do {|cls|
		var methods = cls.findTestMethods, errors = List.new, p0, f0, t = Main.elapsedTime;
		UnitTest.reset;
		methods.do {|method|
			try {
				cls.new.runTestMethod(method, false);
			} {|e|
				errors.add("%:% : %".format(cls.name, method.name, e.errorString));
			};
		};
		rows.add((
			name: cls.name, methods: methods.size,
			passes: UnitTest.passes.size, failures: UnitTest.failures.collect {|f| "%:% %".format(f.testClass.asString, f.testMethod.tryPerform(\name), f.message) },
			errors: errors, secs: (Main.elapsedTime - t).round(0.1)
		));
		allOk = allOk and: { UnitTest.failures.isEmpty and: { errors.isEmpty } };
	};

	// any test class under Tests/ that is neither run nor knowingly skipped
	unlisted = UnitTest.allSubclasses.select {|c|
		c.filenameSymbol.asString.contains("/Tests/")
		and: { c.findTestMethods.size > 0 }
		and: { (classes ++ skipped).includes(c).not }
		and: { c.name != \TestI8TSynthPlayerFixes }
		and: { c.name != \TestI8TVoices }
		and: { c.name != \TestI8TLooperEndToEnd }
		and: { c.name.asString.beginsWith("TestI8TMixerFix").not }
	};

	"\n==== runAllHeadless (% s, fake server, % OSC packets swallowed) ====".format(
		(Main.elapsedTime - t0).round(0.1), I8THeadless.sentCount).postln;
	// pass / fail count assertions (UnitTest.passes / failures), error counts test methods that threw
	"%  % % % %".format("class".padRight(32), "tests".padLeft(5), "pass".padLeft(5), "fail".padLeft(5), "error".padLeft(5)).postln;
	rows.do {|r|
		"%  % % % %".format(r.name.asString.padRight(32), r.methods.asString.padLeft(5),
			r.passes.asString.padLeft(5), r.failures.size.asString.padLeft(5), r.errors.size.asString.padLeft(5)).postln;
	};
	"TOTAL  % tests, assertions pass % / fail %, erroring methods %".format(
		rows.sum(_.methods), rows.sum(_.passes), rows.sum { |r| r.failures.size }, rows.sum { |r| r.errors.size }).postln;
	rows.do {|r|
		r.failures.do {|f| ("FAIL  " ++ f).postln };
		r.errors.do {|e| ("ERROR " ++ e).postln };
	};
	skipped.do {|c| ("SKIPPED " ++ c.name ++ " (needs a real server)").postln };
	unlisted.do {|c| ("NOT RUN " ++ c.name ++ " (add it to runAllHeadless.scd or to skipped)").postln };

	I8THeadless.disposeMain(main);

	// lane runners, one child sclang each (same class library config)
	childRunners.do {|rel|
		var root = I8THeadless.root, dir = Platform.defaultTempDir +/+ "i8t-runAllHeadless";
		var conf = dir +/+ ("child-conf-" ++ thisProcess.pid ++ ".yaml"), f, out, exit, summary;
		File.mkdir(dir);
		f = File(conf, "w");
		f.write("includePaths:\n");
		["Classes", "Extensions", "Tests"].do {|p| f.write("  - " ++ (root +/+ p) ++ "\n") };
		f.write("excludePaths: []\npostInlineWarnings: false\n");
		f.close;
		out = ("QT_QPA_PLATFORM=offscreen timeout 600 sclang -l % % 2>&1; echo I8T-EXIT=$?"
			.format(conf.shellQuote, (root +/+ rel).shellQuote)).unixCmdGetStdOut;
		exit = out.findRegexp("I8T-EXIT=([0-9]+)");
		exit = if( exit.size >= 2 ) { exit[1][1].asInteger } { -1 };
		summary = out.split($\n).select {|l| l.beginsWith("passes:") }.last ? "(no summary line)";
		"CHILD %  exit %  %".format(rel, exit, summary).postln;
		out.split($\n).select {|l| l.beginsWith("FAIL") or: { l.beginsWith("ERROR ") } }.do {|l| ("  " ++ l).postln };
		allOk = allOk and: { exit == 0 };
		File.delete(conf);
	};

	(allOk and: { unlisted.isEmpty }).if({ 0 }, { 1 }).exit;
}).play(AppClock);
)
