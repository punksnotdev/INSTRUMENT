// S18: code inside every()/when() functions and triggers can stop, restart or move the
// sequencer: that must work as on main (the call runs on the caller's routine, and a
// play routine that was replaced or stopped from inside its own trigger ends there).
{|h| [
	(
		name: "S18 sequencer.stop inside every(1) at beat 6, play at 9.5: one call per beat, none while stopped",
		beats: 22,
		setup: {|m|
			m.perBeat = Dictionary.new;
			m.sequencer.play;
			m.sequencer.repeatFunctions[1] = List[(function: {
				var k = thisThread.beats;
				m.perBeat[k] = (m.perBeat[k] ? 0) + 1;
				if(k == 6) { m.sequencer.stop };
			}, offset: 0)];
			m.clock.schedAbs(9.5, { m.sequencer.play; nil });
		},
		check: {|m|
			var f = List.new, got = (0..19).collect({|k| m.perBeat[k.asFloat] ? 0 });
			h.expect(f, got == ((1 ! 7) ++ (0 ! 3) ++ (1 ! 10)), "every(1) calls per beat 0..19 = " ++ got);
			f
		}
	)
] }
