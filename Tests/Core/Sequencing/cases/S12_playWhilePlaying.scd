// S12: play with no position on a track that is already playing keeps it sounding until the
// next bar line and restarts it from step 0 exactly on that bar (back on the bar grid).
{|h| [
	(
		name: "S12 play() on a playing track: no gap before the bar, step 0 on the bar",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(9.5, { m.a.play; nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, h.sameEvents(m.a.vals(8, 14), [[8,1],[9,2],[10,3],[11,4],[12,1],[13,2]]), "events 8..14 = " ++ m.a.vals(8, 14).asCompileString);
			f
		}
	),
	(
		name: "S12 play() on a track put off-grid by a mid-bar go(0) re-syncs it on the next bar",
		beats: 20,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(9.5, { m.a.go(0, true); nil }); // immediate (R9: go(0) waits for the bar): now on the half beat: 9.5 10.5 ...
			m.clock.schedAbs(14, { m.a.play; nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, h.sameEvents(m.a.vals(9, 14), [[9,2],[9.5,1],[10.5,2],[11.5,3],[12.5,4],[13.5,1]]), "events 9..14 (off-grid after go) = " ++ m.a.vals(9, 14).asCompileString);
			h.expect(f, h.sameEvents(m.a.vals(14, 18), [[14.5,2],[15.5,3],[16,1],[17,2]]), "events 14..18 = " ++ m.a.vals(14, 18).asCompileString);
			f
		}
	)
] }
