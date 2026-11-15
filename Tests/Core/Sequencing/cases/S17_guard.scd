// S17: errors are caught with I8TGuard, not try: in sclang 3.13 try leaks stack slots for an
// error thrown with operands pending (upstream #232) and sclang segfaults after ~100 such
// catches. The guarded makeBundle must still produce the same timestamped bundles, with a
// nested server.bind inside the trigger landing in the outer bundle.
{|h| [
	(name: "S17 3000 trigger errors with 8 operands pending: no crash, exact counts", hang: \trigger,
		script: "sequencerCrashCase.scd", timeout: 90),
	(name: "S17 3000 every() errors with 8 operands pending: no crash, values intact", hang: \every,
		script: "sequencerCrashCase.scd", timeout: 90),
	(
		name: "S17 guarded makeBundle: one bundle per event at the event's logical time, nested bind inside",
		beats: 12,
		setup: {|m|
			h.ownServer(m); m.server.addr.record = true;   // own trap: the shared one records every test
			m.a = h.inst(m, \a); m.a.server = m.server;
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
		},
		check: {|m|
			var f = List.new, cap, mine, want;
			cap = m.trap.captured ? [];
			// the trap is shared by all tests; keep the bundles that carry this spy's messages,
			// for beats 4..12 (all four events of two cycles)
			mine = cap.select({|c| c[2].any({|msg| msg[0] == "/spy" }) }).select({|c|
				var b = m.clock.secs2beats(c[0]); (b > 3.9) and: { b < 11.9 } });
			want = (4..11).collect({|b| [m.clock.beats2secs(b), ((b % 4) + 1).asString] });
			h.expect(f, mine.size == 8, "bundles = " ++ mine.size);
			mine.do {|c, i|
				h.expect(f, (c[0] - want[i][0]).abs < 1e-9, "bundle % logical time % vs %".format(i, c[0], want[i][0]));
				h.expect(f, c[1] == m.server.latency, "bundle % latency %".format(i, c[1]));
				h.expect(f, c[2] == [["/spy", want[i][1]], ["/spyNested", want[i][1]]], "bundle % messages %".format(i, c[2]));
			};
			f
		}
	)
] }
