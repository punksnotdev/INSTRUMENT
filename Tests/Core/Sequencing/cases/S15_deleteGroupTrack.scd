// S15: create/deleteTrack use the key the track is stored under, also for Sequenceables
// that are not I8TInstrument (InstrumentGroup).
{|h| [
	(
		name: "S15 deleteTrack(group) stops and removes the group's track",
		check: {|m|
			var f = List.new, g = InstrumentGroup.new, trk;
			g.name = \g;
			g.setupSequencer(m.sequencer);
			trk = m.sequencer.sequencerTracks[\g];
			h.expect(f, trk.notNil, "no track stored under \\g");
			h.expect(f, trk.notNil and: { trk.playing == true }, "new group track not played");
			m.sequencer.deleteTrack(g);
			h.expect(f, m.sequencer.sequencerTracks[\g].isNil, "track \\g not removed");
			h.expect(f, trk.notNil and: { trk.playing == false }, "track \\g not stopped");
			f
		}
	)
] }
