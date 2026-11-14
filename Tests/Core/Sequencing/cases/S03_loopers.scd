// S3: processLoopers must see looper objects and layer keys, survive a throwing looper,
// and start/stopLooper on a looper that never recorded must not throw.
{|h| [
	(
		name: "S3 loopers fire on the bar; a throwing looper does not kill the bar routine",
		beats: 20,
		setup: {|m|
			m.lp = I8TSeqTestLooperSpy.new; m.lp2 = I8TSeqTestLooperSpy.new; m.lp3 = I8TSeqTestLooperSpy.new;
			m.sequencer.play;
			m.clock.schedAbs(1, { m.sequencer.recLooper(m.lp2, 0); m.sequencer.recLooper(m.lp3, 1); nil });
			m.clock.schedAbs(5, { m.lp.throwOnRec = true; m.sequencer.recLooper(m.lp, 0); nil });
			m.clock.schedAbs(9, { m.sequencer.startLooper(m.lp2, 0); nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, m.lp2.log == [[\rec, 4.0, 0], [\start, 12.0, 0]], "lp2 log = " ++ m.lp2.log.asCompileString);
			h.expect(f, m.lp3.log == [[\rec, 4.0, 1]], "lp3 (layer 1) log = " ++ m.lp3.log.asCompileString);
			h.expect(f, m.lp.log == [[\rec, 8.0, 0]], "throwing lp log = " ++ m.lp.log.asCompileString);
			h.expect(f, m.sequencer.barRoutine.isPlaying, "barRoutine not playing");
			f
		}
	),
	(
		name: "S3 start/stopLooper on a looper that never recorded does not throw",
		check: {|m|
			var f = List.new;
			[\startLooper, \stopLooper].do {|sel|
				try { m.sequencer.perform(sel, I8TSeqTestLooperSpy.new, 0) } {|e| f.add(sel ++ " threw " ++ e.errorString) };
			};
			f
		}
	)
] }
