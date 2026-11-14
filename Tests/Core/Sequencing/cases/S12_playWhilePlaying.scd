// S12: play with no position on a track that is already playing leaves it running.
{|h| [
	(
		name: "S12 play() on a playing track does not silence or restart it",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(9.5, { m.a.play; nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, h.sameEvents(m.a.vals(8, 13), [[8,1],[9,2],[10,3],[11,4],[12,1]]), "events 8..13 = " ++ m.a.vals(8, 13).asCompileString);
			f
		}
	)
] }
