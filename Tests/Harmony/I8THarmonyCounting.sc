// Test helper for TestI8THarmony (test_fast_searchCallsNoReferenceRule): I8THarmony with its reference
// rule methods (prUnary, prPair, prHist) counted. A search run through this class (I8THarmonyCounting.run)
// reaches them through `this`; the rule report calls I8THarmony.prCheckPath on I8THarmony itself, so it
// is not counted. Not a UnitTest: it holds no tests.
I8THarmonyCounting : I8THarmony {
	classvar <counts;

	*initClass { counts = (unary: 0, pair: 0, hist: 0) } // its own: I8THarmony's must not run twice
	*resetCounts { counts = (unary: 0, pair: 0, hist: 0) }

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
}
