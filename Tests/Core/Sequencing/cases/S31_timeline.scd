// S31 (seq-core E2, plan PLAN-i8t-sequencer-core-2026-11-21 §2.3, §5.2 E2; L12 addendum §7.1): one
// timeline drives the tracks. Per instant: adoption and parameter steps (phase 3), then notes (phase
// 4), then the phase-5 hook; every()/when() before all of them (R42/R54). Requests change state only;
// the timeline re-arms by schedAbs to a stamped beat, at most one live callback.
// F3-1/F3-1c are verbatim from AUDIT-i8t-scheduling-2026-11-21 Appendix A.
{|h|
var paramFirst = {|m, f|
	var log = m.a.log, bad;
	bad = (4..11).select {|b|
		var ia = log.detectIndex {|e| (e[0] == b) and: { e[1] == \amp } };
		var it = log.detectIndex {|e| (e[0] == b) and: { e[1] == \trigger } };
		ia.isNil or: { it.isNil } or: { ia > it }
	};
	h.expect(f, bad.isEmpty, "the trigger ran before the amp step of the same beat on beats " ++ bad.asCompileString);
};
var fmt = {|got| got.collect({|e| [e[0].round(1e-9), e[1]] }).asCompileString };
var same = {|got, want| (got.size == want.size) and: { got.every({|e, i| ((e[0] - want[i][0]).abs < 1e-9) and: { e[1].asString == want[i][1].asString } }) } };
[
	(
		name: "S31a F3-1 H1: a parameter step applies before the note of the same beat (trigger seq'd first)",
		beats: 16,
		setup: {|m| m.a = h.inst(m, \a); m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); m.a.seq(\amp, "5 6 7 8"); nil }) },
		check: {|m| var f = List.new; paramFirst.(m, f); f }
	),
	(
		name: "S31b F3-1c control: same check with the amp pattern seq'd first",
		beats: 16,
		setup: {|m| m.a = h.inst(m, \a); m.clock.schedAbs(0.5, { m.a.seq(\amp, "5 6 7 8"); m.a.seq(\trigger, "1 2 3 4"); nil }) },
		check: {|m| var f = List.new; paramFirst.(m, f); f }
	),
	(
		// FA-5: across instruments. a's note track is created first, b's amp track later; both log
		// into one list, so the list is the order they ran in
		name: "S31c FA-5 another instrument's parameter step precedes a note on the same beat (note seq'd first)",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a); m.b = h.inst(m, \b); m.b.log = m.a.log;
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); m.b.seq(\amp, "5 6 7 8"); nil });
		},
		check: {|m|
			var f = List.new, log = m.a.log, bad;
			bad = (4..11).select {|b|
				var ib = log.detectIndex {|e| (e[0] == b) and: { e[1] == \amp } };
				var ia = log.detectIndex {|e| (e[0] == b) and: { e[1] == \trigger } };
				ia.isNil or: { ib.isNil } or: { ib > ia }
			};
			h.expect(f, bad.isEmpty, "a's note ran before b's amp step on beats " ++ bad.asCompileString);
			f
		}
	),
	(
		// FA-7: F3-1 after i.stop; i.play (the sequencer stops every track; the instrument plays again
		// on 12: its tracks restart in a new order of requests)
		name: "S31d FA-7 F3-1 again after sequencer.stop (9.5) and play (10.5): amp before trigger on 12..19",
		beats: 22,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); m.a.seq(\amp, "5 6 7 8"); nil });
			m.clock.schedAbs(9.5, { m.sequencer.stop; nil });
			m.clock.schedAbs(10.5, { m.sequencer.playInstrument(m.a); nil });
		},
		check: {|m|
			var f = List.new, log = m.a.log, bad;
			bad = (12..19).select {|b|
				var ia = log.detectIndex {|e| (e[0] == b) and: { e[1] == \amp } };
				var it = log.detectIndex {|e| (e[0] == b) and: { e[1] == \trigger } };
				ia.isNil or: { it.isNil } or: { ia > it }
			};
			h.expect(f, bad.isEmpty, "the trigger ran before the amp step on beats " ++ bad.asCompileString);
			f
		}
	),
	(
		// FA-10: the bundles of one instant carry one time tag (logical time + latency)
		name: "S31e FA-10 two tracks on one beat send bundles with equal time tags",
		beats: 12,
		setup: {|m|
			h.ownServer(m); m.server.addr.record = true;
			m.a = h.inst(m, \a); m.a.server = m.server; m.b = h.inst(m, \b); m.b.server = m.server;
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); m.b.seq(\trigger, "5 6 7 8"); nil });
		},
		check: {|m|
			var f = List.new, cap = (m.trap.captured ? []).select({|c| c[2].any({|msg| msg[0] == "/spy" }) }), bad = List.new;
			(4..10).do {|b|
				var at = cap.select({|c| (m.clock.secs2beats(c[0]) - b).abs < 1e-6 });
				if((at.size != 2) or: { at[0][0] != at[1][0] } or: { at[0][1] != at[1][1] }) { bad.add([b, at.collect({|c| [c[0], c[1]] })]) };
			};
			h.expect(f, bad.isEmpty, "beats whose two bundles differ in logical time or latency: " ++ bad.asCompileString);
			f
		}
	),
	(
		// phase 5 (L12 §7.1): the hook runs once per instant, after its notes, with T. The go(0, now)
		// at 9.5 moves the track off the armed 10: the callback armed for 10 is superseded (token) and
		// runs no instant, so the hook sees exactly the event times
		name: "S31f phase-5 hook: once per instant, after the notes of T, with T; a superseded callback runs no instant",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a); m.hooks = List.new;
			m.sequencer.timeline.afterInstant = {|t| m.hooks.add([t, thisThread.beats, m.a.log.count({|e| e[0] == t })]) };
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(9.5, { m.a.go(0, true); nil });
		},
		check: {|m|
			var f = List.new, hooks = m.hooks.select({|e| e[0] < 13.9 }), want = [4, 5, 6, 7, 8, 9, 9.5, 10.5, 11.5, 12.5, 13.5];
			h.expect(f, hooks.collect(_[0]) == want, "hook times = " ++ hooks.collect(_[0]));
			h.expect(f, hooks.every({|e| (e[1] == e[0]) and: { e[2] == 1 } }), "hook [T, its thisThread.beats, notes of T before it] = " ++ hooks.asCompileString);
			f
		}
	),
	(
		// R42/R54: every() before the steps of its beat (until E4 runs it inside the timeline). A step
		// of 4 beats is armed 4 beats ahead, the beat routine's tick one beat ahead: without the
		// timeline's yield to the beat routine on a whole beat the note would run first
		name: "S31g every(1) runs before the note of its beat (a 4-beat step armed before the tick)",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a); m.seen = List.new;
			m.a.hook = {|spy, v| m.seen.add([thisThread.beats, m.lastEvery]) };
			m.sequencer.play;
			m.sequencer.repeatFunctions[1] = List[(function: { m.lastEvery = thisThread.beats }, offset: 0)];
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1:4"); nil });
		},
		check: {|m|
			var f = List.new, got = m.seen.select({|e| e[0] < 13 });
			h.expect(f, (got.size == 3) and: { got.every({|e| e[1] == e[0] }) }, "[note beat, last every() beat] = " ++ got.asCompileString);
			f
		}
	),
	(
		// a resume on the bar itself applies at once: a late-window event ('4', 2e-6 before 12, never
		// played: panic at 11.5) is due before now and must carry now (12), not its own past time
		name: "S31h resume exactly on bar 12: the late-window '4' (12 - 2e-6) plays at 12, not in the past",
		beats: 18,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(9 + (1/3) - 2e-6, { h.pt(m, \a).go(1/3); nil });
			m.clock.schedAbs(11.5, { m.clock.clear; m.sequencer.panic;
				m.clock.schedAbs(12, { m.sequencer.resume; nil }); nil });
		},
		check: {|m|
			var f = List.new, got = m.a.vals(11.4, 13.5);
			h.expect(f, same.(got, [[12, 4], [13 - 2e-6, 1]]), "events 11.4..13.5 = " ++ fmt.(got));
			f
		}
	),
	(
		// L12 §7.1: the instant fires what the cursor says is due however far the clock moved. A step
		// of the clock (2.25 beats forward at 9.5, made between instants as the clock follower would)
		// skips no event: 10 and 11 come at once, each with its own logical time
		name: "S31i the clock steps 2.25 beats forward at 9.5: no event is skipped",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			SystemClock.schedAbs(m.clock.beats2secs(9.5), { m.clock.beats = m.clock.beats + 2.25; nil });
		},
		check: {|m|
			var f = List.new, got = m.a.vals(4, 15.9);
			h.expect(f, same.(got, (4..15).collect({|b| [b, (b % 4) + 1] })), "events 4..16 = " ++ fmt.(got));
			f
		}
	),
	(
		// one live callback (I3): 200 re-seqs in one bar add no clock entry each
		name: "S31j 200 re-seqs in one bar leave at most a few entries in the clock queue",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(9.5, { 200.do {|i| m.a.seq(\trigger, "% 2 3 4".format(i)) }; m.queued = m.clock.queue.select(_.notNil).size; nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, m.queued.notNil and: { m.queued < 30 }, "clock queue slots in use after 200 re-seqs = " ++ m.queued);
			h.expect(f, same.(m.a.vals(11.9, 13.1), [[12, 199], [13, 2]]), "events 11.9..13.1 = " ++ fmt.(m.a.vals(11.9, 13.1)));
			f
		}
	),
	(
		// untouched == main: two plain instruments with a parameter each play what they played before E2
		name: "S31k untouched: two instruments, trigger and amp, play the same events as before E2",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a); m.b = h.inst(m, \b);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); m.b.seq(\trigger, "1:2 2:1/2 3:1/2 4"); m.b.seq(\amp, "7 8"); nil });
		},
		check: {|m|
			var f = List.new, a = m.a.log.select({|e| (e[0] >= 4) and: { e[0] < 12 } }).collect({|e| [e[0], e[2]] }),
				bt = m.b.log.select({|e| (e[0] >= 4) and: { e[0] < 12 } and: { e[1] == \trigger } }).collect({|e| [e[0], e[2]] }),
				ba = m.b.log.select({|e| (e[0] >= 4) and: { e[0] < 12 } and: { e[1] == \amp } }).collect({|e| [e[0], e[2]] });
			h.expect(f, same.(a, (4..11).collect({|b| [b, (b % 4) + 1] })), "a = " ++ fmt.(a));
			h.expect(f, same.(bt, [[4, 1], [6, 2], [6.5, 3], [7, 4], [8, 1], [10, 2], [10.5, 3], [11, 4]]), "b trigger = " ++ fmt.(bt));
			h.expect(f, same.(ba, (4..11).collect({|b| [b, if(b.even, 7, 8)] })), "b amp = " ++ fmt.(ba));
			f
		}
	)
] }
