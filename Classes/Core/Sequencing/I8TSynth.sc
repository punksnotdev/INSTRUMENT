I8TSynth : Sequenceable {

	classvar <warned; // warning messages already posted (warnOnce)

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


						// at once (R70), not at server.latency: an fx.set in the same block then
						// reaches it. Inside a sequenced \fx step it joins the step's bundle
						synth = Synth.new(
							synthdefName,
							args,
							target,
							\addBefore
						);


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

	// fx.room = 0.9 sets the control the way .set does; fx.room reads it back.
	// Anything else (a typo, a control this def lacks) warns once and does nothing (R7: never throws).
	doesNotUnderstand {|selector ... args|
		var str = selector.asString, setter = (str.last == $_) and: { args.size == 1 };
		var param = if(setter) { str.drop(-1).asSymbol } { selector };
		if( this.hasControl(param) ) {
			if( setter ) { this.set(param, args[0]); ^this };
			if( args.isEmpty ) { ^userParams[param] ?? { parameters !? {|p| p[param] } } };
		};
		this.warnUnknownControl(param);
	}

	controlNames {
		if( parameters.size > 0 ) { ^parameters.keys.asArray };
		^(SynthDescLib.global.at(synthdef.tryPerform(\name).asSymbol) !? {|d| d.controlNames.collect(_.asSymbol) } ? [])
	}

	hasControl {|param| ^this.controlNames.includes(param.asSymbol) }

	// one warning per def and name, naming the closest control when one is close
	warnUnknownControl {|param|
		var defName = synthdef.tryPerform(\name) ? name;
		var close = this.controlNames.reject {|c| [\inBus, \outBus].includes(c) }
			.minItem {|c| c.asString.editDistance(param.asString) };
		this.class.warnOnce("I8TSynth %: no control '%'%".format(defName, param,
			if( close.notNil and: { close.asString.editDistance(param.asString) <= 2 } ) { " (did you mean '%'?)".format(close) } { "" }
		));
	}

	// warns the first time it sees this message, answers whether it warned
	*warnOnce {|message|
		if( warned.isNil ) { warned = Set.new };
		if( warned.includes(message) ) { ^false };
		warned.add(message);
		message.warn;
		^true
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

	// a sequenced value that means "do nothing this step": nil, or the parser's "r"
	isRestValue {|v|
		if( v.isNil ) { ^true };
		if( v.isKindOf(String) || v.isKindOf(Symbol) ) { ^(v.asSymbol == \r) };
		^false
	}

}
