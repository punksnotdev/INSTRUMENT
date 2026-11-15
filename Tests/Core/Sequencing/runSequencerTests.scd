// Headless runner for the sequencer regression tests (no server is booted). The never-booted
// fake Server sends through I8TSeqTestTrapAddr, which counts and drops every packet, and is
// Server.default for the duration of the run; nothing goes on the network:
//   QT_QPA_PLATFORM=offscreen timeout 300 sclang -l <conf with Classes, Extensions, Tests> Tests/Core/Sequencing/runSequencerTests.scd
// Exits with 0 when everything passes, 1 otherwise.
//
// Each file in cases/ evaluates to a Function {|h| [test, ...] } where h is the harness below and a test is
//   (name: "...", beats: N, setup: {|m| ...}, check: {|m| list of failure strings })   -- timed, on its own clock
//   (name: "...", hang: \caseName)  -- run in a child sclang with a timeout (see sequencerHangCase.scd);
//      optional posts: [strings] must appear in its output after "## case", noPosts: [strings] must not;
//      optional script: another child script in this folder, timeout: seconds (default 40).
//      Children run one at a time (parallel sclang processes fail spuriously on a loaded host).
// Timed tests run concurrently, each on its own TempoClock; spy logs record logical beats, so the
// results do not depend on the tempo. (Clocks are left running: stopping them before exit
// made sclang abort with a core dump on this host.)
(
var here = thisProcess.nowExecutingPath;
if(here[0] != $/) { here = File.getcwd +/+ here };
here = here.dirname;

Routine({
	var trap = I8TSeqTestTrapAddr("127.0.0.1", 57999);
	var srv = Server(\agentFake, trap), previousDefault = Server.default;
	var h = (), tests = List.new, timed, hangs, results = List.new, runSeconds = 5, t0 = Main.elapsedTime;
	var failed;

	srv.latency = 0.05;
	Server.default = srv;
	h.srv = srv;
	h.mk = {|ev, tempo = 4|
		var m = (clock: TempoClock.new(tempo), server: srv);
		m[\sequencer] = Sequencer.new(m);
		m
	};
	h.inst = {|ev, m, name|
		var x = I8TSeqTestSpy.new;
		x.name = name; x.log = List.new;
		x.setupSequencer(m.sequencer);
		x
	};
	// give a test its own never-booted server with its own trap (to inspect only its packets);
	// call before creating instruments
	h.ownServer = {|ev, m|
		h.serverCount = (h.serverCount ? 0) + 1;
		m.trap = I8TSeqTestTrapAddr("127.0.0.1", 57999);   // (m.server.addr may be swapped while bundling)
		m.server = Server(("agentFake" ++ h.serverCount).asSymbol, m.trap);
		m.server.latency = 0.05;
		m.server
	};
	h.pt = {|ev, m, name, param = \trigger| m.sequencer.sequencerTracks[name].parameterTracks[param] };
	h.expect = {|ev, fails, cond, msg| if(cond != true) { fails.add(msg) }; cond };
	// approximately-equal lists of [beat, value]
	h.sameEvents = {|ev, a, b|
		(a.size == b.size) and: {
			a.every({|e, i| ((e[0] - b[i][0]).abs < 1e-6) and: { e[1].asString == b[i][1].asString } })
		}
	};

	// optional arguments select case files by prefix, e.g. ... runSequencerTests.scd S01 S04
	(here +/+ "cases/*.scd").pathMatch.sort.select({|f|
		thisProcess.argv.isEmpty or: { thisProcess.argv.any({|p| f.basename.beginsWith(p) }) }
	}).do {|f|
		var made = try { f.load.value(h) } {|e| [(name: f.basename, broken: e.errorString)] };
		tests.addAll(made);
	};

	timed = tests.reject({|t| t.hang.notNil });
	hangs = tests.select({|t| t.hang.notNil });

	// ---- timed / pure tests: set up all, wait, check all
	timed.do {|t|
		if(t.broken.isNil) {
			var beats = t.beats ? 0;
			t.m = h.mk((beats / runSeconds).max(4));
			if(t[\setup].notNil) {
				try { t[\setup].value(t.m) } {|e| t.broken = "setup threw: " ++ e.errorString };
			};
		};
	};
	(runSeconds + 1).wait;
	timed.do {|t|
		var fails = List.new;
		if(t.broken.notNil) { fails.add(t.broken) } {
			try { fails = t[\check].value(t.m) ? fails } {|e| fails.add("check threw: " ++ e.errorString) };
		};
		results.add([t.name, fails]);
	};

	// ---- hang tests: one child sclang per case, in parallel, each with its own timeout
	if(hangs.notEmpty) {
		var conf = PathName.tmp +/+ "i8t_seqtest_conf_%.yaml".format(Date.getDate.stamp);
		var outDir = PathName.tmp +/+ "i8t_seqtest_%".format(Date.getDate.stamp);
		var cmd, out;
		File.use(conf, "w", {|fh|
			fh.write("includePaths:\n");
			LanguageConfig.includePaths.do {|p| fh.write("    - " ++ p ++ "\n") };
			fh.write("excludePaths:\n    []\npostInlineWarnings: false\n");
		});
		File.mkdir(outDir);
		cmd = hangs.collect({|t|
			var script = here +/+ (t.script ? "sequencerHangCase.scd");
			"QT_QPA_PLATFORM=offscreen timeout % sclang -l % % % > %/%.out 2>&1; echo \"RC % $?\";".format(
				t.timeout ? 40, conf.shellQuote, script.shellQuote, t.hang, outDir, t.hang, t.hang)
		}).join(" ");
		out = cmd.unixCmdGetStdOut;
		hangs.do {|t|
			var fails = List.new, rc, log;
			rc = out.split($\n).detect({|l| l.beginsWith("RC % ".format(t.hang)) });
			rc = rc !? { rc.split($ ).last.asInteger };
			log = File.readAllString(outDir +/+ t.hang ++ ".out");
			if(rc == 124) { fails.add("child sclang hung (killed by timeout)") } {
				if(rc != 0) { fails.add("child exit code % : %".format(rc,
					log.split($\n).select({|l| l.beginsWith("## ") }).join(" | "))) };
			};
			// only what the case itself posted (not sclang start-up output)
			log = log.copyToEnd(log.find("## case") ? 0);
			(t.posts ? []).do {|str| if(log.find(str).isNil) { fails.add("not posted: " ++ str) } };
			(t.noPosts ? []).do {|str| if(log.find(str).notNil) { fails.add("posted: " ++ str) } };
			results.add([t.name, fails]);
		};
		("rm -rf % %".format(outDir.shellQuote, conf.shellQuote)).unixCmdGetStdOut;
	};

	"\n==== Sequencer regression tests (% s) ====".format((Main.elapsedTime - t0).round(0.1)).postln;
	results.do {|r|
		if(r[1].isEmpty) { ("PASS " ++ r[0]).postln } {
			("FAIL " ++ r[0]).postln;
			r[1].do {|msg| ("     - " ++ msg).postln };
		};
	};
	failed = results.count({|r| r[1].notEmpty });
	"passes: %  failures: %".format(results.size - failed, failed).postln;
	"packets trapped (not sent): %".format(trap.total).postln;
	Server.default = previousDefault;
	(failed == 0).if({ 0 }, { 1 }).exit;
}).play(AppClock);
)
