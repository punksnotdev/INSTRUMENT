// Child script for runSequencerTests.scd: puts one degenerate pattern on a playing track and
// exits. Run with the case name as argument:
//   QT_QPA_PLATFORM=offscreen timeout 40 sclang -l <conf> sequencerHangCase.scd tiny
// A regression spins sclang forever and is killed by the outer timeout (exit 124).
// Exit 0 when the case completed and its check passed, 1 otherwise. No server is booted.
(
// the fake server sends through a trap that drops every packet (nothing goes on the network)
var srv = Server(\agentFake, I8TSeqTestTrapAddr("127.0.0.1", 57999));
var case = thisProcess.argv.first.asSymbol, m, a, pt, apply, expectAfter, degenerate;
srv.latency = 0.05;
Server.default = srv;   // this child process exits at the end, so it is not restored
m = (clock: TempoClock.new(8), server: srv);
m[\sequencer] = Sequencer.new(m);
a = I8TSeqTestSpy.new; a.name = \a; a.log = List.new; a.setupSequencer(m.sequencer);

// add pattern string `str` at key 0 of a.trigger, with its event durations overwritten by `durs`
degenerate = {|str, durs|
	var p = I8TPattern(str);
	durs.do {|d, i| p.pattern[i].duration = d };
	m.sequencer.addPattern(\a, \trigger, 0, p);
};

// what each case does to the playing track, and what it should play in beats 8..16 afterwards
// (nil = silence: the cycle is refused)
apply = (
	tiny:  { a.seq(\trigger, "1:0.000000001") },
	speed: { a.seq(\trigger, "1 1 1 1"); a.speed(1e7) },
	// nan/inf/neg bypass I8TPattern's own duration sanitizing (which rewrites them to 1):
	// the degenerate durations are written into the built pattern's events, so these cases
	// test the ParameterTrack guard itself, with or without the pattern-level rewrite
	nan:   { degenerate.("1", [0/0]) },
	inf:   { degenerate.("1", [inf]) },
	neg:   { degenerate.("1 2 3", [-1, 1, 1]) },
	// S7 warnings (checked by the runner on this script's output); the track keeps playing
	rmTypo:      { a.rm(\ampp, 0); m.sequencer.sequencerTracks[\a].removePatterns(\notee, nil) },
	clearFresh:  { a.rm(\fx) }
);
expectAfter = (
	rmTypo: (8..15).collect({|b| [b, "1"] }),
	clearFresh: (8..15).collect({|b| [b, "1"] }),
	neg: [[8, "2"], [9, "3"], [10, "2"], [11, "3"], [12, "2"], [13, "3"], [14, "2"], [15, "3"]]
);

m.clock.schedAbs(0.5, { a.seq(\trigger, "1 1 1 1"); nil });
m.clock.schedAbs(5.5, { ("## case " ++ case).postln; apply[case].value; nil });
Routine({
	var got, want = expectAfter[case] ? [], ok;
	2.5.wait;   // 20 beats
	got = a.vals(8, 16);
	ok = (got.size == want.size) and: { got.every({|e, i| ((e[0] - want[i][0]).abs < 1e-6) and: { e[1] == want[i][1] } }) };
	("## packets trapped " ++ srv.addr.total).postln;
	("## completed; beats 8..16 = " ++ got.asCompileString ++ if(ok, { "" }, { " expected " ++ want.asCompileString })).postln;
	ok.if({ 0 }, { 1 }).exit;
}).play(SystemClock);
)
