MIDIController {

	var <> target;
	var <> name;
	var <> type;
	var <> ctlNum;
	var <> channel;
	var <> sourceId;
	var <> range;
	var <> protocol;

	var callbacks;

	*new {|target_, sourceId_, type_, ctlNum_, channel_ |
		^super.new.init(target_, sourceId_, type_, ctlNum_, channel_ );
	}

	init {|target_, sourceId_, type_, ctlNum_, channel_ |

		protocol = "midi";

		target = target_;
		sourceId = sourceId_;
		type = type_;
		ctlNum = ctlNum_;
		channel = channel_;

		name = (protocol++'_'++sourceId++'_'++type++'_'++ctlNum++'_'++channel).asSymbol;

		callbacks = ();


		this.addResponder( type_,  sourceId, ctlNum_, channel_ );


	}

	// R10: the MIDIdefs are permanent (Cmd-. is a panic, the bindings survive it);
	// free / MIDIManager:free / removeDevice drop them. Redefining under the same
	// key reuses the def, so permanent_ is idempotent here.
	addResponder {|messageType, sourceId, ctlNum, channel|
		switch(messageType,
			\cc, {

				var func = MIDIdef.cc( (name ++"_"++ctlNum++"_cc").asSymbol,
					{arg ...args;
						this.set(args[0])

					}, ctlNum, channel, sourceId
				);
				callbacks[\cc]= func.permanent_(true);

			},
			\note, {

				var func;

				func = MIDIdef.noteOn( (name ++ "_noteOn" ).asSymbol,
					{

						arg ...args;

						this.set(args[1],args[0]);

					}, ctlNum, channel, sourceId
				);

				callbacks[\noteOn]= func.permanent_(true);

				func = MIDIdef.noteOff( (name ++ "_noteOff" ).asSymbol,
					{arg ...args;

						// velocity 0, like a noteOn with velocity 0: the release velocity is not a note's
						// amplitude (it started a new note)
						this.set(args[1],0);

					}, ctlNum, channel, sourceId
				);

				callbacks[\noteOff]= func.permanent_(true);


			},
			{ "message type not recognized".postln; }
		);

	}



	// L13(c): listen to a new source uid. Same MIDIdef keys, so redefining
	// replaces the old responder (rebinding twice = once). Only \cc and \note
	// controllers have responders.
	rebind {|sourceId_|
		if( (type == \cc) or: { type == \note } ) {
			sourceId = sourceId_;
			this.addResponder( type, sourceId, ctlNum, channel );
		};
	}

	// drop this controller's responders (they are permanent, Cmd-. no longer does)
	free {
		callbacks.do({|f| if( f.isKindOf(AbstractResponderFunc) ) { f.free } });
		callbacks = ();
	}

	set {|param1,param2|
		target.set(this, param1, param2);
	}

}
