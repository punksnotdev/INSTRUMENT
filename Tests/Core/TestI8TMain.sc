TestI8TMain : I8TUnitTest
{

	test_afterInit_hasServer {
		this.assert(main.server.isKindOf(Server));
	}

	test_afterInit_isBooted {
		this.assert(main.isBooted==true);
	}

	test_afterInit_hasMixer {
		this.assert(main.mixer.isKindOf(I8TMixer));
	}

	test_namedClearRestore_doesNotRestartStoppedTrack {
		var track;

		main.key0 = "test";
		main.key0.seq("1");
		main.key0.stop;

		track = main.sequencer.sequencerTracks[main.key0.name];

		main.clear("slotA");
		main.restore("slotA");

		this.assert(track.playing == false);
	}

	test_unnamedClearRestore_doesNotRestartStoppedTrack {
		var track;

		main.key0 = "test";
		main.key0.seq("1");
		main.key0.stop;

		track = main.sequencer.sequencerTracks[main.key0.name];

		main.clear;
		main.restore;

		this.assert(track.playing == false);
	}


	// ------------------------------------------------------------ T1: tempo (R41/R48/R49/R55, L12)
	// Each T1 test builds its own main (I8THeadless.makeMain) so the shared main's tempo is untouched.

	tempoMain { ^I8THeadless.makeMain }

	// a probe instrument at `key` that records (beat, logical second) of each \trigger
	tempoProbe {|m, key, pattern|
		m.put(key, I8TTempoProbe(I8THeadless.synthDef(m, \test), main_: m));
		m[key].seq(pattern);
		^m[key]
	}

	// beats of the probe's triggers relative to the first one, rounded to 1e-6
	relBeats {|probe, n| ^probe.hits.keep(n).collect {|h| (h[0] - probe.hits[0][0]).round(1e-6) } }

	test_T1_freshMainIs120BpmClockTempo2 {
		var m = this.tempoMain;
		this.assertFloatEquals(m.tempo, 120, "a fresh main reports 120 BPM (R55)");
		this.assertFloatEquals(m.clock.tempo, 2, "a fresh main's clock runs 2 beats per second");
		I8THeadless.disposeMain(m);
	}

	test_T1_tempo120_oneBeatStepIsHalfSecond {
		var m = this.tempoMain, p, d;
		m.tempo = 120;
		this.assertFloatEquals(m.clock.tempo, 2, "tempo 120 -> clock.tempo 2 (bpm / 60)");
		p = this.tempoProbe(m, \t1probe, "1 1 1 1");
		3.5.wait;
		m.stop;
		this.assert(p.hits.size >= 3, "probe fired (% hits)".format(p.hits.size));
		if( p.hits.size >= 3 ) {
			d = p.hits.keep(3).differentiate.drop(1);
			d.do {|x|
				this.assertFloatEquals(x[0], 1, "a step of duration 1 is one beat", 1e-6);
				this.assertFloatEquals(x[1], 0.5, "one beat at 120 BPM is 0.5 s of logical time", 1e-6);
			};
		};
		I8THeadless.disposeMain(m);
	}

	test_T1_getterRoundTrips {
		var m = this.tempoMain;
		[30, 60, 90, 120, 140.5, 333, 1920].do {|v|
			m.tempo = v;
			this.assertFloatEquals(m.tempo, v, "tempo % round-trips".format(v));
			this.assertFloatEquals(m.clock.tempo, v / 60, "tempo % -> clock.tempo %".format(v, v / 60));
			this.assertFloatEquals(m.bpm, v, "bpm alias reads %".format(v));
		};
		I8THeadless.disposeMain(m);
	}

	test_T1_setTwiceEqualsOnce {
		var m = this.tempoMain, clock = m.clock, once;
		m.tempo = 140;
		once = [m.tempo, m.clock.tempo];
		m.tempo = 140;
		this.assertEquals([m.tempo, m.clock.tempo], once, "tempo = 140 twice == once");
		this.assert(m.clock === clock, "setting the tempo keeps the same clock");
		I8THeadless.disposeMain(m);
	}

	// today's behaviour (A16, kept): a bad value warns and changes nothing. The warning
	// text is not captured here (ASSUMED: asserting "nothing changes" is enough).
	test_T1_badValueChangesNothing {
		var m = this.tempoMain;
		m.tempo = 140;
		[nil, "abc", 0, -120, inf, 0/0].do {|v|
			m.tempo = v;
			this.assertFloatEquals(m.tempo, 140, "tempo = % keeps 140".format(v.cs));
			this.assertFloatEquals(m.clock.tempo, 140 / 60, "tempo = % keeps clock.tempo".format(v.cs));
		};
		I8THeadless.disposeMain(m);
	}

	// L12: the default TempoClock queue holds 85 items; the main's clock must take 200
	test_T1_clockQueueTakes200Items {
		var m = this.tempoMain, count = 0;
		200.do {|k| m.clock.sched(0.05 + (k * 0.001), { count = count + 1; nil }) };
		1.wait;
		this.assertEquals(count, 200, "200 items scheduled on the main's clock all run (lost %)".format(200 - count));
		I8THeadless.disposeMain(m);
	}

	// untouched == main: positions in beats do not depend on the tempo number. Expected
	// beats are what df76ec9 (main) plays; the same pattern at clock.tempo 16 (set directly,
	// as main tests do) and at i.tempo = 1920 lands on the same beats.
	test_T1_untouched_patternBeatPositionsAsMain {
		var expected = [0, 1, 1.5, 2, 3, 4, 5, 5.5, 6, 7];
		[{|m| m.clock.tempo = 16 }, {|m| m.tempo = 1920 }].do {|setTempo, k|
			var m = this.tempoMain, p;
			setTempo.value(m);
			p = this.tempoProbe(m, \t1pin, "1 1:0.5 1:0.5 1 1");
			(12 / m.clock.tempo + 0.3).wait;
			m.stop;
			this.assertEquals(this.relBeats(p, 10), expected, "case %: beat positions as on main".format(k));
			I8THeadless.disposeMain(m);
		};
	}

	// test_onPut_createsCorrectItemDependingOnInput {
	// 	this.assert(false);
	// }
	//
	// test_onPut_onValidName_createsCorrectItem {
	// 	this.assert(false);
	// }



}


// Test-only instrument (T1): records [beat, logical second] of each \trigger.
I8TTempoProbe : I8TSynthPlayer {
	var <hits;
	trigger {|parameter, value_|
		if( parameter == \trigger ) {
			hits = hits ?? { List.new };
			hits.add([thisThread.beats, thisThread.seconds]);
		};
		^super.trigger(parameter, value_)
	}
}
