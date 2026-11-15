// S18: code inside every()/when() functions and triggers can stop, restart or move the
// sequencer: that must work as on main (the call runs on the caller's routine, and a
// play routine that was replaced or stopped from inside its own trigger ends there).
{|h| [
	(
		name: "S18 sequencer.stop inside every(1) at beat 6, play at 9.5: one call per beat, none while stopped",
		beats: 22,
		setup: {|m|
			m.perBeat = Dictionary.new;
			m.sequencer.play;
			m.sequencer.repeatFunctions[1] = List[(function: {
				var k = thisThread.beats;
				m.perBeat[k] = (m.perBeat[k] ? 0) + 1;
				if(k == 6) { m.sequencer.stop };
			}, offset: 0)];
			m.clock.schedAbs(9.5, { m.sequencer.play; nil });
		},
		check: {|m|
			var f = List.new, got = (0..19).collect({|k| m.perBeat[k.asFloat] ? 0 });
			h.expect(f, got == ((1 ! 7) ++ (0 ! 3) ++ (1 ! 10)), "every(1) calls per beat 0..19 = " ++ got);
			f
		}
	),
	(
		name: "S18 0.5.wait inside a trigger at beat 6: reported once, other track's bundles keep flowing, grid kept",
		beats: 22,
		setup: {|m|
			h.ownServer(m); m.server.addr.record = true;   // own trap: the shared one records every test
			m.a = h.inst(m, \a); m.b = h.inst(m, \b); m.b.server = m.server;
			m.a.hook = {|spy, v| if(thisThread.beats == 6) { 0.5.wait } };
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); m.b.seq(\trigger, "5 6 7 8"); nil });
		},
		check: {|m|
			var f = List.new, pt = h.pt(m, \a), bBeats;
			bBeats = (m.trap.captured ? []).select({|c| c[2].any({|msg| msg[0] == "/spy" }) })
				.collect({|c| m.clock.secs2beats(c[0]).round(1e-6) }).select({|b| (b >= 4) and: { b < 20 } });
			h.expect(f, bBeats == (4..19).collect(_.asFloat), "b bundles at beats " ++ bBeats);
			h.expect(f, m.a.vals(4, 20).collect(_[0]) == (4..19).collect(_.asFloat), "a events at " ++ m.a.vals(4, 20).collect(_[0]));
			h.expect(f, pt.triggerErrors.size == 1,
				"a trigger errors " ++ pt.triggerErrors.asCompileString);
			h.expect(f, m.server.addr.isKindOf(I8TSeqTestTrapAddr), "server.addr left as " ++ m.server.addr.class);
			f
		}
	),
	(
		name: "S18 Condition.wait inside a trigger at beat 6: reported once, other track's bundles keep flowing, grid kept",
		beats: 22,
		setup: {|m|
			h.ownServer(m); m.server.addr.record = true;   // own trap: the shared one records every test
			m.a = h.inst(m, \a); m.b = h.inst(m, \b); m.b.server = m.server;
			m.a.hook = {|spy, v| if(thisThread.beats == 6) { Condition(false).wait } };
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); m.b.seq(\trigger, "5 6 7 8"); nil });
		},
		check: {|m|
			var f = List.new, pt = h.pt(m, \a), bBeats;
			bBeats = (m.trap.captured ? []).select({|c| c[2].any({|msg| msg[0] == "/spy" }) })
				.collect({|c| m.clock.secs2beats(c[0]).round(1e-6) }).select({|b| (b >= 4) and: { b < 20 } });
			h.expect(f, bBeats == (4..19).collect(_.asFloat), "b bundles at beats " ++ bBeats);
			h.expect(f, m.a.vals(4, 20).collect(_[0]) == (4..19).collect(_.asFloat), "a events at " ++ m.a.vals(4, 20).collect(_[0]));
			h.expect(f, pt.triggerErrors.size == 1,
				"a trigger errors " ++ pt.triggerErrors.asCompileString);
			h.expect(f, m.server.addr.isKindOf(I8TSeqTestTrapAddr), "server.addr left as " ++ m.server.addr.class);
			f
		}
	),
	(
		name: "S18 server.sync inside a trigger at beat 6: reported once, other track's bundles keep flowing, grid kept",
		beats: 22,
		setup: {|m|
			h.ownServer(m); m.server.addr.record = true;   // own trap: the shared one records every test
			m.a = h.inst(m, \a); m.b = h.inst(m, \b); m.b.server = m.server;
			m.a.hook = {|spy, v| if(thisThread.beats == 6) { m.server.sync } };
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); m.b.seq(\trigger, "5 6 7 8"); nil });
		},
		check: {|m|
			var f = List.new, pt = h.pt(m, \a), bBeats;
			bBeats = (m.trap.captured ? []).select({|c| c[2].any({|msg| msg[0] == "/spy" }) })
				.collect({|c| m.clock.secs2beats(c[0]).round(1e-6) }).select({|b| (b >= 4) and: { b < 20 } });
			h.expect(f, bBeats == (4..19).collect(_.asFloat), "b bundles at beats " ++ bBeats);
			h.expect(f, m.a.vals(4, 20).collect(_[0]) == (4..19).collect(_.asFloat), "a events at " ++ m.a.vals(4, 20).collect(_[0]));
			h.expect(f, pt.triggerErrors.size == 1,
				"a trigger errors " ++ pt.triggerErrors.asCompileString);
			h.expect(f, m.server.addr.isKindOf(I8TSeqTestTrapAddr), "server.addr left as " ++ m.server.addr.class);
			f
		}
	),
	(
		name: "S18 server.bind { 0.5.wait } inside a trigger at beat 6: reported once, other track's bundles keep flowing, grid kept",
		beats: 22,
		setup: {|m|
			h.ownServer(m); m.server.addr.record = true;   // own trap: the shared one records every test
			m.a = h.inst(m, \a); m.b = h.inst(m, \b); m.b.server = m.server;
			m.a.hook = {|spy, v| if(thisThread.beats == 6) { m.server.bind { 0.5.wait } } };
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); m.b.seq(\trigger, "5 6 7 8"); nil });
		},
		check: {|m|
			var f = List.new, pt = h.pt(m, \a), bBeats;
			bBeats = (m.trap.captured ? []).select({|c| c[2].any({|msg| msg[0] == "/spy" }) })
				.collect({|c| m.clock.secs2beats(c[0]).round(1e-6) }).select({|b| (b >= 4) and: { b < 20 } });
			h.expect(f, bBeats == (4..19).collect(_.asFloat), "b bundles at beats " ++ bBeats);
			h.expect(f, m.a.vals(4, 20).collect(_[0]) == (4..19).collect(_.asFloat), "a events at " ++ m.a.vals(4, 20).collect(_[0]));
			h.expect(f, pt.triggerErrors.size == 1,
				"a trigger errors " ++ pt.triggerErrors.asCompileString);
			h.expect(f, m.server.addr.isKindOf(I8TSeqTestTrapAddr), "server.addr left as " ++ m.server.addr.class);
			f
		}
	)
] }
