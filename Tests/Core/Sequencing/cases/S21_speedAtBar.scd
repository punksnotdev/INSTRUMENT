// S21 (R16): a track speed / clock_ change while playing applies on the next bar line, from step 0;
// before it the track keeps its old speed and position. A stopped track takes it at once.
// Patterns start at bar 4 (seq at 0.5): "1 2 3 4" plays step (beat mod 4) at speed 1.
{|h| [
	(
		name: "S21a clock_(2) at beat 9.5: unchanged until 12, then speed 2 from step 0 on 12",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(9.5, { m.a.clock_(2); m.speedNow = h.pt(m, \a).speed; m.speedAsked = h.pt(m, \a).pendingSpeed; nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, m.speedNow == 1, "speed right after clock_(2) (current, R31c): " ++ m.speedNow);
			h.expect(f, m.speedAsked == 2, "pendingSpeed right after clock_(2): " ++ m.speedAsked);
			h.expect(f, h.sameEvents(m.a.vals(9.6, 14.1), [[10,3],[11,4],[12,1],[12.5,2],[13,3],[13.5,4],[14,1]]), "a 9.6..14.1 = " ++ m.a.vals(9.6, 14.1).asCompileString);
			f
		}
	),
	(
		name: "S21b two clock_ changes in one bar (2 at 9.5, 0.5 at 10.5): the last applies on 12",
		beats: 20,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(9.5, { m.a.clock_(2); nil });
			m.clock.schedAbs(10.5, { m.a.clock_(0.5); nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, h.sameEvents(m.a.vals(9.6, 18.1), [[10,3],[11,4],[12,1],[14,2],[16,3],[18,4]]), "a 9.6..18.1 = " ++ m.a.vals(9.6, 18.1).asCompileString);
			f
		}
	),
	(
		name: "S21c relative speed changes in one bar compose through pendingSpeed (x2 twice = 4 on 12), speed reads the current value until then (R31c); a stopped track takes a speed at once",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a); m.b = h.inst(m, \b);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); m.b.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(2.5, { m.sequencer.sequencerTracks[\b].stop; nil });
			m.clock.schedAbs(9.5, {
				var p = h.pt(m, \a);
				p.speed = p.pendingSpeed * 2; p.speed = p.pendingSpeed * 2;
				m.aSpeedBefore = p.speed; m.aPending = p.pendingSpeed;
				h.pt(m, \b).speed = 2;
				m.bSpeed = h.pt(m, \b).speed; m.bPending = h.pt(m, \b).pendingSpeed;
				nil
			});
			m.clock.schedAbs(13.5, { m.sequencer.sequencerTracks[\b].play; nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, h.sameEvents(m.a.vals(9.6, 13.1), [[10,3],[11,4],[12,1],[12.25,2],[12.5,3],[12.75,4],[13,1]]), "a 9.6..13.1 = " ++ m.a.vals(9.6, 13.1).asCompileString);
			h.expect(f, m.aSpeedBefore == 1, "a speed before the bar (current): " ++ m.aSpeedBefore);
			h.expect(f, m.aPending == 4, "a pendingSpeed before the bar: " ++ m.aPending);
			h.expect(f, h.pt(m, \a).speed == 4 and: { h.pt(m, \a).pendingSpeed == 4 }, "a speed / pendingSpeed after the bar: % / %".format(h.pt(m, \a).speed, h.pt(m, \a).pendingSpeed));
			h.expect(f, m.bSpeed == 2 and: { m.bPending == 2 }, "stopped b speed / pendingSpeed: % / %".format(m.bSpeed, m.bPending));
			h.expect(f, h.sameEvents(m.b.vals(2.6, 17.1), [[16,1],[16.5,2],[17,3]]), "b 2.6..17.1 = " ++ m.b.vals(2.6, 17.1).asCompileString);
			f
		}
	)
] }
