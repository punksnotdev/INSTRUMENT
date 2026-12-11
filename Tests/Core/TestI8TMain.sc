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

	// ------------------------------------------------------------ INSTRUMENT.all / current
	// SYSTEM finds the live mains without knowing the user's variable names. Mains that other
	// tests dispose without a kill stay listed, so these tests look at their own mains only.
	// Every main here is on the fake server (never INSTRUMENT() with no server: Server.local).

	listed {|m| ^INSTRUMENT.all.count {|x| x === m } }
	endMain {|m| m.kill; I8THeadless.disposeMain(m) }

	test_all_everyCreatePathListedInOrder_currentIsTheNewest {
		var saved = INSTRUMENT.instance, s = I8THeadless.server, single, again, a, b, c, all, at;
		single = INSTRUMENT(s);
		a = INSTRUMENT(s, true); a.mode = "test";
		b = I8TMain(s, true); b.mode = "test";
		c = I8THeadless.makeMain;
		again = INSTRUMENT(s);
		INSTRUMENT.instance = saved;
		all = INSTRUMENT.all;
		at = [single, a, b, c].collect {|m| all.detectIndex {|x| x === m } };
		this.assert(single === main and: { again === main }, "(setup) INSTRUMENT(s) answers the singleton, the shared test main");
		this.assert(at.every(_.notNil), "the singleton, INSTRUMENT(s, true), I8TMain(s, true), makeMain: all listed (at %)".format(at));
		this.assert(at.every(_.notNil) and: { at == at.copy.sort }, "in creation order (at %)".format(at));
		this.assertEquals(this.listed(main), 1, "the singleton, answered again: listed once");
		this.assert(INSTRUMENT.current === c, "current is the newest live main");
		this.assert(all.isKindOf(Array) and: { all.every(_.isKindOf(I8TMain)) }, "an Array of mains");
		[c, b, a].do {|m| this.endMain(m) };
	}

	test_all_killAndFreeLeaveTheList_twiceAsOnce {
		var a = I8THeadless.makeMain, b = I8THeadless.makeMain, c = I8THeadless.makeMain;
		this.assertEquals([a, b, c].collect {|m| this.listed(m) }, [1, 1, 1], "(setup) three live mains listed");
		b.kill;
		this.assertEquals([a, b, c].collect {|m| this.listed(m) }, [1, 0, 1], "kill: that main leaves, the others stay");
		this.assert(INSTRUMENT.current === c, "current: the newest live main");
		c.free;
		this.assertEquals([a, b, c].collect {|m| this.listed(m) }, [1, 0, 0], "free (no node): that main leaves");
		this.assert(INSTRUMENT.current === a, "current: the newest one still live");
		b.kill; c.free;
		this.assertEquals([a, b, c].collect {|m| this.listed(m) }, [1, 0, 0], "kill / free twice == once");
		INSTRUMENT.prAddMain(a);
		this.assertEquals(this.listed(a), 1, "added twice: listed once");
		a.put(\k, "test");
		a.free(a.nodes[\k]);
		this.assertEquals(this.listed(a), 1, "free(node) frees the node, not the main: still listed");
		this.endMain(a);
		this.assertEquals(this.listed(a), 0, "killed: not listed");
		this.assert([a, b, c].every {|m| m !== INSTRUMENT.current }, "current is none of them");
		[b, c].do {|m| I8THeadless.disposeMain(m) };
	}

	test_all_isAReadOnlyCopy {
		var a = I8THeadless.makeMain, l = INSTRUMENT.all;
		l.removeAllSuchThat {|x| x === a };
		this.assertEquals(this.listed(a), 1, "changing the returned Array changes nothing");
		this.assert(INSTRUMENT.all !== INSTRUMENT.all, "a new copy each time");
		this.assert(INSTRUMENT.respondsTo(\all_).not and: { INSTRUMENT.respondsTo(\current_).not }, "no setters");
		this.endMain(a);
	}

	// ruling 12-05: SYSTEM reads INSTRUMENT.all to find stale mains after a crash, so a main is
	// listed whatever its server's state. The fake server says "not running" only inside one
	// synchronous stretch (no wait), so nothing else runs meanwhile.
	test_all_serverQuitStillListed_killGone {
		var s = I8THeadless.server, m = I8THeadless.makeMain, down, stale, gone, err;
		s.fakeRunning = false;
		try {
			down = [this.listed(m), INSTRUMENT.current === m];
			m.mixer.markStale; // what the reboot after a crash does to its mixer
			stale = INSTRUMENT.all.any {|x| x === m and: { x.mixer.isStale } };
			m.kill;
			gone = [this.listed(m), INSTRUMENT.current === m];
		} {|e| err = e };
		s.fakeRunning = true;
		this.assert(err.isNil, "(setup) no error (%)".format(err !? { err.errorString }));
		this.assertEquals(down, [1, true], "its server quit: still listed, still current");
		this.assertEquals(stale, true, "found there with its stale mixer");
		this.assertEquals(gone, [0, false], "killed: gone");
		I8THeadless.disposeMain(m);
	}

	test_all_madeWhileServerDown_listed_killOrFreeGone {
		var s = I8THeadless.server, d, e, err;
		s.fakeRunning = false;
		try { d = I8TMain(s, true); e = I8TMain(s, true) } {|x| err = x };
		s.fakeRunning = true;
		this.assert(err.isNil, "(setup) no error (%)".format(err !? { err.errorString }));
		[d, e].do {|m| m.mode = "test" };
		this.assert(d.mixer.isNil and: { e.mixer.isNil }, "(setup) two mains made while the server was down: no mixer");
		this.assertEquals([d, e].collect {|m| this.listed(m) }, [1, 1], "made while the server was down: listed");
		this.assert(INSTRUMENT.current === e, "current: the newest");
		e.kill;
		this.assertEquals([d, e].collect {|m| this.listed(m) }, [1, 0], "killed: gone");
		d.free;
		this.assertEquals([d, e].collect {|m| this.listed(m) }, [0, 0], "freed: gone");
		[d, e].do {|m| I8THeadless.disposeMain(m) };
	}

	// a node whose stop or free throws must not keep a killed main listed
	test_all_killOrFreeThatThrowsStillLeavesTheList {
		var a = I8THeadless.makeMain, b = I8THeadless.makeMain, thrown = List.new;
		[a, b].do {|m| m.nodes[\bad] = I8TThrowingNode.new };
		try { a.kill } {|e| thrown.add(e) };
		try { b.free } {|e| thrown.add(e) };
		this.assertEquals(thrown.size, 2, "(setup) both threw");
		this.assertEquals([a, b].collect {|m| this.listed(m) }, [0, 0], "neither is listed");
		[a, b].do {|m| m.nodes.removeAt(\bad); I8THeadless.disposeMain(m) };
	}

	// with its server down and no createNew, init answers the singleton (or nil) and nobody gets
	// the new main: not listed. White box: the suite's singleton exists, so I8TMain(s) never
	// builds one; init runs on a bare instance.
	test_all_aMainNobodyGetsIsNotListed {
		var s = I8THeadless.server, x = I8TMain.newCopyArgs, got, err;
		s.fakeRunning = false;
		try { got = x.init(s, false) } {|e| err = e };
		s.fakeRunning = true;
		this.assert(err.isNil, "(setup) no error (%)".format(err !? { err.errorString }));
		this.assert(got === main and: { x !== main }, "(setup) init answers the singleton, not the new main");
		this.assertEquals(this.listed(x), 0, "the main nobody got is not listed");
		x.mode = "test"; I8THeadless.disposeMain(x);
	}

	// untouched == main: INSTRUMENT.instance is the last INSTRUMENT(...) answer, kept after a kill
	test_all_untouchedInstanceAsOnMain {
		var saved = INSTRUMENT.instance, a = INSTRUMENT(I8THeadless.server, true), b;
		a.mode = "test";
		this.assert(INSTRUMENT.instance === a, "INSTRUMENT(s, true) sets INSTRUMENT.instance");
		b = I8TMain(I8THeadless.server, true); b.mode = "test";
		this.assert(INSTRUMENT.instance === a, "a direct I8TMain(...) leaves it alone");
		a.kill;
		this.assert(INSTRUMENT.instance === a, "a kill leaves it alone (as on main)");
		INSTRUMENT.instance = saved;
		I8THeadless.disposeMain(a); this.endMain(b);
	}

	// test_onPut_createsCorrectItemDependingOnInput {
	// 	this.assert(false);
	// }
	//
	// test_onPut_onValidName_createsCorrectItem {
	// 	this.assert(false);
	// }



}


// Test-only node (INSTRUMENT.all): its stop and free throw.
I8TThrowingNode {
	stop { Error("I8TThrowingNode: stop").throw }
	free { Error("I8TThrowingNode: free").throw }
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
