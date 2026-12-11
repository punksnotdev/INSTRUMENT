Sequenceable : I8TNode
{

	var <>sequencer;
	var <clock;
	var <>baseClock;

	var <playing;
	var <>amp;

	var <>nextPatternKey;

	var currentPatternEvent;
	var currentPattern;
	var currentParameter;
	var minSpeed;

	var multiPattern;


	*maxRepeat { ^256 }

	*new{|main_,name_|
		
		if(main_.notNil) {
			super.new(main_,name_);	
		};
		
		^super.new(main_,name_);
		
	}

	init{|main_,name_|
	
		multiPattern = false;
		clock = 1;
		nextPatternKey = 0;
		minSpeed=1/32;
		this.play;
	}

	remove{
		this.stop;
		this.sequencer.unregisterInstrument(this);
	}

	kill{
		this.remove(this);
	}

	setupSequencer {|sequencer_|		
		sequencer = sequencer_;
		sequencer.registerInstrument( this );
	}

	seq_ {|parameter_,pattern_|
		this.seq(parameter_,pattern_);
		^this;
	}

	// a bad pattern posts a warning instead of throwing; what was playing is
	// left as it was
	// A failed seq (caught error, unsupported pattern, multi-pattern without a
	// parameter) returns an I8TFailedSeq instead of this, so the rest of the
	// same chain (.reverse.x(5)...) can't change the pattern still playing;
	// the next statement on the instrument behaves normally.
	// The body runs through I8TGuard (its own Routine), not try: in sclang 3.13
	// a caught error corrupts the caller's stack when seq is called in operand
	// position ([i.k.seq(..)], "%".format(i.k.seq(..)), inside a collect).
	seq {|parameter_,pattern_,test_|
		var outcome = I8TGuard.run({ this.prSeq(parameter_, pattern_, test_) });
		if( outcome[1].notNil ) {
			("seq: " ++ outcome[1].errorString).warn;
			^I8TFailedSeq(this)
		};
		^if( outcome[0].isNil, { I8TFailedSeq(this) }, { this })
	}

	prSeq {|parameter_,pattern_,test_|

		var parameter;
		var pattern;

		var parameters;		

		if( parameter_.isKindOf(Symbol), {
			parameter = parameter_;
			pattern = pattern_;
		}, {

			if( parameter_.isKindOf(Array) || parameter_.isKindOf(String) || parameter_.isKindOf(SimpleNumber) ) {
				parameter = \trigger;
				pattern = if(parameter_.isKindOf(SimpleNumber), { parameter_.asString }, { parameter_ });
			};
		});

		if( pattern.isKindOf(Array), {


			var subarrays = pattern.select({|item| item.isKindOf(Array) });

			// TODO: mejorar chequeo. ahora está asumiendo que viene bien
			if( subarrays.size == pattern.size, {

				
				var subsubarrays = subarrays.select({|item| item.select({|subitem| subitem.isKindOf(Array) }).size == item.size });

				// seq([[..], [..]]) without a parameter re-entered seq with the
				// whole array as parameter_ forever (sclang hang)
				if( parameter_.isKindOf(Symbol).not ) {
					"seq: a multi-pattern needs a parameter, e.g. seq(\\note, [[...], [...]])".warn;
					^nil
				};


				
				this.multiPattern = true;

				// TODO: mejorar chequeo. ahora está asumiendo que viene bien
				if( subsubarrays.size == subarrays.size, {

					switch( parameter_,
						\note, {
							subarrays.do({|arr,index|
								this[index].note( arr[0] ).x( arr[1] )
							});
						}
					);


				}, {

					subarrays.do({|arr,index|
						this[index].seq( parameter_, arr )
					});

				});


				^this

			});
		});

		if( parameter.notNil && pattern.notNil, {

			parameters = this.orderPatternParameters(
				parameter,
				pattern
			);
			if( parameters.isNil ) {
				("seq: unsupported pattern " ++ pattern.cs.keep(80) ++ " for \\" ++ parameter).warn;
				^nil
			};
			currentParameter = parameters.parameter;

			if( sequencer.notNil, {

				currentPatternEvent = sequencer.addPattern(
					name,
					parameters.parameter,
					nextPatternKey,
					parameters.pattern,
					parameters.play_parameters,
					test_
				);

				if( currentPatternEvent.isKindOf(PatternEvent), {

					currentPattern = currentPatternEvent.pattern.pattern;

				});

			}, {
				"seq: Sequencer is nil".warn;
				^nil
			});
		}, {
			"seq: parameter or pattern is nil".warn;
			^nil
		});

		^this;

	}

	/* 'seq' shorthands */

	trigger_ {|pattern,test| this.trigger(pattern,test); }
	trigger {|pattern,test| this.seq(\trigger,pattern,test); }

	note_ {|pattern,test| this.note(pattern,test); }
	note {|pattern,test| this.seq(\note,pattern,test); }

	degree_ {|pattern,test| this.degree(pattern,test); }
	degree {|pattern,test| this.seq(\degree,pattern,test); }

	chord_ {|pattern,test| this.chord(pattern,test); }
	chord {|pattern,test| this.seq(\chord,pattern,test); }

	vol_ {|pattern,test| this.vol(pattern,test); }
	vol {|pattern,test| this.seq(\amp,pattern,test); }

	pan_ {|pattern,test| this.pan(pattern,test); }
	pan {|pattern,test| this.seq(\pan,pattern,test); }

	fx_ {|pattern,test| this.fx(pattern,test); }
	fx {|pattern,test|
		var p = pattern;
		if( p.isKindOf(SynthDef) || p.isKindOf(SynthDefVariant) || p.isKindOf(I8TFolder) ) {
			p = p.name.asSymbol;
		};
		this.seq(\fx,p,test);
	}

	fxSet_ {|pattern,test| this.fxSet(pattern,test); }
	fxSet {|pattern,test| this.seq(\fxSet,pattern,test); }



	rm {|parameter_,key_|

		var key = key_;
		var parameter = parameter_;


		if( parameter_ == \seq ) {
			parameter = \trigger;
		};

		if( sequencer.notNil, {
			if( parameter_.isNil, {

				sequencer.clearPatterns(name,\trigger);

			}, {
				if( key.isNil ) {

					if( parameter.isKindOf(Symbol) == true, {

						// clear all patterns
						sequencer.clearPatterns(name,parameter);

					}, {

						sequencer.clearPatterns(name,\trigger);

					});

				};
				if( key.notNil ) {

					sequencer.removePattern(name,parameter,key);

				};
			});
		}, {
			"rm: Sequencer is nil".warn;
		});


	}

	get {|parameter,key|
		^sequencer.getPattern(name,parameter,key);
	}
	set {|parameter,key,parameters|
		^sequencer.setPatternParameters(name,parameter,key,parameters);
	}


	play {|position|

		playing = true;

		if( sequencer.notNil ) {
			^sequencer.playInstrument( this, position );
		}
	}

	pause {|position|

		playing = false;

		if( sequencer.notNil ) {
			^sequencer.stopInstrument( this );
		}
	}

	stop {|position|

		playing = false;

		if( sequencer.notNil ) {
			^sequencer.stopInstrument( this );
		}
	}

	stopParameter {|parameter_, clear_, position|
		var track;
		var pTrack;
		var shouldClear = false;

		if( clear_.notNil ) {
			if( clear_.isKindOf(Number), {
				shouldClear = (clear_ != 0);
			}, {
				shouldClear = (clear_ == true);
			});
		};

		if( sequencer.notNil ) {
			track = sequencer.sequencerTracks[name];
			if( track.notNil ) {
				pTrack = track.parameterTracks[parameter_];
				if( shouldClear && pTrack.notNil ) {
					pTrack.clear;
				};
				if( pTrack.notNil ) {
					pTrack.stop(position);
				};
			};
		};
	}

	// R9: i.k.go(time) jumps on the next bar line (Sequencer:atNextBar, where
	// ParameterTrack:go restarts on the bar); now: true jumps right away
	go{|time, now = false|
		var jump;
		if( time.notNil and: { time.isKindOf(Number).not } ) {
			("go: time must be a number, got " ++ time.cs).warn;
		};
		if( time.isKindOf(Number)) {
			jump = {
				var track = sequencer.sequencerTracks[name];
				if( track.notNil ) { track.parameterTracks.collect{|pTrack| pTrack.go(time) } };
			};
			if( now == true, jump, { sequencer.atNextBar(jump) });
		};
	}


	setClock{|speed_|
		if( this.prValidClock(speed_) ) {

			var newClock = speed_;
			if( baseClock.notNil) {
				newClock = speed_ * baseClock;
			};
			sequencer.setSpeed(name,newClock);

		}

	}


	clock_{|speed_|


		if( this.prValidClock(speed_) ) {

			baseClock=speed_;
			clock=speed_;
			sequencer.setSpeed(name,speed_);

		}
	}



	// `speed_>0 && speed_ < 256` parsed as ((speed_>0) && speed_) < 256 and
	// threw 'False <' for 0 / negatives
	prValidClock {|speed_|
		if( speed_.isKindOf(Number) and: { speed_ > 0 } and: { speed_ < 256 } ) { ^true };
		("clock: expected a number > 0 and < 256, got " ++ speed_.cs).warn;
		^false
	}

	patterns {|parameter|
		^sequencer.sequencerTracks[name].parameterTracks[parameter].patterns;
	}
	sequence {|parameter|
		^sequencer.sequencerTracks[name].parameterTracks[parameter].sequence;
	}

	at {|key|
		nextPatternKey = key;
		^this
	}



	// Pattern Functions:



	shuffle {|amount, grid|
		sequencer.sequencerTracks[name].shuffle(amount, grid);
	}

	speed {|n|

		// if( this.multiPattern ) {

		// 	"MULTIPATTERN".warn;

		// 	^this

		// };

		if(n.isKindOf(Number)) {
			var speed = max(n.asFloat,minSpeed);
			if( n < minSpeed ) {
				("speed set to min speed value:" ++ minSpeed).warn
			};
			if( currentPatternEvent.isKindOf(PatternEvent) ) {
				currentPatternEvent.parameters[\speed]=speed;
			};
		};
		this.updateSequence();
	}

	speed_ {|n| this.speed(n) }


	repeat {|n|
		// x(inf) built an endless repetition loop (sclang hang). Accept finite
		// numbers >= 0 (x0 is left as it was), clamp to maxRepeat.
		if( n.notNil and: { n.isKindOf(Number).not or: { n.isNaN } or: { n.abs == inf } or: { n < 0 } } ) {
			("x/repeat: expected a finite number >= 0, got " ++ n.cs).warn;
			^this
		};
		if( n.isKindOf(Number) and: { n > this.class.maxRepeat } ) {
			("x/repeat: clamped to " ++ this.class.maxRepeat).warn;
			n = this.class.maxRepeat;
		};
		if(n.isKindOf(Number)) {
			if(currentPatternEvent.isKindOf(PatternEvent)) {
				currentPatternEvent.parameters[\repeat]=n.ceil.asInteger;
			};
		};
		this.updateSequence();
	}

	// 'repeat' aliases:
	do {|n| this.repeat(n); }
	x {|n| this.repeat(n); }
	one {|n| this.repeat(1); }


	waitBefore {|n|
		if( this.prNoPattern(\waitBefore) ) { ^this };
		if(n.isKindOf(Number)) {
			var speed = max(n.asFloat,0.01);

			currentPatternEvent.parameters[\waitBefore]=speed;
		};
		this.updateSequence();
	}



	// Pattern Transformation:


	reverse {
		if( this.prNoPattern(\reverse) ) { ^this };
		currentPatternEvent.reverse;
		this.updateSequence();
	}

	mirror {
		if( this.prNoPattern(\mirror) ) { ^this };
		currentPatternEvent.mirror();
		this.updateSequence();
	}
	mirror1 {
		if( this.prNoPattern(\mirror1) ) { ^this };
		currentPatternEvent.mirror1();
		this.updateSequence();
	}
	mirror2 {
		if( this.prNoPattern(\mirror2) ) { ^this };
		currentPatternEvent.mirror2();
		this.updateSequence();
	}

	pyramid {
		if( this.prNoPattern(\pyramid) ) { ^this };
		currentPatternEvent.pyramid;
		this.updateSequence();
	}

	random {
		if( this.prNoPattern(\random) ) { ^this };
		currentPatternEvent.random;
		this.updateSequence();
	}

	maybe {|probability=0.5|
		if( this.prNoPattern(\maybe) ) { ^this };
		currentPatternEvent.maybe(probability);
		this.updateSequence();
	}


	rotate {|n=0|
		if( this.prNoPattern(\rotate) ) { ^this };
		currentPatternEvent.rotate(n);
		this.updateSequence();
	}

	shift {|n=0|
		if( this.prNoPattern(\shift) ) { ^this };
		currentPatternEvent.shift(n);
		this.updateSequence();
	}

	lace {|length=0|
		if( this.prNoPattern(\lace) ) { ^this };
		currentPatternEvent.lace(length);
		this.updateSequence();
	}

	permute {|n=0|
		if( this.prNoPattern(\permute) ) { ^this };
		currentPatternEvent.permute(n);
		this.updateSequence();
	}



	// transpose the current pattern by n: semitones for notes, scale steps for degrees (accidentals kept)
	transpose {|n=0| ^this.prTranspose(n, \transpose) }
	// chores (f): the old, misspelled name; kept, it does what transpose does
	transport {|n=0| ^this.prTranspose(n, \transport) }
	prTranspose {|n, what|
		if( this.prNoPattern(what) ) { ^this };
		currentPatternEvent.transport(n, currentParameter);
		this.updateSequence();
	}

	
	// utils, helpers

	updateSequence {
		if( currentParameter.notNil ) {
			sequencer.updateSequenceInfo( name, currentParameter );
		};
		^this;
	}

	orderPatternParameters {

		arg
		parameter_,
		pattern_,
		play_parameters_;

		var
		parameter,
		pattern,
		play_parameters;

		// if first argument not a symbol, its not a parameter. use default 'trigger'

		if( parameter_.isKindOf(Symbol) == true, {

			parameter = parameter_;

			if( pattern_.isKindOf(String) || pattern_.isKindOf(Array) || pattern_.isKindOf(SimpleNumber), {

				pattern = if(pattern_.isKindOf(SimpleNumber), { pattern_.asString }, { pattern_ });

			}, {

				// a single note name / chord symbol / chord object: a one-step pattern
				// (i.bass.note(\C), i.bass.chord(\Cm), i.bass.note(C(0, \m)))
				if( pattern_.isKindOf(Symbol) || pattern_.isKindOf(I8TChord), {
					pattern = [pattern_];
				}, {
					^nil;
				});

			});

			if( play_parameters_.isKindOf(Array) ) {
				play_parameters = play_parameters_;
			};

		},
		{

			if( (parameter_.isKindOf(String) || parameter_.isKindOf(Array) || parameter_.isKindOf(SimpleNumber) ), {

				pattern = if(parameter_.isKindOf(SimpleNumber), { parameter_.asString }, { parameter_ });


			}, {
				^nil
			});

			parameter = \trigger;

		});

		^(
			parameter: parameter,
			pattern: pattern,
			play_parameters: play_parameters
		)

	}

	pattern {
		^currentPattern
	}

	duration {
		if( currentPattern.isNil ) { ^0 };
		^currentPattern.collect({|e| e.duration }).sum()
	}

	// pattern transforms need a pattern from an earlier seq
	prNoPattern {|what|
		if( currentPatternEvent.isKindOf(PatternEvent) ) { ^false };
		("%: no pattern yet (call seq first)".format(what)).warn;
		^true
	}

}
