// Headless runner for the mixer / controller / looper regression tests. Never boots
// a server: the tests use a fake one whose OSC is captured in-process
// (I8TMixerTestTrapAddr, set up by I8TMixerTestEnv).
//   QT_QPA_PLATFORM=offscreen timeout 600 sclang -l <conf.yaml> Tests/Mixer/runMixerTests.scd
// (conf.yaml includePaths: this checkout's Classes, Extensions and Tests.)
// Runs every UnitTest class whose name starts with TestI8TMixerFix, plus the older
// TestI8TMixer, TestI8TChannel and TestI8TControllerSpec.
// Optional filter: env var I8T_TEST = substring of the class or method names to run.
// Exits with 0 when everything passes, 1 otherwise.
(
Routine({
	var errors = List.new, t = Main.elapsedTime;
	// an empty I8T_TEST means no filter
	var filter = "I8T_TEST".getenv !? {|f| if(f.isEmpty) { nil } { f } };
	var classes = UnitTest.allSubclasses
		.select {|c| c.name.asString.beginsWith("TestI8TMixerFix") }
		.sort {|a, b| a.name < b.name };
	classes = classes ++ [TestI8TMixer, TestI8TChannel, TestI8TControllerSpec];
	I8TUnitTest.main = I8TMixerTestEnv.setup;
	0.3.wait;
	UnitTest.reset;
	UnitTest.reportPasses = false;
	classes.do {|cls|
		cls.findTestMethods.do {|method|
			var label = cls.name.asString ++ ":" ++ method.name;
			if(filter.isNil or: { label.contains(filter) }) {
				("-- " ++ label).postln;
				try {
					cls.new.runTestMethod(method, false);
				} {|e|
					errors.add("% : %".format(label, e.errorString));
				};
			};
		};
	};
	"\n==== mixer tests (% s) ====".format((Main.elapsedTime - t).round(0.1)).postln;
	"passes: %  failures: %  errors: %".format(UnitTest.passes.size, UnitTest.failures.size, errors.size).postln;
	UnitTest.failures.do {|f| "FAIL %:% - %".format(f.testClass.class.name, f.testMethod.name, f.message).postln };
	errors.do {|e| ("ERROR " ++ e).postln };
	(UnitTest.failures.isEmpty and: { errors.isEmpty }).if({ 0 }, { 1 }).exit;
}).play(AppClock);
)
