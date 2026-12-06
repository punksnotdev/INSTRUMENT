// instruments se va a tomar de nodegraph!

SequencerTrack
{

	classvar <>classSequencer;
	var <sequencer;

	var main;

	var <>parameterTracks;

	var <>instrument;
	var <>name;

	var <playing;

	var <>repeats;
	var <speed;
	var currentSpeed;
	var <>beats;


	var playNext;

	*new {|instrument_, main_|
		^super.new.init(instrument_, main_);
	}

	init {|instrument_, main_|

		main = main_;

		sequencer = classSequencer;

		if( (instrument_.isKindOf(Sequenceable) ), {
		// if( (instrument_.isKindOf(I8TInstrument) || instrument_.isKindOf(InstrumentGroup)), {
			instrument = instrument_;
			name = instrument.name;
		}, {
			name = instrument_;
		});

		repeats = 4;
		speed = 1;
		currentSpeed = 1;

		beats = 0;

		parameterTracks = IdentityDictionary.new;

	}



	play {|position|
		if( position != nil, { beats = position; });

		parameterTracks.do({|p| p.play(position); });

		^playing = true;
	}
	stop {|position|
		if( position != nil, { beats = position; });

		parameterTracks.do({|p| p.stop(position); });

		^playing = false;
	}

	addPattern {|parameter,key,pattern,play_parameters,test|
		var patternEvent;

		if( parameterTracks[ parameter ] == nil, {
			parameterTracks[ parameter ] = ParameterTrack.new( this, parameter, main );
		});


		patternEvent = parameterTracks[ parameter ].addPattern(key,pattern,play_parameters,test);

		if( test.isNil || test.asSymbol != \test ) {
			// when already playing, updateSequenceInfo schedules the swap on the next bar
			// R31d: also while panicked -- a seq is the user's own request, not an automatic
			// restart (R10: panic itself never restarts anything); resume then leaves it alone
			if( parameterTracks[ parameter ].playing != true ) {
				parameterTracks[ parameter ].play;
			};
		};


		^patternEvent;

	}

	// the parameter track, or nil with a warning when this track has none for `parameter`
	parameterTrackOrWarn {|parameter, action|
		var parameterTrack = parameterTracks[parameter];
		if( parameterTrack.isNil ) {
			("SequencerTrack %: % ignored, no parameter %".format(name, action, parameter.asCompileString)).warn;
		};
		^parameterTrack
	}

	// Clearing a parameter that has no patterns is not an error (fx_ clears \fx on a
	// fresh instrument), so clearPatterns returns silently. Removing a given pattern
	// and the getters warn: there the caller expected the parameter to exist
	// (e.g. a typo such as rm(\ampp, 0)).

	removePattern {|parameter,key|
		var parameterTrack = this.parameterTrackOrWarn(parameter, "rm");
		if( parameterTrack.isNil ) { ^nil };
		parameterTrack.removePattern(key);
	}

	removePatterns {|parameter,pattern|
		var parameterTrack = this.parameterTrackOrWarn(parameter, "removePatterns");
		if( parameterTrack.isNil ) { ^nil };
		parameterTrack.removePatterns(pattern);

	}

	clearPatterns {|parameter|
		var parameterTrack = parameterTracks[parameter];
		if( parameterTrack.isNil ) { ^nil };
		parameterTrack.clear;
	}



	getPattern{|parameter,key|
		var parameterTrack = this.parameterTrackOrWarn(parameter, "get");
		if( parameterTrack.isNil ) { ^nil };
		^parameterTrack.getPattern(key);
	}

	getPatterns{|parameter,key|
		var parameterTrack = this.parameterTrackOrWarn(parameter, "getPatterns");
		if( parameterTrack.isNil ) { ^nil };
		^parameterTrack.getPatterns();
	}


	setPatternParameters{|parameter,key,play_parameters|
		// TO-DO: implement set pattern! (ParameterTrack has no setPatternParameters yet)
		("SequencerTrack %: set(%, %) is not implemented yet, ignored".format(name, parameter.asCompileString, key.asCompileString)).warn;
	}


	speed_{|sp_|
		speed = sp_;
		parameterTracks.do({|t|
			t.speed = speed;
		});
	}

	shuffle {|amount, grid|
		parameterTracks.do({|t|
			t.shuffle = amount ? 0;
			if(grid.notNil) { t.shuffleGrid = grid };
		});
	}

	// Sequencer:panic (R10): hold every parameter track (anchors and pending changes kept for resume)
	hold {
		parameterTracks.do({|p| p.hold });
		^playing = false;
	}

	// Sequencer:resume -- play the parameter tracks in `held` (an IdentitySet) on the next bar line,
	// at the position each would be at had it kept playing (R31b; D3: a start pending at the panic lands
	// on the bar it was aimed at, ParameterTrack:resume).
	// seq-core E1: each track keeps its anchor, so no position is computed here (ParameterTrack:resume)
	resumeParameterTracks {|held|
		var any = false;
		// R31d: a track already playing again (seq'd while panicked) is left as it is
		parameterTracks.do({|p| if( held.includes(p) and: { p.playing != true } ) { p.resume; any = true } });
		if( any ) { playing = true };
	}

	go {|time|
		parameterTracks.do({|t|
			t.go(time);
		});
	}

}
