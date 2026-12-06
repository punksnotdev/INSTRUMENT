// The request battery of PLAN-i8t-harmony-fast-2026-11-27 (prompts/open/PLAN-i8t-harmony-fast-2026-11-27.scripts/battery.scd,
// itself the bounded plan's battery: every phrase-mode request shape of TestI8THarmony, the M-lat calibration
// shapes and the R14 large requests), seeds 0 and 1: 46 shapes x 2 = 92 requests. Plus `extras`: requests that
// relax (several relaxation levels, so the compiled rules are recompiled per level) and requests with
// non-dyadic soft weights (0.3, 0.7...: a sum of them depends on the order of the additions).
// Returns (requests: [[name, kind, args], ...], line: {|name, result| the identity line}).
// Used by TestI8THarmony (test_fast_*) against harmony-fast-main-df76ec9.txt, main's own lines.
(
var battery = {
	var fux = "D F E D G F A G F E D", major = "C E F G E A G E F E D C", aeolian = "A C B D C E F E D C B A";
	var mlat = "0 2 4 5 7 5 4 2";
	var b = List.new;
	var progs = [
		[C(0, \M), C(5, \M), C(7, \M), C(0, \M)],
		[C(0, \m), C(5, \m), C(7, \M7), C(8, \M), C(2, \dim), C(7, \M), C(0, \m)],
		[C(0, \M), C(9, \m), C(2, \m7), C(7, \M7), C(0, \M)],
		[C(0, \M), C(9, \m), C(5, \M), C(7, \M), C(0, \M), C(5, \M), C(7, \M7), C(0, \M)]
	];
	var seeds = [0, 1];
	// counterpoint, strict: the three test melodies, 2-4 voices, cantus below / above / middle
	[[\fux, fux], [\major, major], [\aeolian, aeolian]].do {|m|
		[2, 3, 4].do {|nv|
			[\below, \above, \middle].do {|cp|
				seeds.do {|seed|
					b.add(["cp_%_%v_%_s%".format(m[0], nv, cp, seed).asSymbol, \counterpoint,
						(melody: m[1], voices: nv, cantus: cp, seed: seed)]);
				};
			};
		};
	};
	// counterpoint, relaxed strictness (soft range and scale: the large requests)
	[[3, 0], [3, 0.5], [4, 0.5], [4, 0]].do {|x|
		seeds.do {|seed|
			b.add(["cp_fux_%v_strict%_s%".format(x[0], x[1], seed).asSymbol, \counterpoint,
				(melody: fux, voices: x[0], strictness: x[1], seed: seed)]);
		};
	};
	// M-lat calibration shapes
	seeds.do {|seed|
		b.add(["cp_mlat_2v_s%".format(seed).asSymbol, \counterpoint, (melody: mlat, voices: 2, seed: seed)]);
		b.add(["cp_mlat_3v_s%".format(seed).asSymbol, \counterpoint, (melody: mlat, voices: 3, seed: seed)]);
		b.add(["hz_mlat_4v_s%".format(seed).asSymbol, \harmonize, (melody: mlat, voices: 4, seed: seed)]);
	};
	// generated cantus + counterpoint, cantus alone
	seeds.do {|seed|
		b.add(["cp_generated_3v_s%".format(seed).asSymbol, \counterpoint, (melody: nil, voices: 3, length: 9, seed: seed)]);
		b.add(["cantus_10_dorian_s%".format(seed).asSymbol, \cantus, (length: 10, scale: \dorian, seed: seed, voices: 1)]);
	};
	// voice leading
	progs.do {|p, i|
		[3, 4].do {|nv|
			seeds.do {|seed|
				b.add(["vl_p%_%v_s%".format(i, nv, seed).asSymbol, \voicelead, (chords: p, voices: nv, seed: seed)]);
			};
		};
	};
	// harmonize
	seeds.do {|seed|
		b.add(["hz_major15_4v_s%".format(seed).asSymbol, \harmonize, (melody: "E D C D E E E D D E G G E D C", voices: 4, seed: seed)]);
		b.add(["hz_aminor7_4v_s%".format(seed).asSymbol, \harmonize, (melody: "A B C B A G# A", key: "Am", voices: 4, seed: seed)]);
	};
	b.asArray
};
var extras = {
	var fux = "D F E D G F A G F E D", b = List.new;
	var odd = (stepwise: 0.3, contraryMotion: 0.7, parallelThirds: 0.3, leapRecovery: 0.1, perfectInterior: 0.15, repeatedNotes: 0.7, oscillation: 0.3);
	[0, 1].do {|seed|
		b.add(["x_relax_2v_s%".format(seed).asSymbol, \counterpoint, (melody: fux, voices: 2, ranges: [[9, 9]], seed: seed)]);
		b.add(["x_relax_3v_s%".format(seed).asSymbol, \counterpoint, (melody: fux, voices: 3, ranges: [[9, 9], [21, 21]], seed: seed)]);
		b.add(["x_odd_3v_s%".format(seed).asSymbol, \counterpoint, (melody: fux, voices: 3, rules: odd, seed: seed)]);
		b.add(["x_odd_4v_strict0_s%".format(seed).asSymbol, \counterpoint, (melody: fux, voices: 4, rules: odd, strictness: 0, seed: seed)]);
		b.add(["x_odd_hz_s%".format(seed).asSymbol, \harmonize, (melody: "E D C D E E E D D E G G E D C", voices: 4, rules: (progression: 0.3, stepwise: 0.3, contraryMotion: 0.7, omitFifth: 0.3, rootPosition: 0.7, spacing: 0.3), seed: seed)]);
		b.add(["x_odd_vl_s%".format(seed).asSymbol, \voicelead, (chords: [C(0, \M), C(9, \m), C(2, \m7), C(7, \M7), C(0, \M)], voices: 4, rules: (stepwise: 0.3, contraryMotion: 0.7, leapRecovery: 0.1, doubledThird: 0.3), seed: seed)]);
		b.add(["x_odd_cantus_s%".format(seed).asSymbol, \cantus, (length: 10, scale: \dorian, rules: (stepwise: 0.3, leapRecovery: 0.7, oscillation: 0.3, climax: 0.7), seed: seed, voices: 1)]);
	};
	b.asArray
};
(
	requests: battery.value ++ extras.value,
	// voices, cost (class and 17 digits), relaxed rules, rule evaluations by kind, search cap, planned cap
	line: {|name, r|
		r.isNil.if({ "%|REFUSED".format(name) }, {
			"%|%|% %|%|u% p% h%|%|%".format(name, r.voices.asCompileString, r.cost.class, r.cost.asFloat.asStringPrec(17),
				r.relaxed.asCompileString, r.ctx[\units][\unary], r.ctx[\units][\pair], r.ctx[\units][\hist],
				r.ctx[\searchCap], r.ctx[\plan] !? { "% %".format(r.ctx[\plan][\cap], r.ctx[\plan][\retried]) })
		})
	}
)
)
