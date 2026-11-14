// S9: the obsolete server-latency test (5ec7ff4 stopped setting latency) is gone.
{|h| [
	(
		name: "S9 TestI8TSequencer has no test_serverLatency_isSet",
		check: {|m|
			var f = List.new;
			h.expect(f, TestI8TSequencer.findMethod(\test_serverLatency_isSet).isNil, "test_serverLatency_isSet still defined");
			f
		}
	)
] }
