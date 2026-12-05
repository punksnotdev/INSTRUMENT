// R24 (round 2026-11-28): a Proxy resolves the pattern operators `?` and `|` at play time,
// once per play, through the same I8TStepResolver as a synth instrument. Before R24 it sent
// the parser's operation Event as the value: every step triggered, with amp nil (measured
// 11-16 and on df76ec9). Judged from the set calls a fake NodeProxy records (I8TTestProxySpy,
// Tests/Core/Instruments/TestI8TSynthPlayerFixes.sc).
// Rates: N plays of one step with a fixed seed (deterministic); the tolerance 0.03 is about
// 3.8 standard deviations at p = 0.5, N = 4000.
TestI8TMixerFixProxyResolver : I8TMixerTestCase {

	step {|str| ^I8TParser.parse(str, 1)[0][0] }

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
}
