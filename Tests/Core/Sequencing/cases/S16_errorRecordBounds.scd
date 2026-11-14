// Error records stay bounded over a long set: functionErrors drops functions that are no longer
// scheduled, and at most 16 distinct messages are stored per function and per parameter track.
{|h| [
	(
		name: "S16 replacing a failing every() 50 times keeps one functionErrors entry",
		beats: 56,
		setup: {|m|
			m.sequencer.play;
			50.do {|n|
				m.clock.schedAbs(n + 0.5, {
					m.sequencer.repeatFunctions[1] = List[(function: { Error("broken " ++ n).throw }, offset: 0)];
					nil
				});
			};
		},
		check: {|m|
			var f = List.new, fe = m.sequencer.functionErrors;
			h.expect(f, fe.notNil and: { fe.size == 1 }, "functionErrors entries = " ++ fe.size);
			f
		}
	),
	(
		name: "S16 a function failing with 40 distinct messages stores at most 16",
		beats: 44,
		setup: {|m|
			m.sequencer.play;
			m.sequencer.repeatFunctions[1] = List[(function: { Error("broken at " ++ thisThread.beats).throw }, offset: 0)];
		},
		check: {|m|
			var f = List.new, fe = m.sequencer.functionErrors;
			h.expect(f, fe.notNil and: { fe.size == 1 } and: { fe.values.first.size == 16 },
				"stored messages = " ++ fe.collect(_.size).asCompileString);
			f
		}
	),
	(
		name: "S16 a track failing with 20 distinct messages stores at most 16",
		beats: 28,
		setup: {|m|
			m.a = h.inst(m, \a); m.a.throwAll = true;
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, (1..20).join(" ")); nil });
		},
		check: {|m|
			var f = List.new, pt = h.pt(m, \a);
			h.expect(f, m.a.vals(4, 24).size == 20, "events 4..24 = " ++ m.a.vals(4, 24).size);
			h.expect(f, pt.triggerErrors.size == 16, "stored messages = " ++ pt.triggerErrors.size);
			f
		}
	)
] }
