// S6: go(t) with t >= cycle length starts from t mod cycle.
{|h| [
	(
		name: "S6 go(6) on a 4-beat pattern starts at step 2",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a); m.b = h.inst(m, \b);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); m.b.seq(\trigger, "1 2 3 4 5 6 7 8"); nil });
			m.clock.schedAbs(10, { m.sequencer.go(6, true); nil });   // immediate (R9: go alone waits for the bar)
		},
		check: {|m|
			var f = List.new;
			h.expect(f, h.sameEvents(m.a.vals(10, 14), [[10,3],[11,4],[12,1],[13,2]]), "a 10..14 = " ++ m.a.vals(10, 14).asCompileString);
			h.expect(f, h.sameEvents(m.b.vals(10, 14), [[10,7],[11,8],[12,1],[13,2]]), "b 10..14 = " ++ m.b.vals(10, 14).asCompileString);
			f
		}
	)
] }
