// Test helper for TestI8THarmony (test_fast_*): I8THarmony with its reference rule methods (prUnary,
// prPair, prHist) counted in `counts`, and the compiled rules it searches with (I8THarmonyRules) counted
// in `ruleCalls`: prRules hands the build and the search an I8THarmonyRulesCounting. A request run
// through this class (I8THarmonyCounting.run, .counterpoint...) reaches both through `this`; the rule
// report calls I8THarmony.prCheckPath on I8THarmony itself, so it is not counted. Not a UnitTest: it
// holds no tests.
I8THarmonyCounting : I8THarmony {
	classvar <counts, <ruleCalls;

	*initClass { this.resetCounts } // its own: I8THarmony's must not run twice
	*resetCounts {
		counts = (unary: 0, pair: 0, hist: 0);
		ruleCalls = (unary: 0, pair: 0, hist: 0);
	}

	*prUnary {|ctx, cand, t, collect, penalty|
		counts[\unary] = counts[\unary] + 1;
		^super.prUnary(ctx, cand, t, collect, penalty)
	}
	*prPair {|ctx, a, b, t, collect, penalty|
		counts[\pair] = counts[\pair] + 1;
		^super.prPair(ctx, a, b, t, collect, penalty)
	}
	*prHist {|ctx, path, cand, t, collect|
		counts[\hist] = counts[\hist] + 1;
		^super.prHist(ctx, path, cand, t, collect)
	}

	// as I8THarmony.prRules, with the counting rules
	*prRules {|ctx|
		var r = ctx[\rules];
		if( r.isNil or: { r.matches(ctx).not } ) { r = I8THarmonyRulesCounting(ctx); ctx[\rules] = r };
		^r
	}
}

// the compiled rules, each call counted in I8THarmonyCounting.ruleCalls
I8THarmonyRulesCounting : I8THarmonyRules {
	unary {|notes, meta, t|
		var c = I8THarmonyCounting.ruleCalls;
		c[\unary] = c[\unary] + 1;
		^super.unary(notes, meta, t)
	}
	pair {|a, b, t|
		var c = I8THarmonyCounting.ruleCalls;
		c[\pair] = c[\pair] + 1;
		^super.pair(a, b, t)
	}
	hist {|path, cand|
		var c = I8THarmonyCounting.ruleCalls;
		c[\hist] = c[\hist] + 1;
		^super.hist(path, cand)
	}
}
