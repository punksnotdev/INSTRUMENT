// seq-core E1 (11-28): waitTolerance is gone (track times are computed from the anchor, no drift);
// these cases pass unchanged and now pin the anchor model (locate: an event within 1e-6 beats is due).
// S24 (review 11-21, follow-up of B1): pins of main's float window for a step whose computed
// position is a rounding error before the start position (ParameterTrack:waitTolerance,
// 1e-9 x max(1, |beat|)). w1c route B (11-23): the ulp-scaled window and the step snap were backed
// out; these cases pass on main's code and pin its behaviour. The clock-base-2e5 variants of
// S24a (E4) and S24b (E1) test the dropped behaviour (at beat 2e5 the window is 2e-4 beats, so a
// step 1e-4 in the past plays as if due now) and moved to the seq-core lane.
// Patterns are seq'd at 0.5 and start on 4 ("1 2 3 4": step n on beats n-1 mod 4).
{|h|
var atBase = {|m, base|
	// a clock that starts at `base` (the main reads m.clock, so the sequencer follows it)
	if(base > 0) { m.clock = TempoClock.new(m.clock.tempo); m.clock.beats = base };
};
var rel = {|got, base| got.collect({|e| [e[0] - base, e[1]] }) };
var e4 = {|base| (
	name: "S24a (E4) clock base %: go(0.5001, now) at 9.5, panic 11.99995, resume 11.99997: '4' once at 11.9999, not again on 12".format(base),
	beats: 16,
	setup: {|m|
		atBase.(m, base);
		m.a = h.inst(m, \a);
		m.clock.schedAbs(base + 0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
		m.clock.schedAbs(base + 9.5, { h.pt(m, \a).go(0.5001); nil });
		m.clock.schedAbs(base + 11.99995, { m.clock.clear; m.sequencer.panic;
			m.clock.schedAbs(base + 11.99997, { m.sequencer.resume; nil }); nil });
	},
	check: {|m|
		var f = List.new, got = rel.(m.a.vals(base + 9.4, base + 12.5), base);
		h.expect(f, h.sameEvents(got, [[9.9999, 2], [10.9999, 3], [11.9999, 4]]),
			"events 9.4..12.5 (relative to base) = " ++ got.asCompileString);
		f
	}
) };
var e1 = {|base| (
	name: "S24b (E1) clock base %: go(0.0001, now) at 9.0 skips step '1' (1e-4 in the past); '2' '3' '4' on x.9999".format(base),
	beats: 16,
	setup: {|m|
		atBase.(m, base);
		m.a = h.inst(m, \a);
		m.clock.schedAbs(base + 0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
		m.clock.schedAbs(base + 9.0, { h.pt(m, \a).go(0.0001); nil });
	},
	check: {|m|
		var f = List.new, got = rel.(m.a.vals(base + 8.99, base + 12.5), base);
		h.expect(f, h.sameEvents(got, [[9.9999, 2], [10.9999, 3], [11.9999, 4]]),
			"events 8.99..12.5 (relative to base) = " ++ got.asCompileString);
		f
	}
) };
[
	// at clock base 0 the window is 1e-9 x ~10 beats, far below the 1e-4 these cases use
	e4.(0),
	e1.(0),
	// a start a rounding error past a step plays that step now (inside the window), and the next
	// step waits from the step's position, not the start's: '3' on 10
	(
		name: "S24e go(1 + 5e-15, now) at 9 is step position 1: '2' now, '3' at 10",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(9, { h.pt(m, \a).go(1.000000000000005); nil });
		},
		check: {|m|
			var f = List.new, at9 = m.a.vals(8.99, 9.01), three = m.a.vals(9.5, 10.5);
			h.expect(f, h.sameEvents(at9, [[9, 2]]), "events 8.99..9.01 = " ++ at9.asCompileString);
			h.expect(f, (three.size == 1) and: { three[0][1].asString == "3" } and: { (three[0][0] - 10).abs < 1e-15 },
				"'3' at % (want 10) in %".format(three.collect({|e| e[0].asStringPrec(17) }), three.asCompileString));
			f
		}
	),
	// review 11-21 (2): sequencer.go(1/3) queued for a bar plays the step at exactly 1/3 on that
	// bar line (the bar-grid origin, ParameterTrack:gridBeat, keeps the wait from going below 0)
	(
		name: "S24c sequencer.go(1/3) at 9.5 on the triplet '1:1/3 2:1/3 3:1/3' plays '2' on the bar line 12, then '3'",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1:1/3 2:1/3 3:1/3"); nil });
			m.clock.schedAbs(9.5, { m.sequencer.go(1/3); nil });
		},
		check: {|m|
			var f = List.new, got = m.a.vals(11.9, 12.5);
			h.expect(f, h.sameEvents(got, [[12, 2], [12 + (1/3), 3]]), "events 11.9..12.5 = " ++ got.asCompileString);
			f
		}
	),
	(
		name: "S24d sequencer.go(1/3) at 9.5 on '1 2 3 4'.speed(3) plays '2' on the bar line 12, then '3'",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4").speed(3); nil });
			m.clock.schedAbs(9.5, { m.sequencer.go(1/3); nil });
		},
		check: {|m|
			var f = List.new, got = m.a.vals(11.9, 12.5);
			h.expect(f, h.sameEvents(got, [[12, 2], [12 + (1/3), 3]]), "events 11.9..12.5 = " ++ got.asCompileString);
			f
		}
	)
] }
