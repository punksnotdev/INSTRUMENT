I8TSynthPlayer : I8TSynthInstrument
{

	// fallback when octave is nil or not a number; matches the default set in I8TInstrument.init
	classvar <defaultOctave = 4;
	// i.x.voices = n takes 1..maxVoices (a typo like 300 would make 299 players and tracks)
	classvar <maxVoices = 16;

	var <>mode;

	var synth_parameters;

	var pressedKeys;
	var currentPressedKey;
	var lastPressedKey;

	var autostart;

	var creatingSynth;

	// the last synth a \trigger step made: a mono note never adopts it as its line
	var lastTriggerSynth;

	var main;

	var voiceList; // nil, or [this, voice 1, voice 2, ...] (I8TSynthVoice)

	// R70: how the last note start was sent: \now, or the server.latency it was bundled at (nil
	// is one too). Its note-off is sent the same way (schedulePolyGateRelease)
	var startLatency = \now;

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
		// the synth is instrument-wide: every voice follows
		voiceList.do({|v| if( v !== this ) { v.prFollowSynthdef(synthdef_) } });
		// if( synth_parameters.isKindOf(IdentityDictionary) == false, {
		// 	synth_parameters=IdentityDictionary.new;
		// });

		// this.createSynth([\out,outbus]);

		^synthdef

	}

	prFollowSynthdef {|synthdef_| synthdef = synthdef_ }

	// i.pad = <another player> on an existing key: the voices follow its synth too
	setContent {|content_|
		super.setContent(content_);
		this.synthdef_(synthdef);
	}

	// ------------------------------------------------------------ voices
	// i.pad.voices = 3: voices 1 and 2 are extra instrument lines (own sequencer
	// tracks 'pad.1', 'pad.2') that play pad's synth through pad's channel.
	// Voice 0 is this instrument.

	voices { ^if( voiceList.isNil, { 1 }, { voiceList.size }) }

	voices_ {|n|
		var count = this.voices;
		if( n.isKindOf(Integer).not or: { n < 1 } or: { n > maxVoices } ) {
			this.prVoiceWarn("%.voices = %: ignored, give an integer from 1 to %".format(name, n.cs, maxVoices));
			^this
		};
		if( main.isNil or: { main.nodes[name] !== this } ) {
			this.prVoiceWarn("%.voices: only an instrument of the session (i.% = ...) can have voices".format(name, name));
			^this
		};
		// re-evaluating the same line changes nothing
		if( n == count ) { ^this };
		if( n < count ) { ^this.prRemoveVoices(n) };
		// n > count here. Never (count..(n - 1)): an SC range counts DOWN when the bounds cross
		count.for(n - 1, {|k|
			var v = I8TSynthVoice(this, k, main);
			if( v.isNil ) {
				this.prVoiceWarn("%.voices: could not make voice % (synth %)".format(name, k,
					(synthdef.tryPerform(\name) ? synthdef).cs));
				^this
			};
			if( voiceList.isNil ) { voiceList = List[this] };
			v = main.addNode(v, (name.asString ++ "." ++ k).asSymbol);
			voiceList.add(v);
			// as setupNode does for a new instrument
			if( (main.playing == true) or: { v.playing == true } ) { v.play };
		});
	}

	// voices = n with n < voices: the voices n..(count - 1) stop and leave the session (node,
	// sequencer track and patterns), highest first, with one notice. n >= 1 and n < count here.
	prRemoveVoices {|n|
		var removed = this.prDropVoicesFrom(n);
		this.prVoiceWarn("%.voices = %: removed % (their patterns are dropped)".format(name, n,
			removed.collect(_.asString).join(", ")));
	}

	// C4: this instrument is replaced (R11 by a group, R15 by a Proxy): every voice leaves the
	// session with it. No notice of its own: returns the removed keys (sorted, [] if none)
	// for the caller's one notice.
	prDropVoices { ^this.prDropVoicesFrom(1).asArray }

	// the voices n..(count - 1) leave the session, highest first; returns their keys, lowest
	// first. The loop counts j up from 0 (an SC range would count DOWN if its bounds crossed);
	// n >= count (no voices: voiceList is nil, size 0) removes nothing: a negative .do runs 0 times.
	prDropVoicesFrom {|n|
		var count = voiceList.size, removed = List.new;
		(count - n).do({|j|
			var k = count - 1 - j, v = voiceList[k], key = v.name;
			var node = main.nodes[key], track = main.sequencer.sequencerTracks[key];
			// Everything under the key (node, sequencer track) is looked up by name, so it is
			// touched only while it is the voice's (or empty). A key another node took over
			// (put refuses 'pad.1' keys, but addNode does not) keeps that node and its track
			// playing: v.stop would stop that track (Sequencer:stopInstrument looks it up by
			// v.name). Then only the voice's own mono synth is released.
			if( (node.isNil or: { node === v }) and: { track.isNil or: { track.instrument === v } } ) {
				// stopped exactly once: removeNode stops the node itself (I8TMain:removeNode)
				if( node.notNil, { main.removeNode(key) }, { v.stop });
				main.sequencer.unregisterInstrument(v);
			} {
				if( v.mode == \mono ) { v.synth !? {|s| s.release } };
			};
			voiceList.removeAt(k);
			removed.addFirst(key);
		});
		if( voiceList.size <= 1 ) { voiceList = nil };
		^removed
	}

	// transport on the instrument reaches its voices
	prVoicesDo {|f| voiceList.copy.do({|v| if( v !== this ) { f.value(v) } }) }

	play {|position|
		var r = super.play(position);
		this.prVoicesDo({|v| v.prFromParent(\play, position) });
		^r
	}
	pause {|position|
		var r = super.pause(position);
		this.prVoicesDo({|v| v.pause(position) });
		^r
	}
	go {|time, now = false|
		var r = super.go(time, now);
		this.prVoicesDo({|v| v.go(time, now) });
		^r
	}
	clock_ {|speed_|
		var r = super.clock_(speed_);
		this.prVoicesDo({|v| v.clock_(speed_) });
		^r
	}
	setClock {|speed_|
		var r = super.setClock(speed_);
		this.prVoicesDo({|v| v.setClock(speed_) });
		^r
	}

	// voice 0 is this; out of range: a do-nothing stand-in after one warning (R7)
	voice {|k|
		if( k == 0 ) { ^this };
		if( k.isKindOf(Integer) and: { k > 0 } and: { k < this.voices } ) { ^voiceList[k] };
		this.prVoiceWarn("%.voice(%): % has % voice%, 0..%".format(name, k.cs, name, this.voices,
			if( this.voices == 1, { "" }, { "s" }), this.voices - 1));
		^I8TMissing("%.voice(%)".format(name, k.cs).asSymbol)
	}

	prVoiceWarn {|message|
		if( main.isKindOf(I8TMain), { main.prWarn(message) }, { message.warn });
	}

	// the synth parameters a note is made with. A voice (I8TSynthVoice) returns the
	// parent's, with its own overrides on top
	effectiveSynthParameters { ^synth_parameters }

	// a live change of a shared parameter also reaches the last synth of every voice
	// that has not overridden it (as it reaches this instrument's last synth)
	prShareLive {|parameter, value|
		voiceList.do({|v| if( v !== this ) { v.prFollowShared(parameter, value) } });
	}

	// R70: a live note goes out at once. Only a note in musical time keeps the lookahead
	// (server.latency), so that it stays with the sequenced notes of its beat:
	// - code running on a TempoClock: the sequencer's steps, every() / when() bodies, a Routine on
	//   i.clock, a fork. sclang runs MIDI and OSC responders and evaluated code on SystemClock: live.
	//   ASSUMED: any TempoClock, not only main.clock; SystemClock and AppClock are live.
	// - code with a bundle open (a step's, or a server.bind of the caller's): it joins that bundle.
	prInMusicalTime { ^thisThread.clock.isKindOf(TempoClock) or: { main.server.addr.hasBundle } }

	// send a note start (func makes the Synth), and note how it was sent
	prSendStart {|func|
		if( this.prInMusicalTime, {
			startLatency = main.server.latency;
			main.server.bind(func);
		}, {
			startLatency = \now;
			func.value;
		});
	}

	createSynth {|parameters|
			
		if( synthdef.notNil, {

			if( fxSynth.isKindOf(Synth), {

				
				this.prSendStart {
					synth = Synth.new( 
						synthdef.name.asSymbol, parameters++[\out,fxBus],
						fxSynth,
						\addToBefore
					);
				};

				synth.register;
			}, {
				
				this.prSendStart {
					synth = Synth.new( 
						synthdef.name.asSymbol, parameters,
						this.group,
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

	// the default value of a control of this synth (nil: no such control)
	prControlDefault {|controlName|
		var key = controlName.asSymbol;
		var ctrl = this.collectControlNames.detect({|c| c.respondsTo(\name) and: { c.name.notNil } and: { c.name.asSymbol == key } });
		^ctrl !? { ctrl.tryPerform(\defaultValue) }
	}

	hasGateControl {
		^this.hasControl(\gate);
	}

	getPolyGateBeats {|event|
		var gateDuration;
		var legato;
		var params = this.effectiveSynthParameters;

		if(event.isKindOf(Event), {
			gateDuration = event[\gateDuration];
			if(gateDuration.isNil) {
				gateDuration = event.duration;
			};
			legato = event.legato;
		});

		// or: { }, not ||: `||` evaluates both sides, and nil.asFloat throws (no duration)
		if( gateDuration.isNil or: { gateDuration.asFloat <= 0 } ) {
			gateDuration = 0.25;
		};

		if(legato.isNil && params.notNil) {
			legato = params[\legato];
		};
		if(legato.isNil) {
			legato = 0.98;
		};

		^((gateDuration.asFloat * legato.asFloat).max(0.01));
	}

	// targetSynth: the synth createSynth just made
	schedulePolyGateRelease {|targetSynth, event|
		var holdBeats, latency = startLatency;
		if(targetSynth.isKindOf(Synth) == false) { ^nil; };
		if(this.hasGateControl.not) { ^nil; };
		if(main.isNil || main.clock.isNil) { ^nil; };

		holdBeats = this.getPolyGateBeats(event);

		// The release goes the way its s_new went (R70), so the note keeps its length and the
		// release never arrives first, even when server.latency was changed in between.
		// No isPlaying guard: a note shorter than its lookahead has not started yet when this fires.
		// NodeWatcher keeps a registered synth from creation until /n_end, so a synth
		// that already freed itself (perc envelope, DetectSilence) is not sent a gate-0.
		main.clock.sched(holdBeats, {
			if( NodeWatcher.newFrom(main.server).nodes[targetSynth.nodeID] === targetSynth ) {
				if( latency === \now, {
					targetSynth.set(\gate,0);
				}, {
					main.server.makeBundle(latency, { targetSynth.set(\gate,0) });
				});
			};
			nil;
		});
	}

	// note / degree / chord values: resolve them to pitches (key and scale applied) and play each one.
	// Chords (comma strings, arrays, C(...), roman numerals) play all their notes; only the last keeps the duration.
	playPitchEvent {|event, kind|
		var gateDuration = event[\gateDuration] ?? { event.duration };
		var pitches = this.resolvePitches(event.val, kind);
		var useOctave = if( this.octave.isKindOf(Number) ) { this.octave } { defaultOctave };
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
		var params = this.effectiveSynthParameters;

		if( (note >= 0) && (note < 128) ) {

			if( event.amplitude.isNil ) {
				amp = 0.5;
			};

			use_synth_parameters = params;

			if( ((params.notNil) && (params[\amp].notNil)), {
				var computed_params;
				if( params[\amp].isKindOf(Number) ) { amp = amp * params[\amp] };

				computed_params = params.copy;
				computed_params.removeAt(\amp);
				use_synth_parameters = computed_params;
			});

			if( amp.asFloat > 0, {

					switch(this.mode,

						\poly, {
							var createdSynth;

							var synthArgs = [
								\t_trig,1,
								\freq,(note).midicps,
							\note,note,
							\amp, amp,
							\out, this.outbus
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
						// a \trigger synth (made in poly before a switch to mono) is not a mono line
						if( synth.notNil and: { synth === lastTriggerSynth } ) { synth = nil };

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
									\out, this.outbus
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
									// glide: the instrument's legato, else the synth's own default
									// (main sent nil when legato was never set); no legato control: nothing
									var glide = (use_synth_parameters !? {|ps| ps[\legato] }) ?? { this.prControlDefault(\legato) };
									if( glide.notNil ) { synth.set(\legato, glide) };

								});

								synth.set(\freq,note.midicps);

							}

						});

					}
				);


			}, { // note off


				switch( this.mode,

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
						// through the setter, so every voice follows
						this.synthdef_(SynthDescLib.global.at(value.val));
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
						var params = this.effectiveSynthParameters;
						var monoLine = synth;
						use_synth_parameters = params;
						// ["should create synth", floatValue.isKindOf(String),floatValue>0].postln;


						if( ((params.notNil) && (params[\amp].notNil)), {
							var computed_params;
							if( params[\amp].isKindOf(Number) ) { amp = amp * params[\amp] };
							computed_params = params.copy;
							computed_params.removeAt(\amp);
							use_synth_parameters = computed_params;
						});
						this.createSynth([\t_trig,1,\amp,amp,\out,this.outbus]++this.createParametersArray(use_synth_parameters));
						// only a node the trigger made is the trigger's: createSynth with no synthdef
						// only warns and leaves `synth` as it was (the mono line, or the last synth)
						if( synth !== monoLine ) {
							lastTriggerSynth = synth;
							// a trigger is a one-shot: a gated def gets its release in either mode
							// (one-shots are left alone, see schedulePolyGateRelease)
							this.schedulePolyGateRelease(synth, value);
						};
						// mono: the trigger does not replace the mono line (it would be left held,
						// and the next note would slide the trigger synth instead)
						if( this.mode == \mono ) { synth = monoLine };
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
						};
						this.prShareLive(parameter.asSymbol, v);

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
			};
			if( parameter != \note ) { this.prShareLive(parameter, value) };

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
			this.prShareLive(\amp, value);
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
			this.prShareLive(\amp, value);
		};
		^amp;
	}

	stop {|position|
		var r;
		if( this.mode == \mono, {
			synth.release;
		});
		r = super.stop(position);
		this.prVoicesDo({|v| v.prFromParent(\stop, position) });
		^r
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
		this.createSynth([\out,this.outbus]);
	}


}
