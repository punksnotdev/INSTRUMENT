// S19 (R9): go(time) jumps at the next bar line; go(time, true) jumps now; atNextBar(func) runs func
// at the next bar line (on the bar line itself when called on one), errors in func are warned;
// go(time, true) from inside an atNextBar function (I8TMain clear/restore, L1) lands on the bar line.
// Patterns start at bar 4 (seq at 0.5): "1 2 3 4" plays "3" on beats 2 mod 4, an 8-step one plays
// step (beat - 4) mod 8.
{|h| [
	(
		name: "S19a go(6) at beat 9.5 lands on the bar line at 12, nothing changes before it",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a); m.b = h.inst(m, \b);
			m.sequencer.play;   // beat routine: counter 0 on clock beat 1
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); m.b.seq(\trigger, "1 2 3 4 5 6 7 8"); nil });
			m.clock.schedAbs(7.5, { m.sequencer.singleFunctions[6] = { m.when6 = m.when6.add(thisThread.beats) }; nil });
			m.clock.schedAbs(9.5, { m.sequencer.go(6); nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, h.sameEvents(m.a.vals(9.6, 15), [[10,3],[11,4],[12,3],[13,4],[14,1]]), "a 9.6..15 = " ++ m.a.vals(9.6, 15).asCompileString);
			h.expect(f, h.sameEvents(m.b.vals(9.6, 15), [[10,7],[11,8],[12,7],[13,8],[14,1]]), "b 9.6..15 = " ++ m.b.vals(9.6, 15).asCompileString);
			h.expect(f, m.a.log.any({|e| e[0] == 12 }), "no event exactly on beat 12 (restarted track off the bar line)");
			h.expect(f, m.when6.size == 1 and: { (m.when6[0] - 12).abs < 1e-6 }, "beat counter: function at 6 ran at " ++ m.when6.asCompileString);
			f
		}
	),
	(
		name: "S19b go(6, true) at beat 9.5 jumps at once (pre-R9 behaviour); go(\\x) is ignored",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(5.5, { m.sequencer.go(\x); m.sequencer.go(inf, true); nil });
			m.clock.schedAbs(9.5, { m.sequencer.go(6, true); nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, h.sameEvents(m.a.vals(5, 9.4), [[5,2],[6,3],[7,4],[8,1],[9,2]]), "a 5..9.4 = " ++ m.a.vals(5, 9.4).asCompileString);
			h.expect(f, h.sameEvents(m.a.vals(9.4, 12), [[9.5,3],[10.5,4],[11.5,1]]), "a 9.4..12 = " ++ m.a.vals(9.4, 12).asCompileString);
			f
		}
	),
	(
		name: "S19c go(6) called on the bar line (beat 12) lands on that bar, not the next",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(12, { m.sequencer.go(6); nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, h.sameEvents(m.a.vals(10.5, 15), [[11,4],[12,3],[13,4],[14,1]]), "a 10.5..15 = " ++ m.a.vals(10.5, 15).asCompileString);
			f
		}
	),
	(
		name: "S19d atNextBar returns at once, runs func on the next bar line; a failing func is warned and later ones still run",
		beats: 20,
		setup: {|m|
			m.clock.schedAbs(9.5, {
				m.sequencer.atNextBar({ m.ran = thisThread.beats });
				m.ranBeforeReturn = m.ran;
				nil
			});
			m.clock.schedAbs(13.5, {
				m.sequencer.atNextBar({ [1, nil.i8tSeqTestBarFunc] });
				m.sequencer.atNextBar({ m.ranAfterError = thisThread.beats });
				nil
			});
		},
		check: {|m|
			var f = List.new;
			h.expect(f, m.ranBeforeReturn.isNil, "func ran before atNextBar returned");
			h.expect(f, m.ran.notNil and: { (m.ran - 12).abs < 1e-6 }, "func ran at " ++ m.ran.asCompileString);
			h.expect(f, m.ranAfterError.notNil and: { (m.ranAfterError - 16).abs < 1e-6 }, "func after a failing one ran at " ++ m.ranAfterError.asCompileString);
			f
		}
	),
	(
		name: "S19e go(6, true) inside an atNextBar function lands on the bar line (12), not before it; a stopped track stays stopped",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a); m.b = h.inst(m, \b);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); m.b.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(9.5, {
				m.sequencer.atNextBar({ m.sequencer.go(6, true) });
				m.sequencer.sequencerTracks[\b].stop;
				nil
			});
		},
		check: {|m|
			var f = List.new;
			h.expect(f, h.sameEvents(m.a.vals(9.6, 15), [[10,3],[11,4],[12,3],[13,4],[14,1]]), "a 9.6..15 = " ++ m.a.vals(9.6, 15).asCompileString);
			h.expect(f, m.a.log.any({|e| e[0] == 12 }), "no event exactly on beat 12 (restarted track off the bar line)");
			h.expect(f, m.b.vals(9.6, 16).isEmpty, "stopped track b played after go: " ++ m.b.vals(9.6, 16).asCompileString);
			f
		}
	)
] }
