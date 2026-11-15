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
	TestInstrumentGroupManagement, TestAudio,
	// live-coding API fixes (own fake-server main per test)
	TestI8TApiFixes,
];
var skipped = [TestINSTRUMENT];

// an uncaught error kills the Routine below; don't sit there until `timeout`
AppClock.sched(250, { "runAllHeadless: watchdog fired (routine died or hung)".postln; 2.exit });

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
	skipped.do {|c| ("SKIPPED " ++ c.name ++ " (boots a server on the default address)").postln };
	unlisted.do {|c| ("NOT RUN " ++ c.name ++ " (add it to runAllHeadless.scd or to skipped)").postln };

	I8THeadless.disposeMain(main);
	(allOk and: { unlisted.isEmpty }).if({ 0 }, { 1 }).exit;
}).play(AppClock);
)
