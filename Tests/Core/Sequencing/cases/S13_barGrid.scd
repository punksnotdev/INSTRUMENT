// S13: after a time-signature change the bar routine and the tracks agree on the bar grid
// (multiples of N beats from beat 0).
{|h| [
	(
		name: "S13 after 4 -> 3 at beat 5, bar routine and track swap both land on beat 12",
		beats: 20,
		setup: {|m|
			m.a = h.inst(m, \a); m.lp = I8TSeqTestLooperSpy.new;
			m.sequencer.play;
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 1 1 1"); nil });
			m.clock.schedAbs(5, { m.sequencer.setTimeSignature(3, 1/4); nil });
			m.clock.schedAbs(9.5, { m.a.seq(\trigger, "7 7 7"); m.sequencer.recLooper(m.lp, 0); nil });
		},
		check: {|m|
			var f = List.new, first7 = m.a.vals(0, 20).detect({|e| e[1] == "7" });
			h.expect(f, m.lp.log == [[\rec, 12.0, 0]], "bar routine fired (looper rec) at " ++ m.lp.log.asCompileString);
			h.expect(f, first7.notNil and: { first7[0] == 12 }, "track swapped at " ++ first7.asCompileString);
			f
		}
	)
] }
