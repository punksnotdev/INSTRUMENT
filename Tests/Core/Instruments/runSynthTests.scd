// Headless runner for the synth-player regression tests. Never boots a server:
// the tests use a fake one whose OSC is captured in-process (I8TTestTrapAddr).
//   QT_QPA_PLATFORM=offscreen timeout 300 sclang -l <conf.yaml> Tests/Core/Instruments/runSynthTests.scd
// (conf.yaml includePaths: this checkout's Classes, Extensions and Tests.)
// Optional filter: set the env var I8T_TEST to a substring of the test names to run.
// Exits with 0 when everything passes, 1 otherwise.
(
Routine({
	var errors = List.new, t = Main.elapsedTime;
	var filter = "I8T_TEST".getenv;
	var classes = [TestI8TSynthPlayerFixes, TestI8TVoices];
	UnitTest.reset;
	UnitTest.reportPasses = false;
	classes.do {|cls|
		cls.findTestMethods.do {|method|
			if(filter.isNil or: { method.name.asString.contains(filter) }) {
				("-- " ++ method.name).postln;
				try {
					cls.new.runTestMethod(method, false);
				} {|e|
					errors.add("% : %".format(method.name, e.errorString));
				};
			};
		};
	};
	"\n==== synth-player tests (% s) ====".format((Main.elapsedTime - t).round(0.1)).postln;
	"passes: %  failures: %  errors: %".format(UnitTest.passes.size, UnitTest.failures.size, errors.size).postln;
	UnitTest.failures.do {|f| ("FAIL " ++ f.asString).postln };
	errors.do {|e| ("ERROR " ++ e).postln };
	(UnitTest.failures.isEmpty and: { errors.isEmpty }).if({ 0 }, { 1 }).exit;
}).play(AppClock);
)
