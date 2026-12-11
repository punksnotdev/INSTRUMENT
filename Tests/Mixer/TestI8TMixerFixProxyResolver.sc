// R24 (round 2026-11-28): a Proxy resolves the pattern operators `?` and `|` at play time,
// once per play, through the same I8TStepResolver as a synth instrument. Before R24 it sent
// the parser's operation Event as the value: every step triggered, with amp nil (measured
// 11-16 and on df76ec9). Judged from the set calls a fake NodeProxy records (I8TTestProxySpy,
// Tests/Core/Instruments/TestI8TSynthPlayerFixes.sc).
// Rates: N plays of one step with a fixed seed (deterministic); the tolerance 0.03 is about
// 3.8 standard deviations at p = 0.5, N = 4000.
TestI8TMixerFixProxyResolver : I8TMixerTestCase {

	// a pattern String's first step, or a hand-built step as it is
	step {|str| ^if( str.isKindOf(String) ) { I8TParser.parse(str, 1)[0][0] } { str } }

	// the set calls of n plays of one step: [calls per play (a List of arg arrays each)]
	play {|parameter, str, n = 4000, seed = 2411|
		var px = I8TTestProxySpy.spy, e = this.step(str), plays = List.new;
		thisThread.randSeed = seed;
		n.do {
			px.proxy.log.clear;
			px.trigger(parameter, e);
			plays.add(px.proxy.log.copy);
		};
		^plays
	}

	// value sent for `key` in each play that sent one
	sent {|plays, key|
		^plays.reject(_.isEmpty).collect {|calls| var a = calls.last, k = a.indexOf(key); k !? { a[k + 1] } }
	}

	test_maybeSkipsStepsAtTheStatedRate {
		[["1?", 0.5], ["1?0.25", 0.25], ["1?0.9", 0.9]].do {|c|
			var plays = this.play(\trigger, c[0]);
			var rate = plays.count(_.notEmpty) / plays.size;
			this.assertFloatEquals(rate, c[1], "% triggers at % (got %)".format(c[0], c[1], rate), 0.03);
			this.assert(this.sent(plays, \amp).every(_ == 1.0), "% sends amp 1.0 when it plays".format(c[0]));
		};
	}

	test_orPicksOneAlternativeEachPlay {
		var plays = this.play(\trigger, "1|0.5"), amps = this.sent(plays, \amp);
		this.assertEquals(amps.size, 4000, "\"1|0.5\" triggers every step");
		this.assert(amps.includes(nil).not, "\"1|0.5\" never sends amp nil");
		this.assertEquals(amps.reject(_.isNil).as(Set), Set[1.0, 0.5], "\"1|0.5\" sends only its two amps (%)".format(amps.reject(_.isNil).as(Set)));
		this.assertFloatEquals(amps.count(_ == 0.5) / 4000, 0.5, "\"1|0.5\" picks each half the time", 0.03);
	}

	// any other parameter goes the default path (proxy.set(name, value)): it resolves too
	test_orOnAPlainParameter {
		var vals = this.sent(this.play(\cutoff, "200|800", 400), \cutoff);
		this.assertEquals(vals.as(Set), Set[200.0, 800.0], "\"200|800\" sets cutoff to 200 or 800 (%)".format(vals.as(Set)));
	}

	// the resolver on its own: what it does not resolve comes back as it is (the same object,
	// no copy), and an operation it does not know is left for the instrument
	test_resolverLeavesWhatItDoesNotResolve {
		var plain = this.step("0.5"), unknown = (operation: \twice, val: "1"), e = (val: unknown, duration: 1);
		this.assert(I8TStepResolver.resolveEvent(plain) === plain, "a plain step comes back as the same event");
		this.assertEquals(I8TStepResolver.resolveEvent(400), 400, "a bare value comes back as it is");
		this.assert(I8TStepResolver.resolveEvent(nil).isNil, "nil comes back as nil");
		this.assert(I8TStepResolver.resolve(unknown) === unknown, "an unknown operation is left as it is");
		this.assert(I8TStepResolver.resolveEvent(e)[\val] === unknown, "a step with an unknown operation keeps it");
		this.assertEquals(e[\val], unknown, "and the step itself is not changed");
	}

	// untouched == main: a step without `?` or `|` sends what df76ec9 sent and draws no random number
	test_plainStepsUntouched {
		var px = I8TTestProxySpy.spy, a, b;
		thisThread.randSeed = 77; a = 1.0.rand;
		thisThread.randSeed = 77;
		I8TParser.parse("0.5 r 1", 1)[0].do {|e| px.trigger(\trigger, e) };
		I8TParser.parse("300", 1)[0].do {|e| px.trigger(\cutoff, e) };
		px.trigger(\cutoff, 400); // a bare value, not a step event
		b = 1.0.rand;
		this.assertEquals(b, a, "plain steps draw no random number");
		this.assertEquals(px.proxy.log.asArray, [[\t_trig, 1, \amp, 0.5], [\t_trig, 1, \amp, 1.0], [\cutoff, 300.0], [\cutoff, 400]],
			"plain steps send what main sent");
	}

	// ---------------------------------------------------------------- R24 fix round (R66, 12-05)
	// an empty alternative is a rest: "1||0.5" and "1|0.5|" hand the resolver an empty String,
	// which a Proxy used to trigger with amp 0.0 (a third of the plays)
	test_emptyAlternativeRests {
		["1||0.5", "1|0.5|"].do {|s|
			var plays = this.play(\trigger, s), amps = this.sent(plays, \amp);
			this.assertEquals(amps.count(_ == 0.0), 0, "% never triggers amp 0.0 (% times)".format(s, amps.count(_ == 0.0)));
			this.assertEquals(amps.as(Set), Set[1.0, 0.5], "% sends only its two amps (%)".format(s, amps.as(Set)));
			this.assertFloatEquals(plays.count(_.notEmpty) / plays.size, 2/3, "% triggers two plays in three".format(s), 0.03);
		};
	}

	// hand-built operations on a Proxy: a rest or their one alternative, never a throw
	test_oddOperationsRestOrPlay {
		[[(operation: \or), 0, "(operation: \\or)"], [(operation: \or, val: "0.5"), 400, "(operation: \\or, val: \"0.5\")"],
			[(operation: \maybe, probability: 1), 0, "(operation: \\maybe, probability: 1)"],
			[(operation: \or, val: [[]]), 0, "(operation: \\or, val: [[]])"], [(operation: \maybe, probability: 1, val: []), 0, "(operation: \\maybe, probability: 1, val: [])"]].do {|c|
			var px = I8TTestProxySpy.spy, e = (val: c[0], duration: 1), errs = 0;
			thisThread.randSeed = 2411;
			400.do { if( I8TGuard.run({ px.trigger(\trigger, e) })[1].notNil ) { errs = errs + 1 } };
			this.assertEquals(errs, 0, "% never throws (% errors in 400 plays)".format(c[2], errs));
			this.assertEquals(px.proxy.log.size, c[1], "% triggers % times in 400 plays (%)".format(c[2], c[1], px.proxy.log.size));
			this.assert(px.proxy.log.every {|a| a == [\t_trig, 1, \amp, 0.5] }, "% sends only amp 0.5".format(c[2]));
		};
	}

	// the resolver on its own: an operation that resolves to nothing (nil, "", []) is a rest; a
	// hand-built \or val that is no list is its one alternative. Only operations: a plain step
	// whose val is nil, "" or [] comes back as it is (untouched == main).
	test_resolverRestsOnEmptyOperations {
		var plainEmpty = (val: "", duration: 1), plainNil = (duration: 1), plainEmptyArray = (val: [], duration: 1);
		thisThread.randSeed = 2411;
		[[(operation: \or), \r], [(operation: \or, val: []), \r], [(operation: \or, val: [nil]), \r], [(operation: \or, val: [""]), \r],
			[(operation: \or, val: ["", "|", nil]), \r], [(operation: \maybe, probability: 1), \r], [(operation: \maybe, probability: 1, val: ""), \r],
			[(operation: \maybe, probability: 1, val: (operation: \or, val: [nil])), \r],
			[(operation: \or, val: [[]]), \r], [(operation: \or, val: [List[]]), \r], [(operation: \maybe, probability: 1, val: []), \r],
			[(operation: \maybe, probability: 1, val: (operation: \or, val: [[]])), \r], [(operation: \or, val: [[60, 64]]), [60, 64]],
			[(operation: \or, val: "1"), "1"], [(operation: \or, val: \x), \x], [(operation: \or, val: 3), 3],
			[(operation: \or, val: (operation: \maybe, probability: 1, val: "2")), "2"]].do {|c|
			var r = I8TGuard.run({ I8TStepResolver.resolve(c[0]) });
			this.assert(r[1].isNil, "% does not throw (%)".format(c[0].cs, r[1] !? { r[1].errorString }));
			this.assertEquals(r[0], c[1], "% resolves to %".format(c[0].cs, c[1].cs));
		};
		this.assertEquals(200.collect { I8TStepResolver.resolve((operation: \or, val: "1|2")) }.as(Set), Set["1", "2"],
			"a hand-built String \\or val splits at |");
		this.assert(I8TStepResolver.resolveEvent(plainEmpty) === plainEmpty, "a plain step with val \"\" comes back as the same event");
		this.assertEquals(plainEmpty[\val], "", "and keeps its val");
		this.assert(I8TStepResolver.resolveEvent(plainNil) === plainNil, "a plain step with no val comes back as the same event");
		this.assert(I8TStepResolver.resolveEvent(plainEmptyArray) === plainEmptyArray, "a plain step with val [] comes back as the same event");
		this.assertEquals(plainEmptyArray[\val], [], "and keeps its val");
	}

	// end to end, pattern String to Proxy: a group `?` after a repeat plays every slot at p (the
	// parser wrapped a step repeated k times in k maybes, so it played at p^k)
	test_maybeOnARepeatPlaysEachSlotAtTheStatedRate {
		[["(1 0.5)x2?0.5", 4, 0.5], ["(1 0.5)x3?0.5", 6, 0.5], ["(1 0.5)x3?0.9", 6, 0.9]].do {|c|
			var px = I8TTestProxySpy.spy, steps = I8TPattern(c[0]).pattern, sets = { List.new } ! c[1];
			this.assertEquals(steps.size, c[1], "% has % slots".format(c[0], c[1]));
			thisThread.randSeed = 2411;
			4000.do { steps.do {|e, i|
				px.proxy.log.clear;
				px.trigger(\trigger, e);
				sets[i].addAll(px.proxy.log);
			} };
			sets.do {|s, i|
				this.assertFloatEquals(s.size / 4000, c[2], "%: slot % triggers at % (got %)".format(c[0], i, c[2], s.size / 4000), 0.03);
				this.assert(s.every {|a| a == [\t_trig, 1, \amp, [1.0, 0.5].wrapAt(i)] }, "%: slot % sends only its own amp".format(c[0], i));
			};
		};
	}
}
