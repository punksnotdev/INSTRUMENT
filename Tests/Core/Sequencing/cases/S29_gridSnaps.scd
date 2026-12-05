// S29 (E1 review 11-28 MED2): behaviour tests for the two snaps no behaviour test pinned.
// - gridBeat (ParameterTrack:play, the start read and the bar-line restart read): an anchor started on
//   the bar grid is that bar exactly, never the float clock read (B1, docs/notes/beats-reads.md).
//   Mutant M6 (both reads taken raw) makes S29a and S29b fail.
// - snapCycle: three "1:1/3" steps sum to 0.99999999999999001, not 1 (F3 M1). Unsnapped, the error
//   grows with the cycle count. Mutant M1 (snapCycle returns its argument) makes S29c fail.
// Steps are checked against the exact grid within 1e-9 beats (the harness's sameEvents allows 1e-6).
{|h|
var onGrid = {|got, want| (got.size == want.size) and: {
	got.every({|e, i| ((e[0] - want[i][0]).abs < 1e-9) and: { e[1].asString == want[i][1].asString } }) } };
var fmt = {|got| got.collect({|e| [e[0].round(1e-12), e[1]] }).asCompileString };
[
	(
		// go(1/3) called 5e-7 early at 9 + 1/3 (quantize 0) anchors '1 2 3 4' at 9 - 5e-7: its steps lie
		// 5e-7 before the beats. The re-seq at 10.5 waits for the bar line; the routine wakes for '4' at
		// 12 - 5e-7, within 1e-6 of the bar, and restarts there: the new anchor is 12, not 12 - 5e-7
		name: "S29a a re-seq restarts a drifted track (steps 5e-7 early) on the exact bar line 12: '5 6 7 8' on 13, 14, 15 exactly",
		beats: 18,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(9 + (1/3) - 5e-7, { h.pt(m, \a).go(1/3); nil });
			m.clock.schedAbs(10.5, { m.a.seq(\trigger, "5 6 7 8"); nil });
		},
		check: {|m|
			var f = List.new, got = m.a.vals(12.5, 16.5);
			h.expect(f, h.sameEvents(m.a.vals(11.9, 12.1), [[12, 5]]), "events 11.9..12.1 = " ++ fmt.(m.a.vals(11.9, 12.1)));
			h.expect(f, onGrid.(got, [[13, 6], [14, 7], [15, 8], [16, 5]]), "events 12.5..16.5 = " ++ fmt.(got));
			f
		}
	),
	(
		// a clock meter set from a beat 3e-7 past bar 8 (clock.beatsPerBar_ sets the clock's
		// baseBarBeat there) moves the clock's own bar grid: a play quantized to the bar starts at
		// 12 + 3e-7. The track's anchor is still the grid bar 12
		name: "S29b a play whose quantized start is 3e-7 off the bar (clock meter set at 8 + 3e-7) is anchored on 12: steps on 13, 14, 15 exactly",
		beats: 18,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(8 + 3e-7, { m.clock.beatsPerBar = 4; nil });
			m.clock.schedAbs(8.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
		},
		check: {|m|
			var f = List.new, got = m.a.vals(12.5, 16.5);
			h.expect(f, h.sameEvents(m.a.vals(11.9, 12.1), [[12, 1]]), "events 11.9..12.1 = " ++ fmt.(m.a.vals(11.9, 12.1)));
			h.expect(f, onGrid.(got, [[13, 2], [14, 3], [15, 4], [16, 1]]), "events 12.5..16.5 = " ++ fmt.(got));
			f
		}
	),
	(
		// go(1e6) queued at 9.5 lands on bar 12 a million cycles into the triplet: unsnapped, the cycle's
		// 1e-14 error puts every step 1e-8 early
		name: "S29c go(1000000) on the triplet '1:1/3 2:1/3 3:1/3' plays on the exact 1/3 grid from 12 (cycle snapped to 1)",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1:1/3 2:1/3 3:1/3"); nil });
			m.clock.schedAbs(9.5, { m.a.go(1000000); nil });
		},
		check: {|m|
			var f = List.new, got = m.a.vals(11.9, 13.9);
			h.expect(f, onGrid.(got, (0..5).collect {|k| [12 + (k / 3), (k % 3) + 1] }), "events 11.9..13.9 = " ++ fmt.(got));
			f
		}
	)
] }
