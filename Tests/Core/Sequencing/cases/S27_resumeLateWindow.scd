// S27 (E1 review 11-28 BLOCKER, VERDICT-i8t-seq-core-E1-2026-11-28.md): a drifted go(t) caller and resume.
// A go(t) with quantize 0 anchors the track at the caller's beat minus t. A user Routine with relative
// waits drifts (-1.16e-6 after 5000 x 0.1.wait at beat 1e6, measured by the review), so the step meant
// for a bar can lie a hair before it. E1's locate took only events within 1e-6 as due, so a resume
// on that bar lost the step; main (waitTolerance, 1e-9 x |beat|) played it at 2e5 and 1e6.
// Fix (resume only, ParameterTrack:resumeLateWindow): an event up to 1e-4 beats before the resume bar
// is due and plays on the bar, but never one that already played before the panic (resumeFloor).
// Each Q12 case runs with and without the panic: after resume the panicked run plays the control's
// steps, the first one on the bar (12) when the control played it a hair before.
{|h|
var fmt = {|got| got.collect({|e| [e[0].round(1e-9), e[1]] }).asCompileString };
var setupQ12 = {|d| {|m, base|
	m.clock.schedAbs(base + 0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
	// go(1/3) called d early (d < 0: late) at 9 + 1/3: '4' (position 3) is due at 12 - d
	m.clock.schedAbs(base + 9 + (1/3) - d, { h.pt(m, \a).go(1/3); nil });
} };
var mkRun = {|base, setupF, p, r, panic, onControl|
	{|m|
		if(base > 0) { m.clock = TempoClock.new(m.clock.tempo); m.clock.beats = base };
		m.a = h.inst(m, \a);
		setupF.(m, base);
		if(panic) {
			m.clock.schedAbs(base + p, { m.clock.clear; m.sequencer.panic;
				m.clock.schedAbs(base + r, { m.sequencer.resume; nil }); nil });
		} { onControl.(m) };
	}
};
// the panicked run's events after the resume = the control's, except that an event the control
// played before the bar `bar` plays on the bar
var q12 = {|base, d|
	var ctl, bar = 12, lo = 11.9, hi = 16.9;
	var tag = "S27a (Q12) base % go(1/3) called % early at 9+1/3; panic 10.3, resume 11.2: '4' on 12, then the control's steps".format(base, d);
	[
		(name: tag ++ " [control]", beats: 20, setup: mkRun.(base, setupQ12.(d), 10.3, 11.2, false, {|m| ctl = m }), check: {|m| [] }),
		(name: tag, beats: 20, setup: mkRun.(base, setupQ12.(d), 10.3, 11.2, true),
			check: {|m|
				var f = List.new;
				var got = m.a.vals(base + lo, base + hi).collect({|e| [e[0] - base, e[1]] });
				var want = ctl.a.vals(base + lo, base + hi).collect({|e| [e[0] - base, e[1]] });
				want = want.collect({|e| [max(e[0], bar), e[1]] });
				h.expect(f, want.size > 0 and: { want[0][1].asString == "4" }, "control did not play '4' first: " ++ fmt.(want));
				h.expect(f, (got.size == want.size) and: { got.every({|e, i| ((e[0] - want[i][0]).abs < 1e-9) and: { e[1].asString == want[i][1].asString } }) },
					"panicked % | expected %".format(fmt.(got.keep(3)), fmt.(want.keep(3))));
				f })
	]
};
var l = List.new;
[0, 1000, 200000, 1000000].do {|base|
	[-1e-5, 1e-7, 9e-7, 2e-6, 1e-5, 9e-5].do {|d| l.add(q12.(base, d)) };
};
l = l.flatten(1);

// the window's edge: a step 2e-4 before the resume bar is not due (it lies in the past); resume
// goes on with the next step, at the control's time
[0, 1000000].do {|base|
	l.add((name: "S27b base % go(1/3) called 2e-4 early: '4' (2e-4 before the resume bar 12) is not played; '1' at 13 - 2e-4".format(base),
		beats: 20, setup: mkRun.(base, setupQ12.(2e-4), 10.3, 11.2, true),
		check: {|m|
			var f = List.new, got = m.a.vals(base + 11.5, base + 13.5).collect({|e| [e[0] - base, e[1]] });
			h.expect(f, (got.size == 1) and: { (got[0][0] - (13 - 2e-4)).abs < 1e-9 } and: { got[0][1].asString == "1" }, "events 11.5..13.5 = " ++ fmt.(got));
			f }));
};

// never earlier than the panic: '4' is due at 12 - 5e-5 (go(1/3) called 5e-5 early)
[0, 1000000].do {|base|
	// panic at 12 - 2e-5, after '4' played; resume at 12 - 1e-5 (bar 12): '4' must not play again
	l.add((name: "S27c base % '4' played at 12 - 5e-5, panic 12 - 2e-5, resume 12 - 1e-5: no second '4' on 12, '1' at 13 - 5e-5".format(base),
		beats: 20, setup: mkRun.(base, setupQ12.(5e-5), 12 - 2e-5, 12 - 1e-5, true),
		check: {|m|
			var f = List.new, got = m.a.vals(base + 11.5, base + 13.5).collect({|e| [e[0] - base, e[1]] });
			h.expect(f, (got.size == 2) and: { got[0][1].asString == "4" } and: { (got[0][0] - (12 - 5e-5)).abs < 1e-9 }
				and: { got[1][1].asString == "1" } and: { (got[1][0] - (13 - 5e-5)).abs < 1e-9 }, "events 11.5..13.5 = " ++ fmt.(got));
			f }));
	// panic at 12 - 7e-5, before '4'; resume at 12 - 6e-5 (bar 12): '4' plays on 12
	l.add((name: "S27d base % panic 12 - 7e-5 before '4' (due 12 - 5e-5), resume 12 - 6e-5: '4' on 12, '1' at 13 - 5e-5".format(base),
		beats: 20, setup: mkRun.(base, setupQ12.(5e-5), 12 - 7e-5, 12 - 6e-5, true),
		check: {|m|
			var f = List.new, got = m.a.vals(base + 11.5, base + 13.5).collect({|e| [e[0] - base, e[1]] });
			h.expect(f, (got.size == 2) and: { got[0][1].asString == "4" } and: { (got[0][0] - 12).abs < 1e-9 }
				and: { got[1][1].asString == "1" } and: { (got[1][0] - (13 - 5e-5)).abs < 1e-9 }, "events 11.5..13.5 = " ++ fmt.(got));
			f }));
};

// the other ways back after a panic restart the track from step 0 on the bar (a fresh grid anchor,
// no window): the instrument's own play (SequencerTrack:play, also what a group's play calls for each
// member) while panicked, then resume leaves it alone (R31d)
[0, 1000000].do {|base|
	l.add((name: "S27e base % drifted track (go(1/3) 1e-5 early), panic 10.3, a.play at 11.2, resume 11.3: '1' on 12 (step 0, bar grid), no '4'".format(base),
		beats: 20, setup: {|m|
			if(base > 0) { m.clock = TempoClock.new(m.clock.tempo); m.clock.beats = base };
			m.a = h.inst(m, \a);
			setupQ12.(1e-5).(m, base);
			m.clock.schedAbs(base + 10.3, { m.clock.clear; m.sequencer.panic;
				m.clock.schedAbs(base + 11.2, { m.a.play; nil });
				m.clock.schedAbs(base + 11.3, { m.sequencer.resume; nil }); nil });
		},
		check: {|m|
			var f = List.new, got = m.a.vals(base + 11.5, base + 14.5).collect({|e| [e[0] - base, e[1]] });
			h.expect(f, (got.size == 3) and: { [12, 13, 14].every({|b, i| (got[i][0] - b).abs < 1e-9 }) }
				and: { got.collect({|e| e[1].asString }) == ["1", "2", "3"] }, "events 11.5..14.5 = " ++ fmt.(got));
			f }));
};
l
}
