// S20 (R10 pt 2): sequencer.panic (what Cmd-. calls) stops every track and the beat/bar routines and
// never restarts on its own; instruments, tracks and patterns survive; resume restarts them from
// step 0 on the next bar line; an atNextBar function (a queued go) from before the panic is cancelled;
// a pattern added while panicked waits for resume.
// R31a: sequencer.stop cancels queued atNextBar functions too.
// Patterns start at bar 4 (seq at 0.5): "1 2 3 4" plays step (beat mod 4).
{|h| [
	(
		name: "S20a panic at 9.5 silences tracks and every() until resume at 13.5; resume plays the same instance from step 0 on 16",
		beats: 20,
		setup: {|m|
			m.a = h.inst(m, \a); m.b = h.inst(m, \b);
			m.hits = List.new;
			m.sequencer.play;
			m.sequencer.repeatFunctions[1] = List[(function: { m.hits.add(thisThread.beats) }, offset: 0)];
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); m.b.seq(\trigger, "5 6 7 8"); nil });
			m.clock.schedAbs(9.5, {
				m.trackBefore = m.sequencer.sequencerTracks[\a];
				m.ptBefore = h.pt(m, \a);
				m.sequencer.panic;
				m.panickedAfter = m.sequencer.isPanicked;
				nil
			});
			m.clock.schedAbs(13.5, { m.sequencer.resume; m.panickedResumed = m.sequencer.isPanicked; nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, m.panickedAfter == true, "isPanicked after panic: " ++ m.panickedAfter);
			h.expect(f, m.panickedResumed == false, "isPanicked after resume: " ++ m.panickedResumed);
			h.expect(f, h.sameEvents(m.a.vals(9.6, 18), [[16,1],[17,2]]), "a 9.6..18 = " ++ m.a.vals(9.6, 18).asCompileString);
			h.expect(f, h.sameEvents(m.b.vals(9.6, 18), [[16,5],[17,6]]), "b 9.6..18 = " ++ m.b.vals(9.6, 18).asCompileString);
			h.expect(f, m.sequencer.sequencerTracks[\a] === m.trackBefore and: { h.pt(m, \a) === m.ptBefore }
				and: { m.trackBefore.instrument === m.a }, "track / parameter track / instrument re-created");
			h.expect(f, m.hits.select({|b| b > 9.6 and: { b < 13.9 } }).isEmpty, "every(1) ran while panicked: " ++ m.hits.asArray.asCompileString);
			h.expect(f, m.hits.any({|b| b > 13.9 }), "every(1) not resumed: " ++ m.hits.asArray.asCompileString);
			f
		}
	),
	(
		name: "S20b a go queued before panic never fires; a go queued after resume does",
		beats: 20,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(9.5, { m.sequencer.go(6); nil });
			m.clock.schedAbs(10.5, { m.sequencer.panic; nil });
			m.clock.schedAbs(11, { m.sequencer.resume; nil });
			m.clock.schedAbs(13.5, { m.sequencer.go(2); nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, h.sameEvents(m.a.vals(10.6, 18), [[12,1],[13,2],[14,3],[15,4],[16,3],[17,4]]), "a 10.6..18 = " ++ m.a.vals(10.6, 18).asCompileString);
			f
		}
	),
	(
		name: "S20e stop cancels a go (and any atNextBar function) queued before it: a pattern seq'd again after stop starts from step 0 on 12, not step 6 (R31a)",
		beats: 20,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(9.5, { m.sequencer.go(6); m.sequencer.atNextBar({ m.fired = thisThread.beats }); nil });
			m.clock.schedAbs(10.5, { m.sequencer.stop; nil });
			m.clock.schedAbs(11, { m.a.seq(\trigger, "1 2 3 4"); nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, m.fired.isNil, "atNextBar function queued before stop ran at " ++ m.fired);
			h.expect(f, h.sameEvents(m.a.vals(10.6, 16), [[12,1],[13,2],[14,3],[15,4]]), "a 10.6..16 = " ++ m.a.vals(10.6, 16).asCompileString);
			f
		}
	),
	(
		name: "S20c a pattern added while panicked waits for resume; a track stopped before panic stays stopped",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a); m.b = h.inst(m, \b); m.c = h.inst(m, \c);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); m.c.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(2.5, { m.sequencer.sequencerTracks[\c].stop; nil });
			m.clock.schedAbs(5.5, { m.sequencer.panic; nil });
			m.clock.schedAbs(6.5, { m.b.seq(\trigger, "5 6 7 8"); nil });
			m.clock.schedAbs(9.5, { m.sequencer.resume; nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, m.a.vals(5.6, 12).isEmpty and: { m.b.vals(0, 12).isEmpty }, "sound while panicked: a " ++ m.a.vals(5.6, 12).asCompileString ++ " b " ++ m.b.vals(0, 12).asCompileString);
			h.expect(f, h.sameEvents(m.a.vals(12, 14), [[12,1],[13,2]]), "a 12..14 = " ++ m.a.vals(12, 14).asCompileString);
			h.expect(f, h.sameEvents(m.b.vals(12, 14), [[12,5],[13,6]]), "b 12..14 = " ++ m.b.vals(12, 14).asCompileString);
			h.expect(f, m.c.vals(2.6, 16).isEmpty, "stopped track c played: " ++ m.c.vals(2.6, 16).asCompileString);
			f
		}
	),
	(
		name: "S20d Cmd-. clears the clock queue (TempoClock.cmdPeriod: clear(false)) then panic: resume still plays",
		beats: 20,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(9.5, {
				m.clock.clear(false);   // drops the play routines, left suspended
				m.sequencer.panic;
				m.clock.schedAbs(13.5, { m.sequencer.resume; nil });
				nil
			});
		},
		check: {|m|
			var f = List.new;
			h.expect(f, h.sameEvents(m.a.vals(9.6, 18), [[16,1],[17,2]]), "a 9.6..18 = " ++ m.a.vals(9.6, 18).asCompileString);
			f
		}
	)
] }
