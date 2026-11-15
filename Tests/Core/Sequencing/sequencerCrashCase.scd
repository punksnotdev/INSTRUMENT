// Child script for runSequencerTests.scd (S17): thousands of errors thrown with operands pending,
// which sclang 3.13's try leaks stack slots on (upstream issue #232) until it segfaults.
//   QT_QPA_PLATFORM=offscreen timeout 90 sclang -l <conf> sequencerCrashCase.scd trigger|every [endBeat [tempo]]
// (defaults: end at beat 3004, tempo 2000)
// Exit 0 when the run completed and every count is exact, 1 otherwise; a crash shows as 139.
// No server is booted; the fake server's packets go to an in-process trap.
(
var srv = Server(\agentFake, I8TSeqTestTrapAddr("127.0.0.1", 57999));
var case = thisProcess.argv.first.asSymbol, m, w, k, ok = true, report;
var endBeat = (thisProcess.argv[1] ? 3004).asInteger, tempo = (thisProcess.argv[2] ? 2000).asFloat;
srv.latency = 0.05;
Server.default = srv;
m = (clock: TempoClock.new(tempo), server: srv);
m[\sequencer] = Sequencer.new(m);
report = {|label, cond, detail| ("## % % %".format(if(cond, "ok  ", "FAIL"), label, detail)).postln; ok = ok and: cond };
("## case % endBeat % tempo %".format(case, endBeat, tempo)).postln;

if(case == \trigger) {
	// w throws on every event (8 operands pending); k plays alongside and must keep exact counts
	w = I8TSeqTestSpy.new; w.name = \w; w.log = List.new; w.throwMode = \pending; w.setupSequencer(m.sequencer);
	k = I8TSeqTestSpy.new; k.name = \k; k.log = List.new; k.setupSequencer(m.sequencer);
	m.clock.schedAbs(0.5, { w.seq(\trigger, "1 1 1 1 1 1 1 1"); k.seq(\trigger, "1 2 3 4"); nil });
	m.clock.schedAbs(endBeat + 0.5, {
		var wb = w.log.collect(_[0]), kb = k.log.collect(_[0]), want = (4..endBeat).collect(_.asFloat);
		report.("failing trigger events", wb.size == want.size, wb.size);
		report.("failing track keeps time", wb.asArray == want, wb.asArray.reject({|b, i| b == want[i] }).keep(3));
		report.("other track exact count", kb.size == want.size, kb.size);
		report.("other track values", k.log.collect(_[2]).asArray == want.collect({|b| ((b.asInteger % 4) + 1).asString }), "");
		ok.if({ 0 }, { 1 }).exit;
		nil
	});
};

if(case == \every) {
	// a failing every(1) function (8 operands pending) runs before a counting one in the same list
	var n = 0, records = List.new;
	m.sequencer.repeatFunctions[1] = List[
		(function: { n = n + 1; Array.with(1, 2, 3, 4, 5, 6, 7, nil.i8tSeqTestPending) }, offset: 0),
		(function: { var b = thisThread.beats; records.add([b, b * 3, [b, 1, 2].sum, m.sequencer.instVarAt(\beats)]) }, offset: 0)
	];
	m.sequencer.play;
	m.clock.schedAbs(endBeat + 0.5, {
		var bad = records.reject({|r| (r[1] == (r[0] * 3)) and: { r[2] == (r[0] + 3) } and: { r[3] == r[0] } });
		report.("failing every runs", n == (endBeat + 1), n);
		report.("counting every runs", records.size == (endBeat + 1), records.size);
		report.("values computed after the catch", bad.isEmpty, bad.keep(3));
		report.("beat counter", m.sequencer.instVarAt(\beats) == (endBeat + 1), m.sequencer.instVarAt(\beats));
		ok.if({ 0 }, { 1 }).exit;
		nil
	});
};
)
