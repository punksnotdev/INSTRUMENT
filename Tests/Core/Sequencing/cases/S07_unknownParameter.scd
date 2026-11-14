// S7: rm/clear/get/set of an unknown parameter (and set of a known one) must not throw.
{|h| [
	(
		name: "S7 rm/get/set on unknown parameters warn instead of throwing",
		setup: {|m| m.a = h.inst(m, \a); m.a.seq(\trigger, "1") },
		check: {|m|
			var f = List.new, trk = m.sequencer.sequencerTracks[\a];
			[
				["rm(\\nope)", { m.a.rm(\nope) }],
				["rm(\\nope, 0)", { m.a.rm(\nope, 0) }],
				["get(\\nope, 0)", { m.a.get(\nope, 0) }],
				["track.removePatterns(\\nope)", { trk.removePatterns(\nope, nil) }],
				["track.getPatterns(\\nope)", { trk.getPatterns(\nope) }],
				// (I8TInstrument overrides set, so call the track directly)
				["track.setPatternParameters(\\nope, 0, ...)", { trk.setPatternParameters(\nope, 0, [\speed, 2]) }],
				["track.setPatternParameters(\\trigger, 0, ...)", { trk.setPatternParameters(\trigger, 0, [\speed, 2]) }]
			].do {|c| try { c[1].value } {|e| f.add(c[0] ++ " threw " ++ e.errorString) } };
			f
		}
	)
] }
