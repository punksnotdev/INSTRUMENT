// One extra voice of a synth instrument: i.pad.voices = 3 makes voices 1 and 2
// (voice 0 is i.pad itself). A voice is a full instrument line with its own
// sequencer track ('pad.1', 'pad.2', ...), but it has no channel of its own:
// its synths are created in the parent's channel group and write to the
// parent's outbus, so every voice plays through the parent's one FX chain.
// group / outbus / channel are read through the parent on every use (no copy),
// so a voice follows the parent whenever its channel is set up again.
// The synth is instrument-wide: setting it on a voice sets it on the parent,
// which passes it on to every voice.
I8TSynthVoice : I8TSynthPlayer {

	var <parent;
	var <index;
	var lastTransport; // [selector, logical time, via] of the last play / stop not yet paired

	// main_: the parent's session. Pass it in: on a synth player the `main` getter
	// (I8TInstrument's) is nil, since I8TSynthPlayer keeps its own `main` var.
	*new {|parent_, index_, main_|
		// a sequenced \synthdef step leaves the parent a SynthDesc (SynthDescLib.at); *new takes
		// only a SynthDef or SynthDefVariant, so use the def the desc keeps (nil: read from disk)
		var def = parent_.synthdef, voice;
		if( def.isKindOf(SynthDesc) ) { def = def.def };
		voice = super.new(def, nil, main_);
		^voice !? { voice.prInitVoice(parent_, index_) }
	}

	// I8TSynthInstrument:init makes a Group of its own. A voice uses the parent's,
	// so the /g_new is built in a bundle that is never sent. Inside an open
	// bundle (makeBundle would swallow its messages too) the group is freed instead.
	init {|main_, synthdef_, name_|
		var server;
		if( main_.isKindOf(I8TMain).not or: { synthdef_.isNil } ) { ^super.init(main_, synthdef_, name_) };
		server = main_.server;
		if( server.addr.hasBundle ) {
			super.init(main_, synthdef_, name_);
			group.free;
		} {
			server.makeBundle(false, { super.init(main_, synthdef_, name_) });
		};
		group.unregister;
		group = nil;
		groupID = nil;
	}

	prInitVoice {|parent_, index_|
		parent = parent_;
		index = index_;
		// nil: inherit the parent's (see the overrides below)
		mode = nil;
		octave = nil;
	}

	// ------------------------------------------------------------ shared settings
	// A voice shares the parent's settings; whatever is set on the voice overrides
	// the shared value for it alone, and setting it to nil drops the override.
	// Synth parameters (cutoff, amp, ...) are overrides in this voice's own
	// synth_parameters; octave, mode and key/scale are nil until overridden.

	effectiveSynthParameters {
		^parent.effectiveSynthParameters.copy.putAll(synth_parameters)
	}

	// the parent changed a shared parameter live: follow it unless overridden
	prFollowShared {|parameter, value|
		if( synth_parameters[parameter].isNil and: { synth.isKindOf(Synth) } and: { synth.isPlaying } ) {
			synth.set(parameter, value);
		};
	}

	// drop an override; the last synth goes back to the shared value
	prDropOverride {|parameter|
		var shared;
		if( synth_parameters[parameter].isNil ) { ^this };
		synth_parameters.removeAt(parameter);
		shared = parent.effectiveSynthParameters[parameter];
		if( shared.notNil and: { synth.isKindOf(Synth) } and: { synth.isPlaying } ) {
			synth.set(parameter, shared);
		};
	}

	mode { ^mode ?? { parent.mode } }

	octave { ^octave ?? { parent.octave } }
	octave_ {|value|
		if( value.isNil ) { octave = nil; ^this };
		^super.octave_(value)
	}
	midiNotesFor {|val, kind = \note|
		^this.resolvePitches(val, kind) !? {|p| p + (this.octave * 12) };
	}

	amp_ {|value|
		if( value.isNil ) { ^this.prDropOverride(\amp) };
		^super.amp_(value)
	}

	// the parent's effective scale, then this voice's own parts (key_/scale_ = nil: inherit again)
	scale { ^parent.scale.applySpec(scaleOverride).live_(true) }
	scaleIfSet {
		^(scaleOverride.notNil or: { parent.scaleIfSet.notNil }).if({ this.scale }, { nil });
	}
	resolvePitches {|val, kind = \note|
		^I8TScale.pitchesFor(val, kind, parent.scale.applySpec(scaleOverride).live_(false));
	}

	// ------------------------------------------------------------ transport
	// i.play / i.stop call play / stop on every node, voices included, and the parent's
	// play / stop reaches its voices as well: one i.play reaches a voice twice, once
	// directly (`play`) and once through its parent (prFromParent). Run twice, a running
	// track would restart on the next bar and a mono voice would be released twice. So the
	// second call of such a pair is skipped, and only when it would change nothing:
	// - one direct and one parent call (two direct, or two parent, calls never pair),
	// - of the same selector, at the same logical time,
	// - with the voice's track already where the call puts it (play: the track and all its
	//   parameter tracks playing; stop: none playing). A pause or stop in between (the
	//   voice's own, i.pause, Cmd-.) leaves the track stopped: a play after it always runs.
	// - and no trigger in between (a mono stop must release a synth made since).
	// The pair clears the mark, so a later i.play at the same time runs again. position is
	// not looked at: Sequencer:playInstrument / stopInstrument do not use it.
	prTransport {|selector, position, via|
		var now = thisThread.seconds, last = lastTransport;
		lastTransport = nil;
		if( last.notNil and: { last[1] == now } and: { last[0] == selector } and: { last[2] != via }
			and: { this.prTrackIs(selector) } ) { ^this };
		lastTransport = [selector, now, via];
		^if( selector == \play, { super.play(position) }, { super.stop(position) })
	}
	// the voice's track is where `selector` puts it
	prTrackIs {|selector|
		var track = this.sequencer !? {|s| s.sequencerTracks[name] };
		if( track.isNil ) { ^false };
		^if( selector == \play, {
			(track.playing == true) and: { track.parameterTracks.every {|p| p.playing == true } }
		}, {
			(track.playing != true) and: { track.parameterTracks.every {|p| p.playing != true } }
		})
	}
	play {|position| ^this.prTransport(\play, position, \direct) }
	stop {|position| ^this.prTransport(\stop, position, \direct) }
	// the parent's play / stop reaching this voice
	// R51-B (p2c): in the i.play that ends a panic, a voice stopped by hand while panicked stays stopped
	// when that i.play plays its parent, as a plain node stopped by hand does (I8TMain:play skips it)
	prFromParent {|selector, position|
		if( main.prPanicHandStopped !? {|s| s.includes(this) } ? false ) { ^this };
		^this.prTransport(selector, position, \parent)
	}

	group { ^parent.group }
	group_ {|group_| }
	outbus { ^parent.outbus }
	outbus_ {|outbus_| }
	channel { ^parent.channel }
	channel_ {|channel_| }

	// the synth is instrument-wide
	synthdef_ {|synthdef_| ^parent.synthdef_(synthdef_) }
	setContent {|content_| ^parent.setContent(content_) }

	voices { ^parent.voices }
	voices_ {|n| ^parent.voices_(n) }
	voice {|k| ^parent.voice(k) }

	// the channel is the parent's (one FX chain per instrument): changing it from a voice changes it for all
	prSharedNotice {|what|
		"%: % acts on %'s channel, shared by all its voices".format(name, what, parent.name).postln;
	}
	// same signature as Sequenceable:fx(pattern, test): test is passed on
	fx {|fx, test|
		if( fx.notNil ) { this.prSharedNotice("fx") };
		^parent.fx(fx, test)
	}
	fx_ {|fx, test|
		this.prSharedNotice("fx");
		^parent.fx_(fx, test)
	}
	fxSet {|parameter, value|
		this.prSharedNotice("fxSet");
		^parent.fxSet(parameter, value)
	}
	send {|targetChannel, connect = true|
		this.prSharedNotice("send");
		^parent.send(targetChannel, connect)
	}
	connect {|targetChannel|
		this.prSharedNotice("connect");
		^parent.connect(targetChannel)
	}
	disconnect {|targetChannel|
		this.prSharedNotice("disconnect");
		^parent.disconnect(targetChannel)
	}
	set {|parameter, value|
		// channel EQ
		if( [\low, \middle, \high].includes(parameter.asSymbol) ) { ^parent.set(parameter, value) };
		// i.pad.voice(1).cutoff = nil: back to the shared value
		if( value.isNil ) { ^this.prDropOverride(parameter.asSymbol) };
		^super.set(parameter, value)
	}
	trigger {|parameter, value_|
		lastTransport = nil;
		// a sequenced fxSet on a voice sets the shared chain
		if( parameter == \fxSet ) { ^parent.trigger(parameter, value_) };
		^super.trigger(parameter, value_)
	}
}
