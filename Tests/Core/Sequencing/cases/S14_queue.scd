// S14: queueDo executes and removes exactly the items of the requested action.
{|h| [
	(
		name: "S14 queue with mixed play/stop: each item runs once under its own action",
		beats: 20,
		setup: {|m|
			m.a = h.inst(m, \a); m.b = h.inst(m, \b);
			m.sequencer.play;
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 1 1 1"); m.b.seq(\trigger, "2 2 2 2"); nil });
			m.clock.schedAbs(9.5, {
				var q = m.sequencer;
				q.addToQueue(\play, (item: q.sequencerTracks[\b]));
				q.addToQueue(\stop, (item: q.sequencerTracks[\a]));
				nil
			});
		},
		check: {|m|
			var f = List.new;
			h.expect(f, m.sequencer.queue.isEmpty, "queue left = " ++ m.sequencer.queue.collect({|e| [e.action, e.item.name] }).asArray.asCompileString);
			h.expect(f, m.a.vals(12, 20).isEmpty, "a still plays after queued stop: " ++ m.a.vals(12, 20).asCompileString);
			h.expect(f, m.b.vals(13, 20).notEmpty, "b silent after queued play");
			f
		}
	)
] }
