// Headless runner for TestI8TLooperEndToEnd. Never boots a server: the scenario runs in
// a child sclang on I8THeadless's fake server (Tests/Utilities/I8THeadless.sc).
//   QT_QPA_PLATFORM=offscreen timeout 300 sclang -l <conf.yaml> Tests/Extensions/runLooperE2E.scd
// (conf.yaml includePaths: this checkout's Classes, Extensions and Tests.)
// Exits with 0 when everything passes, 1 otherwise.
(
AppClock.sched(280, { "runLooperE2E: watchdog fired".postln; 2.exit });
Routine({
	var errors = List.new, t = Main.elapsedTime, cls = TestI8TLooperEndToEnd;
	UnitTest.reset;
	UnitTest.reportPasses = false;
	cls.findTestMethods.do {|method|
		("-- " ++ cls.name ++ ":" ++ method.name).postln;
		try { cls.new.runTestMethod(method, false) } {|e| errors.add("%:% : %".format(cls.name, method.name, e.errorString)) };
	};
	"\n==== looper end-to-end (% s) ====".format((Main.elapsedTime - t).round(0.1)).postln;
	"passes: %  failures: %  errors: %".format(UnitTest.passes.size, UnitTest.failures.size, errors.size).postln;
	UnitTest.failures.do {|f| "FAIL %:% - %".format(f.testClass.class.name, f.testMethod.name, f.message).postln };
	errors.do {|e| ("ERROR " ++ e).postln };
	(UnitTest.failures.isEmpty and: { errors.isEmpty }).if({ 0 }, { 1 }).exit;
}).play(AppClock);
)
