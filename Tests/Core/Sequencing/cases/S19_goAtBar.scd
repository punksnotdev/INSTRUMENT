// S19 (R9): go(time) jumps at the next bar line; go(time, true) jumps now; atNextBar(func) runs func
// at the next bar line (the following one when called within 1e-6 of a bar line), errors in func are warned;
// go(time, true) from inside an atNextBar function (I8TMain clear/restore, L1) lands on the bar line;
// setTimeSignature while a go is queued re-aims it at the next bar line of the new signature (N1).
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
		name: "S19c go(6) called on the bar line (beat 12) lands on the following bar (16), never twice on 12 (B1)",
		beats: 20,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(12, { m.sequencer.go(6); nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, h.sameEvents(m.a.vals(10.5, 18), [[11,4],[12,1],[13,2],[14,3],[15,4],[16,3],[17,4]]), "a 10.5..18 = " ++ m.a.vals(10.5, 18).asCompileString);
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
	),
	(
		name: "S19f go(6) 1e-9 after the bar line (12) lands on 16, never twice on 12 (B1)",
		beats: 20,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(12 + 1e-9, { m.sequencer.go(6); nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, h.sameEvents(m.a.vals(10.5, 18), [[11,4],[12,1],[13,2],[14,3],[15,4],[16,3],[17,4]]), "a 10.5..18 = " ++ m.a.vals(10.5, 18).asCompileString);
			f
		}
	),
	(
		name: "S19g go(6) from a triplet-timed routine (36 x (1/3).wait, beat 12 + float drift) lands on 16 (B1)",
		beats: 20,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			Routine({ 36.do { (1/3).wait }; m.tripletBeat = thisThread.beats; m.sequencer.go(6) }).play(m.clock);
		},
		check: {|m|
			var f = List.new;
			h.expect(f, m.tripletBeat.notNil and: { m.tripletBeat != 12 } and: { (m.tripletBeat - 12).abs < 1e-9 }, "routine not on drifted 12: " ++ m.tripletBeat.asStringPrec(17));
			h.expect(f, h.sameEvents(m.a.vals(10.5, 18), [[11,4],[12,1],[13,2],[14,3],[15,4],[16,3],[17,4]]), "a 10.5..18 = " ++ m.a.vals(10.5, 18).asCompileString);
			f
		}
	),
	(
		name: "S19h go(6) from track b's own downbeat at 12: both tracks jump on 16, one event per beat (B1)",
		beats: 20,
		setup: {|m|
			m.a = h.inst(m, \a); m.b = h.inst(m, \b);
			m.b.hook = {|spy, v| if((v == "1") and: { (thisThread.beats - 12).abs < 1e-6 } and: { m.did.isNil }) { m.did = true; m.sequencer.go(6) } };
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); m.b.seq(\trigger, "1 2 3 4"); nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, h.sameEvents(m.a.vals(10.5, 18), [[11,4],[12,1],[13,2],[14,3],[15,4],[16,3],[17,4]]), "a 10.5..18 = " ++ m.a.vals(10.5, 18).asCompileString);
			h.expect(f, h.sameEvents(m.b.vals(10.5, 18), [[11,4],[12,1],[13,2],[14,3],[15,4],[16,3],[17,4]]), "b 10.5..18 = " ++ m.b.vals(10.5, 18).asCompileString);
			f
		}
	),
	(
		name: "S19k go(6) from a beat-counter function (when, counter 8 = beat 12) lands on 16, never twice on 12 (B1)",
		beats: 20,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(3.9, { m.sequencer.play; nil });   // beat routine starts on 4: counter 0 at beat 4
			// once: go(6) sets the beat counter to 6, so counter 8 comes round again 2 beats after the jump
			m.sequencer.singleFunctions[8] = { if( m.goAt.isNil ) { m.goAt = thisThread.beats; m.sequencer.go(6) } };
		},
		check: {|m|
			var f = List.new;
			h.expect(f, m.goAt.notNil and: { (m.goAt - 12).abs < 1e-6 }, "function not run on 12: " ++ m.goAt);
			h.expect(f, h.sameEvents(m.a.vals(10.5, 18), [[11,4],[12,1],[13,2],[14,3],[15,4],[16,3],[17,4]]), "a 10.5..18 = " ++ m.a.vals(10.5, 18).asCompileString);
			f
		}
	),
	(
		name: "S19l go(6) from a function scheduled on 12 after the track woke on 12 lands on 16, never twice on 12 (B1)",
		beats: 20,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(11.5, { m.clock.schedAbs(12, { m.sequencer.go(6); nil }); nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, h.sameEvents(m.a.vals(10.5, 18), [[11,4],[12,1],[13,2],[14,3],[15,4],[16,3],[17,4]]), "a 10.5..18 = " ++ m.a.vals(10.5, 18).asCompileString);
			f
		}
	),
	(
		name: "S19m go(6) queued at 9.5, setTimeSignature(5) at 10.5: tracks keep playing to the new bar line (15) and jump there, no silent gap (N1)",
		beats: 22,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(9.5, { m.sequencer.go(6); nil });
			m.clock.schedAbs(10.5, { m.sequencer.setTimeSignature(5); nil });
		},
		check: {|m|
			var f = List.new, v = m.a.vals(10.5, 17);
			h.expect(f, (11..16).every({|b| v.count({|e| (e[0] - b).abs < 1e-6 }) == 1 }), "not one event per beat 11..16: " ++ v.asCompileString);
			h.expect(f, h.sameEvents(v.select({|e| e[0] < 15.5 }), [[11,4],[12,1],[13,2],[14,3],[15,3]]), "a 10.5..15.5 = " ++ v.asCompileString);
			f
		}
	),
	(
		name: "S19n go(5) queued at 9.5 (for 12), setTimeSignature(5) at 9.7: lands on the new bar line 10 (step 1 there, the pattern alone plays step 2), not 12 or 15 (N1)",
		beats: 20,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(9.5, { m.sequencer.go(5); nil });
			m.clock.schedAbs(9.7, { m.sequencer.setTimeSignature(5); nil });
		},
		check: {|m|
			var f = List.new, v = m.a.vals(8.5, 15);
			h.expect(f, (9..14).every({|b| v.count({|e| (e[0] - b).abs < 1e-6 }) == 1 }), "not one event per beat 9..14: " ++ v.asCompileString);
			h.expect(f, h.sameEvents(v.select({|e| e[0] < 11.5 }), [[9,2],[10,2],[11,3]]), "a 8.5..11.5 = " ++ v.asCompileString);
			f
		}
	),
	(
		name: "S19o 200 alternating setTimeSignature(8/4) in one bar with a go queued: the go still lands on 12, the clock queue does not fill (review LOW 1)",
		beats: 32,
		setup: {|m|
			m.a = h.inst(m, \a); m.b = h.inst(m, \b);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); m.b.seq(\trigger, "5 6 7 8"); nil });
			m.clock.schedAbs(9.5, {
				m.slots0 = m.clock.queue.select(_.notNil).size;
				m.sequencer.go(6); 200.do {|i| m.sequencer.setTimeSignature(if(i.even, 8, 4)) }; m.sequencer.setTimeSignature(4);
				m.slots = m.clock.queue.select(_.notNil).size; nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, (m.slots - m.slots0) < 12, "clock queue grew by % slots (from %)".format(m.slots - m.slots0, m.slots0));
			h.expect(f, h.sameEvents(m.a.vals(11.5, 14), [[12,3],[13,4]]), "a 11.5..14 = " ++ m.a.vals(11.5, 14).asCompileString);
			h.expect(f, m.a.vals(20, 31).size == 11 and: { m.b.vals(20, 31).size == 11 }, "a/b alive 20..31: % / %".format(m.a.vals(20, 31).size, m.b.vals(20, 31).size));
			f
		}
	),
	(
		name: "S19p atNextBar({ setTimeSignature(5); go(6) }) for bar 12: the go aims at 15 (12 is no longer a bar line), no silent gap (review LOW 2)",
		beats: 22,
		setup: {|m|
			m.a = h.inst(m, \a); m.n = List.new;
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(9.5, {
				m.sequencer.atNextBar({ m.sequencer.setTimeSignature(5); m.sequencer.go(6); m.sequencer.atNextBar({ m.n.add(thisThread.beats) }) });
				nil });
		},
		check: {|m|
			var f = List.new, v = m.a.vals(10.5, 19);
			h.expect(f, m.n.size == 1 and: { (m.n[0] - 15).abs < 1e-6 }, "nested atNextBar ran at " ++ m.n.asArray.asCompileString);
			h.expect(f, (11..18).every({|b| v.count({|e| (e[0] - b).abs < 1e-6 }) == 1 }), "not one event per beat 11..18: " ++ v.asCompileString);
			h.expect(f, h.sameEvents(v.select({|e| e[0] < 15.5 }), [[11,4],[12,1],[13,2],[14,3],[15,3]]), "a 10.5..15.5 = " ++ v.asCompileString);
			f
		}
	),
	(
		name: "S19q setTimeSignature(4) (unchanged) at 12-5e-7 leaves a queued go on 12 (review LOW 3)",
		beats: 20,
		setup: {|m|
			m.a = h.inst(m, \a); m.n = List.new;
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(9.5, { m.sequencer.go(6); m.sequencer.atNextBar({ m.n.add(thisThread.beats) }); nil });
			m.clock.schedAbs(12 - 5e-7, { m.sequencer.setTimeSignature(4); nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, m.n.size == 1 and: { (m.n[0] - 12).abs < 1e-6 }, "atNextBar ran at " ++ m.n.asArray.asCompileString);
			h.expect(f, h.sameEvents(m.a.vals(10.5, 15), [[11,4],[12,3],[13,4],[14,1]]), "a 10.5..15 = " ++ m.a.vals(10.5, 15).asCompileString);
			f
		}
	),
	(
		name: "S19j go(6) (default, not now) inside an atNextBar function lands on that same bar (12)",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(9.5, { m.sequencer.atNextBar({ m.sequencer.go(6) }); nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, h.sameEvents(m.a.vals(9.6, 15), [[10,3],[11,4],[12,3],[13,4],[14,1]]), "a 9.6..15 = " ++ m.a.vals(9.6, 15).asCompileString);
			h.expect(f, m.a.log.any({|e| e[0] == 12 }), "no event exactly on beat 12");
			f
		}
	)
] }
