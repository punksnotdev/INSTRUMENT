Looper : I8TSynthInstrument
{


		var <buffers;
		var maxDuration;
		var numChannels;

		var <>bus;
		var recSynths;
		var <playSynths;
		var <durations;
		var lastDuration;

		var rate;

		// var }<nextLayer;

		classvar constructing = false;
		// loopRead / loopWrite live next to this file (looper/), not in Sounds/SynthDefs
		// where I8TSynthLoader looks: load them once per process (R20)
		classvar <>defsLoaded = false;

		*loadDefs {
			if( defsLoaded != true ) {
				(this.filenameSymbol.asString.dirname +/+ "looper/*.scd").pathMatch.do(_.load);
				defsLoaded = true;
			};
		}

		*new{|bus_|
			var looper;
			// the superclass constructors (I8TNode ... I8TSynthInstrument *new)
			// each call init; skip those so the looper is built once, below
			constructing = true;
			protect { looper = super.new } { constructing = false };
			^looper.init(this.graph,bus_);
		}

		init{|main_,bus_|

			if( constructing or: { main_.isNil } ) { ^this };

			this.class.loadDefs;

			if( bus_.isInteger, {
				bus = bus_;
			}, {
				bus = 0;
			});

			rate = 1;
			amp = 1;

			buffers = IdentityDictionary.new;
			playSynths = IdentityDictionary.new;
			recSynths = IdentityDictionary.new;
			durations = IdentityDictionary.new;

			maxDuration = 60;
			numChannels = 1;

			this.amp=1;

			super.init(main_,"looper_"++bus);
		}



		// the sequencer of the main this looper was added to (addNode sets it);
		// main is I8TNode.graph, which still points at a killed main after Cmd-.
		looperSequencer {
			^sequencer ?? { main.sequencer }
		}

		rec {|layer|
			this.looperSequencer.recLooper( this, layer );
		}

		start {|layer|
			if( layer.notNil, {
				this.looperSequencer.startLooper( this, layer );
			}, {
				buffers.do({|buffer,index|

					// if( playSynths[index].isKindOf(Synth) == false ) {
						this.looperSequencer.startLooper( this, index );
					// };


				});
			});
		}

		stop {|layer|
			if( layer.notNil, {
				this.looperSequencer.stopLooper( this, layer );
			}, {
				playSynths.collect({|playSynth,index|
					this.looperSequencer.stopLooper( this, index );
				});
			});
		}
		play {|layer|
			this.start(layer);
			super.play;
		}


		// delete {|layer|
		// 	// if no layers selected
		// 	// delete all available layers
		//
		// 		// if layer exists
		// 		// delete it
		// }


		stopRecording {|nextLayer|


			if( recSynths[nextLayer].isKindOf(Synth)) {
				var recDuration;
				recDuration = TempoClock.default.beats - lastDuration;
				recSynths[nextLayer].free;
				// recDuration = recDuration / TempoClock.default.tempo;
				durations[nextLayer]= recDuration / TempoClock.default.tempo;
				recSynths[nextLayer] = nil;
			};

		}


		recordBuffer{|nextLayer|
			// if buffer for nextLayer not allocated,
			if( main.server.sampleRate.notNil && maxDuration.isKindOf(Number) ) {
				if( maxDuration > 0 ) {
				// if( buffers[ nextLayer ].isKindOf(Buffer) == false ) {
					// re-recording a layer replaces its buffer and rec synth
					if( recSynths[ nextLayer ].isKindOf(Synth) ) {
						recSynths[ nextLayer ].free;
						recSynths[ nextLayer ] = nil;
					};
					if( buffers[ nextLayer ].isKindOf(Buffer) ) {
						var old = buffers[ nextLayer ], play = playSynths[ nextLayer ];
						// a loopRead may still be playing it (its bufnum would be
						// reused at once): free it when that synth has ended
						if( play.isKindOf(Synth), { play.onFree({ old.free }) }, { old.free });
					};
					buffers[ nextLayer ] = Buffer.alloc(
						main.server,
						main.server.sampleRate * maxDuration,
						1,
						{|buffer|
							var rec = Synth(\loopWrite, [
								\inBus, bus,
								\buffer, buffer
							], group ? main.server);
							recSynths[ nextLayer ] = rec;
							lastDuration = TempoClock.default.beats;
							// Cmd-. frees it (NodeWatcher reports the end): keep what was recorded
							// up to then and forget the dead node, as stopRecording would
							rec.register;
							rec.onFree({
								if( recSynths[ nextLayer ] === rec ) {
									durations[ nextLayer ] = (TempoClock.default.beats - lastDuration) / TempoClock.default.tempo;
									recSynths[ nextLayer ] = nil;
								};
							});
						}
					);
				// };
				};
			};


		}

		performRec {|nextLayer|
			if( nextLayer.notNil, {

				this.recordBuffer(nextLayer)

			});
		}



		performStart {|nextLayer|

			if( nextLayer.notNil, {

				this.stopRecording(nextLayer);

				if( buffers[nextLayer].isKindOf(Buffer), {


					var synth;

					// play it:
					// first stop it if running

					if( playSynths[nextLayer].isKindOf(Synth)) {
						playSynths[nextLayer].release;
					};
					// then create new synth:

					if( fxSynth.isKindOf(Synth), {
						main.server.bind {
							synth = Synth.new( \loopRead,
								[
								\out,fxBus,
								\buffer, buffers[nextLayer],
								\duration, durations[nextLayer],
								\amp, amp,
								\rate, rate
							], fxSynth, \addBefore );
							synth.register;
						};


					}, {

						main.server.bind {
							synth = Synth.new(
								\loopRead,[
									// its channel's inbus (set by the mixer): without \out it
									// played to bus 0, past its channel and the master
									\out, this.playOut,
									\buffer, buffers[nextLayer],
									\duration, durations[nextLayer],
									\amp, amp,
									\rate, rate
								],
								group,
								\addToHead
							);
							synth.register;
						};


					});


					playSynths[nextLayer] = synth;
					// forget it once it has ended, so a later re-rec frees the buffer at once
					synth.onFree({ if( playSynths[nextLayer] === synth ) { playSynths.removeAt(nextLayer) } });

				}, {
					"I8TLooper: layer id not found".postln;
				});

			});

		}

		performStop {|nextLayer|

			if( nextLayer.notNil, {

				this.stopRecording(nextLayer);

				if( playSynths[nextLayer].isKindOf(Synth), {

					playSynths[nextLayer].release;

				}, {
					"I8TLooper: layer id not found".postln;

				});

			}, {
				playSynths.collect({|playSynth|
					if( playSynth.isKindOf(Synth)) {
						playSynth.release;
					};
				});
			});

		}

		seek {|layer|

			// if no layers selected
			// seek all available layers

				// if layer exists
				// seek it

		}


		trigger {|parameter,value|

			if( value.notNil ) {


				if( value.isKindOf(Event) == false, {
					value = ( val: value, amplitude: 0.5 );
				});

				switch( parameter,

					\amp, {

						this.amp_( value.val );

					},
					\rate, {
						this.rate_( value.val );

					}
				)

			}
		}


		set {|parameter,value|

			if( parameter == \amp ) {
				amp = value;
				this.amp_(amp);
			};


		}


		amp_ {|value,layer|

			if( value.notNil && value != \r ) {

				amp = value.asFloat;

				if( layer.isNil, {

					playSynths.collect({|playSynth|
						playSynth.set( \amp, amp );
					});

				}, {

					if(playSynths[layer].notNil ) {
						playSynths[layer].set( \amp, amp );
					}

				});
			}
		}

		rate_ {|value,layer|
			if( value.notNil && value != \r ) {

				if( layer.isNil, {

					playSynths.collect({|synth|
						synth.set( \rate, value.asFloat );
					});

				}, {

					if(playSynths[layer].notNil ) {
						playSynths[layer].set( \rate, value.asFloat );
					}

				});
				rate = value;
			}
		}

		// where loopRead writes: the channel's inbus once the mixer has added the
		// looper (I8TChannel:setInput sets outbus), else bus 0 as before
		playOut { ^outbus ? 0 }

		// a layer already playing when the mixer adds the looper follows it there
		outbus_ {|outbus_|
			super.outbus_(outbus_);
			playSynths.do {|s| if( s.isKindOf(Synth) ) { s.set(\out, this.playOut) } };
		}

		// .seq shorthands:

		vol {|pattern,index|
			var isPattern = (
				(pattern.isKindOf(String)) || (pattern.isKindOf(Array))
			);

			if( isPattern, {
				["is Pattern", pattern].postln;
				if( index.isNil, {
					^this.seq(\amp,pattern);
				}, {
					^this.seq(\amp,pattern);
				});
			}, {
				var amp = pattern;
				this.amp_(amp,index);
			});
		}


		rate {|pattern,index|
			var isPattern = (
				(pattern.isKindOf(String)==true) || (pattern.isKindOf(Array)==true)
			);

			if( (index.isNil && (isPattern)), {
				^this.seq(\rate,pattern);
			}, {
				var rate = pattern;
				this.rate_(rate,index);
			});
		}




	fx_ {|synthdef|

		super.fx_(synthdef);

		playSynths.collect({|synth|
			if( synth.isKindOf(Synth), {
				if( fxSynth.notNil, {
					synth.moveBefore(fxSynth);
					synth.set(\out,fxBus);
				}, {
					synth.moveBefore(group);
					synth.set(\out,this.playOut);
				});
			});
		})
	}

	fxSet {|parameter,value|

		^super.fxSet(parameter,value)

	}


}
