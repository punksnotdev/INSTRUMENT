PatternEvent : SequencerEvent
{

	var <>pattern;

	var <> initialWait;

	var <> time;

	var <> played;

	*new{|pattern_,parameters_,name_|
		^super.new.init( pattern_, parameters_, name_ );
	}
	init{|pattern_,parameters_,name_|
		pattern = pattern_;
		played = false;
		^super.init( pattern_, parameters_, name_ );
	}


	// Play Parameters:

	speed {|n|
		if(n.isKindOf(Number)) {
			parameters[\speed]= max(n.asFloat,0.01);

		};
	}


	repeat {|n|
		if(n.isKindOf(Number)) {
			parameters[\repeat]=n.ceil.asInteger;
		};
	}


	// Pattern Transformation:

	reverse {
		pattern.pattern = pattern.pattern.reverse;
	}
	mirror {
		pattern.pattern = pattern.pattern.mirror;
	}
	mirror1 {
		pattern.pattern = pattern.pattern.mirror1;
	}
	mirror2 {
		pattern.pattern = pattern.pattern.mirror2;
	}
	pyramid {
		pattern.pattern = pattern.pattern.pyramid;
	}
	random {
		pattern.pattern = pattern.pattern.scramble;
	}
	maybe {|probability=0.5|
		pattern.pattern.collect({
			arg patternEvent,index;

			if( 1.0.rand > probability ) {
				patternEvent.val = \r;
			};

		});
	}


	rotate {|n=0|
		pattern.pattern = pattern.pattern.rotate(n);
	}

	// shift by n steps (n > 0 later, n < 0 earlier). The step values move; the durations stay in
	// their slots, so the step count and the loop length never change (review, 2026-11-20: moving
	// whole events turned "1:2 2 3 4".shift(1) into durations [2, 2, 1, 1], total 5 -> 6).
	// The emptied steps become rests holding the duration of their slot; |n| >= the step count
	// clamps: every step is a rest (wrapping is what rotate does). Array.shift filled the emptied
	// steps with 0.0, not an event, so updateSequenceInfo threw on .duration (spike, 2026-11-20).
	shift {|n=0|
		var old = pattern.pattern, k = n.asInteger;
		pattern.pattern = old.collect {|slot, i|
			var src = old[i - k];
			var dur = slot !? {|o| o[\duration] } ? 1;
			if( (i - k) >= 0 and: { src.isKindOf(Event) },
				{ src.copy.put(\duration, dur) },
				{ (val: \r, duration: dur, amplitude: 0.5) })
		};
	}

	lace {|length=0|
		pattern.pattern = pattern.pattern.lace(length);
	}

	permute {|n=0|
		pattern.pattern = pattern.pattern.permute(n);
	}




	// numbers, and Strings or Symbols that read as a number (W5 (d): base 25e98a1 moved Symbols
	// such as '5'; a String-only check left them). '3b', note names and rests are not numeric.
	prIsNumeric {|v|
		if( v.isKindOf(Symbol) ) { v = v.asString };
		^v.isNumber or: { v.isString and: { "^ *[-+]?([0-9]+[.]?[0-9]*|[.][0-9]+) *$".matchRegexp(v) } }
	}

	transport {|n=0, parameter|
		if( parameter == \degree ) {
			pattern.pattern = pattern.pattern.collect({|e|
				e.val = I8TScale.transposeDegreeToken(e.val, n);
				e
			});
			^this
		};
		// numbers and numeric strings move by n; rests, note names and anything else stay.
		// The old test used === (identity) on "0" / "0.0", which a parsed String never is, and
		// asInteger != 0, so "0" and "0.5" were never moved (spike, measured 2026-11-20).
		pattern.pattern = pattern.pattern.collect({|e|
			e.val = this.prTransportVal(e.val, n);
			e
		});
	}

	// a chord array moves element by element (605d930 moved [0,4,7] by 2 to [2,6,9]; review
	// 2026-11-20: the prIsNumeric check alone left chords unmoved). Non-numeric elements stay,
	// like single values; an I8TChord object (lazy, resolved at play time) is left as it is.
	prTransportVal {|v, n|
		if( v.isArray and: { v.isString.not } ) { ^v.collect {|x| this.prTransportVal(x, n) } };
		if( this.prIsNumeric(v) ) { ^v.asFloat + n };
		^v
	}


}
