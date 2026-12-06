// S28 (D3, seq-core E2): a change pending at a panic lands, on resume, as if it had: on the bar it was
// aimed at (plan PLAN-i8t-sequencer-core-2026-11-21 §8 D3, R56; E1 review MED1,
// VERDICT-i8t-seq-core-E1-2026-11-28.md, probe P3 C3/C4/C2b). Until E2 these cases pinned E1's
// behaviour, where resume kept the anchor from before the change ('5', '1', and '1' on 16 + 1/6);
// E2 stamps each pending change with its target bar and keeps it through the panic.
// Patterns are seq'd at 0.5 (anchor 4); panic, then resume at 13.2: resume bar 16.
{|h|
var mk = {|base, setupF, p, r| {|m|
	if(base > 0) { m.clock = TempoClock.new(m.clock.tempo); m.clock.beats = base };
	m.a = h.inst(m, \a);
	setupF.(m, base);
	m.clock.schedAbs(base + p, { m.clock.clear; m.sequencer.panic;
		m.clock.schedAbs(base + r, { m.sequencer.resume; nil }); nil });
} };
var case = {|tag, base, setupF, p, want|
	(name: "S28 D3: % base %".format(tag, base), beats: 22, setup: mk.(base, setupF, p, 13.2),
		check: {|m|
			var f = List.new, got = m.a.vals(base + 9.4, base + 18.1).collect({|e| [e[0] - base, e[1]] });
			h.expect(f, h.sameEvents(got.keep(want.size), want), "events after the panic = " ++ got.keep(want.size).asCompileString);
			f })
};
var l = List.new;
[0, 200000, 1000000].do {|base|
	// re-seq '5 6 7' asked at 9.1 (aimed at 12), panic 9.3: anchor 12 -> (16-12) % 3 = 1 -> '6' on 16 (E1: '5')
	l.add(case.("re-seq pending at panic lands on 12: '6' on 16", base, {|m, base|
		m.clock.schedAbs(base + 0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
		m.clock.schedAbs(base + 9.1, { m.a.seq(\trigger, "5 6 7"); nil });
	}, 9.3, [[16, 6], [17, 7], [18, 5]]));
	// speed 2 asked at 9.1, panic 9.3: anchor 12 -> (16-12) x 2 % 3 = 2 -> '3' on 16 (E1: '1')
	l.add(case.("speed change pending at panic lands on 12: '3' on 16", base, {|m, base|
		m.clock.schedAbs(base + 0.5, { m.a.seq(\trigger, "1 2 3"); nil });
		m.clock.schedAbs(base + 9.1, { h.pt(m, \a).speed = 2; nil });
	}, 9.3, [[16, 3], [16.5, 1], [17, 2]]));
	// go(1/3, now) at 4.5 (anchor 4 + 1/6), stop 9.5, play 10.5 (waiting for bar 12), panic 11: the play
	// lands on 12, step 0 there -> '2' on 16 (E1 resumed on the anchor from before the stop: '1' on 16 + 1/6)
	l.add(case.("a play waiting for bar 12, then a panic, lands on 12: '2' on 16", base, {|m, base|
		m.clock.schedAbs(base + 0.5, { m.a.seq(\trigger, "1 2 3"); nil });
		m.clock.schedAbs(base + 4.5, { h.pt(m, \a).go(1/3); nil });
		m.clock.schedAbs(base + 9.5, { h.pt(m, \a).stop; nil });
		m.clock.schedAbs(base + 10.5, { h.pt(m, \a).play; nil });
	}, 11, [[16, 2], [17, 3]]));
	// E2 review LOW (P3 C2): a track that never played. Seq at 0.5 (its start pending for bar 4), panic
	// at 1.3, resume at 6.2: the start lands on 4 (D3), so on 8 it plays '2' as if it had started
	// there (main 9cbbcff, before D3: '1' on 8)
	l.add((name: "S28 D3: a track that never played (start pending for 4 at the panic) resumes with '2' on 8 base %".format(base),
		beats: 14,
		setup: {|m|
			if(base > 0) { m.clock = TempoClock.new(m.clock.tempo); m.clock.beats = base };
			m.a = h.inst(m, \a);
			m.clock.schedAbs(base + 0.5, { m.a.seq(\trigger, "1 2 3"); nil });
			m.clock.schedAbs(base + 1.3, { m.clock.clear; m.sequencer.panic;
				m.clock.schedAbs(base + 6.2, { m.sequencer.resume; nil }); nil });
		},
		check: {|m|
			var f = List.new, got = m.a.vals(base, base + 10.1).collect({|e| [e[0] - base, e[1]] });
			h.expect(f, h.sameEvents(got, [[8, 2], [9, 3], [10, 1]]), "events = " ++ got.asCompileString);
			f }));
};
l
}
