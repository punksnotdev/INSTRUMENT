// Child script for runSequencerTests.scd (cases/S33_lateCallback.scd): runs the lateCases.scd tests of
// the named cases one at a time, each on its own clock, with the lang to itself (they depend on wall-
// clock order: a busy lang, SystemClock requests, a clock step). No server is booted.
//   QT_QPA_PLATFORM=offscreen timeout 90 sclang -l <conf> sequencerLateCase.scd L1 [L1b ...]
// Posts "## pass <name>" or "## FAIL <name>: <failures>" per test, then "## done"; exit 0 when all pass.
(
var here = thisProcess.nowExecutingPath.dirname;
var srv = Server(\agentFake, I8TSeqTestTrapAddr("127.0.0.1", 57999));
var names = thisProcess.argv.collect(_.asSymbol);
var h = ();
srv.latency = 0.05;
Server.default = srv;   // this child process exits at the end, so it is not restored
h.srv = srv;
h.inst = {|ev, m, name| var x = I8TSeqTestSpy.new; x.name = name; x.log = List.new; x.setupSequencer(m.sequencer); x };
h.pt = {|ev, m, name, param = \trigger| m.sequencer.sequencerTracks[name].parameterTracks[param] };
h.expect = {|ev, fails, cond, msg| if(cond != true) { fails.add(msg) }; cond };
Routine({
	var defs = (here +/+ "lateCases.scd").load.value(h), failed = 0, tests;
	"## case %".format(names).postln;
	tests = names.collect({|n| defs[n] ? [] }).flatten(1);
	if(tests.isEmpty) { "## FAIL no such case: %".format(names).postln; failed = 1 };
	tests.do {|t|
		var m = (clock: TempoClock.new(4), server: srv), fails;
		m[\sequencer] = Sequencer.new(m);
		t[\setup].value(m);
		block {|brk| 1200.do { if(m.clock.beats >= t[\endAt]) { brk.value }; 0.05.wait } };
		0.5.wait;
		fails = t[\check].value(m);
		if(fails.isEmpty) { "## pass %".format(t.name).postln } {
			failed = failed + 1;
			"## FAIL %: %".format(t.name, fails.join("; ")).postln;
		};
	};
	"## done (% failed)".format(failed).postln;
	(failed == 0).if({ 0 }, { 1 }).exit;
}).play(AppClock);
)
