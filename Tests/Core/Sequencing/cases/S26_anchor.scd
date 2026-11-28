// S26 (seq-core E1, plan PLAN-i8t-sequencer-core-2026-11-21 §5.2 E1): a track's position is a function
// of the clock beat and its anchor: time of event j in cycle c = anchor + (c * cycle + pos[j]) / speed.
// F3-2, F3-2c, F3-6 and F3-7 are copied verbatim from AUDIT-i8t-scheduling-2026-11-21.md Appendix A
// (F3-2 and F3-7 also exist as S22e / S22a). FA-1 .. FA-4 are the plan's E1 tests.
{|h|
var resume = {|m, p, r| m.clock.schedAbs(p, { m.clock.clear; m.sequencer.panic; m.clock.schedAbs(r, { m.sequencer.resume; nil }); nil }) };
[
	// ---- F3 Appendix A, verbatim
	(
		name: "F3-2 M1: go(8) on '1 2 3 4 5 6'.speed(6) plays step 1 on the bar line it lands on (12)",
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
	),
	(
		name: "F3-2c control: go(8) on '1 2 3 4'.speed(4) plays step 1 on 12",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4").speed(4); nil });
			m.clock.schedAbs(9.5, { m.a.go(8); nil });
		},
		check: {|m|
			var f = List.new, got = m.a.vals(11.9, 12.1);
			h.expect(f, h.sameEvents(got, [[12, 1]]), "events 11.9..12.1 = " ++ got.asCompileString);
			f
		}
	),
	(
		name: "F3-6 M3: 60000 steps of 1/6 beat from clock beat 4e6 stay within 1e-9 beats of the grid",
		beats: 10000,
		setup: {|m|
			var k = 0, b0;
			m.maxErr = 0; m.nEvents = 0;
			m.clock.beats = 4000000;
			m.a = h.inst(m, \a);
			m.a.hook = {|spy, v|
				var now = thisThread.beats, err;
				if(k == 0) { b0 = now };
				err = (now - (b0 + (k / 6))).abs;
				if(err > m.maxErr) { m.maxErr = err };
				k = k + 1; m.nEvents = k;
				spy.log = List.new;
			};
			m.a.seq(\trigger, "1 2 3 4 5 6").speed(6);
		},
		check: {|m|
			var f = List.new;
			h.expect(f, m.nEvents > 20000, "only % events ran".format(m.nEvents));
			h.expect(f, m.maxErr < 1e-9, "max drift % beats over % events".format(m.maxErr, m.nEvents));
			f
		}
	),
	(
		name: "F3-7 M1 (R31b): resume plays the step due on the bar line ('1 2 3 4 5 6'.speed(6): step 1 on 16)",
		beats: 20,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4 5 6").speed(6); nil });
			m.clock.schedAbs(9.3, { m.clock.clear; m.sequencer.panic; m.clock.schedAbs(13.2, { m.sequencer.resume; nil }); nil });
		},
		check: {|m|
			var f = List.new, got = m.a.vals(15.9, 16.1);
			h.expect(f, h.sameEvents(got, [[16, 1]]), "events 15.9..16.1 = " ++ got.asCompileString);
			f
		}
	),
	// ---- plan FA-1 .. FA-3
	(
		name: "FA-1 go(8) queued at 9.5 on the triplet '1:1/3 2:1/3 3:1/3' plays step 1 on 12, then 2, 3",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1:1/3 2:1/3 3:1/3"); nil });
			m.clock.schedAbs(9.5, { m.a.go(8); nil });
		},
		check: {|m|
			var f = List.new, got = m.a.vals(11.9, 12.9);
			h.expect(f, h.sameEvents(got, [[12, 1], [12 + (1/3), 2], [12 + (2/3), 3]]), "events 11.9..12.9 = " ++ got.asCompileString);
			f
		}
	),
	(
		name: "FA-2 resume (panic 9.3, resume 13.2) of 10 steps at .speed(10): the whole cycle 0..9 from 16, on the 1/10 grid",
		beats: 20,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "0 1 2 3 4 5 6 7 8 9").speed(10); nil });
			resume.(m, 9.3, 13.2);
		},
		check: {|m|
			var f = List.new, got = m.a.vals(15.9, 16.95);
			h.expect(f, h.sameEvents(got, (0..9).collect {|k| [16 + (k / 10), k] }), "events 15.9..16.95 = " ++ got.asCompileString);
			f
		}
	),
	(
		name: "FA-2b a track panicked before its first bar (no anchor yet) resumes from step 1 on the resume bar (8)",
		beats: 12,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			resume.(m, 1.3, 6.2);
		},
		check: {|m|
			var f = List.new, got = m.a.vals(0, 10.1);
			h.expect(f, h.sameEvents(got, [[8, 1], [9, 2], [10, 3]]), "events 0..10.1 = " ++ got.asCompileString);
			f
		}
	),
	(
		name: "FA-3 go(1) queued at 9.5 on '1 2 3 4 5 6 7 8' at clock 2 lands on step 3 on 12 (anchor = B - t)",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4 5 6 7 8"); m.a.clock_(2); nil });
			m.clock.schedAbs(9.5, { m.a.go(1); nil });
		},
		check: {|m|
			var f = List.new, got = m.a.vals(11.9, 12.6);
			h.expect(f, h.sameEvents(got, [[12, 3], [12.5, 4]]), "events 11.9..12.6 = " ++ got.asCompileString);
			f
		}
	),
	// ---- FA-4: pure arithmetic, no clock (I8TSeqTestBareTrack: a ParameterTrack with no instrument)
	(
		name: "FA-4a cycle snap: 3 x 0.33333333333332998, 6 x 1/6, 7 x 1/7, 10 x 0.1 give a cycle of exactly 1",
		check: {|m|
			var f = List.new, got = [0.33333333333332998 ! 3, (1/6) ! 6, (1/7) ! 7, 0.1 ! 10].collect {|d| I8TSeqTestBareTrack.durs(d).cycle };
			h.expect(f, got.every {|x| x == 1.0 }, "cycle - 1 = " ++ (got - 1).asCompileString);
			f
		}
	),
	(
		name: "FA-4b timeOf stays within 1e-9 beats of the ideal up to 1e7 cycles after an anchor at 4e6",
		check: {|m|
			var f = List.new, t = I8TSeqTestBareTrack.durs((1/6) ! 6, 1, 4000000), worst = 0, at;
			[0, 1, 1000, 123456, 1000000, 10000000].do {|cc| 6.do {|jj|
				var err = (t.timeOf(cc, jj) - (4000000 + cc + (jj / 6))).abs;
				if(err > worst) { worst = err; at = [cc, jj] };
			} };
			h.expect(f, worst < 1e-9, "worst error % at %".format(worst, at));
			f
		}
	),
	(
		name: "FA-4c locate(bar line) lands on step 0 for 6/7/10/13/14/15/19/22 steps per beat and the truncated triplet",
		check: {|m|
			var f = List.new, bad = List.new;
			[6, 7, 10, 13, 14, 15, 19, 22].do {|n|
				var t = I8TSeqTestBareTrack.durs((1 / n) ! n, 1, 4);
				[8, 12, 16, 400, 4000004].do {|b| var cur = t.locate(b);
					if((cur[1] != 0) or: { (t.timeOf(cur[0], cur[1]) - b).abs > 1e-9 }) { bad.add([n, b, cur]) } };
			};
			{ var t = I8TSeqTestBareTrack.durs(0.33333333333332998 ! 3, 1, 4);
				[8, 12, 4000004].do {|b| var cur = t.locate(b);
					if((cur[1] != 0) or: { (t.timeOf(cur[0], cur[1]) - b).abs > 1e-9 }) { bad.add(["1:1/3", b, cur]) } } }.value;
			h.expect(f, bad.isEmpty, "not on step 0: " ++ bad.asArray.asCompileString);
			f
		}
	),
	(
		name: "FA-4d locate mid-cycle: '1 2 3 4' at speed 2 from anchor 4: beat 5.2 -> step 3 of cycle 0 (5.5), beat 6 -> cycle 1 step 0",
		check: {|m|
			var f = List.new, t = I8TSeqTestBareTrack.durs(1 ! 4, 2, 4);
			h.expect(f, t.locate(5.2) == [0, 3], "locate(5.2) = " ++ t.locate(5.2));
			h.expect(f, t.timeOf(0, 3) == 5.5, "timeOf(0, 3) = " ++ t.timeOf(0, 3));
			h.expect(f, t.locate(6) == [1, 0], "locate(6) = " ++ t.locate(6));
			h.expect(f, t.locate(5.5 - 1e-7) == [0, 3], "an event within eps after the beat is found: " ++ t.locate(5.5 - 1e-7));
			f
		}
	)
] }
