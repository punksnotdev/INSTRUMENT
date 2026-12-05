// S30 (E1 review of 9cbbcff, LOW1, 12-05): resume never plays a step again that already played.
// Resume (R60) takes an event up to *resumeLateWindow (1e-4 beats) before the resume bar as due,
// bounded below by resumeFloor, the first event not yet fired when a play routine last ended.
// 9cbbcff set the floor only in stop: a play that replaced a running routine (ParameterTrack:play),
// and a routine that ended itself (a pending change it could not adopt on the bar), left it stale,
// and locate's own 1e-6 tolerance ignored it. Each hole doubled a step on the resume bar.
// S30d/e pin two R60 consequences the review noted (LOW2, LOW3) as they are today, unchanged.
// Patterns are seq'd at 0.5 (anchor 4). Bases 0 and 1e6.
{|h|
var fmt = {|got| got.collect({|e| [e[0].round(1e-9), e[1]] }).asCompileString };
var rel = {|m, base, lo, hi| m.a.vals(base + lo, base + hi).collect({|e| [e[0] - base, e[1]] }) };
var same = {|got, want| (got.size == want.size) and: { got.every({|e, i| ((e[0] - want[i][0]).abs < 1e-9) and: { e[1].asString == want[i][1].asString } }) } };
var newClock = {|m, base| if(base > 0) { m.clock = TempoClock.new(m.clock.tempo); m.clock.beats = base } };
// [[t, func], ...] in time order; each step schedules the next after running (a panic's
// clock.clear drops everything scheduled before it)
var chain = {|m, base, steps|
	var run; run = {|i| if(i < steps.size) { m.clock.schedAbs(base + steps[i][0], { steps[i][1].value; run.(i + 1); nil }) } };
	run.(0)
};
var pnc = {|m| m.clock.clear; m.sequencer.panic };
// '1 2 3 4' with go(1/3) called d early at 9 + 1/3 (quantize 0): anchor 9 - d, '4' due at 12 - d
var drifted = {|m, base, d|
	m.clock.schedAbs(base + 0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
	m.clock.schedAbs(base + 9 + (1/3) - d, { h.pt(m, \a).go(1/3); nil });
};
// one '4' in 11.5..13.5, at 12 - d (not again on 12), and the track plays on after the bar
var playedOnce = {|got, d|
	var fours = got.select({|e| e[1].asString == "4" });
	(fours.size == 1) and: { (fours[0][0] - (12 - d)).abs < 1e-9 } and: { got.any({|e| e[0] >= (12 - 1e-9) }) }
};
var l = List.new;
[0, 1000000].do {|base|
	// S30a (review probe P8 B): '4' plays at 12 - 5e-5; the instrument's play(2) at 12 - 4e-5 replaces
	// the routine (the new one waits for bar 12); panic 12 - 3e-5; resume 12 - 2e-5 -> bar 12.
	// 9cbbcff: 11.99995:4 12:4. Since E2 (D3) the play(2) pending at the panic lands on 12, at
	// position 2: '3' on 12, '4' on 13 (as without the panic); before E2 '1' followed at 13 - d.
	[5e-5, 5e-7].do {|d|
		l.add((name: "S30a base % '4' at 12 - %, a.play(2) replaces the routine, panic, resume on 12: '4' not played again, '3' on 12 (D3)".format(base, d),
			beats: 20, setup: {|m|
				newClock.(m, base); m.a = h.inst(m, \a); drifted.(m, base, d);
				chain.(m, base, [[12 - (0.8 * d), { m.sequencer.sequencerTracks[\a].play(2) }],
					[12 - (0.6 * d), { pnc.(m) }], [12 - (0.4 * d), { m.sequencer.resume }]]);
			},
			check: {|m|
				var f = List.new, got = rel.(m, base, 11.5, 13.5);
				h.expect(f, same.(got, [[12 - d, 4], [12, 3], [13, 4]]), "events 11.5..13.5 = " ++ fmt.(got));
				f }));
	};
	// S30b (locate's 1e-6 tolerance): '4' plays at 12 - 5e-7, panic 12 - 3e-7, resume 12 - 2e-7: the floor
	// (13 - 5e-7) is past the bar, so resume starts at '1'. 9cbbcff: 11.9999995:4 12:4 (as 52c520b).
	l.add((name: "S30b base % '4' at 12 - 5e-7, panic 12 - 3e-7, resume 12 - 2e-7: no second '4', '1' at 13 - 5e-7".format(base),
		beats: 20, setup: {|m|
			newClock.(m, base); m.a = h.inst(m, \a); drifted.(m, base, 5e-7);
			chain.(m, base, [[12 - 3e-7, { pnc.(m) }], [12 - 2e-7, { m.sequencer.resume }]]);
		},
		check: {|m|
			var f = List.new, got = rel.(m, base, 11.5, 13.5);
			h.expect(f, same.(got, [[12 - 5e-7, 4], [13 - 5e-7, 1]]), "events 11.5..13.5 = " ++ fmt.(got));
			f }));
	// S30c (the routine ends itself): '4' plays at 12 - 5e-5; speed 1e9 asked at 12 - 4e-5 (pending:
	// unplayable, so on bar 12 the routine warns and ends); at 12: panic, speed 1, resume (same bar).
	// 9cbbcff: the floor was never set -> 11.99995:4 12:4.
	l.add((name: "S30c base % '4' at 12 - 5e-5, the routine ends itself on 12 (unplayable speed), panic, speed 1, resume at 12: '4' not played again".format(base),
		beats: 20, setup: {|m|
			newClock.(m, base); m.a = h.inst(m, \a); drifted.(m, base, 5e-5);
			chain.(m, base, [[12 - 4e-5, { h.pt(m, \a).speed = 1e9 }],
				[12, {
					// precondition: the play routine woke on 12 first and adopted the speed (then ended)
					m.sawSpeed = h.pt(m, \a).speed;
					pnc.(m); h.pt(m, \a).speed = 1; m.sequencer.resume }]]);
		},
		check: {|m|
			var f = List.new, got = rel.(m, base, 11.5, 13.5);
			h.expect(f, m.sawSpeed == 1e9, "precondition: the routine did not adopt the speed on 12 before the panic (speed %)".format(m.sawSpeed));
			h.expect(f, playedOnce.(got, 5e-5), "events 11.5..13.5 = " ++ fmt.(got));
			f }));

	// S30d PINNED (review LOW2, a consequence of R60, same as main): a hair step that is the last step
	// of a cycle ending on the resume bar is not caught by the window: '1:3.99995 2:0.00005', panic 9.3,
	// resume 10.2 (bar 12): the '2' due at 11.99995 does not play; '1' on 12 as without the panic.
	l.add((name: "S30d pinned (LOW2) base % last step of the cycle 5e-5 before the resume bar is not played".format(base),
		beats: 20, setup: {|m|
			newClock.(m, base); m.a = h.inst(m, \a);
			m.clock.schedAbs(base + 0.5, { m.a.seq(\trigger, "1:3.99995 2:0.00005"); nil });
			chain.(m, base, [[9.3, { pnc.(m) }], [10.2, { m.sequencer.resume }]]);
		},
		check: {|m|
			var f = List.new, got = rel.(m, base, 11.5, 16.5);
			h.expect(f, same.(got, [[12, 1], [16 - 5e-5, 2], [16, 1]]), "events 11.5..16.5 = " ++ fmt.(got));
			f }));
	// S30e PINNED (review LOW3, a consequence of R60): steps shorter than the window, inside the cycle,
	// all play together on the resume bar. Cycle 8: '1' at 0, '2' at 4 - 8e-5, '3' at 4 - 5e-5, '4' at 4.
	// Panic 9.3, resume 13.2 (bar 16, mid-cycle): '2', '3' and '4' all on 16.
	l.add((name: "S30e pinned (LOW3) base % steps of 3e-5 and 5e-5 before the resume bar play together on it".format(base),
		beats: 20, setup: {|m|
			newClock.(m, base); m.a = h.inst(m, \a);
			m.clock.schedAbs(base + 0.5, { m.a.seq(\trigger, "1:3.99992 2:0.00003 3:0.00005 4:4"); nil });
			chain.(m, base, [[9.3, { pnc.(m) }], [13.2, { m.sequencer.resume }]]);
		},
		check: {|m|
			var f = List.new, got = rel.(m, base, 15.5, 16.5);
			h.expect(f, same.(got, [[16, 2], [16, 3], [16, 4]]), "events 15.5..16.5 = " ++ fmt.(got));
			f }));
	// S30f untouched == main: an undrifted track, panic 9.3, resume 10.2: from bar 12 it plays what it
	// would have without the panic ('3' on 12, cycle of 3 from anchor 4)
	l.add((name: "S30f untouched base % undrifted '1 2 3', panic 9.3, resume 10.2: as without the panic from 12".format(base),
		beats: 20, setup: {|m|
			newClock.(m, base); m.a = h.inst(m, \a);
			m.clock.schedAbs(base + 0.5, { m.a.seq(\trigger, "1 2 3"); nil });
			chain.(m, base, [[9.3, { pnc.(m) }], [10.2, { m.sequencer.resume }]]);
		},
		check: {|m|
			var f = List.new, got = rel.(m, base, 11.5, 15.5);
			h.expect(f, same.(got, [[12, 3], [13, 1], [14, 2], [15, 3]]), "events 11.5..15.5 = " ++ fmt.(got));
			f }));
};
l
}
