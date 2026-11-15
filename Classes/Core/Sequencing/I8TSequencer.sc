// sequencerTracks se va a tomar de nodegraph!
//defaultRepetitions

Sequencer : I8TNode
{

	var <sequencerTracks;

	var <>speed;
	var <>repeat;

	var patterns;
	var sequence;

	var <barRoutine;
	var <beatRoutine;

	var playing;

	var beats;

	var <singleFunctions;
	var <>repeatFunctions;

	var main;


	var loopers;


	var >printBeats;

	// function -> Set of error messages already warned about (processSingle/RepeatFunctions)
	var <functionErrors;
	var functionErrorsFullBar;   // function -> bar of the last "too many distinct errors" warning


	// V2
	var <queue;
	var <timeSignature;

	// END V2



	*new {|main_|
		// ^super.new.initV2(main_);
		^super.new.init(main_);
	}

	init {|main_|

		this.initV2(main_);

		main = main_;

		SequencerTrack.classSequencer = this;
		SequencerEvent.classSequencer = this;

		singleFunctions = IdentityDictionary.new;
		repeatFunctions = IdentityDictionary.new;

		sequencerTracks = IdentityDictionary.new();

		loopers = IdentityDictionary.new;

		beats = 0;
		speed = 1;
		repeat = 1;

		playing = true;

		printBeats = false;

	}



	setupLooper{|looper|
		loopers[looper]=IdentityDictionary.new;
		8.do{|j|
			loopers[looper][j]=IdentityDictionary.new;
		}
	}


	play {

		playing = true;

		// Stop existing routines if any
		if(barRoutine.notNil) { barRoutine.stop; barRoutine = nil };
		if(beatRoutine.notNil) { beatRoutine.stop; beatRoutine = nil };

		// Bar callback — fires at bar boundaries for queue/looper processing
		barRoutine = Routine({
			loop {
				this.queueDo(\stop);
				this.queueDo(\go);
				this.queueDo(\play);
				this.processLoopers;
				// wait to the next multiple of the bar length from beat 0 (the rule
				// ParameterTrack:waitOrRestart uses), not N beats from the last bar,
				// so both agree after a time-signature change
				this.waitToNextBar;
			};
		}).play(main.clock, quant: timeSignature.beats);

		// Beat callback — fires every beat for functions and beat counting
		beatRoutine = Routine({
			loop {
				this.processSingleFunctions;
				this.processRepeatFunctions;

				if( printBeats ) { beats.postln };

				beats = beats + 1;
				1.wait;
			};
		}).play(main.clock, quant: 1);

	}

	// must be called from the bar routine
	waitToNextBar {
		var barLength = timeSignature.beats, tolerance = 1e-6, now = thisThread.beats;
		((((now + tolerance) / barLength).floor + 1) * barLength - now).wait;
	}

	processLoopers {
		// keys are the looper objects and their layer indices
		loopers.keysValuesDo({|looper, stateArray|
			stateArray.keysValuesDo({|stateIndex, state|
				// one failing looper must not kill the bar routine; its pending action is dropped
				// (I8TGuard, not try: see ParameterTrack:play)
				var error = I8TGuard.run({
					switch( state,
						\awaitingRec, {
							looper.performRec(stateIndex);
							loopers[looper][stateIndex] = \recording;
						},
						\awaitingStart, {
							looper.performStart(stateIndex);
							loopers[looper][stateIndex] = \playing;
						},
						\awaitingStop, {
							looper.performStop(stateIndex);
							loopers[looper][stateIndex] = \stopped;
						}
					);
				})[1];
				if( error.notNil ) {
					loopers[looper][stateIndex] = \failed;
					("Sequencer: looper % layer % (%) failed: %".format(looper, stateIndex, state, error.tryPerform(\errorString) ? error)).warn;
				};
			});
		});
	}

	// warn once per function per distinct error message (a failing every() would warn on each call).
	// Bounded over a long set: entries of functions no longer scheduled are dropped, and at most
	// 16 distinct messages are stored per function; once full, new ones are warned at most once per bar.
	reportFunctionError {|function, label, error|
		var message = (error.tryPerform(\errorString) ? error).asString;
		var messages, bar;
		if(functionErrors.isNil) { functionErrors = IdentityDictionary.new; functionErrorsFullBar = IdentityDictionary.new };
		if(functionErrors[function].isNil) {
			this.pruneFunctionErrors;
			functionErrors[function] = Set.new;
		};
		messages = functionErrors[function];
		if(messages.includes(message)) { ^this };
		if(messages.size < 16) {
			messages.add(message);
			("Sequencer: % failed (further identical errors are not reported): %".format(label, message)).warn;
		} {
			bar = (thisThread.beats / timeSignature.beats).floor;
			if(functionErrorsFullBar[function] != bar) {
				functionErrorsFullBar[function] = bar;
				("Sequencer: % failed (too many distinct errors, reporting at most once per bar): %".format(label, message)).warn;
			};
		};
	}

	// drop error records of functions that are no longer in repeatFunctions / singleFunctions
	pruneFunctionErrors {
		var live = IdentitySet.new;
		repeatFunctions.do({|list| list.do({|rf| live.add(rf[\function]) }) });
		singleFunctions.do({|f| live.add(f) });
		functionErrors.keys.copy.do({|f|
			if(live.includes(f).not) { functionErrors.removeAt(f); functionErrorsFullBar.removeAt(f) };
		});
	}

	processSingleFunctions {
		if( singleFunctions[beats].isKindOf(Function) ) {
			// one failing function must not kill the beat routine (I8TGuard, not try:
			// see ParameterTrack:play; a function that waits is cut short there)
			var function = singleFunctions[beats];
			var error = I8TGuard.run({ function.value() })[1];
			if( error.notNil ) {
				this.reportFunctionError(function, "function at beat %".format(beats), error);
			};
		};
	}

	processRepeatFunctions {
		repeatFunctions.keysValuesDo({|k, f|
			f.do({|rf, l|
				var offset = 0;
				if(rf.offset.isInteger) {
					offset = rf.offset;
				};
				if( (beats - offset) % k.asInteger == 0 ) {
					// one failing function must not kill the beat routine (I8TGuard, not try:
					// see ParameterTrack:play; a function that waits is cut short there)
					var error = I8TGuard.run({ rf.function.value() })[1];
					if( error.notNil ) {
						this.reportFunctionError(rf[\function], // (rf.function would call it again)
							"function every % beats".format(k), error);
					};
				};
			});
		});
	}

	pause {
		playing = false;
		if(barRoutine.notNil) { barRoutine.stop; barRoutine = nil };
		if(beatRoutine.notNil) { beatRoutine.stop; beatRoutine = nil };
		sequencerTracks.do({|track| track.stop });
	}

	stop {
		playing = false;
		if(barRoutine.notNil) { barRoutine.stop; barRoutine = nil };
		if(beatRoutine.notNil) { beatRoutine.stop; beatRoutine = nil };
		sequencerTracks.do({|track| track.stop });
		this.go(0);
	}

	rewind {
		this.go(0);
	}


	go {|time|
		beats = time ? 0;
		sequencerTracks.do({|track|
			track.go( time );
		});
	}


	playInstrument {|instrument, position|

		sequencerTracks[instrument.name].play;
		// this.addToQueue(\play,(
		// 	item: sequencerTracks[instrument.name],
		// 	data: (
		// 		position: position
		// 	)
		// ));

		main.displayTracks();
	}

	stopInstrument {|instrument|
		sequencerTracks[instrument.name].stop();
		// this.addToQueue(\stop,(
		// 	item: sequencerTracks[instrument.name],
		// ));
		main.displayTracks();
	}


	registerInstrument {|instrument|
		this.createTrack(instrument);
	}
	unregisterInstrument {|instrument|
		this.deleteTrack(instrument);
	}


	seq {|track,parameter,key,pattern,play_parameters,test|
		^this.addPattern(track,parameter,key,pattern,play_parameters,test);
	}

	addPattern {|track,parameter,key,pattern,parameters,test|

		var patternEvent;
		var sequencerTrack;

		sequencerTrack = sequencerTracks[ track ];


		if( sequencerTrack.notNil, {

			patternEvent = sequencerTrack.addPattern(parameter,key,pattern,parameters,test);

			if( patternEvent.isKindOf(PatternEvent)) {

				if( patternEvent.pattern.totalDuration > 0 ) {

					var patternInfo = (
						track: track,
						pattern: pattern,
						beats:patternEvent.pattern.totalDuration,
						param:parameter,
						key:key,
						event: patternEvent
					);


					if( test.asSymbol != \test, {
						("Added pattern: "++track++"."++parameter++": "++key).postln;
					}, {
						("Test pattern: "++track++"."++parameter++": "++key).postln;
					});
					("Duration: " ++ patternEvent.pattern.totalDuration).postln;

				}
				^patternEvent;

			};

		}, {

			"Sequencer Track is nil".warn;

		});

	}
	updateSequenceInfo {|track,parameter|
		var sequencerTrack = sequencerTracks[track];
		if(sequencerTrack.notNil) {
			sequencerTrack.parameterTracks[parameter].updateSequenceInfo;
		};
	}
	removePattern {|track,parameter,key|
		var sequencerTrack = sequencerTracks[ track ];
		sequencerTrack.removePattern(parameter,key);
	}
	clearPatterns {|track,parameter|
		var sequencerTrack = sequencerTracks[ track ];
		if(sequencerTrack.notNil) {
			sequencerTrack.clearPatterns(parameter);
		};
	}

	getPattern {|track,parameter,key|
		var sequencerTrack = sequencerTracks[ track ];
		if(sequencerTrack.notNil) {
			^sequencerTrack.getPattern(parameter,key);
		};
	}

	getPatterns {|track,parameter|
		var sequencerTrack = sequencerTracks[ track ];
		if(sequencerTrack.notNil) {
			^sequencerTrack.getPatterns(parameter);
		};
	}

	setPatternParameters {|track,parameter,key,play_parameters|
		^sequencerTracks[ track ].setPatternParameters(parameter,key,play_parameters);
	}

	// the key a track is stored under: the name for any Sequenceable
	// (I8TInstrument, InstrumentGroup, ...), the object itself otherwise
	trackKey {|instrument|
		^if( instrument.isKindOf(Sequenceable), { instrument.name }, { instrument });
	}

	createTrack {|instrument|

		var key = this.trackKey(instrument);
		var isNew = sequencerTracks[key].isNil;

		if( ( instrument.isKindOf(Sequenceable) ), {
		// if( ( instrument.isKindOf(I8TInstrument) || instrument.isKindOf(InstrumentGroup) ), {

			if( isNew, {
				sequencerTracks[key] = SequencerTrack.new(instrument, main );
			}, {
				sequencerTracks[key].instrument = instrument;
			});

		}, {

			if( isNew, {
				sequencerTracks[key] = SequencerTrack.new(instrument);
			});

		});

		// For a Sequenceable this used to look the track up by the object, so it
		// never ran: only a new, empty one is played now, so re-registering an
		// instrument does not restart a track that was stopped.
		if( isNew or: { instrument.isKindOf(Sequenceable).not } ) { sequencerTracks[key].play };

	}

	deleteTrack {|instrument|

		var key = this.trackKey(instrument);

		if( sequencerTracks[key].notNil ) {
			sequencerTracks[key].stop;
			sequencerTracks.removeAt(key);
		};

		main.displayTracks();


	}

	setSpeed{|name_,speed_|
		sequencerTracks[name_].speed = speed_;
	}


	makeCanonVoice {|voice|

		var voiceStr = "";

	    voice.notes.do({|n,i|
			voiceStr = voiceStr ++ n.asString;
			if( voice.durs[i] > 0, {
				voiceStr = voiceStr ++ ":"++voice.durs[i].asString
			});
			voiceStr = voiceStr ++ " "
	    });

		^voiceStr

	}

	clearRepeatFunctions {
		repeatFunctions = IdentityDictionary.new;
	}


	recLooper {|looper,layer|
		if( layer.isNil ) {
			layer = 0;
		};
		if( loopers[looper].isNil, {
			this.setupLooper( looper );
		});
		loopers[looper][layer] = \awaitingRec;
	}
	startLooper {|looper,layer|
		if( layer.isNil ) {
			layer = 0;
		};
		if( loopers[looper].isNil ) {
			"Sequencer: startLooper ignored, this looper never recorded".warn;
			^this
		};
		loopers[looper][layer] = \awaitingStart;
	}
	stopLooper {|looper,layer|
		if( layer.isNil ) {
			layer = 0;
		};
		if( loopers[looper].isNil ) {
			"Sequencer: stopLooper ignored, this looper never recorded".warn;
			^this
		};
		loopers[looper][layer] = \awaitingStop;
	}
}
