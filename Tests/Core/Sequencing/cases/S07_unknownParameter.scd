// S7: rm/clear/get/set of an unknown parameter (and set of a known one) must not throw.
// clear of an unknown parameter is silent (fx_ clears \fx on a fresh instrument); rm of a
// given key, removePatterns, get/getPatterns and setPatternParameters warn. The warnings are
// checked on a child sclang's output (sequencerHangCase.scd rmTypo / clearFresh).
{|h| [
	(
		name: "S7 rm/get/set on unknown parameters warn instead of throwing",
		setup: {|m| m.a = h.inst(m, \a); m.a.seq(\trigger, "1") },
		check: {|m|
			var f = List.new, trk = m.sequencer.sequencerTracks[\a];
			[
				["rm(\\nope)", { m.a.rm(\nope) }],
				["rm(\\nope, 0)", { m.a.rm(\nope, 0) }],
				["rm(\\fx) on a fresh instrument (what fx_ does)", { m.a.rm(\fx) }],
				["get(\\nope, 0)", { m.a.get(\nope, 0) }],
				["track.removePatterns(\\nope)", { trk.removePatterns(\nope, nil) }],
				["track.getPatterns(\\nope)", { trk.getPatterns(\nope) }],
				// (I8TInstrument overrides set, so call the track directly)
				["track.setPatternParameters(\\nope, 0, ...)", { trk.setPatternParameters(\nope, 0, [\speed, 2]) }],
				["track.setPatternParameters(\\trigger, 0, ...)", { trk.setPatternParameters(\trigger, 0, [\speed, 2]) }]
			].do {|c| try { c[1].value } {|e| f.add(c[0] ++ " threw " ++ e.errorString) } };
			f
		}
	),
	(name: "S7 rm(\\ampp, 0) and removePatterns(\\notee) warn", hang: \rmTypo,
		posts: ["rm ignored, no parameter 'ampp'", "removePatterns ignored, no parameter 'notee'"]),
	(name: "S7 rm(\\fx) (what fx_ does) on a fresh instrument posts no sequencer warning", hang: \clearFresh,
		noPosts: ["SequencerTrack", "ignored, no parameter"])
] }
