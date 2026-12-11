Proxy : I8TInstrument
{

	var <proxy;
	var amp;
	var defaultParameters;
	var fx;
	var fxSlotCount;
	var fxHandles;
	var routing; // true while this Proxy itself (re)plays the monitor (see update)
	var monGroup; // the monitor group this Proxy last placed in its channel (see update)

	*new{|proxy_|
		// the only real error: Proxy(x) with x not a NodeProxy (reported once, here)
		if( proxy_.isKindOf(NodeProxy).not ) { "Proxy: input not a nodeproxy (got %)".format(proxy_).warn };
		^super.new.init(this.graph,proxy_);
	}

	// super.new (I8TInstrument, I8TNode) calls init twice with no proxy before
	// *new's own call: those are not errors, so a non-NodeProxy is ignored silently
	init{|main_,proxy_|
		if( proxy_.isKindOf(NodeProxy), {
			proxy = proxy_;
			fxSlotCount = 0;
			fxHandles = IdentityDictionary.new;
			defaultParameters = this.extractDefaultParameters(proxy_);
			sequencer = main_.sequencer;
			// this.createSynth();
			super.init(main_,proxy_.key,);
		});

	}

	setContent {|proxy_|

		if( proxy_.isKindOf(NodeProxy), {
			proxy = proxy_.proxy;
			fxSlotCount = 0;
			fxHandles = IdentityDictionary.new;
			defaultParameters = this.extractDefaultParameters(proxy_);
		})
	}

	proxy_{|proxy_|

		proxy = proxy_;
		fxSlotCount = 0;
		fxHandles = IdentityDictionary.new;
		defaultParameters = this.extractDefaultParameters(proxy_);

		^proxy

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


	trigger {|parameter,event|
		var value = event;
		// i.x.trigger("1 0"): the Sequenceable shorthand for seq(\trigger, pattern)
		if( parameter.isKindOf(Symbol).not ) { ^this.seq(\trigger, parameter, event) };
		// R24: `?` and `|` resolve here, once per play (before, the operation Event itself
		// was sent: every step triggered, with amp nil)
		event = I8TStepResolver.resolveEvent(event);
		if( event.isKindOf(Event)) {
			value = event.val;
		};
		if( this.isRestValue(value).not ) {

	        //
			// if( parameter == \note, {
			// 	proxy.set(\t_trig,1,\note,(octave*12)+value);
			// }, {
			// 	proxy.set(parameter.asSymbol,value);
			// });

				switch( parameter.asSymbol,

				// \trigger, {
				// 	proxy.set(\t_trig,1,\amp,value);
				// },
					\fx, {
						this.fx_(value);
					},
					\octave, { octave = value.asFloat },
					\note, { this.playPitches(value, \note) },
					\degree, { this.playPitches(value, \degree) },
				\trigger, {
					proxy.set(\t_trig,1,\amp,value.asFloat);
				},
				\chord, { this.playPitches(value, \chord) },
				\key, { if( value.notNil ) { this.key_(value) } },
				\scale, { if( value.notNil ) { this.scale_(value) } },
				{ // default:
					proxy.set(parameter.asSymbol,this.coerceNumericValue(parameter, value));
				}
			);

		}

	}


	set {|parameter,value|
		switch(parameter.asSymbol,
			\fx, {
				this.fx_(value);
			},
			{
				proxy.set( parameter, this.coerceNumericValue(parameter, value) );
			}
		);
	}

	resolveFxEntry {|fx_|
		var fxName;
		var parts;
		var base;
		var variant;

		if( fx_.isKindOf(Function), {
			^(spec: (\filter -> fx_));
		});

		if( fx_.isKindOf(Association), {
			^(spec: fx_);
		});

		if( fx_.isKindOf(String) || fx_.isKindOf(Symbol), {
			fxName = fx_.asString;
			parts = fxName.split($.);
			base = parts[0].stripWhiteSpace.asSymbol;
			if(parts.size > 1) {
				variant = parts[1].stripWhiteSpace.asSymbol;
			};
			^this.proxyFxPreset(base, variant);
		});

		^nil;
	}

	clearFxSlots {
		var count = fxSlotCount;
		if(count.isNil) {
			count = 0;
		};
		if(count > 0) {
			count.do({|i|
				proxy[i + 1] = nil;
			});
		};
		fxSlotCount = 0;
	}

	clearFxHandles {
		if(fxHandles.isNil) {
			fxHandles = IdentityDictionary.new;
		} {
			fxHandles.clear;
		};
	}

	registerFxHandle {|fxEntry|
		var key;
		var paramMap;
		var defaults;

		key = fxEntry[\key];
		paramMap = fxEntry[\paramMap];
		defaults = fxEntry[\defaults];

		if(key.notNil && paramMap.notNil) {
			if(fxHandles.isNil) {
				fxHandles = IdentityDictionary.new;
			};
			fxHandles[key.asSymbol] = I8TProxyFx(this, key.asSymbol, paramMap, defaults);
		};
	}

	proxyFxPreset {|name, variant|
		var entry;
		var defaults;

		switch(name.asSymbol,
			\reverb, {
				defaults = (
					wet: 0.45,
					room: 0.75,
					damp: 0.55,
					gain: 1.2
				);

				switch(variant,
					\small, { defaults = (wet: 0.25, room: 0.35, damp: 0.35, gain: 1.05); },
					\medium, { defaults = (wet: 0.45, room: 0.65, damp: 0.5, gain: 1.2); },
					\large, { defaults = (wet: 0.7, room: 0.9, damp: 0.65, gain: 1.3); },
					\infinite, { defaults = (wet: 1.0, room: 1.0, damp: 0.98, gain: 1.35); }
				);

				entry = (
					key: \reverb,
					spec: (\filter -> {|in, reverbWet=0.45, reverbRoom=0.75, reverbDamp=0.55, reverbGain=1.2|
						var rev;
						var mixed;
						rev = FreeVerb.ar(in, 1, reverbRoom, reverbDamp);
						mixed = XFade2.ar(in, rev, (reverbWet * 2) - 1);
						(mixed * reverbGain).tanh;
					}),
					paramMap: (
						wet: \reverbWet,
						room: \reverbRoom,
						damp: \reverbDamp,
						gain: \reverbGain
					),
					defaults: defaults
				);
			},
			\lpf, {
				entry = (
					key: \lpf,
					spec: (\filter -> {|in, lpfFreq=1200, lpfRq=0.2|
						RLPF.ar(in, lpfFreq, lpfRq);
					}),
					paramMap: (freq: \lpfFreq, rq: \lpfRq),
					defaults: (freq: 1200, rq: 0.2)
				);
			},
			\hpf, {
				entry = (
					key: \hpf,
					spec: (\filter -> {|in, hpfFreq=180, hpfRq=0.5|
						RHPF.ar(in, hpfFreq, hpfRq);
					}),
					paramMap: (freq: \hpfFreq, rq: \hpfRq),
					defaults: (freq: 180, rq: 0.5)
				);
			},
			\distortion, {
				entry = (
					key: \distortion,
					spec: (\filter -> {|in, distortionGain=2.4|
						(in * distortionGain).tanh;
					}),
					paramMap: (gain: \distortionGain),
					defaults: (gain: 2.4)
				);
			},
			\overdrive, {
				entry = (
					key: \overdrive,
					spec: (\filter -> {|in, overdriveGain=3.0|
						(in * overdriveGain).tanh;
					}),
					paramMap: (gain: \overdriveGain),
					defaults: (gain: 3.0)
				);
			},
			\extreme, {
				entry = (
					key: \extreme,
					spec: (\filter -> {|in, extremeGain=4.0|
						(in * extremeGain).tanh;
					}),
					paramMap: (gain: \extremeGain),
					defaults: (gain: 4.0)
				);
			},
			\saturate, {
				entry = (
					key: \saturate,
					spec: (\filter -> {|in, saturateGain=1.5|
						(in * saturateGain).softclip;
					}),
					paramMap: (gain: \saturateGain),
					defaults: (gain: 1.5)
				);
			},
			\delay1, {
				entry = (
					key: \delay1,
					spec: (\filter -> {|in, delay1Wet=0.4, delay1Time=0.2|
						var d = DelayC.ar(in, 1, delay1Time);
						XFade2.ar(in, d, (delay1Wet * 2) - 1);
					}),
					paramMap: (wet: \delay1Wet, time: \delay1Time),
					defaults: (wet: 0.4, time: 0.2)
				);
			},
			\delay2, {
				entry = (
					key: \delay2,
					spec: (\filter -> {|in, delay2Wet=0.45, delay2Time=0.33, delay2Decay=1.2|
						var d = CombL.ar(in, 1, delay2Time, delay2Decay);
						XFade2.ar(in, d, (delay2Wet * 2) - 1);
					}),
					paramMap: (wet: \delay2Wet, time: \delay2Time, decay: \delay2Decay),
					defaults: (wet: 0.45, time: 0.33, decay: 1.2)
				);
			},
			\delay3, {
				entry = (
					key: \delay3,
					spec: (\filter -> {|in, delay3Wet=0.6, delay3Time=0.6, delay3Decay=2.5|
						var d = CombL.ar(in, 1, delay3Time, delay3Decay);
						XFade2.ar(in, d, (delay3Wet * 2) - 1);
					}),
					paramMap: (wet: \delay3Wet, time: \delay3Time, decay: \delay3Decay),
					defaults: (wet: 0.6, time: 0.6, decay: 2.5)
				);
			}
		);

		^entry;
	}

	applyFx {|fx_|
		var fxEntry;
		var fxEntries;
		var hasInvalid = false;

		if(proxy.isNil) {
			"Proxy.fx: proxy is nil".warn;
			^nil;
		};

		if( fx_.isNil || (fx_===false), {
			this.clearFxSlots;
			this.clearFxHandles;
			// clears the channel's fx if there is a channel; makes none
			this.channelIfAny !? {|ch| ch.setFxChain(nil) };
			fx = nil;
			^nil;
		});

		// L13(d): a mixer fx (not a proxy preset) is a channel trigger
		if( this.prIsChannelFx(fx_) ) {
			var ch = this.channel;
			if( ch.isNil ) { "Proxy.fx: no mixer channel for %".format(fx_).warn; ^nil };
			this.clearFxSlots;
			this.clearFxHandles;
			ch.setFxChain(fx_);
			fx = fx_;
			^fx
		};

		if( fx_.isKindOf(Collection) && (fx_.isKindOf(String) == false), {
			fxEntries = List.new;

			fx_.do({|item|
				var chainEntry = this.resolveFxEntry(item);
				if(chainEntry.notNil, {
					fxEntries.add(chainEntry);
				}, {
					("Proxy.fx: unsupported fx value in chain -> "++item).warn;
					hasInvalid = true;
				});
			});

			if(hasInvalid) {
				^nil;
			};

			this.clearFxSlots;
			this.clearFxHandles;
			// a preset replaces a channel fx set before (ASSUMED: fx = x replaces, as on a channel)
			this.channelIfAny !? {|ch| ch.setFxChain(nil) };
			fxEntries.do({|chainEntry, i|
				proxy[i + 1] = chainEntry[\spec];
				this.registerFxHandle(chainEntry);
			});
			fxSlotCount = fxEntries.size;
			fx = fx_;
			^fx;
		});

		fxEntry = this.resolveFxEntry(fx_);
		if(fxEntry.notNil) {
			this.clearFxSlots;
			this.clearFxHandles;
			this.channelIfAny !? {|ch| ch.setFxChain(nil) };
			proxy[1] = fxEntry[\spec];
			fxSlotCount = 1;
			this.registerFxHandle(fxEntry);
			fx = fx_;
			^fx;
		};

		("Proxy.fx: unsupported fx value -> "++fx_).warn;
		^nil;
	}

	fx {|value|
		if(value.notNil) {
			^this.applyFx(value);
		};
		^fx;
	}

	fx_ {|value|
		^this.applyFx(value);
	}

	doesNotUnderstand {

		arg selector ... args;

		var value = args[0];

		if (selector.isSetter) {

			if( parameters.isNil ) {
				parameters = IdentityDictionary.new;
			};

			parameters[selector.asGetter] = value;
			this.set(selector.asGetter, value);
			^"";
		};

		if (selector.isKindOf(Symbol)) {
			if(args.size == 0) {
				if(fxHandles.notNil && fxHandles[selector].notNil) {
					^fxHandles[selector];
				};
			};

			if(parameterProxies.isNil) {
				parameterProxies = IdentityDictionary.new;
			};
			if(parameters.isNil) {
				parameters = IdentityDictionary.new;
			};

			if(this.isKindOf(Sequenceable)) {
				if(parameterProxies[selector].isNil) {
					parameterProxies[selector] = I8TParameterProxy(this, selector);
				};
				^parameterProxies[selector];
			};

			if( parameters[selector].notNil ) {
				^parameters[selector];
			};
		};
		^nil;

	}

	defaultValueForParameter {|parameter|
		if(defaultParameters.notNil) {
			^defaultParameters[parameter.asSymbol];
		};
		^nil;
	}

	// note / degree / chord values -> the proxy (one note, or a chord through setChord)
	playPitches {|value, kind|
		var notes = this.midiNotesFor(value, kind);
		if( notes.isNil ) { ^this };
		if( (notes.size > 1) or: { kind == \chord } or: { value.isArray and: { value.isString.not } }, {
			this.setChord(notes.collect(_.min(128)));
		}, {
			var note = notes[0];
			if( (note >= 0) && (note < 128) ) {
				proxy.set(\t_trig,1,\note,note.min(128),\freq,note.min(128).midicps);
			};
		});
	}

	// send a chord to the proxy: fills an array control (\notes, or an array-sized \note),
	// wrapExtend'ed to the control's size; \freqs follows if present. Otherwise plays the root on \note/\freq
	setChord {|chord|
		var notes = chord.asArray.select({|n| n.isNumber and: { (n >= 0) && (n < 128) } });
		var target, size, freqsSize;
		if( notes.isEmpty ) { ^this };
		target = case
			{ this.hasControl(\notes) } { \notes }
			{ this.controlSize(\note) > 1 } { \note };
		if( target.notNil, {
			size = this.controlSize(target);
			proxy.set(\t_trig,1,target,notes.wrapExtend(size));
			if( this.hasControl(\freqs) ) {
				freqsSize = this.controlSize(\freqs);
				proxy.set(\freqs,notes.midicps.wrapExtend(freqsSize));
			};
		}, {
			proxy.set(\t_trig,1,\note,notes.first,\freq,notes.first.midicps);
		});
	}

	// the proxy's ControlNames, or [] - explicit checks instead of try: sclang 3.13 corrupts the
	// caller's operand stack when an error is caught by try, and controlSize is used inside expressions
	proxyControls {
		var controls;
		if( proxy.isNil or: { proxy.respondsTo(\controlNames).not } ) { ^[] };
		controls = proxy.controlNames;
		if( controls.isKindOf(Collection).not ) { ^[] };
		^controls.select({|c| c.isKindOf(ControlName) })
	}

	hasControl {|name|
		^this.proxyControls.any({|c| c.name == name })
	}

	controlSize {|name|
		var control = this.proxyControls.detect({|c| c.name == name });
		if( control.notNil ) {
			if( control.defaultValue.isKindOf(Collection) ) {
				^control.defaultValue.size;
			};
		};
		^1
	}

	extractDefaultParameters {|proxy_|
		var defaults = IdentityDictionary.new;
		var source;
		var functionDef;
		var argNames;
		var frame;

		if(proxy_.respondsTo(\source)) {
			source = proxy_.source;
		};

		if(source.isKindOf(Function)) {
			if(source.respondsTo(\def)) {
				functionDef = source.def;
			};

			if(functionDef.notNil && functionDef.respondsTo(\argNames) && functionDef.respondsTo(\prototypeFrame)) {
				argNames = functionDef.argNames;
				frame = functionDef.prototypeFrame;

				if(argNames.notNil && frame.notNil) {
					argNames.do({|argName, index|
						if(frame[index].notNil) {
							defaults[argName.asSymbol] = frame[index];
						};
					});
				};
			};
		};

		^defaults;
	}

	amp_ {|value|
		proxy.set( \amp, value );
	}

	amp {|value|
		if( value.notNil ) {
			proxy.set( \amp, value );
		};
		^amp;
	}



	// ------------------------------------------------------------ mixer channel (L13(d), LAZY)
	// SYSTEM (quoted): "a channel is created only on the first send/connect/non-preset
	// fx/i.x.channel; INSTRUMENT internal reads must not trigger it." INSTRUMENT reads
	// channelIfAny (I8TMain:prChannelOf); the four triggers go through channel.

	// the live channel this proxy plays through, or nil. Never makes one.
	channelIfAny {
		^if( channel.isKindOf(I8TChannel) and: { channel.getchannelGroup.notNil } ) { channel }
	}

	// i.x.channel: the proxy's channel, made on first use (twice = once)
	channel {
		^this.channelIfAny ?? { this.prEnsureChannel }
	}

	// R15: I8TMain hands a Proxy the old instrument's channel; it becomes the channel's input
	channel_ {|channel_|
		if( channel_.isKindOf(I8TChannel) and: { channel_.getchannelGroup.notNil } and: { channel_.input !== this } ) {
			channel_.setInput(this); // calls prRouteTo
		} {
			channel = channel_;
		};
	}

	prEnsureChannel {
		var m = main ? nodeGraph, ch;
		if( m.isNil or: { m.mixer.isNil } ) { ^nil };
		ch = m.mixer.addChannel(this); // setInput -> prRouteTo
		// as I8TMain:setupNode does for a synth named kick... (ASSUMED: same channel as a synth's)
		if( ch.notNil and: { name.asString.find("kick").notNil } ) { ch.free(\locut) };
		^this.channelIfAny
	}

	isMonitoring { ^proxy.notNil and: { proxy.monitor.notNil } and: { proxy.monitor.isPlaying } }

	// I8TChannel:setInput: from now on the monitor plays into ch's inbus, at the head of its group
	prRouteTo {|ch|
		channel = ch;
		if( proxy.isNil ) { ^this };
		proxy.addDependant(this); // a later proxy.play goes into the channel too (update)
		if( this.isMonitoring, {
			this.prMoveInto(ch, nil);
		}, {
			// not started (ASSUMED): only its next play's default out changes
			proxy.initMonitor.out_(ch.inbus.index);
		});
	}

	// ch is killed, or another instrument took it over: the monitor goes back to bus 0
	prChannelGone {|ch|
		if( ch !== channel ) { ^this };
		channel = nil;
		monGroup = nil;
		if( proxy.isNil ) { ^this };
		proxy.removeDependant(this);
		if( this.isMonitoring.not ) { ^proxy.monitor !? {|mon| mon.out_(0) } };
		if( ch.getchannelGroup.isNil, {
			// killed: the monitor's group died with the channel's group, so a new one is due
			routing = true;
			proxy.play(0);
			routing = false;
		}, {
			// taken over: the same group goes where a bare play puts it (tail of the default group)
			this.prMoveMonitor(proxy.homeServer.defaultGroup, \addToTail, 0, nil);
		});
	}

	// MED-1: JITLib's Monitor makes a new group on every group change and only releases the
	// old one's synths (InBus.sc playNToBundle), so re-playing into the channel leaked an empty
	// group per play. The monitor's group is moved instead (no /g_new, no new link synths), and
	// `stale` (the group a bare play left behind) is freed once its synths have faded.
	prMoveInto {|ch, stale|
		var g = ch.getchannelGroup;
		if( g.isNil or: { ch.inbus.isNil } ) { ^this };
		this.prMoveMonitor(g, \addToHead, ch.inbus.index, stale);
		monGroup = proxy.monitor.group;
	}

	// one bundle, on the clock and quant a bare play's bundle goes on (BusPlug:play), so the
	// move never reaches the server before the group it moves
	prMoveMonitor {|target, addAction, out, stale|
		var mon = proxy.monitor, grp = mon.group, server = grp.server, b = MixedBundle.new;
		var fade = mon.fadeTimes.asArray.maxItem ? 0.02;
		if( grp.group !== target ) {
			b.add(if( addAction == \addToHead ) { target.moveNodeToHeadMsg(grp) } { target.moveNodeToTailMsg(grp) });
		};
		// read when sent: an earlier move still waiting for its quant may change it first
		b.onSend({ if( mon.out != out ) { mon.out_(out) } });
		if( stale.notNil and: { stale !== grp } and: { stale.isPlaying } ) {
			b.sched(fade, { server.sendBundle(server.latency, stale.freeMsg) });
		};
		b.schedSend(server, proxy.clock ? TempoClock.default, proxy.quant);
	}

	// NodeProxy:play has no target of ours (it takes the default group): re-route into the channel
	update {|obj, what|
		if( obj !== proxy ) { ^this };
		// Monitor:stop frees its group itself
		if( what == \stop ) { monGroup = nil; ^this };
		if( (what == \play) and: { routing != true } and: { this.isMonitoring } ) {
			this.channelIfAny !? {|ch| this.prMoveInto(ch, monGroup) };
		};
	}

	send {|targetChannel, connect=true|
		if( targetChannel.isKindOf(I8TChannel).not ) { "Not a valid Channel".warn; ^nil };
		// un-sending needs no channel (ASSUMED: makes none)
		if( connect == false ) { ^this.channelIfAny !? {|ch| ch.send(targetChannel, false) } };
		^this.channel !? {|ch| ch.send(targetChannel, true) }
	}

	connect {|targetChannel|
		if( targetChannel.isKindOf(I8TChannel).not ) { "Not a valid Channel".warn; ^nil };
		^this.channel !? {|ch| ch.connect(targetChannel) }
	}

	disconnect {|targetChannel|
		^this.channelIfAny !? {|ch| ch.disconnect(targetChannel) }
	}

	// a mixer fx (what I8TChannel:setFxChain takes) that is no proxy preset; a list only
	// when every item is one (ASSUMED: a list mixing presets and mixer fx is no trigger)
	prIsChannelFx {|v|
		var one = {|x|
			(x.isKindOf(Symbol) or: { x.isKindOf(String) } or: { x.isKindOf(SynthDef) }
				or: { x.isKindOf(SynthDefVariant) } or: { x.isKindOf(I8TFolder) })
			and: { this.resolveFxEntry(x).isNil }
			and: { (main ? nodeGraph).notNil }
			and: { I8TChannel.validFx(main ? nodeGraph, x) == true }
		};
		if( v.isKindOf(String).not and: { v.isKindOf(Collection) } ) {
			^v.notEmpty and: { v.every(one) }
		};
		^one.value(v)
	}


}
