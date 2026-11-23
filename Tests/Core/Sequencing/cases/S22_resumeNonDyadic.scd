// S22 (audit 2026-11-21 M1, case F3-7): after a panic + resume (R31b), a pattern whose cycle length
// is not an exact float still plays the step due on the bar line. Six steps of 1/6 sum to
// 0.99999999999999989 and three "1:1/3" steps to 0.99999999999999001, so `position % cycle` lands a
// rounding error past step 0 (or just before the cycle end) and step 0 was skipped. Main plays these.
// Patterns are seq'd at 0.5 and start on bar 4; panic at 9.3, resume at 13.2, next bar line 16.
{|h|
var resumeCase = {|name, pattern, speed, want|
	(
		name: name,
		beats: 20,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { var t = m.a.seq(\trigger, pattern); if(speed.notNil) { t.speed(speed) }; nil });
			m.clock.schedAbs(9.3, { m.clock.clear; m.sequencer.panic; m.clock.schedAbs(13.2, { m.sequencer.resume; nil }); nil });
		},
		check: {|m|
			var f = List.new, got = m.a.vals(15.9, 16.1);
			h.expect(f, h.sameEvents(got, want), "events 15.9..16.1 = " ++ got.asCompileString);
			f
		}
	)
};
[
	resumeCase.("S22a (F3-7) resume plays step 1 of '1 2 3 4 5 6'.speed(6) on the bar line 16",
		"1 2 3 4 5 6", 6, [[16, 1]]),
	resumeCase.("S22b resume plays step 0 of a 10-step pattern at .speed(10) on 16",
		"0 1 2 3 4 5 6 7 8 9", 10, [[16, 0]]),
	resumeCase.("S22c resume plays step 1 of the triplet '1:1/3 2:1/3 3:1/3' on 16",
		"1:1/3 2:1/3 3:1/3", nil, [[16, 1]]),
	resumeCase.("S22d control: resume plays step 1 of '1 2 3 4'.speed(4) on 16",
		"1 2 3 4", 4, [[16, 1]]),
	// the audit's F3-2: the same start-offset rule serves go(n)
	(
		name: "S22e (F3-2) go(8) queued at 9.5 on '1 2 3 4 5 6'.speed(6) plays step 1 on the bar line it lands on (12)",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4 5 6").speed(6); nil });
			m.clock.schedAbs(9.5, { m.a.go(8); nil });
		},
		check: {|m|
			var f = List.new, got = m.a.vals(11.9, 12.1);
			h.expect(f, h.sameEvents(got, [[12, 1]]), "events 11.9..12.1 = " ++ got.asCompileString);
			f
		}
	)
] }
