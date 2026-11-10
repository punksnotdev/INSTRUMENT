// Headless runner for the scale/key tests (no server needed, none is booted):
//   QT_QPA_PLATFORM=offscreen timeout 120 sclang Tests/Core/Music/runScaleTests.scd
// Exits with 0 when everything passes, 1 otherwise.
(
Routine({
	var errors = List.new, t = Main.elapsedTime;
	UnitTest.reset;
	UnitTest.reportPasses = false;
	TestI8TScale.findTestMethods.do {|method|
		try {
			TestI8TScale.new.runTestMethod(method, false);
		} {|e|
			errors.add("% : %".format(method.name, e.errorString));
		};
	};
	"\n==== I8TScale tests (% s) ====".format((Main.elapsedTime - t).round(0.1)).postln;
	"passes: %  failures: %  errors: %".format(UnitTest.passes.size, UnitTest.failures.size, errors.size).postln;
	UnitTest.failures.do {|f| ("FAIL " ++ f.asString).postln };
	errors.do {|e| ("ERROR " ++ e).postln };
	(UnitTest.failures.isEmpty and: { errors.isEmpty }).if({ 0 }, { 1 }).exit;
}).play(AppClock);
)
