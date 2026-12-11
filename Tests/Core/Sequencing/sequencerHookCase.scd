// Child script for runSequencerTests.scd (S34i, seq-core E7b): a stepAction listener that throws on
// every call, with operands pending and a new message each time, on 20 playing tracks. Each track
// must keep its grid (a listener error never reaches the timeline, the sound or the other tracks),
// and the error is warned once (the runner checks the posts). Run with the case name as argument:
//   QT_QPA_PLATFORM=offscreen timeout 120 sclang -l <conf> sequencerHookCase.scd hook20k
// Exit 0 when 20,000 listener calls ran and every track kept its grid, 1 otherwise. No server is booted.
(
// the fake server sends through a trap that drops every packet (nothing goes on the network)
var srv = Server(\agentFake, I8TSeqTestTrapAddr("127.0.0.1", 57999));
var m, spies, calls = 0, target = 20000;
srv.latency = 0.05;
Server.default = srv;   // this child process exits at the end, so it is not restored
m = (clock: TempoClock.new(32), server: srv);
m[\sequencer] = Sequencer.new(m);
spies = 20.collect {|i|
	var a = I8TSeqTestSpy.new;
	a.name = ("s" ++ i).asSymbol; a.log = List.new; a.setupSequencer(m.sequencer);
	a
};
// throws with seven operands pending (the sclang 3.13 try stack bug's trigger), a new message each call
m.sequencer.stepAction = {|trackName, paramName, event, triggerError, stepBeats, info|
	calls = calls + 1;
	Array.with(1, 2, 3, 4, 5, 6, 7, Error("boom <<" ++ calls ++ ">>").throw)
};
m.clock.schedAbs(0.5, {
	("## case " ++ thisProcess.argv.first).postln;
	spies.do {|a| a.seq(\trigger, "1:0.25 2:0.25 3:0.25 4:0.25") };
	nil
});
Routine({
	var t0 = Main.elapsedTime, bad, now;
	while { (calls < target) and: { (Main.elapsedTime - t0) < 90 } } { 0.25.wait };
	now = m.clock.beats;
	// every track: steps 0.25 beat apart from beat 4, values 1 2 3 4 in turn, still playing now
	bad = spies.reject {|a|
		var log = a.log;
		(log.size > 100) and: { (log.last[0] - now).abs < 0.5 } and: {
			log.every {|e, k| ((e[0] - (4 + (k * 0.25))).abs < 1e-6) and: { e[2].asString == ((k % 4) + 1).asString } }
		}
	};
	("## calls " ++ calls).postln;
	("## tracks off their grid: " ++ bad.collect(_.name).asCompileString).postln;
	("## packets trapped " ++ srv.addr.total).postln;
	if((calls >= target) and: { bad.isEmpty }, { "## completed".postln; 0.exit }, { 1.exit });
}).play(SystemClock);
)
