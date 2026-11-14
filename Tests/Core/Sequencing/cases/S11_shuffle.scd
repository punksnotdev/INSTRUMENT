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
	)
] }
