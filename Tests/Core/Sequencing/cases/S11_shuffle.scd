// S11: shuffle above ~0.5 on 16ths must not carry events past the next one (no drift, no drops);
// plain off-beat 8ths keep their position.
{|h| [
	(
		name: "S11 shuffle(0.8) on \"1:0.5 2:0.25 3:0.25\": no drift over 50 cycles",
		beats: 56,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1:0.5 2:0.25 3:0.25"); m.sequencer.sequencerTracks[\a].shuffle(0.8); nil });
		},
		check: {|m|
			var f = List.new, ones = m.a.vals(4, 54).select({|e| e[1] == "1" }).collect(_[0]);
			h.expect(f, ones.size == 50, "cycle starts in 4..54 = " ++ ones.size);
			h.expect(f, ones.every({|t, i| (t - (4 + i)).abs < 1e-6 }), "cycle starts drift: last = " ++ ones.last);
			h.expect(f, m.a.vals(4, 54).size == 150, "events in 4..54 = " ++ m.a.vals(4, 54).size);
			h.expect(f, h.sameEvents(m.a.vals(4, 5), [[4,1],[4.9,2],[4.95,3]]), "first cycle = " ++ m.a.vals(4, 5).asCompileString);
			f
		}
	),
	(
		name: "S11 shuffle(0.8) on a 2-beat 16th/8th pattern keeps all 5 events",
		beats: 12,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1:0.5 2:0.25 3:0.25 4:0.5 5:0.5"); m.sequencer.sequencerTracks[\a].shuffle(0.8); nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, h.sameEvents(m.a.vals(4, 8), [[4,1],[4.9,2],[4.95,3],[5,4],[5.9,5],[6,1],[6.9,2],[6.95,3],[7,4],[7.9,5]]),
				"events 4..8 = " ++ m.a.vals(4, 8).asCompileString);
			f
		}
	),
	(
		name: "S11 shuffle(0.8) on plain 8ths: off-beat lands at +0.4 as before",
		beats: 12,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1:0.5 2:0.5"); m.sequencer.sequencerTracks[\a].shuffle(0.8); nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, h.sameEvents(m.a.vals(4, 7), [[4,1],[4.9,2],[5,1],[5.9,2],[6,1],[6.9,2]]),
				"events 4..7 = " ++ m.a.vals(4, 7).asCompileString);
			f
		}
	),
	(
		// E1 review LOW1: step 7 (position 1.5) shuffles to 1.9, past the 1.75 cycle; clamped to the cycle
		// end it plays with the next downbeat, which stays on time (unclamped, the downbeat came 0.15 late)
		name: "S11 shuffle(0.8) on 7 steps of 0.25 (cycle 1.75): every downbeat on time, step 7 not after it",
		beats: 20,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1:0.25 2:0.25 3:0.25 4:0.25 5:0.25 6:0.25 7:0.25"); m.sequencer.sequencerTracks[\a].shuffle(0.8); nil });
		},
		check: {|m|
			var f = List.new, ones = m.a.vals(4, 18).select({|e| e[1] == "1" }).collect(_[0]);
			var sevens = m.a.vals(4, 18).select({|e| e[1] == "7" }).collect(_[0]);
			h.expect(f, ones.size == 8, "downbeats in 4..18 = " ++ ones.size);
			h.expect(f, ones.every({|t, i| (t - (4 + (i * 1.75))).abs < 1e-6 }), "downbeats = " ++ ones.asCompileString);
			h.expect(f, sevens.every({|t, i| (t - (4 + ((i + 1) * 1.75))).abs < 1e-6 }), "step 7 = " ++ sevens.asCompileString);
			h.expect(f, h.sameEvents(m.a.vals(4, 5.7), [[4,1],[4.25,2],[4.9,3],[4.95,4],[5,5],[5.25,6]]), "first cycle = " ++ m.a.vals(4, 5.7).asCompileString);
			f
		}
	)
] }
