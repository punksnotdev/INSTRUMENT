// S28 PINNED UNTIL E2 (D3) -- these cases pin TODAY's behaviour, which plan D3 says is wrong.
// Plan PLAN-i8t-sequencer-core-2026-11-21 §8 D3: a change pending at a panic should land, on resume, as if
// it had (on the bar it was aimed at). E1 does not do that: resume keeps the anchor from before the
// change (E1 review MED1, VERDICT-i8t-seq-core-E1-2026-11-28.md, probe P3 C3/C4/C2b). E2 stamps a
// pending target and must then change the expected values here (D3: '6', '3', '2' on 16).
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
	(name: "S28 pinned until E2 (D3): % base %".format(tag, base), beats: 22, setup: mk.(base, setupF, p, 13.2),
		check: {|m|
			var f = List.new, got = m.a.vals(base + 9.4, base + 18.1).collect({|e| [e[0] - base, e[1]] });
			h.expect(f, h.sameEvents(got.keep(want.size), want), "events after the panic = " ++ got.keep(want.size).asCompileString);
			f })
};
var l = List.new;
[0, 200000, 1000000].do {|base|
	// re-seq '5 6 7' asked at 9.1 (aimed at 12), panic 9.3: old anchor 4 -> (16-4) % 3 = 0 -> '5' on 16 (D3: '6')
	l.add(case.("re-seq pending at panic plays '5' on 16 (old anchor)", base, {|m, base|
		m.clock.schedAbs(base + 0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
		m.clock.schedAbs(base + 9.1, { m.a.seq(\trigger, "5 6 7"); nil });
	}, 9.3, [[16, 5], [17, 6], [18, 7]]));
	// speed 2 asked at 9.1, panic 9.3: old anchor 4 -> (16-4) x 2 % 3 = 0 -> '1' on 16 (D3: '3')
	l.add(case.("speed change pending at panic plays '1' on 16 (old anchor)", base, {|m, base|
		m.clock.schedAbs(base + 0.5, { m.a.seq(\trigger, "1 2 3"); nil });
		m.clock.schedAbs(base + 9.1, { h.pt(m, \a).speed = 2; nil });
	}, 9.3, [[16, 1], [16.5, 2], [17, 3]]));
	// go(1/3, now) at 4.5 (anchor 4 + 1/6), stop 9.5, play 10.5 (waiting for bar 12), panic 11: resume
	// keeps the anchor from before the stop -> '1' on 16 + 1/6 (D3: '2' on 16)
	l.add(case.("a play waiting for bar 12, then a panic, resumes on the old anchor ('1' on 16 + 1/6)", base, {|m, base|
		m.clock.schedAbs(base + 0.5, { m.a.seq(\trigger, "1 2 3"); nil });
		m.clock.schedAbs(base + 4.5, { h.pt(m, \a).go(1/3); nil });
		m.clock.schedAbs(base + 9.5, { h.pt(m, \a).stop; nil });
		m.clock.schedAbs(base + 10.5, { h.pt(m, \a).play; nil });
	}, 11, [[16 + (1/6), 1], [17 + (1/6), 2]]));
};
l
}
