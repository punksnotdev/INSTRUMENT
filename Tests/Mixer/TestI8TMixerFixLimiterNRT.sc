// L13(a), R58: the master safety clipper, judged from audio. Each test renders the real
// I8TMasterLimiter def in a non-realtime scsynth (I8TLimiterNRT) and reads the samples back.
// Ceiling -1 dBFS, knee -3 dBFS (the defaults).
TestI8TMixerFixLimiterNRT : I8TMixerTestCase {
	var n = 48000;

	ceil32 { ^I8TLimiterNRT.f32(-1.dbamp) }
	knee32 { ^I8TLimiterNRT.f32(-3.dbamp) }

	// the output never exceeds the ceiling, for inputs 0, 3, 6 and 20 dB over it
	// (left 1 kHz, right 50 Hz)
	test_peakNeverExceedsCeiling {
		[0, 3, 6, 20].do {|over|
			var amp = (-1 + over).dbamp, out;
			out = I8TLimiterNRT.render(I8TLimiterNRT.sine(1000, amp, n), I8TLimiterNRT.sine(50, amp, n));
			this.assert(out.notNil, "+% dB: scsynth -N rendered".format(over));
			out !? {
				out.do {|ch, i|
					var p = I8TLimiterNRT.peak(ch);
					this.assert(p <= this.ceil32, "+% dB ch%: peak % <= ceiling %".format(over, i, p, this.ceil32));
					this.assert(p > this.knee32, "+% dB ch%: peak % above the knee (the stage is not just a gain)".format(over, i, p));
				};
			};
		};
	}

	// below the knee the output is the input, sample for sample (and the same as bypass)
	test_belowKnee_bitIdentical {
		var k = this.knee32, l, r, on, by;
		thisThread.randSeed = 58;
		l = FloatArray.fill(n, { k.rand2 * 0.9999 });
		r = I8TLimiterNRT.sine(1000, k * 0.999, n);
		on = I8TLimiterNRT.render(l, r, \on);
		by = I8TLimiterNRT.render(l, r, \bypass);
		this.assert(on.notNil and: { by.notNil }, "rendered");
		if( on.notNil and: { by.notNil } ) {
			this.assert(on[0] == l, "noise under the knee: output == input (% samples differ)".format(n.collect {|i| on[0][i] != l[i] }.occurrencesOf(true)));
			this.assert(on[1] == r, "sine under the knee: output == input (% samples differ)".format(n.collect {|i| on[1][i] != r[i] }.occurrencesOf(true)));
			this.assert((on[0] == by[0]) and: { on[1] == by[1] }, "on == bypass under the knee");
		};
	}

	// an impulse comes out at the sample it went in, limited or not
	test_zeroDelay {
		var l = FloatArray.newClear(4800), r = FloatArray.newClear(4800), out;
		l[100] = 0.5; l[2000] = 4.0; r[777] = -2.0;
		out = I8TLimiterNRT.render(l, r, \on);
		this.assert(out.notNil, "rendered");
		out !? {
			this.assertEquals(out[0][100], l[100], "an impulse under the knee comes out at its own sample, unchanged");
			this.assert((out[0][2000] > this.knee32) and: { out[0][2000] <= this.ceil32 }, "a +13 dB impulse comes out at its own sample, limited (%)".format(out[0][2000]));
			this.assert((out[1][777] < this.knee32.neg) and: { out[1][777] >= this.ceil32.neg }, "a negative impulse comes out at its own sample, limited (%)".format(out[1][777]));
			this.assertEquals([out[0][101], out[0][2001], out[1][778], out[0][99], out[0][1999], out[1][776]], 0 ! 6, "nothing before or after the impulses");
			this.assertEquals(out[0].count {|x| x != 0 } + out[1].count {|x| x != 0 }, 3, "exactly three non-zero samples");
		};
	}

	// slope of the curve along a slow ramp (0 to 1.5): continuous across the knee (soft knee),
	// 1 just above the knee, near 0 at the end
	test_kneeDerivativeContinuous {
		var m = 15001, l = FloatArray.fill(m, {|i| i * 1e-4 }), r = l.neg, out;
		out = I8TLimiterNRT.render(l, r, \on);
		this.assert(out.notNil, "rendered");
		out !? {
			[0, 1].do {|c|
				var x = [l, r][c], y = out[c], slope, jump, firstAbove;
				slope = (m - 1).collect {|i| (y[i + 1] - y[i]) / (x[i + 1] - x[i]) };
				jump = (m - 2).collect {|i| (slope[i + 1] - slope[i]).abs }.maxItem;
				this.assert(jump < 0.02, "ch%: largest slope change between neighbouring samples % < 0.02 (no corner)".format(c, jump));
				firstAbove = (0..(m - 2)).detect {|i| x[i].abs > this.knee32 };
				this.assert((slope[firstAbove] - 1).abs < 0.01, "ch%: slope just above the knee % ~ 1".format(c, slope[firstAbove]));
				this.assert(slope.last.abs < 0.05, "ch%: slope at 1.5 % ~ 0 (the curve flattens toward the ceiling)".format(c, slope.last));
			};
		};
	}

	// numbers only (R58 asks for them, no pass/fail): THD at 50 Hz and 1 kHz, input 0, 3 and
	// 6 dB over the ceiling. All the power that is not the fundamental, aliases included.
	test_thdReport {
		[0, 3, 6].do {|over|
			var amp = (-1 + over).dbamp, out;
			out = I8TLimiterNRT.render(I8TLimiterNRT.sine(1000, amp, n), I8TLimiterNRT.sine(50, amp, n));
			out !? {
				[[1000, out[0]], [50, out[1]]].do {|p|
					var thd = I8TLimiterNRT.thd(p[1], p[0]);
					"I8T-THD freq=% over=+%dB thd=%% peak=%".format(p[0], over, thd.round(0.001), "%", I8TLimiterNRT.peak(p[1])).postln;
					this.assert(thd.isNaN.not, "THD % Hz +% dB is a number".format(p[0], over));
				};
			};
		};
	}

	// untouched == main: with bypass the master output is exactly what it is without the stage
	test_bypass_isMain {
		var amp = 5.dbamp, l = I8TLimiterNRT.sine(1000, amp, 9600), r = I8TLimiterNRT.sine(50, amp, 9600), by, none, on;
		by = I8TLimiterNRT.render(l, r, \bypass);
		none = I8TLimiterNRT.render(l, r, \none);
		on = I8TLimiterNRT.render(l, r, \on);
		this.assert(by.notNil and: { none.notNil } and: { on.notNil }, "rendered");
		if( by.notNil and: { none.notNil } and: { on.notNil } ) {
			this.assert((by[0] == none[0]) and: { by[1] == none[1] }, "bypass == no limiter node, sample for sample");
			this.assert((none[0] == l) and: { none[1] == r }, "no limiter node == the input");
			this.assert(on[0] != none[0], "on differs from bypass at +6 dB (the render is sensitive)");
		};
	}

	// level_: another ceiling holds too (-6 dBFS, knee -8)
	test_otherCeiling {
		var out = I8TLimiterNRT.render(I8TLimiterNRT.sine(1000, 1.5, n), I8TLimiterNRT.sine(50, 0.3, n), \on, -6);
		this.assert(out.notNil, "rendered");
		out !? {
			this.assert(I8TLimiterNRT.peak(out[0]) <= I8TLimiterNRT.f32(-6.dbamp), "-6 dBFS ceiling holds (%)".format(I8TLimiterNRT.peak(out[0])));
			this.assert(out[1] == I8TLimiterNRT.sine(50, 0.3, n), "under its -8 dBFS knee: unchanged");
		};
	}
}
