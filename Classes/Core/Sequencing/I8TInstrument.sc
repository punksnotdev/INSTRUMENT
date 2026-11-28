I8TInstrument : Sequenceable
{


    var group;
	var groupID;

	var outbus;

	var <>synth;
	var <>synths;
	var <>volume;
	var <>octave;
	var <scaleOverride; // own scale parts (root and/or mode) over the global scale; nil = inherit
	var <main;
    var <>channel;
	// var synthGroup;
	var outGroup;


	*new{|name_,main_|
		^super.new.init(name_,main_);
	}


	init{|main_,name_|

		volume = 1;
		octave = 4;
		synths = List.new;
		main = main_;
		super.init(main_,name_);


	}

	trigger {

	}

	// ------------------------------------------------------------ voices (C4)
	// Only a synth player has voices (I8TSynthPlayer overrides these). On any other
	// instrument (a Proxy, ...) each call posts one warning and returns a do-nothing
	// stand-in (R7), so i.p.voice(1).note("0") does not throw. Defined here and not on
	// Sequenceable, so a group keeps its members named voice / voices (R8).
	voices { ^this.prVoicesStub("voices") }
	voices_ {|n| ^this.prVoicesStub("voices = %".format(n.cs)) }
	voice {|k| ^this.prVoicesStub("voice(%)".format(k.cs)) }
	prVoicesStub {|what|
		var m = main ? I8TNode.graph;
		var message = "%.%: ignored, only a synth instrument has voices (% is a %)".format(name, what, name, this.class.name);
		if( m.isKindOf(I8TMain), { m.prWarn(message) }, { message.warn });
		^I8TMissing("%.%".format(name, what).asSymbol)
	}

	set {|parameter,value|

	}


	createParametersArray {|array|
		var parameters_array = List.new;

		array.keysValuesDo({|key,value|
			parameters_array.add(key.asSymbol);
			parameters_array.add(value);
		})

		^parameters_array
	}

	// note name or number -> semitones (C-relative, octave 4 = 0). Non-strings fall back to raw.asFloat.
	parseNote {|raw|
		^I8TScale.parseNote(raw);
	}

	// ------------------------------------------------------------ scale / key

	// the effective scale (own parts over the global scale); `live` so lazy chords made from it follow the player
	scale {
		^I8TScale.global.applySpec(scaleOverride).live_(true);
	}
	key { ^this.scale }

	// i.x.scale = \dorian (mode only), i.x.key = 'Dm' (root + mode), i.x.key = 'D' (D major), nil = inherit again
	scale_ {|spec|
		scaleOverride = I8TScale.mergeSpecs(scaleOverride, spec);
	}
	key_ {|spec| this.scale_(spec) }

	keyRoot { ^this.scale.root }

	// the effective scale if anything (this instrument, its group or the global key) set one, else nil
	scaleIfSet {
		^(scaleOverride.notNil or: { I8TScale.globalIsSet }).if({ this.scale }, { nil });
	}

	// a sequenced value -> semitones above C (key root included, octave not), or nil for a rest.
	// kind: \note, \degree or \chord (see I8TScale:*pitchesFor)
	resolvePitches {|val, kind = \note|
		^I8TScale.pitchesFor(val, kind, I8TScale.global.applySpec(scaleOverride));
	}

	// ... plus the octave: MIDI note numbers
	midiNotesFor {|val, kind = \note|
		^this.resolvePitches(val, kind) !? {|p| p + (octave * 12) };
	}


	group_ {|group_| }
  	group {
  		^group;
  	}


  	outbus_ {|outbus_|
  		outbus = outbus_;
  	}
  	outbus {
  		^outbus;
  	}


    send {|targetChannel,connect=true|
        ^channel.send(targetChannel,connect);
    }

    connect {|targetChannel|
        ^channel.connect(targetChannel);
    }

    disconnect {|targetChannel|
        ^channel.disconnect(targetChannel);
    }



}
