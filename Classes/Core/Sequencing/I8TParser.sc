I8TParser {

	// bare operators met by the current parse (see prMaskValueLetters), and the warnings already
	// posted at the current logical time
	classvar bareOps, bareWarned, bareWarnTime, <lastBareWarning, <bareWarnCount = 0;
	// R40: words ending in x + count met by the current parse ("clapx2"), and the warning posted
	classvar wordRepeats, <lastWordRepeatWarning, <wordRepeatWarnCount = 0;
	classvar wordDynamics, <lastWordDynamicWarning, <wordDynamicWarnCount = 0;
	// A9: operators whose operand was a lone "/" in the current parse ("1:/"), and the warning posted
	classvar slashOps, <lastSlashWarning, <slashWarnCount = 0;
	// Euclid specs met on an empty group in the current parse ("()%3/8"), and the warning posted
	classvar emptyEuclids, <lastEmptyEuclidWarning, <emptyEuclidWarnCount = 0;
	// Euclid rotations not read as written in the current parse ("1%3/8-1"), and the warning posted
	classvar rotations, <lastRotationWarning, <rotationWarnCount = 0;
	// tests only: true = the 605d930 step rule (no R13 masking), the oracle for the musical-value
	// cells of the step matrix (TestI8TParser:test_W10_stepMatrixMusicalValuesAsBase)
	classvar <>baseStepRule = false;
/*

- [ ] implementar reset
- [ ] implementar grupos

*/


	*new {

		^super.new.init();

	}

	init {
	}

	// Public entry. Parses `input` and posts one warning per pattern string and logical time
	// for bare operator steps ("x2" in "0 2 x2 4"), which are ignored as on 605d930.
	*parse {|input, initialDuration|
		var res;
		bareOps = nil; wordRepeats = nil; wordDynamics = nil; slashOps = nil; emptyEuclids = nil; rotations = nil;
		res = this.prParse(input, initialDuration);
		if( bareOps.notNil ) { this.prWarnBare(input, bareOps); bareOps = nil };
		if( wordRepeats.notNil ) { this.prWarnWordRepeat(input, wordRepeats); wordRepeats = nil };
		if( wordDynamics.notNil ) { this.prWarnWordDynamic(input, wordDynamics); wordDynamics = nil };
		if( slashOps.notNil ) { this.prWarnSlash(input, slashOps); slashOps = nil };
		if( emptyEuclids.notNil ) { this.prWarnEmptyEuclid(input, emptyEuclids); emptyEuclids = nil };
		if( rotations.notNil ) { this.prWarnRotation(input, rotations); rotations = nil };
		^res
	}

	// R24 follow-up (coordinator 12-05): a Euclid rotation that is not read as written ("1%3/8-1",
	// "+x", a bare "+", "+2.5") keeps today's reading. R7: warn (never throw) with what it plays as,
	// once per pattern string and logical time (shares the bare-step clock). "-n" is not reinterpreted.
	*prWarnRotation {|input, rots|
		var key = "ROT " ++ input.asString, now = thisThread.seconds;
		if( now != bareWarnTime ) { bareWarnTime = now; bareWarned = Set.new };
		if( bareWarned.includes(key).not ) {
			bareWarned.add(key);
			lastRotationWarning = "INSTRUMENT: % in % % as %: a Euclid rotation is written +n, n a whole number of steps".format(
				rots.collect {|r| "'%" ++ r[0] ++ "'" }.join(", "), input.asString.asCompileString,
				if( rots.size == 1, "plays", "play"), rots.collect {|r| "'" ++ r[1] ++ "'" }.join(", "));
			rotationWarnCount = rotationWarnCount + 1;
			lastRotationWarning.warn;
		};
	}

	// Golden corpus @0f8ccb4 (1 string threw 'duration_' not understood): a Euclid on an empty
	// group ("()%3/8", "(1x0)%3/8") has no value for its hits, so they are rests, the same slots
	// as "()%0/8". R7: warn (never throw), once per pattern string and logical time (shares the
	// bare-step clock).
	*prWarnEmptyEuclid {|input, specs|
		var key = "E0 " ++ input.asString, now = thisThread.seconds;
		if( now != bareWarnTime ) { bareWarnTime = now; bareWarned = Set.new };
		if( bareWarned.includes(key).not ) {
			bareWarned.add(key);
			lastEmptyEuclidWarning = "INSTRUMENT: % in %: a Euclid on an empty group has nothing to place, so its hits are rests".format(
				specs.asArray.collect {|s| "'%" ++ s ++ "'" }.join(", "), input.asString.asCompileString);
			emptyEuclidWarnCount = emptyEuclidWarnCount + 1;
			lastEmptyEuclidWarning.warn;
		};
	}

	// A9 (golden corpus @0f8ccb4: 40 strings threw 'split' not understood): an operator whose
	// operand is a lone "/" ("1:/", "x/", "6?/") keeps its default, as with no operand. R7: warn
	// (never throw), once per pattern string and logical time (shares the bare-step clock).
	*prWarnSlash {|input, ops|
		var key = "A9 " ++ input.asString, now = thisThread.seconds;
		if( now != bareWarnTime ) { bareWarnTime = now; bareWarned = Set.new };
		if( bareWarned.includes(key).not ) {
			bareWarned.add(key);
			lastSlashWarning = "INSTRUMENT: % in %: a '/' alone is not a value, so it is ignored (a fraction is written 1/2)".format(
				ops.asArray.collect {|o| "'" ++ o.asString ++ "/'" }.join(", "), input.asString.asCompileString);
			slashWarnCount = slashWarnCount + 1;
			lastSlashWarning.warn;
		};
	}

	*prWarnBare {|input, ops|
		var key = input.asString, now = thisThread.seconds;
		if( now != bareWarnTime ) { bareWarnTime = now; bareWarned = Set.new };
		if( bareWarned.includes(key).not ) {
			bareWarned.add(key);
			lastBareWarning = "INSTRUMENT: % in % is not a step (an operator needs a value before it): ignored".format(
				ops.asArray.collect {|o| "'" ++ o ++ "'" }.join(", "), key.asCompileString);
			bareWarnCount = bareWarnCount + 1;
			lastBareWarning.warn;
		};
	}

	// R40 (Rodrigo, 2026-11-21): "clapx2" is the unknown name clapx2, not clap twice. R7-style:
	// warn (never throw), once per pattern string and logical time (shares the bare-step clock),
	// and suggest the bracket form. Note names still repeat ("Dx2"), so they never get here.
	*prWarnWordRepeat {|input, words|
		var key = "R40 " ++ input.asString, now = thisThread.seconds;
		if( now != bareWarnTime ) { bareWarnTime = now; bareWarned = Set.new };
		if( bareWarned.includes(key).not ) {
			bareWarned.add(key);
			lastWordRepeatWarning = "INSTRUMENT: % in % % one name, not a repeat: a repeat on a word is written %".format(
				words.collect {|w| w[0].quote }.join(", "), input.asString.asCompileString,
				if( words.size == 1, "is", "are"), words.collect {|w| "(%)%".format(w[1], w[2]) }.join(", "));
			wordRepeatWarnCount = wordRepeatWarnCount + 1;
			lastWordRepeatWarning.warn;
		};
	}

	// Interim default (reviewer rec, pending Rodrigo; R39): a word that ends in a doubled dynamic
	// ("kickff", "snarepp", "hatfff") stays one name, as R39 rules, and gets one warning suggesting
	// (kick)ff. A single p or f inside or at the end ("clap", "lpf", "hpf"), with or without a count
	// ("clap1", "clap2", "kickp2": real sound names), is quiet. Same clock and dedup as R40.
	*prWarnWordDynamic {|input, words|
		var key = "R39 " ++ input.asString, now = thisThread.seconds;
		if( now != bareWarnTime ) { bareWarnTime = now; bareWarned = Set.new };
		if( bareWarned.includes(key).not ) {
			bareWarned.add(key);
			lastWordDynamicWarning = "INSTRUMENT: % in % % one name, not a dynamic: a dynamic on a word is written %".format(
				words.collect {|w| w[0].quote }.join(", "), input.asString.asCompileString,
				if( words.size == 1, "is", "are"), words.collect {|w| "(%)%".format(w[1], w[2]) }.join(", "));
			wordDynamicWarnCount = wordDynamicWarnCount + 1;
			lastWordDynamicWarning.warn;
		};
	}

	*prParse {|input, initialDuration|
		if( input.notNil ) {

			var lastChar;

			var buildingGroupChars = "";

			var index = 0;

			var parameterGroups;

			var subsequences;

			var eventsList = List.new;
			var lastDuration = initialDuration;

			// if contains opening and closing brackets
			if( I8TParser.validateMatching(input), {
				subsequences = I8TParser.getSubsequences(input);
			}, {
				subsequences =  [(
					pattern: input,
					operators: ""
				)];
			});

			subsequences.do({|subsequence|

				var pattern = subsequence.pattern.asString;

				var groupStrings = List.new;

				lastChar = nil;
				buildingGroupChars = "";

				pattern.size.do({|index|


					var char = pattern[ index ];


					// if is not last character
					if( index < (pattern.size - 1) ) {


						// if current char is not a space
						// append to current building group

						if( char != Char.space ) {

							if( lastChar == Char.space ) {

								// if( char != $:, {
									// if last char wast space and current isn't,
									// then last group is closed and we start a a new one
									if( buildingGroupChars.size > 0 ) {

										groupStrings.add( buildingGroupChars );
										buildingGroupChars = "";

									};

								// }, {
								//
								// 	if( buildingGroupChars.size > 0 ) {
								//
								// 		groupStrings.add( buildingGroupChars );
								// 		buildingGroupChars = "";
								//
								// 	};
								//
								// });

							};

							buildingGroupChars = buildingGroupChars ++ char;



						};

						// if current char is space

						if( char == Char.space ) {

							// if last char is also space

							if( lastChar.notNil ) {

								if( lastChar == Char.space ) {
									// start new group with a space
									buildingGroupChars = buildingGroupChars ++ Char.space;//char;

									// if( pattern.findBackwards( Char.space ).notNil ) {

										// if this is last space in string
										// if( pattern.findBackwards( Char.space ) <= index ) {
										// 	buildingGroupChars = buildingGroupChars ++ Char.space;
										// }
									// }

								};

								// if current char is not a space
								// create group from to current building chars

								if( lastChar != Char.space ) {

									groupStrings.add( buildingGroupChars );
									buildingGroupChars = "";

								}

							};

							if( lastChar.isNil, {

								buildingGroupChars = buildingGroupChars ++ char;

							});

						};

					};


					// if is last character

					if( index >= (pattern.size - 1) ) {



						if( char != Char.space ) {

							if( lastChar == Char.space ) {

								if( buildingGroupChars.compare("")!=0) {

									groupStrings.add( buildingGroupChars );

								};

								buildingGroupChars = "";

							};

						};

						if( char == Char.space ) {


							if( lastChar != Char.space ) {

								groupStrings.add( buildingGroupChars );

								buildingGroupChars = "";

							};

							if( lastChar == Char.space ) {
								buildingGroupChars = buildingGroupChars ++ Char.space;
							}

						};


						buildingGroupChars = buildingGroupChars ++ char;

						groupStrings.add( buildingGroupChars );

						buildingGroupChars = "";

					};



					lastChar = char;


				});

				subsequence.groupStrings = groupStrings;

			});


			// parameterGroups = List.new;
			subsequences.do({|subsequence|
				var subsequenceParameterGroups = List.new;
				var subsequencesEventsList;
				var result;

				if(I8TParser.validateMatching(subsequence.pattern)) {
					// recursive: pattern contains nested brackets
					result = this.prParse(subsequence.pattern, lastDuration);
					subsequencesEventsList = result[0];
					lastDuration = result[1];
				} {
					subsequence.groupStrings.do({|groupString|
						subsequenceParameterGroups.add(this.extractParameters(groupString));
					});
					result = this.getEventsList(subsequenceParameterGroups, lastDuration);
					subsequencesEventsList = result[0];
					lastDuration = result[1];
				};

				if((subsequencesEventsList.notNil && subsequence.operators.notNil)) {
					if(subsequence.operators != "" ) {

						subsequencesEventsList = I8TParser.applyOperators(
							subsequencesEventsList,
							this.extractParameters(subsequence.operators, true)
						);

					};
				};

				eventsList = eventsList ++ subsequencesEventsList;

			});

			eventsList=eventsList.collect({
				arg event;
				if((event.val.isNil) || (event.val == "")) {
					event.val='r';
				};
				event
			});

			^[eventsList, lastDuration];

		}

	}


	*extractOperators {|input|


		var operators = [Char.space,$p,$f,$x,$:,$*,$<,$>,$?,$|,$%];

		var foundOperators = List.new;

		operators.collect({|operator,index|

			var operatorIndex = input.find(operator);

			if( operatorIndex.notNil ) {

				foundOperators.add( operator );

			};

		});

		^foundOperators;

	}



	*extractParameters {|group_, afterBracket = false|

		// R13: letters that are part of a value are hidden from the operator search, see prMaskValueLetters
		var group = this.prMaskValueLetters(group_.asString, afterBracket);

		var repeatableOperators = [Char.space,$p,$f,$x,$<,$>];

		var parameters = IdentityDictionary.new;

		var operators = this.extractOperators( group );

		var operatorIndexes = SortedList.new;

		var groupValue;



		if( operators.size > 0 ) {

			operators.collect({|operator|
				var foundIndex = group.find( operator );
				if( foundIndex.notNil ) {
					operatorIndexes.add( foundIndex );
				};
			});

			if( operatorIndexes.size > 0) {

				if( operatorIndexes[0] > 0, {
					groupValue = group.split( group.at(operatorIndexes[0].asInteger) )[0];
				}, {
					groupValue = nil;
				});
			};

			operators.collect({|operator|

				var operatorValue = "";

				var parameter = ();

				var nextOperatorIndex;

				var charsToRead = 0;

				var foundIndex;

				var repetitions = 0;

				var currentIndex = group.find( operator );

				var operatorParameter;

				if( repeatableOperators.includes( operator ) ) {

					repetitions = this.getOperatorRepetitions(group,operator);

				};


				// if 1 repetition, read value after operator:
				if( repetitions<=1 ) {

					operatorIndexes.collect({|operatorIndex|

						if( nextOperatorIndex.isNil ) {

							var currentOperatorIndex = group.find( operator );


							if( currentOperatorIndex != operatorIndex ) {
								if( operatorIndex > currentOperatorIndex ) {
									nextOperatorIndex = operatorIndex;
								}
							};


						}

					});

					if( nextOperatorIndex.isNil ) {

						nextOperatorIndex = currentIndex;

					};


					if( nextOperatorIndex != currentIndex, {

						charsToRead = nextOperatorIndex - group.find(operator) - 1;

					}, {

						// if nextOperatorIndex is nil :

						charsToRead = group.size - nextOperatorIndex - 1;

					});

					if( charsToRead > 0, {
						charsToRead.do({|index|

							if ( index + currentIndex < group.size ) {

								operatorParameter = operatorParameter ++ group.at( index + 1 + currentIndex );

							}


						});

					}, {
						operatorParameter = 1;

						if( operator == $? ) {
							operatorParameter = 0.5;
						};

					});


				};


				if( (operatorParameter.notNil) && (repetitions <= 1), {

					if(operatorParameter.asString.contains("/")){
						if(operator != $%) {
							// A9: a one-character operand is a Char, which has no split. A lone "/"
							// holds no number: the operator keeps its default, as with no operand
							// ("1:/" = "1:", "6?/" = "6?"), and parse warns once (prWarnSlash).
							if( operatorParameter.asString == "/", {
								slashOps = slashOps ?? { List.new };
								if( slashOps.includes(operator).not ) { slashOps.add(operator) };
								operatorParameter = if( operator == $?, { 0.5 }, { 1 });
							}, {
								var lh, rh;
								lh = operatorParameter.split($/)[0];
								rh = operatorParameter.split($/)[1];
								operatorParameter = (lh.asFloat / rh.asFloat);
							});
						};
					};
					operatorValue = operatorParameter.asString;
				},
				{
					if( repetitions > 1 ) {
						operatorValue = repetitions.asString;
					};

				});

				parameters[operator] = operatorValue;

				if( groupValue.notNil, {

					parameters['val'] = groupValue;

				});



			});

		};

		if( operators.size <= 0 ) {

			parameters['val']=group;

		};

		parameters.keysValuesChange {|k, v| if( v.isString, { this.prUnmaskValueLetters(v) }, { v }) };

		^parameters;

	}

	// R13 / spec 7.2 (Rodrigo R13, R38-R40; W2, W3, W10): a p, f or x is an operator when
	//   L1 it follows ")" (afterBracket: `group` is the operator text after a ")", "x2" in "(1 2)x2");
	//   L2 it follows another operator ("1px2", "1?x2");
	//   L3 the rest of the step is operator text and (a) a digit precedes it ("3f", "1x2"), or
	//      (b) the text before it is a complete musical value (prIsOperatorValue: "Dp", "iip",
	//      "V7/Vp", "C,E,Gp", "6bbp", "C#px2", "Dx2").
	//   L0 a step of operator text only (x2, px2, xp, pf, ff) is a bare step: dropped, one warning.
	// Anywhere else the letter belongs to the value: words stay whole ("clap", "kickff", "clapx2",
	// "lpf", "kickDeep", "mixolydian"); a dynamic on a name is written (kick)ff.
	// Masked letters become \x10-\x12, which no operator matches. A raw \x10-\x13 already in
	// the input is escaped as \x13 followed by the char + 4, so unmasking gives it back unchanged.
	*prMaskValueLetters {|group, afterBracket = false|
		var out = "", prevOp = false, start = 0;
		if( baseStepRule ) { ^group };
		// a bare operator step: no value before it, only operator text (x, x2, p, pp, ff, and mixed
		// runs: px2, ppx3, x2p, xp, pf, pfx, ff, ffx3). Kept as on 605d930 (the step is
		// dropped) and reported once by `parse` (W2, coordinator ruling 2026-11-21).
		// R38 (Rodrigo, 2026-11-21): a step that reads as the note f (f, f2, f#, plus operators: fp,
		// fx2, "f?0.5") is the note F, not a bare forte; ff and fff stay bare dynamics. Revert this
		// clause to drop a lone f again (W1).
		if( afterBracket.not and: { "^[pfx][-pfx0-9./%:*?<>|+]*$".matchRegexp(group) } and: { this.prIsNoteFStep(group).not } ) {
			bareOps = (bareOps ?? { List.new }).add(group);
			^group
		};
		group.do {|c, i|
			var isOp = false, prev, prefix, tail;
			if( ":*?|%<> ".includes(c) ) { start = i + 1 };
			if( "pfx".includes(c) ) {
				prev = if( i > 0, { group[i - 1] }, { nil });
				prefix = group.copyRange(start, i - 1);
				tail = group.copyToEnd(i);
				// after ")", the operator text ends at the next space (A13), as in the spec model
				if( afterBracket ) { tail = tail.copyFromStart((tail.detectIndex {|t| (t == $ ) or: { t == $( } } ? tail.size) - 1) };
				isOp = case
				{ prev.isNil } { afterBracket }                                   // L1 (after ")")
				{ prev == $) or: { prevOp } or: { ":*?|%<>".includes(prev) } } { true } // L1, L2
				// L3: the rest of the step is operator text, and (a) a digit precedes it or (b) the
				// text before it is a complete musical value. No L3c: a counted repeat on a word
				// ("clapx2") is part of the word (R40); write (clap)x2.
				{ "^[-pfx0-9:*<>?|%/.+]*$".matchRegexp(tail).not } { false }
				{ prev.isDecDigit or: { this.prIsOperatorValue(prefix) } };
				if( isOp.not ) {
					out = out ++ (16 + "pfx".indexOf(c)).asAscii;
					// R40: a word followed by x + count, then only operator text, to the end of the
					// step ("clapx2", "kickx2p"); suggested as (clap)x2, (kick)x2p
					if( (c == $x) and: { afterBracket.not } and: { prefix.notEmpty } and: { "^x[0-9]+([pf:*<>?|%].*)?$".matchRegexp(tail) } ) {
						wordRepeats = (wordRepeats ?? { List.new }).add([prefix ++ tail, prefix, tail]);
					};
					// R39 interim: a word ending in a doubled dynamic (not p/f + count: clap2 is a name)
					if( "pf".includes(c) and: { afterBracket.not } and: { prefix.notEmpty } and: { prev != c }
						and: { "^(p{2,}|f{2,})$".matchRegexp(tail) } ) {
						wordDynamics = (wordDynamics ?? { List.new }).add([prefix ++ tail, prefix, tail]);
					};
				};
			};
			if( isOp or: { "pfx".includes(c).not } ) {
				if( (c.ascii >= 16) and: { c.ascii <= 19 }, {
					out = out ++ 19.asAscii ++ (c.ascii + 4).asAscii
				}, {
					out = out ++ c
				});
			};
			prevOp = isOp;
		};
		^out
	}

	// (String:matchRegexp: the receiver is the pattern)
	// a complete musical value, which takes p/f/x without a count as on 605d930 (W3/W10: the
	// whole class, not only upper case): a rest; a number; an altered degree with one or more
	// accidentals (2b, 6bb); a note or chord symbol in either case (C, eb, C#4, Am, cm, Cmaj7);
	// a roman numeral in either case with the full I8TScale.parseRoman grammar (iv, viio, V+,
	// V7/V, bbVII, I^1); or a comma list of those (C,E,G). "iip" = ii piano, "V7/Vp" = V7/V piano.
	*prIsOperatorValue {|v|
		if( v.includes($,) ) {
			^v.split($,).every {|e| e.notEmpty and: { this.prIsOperatorValue(e) } }
		};
		^(v == "r")
		// numbers and degrees (sign, decimal, accidentals: 3, -3, 1.5, 2b, -3b, +2#, 0.5#, 6bb) use the
		// value layer's own grammar, so the lexer and I8TScale cannot drift (spec 7.2 L3b; review of fddf9e8)
		or: { I8TScale.parseDegree(v).notNil }
		or: { "^[A-G][b#]?(m|M|maj|min|dim|aug|sus)?-?[0-9]*$".matchRegexp(v) }
		or: { "^[a-g][b#]?-?[0-9]*$".matchRegexp(v) }
		// lower-case chord symbol: "cmp" = cm piano and "amp" = am piano, as on the base (ASSUMED,
		// flagged to Rodrigo as a possible flip: delete this line to keep "amp" whole)
		or: { "^[a-g][b#]?(m|M|maj|min|dim|aug|sus)-?[0-9]*$".matchRegexp(v) }
		or: { "^[b#]?[IV]+(m|M|maj|dim|aug)?[0-9]*$".matchRegexp(v) }
		or: { I8TScale.isRoman(v) }
	}

	// R38: a step that reads as the note f, with the octave grammar of the other lower-case notes
	// ("c-1", "c4"; line `[a-g][b#]?-?[0-9]*` above): f, f2, f-1, f#, fb-1, plus operators (fp, fx2,
	// "f?0.5"). ff and fff stay bare dynamics. Used by the L0 bare-step test and by test_W10.
	*prIsNoteFStep {|step|
		^"^f[#b]?-?[0-9]*([pfx:*<>?|%].*)?$".matchRegexp(step) and: { step.beginsWith("ff").not }
	}

	*prUnmaskValueLetters {|str|
		var out = "", esc = false;
		str.do {|c|
			var k = c.ascii;
			case
			{ esc } { out = out ++ (k - 4).asAscii; esc = false }
			{ k == 19 } { esc = true }
			{ (k >= 16) and: { k <= 18 } } { out = out ++ "pfx"[k - 16] }
			{ out = out ++ c };
		};
		^out
	}



	*getOperatorRepetitions {|string,char|

		var indexes = string.findAll( char );

		var operatorValue = 0;

		if(this.areIndexesSequential(indexes)){
			operatorValue = indexes.size;
		};

		^operatorValue
	}

	*areIndexesSequential {|indexes|

		var areSequential=true;

		var lastIndex = indexes[0];

		indexes.collect({|i|
			if( (i.asInteger - lastIndex.asInteger) > 1, {
				areSequential=false;
			}, {
				lastIndex = i;
			});
		});

		if( areSequential == false, {
			"invalid Pattern: x's must be sequential".postln;
		});


		^areSequential;

	}



	*getEventsList{|parameterGroups, initialDuration|

		var events = List.new;
		var eventsPost = List.new;

		var nextEventDuration = initialDuration;
		var nextEventRepetitions;
		var nextEventAmp;

		parameterGroups.collect({|parameterGroup|

			var event = ();



			parameterGroup.keysValuesDo({|k,v|

				var hasValue = false;


				switch( k,

					Char.space, {

						event.val= \r;
						event.repetitions = v;

					},

					'val', {
						event.val= v;

					},
					$:, {

						event.duration = v;

					},
					$*, {

						event.amplitude = v;

					},

					$x, {

						event.repetitions = v;

					},
					"x", {
						event.repetitions = v;

					},

					$p, {
						event.piano = v;
					},
					$f, {
						event.forte = v;
					},

					$<, {
						event = this.applyReleaseModifier(event,v,$<);
					},
					$>, {
						event = this.applyReleaseModifier(event,v,$>);
					},

					$?, {
						event = this.applyMaybeModifier( event, parameterGroup[$?] );
					},

					$|, {
						event = this.applyOrModifier( event, parameterGroup[$|] );
					},
					$%, {
						event.euclidean = v;
					},
					// {
					//
					// 	event.val = v;
					//
					// }

				);



			});

			if( event.duration.notNil, {
				if( nextEventDuration.notNil ) {
					if( event.val.isNil, {
						nextEventDuration = event.duration;
					}, {
						event.duration = event.duration.asFloat * nextEventDuration.asFloat;
					});
				}
			},{
				if( nextEventDuration.notNil, {
					event.duration = nextEventDuration;
				}, {
					event.duration = 1;
				});

			});

			if( event.val.isNil ) {

				if( event.duration.notNil, {
					nextEventDuration = event.duration;
				});
				// if( event.repetitions.notNil, {
				// 	nextEventRepetitions = event.repetitions;
				// });
				// if( event.amp.notNil, {
				// 	nextEventAmp = event.amp;
				// });

			};



			// if( event.repetitions.notNil, {
			// 	event.repetitions = event.repetitions * nextEventRepetitions;
			// },{
			// 	event.repetitions = nextEventRepetitions;
			// });
			// if( event.amp.notNil, {
			// 	event.amp = event.amp * nextEventAmp;
			// },{
			// 	event.amp = nextEventAmp;
			// });

			if( event.val.notNil ) {

				events.add( event );

			};

		});



		this.applyAmplitudeModifers(events);


		// apply repetitions:

		events.collect({|event,i|

			var repetitions;

			if( event.repetitions.notNil, {

				repetitions = event.repetitions.asInteger;

				if( repetitions>0 ) {

					repetitions.asInteger.do({
						var newEvent = event;

						newEvent.repetitions = nil;
						eventsPost.add( newEvent );
					});

				}
			}, {
				eventsPost.add( event );
			});

		});

		// expand euclidean patterns:
		eventsPost = eventsPost.collect({|event|
			if(event.euclidean.notNil) {
				var parts = I8TParser.euclideanSpec(event.euclidean);
				if(parts.notNil) {
					var hits = parts[0];
					var steps = parts[1];
					var pattern = I8TParser.euclidean(hits, steps, parts[2]);
					var eventDuration = event.duration.asFloat / steps;
					pattern.collect({|hit|
						if(hit == 1) {
							var newEvent = event.copy;
							newEvent.euclidean = nil;
							newEvent.duration = eventDuration;
							newEvent;
						} {
							(
								val: \r,
								duration: eventDuration
							);
						};
					});
				} {
					[event]
				};
			} {
				[event]
			};
		}).flat(1);

		^[eventsPost, nextEventDuration];

	}


	*applyMaybeModifier{|event, probability|
		event.val = (
			operation: \maybe,
			val: event.val,
			probability: probability
		);
		^event
	}

	*applyOrModifier{|event, alternative|
		event.val = (
			operation: \or,
			val: [ event.val, alternative ]
		);
		^event
	}

	*applyReleaseModifier{|event, value, operator|

		switch( operator,
			$<, {
				event.rel = ((value.asFloat/2)+1).reciprocal;
			},
			$>, {
				event.rel = ((value.asFloat/2)+1);
			},
		);

		^event

	}

	// TODO: move to I8TPattern:
	*applyAmplitudeModifers {|events|

		var amplitude, piano, forte;

		var ampRange = [4,4];
		var pianoMinValue;
		var forteMaxValue;


		pianoMinValue = events.collect(_.piano).reject(_.isNil).maxItem;
		forteMaxValue = events.collect(_.forte).reject(_.isNil).maxItem;

		events.collect({|event,i|


			if( ampRange.notNil ) {

				if( pianoMinValue.notNil ) {
					ampRange[0]=pianoMinValue.asString;
				};
				if( forteMaxValue.notNil ) {
					ampRange[1]=forteMaxValue.asString;
				};

			};


			if( ((ampRange[0]<4) && (ampRange[1]<4))) {
				ampRange = nil;
			};


			if( ampRange.notNil ) {


				amplitude = event.amplitude;
				piano = event.piano;
				forte = event.forte;


				amplitude = 0.5;

				if( piano.notNil ) {
					amplitude = (0.5-((piano.asString.asInteger / ampRange[0].asString.asInteger) / 2.5));
					amplitude = (0.5-((piano.asString.asInteger / ampRange[0].asString.asInteger) / 2.5));
				};
				if( forte.notNil ) {
					amplitude = (0.5+((forte.asString.asInteger / ampRange[1].asString.asInteger) / 2.5 ));
				};

				if( amplitude.isNumber ) {
					event.amplitude = amplitude.abs;
				};

			};

		});

	}


	*validateMatching{|input,openingSymbol=$(,closingSymbol=$)|

			var depth = 0;
			var hasOpening = false;
			var correct = true;

			input.size.do({|i|
				if(input[i] == openingSymbol) {
					if(depth == 0) { hasOpening = true };
					depth = depth + 1;
				};
				if(input[i] == closingSymbol) {
					depth = depth - 1;
					if(depth < 0) {
						correct = false;
						("must open " ++ openingSymbol ++ " before closing " ++ closingSymbol).warn;
					};
				};
			});

			if(depth != 0) {
				("number of " ++ openingSymbol ++ " and " ++ closingSymbol ++ " not matching").warn;
				correct = false;
			};

			^(correct && hasOpening);

	}

	// TODO: implement pattern variables using { and }
	*getSubsequences {|input, openingSymbol=$(, closingSymbol=$)|

		var subsequences = List.new;
		var depth = 0;
		var opening = List.new;
		var closing = List.new;

		// find top-level bracket pairs only
		input.size.do({|i|
			if(input[i] == openingSymbol) {
				if(depth == 0) { opening.add(i) };
				depth = depth + 1;
			};
			if(input[i] == closingSymbol) {
				depth = depth - 1;
				if(depth == 0) { closing.add(i) };
			};
		});

		if( I8TParser.validateMatching(input, openingSymbol, closingSymbol) == true ) {

			// add any pattern before first bracket
			if( opening[0] > 0 ) {
				subsequences.add((
					// drop exactly one separator space before the bracket: any
					// further spaces are rests ("1  (2 3)" = 1 r 2 3)
					pattern: input.copyFromStart(opening[0] - if( input[opening[0]-1] == $ , { 2 }, { 1 })),
					operators: ""
				));
			};

			opening.size.do({|index|
				var subsequence = input.copyRange(opening[index]+1,closing[index]-1);

				var checkEnd = input.copyToEnd(closing[index]+1);
				var operators = "";

				if(checkEnd.size>0) {
					if(checkEnd.find(Char.space).notNil, {
						operators = checkEnd.copyFromStart(checkEnd.find(Char.space));
					}, {
						// if is last bracket
						if(index==(opening.size-1), {
							operators = checkEnd;
						}, {
							operators = "";
						});
					});
				};

				subsequences.add((
					pattern: subsequence,
					operators: operators
				));

				// add in between subsequences:
				if( index < (opening.size - 1) ) {
					if( ( opening[index+1] - (closing[index]+operators.size) ) > 1 ) {
						subsequences.add((
							pattern: input.copyRange(
								closing[index] + operators.size + 1,
								opening[index+1]-1
							),
							operators: ""
						));
					}
				}
			});

			// add any patterns after last bracket
			if( closing[closing.size-1] < (input.size-1) ) {
				subsequences.add((
					pattern: input.copyToEnd(
						closing[closing.size-1]
						+ subsequences[subsequences.size-1].operators.size
						+ 1
					),
					operators: ""
				));
			};


			^subsequences;

		};


	}


	*applyOperators {|events, operators|
		if( operators.isKindOf(IdentityDictionary) ) {

			if( operators[$%].notNil ) {
				var euclideanSpec = I8TParser.euclideanSpec(operators[$%]);
				if(euclideanSpec.notNil) {
					var hits = euclideanSpec[0];
					var steps = euclideanSpec[1];
					var pattern = I8TParser.euclidean(hits, steps, euclideanSpec[2]);
					var totalDuration = events.collect({|e| e.duration.asFloat}).sum;
					var slotDuration = totalDuration / steps;
					var newEvents = List.new;
					var valueIndex = 0;
					// an empty group ("()%3/8") has no value for a hit (it threw 'duration_' on nil):
					// its hits are rests like the other slots, and parse warns (prWarnEmptyEuclid)
					var noValues = events.size == 0;
					if( noValues and: { pattern.includes(1) } ) {
						var spec = operators[$%].asString;
						emptyEuclids = emptyEuclids ?? { List.new };
						if( emptyEuclids.includesEqual(spec).not ) { emptyEuclids.add(spec) };
					};
					pattern.do({|hit|
						if( (hit == 1) and: { noValues.not } ) {
							var sourceEvent = events[valueIndex % events.size].copy;
							sourceEvent.duration = slotDuration;
							newEvents.add(sourceEvent);
							valueIndex = valueIndex + 1;
						} {
							newEvents.add((
								val: \r,
								duration: slotDuration
							));
						};
					});
					events = newEvents;
				};
			};

			if( operators[$:].notNil ) {
				var duration = operators[$:].asFloat;
				var durations = events.collect({|event|
					event.duration.asFloat * duration.asFloat;
				});
				events.do({|event,index| event.duration = durations[index]})
			};

			if( operators[$x].notNil ) {
				var repetitions = operators[$x].asInteger;
				var original = events.copy;
				if((repetitions-1)>0) {
					(repetitions-1).do({
						events = events ++ original;
					});
				}
			};

			if( operators[$p].notNil ) {
				var repetitions = operators[$p].asInteger;
				events = events.collect({|e| e.piano = repetitions; });
				this.applyAmplitudeModifers(events);
			};

			if( operators[$f].notNil ) {
				var repetitions = operators[$f].asInteger;
				events = events.collect({|e| e.forte = repetitions; });
				this.applyAmplitudeModifers(events);
			};

			if( operators[$<].notNil ) {
				var repetitions = operators[$<].asInteger;
				events = events.collect({|e|
					e = this.applyReleaseModifier(e,repetitions,$<);
				});
			};

			if( operators[$>].notNil ) {
				var repetitions = operators[$>].asInteger;
				events = events.collect({|e|
					e = this.applyReleaseModifier(e,repetitions,$>);
				});
			};

			// A repeat puts the very same Event in the list several times ("(1 2)x2", "(1x2)", the rests
			// of a run of spaces), and the repeats stay shared. Wrap each distinct Event once: wrapping
			// it once per slot nested the maybe k times, so a step repeated k times played at p^k.
			if( operators[$?].notNil ) {
				var wrapped = IdentitySet.new;
				events = events.collect({|e|
					if( wrapped.includes(e).not ) {
						wrapped.add(e);
						this.applyMaybeModifier(e,operators[$?]);
					};
					e
				});
			};


			// TODO: implement other operators

		};

		^events;

	}

	// "3/8" -> [3, 8, 0]; "3/8+2" -> [3, 8, 2] (rotation); nil when there is no "/".
	// R24 (P7): "+n" used to be dropped silently (asInteger stops at the "+").
	// R7: a rotation that is not read as written keeps today's reading ("3/8-1" = 3/8, "3/8+x" and
	// "3/8+" = 3/8, "3/8+2.5" = 3/8+2) and is noted for one warning per parse (prWarnRotation).
	*euclideanSpec {|spec|
		var str = spec.asString, parts, plus, rot = 0, rotText, res;
		plus = str.indexOf($+);
		if( plus.notNil ) {
			rotText = str.copyToEnd(plus + 1);
			rot = rotText.asInteger;
			str = str.copyFromStart(plus - 1);
		};
		parts = str.split($/);
		if( parts.size < 2 ) { ^nil };
		res = [parts[0].asInteger, parts[1].asInteger, rot];
		if( this.prRotationMisread(parts[1], rotText) ) { this.prNoteRotation(spec.asString, res) };
		^res
	}

	// true when rotation text is dropped or cut: a "-" after the steps ("3/8-1": asInteger stops at
	// the "-"; read as -n it would need a ruling), or "+" without a whole number of steps after it
	// ("+", "+x", "+2.5", "++2"). "+n" and "+-n" (back n steps, read whole) are well formed.
	*prRotationMisread {|stepsText, rotText|
		var minus = stepsText.indexOf($-), digits;
		if( minus.notNil and: { minus > 0 } ) { ^true };
		if( rotText.isNil ) { ^false };
		digits = if( rotText.notEmpty and: { rotText[0] == $- }, { rotText.drop(1) }, { rotText });
		^(digits.isEmpty or: { digits.every(_.isDecDigit).not })
	}

	// spec as written + what it plays as ("%3/8+2"), once per spec, for the current parse
	*prNoteRotation {|spec, read|
		var playsAs = "%" ++ read[0] ++ "/" ++ read[1] ++ if( read[2] != 0, { "+" ++ read[2] }, { "" });
		rotations = rotations ?? { List.new };
		if( rotations.any {|r| r[0] == spec }.not ) { rotations.add([spec, playsAs]) };
	}

	// Bjorklund: `hits` spread over `steps`; rotation r starts the cycle r steps later
	// (rotates left, as Tidal's euclidOff and Strudel's third euclid argument): 3/8+2 = .x..x.x.
	*euclidean { |hits, steps, rotation = 0|
		^this.prBjorklund(hits, steps).rotate((rotation ? 0).asInteger.neg)
	}

	*prBjorklund { |hits, steps|
		var front, back, bjorklund;

		if(hits <= 0) { ^Array.fill(steps, 0) };
		if(hits >= steps) { ^Array.fill(steps, 1) };

		bjorklund = { |f, b|
			if(b.size <= 1) {
				(f ++ b).flat(1);
			} {
				var minSize = f.size.min(b.size);
				var newFront = Array.fill(minSize, { |i| f[i] ++ b[i] });
				var newBack;
				if(f.size > b.size) {
					newBack = f.copyRange(minSize, f.size - 1);
				} {
					newBack = b.copyRange(minSize, b.size - 1);
				};
				bjorklund.(newFront, newBack);
			};
		};

		front = Array.fill(hits, { [1] });
		back = Array.fill(steps - hits, { [0] });

		^bjorklund.(front, back);
	}

}
