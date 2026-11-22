// S23 (review 11-21 B1): a bar-line restart (re-seq) after steps that are not exact floats (1/3,
// 1/speed) stored cycleOrigin = thisThread.beats, ~1e-14 early (7.9999999999999645). Resume then
// put the track a hair past a step mid-cycle (16 - origin = 8.000000000000036, % 3 = 2.000000000000036),
// the step's wait came out -3.6e-15 and the bar line was silent. The origin is now the bar beat
// itself, and a wait in [-eps, 0) plays now. R31b: resume plays as if the track had kept playing.
{|h|
var pr = {|m, p, r, e|
	m.clock.schedAbs(p, { m.clock.clear; m.sequencer.panic; m.clock.schedAbs(r, {
		m.sequencer.resume; e !? { m.clock.schedAbs(e, { h.pt(m, \a).stop; nil }) }; nil }); nil })
};
var c = {|name, beats, setupF, lo, hi, want|
	(name: name, beats: beats,
		setup: {|m| m.a = h.inst(m, \a); setupF.(m) },
		check: {|m| var f = List.new, got = m.a.vals(lo, hi);
			h.expect(f, h.sameEvents(got, want), "events %..% = %".format(lo, hi, got.asCompileString)); f })
};
[
	c.("S23a triplet '1:1/3 2:1/3 3:1/3', re-seq '7 8 9' at 6.5 (from 8); panic 9.3, resume 13.2: '9' on 16, as without the panic", 20, {|m|
		m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1:1/3 2:1/3 3:1/3"); nil });
		m.clock.schedAbs(6.5, { m.a.seq(\trigger, "7 8 9"); nil }); pr.(m, 9.3, 13.2) }, 15.9, 16.1, [[16, 9]]),
	c.("S23b control without the panic: the same seqs play '9' on 16", 20, {|m|
		m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1:1/3 2:1/3 3:1/3"); nil });
		m.clock.schedAbs(6.5, { m.a.seq(\trigger, "7 8 9"); nil }) }, 15.9, 16.1, [[16, 9]]),
	c.("S23c '1 2 3'.speed(3), re-seq '7 8 9'.speed(1) at 6.5; panic 9.3, resume 13.2: '9' on 16", 20, {|m|
		m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3").speed(3); nil });
		m.clock.schedAbs(6.5, { m.a.seq(\trigger, "7 8 9").speed(1); nil }); pr.(m, 9.3, 13.2) }, 15.9, 16.1, [[16, 9]]),
	c.("S23d long run: 10 steps .speed(10) from 4, re-seq '1 2 3 4'.speed(1) at 20000.5; panic 20005.3, resume 20009.2: step 1 on 20012", 20016, {|m|
		m.clock.schedAbs(0.5, { m.a.seq(\trigger, "0 1 2 3 4 5 6 7 8 9").speed(10); nil });
		m.clock.schedAbs(20000.5, { m.a.seq(\trigger, "1 2 3 4").speed(1); nil }); pr.(m, 20005.3, 20009.2, 20014) }, 20011.9, 20012.1, [[20012, 1]])
] }
