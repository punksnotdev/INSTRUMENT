// S1: an error inside instrument.trigger must not kill the parameter track's routine,
// is warned once per distinct message, and a re-seq revives a routine that died anyway.
{|h| [
	(
		name: "S1 throwing trigger keeps the track playing; warned once; re-seq swaps on the bar",
		beats: 20,
		setup: {|m|
			m.a = h.inst(m, \a); m.a.throwOn = "2";
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(9.5, { m.a.throwOn = nil; m.a.seq(\trigger, "5 6 7 8"); nil });
		},
		check: {|m|
			var f = List.new, pt = h.pt(m, \a);
			h.expect(f, h.sameEvents(m.a.vals(4, 16), [[4,1],[5,2],[6,3],[7,4],[8,1],[9,2],[10,3],[11,4],[12,5],[13,6],[14,7],[15,8]]),
				"events 4..16 = " ++ m.a.vals(4, 16).asCompileString);
			// (checked separately so the event assertion above fails on its own without the fix)
			h.expect(f, pt.respondsTo(\triggerErrors) and: { pt.triggerErrors.size == 1 },
				"distinct trigger errors recorded = " ++ pt.tryPerform(\triggerErrors).asCompileString);
			f
		}
	),
	(
		name: "S1 seq restarts a track whose routine is dead (state 6)",
		beats: 20,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 1 1 1"); nil });
			m.clock.schedAbs(6.5, { h.pt(m, \a).instVarAt(\routine).stop; nil });
			m.clock.schedAbs(9.5, { m.a.seq(\trigger, "5 5 5 5"); nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, h.sameEvents(m.a.vals(12, 16), [[12,5],[13,5],[14,5],[15,5]]),
				"events 12..16 = " ++ m.a.vals(12, 16).asCompileString);
			f
		}
	)
] }
