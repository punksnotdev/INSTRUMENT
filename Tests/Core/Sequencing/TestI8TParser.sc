// Pure-language tests for I8TParser (no server).
TestI8TParser : UnitTest {

	vals {|str| ^I8TParser.parse(str)[0].collect {|e| e.val.asString } }

	// A14: text before the first "(" was cut one character short
	test_A14_textBeforeBracket_noSpace_keepsLastChar {
		this.assertEquals(this.vals("1(2 3)"), this.vals("1 (2 3)"), "\"1(2 3)\" == \"1 (2 3)\"");
		this.assertEquals(this.vals("1(2 3)").first, "1", "the leading 1 is kept");
	}

	test_A14_multiDigitBeforeBracket_isNotTruncated {
		this.assertEquals(this.vals("12(3 4)"), this.vals("12 (3 4)"), "\"12(3 4)\" == \"12 (3 4)\"");
		this.assertEquals(this.vals("12(3 4)").first, "12", "12 stays 12");
	}

	test_A14_spacedForm_unchanged {
		var v = this.vals("1 (2 3)");
		this.assertEquals(v.first, "1", "spaced form keeps the leading 1");
		this.assertEquals(v, ["1", "2", "3"], "bracket contents parsed (%)".format(v));
	}

	// R1: extra spaces before a bracket are rests and must survive
	test_A14_extraSpacesBeforeBracket_areRests {
		this.assertEquals(this.vals("1  (2 3)"), ["1", "r", "2", "3"], "\"1  (2 3)\" = 1 r 2 3");
		this.assertEquals(this.vals(" 1 (2 3)"), ["r", "1", "2", "3"], "\" 1 (2 3)\" = r 1 2 3");
		this.assertEquals(this.vals("C D E  (Dx2 Ex2):1/2x3").keep(4), ["C", "D", "E", "r"], "README example keeps its rest");
	}

	// B1 (highlight-plan audit, option 1, assumed pending Rodrigo): a string pattern keeps its
	// source, and every expanded event carries its index in the expanded list
	test_B1_patternKeepsSourceAndIdx {
		var str = "0 2 x2 4", pat = I8TPattern(str), idxs;
		this.assertEquals(pat.source, str, "source is the string as written");
		idxs = pat.pattern.collect {|e| e[\idx] };
		this.assertEquals(idxs.asArray, (0..(pat.pattern.size - 1)), "idx 0..n-1 in expanded order (%)".format(idxs));
		pat = I8TPattern("(1 2)x2 3%3/8");
		this.assert(pat.pattern.size > 3, "expansion produced events (%)".format(pat.pattern.size));
		this.assertEquals(pat.pattern.collect {|e| e[\idx] }.asArray, (0..(pat.pattern.size - 1)), "idx after x and % expansion");
		this.assertEquals(I8TPattern([1, 2]).source, nil, "array patterns have no source");
	}

	// R13 (Rodrigo, 2026-11-15): f/p/x are operators only after a digit or ")" (or in a run of
	// the same letter started there); kept after a note name for the documented "Dx2" forms.
	// Anywhere else they are letters of the value.
	test_R13_fpxOperatorsOnlyAfterDigitOrBracket {
		var evs = {|str| I8TParser.parse(str)[0] };
		var amps = {|str| evs.(str).collect {|e| e.amplitude } };
		this.assertEquals(this.vals("mixolydian"), ["mixolydian"], "x inside a word is a letter");
		this.assertEquals(this.vals("kickDeep lpf"), ["kickDeep", "lpf"], "p/f/x inside names are letters");
		this.assertEquals(amps.("kickDeep").first, 0.5, "no piano/forte read from a name (default amp)");
		this.assertEquals(this.vals("fx2 x2"), ["f", "f"], "fx2 is the note f twice (R38); a bare x2 is dropped (see test_bareOperatorStep)");
		this.assertEquals(this.vals("1x2 3"), ["1", "1", "3"], "x after a digit repeats");
		this.assertEquals(this.vals("(1 2)x2"), ["1", "2", "1", "2"], "x after ) repeats the group");
		this.assertEquals(this.vals("1xx"), ["1", "1"], "a run started after a digit");
		this.assert(amps.("1pp 1ff").first < 0.5 and: { amps.("1pp 1ff").last > 0.5 }, "pp/ff after a digit still set dynamics");
		this.assert(amps.("(1 2)ppp 3").first < 0.5, "ppp after ) still sets dynamics");
		this.assertEquals(this.vals("Dx2 Ebx2 C#x2"), ["D", "D", "Eb", "Eb", "C#", "C#"], "note names keep x (README forms)");
	}

	// R13 regression (review REJECT 2026-11-20, R34 minimal-safe): outside "after a digit or )",
	// every form keeps its 605d930 parse. Expected values below were measured on 605d930
	// (reviewer corpus dump c_before.tsv, 2026-11-20). Only true words change.
	test_R13_baseFormsKept {
		var evs = {|str| I8TParser.parse(str)[0] };
		var amps = {|str| evs.(str).collect {|e| e.amplitude.asFloat } };
		var c10 = 16.asAscii.asString, c12 = 18.asAscii.asString, c13 = 19.asAscii.asString;
		// a dynamic followed by a repeat (chained operators)
		[["1px2", ["1", "1"], \p], ["1fx2", ["1", "1"], \f], ["(1 2)px2", ["1", "2", "1", "2"], \p],
			["(1 2)fx3", ["1", "2", "1", "2", "1", "2"], \f], ["1pxx", ["1", "1"], \p],
			["C#px2", ["C#", "C#"], \p], ["1ppx2", ["1", "1"], \p]].do {|row|
			var a = amps.(row[0]);
			this.assertEquals(this.vals(row[0]), row[1], "% repeats (base)".format(row[0]));
			this.assert(a.every {|x| if( row[2] == \p, { x < 0.5 }, { x > 0.5 }) }, "% keeps its dynamic (%)".format(row[0], a));
		};
		this.assertEquals(evs.("1?x2").collect {|e| e.val[\probability].asString }, ["0.5", "0.5"], "1?x2 = two maybe(0.5) steps");
		// a value followed by an operator
		[["rx2", ["r", "r"]], ["1 rx3 2", ["1", "r", "r", "r", "2"]], ["Amx2", ["Am", "Am"]], ["Cmx2", ["Cm", "Cm"]],
			["IVx2", ["IV", "IV"]], ["I IVx V", ["I", "IV", "V"]], ["iix2", ["ii", "ii"]], ["2bx2", ["2b", "2b"]],
			["3#x2", ["3#", "3#"]], ["dx2", ["d", "d"]], ["cx2 dx2", ["c", "c", "d", "d"]], ["ax2", ["a", "a"]],
			["Ebp Bbff", ["Eb", "Bb"]], ["Ebx2:0.5", ["Eb", "Eb"]]].do {|row|
			this.assertEquals(this.vals(row[0]), row[1], "% as on 605d930".format(row[0]));
		};
		this.assert(evs.("rx2").every {|e| e.val.asString == "r" }, "rx2 is silent");
		// true words stay whole, at the default amplitude (the intended R13 change)
		// (fx, pfx, fp3 were here: only operator letters, so they are bare steps now, W2)
		["mixolydian", "kickDeep", "lpf", "Expected", "Drift", "off", "-rf", "i.g.amp", "f#m"].do {|w|
			this.assertEquals(this.vals(w), [w], "% is one value".format(w));
			this.assertEquals(amps.(w), [0.5], "% has no dynamic".format(w));
		};
		// the mask characters are invisible: raw \x10-\x13 in the input come back unchanged
		this.assertEquals(this.vals("1" ++ c10 ++ " 2"), ["1" ++ c10, "2"], "0x10 stays 0x10");
		this.assertEquals(this.vals("C" ++ c12), ["C" ++ c12], "0x12 stays 0x12");
		this.assertEquals(this.vals("a" ++ c13 ++ "b"), ["a" ++ c13 ++ "b"], "0x13 (escape) stays 0x13");
	}

	// Bare operator steps (coordinator ruling 2026-11-20, assumed pending Rodrigo): a spaced x, x2,
	// p or ff with no value before it is dropped as on 605d930, and one warning names it, once per
	// pattern string and logical time. Expected events measured on 605d930 (c_before.tsv).
	test_bareOperatorStep {
		var n0;
		[["0 2 x2 4", ["0", "2", "4"]], ["r x2", ["r"]], ["3 x 5", ["3", "5"]], ["0.5 x 1", ["0.5", "1"]],
			["1 x 1 x", ["1", "1"]], ["x x x", []], ["% x%", []], ["1 p 2 pp 3 ff", ["1", "2", "3"]]].do {|row|
			this.assertEquals(this.vals(row[0]), row[1], "% as on 605d930".format(row[0]));
		};
		this.assertEquals(this.vals("c f g"), ["c", "f", "g"], "a lone f is the note F (R38)");
		n0 = I8TParser.bareWarnCount;
		I8TParser.parse("0 2 x2 4 p");
		this.assertEquals(I8TParser.bareWarnCount, n0 + 1, "one warning for the pattern");
		this.assertEquals(I8TParser.lastBareWarning, "INSTRUMENT: 'x2', 'p' in \"0 2 x2 4 p\" is not a step (an operator needs a value before it): ignored", "the warning names the steps");
		I8TParser.parse("0 2 x2 4 p");
		this.assertEquals(I8TParser.bareWarnCount, n0 + 1, "not repeated for the same string at the same logical time");
		I8TParser.parse("1 2 3");
		this.assertEquals(I8TParser.bareWarnCount, n0 + 1, "no warning without a bare operator");
	}

	// R24 (P7): Euclid "+n" rotates the cycle left by n steps (Tidal euclidOff, Strudel's offset).
	// It used to be dropped silently: "(1)%3/8+2" played as "(1)%3/8".
	test_R24_euclidRotation {
		var plain = ["1", "r", "r", "1", "r", "r", "1", "r"];
		this.assertEquals(this.vals("(1)%3/8"), plain, "3/8 unrotated");
		this.assertEquals(this.vals("(1)%3/8+2"), plain.rotate(-2), "(1)%3/8+2 starts 2 steps later");
		this.assertEquals(this.vals("1%3/8+2"), plain.rotate(-2), "per-event form rotates too");
		this.assertEquals(this.vals("(1)%3/8+8"), plain, "+steps wraps to the start");
		this.assertEquals(I8TParser.parse("(1)%3/8+2")[0].collect(_.duration).sum, 1.0, "rotation keeps the total duration");
		this.assertEquals(I8TParser.euclideanSpec("5/8+3"), [5, 8, 3], "spec reader");
		this.assertEquals(I8TParser.euclideanSpec("5/8"), [5, 8, 0], "no rotation = 0");
	}

	// Phase 0 spike (measured 2026-11-20): shift filled the emptied steps with 0.0 (Array.shift),
	// which is not an event, so updateSequenceInfo threw on .duration.
	test_spike_shiftFillsWithRests {
		var pe = PatternEvent(I8TPattern("1 2 3 4"), (), \spikeShift), m, res, err;
		pe.shift(1);
		this.assert(pe.pattern.pattern.every(_.isKindOf(Event)), "every step is still an event");
		this.assertEquals(pe.pattern.pattern.collect {|e| e[\val].asString }, ["r", "1", "2", "3"], "shift(1): a rest first");
		this.assertEquals(pe.pattern.pattern.collect {|e| e[\duration] }.sum, 4, "total duration kept");
		pe = PatternEvent(I8TPattern("1 2 3 4"), (), \spikeShift);
		pe.shift(-1);
		this.assertEquals(pe.pattern.pattern.collect {|e| e[\val].asString }, ["2", "3", "4", "r"], "shift(-1): a rest last");
		// the live path: i.k.seq("...").shift(1) used to throw in updateSequenceInfo
		m = I8THeadless.makeMain;
		m.put(\k, I8TCrashPlayer(I8THeadless.synthDef(m, \test), main_: m).crashOn_(inf));
		#res, err = I8TGuard.run({ m[\k].seq("1 2 3 4").shift(1) });
		I8THeadless.disposeMain(m);
		this.assertEquals(err !? {|e| e.errorString }, nil, "i.k.seq(...).shift(1) does not throw");
	}

	// Review (2026-11-20): shift moved whole events, so uneven durations changed the loop length
	// ("1:2 2 3 4".shift(1) -> [2, 2, 1, 1], total 6) and shift(5) on 4 steps gave 5 events.
	// Values move, durations stay in their slots; |n| >= the step count gives all rests.
	test_shiftKeepsSlotsNonUniform {
		var mk = { PatternEvent(I8TPattern("1:2 2 3 4"), (), \revShift2) };
		var look = {|pe| [pe.pattern.pattern.collect {|e| e[\val].asString }, pe.pattern.pattern.collect {|e| e[\duration].asFloat }] };
		var pe;
		pe = mk.value; pe.shift(1);
		this.assertEquals(look.(pe), [["r", "1", "2", "3"], [2.0, 1.0, 1.0, 1.0]], "shift(1): values move, durations stay");
		pe = mk.value; pe.shift(-1);
		this.assertEquals(look.(pe), [["2", "3", "4", "r"], [2.0, 1.0, 1.0, 1.0]], "shift(-1): values move, durations stay");
		pe = mk.value; pe.shift(5);
		this.assertEquals(look.(pe), [["r", "r", "r", "r"], [2.0, 1.0, 1.0, 1.0]], "shift(5) on 4 steps: 4 rests, same slots");
		pe = mk.value; pe.shift(-4);
		this.assertEquals(look.(pe)[0], ["r", "r", "r", "r"], "shift(-4) on 4 steps: 4 rests");
		pe = mk.value; pe.shift(0);
		this.assertEquals(look.(pe), [["1", "2", "3", "4"], [2.0, 1.0, 1.0, 1.0]], "shift(0) unchanged");
	}

	// Review (2026-11-20): 605d930 moved chord arrays ([0,4,7] by 2 -> [2,6,9]); the prIsNumeric
	// check of 7aaa052 left them unmoved. Chords move per element; 7aaa052's fixes stay.
	test_transportMovesChordArrays {
		var pe = PatternEvent(I8TPattern([[0, 4, 7], [2, 5, 9], [0, \r], "3b", \r, "C", 0, "0.5"]), (), \revTransport), vals;
		pe.transport(2, \note);
		vals = pe.pattern.pattern.collect {|e| e[\val] };
		this.assertEquals(vals[0], [2, 6, 9], "[0,4,7] by 2 -> [2,6,9] (as on 605d930)");
		this.assertEquals(vals[1], [4, 7, 11], "[2,5,9] by 2 -> [4,7,11] (as on 605d930)");
		this.assertEquals(vals[2], [2, \r], "a rest inside a chord stays a rest");
		this.assertEquals(vals.copyRange(3, 5), [5.0, \r, "C"], "3b moves to 5.0 as on 25e98a1 (\\note drops the accidental); rests and note names stay");
		this.assertEquals(vals.copyRange(6, 7), [2.0, 2.5], "0 and 0.5 move (7aaa052)");
	}

	// W5 (d): base 25e98a1 moved a Symbol whose asInteger != 0 ('5', '3'); 7aaa052's numeric
	// check took Strings only, so Symbol values stopped moving. Symbols move by their string,
	// with the same rule as Strings: '0' and '0.5' move, '3b', note names and rests stay.
	test_W5_transportMovesNumericSymbols {
		var pe = PatternEvent(I8TPattern([\5, \3, \0, '0.5', '3b', \C, \r, "5"]), (), \w5Transport), vals;
		pe.transport(2, \note);
		vals = pe.pattern.pattern.collect {|e| e[\val] };
		this.assertEquals(vals.keep(4), [7.0, 5.0, 2.0, 2.5], "'5' '3' '0' '0.5' move by 2 ('5','3' as on 25e98a1)");
		this.assertEquals(vals.copyRange(4, 6), [5.0, \C, \r], "'3b' moves to 5.0 as on 25e98a1; note names and rests stay");
		this.assertEquals(vals[7], 7.0, "a numeric String still moves");
	}

	// Review of fddf9e8 (LOW 4): in a \note pattern a degree with accidentals moves by its number, as
	// on 25e98a1 ("3b" by 2 -> 5.0; \note ignores the accidental). 7aaa052 had left it unmoved. The
	// grammar is I8TScale.parseDegree's (sign, decimal, accidentals). \degree keeps the accidental.
	test_review_transportMovesDegreesInNotePatterns {
		var pe = PatternEvent(I8TPattern(["3b", '3b', "-3b", "0.5#", "6bb", "+2#", "C", \r, "3bx"]), (), \revTransportDeg), vals;
		pe.transport(2, \note);
		vals = pe.pattern.pattern.collect {|e| e[\val] };
		this.assertEquals(vals.keep(6), [5.0, 5.0, -1.0, 2.5, 8.0, 4.0], "3b '3b' -3b 0.5# 6bb +2# move by their number (as on 25e98a1)");
		this.assertEquals(vals.drop(6), ["C", \r, "3bx"], "note names, rests and junk stay");
		pe = PatternEvent(I8TPattern(["3b", "3"]), (), \revTransportDeg2);
		pe.transport(2, \degree);
		this.assertEquals(pe.pattern.pattern.collect {|e| e[\val] }, ["5b", "5"], "\\degree keeps the accidental (unchanged branch, as on 25e98a1)");
	}

	// Phase 0 spike (measured 2026-11-20): transport compared vals with === "0" (identity), so
	// a parsed "0" (and "0.5": asInteger 0) was never moved.
	test_spike_transportMovesZero {
		var pe = PatternEvent(I8TPattern("0 0.5 2 r C"), (), \spikeTransport), vals;
		pe.transport(2, \note);
		vals = pe.pattern.pattern.collect {|e| e[\val] };
		this.assertEquals(vals.keep(3), [2.0, 2.5, 4.0], "0, 0.5 and 2 move by 2");
		this.assertEquals(vals[3].asString, "r", "rests stay");
		this.assertEquals(vals[4], "C", "note names stay (unchanged behaviour)");
	}

	// ------------------------------------------------------------ W2 / W3 / W10 (review REJECT of 5ddace2)
	// the parse of `str` under the 605d930 step rule (no R13 masking): the oracle for the forms that
	// must keep their base meaning
	baseParse {|str|
		var res;
		I8TParser.baseStepRule = true;
		res = I8TParser.parse(str);
		I8TParser.baseStepRule = false;
		^res
	}

	canon {|x|
		^case
		{ x.isKindOf(Dictionary) } {
			"(" ++ x.keys.asArray.collect(_.asString).sort.reject {|k| k == "idx" }.collect {|k|
				k ++ ":" ++ this.canon(x[x.keys.detect {|kk| kk.asString == k }])
			}.join(",") ++ ")"
		}
		{ x.isString } { x.asCompileString }
		{ x.isKindOf(SequenceableCollection) } { "[" ++ x.asArray.collect {|e| this.canon(e) }.join(",") ++ "]" }
		{ x.asCompileString }
	}

	// R1 / W2: a step of operator text only (mixed runs too) is dropped as on 605d930, one warning
	// for the pattern. On 5ddace2 "0 px2 4" played 0 p p 4.
	test_W2_mixedBareStepsDropped {
		var n0;
		["px2", "ppx3", "x2p", "xp", "pf", "pfx", "x2ff", "ffx3", "pxx", "ff", "fff", "ffp", "x2"].do {|b|
			this.assertEquals(this.vals("0 % 4".format(b)), ["0", "4"], "\"0 % 4\" = 0 4 (bare step dropped)".format(b));
			this.assertEquals(this.vals(b), [], "\"%\" alone = nothing".format(b));
			this.assertEquals(this.vals("(0 % 4)".format(b)), ["0", "4"], "inside a group too (%)".format(b));
		};
		["p|2", "x2?0.5"].do {|str|
			this.assertEquals(this.canon(I8TParser.parse(str)[0]), this.canon(this.baseParse(str)[0]), "% as on 605d930".format(str));
		};
		n0 = I8TParser.bareWarnCount;
		I8TParser.parse("0 px2 4 xp pf");
		this.assertEquals(I8TParser.bareWarnCount, n0 + 1, "one warning for the pattern");
		this.assertEquals(I8TParser.lastBareWarning,
			"INSTRUMENT: 'px2', 'xp', 'pf' in \"0 px2 4 xp pf\" is not a step (an operator needs a value before it): ignored",
			"the warning names every bare step");
	}

	// R2 / W3 / W10: a complete musical value keeps both its pitch and its operator, as on 605d930.
	// The whole class: lower-case notes and romans, applied and suffixed romans, double
	// accidentals, comma chords. On 5ddace2 these became one value (playing C) at amp 0.5.
	// Expected values measured on 25e98a1 (base dump x_25e98a1.tsv, 2026-11-21).
	test_W3_musicalValueKeepsOperator {
		var evs = {|str| I8TParser.parse(str)[0] };
		[["iip", "ii", 0.1], ["ivp", "iv", 0.1], ["viip", "vii", 0.1], ["cmp", "cm", 0.1], ["amp", "am", 0.1],
			["dp", "d", 0.1], ["gp", "g", 0.1], ["ap", "a", 0.1], ["ef", "e", 0.9], ["ebp", "eb", 0.1], ["bbp", "bb", 0.1],
			["V7/Vp", "V7/V", 0.1], ["viiop", "viio", 0.1], ["V+p", "V+", 0.1], ["bbVIIp", "bbVII", 0.1], ["6bbp", "6bb", 0.1],
			["C,E,Gp", "C,E,G", 0.1], ["c,e,gp", "c,e,g", 0.1], ["I^1p", "I^1", 0.1], ["viio7/iip", "viio7/ii", 0.1],
			["Dp", "D", 0.1], ["Ebff", "Eb", 0.9], ["iiff", "ii", 0.9], ["F#p", "F#", 0.1], ["3f", "3", 0.9]].do {|row|
			var e = evs.(row[0]);
			this.assertEquals(e.collect {|x| x.val.asString }, [row[1]], "% keeps the value %".format(row[0], row[1]));
			this.assertEquals(e.collect {|x| x.amplitude.asFloat.round(0.001) }, [row[2]], "% keeps its dynamic".format(row[0]));
		};
		// f#p: the base dropped it (a step starting with f); its value is the note f# (W13 makes it F#)
		this.assertEquals(evs.("f#p").collect {|x| [x.val.asString, x.amplitude.asFloat.round(0.001)] }, [["f#", 0.1]], "f#p = f# piano");
		[["iix2", "ii"], ["V7/Vx2", "V7/V"], ["C,E,Gx2", "C,E,G"], ["6bbx2", "6bb"], ["Dx2", "D"], ["IVx", "IV", 1]].do {|row|
			this.assertEquals(this.vals(row[0]), row[1] ! (row[2] ? 2), "% repeats".format(row[0]));
		};
		// a name is not a musical value: it stays whole (R39); a dynamic on it is written (kick)ff
		["kickff", "clap", "clapx2", "kickx2", "camp", "kickDeep", "lpf"].do {|w|
			this.assertEquals(this.vals(w), [w], "% is one word".format(w));
			this.assertEquals(evs.(w).collect {|x| x.amplitude.asFloat }, [0.5], "% has no dynamic".format(w));
		};
		this.assertEquals(evs.("(kick)ff").collect {|x| [x.val.asString, x.amplitude.asFloat.round(0.001)] }, [["kick", 0.9]], "(kick)ff");
		this.assertEquals(this.vals("(clap)x2"), ["clap", "clap"], "(clap)x2");
		this.assertEquals(this.vals("4x4kick"), ["4x4kick"], "L3: after a digit only when the rest is operator text");
		// review of fddf9e8 (BLOCKER, R2 class): a degree with a sign or a decimal is a musical value,
		// with I8TScale.parseDegree's grammar; on fddf9e8 "-3bp" was the word "-3bp" at 0.5
		[["-3bp", "-3b", 0.1], ["-3bff", "-3b", 0.9], ["-1bff", "-1b", 0.9], ["1.5bp", "1.5b", 0.1], ["1.5bff", "1.5b", 0.9],
			["+2#p", "+2#", 0.1], ["+2#ff", "+2#", 0.9], ["0.5#p", "0.5#", 0.1], ["-2bbf", "-2bb", 0.9],
			["0,-3bp", "0,-3b", 0.1], ["-3b,0,2p", "-3b,0,2", 0.1], ["1.5b,+2#ff", "1.5b,+2#", 0.9]].do {|row|
			var e = evs.(row[0]);
			this.assertEquals(e.collect {|x| x.val.asString }, [row[1]], "% keeps the value %".format(row[0], row[1]));
			this.assertEquals(e.collect {|x| x.amplitude.asFloat.round(0.001) }, [row[2]], "% keeps its dynamic".format(row[0]));
		};
		[["-3bx2", "-3b"], ["1.5bx2", "1.5b"], ["+2#x2", "+2#"], ["0.5#x2", "0.5#"], ["0,-3bx2", "0,-3b"]].do {|row|
			var n0 = I8TParser.wordRepeatWarnCount;
			this.assertEquals(this.vals(row[0] ++ " w3"), [row[1], row[1], "w3"], "% repeats".format(row[0]));
			this.assertEquals(I8TParser.wordRepeatWarnCount, n0, "% gets no R40 warning".format(row[0]));
		};
		["-3bp", "1.5bff", "+2#x2", "0,-3bp"].do {|str|
			this.assertEquals(this.canon(I8TParser.parse(str)[0]), this.canon(this.baseParse(str)[0]), "% as on 605d930".format(str));
		};
	}

	// W10 / spec T2: the step matrix (spec 6.1, matrix.py) restricted to the musical value classes.
	// Every cell must parse exactly as under the 605d930 step rule: values x tails x contexts.
	// (Words, and steps reading as the note f, are the intended R13 / R38 classes, not here.)
	test_W10_stepMatrixMusicalValuesAsBase {
		var values = ["1", "10", "1.5", "-3", "0", "2b", "3#", "6bb", "-3b", "1.5b", "+2#", "0.5#", "-1bb", "0,-3b", "1.5b,+2#", "r", "C", "Eb", "F#", "C4", "F", "D", "A",
			"c", "eb", "c4", "d", "a", "e", "g", "b", "bb", "Am", "Cmaj7", "C#m7", "Dsus4", "F#m", "am", "cm", "c#m7", "dm",
			"IV", "V7", "bVII", "bbVII", "I", "V7/V", "IVmaj7", "V+", "I^1", "ii", "iv", "vi", "vii", "iio", "viio", "v7/v",
			"viio7/ii", "0,4,7", "C,E,G", "c,e,g", "C,Eb,G,Bb", ""];
		var tails = ["", "p", "pp", "ppp", "f", "ff", "fff", "x", "xx", "x2", "x3", "p2", "f2", "px2", "ppx2", "fx2", "ffx3",
			"x2p", "x2ff", "xp", "pf", "fp", "pfx", "pxx", ":2", ":1/2", "p:2", "x2:2", ":2p", ":2x2", "?", "?0.5", "?x2", "p?",
			"|2", "|f", "x2|2", "<", "<<", ">", "p<", "%3/8", "%3/8+2", "p%3/8", "*0.5", "p*0.5"];
		var ctx = ["%", "0 % 4", "(0 % 4)", "(0 4)x2 % 4"], n = 0, bad = List.new;
		values.do {|v|
			// a bare tail that reads as the note f (f, f2, fx2, fp, "f?0.5") is R38's class, not the base
			tails.reject {|t| v.isEmpty and: { I8TParser.prIsNoteFStep(t) } }.do {|t|
				ctx.do {|c|
					var str = c.format(v ++ t), a, b, ea, eb;
					#a, ea = I8TGuard.run({ this.canon(I8TParser.parse(str)[0]) });
					#b, eb = I8TGuard.run({ this.canon(this.baseParse(str)[0]) });
					I8TParser.baseStepRule = false;
					if( ea.notNil ) { a = "ERROR" }; if( eb.notNil ) { b = "ERROR" };
					n = n + 1;
					if( a != b ) { bad.add(str) };
				};
			};
		};
		this.assertEquals(bad.size, 0, "% matrix strings parse as under the base step rule (first differing: %)".format(n, bad.keep(8)));
	}

	// Review of fddf9e8: the reviewer's degree set (w3/gen_extra.py, 5,208 strings: musical values
	// incl. signed and decimal degrees x tails x contexts) parses as under the 605d930 step rule.
	// Excluded, as the intended classes: values starting with f (R38/W13: fm, f#m, fm7), and words.
	test_W10_reviewerDegreeSetAsBase {
		var vals = ["V+", "bbVII", "6bb", "viio", "viio7", "iiø7", "iiø", "I^1", "V7sus4", "Vsus4", "IV7", "bIII", "#iv", "iv6", "V9", "IVM",
			"IVmaj7", "V7/ii", "viio7/ii", "V7/V", "v7/v", "I,V", "ii,V", "C#,E,G#", "eb,g,bb", "C,E,G", "Eb4", "C-1", "c-1", "C10", "bb3",
			"#4", "b3", "2##", "-3b", "Am7", "C7sus4", "Cm7b5", "Cadd9", "Bbm7", "F#m7", "fm", "f#m", "fm7", "Fm", "dm", "am", "cm", "ii",
			"iii", "vi", "vii", "d", "g", "e", "b", "eb", "ab", "r", "0", "1.5", "-3"];
		var tails = ["", "p", "pp", "f", "ff", "fff", "x", "x2", "px2", "fx2", "ffx3", "x2p", "pf", "fp", "p?", "p:2", ":2p", "p<",
			"p%3/8", "?x2", "|2"];
		var ctx = ["%", "0 % 4", "(% 4)x2", "(0 4) %"], seen = Set.new, n = 0, bad = List.new;
		vals.reject {|v| v.first == $f }.do {|v|
			tails.do {|t|
				ctx.do {|c|
					var str = c.format(v ++ t), a, b, ea, eb;
					if( seen.includes(str).not ) {
						seen.add(str);
						#a, ea = I8TGuard.run({ this.canon(I8TParser.parse(str)[0]) });
						#b, eb = I8TGuard.run({ this.canon(this.baseParse(str)[0]) });
						I8TParser.baseStepRule = false;
						if( ea.notNil ) { a = "ERROR" }; if( eb.notNil ) { b = "ERROR" };
						n = n + 1;
						if( a != b ) { bad.add(str) };
					};
				};
			};
		};
		this.assertEquals(bad.size, 0, "% degree-set strings parse as under the base step rule (first differing: %)".format(n, bad.keep(8)));
	}

	// R38 (Rodrigo, 2026-11-21): "3f" = step 3 played stronger; "3 f" = step 3, then the note F.
	// A spaced step that reads as the note f is F: f, f2 (F in octave 2, like c2), fx2 (F twice),
	// fp (F piano), "f?0.5" (F maybe). ff and fff stay bare dynamics (dropped, one warning).
	test_R38_loneFIsTheNoteF {
		var evs = {|str| I8TParser.parse(str)[0] };
		var look = {|str| evs.(str).collect {|e| [e.val.asString, e.amplitude.asFloat.round(0.001)] } };
		var n0;
		this.assertEquals(look.("3f"), [["3", 0.9]], "3f = 3, stronger");
		this.assertEquals(look.("3 f"), [["3", 0.5], ["f", 0.5]], "3 f = 3 then the note F");
		this.assertEquals(this.vals("0 f 4"), ["0", "f", "4"], "a spaced lone f is a step");
		this.assertEquals(this.vals("f2 c2"), ["f2", "c2"], "f2 is the note F2, like c2");
		this.assertEquals(this.vals("fx2"), ["f", "f"], "fx2 = F twice");
		this.assertEquals(look.("fp"), [["f", 0.1]], "fp = F piano");
		this.assertEquals(look.("fpp 1p"), [["f", 0.1], ["1", 0.3]], "fpp = F pianissimo");
		this.assertEquals(look.("f#p"), [["f#", 0.1]], "f#p = F# piano");
		this.assertEquals(evs.("f?0.5").collect {|e| [e.val[\val].asString, e.val[\probability].asString] }, [["f", "0.5"]], "f?0.5 = maybe F");
		this.assertEquals(this.vals("0 ff 4 fff"), ["0", "4"], "ff and fff stay bare dynamics, dropped");
		n0 = I8TParser.bareWarnCount;
		I8TParser.parse("c f g f2");
		this.assertEquals(I8TParser.bareWarnCount, n0, "no bare-step warning for the note F");
		this.assertEquals(I8TScale.parseNote("f"), 5, "the value layer plays f as F");
		// review of fddf9e8 (LOW 3): f-1 is F in octave -1, like c-1 (it was dropped as a bare step)
		n0 = I8TParser.bareWarnCount;
		this.assertEquals(this.vals("f-1 c-1 fb-1"), ["f-1", "c-1", "fb-1"], "f-1 and fb-1 are notes, like c-1");
		this.assertEquals(look.("f-1p"), [["f-1", 0.1]], "f-1p = F-1 piano");
		this.assertEquals(this.vals("f#-1x2"), ["f#-1", "f#-1"], "f#-1x2 = F#-1 twice");
		this.assertEquals(I8TParser.bareWarnCount, n0, "no bare-step warning for f-1");
		// (the value layer gives each its own octave: test_noteOctavesReachTheValueLayer)
		// "1|f": the f after | stays a dynamic, as on the base (interim default, review of fddf9e8)
		this.assertEquals(this.canon(I8TParser.parse("1|f")[0]), this.canon(this.baseParse("1|f")[0]), "1|f as on 605d930");
	}

	// oct lane (2026-11-21): the octaves the parser keeps on a note reach the value layer.
	// Before, I8TScale.parseNote played c-1, f-1, fb-1 and f#-1 as C (0) and C10 as octave 0.
	test_noteOctavesReachTheValueLayer {
		var vals = this.vals("f-1 c-1 fb-1 f#-1 C10 c3 c4 c5");
		this.assertEquals(vals, ["f-1", "c-1", "fb-1", "f#-1", "C10", "c3", "c4", "c5"], "the parser keeps each note whole");
		this.assertEquals(vals.collect {|v| I8TScale.parseNote(v) }, [-55, -60, -56, -54, 72, -12, 0, 12],
			"each plays in its own octave (c4 = 0, 12 per octave)");
	}

	// R40 (Rodrigo, 2026-11-21): "clapx2" is the unknown name clapx2: one warning (R7 style) that
	// suggests (clap)x2. A repeat on a word is written (clap)x2; note names still repeat (Dx2).
	test_R40_wordRepeatIsOneNameAndWarns {
		var n0;
		// strings no other test parses: the warning is deduplicated per string and logical time
		n0 = I8TParser.wordRepeatWarnCount;
		this.assertEquals(this.vals("clapx2 r40"), ["clapx2", "r40"], "clapx2 is one name");
		this.assertEquals(I8TParser.wordRepeatWarnCount, n0 + 1, "one warning");
		this.assertEquals(I8TParser.lastWordRepeatWarning,
			"INSTRUMENT: \"clapx2\" in \"clapx2 r40\" is one name, not a repeat: a repeat on a word is written (clap)x2",
			"the warning suggests (clap)x2");
		I8TParser.parse("clapx2 r40");
		this.assertEquals(I8TParser.wordRepeatWarnCount, n0 + 1, "not repeated for the same string at the same logical time");
		I8TParser.parse("rimx2 1 hatx3");
		this.assertEquals(I8TParser.wordRepeatWarnCount, n0 + 2, "one warning per pattern");
		this.assertEquals(I8TParser.lastWordRepeatWarning,
			"INSTRUMENT: \"rimx2\", \"hatx3\" in \"rimx2 1 hatx3\" are one name, not a repeat: a repeat on a word is written (rim)x2, (hat)x3",
			"every word named, with its bracket form");
		this.assertEquals(this.vals("(clap)x2"), ["clap", "clap"], "(clap)x2 repeats the word");
		n0 = I8TParser.wordRepeatWarnCount;
		[["Dx2", ["D", "D"]], ["dx2", ["d", "d"]], ["Ebx3", ["Eb", "Eb", "Eb"]], ["iix2", ["ii", "ii"]], ["rx2", ["r", "r"]],
			["1x2", ["1", "1"]], ["(Dx2 Gx2)x2", ["D", "D", "G", "G", "D", "D", "G", "G"]], ["clap kickDeep 4x4kick", ["clap", "kickDeep", "4x4kick"]]].do {|row|
			this.assertEquals(this.vals(row[0]), row[1], "% as before".format(row[0]));
		};
		this.assertEquals(I8TParser.wordRepeatWarnCount, n0, "no R40 warning for note names, numbers or plain words");
		// review of fddf9e8: a word repeat followed by more operator text warns too
		I8TParser.parse("kickx2p r40b");
		this.assertEquals(I8TParser.wordRepeatWarnCount, n0 + 1, "kickx2p warns");
		this.assertEquals(I8TParser.lastWordRepeatWarning,
			"INSTRUMENT: \"kickx2p\" in \"kickx2p r40b\" is one name, not a repeat: a repeat on a word is written (kick)x2p",
			"the suggestion keeps the whole operator text");
	}

	// R39 (Rodrigo, 2026-11-21): a word stays whole; a dynamic on a name is written (kick)ff
	test_R39_dynamicOnANameIsBracketed {
		var look = {|str| I8TParser.parse(str)[0].collect {|e| [e.val.asString, e.amplitude.asFloat.round(0.001)] } };
		this.assertEquals(look.("kickff"), [["kickff", 0.5]], "kickff is one word, no dynamic");
		this.assertEquals(look.("(kick)ff"), [["kick", 0.9]], "(kick)ff = kick, forte");
		this.assertEquals(look.("(kick)p"), [["kick", 0.1]], "(kick)p = kick, piano");
		this.assertEquals(look.("(kick)ff snare"), [["kick", 0.9], ["snare", 0.5]], "only the bracket gets the dynamic");
		this.assertEquals(look.("(kick snare)pp"), [["kick", 0.1], ["snare", 0.1]], "a dynamic on a group of names");
		this.assertEquals(look.("(kick)ffx2"), [["kick", 0.9], ["kick", 0.9]], "(kick)ffx2 = kick forte twice");
	}

	// Interim default (reviewer rec on fddf9e8, pending Rodrigo): a word ending in a doubled dynamic
	// stays one name (R39) and gets one warning suggesting the bracket. A p or f + count at the end
	// is quiet: real sound names end that way (clap1, clap2; review of 8951070).
	test_R39_wordDynamicWarns {
		var look = {|str| I8TParser.parse(str)[0].collect {|e| [e.val.asString, e.amplitude.asFloat.round(0.001)] } };
		var n0 = I8TParser.wordDynamicWarnCount;
		this.assertEquals(look.("kickff r39"), [["kickff", 0.5], ["r39", 0.5]], "kickff is still one word, no dynamic");
		this.assertEquals(I8TParser.wordDynamicWarnCount, n0 + 1, "kickff warns");
		this.assertEquals(I8TParser.lastWordDynamicWarning,
			"INSTRUMENT: \"kickff\" in \"kickff r39\" is one name, not a dynamic: a dynamic on a word is written (kick)ff",
			"the warning suggests (kick)ff");
		I8TParser.parse("snarepp 1 hatfff");
		this.assertEquals(I8TParser.wordDynamicWarnCount, n0 + 2, "one warning per pattern");
		this.assertEquals(I8TParser.lastWordDynamicWarning,
			"INSTRUMENT: \"snarepp\", \"hatfff\" in \"snarepp 1 hatfff\" are one name, not a dynamic: a dynamic on a word is written (snare)pp, (hat)fff",
			"every word named once, with its bracket form");
		n0 = I8TParser.wordDynamicWarnCount;
		this.assertEquals(this.vals("clap1 clap2 kickp2 r39c"), ["clap1", "clap2", "kickp2", "r39c"], "clap1, clap2, kickp2 parse whole");
		this.assertEquals(I8TParser.wordDynamicWarnCount, n0, "clap1, clap2, kickp2: no warning (p or f + count is a name)");
		n0 = I8TParser.wordDynamicWarnCount;
		I8TParser.parse("clap lpf hpf kick perc snap (kick)ff Dff iiff 3ff -3bff clapx2 r39b");
		this.assertEquals(I8TParser.wordDynamicWarnCount, n0, "words with a single p or f, brackets and musical values stay quiet");
	}

	// Review of 8951070: every sound name in the tree (the SynthDef files under Sounds/SynthDefs,
	// globbed at test time so new sounds are covered) parses whole, alone and between steps, with
	// no R39 and no R40 warning. The failure message lists the names that break.
	test_R39_R40_soundNamesStayQuiet {
		var root = this.class.filenameSymbol.asString.dirname.dirname.dirname.dirname;
		var names = (0..4).collect {|d| var pat = "*.scd"; d.do { pat = "*/" ++ pat }; (root ++ "/Sounds/SynthDefs/" ++ pat).pathMatch }.flatten(1)
			.collect {|p| PathName(p).fileNameWithoutExtension }.asSet.asArray.sort;
		var broken = List.new, warned = List.new;
		this.assert(names.size > 50, "found % sound names under Sounds/SynthDefs".format(names.size));
		names.do {|n|
			var r39 = I8TParser.wordDynamicWarnCount, r40 = I8TParser.wordRepeatWarnCount;
			if( this.vals(n) != [n] or: { this.vals("0 % 4 sweep".format(n)) != ["0", n, "4", "sweep"] } ) { broken.add(n) };
			if( I8TParser.wordDynamicWarnCount != r39 ) { warned.add(n ++ " (R39)") };
			if( I8TParser.wordRepeatWarnCount != r40 ) { warned.add(n ++ " (R40)") };
		};
		this.assertEquals(broken.asArray, [], "every sound name parses whole (% names)".format(names.size));
		this.assertEquals(warned.asArray, [], "no sound name warns (% names)".format(names.size));
	}

	// ------------------------------------------------------------ A9 (spec 5 A9, T4: no input throws)
	// The 40 strings of the golden corpus @0f8ccb4 that threw 'split' not understood (its README,
	// "Strings that throw"): an operator's one-character operand is a Char, and a lone "/" ("1:/",
	// "x/", "6?/") was split as a fraction. (The 41st string that threw there, an empty-group
	// Euclid, is a different fault.)
	a9Golden {
		^[
			"/* /* */ try */ x", "/* a */ try { }", "p/f/x inside names are letters", " 0+x?xp:/ ", " 8</?9|.", " <9a(|%21x/",
			" E*(f 6| ?fx/", " f0I,|/ *5>*<", " p/", " x <   %#ip*/", "( >/ 1i", ") a36(>/", "),3a9  E32|/ p", "):/?10x",
			")I%k<3:>x/", ")b#*/>0+*3|3:E", ")rf< f/  ", "-98>/", "4#)>/", "53 ff)p/**51)", "6?/", "8I p/", ":,V </:x(* p",
			":/  ) ", "</>p24(<62:<", ">?xp/ 2+   4.", "?/ 2V)f(/C( p:", "?/ ffxb", "?03<:p/", "?1</>%", "?m(< ||f/:k0(",
			"I,: ?/(6r)2 :i", "b?/", "f/ x,", "f>Ip(b>< 1b|/>", "fa(?>app|f/ + ", "i/fiI 1|/", "p-)</ ", "p/|- x510, 3 ",
			"x/"
		]
	}

	// the canonical events and lastDuration of `str`, or "ERROR ..." when the parse throws
	guardedCanon {|str|
		var res, err;
		#res, err = I8TGuard.run({ this.canon(I8TParser.parse(str)) });
		^if( err.notNil, { "ERROR " ++ err.errorString }, { res })
	}

	// A9: none of the 40 throws. A lone "/" holds no number, so the operator keeps the default it
	// has with no operand ("1:/" = "1:", "6?/" = "6?" = maybe 0.5), in a step and after ")".
	test_A9_loneSlashOperandDoesNotThrow {
		this.a9Golden.do {|str|
			var got = this.guardedCanon(str);
			this.assert(got.beginsWith("ERROR").not, "% parses without throwing (%)".format(str.asCompileString, got.keep(100)));
		};
		[["1:/", "1:"], ["1?/", "1?"], ["1x/", "1x"], ["1p/", "1p"], ["1f/", "1f"], ["1*/", "1*"], ["1</", "1<"],
			["1>/", "1>"], ["1|/", "1|"], ["0 1:/ 2", "0 1: 2"], ["1 :/ 2", "1 : 2"], ["(1 2):/", "(1 2):"],
			["(1 2)?/ 3", "(1 2)? 3"], ["(1 2)x/ 3", "(1 2)x 3"]].do {|pair|
			this.assertEquals(this.guardedCanon(pair[0]), this.guardedCanon(pair[1]),
				"% parses as % (a lone / is no operand)".format(pair[0].quote, pair[1].quote));
		};
		this.assertEquals(I8TGuard.run({ I8TParser.parse("6?/")[0].collect {|e| e.val[\probability] }.asArray })[0], ["0.5"],
			"6?/ is maybe 0.5");
		// untouched: a longer operand with a "/" still divides, and "%" keeps its "/" (expected values
		// measured on 0f8ccb4: golden corpus.jsonl)
		this.assertEquals(I8TParser.parse("1:1/0")[0].collect(_.duration).asArray, ["inf"], "1:1/0 as on 0f8ccb4");
		this.assertEquals(I8TParser.parse("1 :1/4 1x3 ")[0].collect {|e| e.duration.asString }.asArray,
			["1", "0.25", "0.25", "0.25", "0.25"], "1 :1/4 1x3 as on 0f8ccb4");
		this.assertEquals(I8TParser.parse("1xx  :1/3 1x3")[0].collect {|e| e.duration.asString }.asArray,
			["1", "1", "1", "0.33333333333333", "0.33333333333333", "0.33333333333333"], "1xx  :1/3 1x3 as on 0f8ccb4");
		this.assertEquals(this.vals("1%3/8").asArray, ["1", "r", "r", "1", "r", "r", "1", "r"], "1%3/8 as on 0f8ccb4");
	}

	// A9, R7 (warn, never throw): one warning per pattern string and logical time names every
	// operator that had a lone "/". Nothing is posted where nothing threw. The strings are unique
	// to this test (a9 suffix): the warning is posted once per string and logical time, and the
	// other tests run at the same logical time.
	test_A9_loneSlashOperandWarnsOnce {
		var n0 = I8TParser.slashWarnCount, quiet;
		I8TParser.parse("0 1:/ a9");
		this.assertEquals(I8TParser.slashWarnCount, n0 + 1, "one warning for the pattern");
		this.assertEquals(I8TParser.lastSlashWarning,
			"INSTRUMENT: ':/' in \"0 1:/ a9\": a '/' alone is not a value, so it is ignored (a fraction is written 1/2)",
			"the warning names the operator");
		I8TParser.parse("0 1:/ a9");
		this.assertEquals(I8TParser.slashWarnCount, n0 + 1, "not repeated for the same string at the same logical time");
		I8TParser.parse("1?/ 2x/ 3:/ 4:/ a9b");
		this.assertEquals(I8TParser.slashWarnCount, n0 + 2, "one warning per pattern");
		this.assertEquals(I8TParser.lastSlashWarning,
			"INSTRUMENT: '?/', 'x/', ':/' in \"1?/ 2x/ 3:/ 4:/ a9b\": a '/' alone is not a value, so it is ignored (a fraction is written 1/2)",
			"every operator named once, in order");
		I8TParser.parse("(1 2):/ a9c");
		this.assertEquals(I8TParser.slashWarnCount, n0 + 3, "after a group too");
		this.a9Golden.do {|str|
			var n = I8TParser.slashWarnCount;
			I8TGuard.run({ I8TParser.parse(str ++ " a9g") });
			this.assertEquals(I8TParser.slashWarnCount, n + 1, "% warns once".format((str ++ " a9g").asCompileString));
		};
		quiet = I8TParser.slashWarnCount;
		["1:1/2 a9q", "1:1/0 a9q", "1:a/b a9q", "(1 2):1/4 a9q", "1%3/8 a9q", "1%/ a9q", "1/ 2 a9q", "V7/V a9q", "0 1: 2? a9q"].do {|str|
			I8TGuard.run({ I8TParser.parse(str) });
		};
		this.assertEquals(I8TParser.slashWarnCount, quiet, "no warning for a / in a longer operand, after %, in a value, or without /");
		// each parse starts clean: an operand read outside parse (I8THlTokenizer calls extractParameters
		// directly) is not reported by the next parse
		I8TParser.extractParameters("1:/");
		I8TParser.parse("1 2 a9r");
		this.assertEquals(I8TParser.slashWarnCount, quiet, "a / read outside parse is not reported by the next parse");
	}

	// ------------------------------------------------------------ E0 (spec T4: no input throws)
	// The 41st string that threw in the golden corpus @0f8ccb4 ('duration_' not understood): a
	// Euclid on an empty group, "()%3/8ppp", took a hit's value from a group with no events (nil).
	e0Golden { ^"f  pp2 ( hat ff2 0,4,7:0 bVII)%3/8pp ( 0 ii*0.9pp ()%3/8ppp   clap)|hat" }

	// E0: a group Euclid gives its hits the group's values in turn; an empty group has none, so
	// its hits are rests like the other slots: "()%3/8" gives the same 8 slots as "()%0/8" (the
	// group lasts 0, so each slot lasts 0, as "(1:0)%3/8" on 0f8ccb4). In a step, after ")", and
	// with the other group operators; also a group emptied by x0.
	test_E0_emptyGroupEuclidDoesNotThrow {
		var got = this.guardedCanon(this.e0Golden);
		this.assert(got.beginsWith("ERROR").not, "the golden string parses without throwing (%)".format(got.keep(100)));
		this.assertEquals(got, this.guardedCanon(this.e0Golden.replace("()%3/8ppp", "()%0/8ppp")),
			"the golden string parses as with ()%0/8ppp");
		[["()%3/8", "()%0/8"], ["()%9/8", "()%0/8"], ["()%8/8", "()%0/8"], ["()%3/8+2", "()%0/8"], ["()%5/4", "()%0/4"],
			["()%3/8ppp", "()%0/8ppp"], ["()%3/8x2", "()%0/8x2"], ["()%3/8:2", "()%0/8:2"], ["()%3/8?", "()%0/8?"],
			["1 ()%3/8 2", "1 ()%0/8 2"], ["(1 ()%3/8) 2", "(1 ()%0/8) 2"], ["(1x0)%3/8", "(1x0)%0/8"],
			["(()x0)%3/8", "(()x0)%0/8"], ["(1 2)x0 ()%1/2", "(1 2)x0 ()%0/2"]].do {|pair|
			var a = this.guardedCanon(pair[0]);
			this.assert(a.beginsWith("ERROR").not, "% parses without throwing (%)".format(pair[0].quote, a.keep(100)));
			this.assertEquals(a, this.guardedCanon(pair[1]), "% parses as % (no value for a hit: a rest)".format(pair[0].quote, pair[1].quote));
		};
		this.assertEquals(this.vals("()%3/8").asArray, Array.fill(8, "r"), "()%3/8: 8 rests");
		this.assertEquals(I8TParser.parse("()%3/8")[0].collect(_.duration).asArray, Array.fill(8, 0.0), "()%3/8: each slot lasts 0");
		this.assertEquals(I8TParser.parse("()%3/8")[0].count {|e| e[\amplitude].notNil }, 0, "()%3/8: Euclid rest slots (no amplitude)");
	}

	// E0, untouched: a group with events, and an empty group without hits, give what they gave on
	// f7fa033 (measured 12-05 by lane parse2, probe-base; the parser there = 0f8ccb4 + A9).
	test_E0_untouchedEuclidAsBefore {
		this.assertEquals(this.vals("(1 2)%3/8").asArray, ["1", "r", "r", "2", "r", "r", "1", "r"], "(1 2)%3/8 as before");
		this.assertEquals(I8TParser.parse("(1 2)%3/8")[0].collect(_.duration).asArray, Array.fill(8, 0.25), "(1 2)%3/8 slots as before");
		this.assertEquals(I8TParser.parse("( )%3/8")[0].collect {|e| [e.val, e[\amplitude], e.duration] }.asArray,
			[[\r, 0.5, 0.25], [\r, nil, 0.25], [\r, nil, 0.25], [\r, 0.5, 0.25], [\r, nil, 0.25], [\r, nil, 0.25], [\r, 0.5, 0.25], [\r, nil, 0.25]],
			"( )%3/8 (a group of rests) as before");
		this.assertEquals(I8TParser.parse("(1:0)%3/8")[0].collect {|e| [e.val, e.duration] }.asArray,
			[["1", 0.0], [\r, 0.0], [\r, 0.0], ["1", 0.0], [\r, 0.0], [\r, 0.0], ["1", 0.0], [\r, 0.0]], "(1:0)%3/8 as before");
		this.assertEquals(I8TParser.parse("()%0/8")[0].collect {|e| [e.val, e.duration] }.asArray, Array.fill(8, { [\r, 0.0] }), "()%0/8 as before");
		this.assertEquals(I8TParser.parse("()%-1/8")[0].collect {|e| [e.val, e.duration] }.asArray, Array.fill(8, { [\r, 0.0] }), "()%-1/8 as before");
		this.assertEquals(I8TParser.parse("()%3/0")[0].asArray, [], "()%3/0 as before: nothing");
		this.assertEquals(I8TParser.parse("()%3")[0].asArray, [], "()%3 (no /) as before: nothing");
		this.assertEquals(this.vals("()%f38E* f").asArray, ["f"], "()%f38E* f as on 0f8ccb4");
	}

	// E0, R7 (warn, never throw): one warning per pattern string and logical time names every
	// Euclid that met an empty group. Nothing is posted where nothing threw. The strings are unique
	// to this test (e0 suffix), as in the A9 warn test.
	test_E0_emptyGroupEuclidWarnsOnce {
		var n0 = I8TParser.emptyEuclidWarnCount, quiet;
		I8TParser.parse("()%3/8 e0");
		this.assertEquals(I8TParser.emptyEuclidWarnCount, n0 + 1, "one warning for the pattern");
		this.assertEquals(I8TParser.lastEmptyEuclidWarning,
			"INSTRUMENT: '%3/8' in \"()%3/8 e0\": a Euclid on an empty group has nothing to place, so its hits are rests",
			"the warning names the Euclid");
		I8TParser.parse("()%3/8 e0");
		this.assertEquals(I8TParser.emptyEuclidWarnCount, n0 + 1, "not repeated for the same string at the same logical time");
		I8TParser.parse("()%3/8 (1x0)%5/8+1 (2 ()%3/8) e0b");
		this.assertEquals(I8TParser.emptyEuclidWarnCount, n0 + 2, "one warning per pattern");
		this.assertEquals(I8TParser.lastEmptyEuclidWarning,
			"INSTRUMENT: '%3/8', '%5/8+1' in \"()%3/8 (1x0)%5/8+1 (2 ()%3/8) e0b\": a Euclid on an empty group has nothing to place, so its hits are rests",
			"every Euclid named once, in order, nested ones too");
		I8TGuard.run({ I8TParser.parse(this.e0Golden ++ " e0g") });
		this.assertEquals(I8TParser.emptyEuclidWarnCount, n0 + 3, "the golden string warns once");
		quiet = I8TParser.emptyEuclidWarnCount;
		["()%0/8 e0q", "()%-1/8 e0q", "()%3/0 e0q", "()%3 e0q", "(1 2)%3/8 e0q", "( )%3/8 e0q", "(1:0)%3/8 e0q", "1%3/8 e0q",
			"1x0%3/8 e0q", "()ppp e0q", "() e0q"].do {|str|
			I8TGuard.run({ I8TParser.parse(str) });
		};
		this.assertEquals(I8TParser.emptyEuclidWarnCount, quiet, "no warning without a hit on an empty group");
		// each parse starts clean: a Euclid applied outside parse (I8THlTokenizer calls applyOperators
		// directly) is not reported by the next parse
		I8TParser.applyOperators(List.new, I8TParser.extractParameters("%3/8", true));
		I8TParser.parse("1 2 e0r");
		this.assertEquals(I8TParser.emptyEuclidWarnCount, quiet, "a Euclid applied outside parse is not reported by the next parse");
	}

	// ------------------------------------------------------------ R24w (R24 follow-up, R7)
	// Euclid rotations that are not read as written. Warn only: each keeps the reading it had on
	// 7e7a3bb (measured 12-05 by lane parse2, probe2-base), and "-n" is not reinterpreted.
	test_R24w_malformedRotationKeepsItsReading {
		var plain = ["1", "r", "r", "1", "r", "r", "1", "r"];
		this.assertEquals(this.vals("1%3/8-1").asArray, plain, "1%3/8-1 reads 8-1 as 8: unrotated, as before");
		this.assertEquals(this.vals("1%3/8+x").asArray, plain, "1%3/8+x: rotation 0, as before");
		this.assertEquals(this.vals("1%3/8+").asArray, plain, "1%3/8+ (bare +): rotation 0, as before");
		this.assertEquals(this.vals("1%3/8+2.5").asArray, plain.rotate(-2), "1%3/8+2.5 cut to +2, as before");
		[["1%3/8-1", "1%3/8"], ["1%3/8-", "1%3/8"], ["1%3/8-x", "1%3/8"], ["1%3/8+x", "1%3/8"], ["1%3/8+a", "1%3/8"],
			["1%3/8+", "1%3/8"], ["1%3/8+2.5", "1%3/8+2"], ["1%3/8++2", "1%3/8+2"], ["1%3/8+2+1", "1%3/8+2"],
			["1%3/8+2-1", "1%3/8+2"], ["1%3/8-1+2", "1%3/8+2"], ["1%3/8+2a", "1%3/8+2"], ["(1)%3/8-1", "(1)%3/8"],
			["(1)%3/8+x", "(1)%3/8"], ["(1)%3/8+", "(1)%3/8"], ["(1)%3/8+2.5", "(1)%3/8+2"], ["(1 2)%3/8+b", "(1 2)%3/8"],
			["0 1%3/8-1p 2", "0 1%3/8p 2"], ["(0 1%3/8+x)x2", "(0 1%3/8)x2"]].do {|pair|
			this.assertEquals(this.guardedCanon(pair[0]), this.guardedCanon(pair[1]), "% plays as %, as before".format(pair[0].quote, pair[1].quote));
		};
		[["3/8-1", [3, 8, 0]], ["3/8+x", [3, 8, 0]], ["3/8+", [3, 8, 0]], ["3/8+2.5", [3, 8, 2]], ["3/8++2", [3, 8, 2]],
			["3/8-1+2", [3, 8, 2]], ["3/8+-1", [3, 8, -1]], ["3/8+08", [3, 8, 8]], ["3+2", nil]].do {|pair|
			this.assertEquals(I8TParser.euclideanSpec(pair[0]), pair[1], "euclideanSpec(%) as before".format(pair[0].quote));
		};
	}

	// R24w: which rotation texts count as misread. "+n" and "+-n" are read whole; a "-" that starts
	// the steps is a (negative) number, not a rotation.
	test_R24w_rotationMisreadRule {
		[["8", nil, false], ["8", "2", false], ["8", "08", false], ["8", "-1", false], ["8", "12", false], ["-8", nil, false],
			["8-1", nil, true], ["8-", nil, true], ["8-1", "2", true], ["8", "", true], ["8", "x", true], ["8", "2.5", true],
			["8", "+2", true], ["8", "2+1", true], ["8", "-", true], ["8", "-x", true], ["8", "2a", true]].do {|row|
			this.assertEquals(I8TParser.prRotationMisread(row[0], row[1]), row[2],
				"steps % rotation %: misread %".format(row[0].quote, row[1].cs, row[2]));
		};
	}

	// R24w, R7 (warn, never throw): one warning per pattern string and logical time names each
	// misread rotation once and what it plays as. Nothing is posted for well-formed rotations. The
	// strings are unique to this test (r0 suffix), as in the A9 and E0 warn tests.
	test_R24w_malformedRotationWarnsOnce {
		var n0 = I8TParser.rotationWarnCount, quiet;
		I8TParser.parse("1%3/8-1 r0");
		this.assertEquals(I8TParser.rotationWarnCount, n0 + 1, "one warning for the pattern");
		this.assertEquals(I8TParser.lastRotationWarning,
			"INSTRUMENT: '%3/8-1' in \"1%3/8-1 r0\" plays as '%3/8': a Euclid rotation is written +n, n a whole number of steps",
			"the warning names the rotation and what it plays as");
		I8TParser.parse("1%3/8-1 r0");
		this.assertEquals(I8TParser.rotationWarnCount, n0 + 1, "not repeated for the same string at the same logical time");
		I8TParser.parse("1%3/8+x 2%3/8+ 3%3/8+2.5 (4)%3/8-1 5%3/8+x r0b");
		this.assertEquals(I8TParser.rotationWarnCount, n0 + 2, "one warning per pattern");
		this.assertEquals(I8TParser.lastRotationWarning,
			"INSTRUMENT: '%3/8+x', '%3/8+', '%3/8+2.5', '%3/8-1' in \"1%3/8+x 2%3/8+ 3%3/8+2.5 (4)%3/8-1 5%3/8+x r0b\" play as '%3/8', '%3/8', '%3/8+2', '%3/8': a Euclid rotation is written +n, n a whole number of steps",
			"every misread rotation named once, in order, steps and groups");
		quiet = I8TParser.rotationWarnCount;
		["1%3/8 r0q", "1%3/8+2 r0q", "(1)%3/8+2 r0q", "(1 2)%3/8+3 r0q", "1%3/8+08 r0q", "1%3/8+-1 r0q", "(1)%3/8+-1 r0q",
			"1%3/8+2p r0q", "1%3/8+2:2 r0q", "1%3+x r0q", "1%3 r0q", "()%3/8+2 r0q", "1:1/2 r0q", "1-2 3+4 r0q"].do {|str|
			I8TGuard.run({ I8TParser.parse(str) });
		};
		this.assertEquals(I8TParser.rotationWarnCount, quiet, "no warning for a well-formed rotation, without one, or without a Euclid");
		// each parse starts clean: a spec read outside parse (I8THlTokenizer calls euclideanSpec
		// directly) is not reported by the next parse
		I8TParser.euclideanSpec("3/8-1");
		I8TParser.parse("1 2 r0r");
		this.assertEquals(I8TParser.rotationWarnCount, quiet, "a spec read outside parse is not reported by the next parse");
	}

	// ------------------------------------------------------------ R24m (a group "?" after a repeat)
	// A repeat ("(1 2)x2", "(1x2)", the rests of a run of spaces) puts the very same Event in the
	// list several times. A group "?" wrapped it once per slot, so a step repeated k times held k
	// nested maybes and played at p^k once every wrap is resolved (review of the r24 resolver,
	// 12-05). Each distinct Event is wrapped once; the repeats stay shared (README "(1 2)x2").

	// the maybe layers of a step's value, outermost first: probabilities and the value inside
	maybeLayers {|v|
		var probs = List.new;
		while { v.isKindOf(Dictionary) and: { v[\operation] == \maybe } } { probs.add(v[\probability]); v = v[\val] };
		^[probs.asArray, v]
	}
	maybeWraps {|str| ^I8TParser.parse(str)[0].collect {|e| this.maybeLayers(e.val)[0].size }.asArray }
	sharedIndices {|evs| ^evs.collect {|e| evs.detectIndex {|f| f === e } }.asArray }

	test_R24m_groupMaybeWrapsARepeatedStepOnce {
		var evs, ops;
		[["(1 0.5)x2?0.5", 1 ! 4], ["(1 0.5)x3?0.5", 1 ! 6], ["(1)x4?", 1 ! 4], ["(1 2)x2?1/4", 1 ! 4],
			["(1x2)?", 1 ! 2], ["(1x3 2)?0.5", 1 ! 4], ["(1 2)?x2", 1 ! 4],
			["((1 2)x2)x2?0.5", 1 ! 8], ["((1x2)x2)?", 1 ! 4], ["((1 2)x2 3)x3?", 1 ! 15],
			["(1   2)?", 1 ! 4], ["(1 2)x2%3/8?", 1 ! 16], ["(1 1 1x2)?", 1 ! 4],
			// two written "?" are two layers, not more
			["(1?0.5 2)x2?0.25", [2, 1, 2, 1]], ["((1 2)?0.5)x2?0.25", 2 ! 4], ["(1?0.5x2)?0.25", 2 ! 2]].do {|row|
			this.assertEquals(this.maybeWraps(row[0]), row[1], "% wraps each step once per written ?".format(row[0].quote));
		};
		// the resolved structure: one maybe at the written probability around the step's value
		evs = I8TParser.parse("(1 0.5)x2?0.5")[0];
		this.assertEquals(evs.collect {|e| this.maybeLayers(e.val) }.asArray,
			[[["0.5"], "1"], [["0.5"], "0.5"], [["0.5"], "1"], [["0.5"], "0.5"]], "(1 0.5)x2?0.5: maybe(0.5) around each value");
		this.assertEquals(this.maybeLayers(I8TParser.parse("(1 2)x2?1/4")[0][2].val), [["0.25"], "1"], "(1 2)x2?1/4: one maybe(0.25)");
		this.assertEquals(I8TParser.parse("((1 2)?0.5)x2?0.25")[0].collect {|e| this.maybeLayers(e.val)[0] }.asArray,
			[["0.25", "0.5"], ["0.25", "0.5"], ["0.25", "0.5"], ["0.25", "0.5"]], "outer ?0.25 around inner ?0.5, once each");
		// applyOperators called directly (I8THlTokenizer does) wraps a shared Event once too
		evs = I8TParser.parse("1x3")[0];
		ops = I8TParser.applyOperators(evs, I8TParser.extractParameters("?0.5", true));
		this.assertEquals(ops.collect {|e| this.maybeLayers(e.val) }.asArray, [["0.5"], "1"] ! 3, "applyOperators: one maybe on a shared Event");
		this.assertEquals(this.sharedIndices(ops), [0, 0, 0], "applyOperators: the Event stays shared");
	}

	// the fix wraps in place: the repeats stay the very same Event, as with no "?" (the golden
	// corpus `shared` column, the highlight module)
	test_R24m_repeatsStayShared {
		[["(1 0.5)x2?0.5", [0, 1, 0, 1]], ["(1x2)?", [0, 0]], ["(1)x4?", [0, 0, 0, 0]], ["((1 2)x2)x2?0.5", [0, 1, 0, 1, 0, 1, 0, 1]],
			["((1 2)x2 3)x3?", [0, 1, 0, 1, 4, 0, 1, 0, 1, 4, 0, 1, 0, 1, 4]], ["(1   2)?", [0, 1, 1, 3]],
			["(1 2)x2%3/8?", (0..7) ++ (0..7)], ["(1 1 1x2)?", [0, 1, 2, 2]]].do {|row|
			var noMaybe = row[0].replace("?0.5", "").replace("?", "");
			this.assertEquals(this.sharedIndices(I8TParser.parse(row[0])[0]), row[1], "% keeps its repeats shared".format(row[0].quote));
			this.assertEquals(this.sharedIndices(I8TParser.parse(noMaybe)[0]), row[1], "% shares the same way".format(noMaybe.quote));
		};
	}

	// R24m, untouched: no "?" after a repeat, same wraps, probabilities and sharing as on f428a6f
	// (measured 12-05 by lane parse3, probe-base)
	test_R24m_untouchedMaybeAsBefore {
		[["(1 2)?", [[["0.5"], "1"], [["0.5"], "2"]], [0, 1]], ["(1?)x2", [[["0.5"], "1"], [["0.5"], "1"]], [0, 0]],
			["1?x2", [[["0.5"], "1"], [["0.5"], "1"]], [0, 0]], ["1x2?", [[["0.5"], "1"], [["0.5"], "1"]], [0, 0]],
			["((1 2)?)x2", [[["0.5"], "1"], [["0.5"], "2"], [["0.5"], "1"], [["0.5"], "2"]], [0, 1, 0, 1]],
			["(1? 2)?", [[["0.5", "0.5"], "1"], [["0.5"], "2"]], [0, 1]], ["(1 2)x2", [[[], "1"], [[], "2"], [[], "1"], [[], "2"]], [0, 1, 0, 1]],
			["1 2? 3", [[[], "1"], [["0.5"], "2"], [[], "3"]], [0, 1, 2]],
			["(1 2)%3/8?", [[["0.5"], "1"], [["0.5"], \r], [["0.5"], \r], [["0.5"], "2"], [["0.5"], \r], [["0.5"], \r], [["0.5"], "1"], [["0.5"], \r]], (0..7)]
		].do {|row|
			var evs = I8TParser.parse(row[0])[0];
			this.assertEquals(evs.collect {|e| this.maybeLayers(e.val) }.asArray, row[1], "% as before".format(row[0].quote));
			this.assertEquals(this.sharedIndices(evs), row[2], "% shares as before".format(row[0].quote));
		};
	}
}
