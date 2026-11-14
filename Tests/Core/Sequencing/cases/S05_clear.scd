// S5: rm/clear with several patterns must silence the track at the next bar; a later seq revives it.
{|h| [
	(
		name: "S5 rm(\\trigger) with 3 patterns goes quiet on the next bar; later seq revives",
		beats: 30,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.at(0).seq(\trigger, "1"); m.a.at(1).seq(\trigger, "2"); m.a.at(2).seq(\trigger, "3"); nil });
			m.clock.schedAbs(9.5, { m.a.rm(\trigger); nil });
			m.clock.schedAbs(21.5, { m.a.at(0).seq(\trigger, "4"); nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, m.a.vals(12, 24).isEmpty, "events 12..24 after rm = " ++ m.a.vals(12, 24).asCompileString);
			h.expect(f, h.sameEvents(m.a.vals(24, 28), [[24,4],[25,4],[26,4],[27,4]]), "events 24..28 = " ++ m.a.vals(24, 28).asCompileString);
			f
		}
	)
] }
