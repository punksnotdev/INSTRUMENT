I8TChannel : Sequenceable
{

	var <inSynth;
	var <inputsSynth;
	var <outSynth;

	var <>sequencer;

	var amp,inAmp,outAmp;
	var pan;

	var <fxChain;
	var fxUserParams;
	var fxOrder;        // individual and group fx store keys, in the order they were added (rebuild)
	var fxInlineParams; // per store key: the params given inline, "lpf(freq:300)" (rebuild)
	var eqParams;       // eq values set by hand (\low, \middle, \high) since the eq synth was made (rebuild)

	var eq, locut, compressor;

	var sends;

	var <bus;
	var <>inbus;
	var <>outbus;
	var ownedInbus; // the inbus this channel allocated itself (freed by kill)
	var defaultOutbus; // the outbus it was built with: the mixer bus (hardware out for the master channels)


	var <inputsBus;

	var channelGroup;

	var sourceListeners;
	var listenerSources;    // source channel of each listener, by the same key (for rebuild)
	var freed;              // free (no module) was called: nothing to rebuild

	var connectedTo;        // the channel this one was connected to (connect), nil otherwise
	var <currentOutIndex;   // the bus index outSynth actually writes to (nil outBus = 0)



	*new {|mixerGroup_,outbus_,inbus_,eq_=true,compressor_=true,locut_=true,main_|
		^super.new.init(main_,mixerGroup_,outbus_,inbus_);
	}

	init {|main_,mixerGroup_,outbus_,inbus_,eq_=true,compressor_=true,locut_=true|

		if( main_.notNil, {
			sequencer = main_.sequencer;
			main = main_;
		});

		if( outbus_.notNil, {

			// a channel made after the server was lost is client state only (prSend)
			if( mixerGroup_.isKindOf(AbstractGroup), {				
				channelGroup = this.prSend { Group.head(mixerGroup_) };
			}, {				
				channelGroup = this.prSend { Group.head(main.parGroup) };
			});

			fxChain = I8TFXChain.new;
			fxChain.channel = this;
			fxUserParams = IdentityDictionary.new;
			fxOrder = List.new;
			fxInlineParams = IdentityDictionary.new;
			eqParams = IdentityDictionary.new;


			// allocates inputsBus here (keeps the bus allocation order); its synth
			// needs bus and inSynth, so it is created below by setupInputsSynth
			this.setupListeners();

			if(inbus_.notNil, {
				inbus=inbus_;
			}, {
				inbus = Bus.audio(main.server,2);
				ownedInbus = inbus;
			});

			bus = Bus.audio(main.server,2);


			inSynth = this.prSend { Synth.new(
				\audioBus,
				[\inBus,inbus,\outBus,bus],
				channelGroup,
				\addToTail

			) };

			this.setupInputsSynth();


			if( eq_ === true ) {
				eq = this.setup(\eq);
			};


			if( compressor_ === true ) {
				compressor = this.setup(\compressor);
			};


			if( locut_ === true ) {
				locut = this.setup(\locut);
			};


			// the bus this channel feeds (the mixer bus; the hardware out for the
			// master channels). Never assigned before, so outSynth got outBus nil.
			outbus = outbus_;
			defaultOutbus = outbus_;

			outSynth = this.prSend { Synth.new(
				\audioBus,
				[\inBus,bus,\outBus,outbus],
				channelGroup,
				\addToTail
			) };
			currentOutIndex = this.outIndexOf(outbus);


			^this;


		}, {
			// "no outbus"
		});


	}


	setupSequencer {|sequencer_|

		sequencer = sequencer_;

	}

	// crash-rebuild step 1 (DESIGN-i8t-crash-rebuild §5): the server this channel's nodes were made
	// on is gone (it quit, crashed or booted again: its main's mixer is stale, I8TMixer:serverLost).
	// Their node IDs belong to the dead server, and a new one hands them out again.
	serverLost { ^main.notNil and: { main.mixer.notNil } and: { main.mixer.isStale } }

	// Every command this channel sends goes through here. Once the server is lost, func still runs,
	// so the client state is kept as it would be (values, FX keys, Synth objects), but every message
	// it sends to the server is collected and dropped (Server:makeBundle with time false): no
	// command names an old node ID. func must not contain ^ (a non-local return would skip
	// closeBundle and leave the server collecting). Answers func's value.
	prSend {|func|
		var result;
		if( this.serverLost.not ) { ^func.value };
		main.server.makeBundle(false, { result = func.value });
		^result
	}

	at {|index|

		// ["at", index].postln;

	}


	put {|index, something|

		// ["put", index, something].postln;

	}



	getBus {
		^bus
	}

	setBus {|bus_|
		bus = bus_;
		if( inSynth.isKindOf(Synth)) {
			this.prSend { inSynth.set(\inBus,bus) };
		}
	}



	getInput {
		^input
	}


	setInput {|input_|
		var old = input;
		super.setInput(input_);
		// L13(d): a Proxy that was this channel's input sends its monitor back where it was
		if( (old !== input) and: { old.respondsTo(\prChannelGone) } ) { this.prSend { old.prChannelGone(this) } };
		input.group=channelGroup;
		input.outbus=inbus;
		this.prSend { input.synth.set(\out,inbus) };
		// a Proxy has no synth: its monitor plays into inbus instead
		if( input.respondsTo(\prRouteTo) ) { this.prSend { input.prRouteTo(this) } };

	}

	group_ {|group_|
		super.group=group_;
	}

	getOutbus {
		^outbus
	}

	setOutbus {|outbus_|

		outbus = outbus_;

		this.prSend { outSynth.set(\outBus,outbus) };
		currentOutIndex = this.outIndexOf(outbus);

	}

	getInbus {
		^inbus
	}

	setInbus {|inbus_|
		inbus = inbus_;
	}

	getchannelGroup {
	^channelGroup
	}

	setChannelGroup {|channelGroup_|
		if(channelGroup_.isKindOf(AbstractGroup)) {
			channelGroup=channelGroup_;
		}
	}


	set {|parameter,value|

		if( ( parameter.notNil && value.notNil ) ) {
			if( (value.isKindOf(Number)||value.isKindOf(String)), {

				// inf / NaN would reach the server as-is: keep the previous value
				if( value.asFloat.isNaN or: { value.asFloat.abs == inf } ) {
					("Channel: ignoring non-finite value % for %".format(value, parameter)).warn;
					^this
				};

				switch( parameter.asSymbol,
					\amp, {
						this.setAmp(value.asFloat);
						^this
					},
					\pan, {
						this.setPan(value.asFloat);
						^this
					},
					\low, {
						this.setEq(parameter.asSymbol,value.asFloat);
						^this
					},
					\middle, {
						this.setEq(parameter.asSymbol,value.asFloat);
						^this
					},
					\high, {
						this.setEq(parameter.asSymbol,value.asFloat);
						^this
					}
				);

				["Channel: parameter", parameter, "not handled"].postln;

			}, {

				"Set value not a number".warn;

			});
		};

		"Must provide non-nil 'parameter' or 'value'".warn;
	}


	// kept client side so the Cmd-. rebuild re-creates the eq as it was
	setEq {|band, value|
		if( eq.notNil ) {
			eqParams[band] = value;
			this.prSend { eq.set(band, value) };
		};
	}

	getAmp {
		^amp
	}

	setAmp {|amp_|
		outAmp = amp_;
		this.prSend { outSynth.set(\amp,outAmp) }
	}


	getPan {
		^pan
	}

	setPan {|pan_|
		pan = pan_;
		this.prSend { outSynth.set(\pan,pan) }
	}

	amp_{|amp_|
		this.setAmp(amp_);
	}
	amp{|amp_|
		^amp;
	}


	getFxChain {
		^fxChain
	}


	freeFxChain {
		fxChain.keysValuesDo({|key, fx|
			if( key != \channel ) {
				this.prSend { fx.free };
			};
		});
	}

	// Remove only individually-set FX, preserving parent InstrumentGroup FX
	clearIndividualFx {
		fxChain.keys.copy.do({|key|
			if( key != \channel && (this.isGroupFxStoreKey(key).not) ) {
				this.removeFx(key);
			};
		});
	}

	isGroupFxStoreKey {|key|
		var str;
		if(key.isNil) { ^false; };
		if(key.asSymbol == \groupFx) { ^true; };
		str = key.asSymbol.asString;
		if(str.size < 8) { ^false; };
		^(str.copyRange(0,7) == "groupFx_");
	}

	firstGroupFxSynth {
		var first;
		var firstIndex;

		fxChain.keysValuesDo({|key, value|
			var parts;
			var index;
			if(this.isGroupFxStoreKey(key) && (key.asSymbol != \groupFx)) {
				parts = key.asSymbol.asString.split($_);
				index = 0;
				if(parts.notNil && (parts.size > 0)) {
					index = parts.last.asInteger;
				};
				if(index.isKindOf(Number)) {
					if(firstIndex.isNil) {
						firstIndex = index;
						first = value;
					} {
						if(index < firstIndex) {
							firstIndex = index;
							first = value;
						};
					};
				};
			};
		});

		if(first.isNil) {
			first = fxChain[\groupFx];
		};
		if(first.isKindOf(I8TSynth)) { ^first.synth; };
		if(first.isKindOf(Synth)) { ^first; };
		^nil;
	}

	clearGroupFx {
		fxChain.keys.copy.do({|key|
			if(this.isGroupFxStoreKey(key)) {
				this.removeFx(key);
			};
		});
	}

	setGroupFxChain {|fxChain_|
		var items;

		if( ((fxChain_===false) || fxChain_.isNil) ) {
			this.clearGroupFx;
			^fxChain;
		};

		this.clearGroupFx;

		if(fxChain_.isKindOf(Array)) {
			items = fxChain_;
		} {
			items = [fxChain_];
		};

		items.do({|item, i|
			if(this.validateFxName(item) || main.validateSynthDef(item)) {
				this.addFx(item, ("groupFx_" ++ i).asSymbol);
			} {
				("Invalid group FX skipped: " ++ item).warn;
			};
		});

		^fxChain;
	}

	parseFxString {|fxString| ^this.class.parseFxString(fxString) }

	*parseFxString {|fxString|
		var str = fxString.asString;
		var openParen = str.find("(");
		var closeParen = str.findBackwards(")");
		// Use short-circuiting blocks to avoid evaluating > on nil in SCJS
		if(openParen.notNil and: { closeParen.notNil } and: { closeParen > openParen }) {
			var fxName = str.copyFromStart(openParen - 1);
			var paramsStr = str.copyRange(openParen + 1, closeParen - 1);
			var params = IdentityDictionary.new;
			paramsStr.split($,).do({|pair|
				var parts = pair.split($:);
				if(parts.size >= 2) {
					params[parts[0].stripWhiteSpace.asSymbol] = parts[1].stripWhiteSpace.asFloat;
				};
			});
			^(fxName: fxName, fxParams: params)
		};
		^(fxName: str, fxParams: nil)
	}

	fxNameFromString {|fxString|
		^this.parseFxString(fxString).fxName;
	}

	validateFxName {|fx_| ^this.class.validFx(main, fx_) }

	// what validateFxName accepts, without a channel (I8TProxy asks before it makes one)
	*validFx {|main, fx_|
		// Only parse strings/symbols; other types (SynthDef, etc.) use direct validation
		if(fx_.isKindOf(String) || fx_.isKindOf(Symbol)) {
			var fxName = this.parseFxString(fx_).fxName;
			^(
				main.validateFolderName(fxName)
				||
				main.validateSynthName(fxName)
				||
				main.validateSynthDef(fxName)
			)
		};
		^(
			main.validateFolderName(fx_)
			||
			main.validateSynthName(fx_)
			||
			main.validateSynthDef(fx_)
		)
	}

	setFxChain {|fxChain_|


		if( ((fxChain_===false) || fxChain_.isNil) ) {
			this.clearIndividualFx;
			^fxChain;
		};

		if( this.validateFxName(fxChain_), {

			this.clearIndividualFx;

			this.addFx(fxChain_);

		}, {

			// Also accept raw SynthDef/SynthDefVariant/I8TFolder objects
			if( main.validateSynthDef(fxChain_), {

				this.clearIndividualFx;
				this.addFx(fxChain_);

			}, {

				if( fxChain_.isKindOf(Array), {

					var notValid = fxChain_.reject({|item|
						this.validateFxName(item) || main.validateSynthDef(item)
					});

					if(notValid.size==0, {

						this.clearIndividualFx;

						fxChain_.collect({|fx|
							this.addFx(fx);
						});
					}, {
						"Invalid FX Chain".warn;
					})
				}, {
					("Unknown fx: " ++ fxChain_).warn;
				});

			});

		});


		^fxChain;

	}

	addFx {|fx_, storeKey_|

		var parsed, fx, fxParams;

		if(fx_.isKindOf(String) || fx_.isKindOf(Symbol)) {
			parsed = this.parseFxString(fx_);
			fx = this.createFxSynthDef(parsed.fxName);
			fxParams = parsed.fxParams;
		} {
			fx = this.createFxSynthDef(fx_);
			fxParams = nil;
		};


		if( (
			fx.synthdef.notNil
			&&
			fx.synthdefKey.notNil
			)
		) {
			var storeKey = storeKey_ ?? { fx.synthdefKey };

			this.removeFx(storeKey);

			^this.setupFx(fx, storeKey, fxParams);

		};

	}


	createFxSynthDef {|fx_|

		var synthdef;
		var synthdefName;
		var synthdefKey;


		if( main.validateSynthName(fx_), {

			synthdef = main.synths.at(fx_.asString.uncapitalize.asSymbol);

			if( synthdef.isKindOf(I8TFolder) ) {
				var def = synthdef.values.detect(_.isKindOf(SynthDef));

				// sy	nthdef.values.collect({|v,k| });

				if(def.isNil) {
					var variant = synthdef.values.detect(_.isKindOf(SynthDefVariant));
					def = variant;
					// if(def.notNil) {
					// };
				};
				if(def.notNil) {
					// synthdefName = def.name;
					synthdef=def;
				};

			};

			synthdefName = fx_.asSymbol;

			synthdefKey = fx_.asSymbol;

			if(synthdefName.asString.contains($.)){
				synthdefKey=synthdefName.asString.split($.)[0].asSymbol;
			};

		}, {


			if( main.validateSynthDef(fx_), {

				if( fx_.isKindOf(SynthDefVariant), {
					synthdef = fx_;
					synthdefName = fx_.name.asSymbol;
					synthdefKey = fx_.name.asSymbol;
					if(synthdefName.asString.contains($.)){
						synthdefKey=synthdefName.asString.split($.)[0].asSymbol;
					};
				},{

					if( fx_.isKindOf(I8TFolder), {

						synthdef = fx_.getMainSynthDef;

						if(synthdef.notNil) {
							synthdefName = synthdef.name;
							synthdefKey = synthdef.name.asSymbol;
						};

					}, {

						if( fx_.isKindOf(SynthDef), {
							synthdef = fx_;
							synthdefName = fx_.name.asSymbol;
							synthdefKey = synthdefName;
						});

					});

				});
			}, {

				if( main.validateFolderName(fx_) ) {

					var folder = main.getFolderByName(fx_);

					synthdef = folder.getMainSynthDef;

					if(synthdef.notNil) {
						synthdefName = synthdef.name;
						synthdefKey = synthdef.name.asSymbol;
					};

				};

			});

		});


		^(
			synthdef: synthdef,
			synthdefKey: synthdefKey
		)

	}


	setupFx {|fx_, storeKey_, params_|

		var fxSynthName;
		var fxSynth;
		var storeKey = storeKey_ ?? { fx_.synthdefKey };
		var firstGroupFx;
		var target;

		// Individual FX must land before any group FX in the node tree so
		// signal flows: individual FX → group FX → outSynth
		firstGroupFx = this.firstGroupFxSynth;
		target = if(
			this.isGroupFxStoreKey(storeKey).not && firstGroupFx.notNil
		) {
			firstGroupFx
		} {
			outSynth
		};

		fxSynthName = (name ++ '_fx_' ++ storeKey);

		fxSynth = this.prSend { I8TSynth.before(
			fxSynthName,
			target,
			fx_.synthdef,
			[\inBus,bus,\outBus,bus]
		) };

		fxChain[storeKey.asSymbol] = fxSynth;
		fxOrder.remove(storeKey.asSymbol);
		fxOrder.add(storeKey.asSymbol);
		if( params_.notNil ) { fxInlineParams[storeKey.asSymbol] = params_.copy } { fxInlineParams.removeAt(storeKey.asSymbol) };

		fxSynth.setupSequencer( sequencer );

		// Apply inline params from FX string e.g. "lpf(freq:100)"
		if(params_.notNil) {
			params_.keysValuesDo({|k,v|
				this.prSend { fxSynth.synth.set(k,v) };
			});
		};

		// Reapply stored user params from previous .set() calls
		if(fxUserParams.notNil && fxUserParams[storeKey.asSymbol].notNil) {
			fxUserParams[storeKey.asSymbol].keysValuesDo({|k,v|
				this.prSend { fxSynth.synth.set(k,v) };
				fxSynth.userParams[k] = v;
			});
		};

		^fxSynth;

	}


	removeFx {|key|

		// Save user params before freeing so they persist across re-creation
		if( fxChain[ key ].isKindOf(I8TSynth) ) {
			if(fxChain[ key ].userParams.notNil && (fxChain[ key ].userParams.size > 0)) {
				if(fxUserParams.isNil) { fxUserParams = IdentityDictionary.new };
				fxUserParams[key] = fxChain[ key ].userParams.copy;
			};
		};

		if(
			fxChain[ key ].isKindOf(Synth)
			||
			fxChain[ key ].isKindOf(I8TSynth)
	 	) {
			this.prSend { fxChain[ key ].free };
			fxChain.removeAt( key );
			fxOrder.remove( key );
			fxInlineParams.removeAt( key );
		};
		if( fxChain[ key ].isKindOf(Collection)) {

			fxChain[ key ].collect({|v,k|
				this.prSend { v.free };
				fxChain[key].removeAt( k )
			});

		};
	}

	fx {|key|
		if(key.isNil, {
			^fxChain
		}, {
			if( fxChain[key].isNil, {
				if( main.validateSynthName(key) ) {
					var fxKey;
					// var synthdefKeys =
					fxChain.keysValuesDo({|k,v|
						if(k.isKindOf(SynthDef)) {
							if( k.name.asSymbol == key ) {
								^v;
							}
						};
						if(k.isKindOf(I8TFolder)) {
							if(k[key].isKindOf(SynthDef)) {
								if(k[key].name==k) {
									^v;
								};
							}
						};
					});

				};
			}, {
				^fxChain[key];
			});
		})
	}

	// the chain holds I8TSynths (their set also keeps the value for the Cmd-. rebuild); a plain Synth still works
	fxSet {|name,parameter,value|

		if(fxChain[name].isKindOf(Synth) or: { fxChain[name].isKindOf(I8TSynth) }){
			if( (parameter.isKindOf(Symbol)&&value.isKindOf(Number)) ) {
				// an I8TSynth without that control: warn once, send and store nothing (like I8TSynthPlayer:fxSet)
				if( fxChain[name].isKindOf(I8TSynth) and: { fxChain[name].hasControl(parameter).not } ) {
					^fxChain[name].warnUnknownControl(parameter)
				};
				this.prSend { fxChain[name].set(parameter.asSymbol,value) };

			};
		}
	}

	getSends {
		^sends
	}
	setSends {|sends_|
		sends = sends_;
	}
	addToSends {|key,send_|
		//add to sends
	}
	removeFromSends {|key|
		//remove from sends
	}


	toggle {|module, on|

		switch(module,
			\eq, {
				if( on.isNil, {
					if( eq.notNil,
						{ this.free(\eq); },
						{ eq = this.setup(\eq); }
					);
				}, {
					if( on === false ) { this.free(\eq); };
					if( on === true ) { eq = this.setup(\eq); };
				});
			},
			\compressor, {
				if( on.isNil, {
					if( compressor.notNil,
						{ this.free(\compressor); },
						{ compressor = this.setup(\compressor); }
					);
				}, {
					if( on === false ) { this.free(\compressor); };
					if( on === true ) { compressor = this.setup(\compressor); };
				});
			},
			\locut, {
				if( on.isNil, {
					if( locut.notNil,
						{ this.free(\locut); },
						{ locut = this.setup(\locut); }
					);
				}, {
					if( on === false ) { this.free(\locut); };
					if( on === true ) { locut = this.setup(\locut); };
				});
			}
		);

	}



	free {|module|

		if( module.isNil, {
			freed = true;
			this.prSend { channelGroup.free };
			// freeFxChain skips fxChain[\channel], which is this channel itself
			this.freeFxChain;
			// keep the (emptied) chain object and its \channel entry so fx can be set again
			fxChain.keys.copy.do({|key| if( key != \channel ) { fxChain.removeAt(key) } });
			this.prSend {
				inSynth.free;
				inputsSynth.free;
				outSynth.free;
				eq.free;
				compressor.free;
				locut.free;
			};
			this.forgetAsSource;
		}, {

			switch(module,
				\eq, {
					this.prSend { eq.free }; eq=nil; eqParams.clear;
				},
				\compressor, {
					this.prSend { compressor.free }; compressor=nil;
				},
				\locut, {
					this.prSend { locut.free }; locut=nil;
				}
			);
		});

	}


	setup {|module|

		switch(module,
			\eq, {

				if( eq.notNil ) {
					this.prSend { eq.free };
					eq = nil;
				};
				eqParams.clear;
				^eq = this.prSend { Synth.new(
					\eq,
					[\inBus,bus,\outBus,bus],
					inSynth,
					\addAfter
					
				) };
			},
			\compressor, {
				if( compressor.notNil ) {
					this.prSend { compressor.free };
					compressor = nil;
				};
				^compressor = this.prSend { Synth.new(
					\simpleCompressor,
					[\inBus, bus,\outBus,bus],
					inSynth,
					\addAfter
					
				) };
			},
			\locut, {
				if( locut.notNil ) {
					this.prSend { locut.free };
					locut = nil;
				};
				^locut = this.prSend { Synth.new(
					\hpf,
					[\inBus,bus,\outBus,bus],
					inSynth,
					\addAfter
				) };
			}
		);

	}


	addSource {|source|

		if( source.isKindOf(I8TInstrument)) {
			source = source.channel;
		};

		if( source.isKindOf(I8TChannel) ) {

			var sl;
			var key = source.name;

			sl = this.createSourceListener( source );

			if( sl.isKindOf(Synth) ) {
				// re-sending the same source replaces its listener
				if( sourceListeners[key].isKindOf(Synth) ) {
					this.prSend { sourceListeners[key].free };
				};
				sourceListeners[key] = sl;
				listenerSources[key] = source;
			};

		};

	}


	removeSource {|source|

		if( source.isKindOf(I8TInstrument)) {
			source = source.channel;
		};

		if( source.isKindOf(I8TChannel) ) {

			var sl;
			var key = source.name;

			sl = sourceListeners[key];

			if( sl.isKindOf(Synth) ) {
				this.prSend { sl.free };
				sourceListeners.removeAt(key);
				listenerSources.removeAt(key);
			};

		};

	}


	setupListeners {

		sourceListeners = IdentityDictionary.new;
		listenerSources = IdentityDictionary.new;

		inputsBus = Bus.audio(main.server,2);

	}

	// sends (addSource) write into inputsBus; this mixes it into the channel's bus.
	// Needs bus and inSynth: created before them it got outBus nil and landed
	// before the server's default group, outside the mixer, so every send was silent.
	setupInputsSynth {

		inputsSynth = this.prSend { Synth.new(
			\audioBus,
			[\inBus,inputsBus,\outBus,bus],
			inSynth,
			\addBefore
		) };

	}


	createSourceListener{|source|
		if( inputsBus.isKindOf(Bus) ) {
			var synth;

			synth = this.prSend { Synth.new(
				\audioBus,
				[\inBus, source.bus,\outBus,inputsBus],
				source.outSynth,
				\addAfter
			) };

			^synth;
		};
	}





	send {|targetChannel,connect=true|

        if( targetChannel.isKindOf(I8TChannel) == false ) {
            "Not a valid Channel".warn;
            ^nil
        };

		if( connect == false ) {
	        ^targetChannel.removeSource(this);
		};

        ^targetChannel.addSource(this);

    }

    connect {|targetChannel|

		if( targetChannel.isKindOf(I8TChannel) == false ) {
            "Not a valid Channel".warn;
            ^nil
        };

		this.setOutbus(targetChannel.inbus);
		connectedTo = targetChannel;

    }

    // back to the bus this channel was built with (the mixer bus)
    disconnect {
		this.routeToDefault;
    }

	// the mixer bus for instrument, group and fx channels; the hardware out for the
	// master channels. (Was bus 0, which bypassed the master.)
	routeToDefault {
		this.setOutbus(defaultOutbus);
		connectedTo = nil;
	}

	// index an outbus value (Bus, Integer or nil) makes outSynth write to
	outIndexOf {|outbus_|
		if( outbus_.isKindOf(Bus) ) { ^(outbus_.index ? 0) };
		if( outbus_.isNumber ) { ^outbus_.asInteger };
		^0
	}



	kill {

		if( fxChain.notNil ) {
			this.setFxChain(nil);
			this.clearGroupFx;
		};

		if( sourceListeners.notNil ) {
			this.prSend { sourceListeners.collect(_.free) };
			sourceListeners.clear;
			listenerSources.clear;
		};

		// nil after the first kill, so a second kill frees nothing twice
		if( channelGroup.notNil ) {

			this.prSend {
				inSynth.free;
				inputsSynth.free;
				outSynth.free;

				eq.free;
				locut.free;
				compressor.free;

				channelGroup.free;
			};
			channelGroup = nil;
		};
		this.forgetAsSource;
		// L13(d): a Proxy input stops playing into the inbus freed below
		if( input.respondsTo(\prChannelGone) ) { this.prSend { input.prChannelGone(this) } };

		// any live channel still writing into a bus freed below would write into
		// whichever channel the allocator hands it to next: send it to bus 0 first
		this.releaseWritersOf([bus, inputsBus, ownedInbus]);
		connectedTo = nil;

		// after the server was lost the buses are dropped, not freed: a quit's newAllocators started
		// the allocator over, and an old index may now start another bus's block (Bus:free frees it)
		if( this.serverLost ) { bus = nil; inputsBus = nil; ownedInbus = nil };
		if( bus.notNil ) { bus.free; bus = nil };
		if( inputsBus.notNil ) { inputsBus.free; inputsBus = nil };
		// only free an inbus this channel allocated (master channels share the mixer bus)
		if( ownedInbus.notNil ) { ownedInbus.free; ownedInbus = nil };

	}

	isFreed { ^freed == true }

	// a listener of a send from this channel sits in this channel's group, so it died with it:
	// every target drops its entry now (it used to stay until the next Cmd-. rebuild)
	forgetAsSource {
		var mixer = main !? { main.mixer };
		mixer !? { mixer.liveChannels.do {|ch| if( ch !== this ) { ch.forgetListenersFrom(this) } } };
	}

	forgetListenersFrom {|source|
		listenerSources.keys.copy.do {|key|
			if( listenerSources[key] === source ) { sourceListeners.removeAt(key); listenerSources.removeAt(key) };
		};
	}

	// R10 (I8TMixer:rebuild): messages that re-create this channel's group and synths
	// under their existing node IDs, with the same placement as init / setup / setupFx.
	rebuildMsgs {
		var msgs = List.new, outArgs, groupFx, soloFx;
		if( channelGroup.isNil or: { this.isFreed } ) { ^msgs };
		msgs.add( channelGroup.newMsg(channelGroup.group, \addToHead) );
		msgs.add( inSynth.newMsg(channelGroup, [\inBus,inbus,\outBus,bus], \addToTail) );
		msgs.add( inputsSynth.newMsg(inSynth, [\inBus,inputsBus,\outBus,bus], \addBefore) );
		[eq, compressor, locut].do {|s|
			var args = [\inBus,bus,\outBus,bus];
			if( s === eq ) { eqParams.keysValuesDo {|k, v| args = args ++ [k, v] } };
			s !? { msgs.add( s.newMsg(inSynth, args, \addAfter) ) };
		};
		outArgs = [\inBus,bus,\outBus,outbus];
		outAmp !? { outArgs = outArgs ++ [\amp,outAmp] };
		pan !? { outArgs = outArgs ++ [\pan,pan] };
		msgs.add( outSynth.newMsg(channelGroup, outArgs, \addToTail) );
		// group fx before outSynth in index order, then individual fx before the first group fx
		groupFx = fxChain.keys.select {|k| this.isGroupFxStoreKey(k) and: { fxChain[k].isKindOf(I8TSynth) } }
			.asArray.sort {|a, b| this.fxIndex(a) < this.fxIndex(b) };
		// individual fx in the order they were added: each one goes right before the first group fx / outSynth
		soloFx = fxOrder.select {|k| (k != \channel) and: { this.isGroupFxStoreKey(k).not } and: { fxChain[k].isKindOf(I8TSynth) } }.asArray;
		groupFx.do {|k| msgs.add( this.fxRebuildMsg(fxChain[k], outSynth, k) ) };
		soloFx.do {|k|
			msgs.add( this.fxRebuildMsg(fxChain[k], groupFx.notEmpty.if({ fxChain[groupFx.first].synth }, { outSynth }), k) );
		};
		^msgs.reject(_.isNil)
	}

	// a send whose source was later freed or killed is dropped, not re-sent:
	// its target (the source's old outSynth) is not re-created
	rebuildListenerMsgs {
		var msgs = List.new, dead = List.new;
		if( channelGroup.isNil or: { this.isFreed } ) { ^msgs };
		sourceListeners.keysValuesDo {|key, sl|
			var source = listenerSources[key];
			if( source.isNil or: { source.isFreed } or: { source.getchannelGroup.isNil } ) {
				dead.add(key);
			} {
				if( sl.isKindOf(Synth) and: { source.outSynth.notNil } ) {
					msgs.add( sl.newMsg(source.outSynth, [\inBus, source.bus, \outBus, inputsBus], \addAfter) );
				};
			};
		};
		dead.do {|key| sourceListeners.removeAt(key); listenerSources.removeAt(key) };
		^msgs
	}

	fxIndex {|key|
		var parts = key.asString.split($_);
		^if( key.asSymbol == \groupFx ) { -1 } { parts.last.asInteger }
	}

	// inline params first, then .set values: the same order they reached the live synth
	fxRebuildMsg {|fx, target, key|
		var s = fx.synth, args = [\inBus,bus,\outBus,bus];
		if( s.isKindOf(Synth).not ) { ^nil };
		(key !? { fxInlineParams[key] } ? ()).keysValuesDo {|k, v| args = args ++ [k, v] };
		(fx.userParams ? ()).keysValuesDo {|k, v| args = args ++ [k, v] };
		^s.newMsg(target, args, \addBefore)
	}

	releaseWritersOf {|buses|
		var ranges = buses.select({|b| b.isKindOf(Bus) and: { b.index.notNil } })
			.collect({|b| [b.index, b.index + b.numChannels - 1] });
		var mixer = main !? { main.mixer };
		if( ranges.notEmpty && mixer.notNil ) {
			mixer.liveChannels.do({|ch|
				// outSynth writes stereo: [i, i + 1] overlapping a freed range counts
				var i = ch.currentOutIndex;
				if( (ch !== this) and: { i.notNil } and: { ranges.any({|r| (i <= r[1]) and: { (i + 1) >= r[0] } }) } ) {
					ch.routeToDefault;
				};
			});
		};
	}

}
