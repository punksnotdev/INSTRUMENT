I8TSynthPlayer : I8TSynthInstrument
{

	// fallback when octave is nil or not a number; matches the default set in I8TInstrument.init
	classvar <defaultOctave = 4;

	var <>mode;

	var synth_parameters;

	var pressedKeys;
	var currentPressedKey;
	var lastPressedKey;

	var autostart;

	var creatingSynth;

	var main;

	*new{|synthdef_,name_, main_|
		if(
			main_.isKindOf(I8TMain) &&
			(
				synthdef_.isKindOf(SynthDef)
				||
				synthdef_.isKindOf(SynthDefVariant)
			)
		, {

			var instance;
			instance = super.new(synthdef_.name.asSymbol,main_);
			
			instance.init(main_,synthdef_,synthdef_.name.asSymbol);
			
			^instance

		}, {

			^nil;

		});
	}

	init{|main_,synthdef_,name_|
		if( main_.isKindOf(I8TMain) && synthdef_.notNil ) {

			mode = \poly;

			pressedKeys = IdentityDictionary.new;

			creatingSynth = false;
			
			if( synthdef_.notNil, {
				
				if((
					synthdef_.isKindOf(SynthDef)
					||
					synthdef_.isKindOf(SynthDesc)
					||
					synthdef_.isKindOf(SynthDefVariant)
				)) {				
					synthdef = synthdef_;
					name = synthdef.name.asSymbol;
				};

				if( synthdef_.isKindOf(SynthDefVariant) ) {				
					synth_parameters=synth_parameters++synthdef_.parameters;
				};

				if(
					(
						synthdef_.isKindOf(Symbol)
						||
						synthdef_.isKindOf(String)
					)
				) {		
					

					if(main_.synths.notNil && main_.synths[synthdef_].notNil, {							
						synthdef = main_.synths[synthdef_.asSymbol];
						name = synthdef_.asSymbol;

					}, {					
						("SynthDef "++synthdef_++" doesn't exit in Library").warn;

					});

				};

				// this.createSynth([\out,outbus]);
				synth_parameters = IdentityDictionary.new;
				
				main = main_;
				
				^super.init(main_,name);

			});

		};

	}



	synthdef_{|synthdef_|

		synthdef = synthdef_;
		// if( synth_parameters.isKindOf(IdentityDictionary) == false, {
		// 	synth_parameters=IdentityDictionary.new;
		// });

		// this.createSynth([\out,outbus]);

		^synthdef

	}

	createSynth {|parameters|
			
		if( synthdef.notNil, {

			if( fxSynth.isKindOf(Synth), {

				
				main.server.bind {
					synth = Synth.new( 
						synthdef.name.asSymbol, parameters++[\out,fxBus],
						fxSynth,
						\addToBefore
					);
				};

				synth.register;
			}, {
				
				main.server.bind {
					synth = Synth.new( 
						synthdef.name.asSymbol, parameters,
						group,
						\addToHead
					);
					
					synth.register;
				};

			});


		}, {
			"SynthDef is nil".warn;
		});

		creatingSynth = false;


	}


	doOperation {|value|

		switch( value.operation,
			\maybe, {

				if( 1.0.rand < value.probability, {
					^value.val;
				}, {
					^\r;
				});

			},
			\or, {
				^value.val.choose;

			},
		);

	}

	doValue {|val|
		if( val.val.isKindOf(Event), {
			if( val.val.operation.notNil ) {
				^this.doOperation( val.val );
			};
		}, {
			if( val.operation.notNil ) {
				 ^this.doOperation( val );
			};
		});

	}

	isNumericString {|str|
		var hasDigit = false;
		var ok = true;
		if(str.isKindOf(String) == false) { ^false; };
		str.do({|ch, i|
			if(ch.isDecDigit) {
				hasDigit = true;
			} {
				if((ch == $.) || (ch == $-) || (ch == $+)) {
					if(((ch == $-) || (ch == $+)) && (i != 0)) {
						ok = false;
					};
				} {
					ok = false;
				};
			};
		});
		^(ok && hasDigit);
	}

	// a sequenced value that means "do nothing this step": nil, or the parser's "r"
	isRestValue {|v|
		if( v.isNil ) { ^true };
		if( v.isKindOf(String) || v.isKindOf(Symbol) ) { ^(v.asSymbol == \r) };
		^false
	}

	coerceNumericValue {|parameter, value|
		var v = value;
		if(v.isKindOf(String)) {
			if(this.isNumericString(v)) {
				v = v.asFloat;
			};
		};
		^v
	}

	collectControlNames {
		var controls;
		controls = nil;

		if(synthdef.isKindOf(SynthDefVariant)) {
			if(
				synthdef.synthdef.notNil
				&&
				synthdef.synthdef.respondsTo(\allControlNames)
			) {
				controls = synthdef.synthdef.allControlNames;
			};
		};

		if(controls.isNil && synthdef.notNil && synthdef.respondsTo(\allControlNames)) {
			controls = synthdef.allControlNames;
		};

		if(controls.isNil && synthdef.isKindOf(SynthDesc) && synthdef.respondsTo(\controls)) {
			controls = synthdef.controls;
		};

		if(controls.isNil) {
			controls = List.new;
		};

		^controls;
	}

	hasControl {|controlName|
		var key = controlName.asSymbol;
		^this.collectControlNames.any({|ctrl|
			var ctrlName;
			if(ctrl.respondsTo(\name)) {
				ctrlName = ctrl.name;
			} {
				if(ctrl.isKindOf(Symbol) || ctrl.isKindOf(String)) {
					ctrlName = ctrl.asSymbol;
				};
			};
			(ctrlName.notNil) && (ctrlName.asSymbol == key);
		});
	}

	hasGateControl {
		^this.hasControl(\gate);
	}

	getPolyGateBeats {|event|
		var gateDuration;
		var legato;

		if(event.isKindOf(Event), {
			gateDuration = event[\gateDuration];
			if(gateDuration.isNil) {
				gateDuration = event.duration;
			};
			legato = event.legato;
		});

		if(gateDuration.isNil || (gateDuration.asFloat <= 0)) {
			gateDuration = 0.25;
		};

		if(legato.isNil && synth_parameters.notNil) {
			legato = synth_parameters[\legato];
		};
		if(legato.isNil) {
			legato = 0.98;
		};

		^((gateDuration.asFloat * legato.asFloat).max(0.01));
	}

	schedulePolyGateRelease {|targetSynth, event|
		var holdBeats;
		if(targetSynth.isKindOf(Synth) == false) { ^nil; };
		if(this.hasGateControl.not) { ^nil; };
		if(main.isNil || main.clock.isNil) { ^nil; };

		holdBeats = this.getPolyGateBeats(event);

		// No isPlaying guard: a note shorter than server.latency has not started yet
		// when this fires. Sending with latency keeps the release after its s_new.
		// NodeWatcher keeps a registered synth from creation until /n_end, so a synth
		// that already freed itself (perc envelope, DetectSilence) is not sent a gate-0.
		main.clock.sched(holdBeats, {
			if( NodeWatcher.newFrom(main.server).nodes[targetSynth.nodeID] === targetSynth ) {
				main.server.makeBundle(main.server.latency, { targetSynth.set(\gate,0) });
			};
			nil;
		});
	}

	// note / degree / chord values: resolve them to pitches (key and scale applied) and play each one.
	// Chords (comma strings, arrays, C(...), roman numerals) play all their notes; only the last keeps the duration.
	playPitchEvent {|event, kind|
		var gateDuration = event[\gateDuration] ?? { event.duration };
		var pitches = this.resolvePitches(event.val, kind);
		var useOctave = if( octave.isKindOf(Number) ) { octave } { defaultOctave };
		if( pitches.isNil ) { ^this };
		pitches.do({|p, i|
			var nE = event.copy;
			nE.val = p;
			nE[\gateDuration] = gateDuration;
			if( i < (pitches.size - 1) ) {
				nE.duration = 0;
			};
			this.playMidiNote((useOctave*12) + p, nE);
		});
	}

	playMidiNote {|note, event|
		var amp = event.amplitude;
		var rel = event.rel;
		var use_synth_parameters;

		if( (note >= 0) && (note < 128) ) {

			if( event.amplitude.isNil ) {
				amp = 0.5;
			};

			use_synth_parameters = synth_parameters;

			if( ((synth_parameters.notNil) && (synth_parameters[\amp].notNil)), {
				var computed_params;
				if( synth_parameters[\amp].isKindOf(Number) ) { amp = amp * synth_parameters[\amp] };

				computed_params = synth_parameters.copy;
				computed_params.removeAt(\amp);
				use_synth_parameters = computed_params;
			});

			if( amp.asFloat > 0, {

					switch(mode,

						\poly, {
							var createdSynth;

							var synthArgs = [
								\t_trig,1,
								\freq,(note).midicps,
							\note,note,
							\amp, amp,
							\out, outbus
						];

						if( rel.notNil ) {
							synthArgs = synthArgs++[\rel, rel]
						};

							this.createSynth(synthArgs++this.createParametersArray(use_synth_parameters)
							);

							createdSynth = synth;
							this.schedulePolyGateRelease(createdSynth, event);

						},

					\mono, {

						if( synth.isKindOf(Synth), {

							if( synth.isPlaying == false, {
								synth = nil;
							});
						});

						pressedKeys[note] = true;

						if( synth.isNil , {
							if( creatingSynth == false, {

								var synthArgs = [
									\t_trig,1,
									\freq,(note).midicps,
									\note,note,
									\amp, amp,
									\rel, rel,
									\legato,0,
									\out, outbus
								];

								if( rel.notNil ) {
									synthArgs = synthArgs++[\rel, rel]
								};

								creatingSynth = true;
								this.createSynth(synthArgs++this.createParametersArray(use_synth_parameters));

							});


						}, {

							if( (synth.isKindOf(Synth) && synth.isPlaying)) {
								synth.set(\amp,amp);
								synth.set(\gate,1);

								if(pressedKeys.size==1, {

									synth.set(\legato,0);

								}, {

									synth.set(\legato,use_synth_parameters[\legato]);

								});

								synth.set(\freq,note.midicps);

							}

						});

					}
				);


			}, { // note off


				switch( mode,

					\mono, {

						pressedKeys.removeAt(note);

						if(pressedKeys.size<=0, {

							if(( synth.isKindOf(Synth) && synth.isPlaying)) {

								synth.set(\gate,0);
								creatingSynth = false;
								pressedKeys = IdentityDictionary.new;
							}

						});

					}
				);

			});

		}
	}


	// i.k.fxSet(\room, 0.9): set the control on every FX of the channel that has it, like fx.reverb.room = 0.9
	// (a name no FX has warns once); i.k.fxSet(pattern) sequences
	fxSet {|parameter, value|
		var fxs = (channel !? { channel.fxChain } !? {|c| c.values } ? []).select(_.isKindOf(I8TSynth));
		var owners = fxs.select {|fx| fx.hasControl(parameter) };
		if( value.isNil ) { ^super.fxSet(parameter) };
		parameter = parameter.asSymbol;
		fx_parameters[parameter] = value;
		if( owners.isEmpty ) {
			if( fxs.isEmpty ) { I8TSynth.warnOnce("%.fxSet(%): no FX on this instrument".format(name, parameter)) } { fxs.first.warnUnknownControl(parameter) };
		};
		owners.do {|fx| fx.set(parameter, value) };
	}

	trigger {|parameter,value_|

		var value;

		// i.x.trigger("1 0"): the Sequenceable shorthand for seq(\trigger, pattern)
		if( parameter.isKindOf(Symbol).not ) { ^this.seq(\trigger, parameter, value_) };

		value = value_.copy;


		if( value.notNil ) {


			if( value.isKindOf(Event) == false, {
				value = ( val: value, amplitude: 0.5 );
			});


			if( value.val.isKindOf(Event), {

				var shouldDoVal = true;

				if( value.val.probability.notNil, {
					if( value.val.probability > 1.0.rand ) {
						shouldDoVal = false;
					};
				});

				if( (shouldDoVal == true), {
					value.val = this.doValue( value.val );
				}, {
					value.val = \r;
				});

			});


			switch( parameter,

				\synthdef, {

					if( this.isRestValue(value.val).not ) {
						// TODO: Check that this is working:
						synthdef = SynthDescLib.global.at(value.val);
						// main.postln;
					}
					// synth_parameters = IdentityDictionary.new;
				},
				\octave, {
					// the parser hands over Strings; rests and non-numbers leave the octave alone
					var newOctave = this.coerceNumericValue(parameter, value.val);
					if( newOctave.isKindOf(Number) ) { octave = newOctave };
				},
				\fx, {

					this.fx( value.val );

				},
				\fxSet, {
					// a step sets each key that names an FX control, e.g. fxSet([(room: 0.2), (room: 0.9)]);
					// the event's own keys (val, dur, ...) are skipped
					var fxs = (channel !? { channel.fxChain } !? {|c| c.values } ? []).select(_.isKindOf(I8TSynth));
					value.keysValuesDo({|k,v|
						if( this.isRestValue(v).not and: { fxs.any {|fx| fx.hasControl(k) } } ) { this.fxSet(k, v) };
					});
				},
				\note, { this.playPitchEvent(value, \note) },
				\degree, { this.playPitchEvent(value, \degree) },
				\chord, { this.playPitchEvent(value, \chord) },
				\key, { if( this.isRestValue(value.val).not ) { this.key_(value.val) } },
				\scale, { if( this.isRestValue(value.val).not ) { this.scale_(value.val) } },
				// \speed, {
				//
				// 	if(
				// 		( value.val.asFloat > 0 )
				// 		&&
				// 		( value.val.asFloat != \r )
				// 	) {
				// 		this.clock_( value.val.asFloat );
				// 	}
				//
				// },
				\trigger, {
					var floatValue = this.coerceNumericValue(parameter, value.val).asFloat;
					
					if( floatValue.asFloat > 0 ) {

						var amp = floatValue;
						var use_synth_parameters;
						use_synth_parameters = synth_parameters;
						// ["should create synth", floatValue.isKindOf(String),floatValue>0].postln;


						if( ((synth_parameters.notNil) && (synth_parameters[\amp].notNil)), {
							var computed_params;
							if( synth_parameters[\amp].isKindOf(Number) ) { amp = amp * synth_parameters[\amp] };
							computed_params = synth_parameters.copy;
							computed_params.removeAt(\amp);
							use_synth_parameters = computed_params;
						});
						this.createSynth([\t_trig,1,\amp,amp,\out,outbus]++this.createParametersArray(use_synth_parameters));
						// as on the \note path: poly gated defs get a release, one-shots are left alone
						if( mode == \poly ) {
							this.schedulePolyGateRelease(synth, value);
						};
					}
				},
				// \t_trig, { this.createSynth([\t_trig,1,\note,(octave*12)+value.val]); },
				// \chord, {
					// ["chord",value].postln;
					// proxy.setn(\notes,(octave*12)+value,\freqs,((octave*12)+value).midicps,\t_trig,1);
				// },
				{ // default:


					// if( (value.val.notNil && (value.val != 0) && (value.val.asSymbol !=\r)), {
					if( this.isRestValue(value.val).not, {

						var v = this.coerceNumericValue(parameter, value.val);
						if( v.isKindOf(String) ) { v = v.asFloat; };
						synth_parameters[parameter.asSymbol]=v;


						if( synth.isKindOf(Synth) && synth.isPlaying ) {
							synth.set(parameter.asSymbol,v);
						}

					});
				},


			);


		}
	}



	set {|parameter,value|
		if( [\low,\middle,\high].includes(parameter.asSymbol)) {
			super.set(parameter,value);
			synth_parameters[parameter] = value;
			^value;
		};

		if( ( (value != nil) && (value != \r) )) {

			switch( parameter,
			 \note, {
				this.trigger( parameter, value );
			},
			{
				synth_parameters[parameter] = value;
			});

			if( synth.isKindOf(Synth) ) {
				if( synth.isPlaying ) {
					synth.set( parameter, value );
				}
			}

		}
	}

	// a number (or numeric string) for a setter; anything else warns and returns nil
	numberOrWarn {|parameter, value|
		var v = this.coerceNumericValue(parameter, value);
		if( v.isKindOf(Number) ) { ^v };
		("%: ignoring non-numeric value %".format(parameter, value.asCompileString)).warn;
		^nil
	}

	octave_ {|value|
		var v;
		if( value.isNil ) { octave = defaultOctave; ^this };
		v = this.numberOrWarn(\octave, value);
		if( v.notNil ) { octave = v };
	}

	amp_ {|value|
		if( value.notNil ) {
			value = this.numberOrWarn(\amp, value);
		};
		if( value.notNil ) {

			synth_parameters[\amp] = value;
			if( synth.isPlaying ) {
				synth.set( \amp, value );
			};
		}
	}

	amp {|value|
		if( value.notNil ) {
			value = this.numberOrWarn(\amp, value);
		};
		if( value.notNil ) {
			synth_parameters[\amp] = value;
			if( synth.isPlaying ) {
				synth.set( \amp, value );
			};
		};
		^amp;
	}

	stop {
		if( mode == \mono, {
			synth.release;
		});
		super.stop();
	}




	synthdef {|pattern|
		if(pattern.notNil, {
			^this.seq(\synthdef,pattern);
		}, { ^synthdef });
	}


	autostart {
		this.start();

		super.autostart();

	}

	start {
		this.createSynth([\out,outbus]);
	}


}
