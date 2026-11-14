I8TSynth : Sequenceable {

	var <>synthdef;
	var <>synth;
	var <>userParams;
	var <stoppedTrackOnFree;

	*new { arg name, synthdef, args, target, addAction=\addToHead;
		^super.new.init(name, graph,synthdef, args, target, addAction)

	}


	*before { arg name, target, synthdef, args;
		^this.new(name, synthdef, args, target, \addBefore)
	}


	free { arg target, synthdef, args;
		var track;
		// stop this synth's sequencing so nothing is sent to the freed node (patterns are kept)
		if( sequencer.notNil ) {
			track = sequencer.sequencerTracks[name];
			if( track.notNil and: { track.instrument === this } ) {
				if( track.parameterTracks.any({|p| p.playing == true }) ) { stoppedTrackOnFree = true };
				track.stop;
			};
		};
		if(synth.isKindOf(Synth)) {
			^synth.free;
		}
	}

	// a replacement registered under the same name (fx re-evaluation) resumes the track its predecessor
	// stopped, but only while INSTRUMENT is playing
	setupSequencer {|sequencer_|
		var previous = sequencer_.sequencerTracks[name] !? {|t| t.instrument };
		super.setupSequencer(sequencer_);
		if(
			previous.isKindOf(I8TSynth) and: { previous !== this } and: { previous.stoppedTrackOnFree == true }
			and: { main.notNil and: { main.playing == true } }
		) {
			sequencer_.sequencerTracks[name].play;
		};
	}

	set { arg ...args;
		if(synth.isKindOf(Synth)) {
			if(userParams.isNil) { userParams = IdentityDictionary.new };
			userParams[args[0]] = args[1];
			^synth.set(args[0],args[1]);
		}
	}

	reset {|param|
		if(param.notNil) {
			if(userParams.notNil) { userParams.removeAt(param) };
			if(parameters[param].notNil && synth.isKindOf(Synth)) {
				synth.set(param, parameters[param]);
			};
		} {
			if(userParams.notNil) {
				userParams.keysValuesDo({|k,v|
					if(parameters[k].notNil && synth.isKindOf(Synth)) {
						synth.set(k, parameters[k]);
					};
				});
			};
			userParams = IdentityDictionary.new;
		};
	}

	clear {|param| this.reset(param) }



	init { arg name_, main_, synthdef, args, target, addAction;

		super.init;

		name = name_;
		userParams = IdentityDictionary.new;

		if( synthdef.notNil ) {

			parameters = IdentityDictionary.new;

			if( this.validateSynthDef(synthdef) ) {


				this.synthdef = synthdef;

				switch( addAction,
					\addBefore, {

						var synthdefName;

						if( parameters.notNil ) {

							if( synthdef.isKindOf(SynthDef)
							){
								synthdef.allControlNames.collect({|n|
									parameters[n.name.asSymbol]=n.defaultValue;
								});
							};
							if( synthdef.isKindOf(SynthDefVariant)
							) {
								synthdef.synthdef.allControlNames.collect({|n|
									parameters[n.name.asSymbol]=n.defaultValue;
								});
							};
						};

						synthdefName = synthdef.name.asSymbol;


						main_.server.bind { 
							synth = Synth.new(
								synthdefName,
								args,
								target,
								\addBefore
							);
						};


						main = main_;

						^this
					}
				);

			};
		};


	}

	validateSynthDef {|synthdef|
		^(graph.validateSynthName(synthdef) || graph.validateSynthDef(synthdef))
	}

	doesNotUnderstand {

		arg selector ... args;

		["doesNotUnderstand: selector", selector].postln;
		["doesNotUnderstand: args", args].postln;



	}


	trigger {|name,event|

		if( name.isKindOf(Symbol) && event.isKindOf(Event) ) {
			var value = event.val;
			if( this.isRestValue(value).not ) {
				// the parser hands over Strings: send numbers, not "0.1"
				if( value.isKindOf(String) and: { "^[-+]?([0-9]+\\.?[0-9]*|\\.[0-9]+)$".matchRegexp(value) } ) {
					value = value.asFloat;
				};
				synth.set(name,value);
			}
		}
	}

	// a sequenced value that means "do nothing this step": nil, or the parser's "r" / "rest"
	isRestValue {|v|
		if( v.isNil ) { ^true };
		if( v.isKindOf(String) || v.isKindOf(Symbol) ) { ^[\r, \rest].includes(v.asSymbol) };
		^false
	}

}
