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
	fx {|fx|
		if( fx.notNil ) { this.prSharedNotice("fx") };
		^parent.fx(fx)
	}
	fx_ {|fx|
		this.prSharedNotice("fx");
		^parent.fx_(fx)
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
		^super.set(parameter, value)
	}
	trigger {|parameter, value_|
		// a sequenced fxSet on a voice sets the shared chain
		if( parameter == \fxSet ) { ^parent.trigger(parameter, value_) };
		^super.trigger(parameter, value_)
	}
}
