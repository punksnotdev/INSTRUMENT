// S8: setTimeSignature rejects beats <= 0 or non-numbers.
{|h| [
	(
		name: "S8 setTimeSignature rejects 0, negative and non-number beats",
		check: {|m|
			var f = List.new, s = m.sequencer;
			[0, -1, \x, nil, 0/0].do {|b|
				try { s.setTimeSignature(b, 1/4) } {|e| f.add("setTimeSignature(%) threw %".format(b, e.errorString)) };
				h.expect(f, s.timeSignature.beats == 4, "after setTimeSignature(%) beats = %".format(b, s.timeSignature.beats));
				s.setTimeSignature(4, 1/4);
			};
			s.setTimeSignature(3, 1/4);
			h.expect(f, s.timeSignature.beats == 3, "setTimeSignature(3) not applied");
			f
		}
	)
] }
