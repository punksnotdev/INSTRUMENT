// S2: a throwing every()/when() function must not kill the beat routine.
{|h| [
	(
		name: "S2 throwing repeat/single functions keep the beat routine alive",
		beats: 20,
		setup: {|m|
			m.hits = List.new;
			m.sequencer.play;
			m.sequencer.repeatFunctions[1] = List[(function: { m.hits.add(thisThread.beats) }, offset: 0)];
			m.sequencer.repeatFunctions[8] = List[(function: { nil.foo }, offset: 0)];
			m.sequencer.singleFunctions[2] = { nil.bar };
		},
		check: {|m|
			var f = List.new;
			h.expect(f, m.hits.size >= 15, "every-1 hits = " ++ m.hits.asArray.asCompileString);
			h.expect(f, m.sequencer.beatRoutine.isPlaying, "beatRoutine not playing");
			// the every-8 function failed 3 times in 20 beats: one message recorded per failing function
			h.expect(f, m.sequencer.respondsTo(\functionErrors) and: {
				m.sequencer.functionErrors.size == 2 and: { m.sequencer.functionErrors.every({|set| set.size == 1 }) }
			}, "function errors recorded = " ++ m.sequencer.tryPerform(\functionErrors).asCompileString);
			f
		}
	)
] }
