InstrumentGroup : Sequenceable
{

	var <amp;
	var <octave;
	var <clock;
	var <baseClock;
	var fx;

	var <childrenStopped;
	// members dropped by re-evaluating the group (i.g = [a, b] after [a, b, c]):
	// they stay in the dictionary but play does not restart them
	var <removedKeys;

	var <dictionary;
	var missWarned; // R7: member key -> logical time of its last missing-member warning
	var <groupSpeed;

	var <groupFx;

	var <scaleOverride;

	*new {
		^super.new.init;
	}

	init {
		dictionary = ();
		childrenStopped = IdentityDictionary.new;
		removedKeys = Set.new;
		groupSpeed = 1;
	}

	markRemoved {|key| removedKeys.add(key) }

	// a removed member is back: forget that it was removed and stopped
	unmarkRemoved {|key|
		if( removedKeys.includes(key) ) {
			removedKeys.remove(key);
			childrenStopped.removeAt(key);
		};
	}


	play {

		this.collect({|item,key|			
			if(( removedKeys.includes(key).not and: { (childrenStopped[key] == true) || (childrenStopped[key].isNil == true) } )) {			
				if( (item.isKindOf(I8TNode)) || (item.isKindOf(InstrumentGroup)) ) {						
					item.play;
				};
			};
		});

	}


	stop {|key|

		if( key.isNil, {

			this.collect({|item|
				if( (item.isKindOf(I8TInstrument)) || (item.isKindOf(InstrumentGroup))) {
					item.stop;
				};
			});

		}, {

			var item = dictionary.at(key);

			item.stop;
			childrenStopped[key] = true;

		});
	}

	pause {|key|

		if( key.isNil, {

			this.collect({|item|
				if( (item.isKindOf(I8TInstrument)) || (item.isKindOf(InstrumentGroup))) {
					item.pause;
				};
			});

		}, {

			var item = dictionary.at(key);

			item.pause;
			childrenStopped[key] = true;

		});
	}

	go {|time, now = false|
		this.collect({|item|
			if( (item.isKindOf(I8TInstrument)) || (item.isKindOf(InstrumentGroup))) {
				item.go(time, now);
			};
		});
	}
	set {|parameter,value_|

		this.collect({|item|
			if( (item.isKindOf(I8TInstrument)) || (item.isKindOf(InstrumentGroup))) {
				item.set(parameter,value_);
			};
		});

	}

	amp_ {|value_|

		this.collect({|item|
			if( (item.isKindOf(I8TInstrument)) || (item.isKindOf(InstrumentGroup))) {
				item.amp = value_;
			};
		});
		amp = value_;
	}

	octave_ {|value_|

		this.collect({|item|
			if( (item.isKindOf(I8TInstrument)) || (item.isKindOf(InstrumentGroup))) {
				item.octave = value_;
			};
		});
		octave = value_;
	}


	// i.g.scale = \dorian / i.g.key = 'Dm': pushed to every member (like octave). nil: members inherit again
	scale_ {|spec|
		this.collect({|item|
			if( (item.isKindOf(I8TInstrument)) || (item.isKindOf(InstrumentGroup))) {
				item.scale_(spec);
			};
		});
		scaleOverride = I8TScale.mergeSpecs(scaleOverride, spec);
	}
	key_ {|spec| this.scale_(spec) }

	scale { ^I8TScale.global.applySpec(scaleOverride).live_(true) }
	key { ^this.scale }
	keyRoot { ^this.scale.root }
	scaleIfSet {
		^(scaleOverride.notNil or: { I8TScale.globalIsSet }).if({ this.scale }, { nil });
	}


	setClock {|speed_|
		if( speed_.isKindOf(Number) ) {
			if( speed_>0 && speed_ < 256 ) {
				var newClock = speed_;
				if( baseClock.notNil) {
					newClock = speed_ * baseClock;
				};
				this.collect({|item|

					if( (item.isKindOf(I8TInstrument)) || (item.isKindOf(InstrumentGroup))) {
						item.setClock(speed_);
					};

				});
			}
		}
	}

	clock_ {|speed_|

		if( speed_.isKindOf(Number) ) {
			if( speed_>0 && speed_ < 256 ) {
				baseClock = speed_;
				clock = speed_;
				this.collect({|item|
					if( (item.isKindOf(I8TInstrument)) || (item.isKindOf(InstrumentGroup))) {
						item.setClock(speed_);
					};
				});
			}

		}


	}

	speed {|n|
		// 0 divided by zero below and left members at NaN speed forever
		if( n.isKindOf(Number) and: { n.isNaN.not } and: { n.abs != inf } and: { n <= 0 } ) {
			("speed: expected a number > 0, got " ++ n.cs).warn;
			^this
		};
		if(n.isKindOf(Number) and: { n.isNaN.not } and: { n.abs != inf }) {
			var ratio;
			if( n < (1/32) ) {
				("speed set to min speed value:" ++ (1/32)).warn;
				n = 1/32;
			};
			ratio = n / groupSpeed;
			this.collect({|item|
				if(item.isKindOf(InstrumentGroup)) {
					item.speed(n);
				} {
					if(item.isKindOf(Sequenceable)) {
						if(item.sequencer.notNil) {
							var track = item.sequencer.sequencerTracks[item.name];
							if(track.notNil) {
								track.parameterTracks.do({|pTrack|
									// R31c: from the pending speed, so two changes in one bar compose
									pTrack.speed = pTrack.pendingSpeed * ratio;
								});
							};
						};
					};
				};
			});
			groupSpeed = n;
		};
	}

	speed_ {|n| this.speed(n) }

	seq {|parameter_,value_|
		var failed = false;
		// do, not collect: an error caught inside item.seq that unwound through a
		// collect frame corrupts the caller's stack in sclang 3.13 when the call
		// sits in argument position (as in Dictionary.collect's res.put(k, f.value))
		dictionary.values.do({|item|
			if( (item.isKindOf(I8TInstrument)) || (item.isKindOf(InstrumentGroup))) {
				if( item.seq(parameter_,value_).isKindOf(I8TFailedSeq) ) { failed = true };
			};
		});
		// a member's seq failed: swallow the rest of the chain (see I8TFailedSeq)
		^if( failed, { I8TFailedSeq(this) }, { this })
	}

	rm {|parameter_,value_|
		this.collect({|item|
			if( (item.isKindOf(I8TInstrument)) || (item.isKindOf(InstrumentGroup))) {
				item.rm(parameter_,value_);
			};
		});
	}

	fx_ {|something|
		if( something.isNil ) {
			// Remove only the group-applied FX, leaving individual FX intact
			this.collect({|item|
				if( item.isKindOf(I8TInstrument) ) {
					item.channel.setGroupFxChain(nil);
				};
				if( item.isKindOf(InstrumentGroup) ) {
					item.fx = nil;
				};
			});
			groupFx = nil;
		} {
			// Stack group FX on top of any individual FX
			this.collect({|item|
				if( item.isKindOf(I8TInstrument) ) {
					item.channel.setGroupFxChain(something);
				};
				if( item.isKindOf(InstrumentGroup) ) {
					item.fx = something;
				};
			});
			groupFx = something;
		};
	}

	put {|key,something|

		if( something.isKindOf(I8TNode), {


			if( dictionary.at(key).isNil, {


				dictionary.put(key,something);


				if( graph.notNil ) {
					graph.updateMixerGroup( this );
				};


			}, {

				dictionary.at(key).setContent(something);

				if( childrenStopped[key] == true ) {
					dictionary.at(key).play;
					childrenStopped[key] = false;
				};

			});

			^dictionary.at(key)

		}, {

			if(something.isKindOf(SynthDef)) {
				dictionary.at(key).synthdef = something;
			};

			if(something.isKindOf(Symbol)||something.isKindOf(Symbol)) {
				if( graph.synths[something.asSymbol].notNil ) {
					dictionary.at(key).synthdef=graph.synths[something.asSymbol];
				};
			};

		});

		if( something.isNil ) {
			var item = dictionary.at(key);
			^item
		};

		// if( something.isKindOf(InstrumentGroup) ) {
		//
		//
		// 	something.name = name ++ "_" ++ key;
		// 	something.graph = graph;
		//
		// 	^super.put(key,something);
		//
		// };
	}



	at {|key|

		if(key.isNumber) {

			^super.at(key);

		};

		^dictionary.at(key);

	}


	collect {
		arg function;
		^dictionary.collect({|v,k|function.value(v,k)});
	}

	includes {
		arg value;
		^dictionary.includes(value);
	}

	keysValuesDo {|func|
		if( func.isKindOf(Function), {
			^dictionary.keysValuesDo({|k,v|func.value(k,v)});
		}, {
			"I8TNodeInstrumentGroup: keysValuesDo input should be function".warn;
		});
	}

	keys {
		^dictionary.keys
	}



    doesNotUnderstand {

        arg key ... args;

		var value = args[0];

		var instrument;

		if( key.isSetter, {

			if( key.asGetter.asSymbol == 'fx' ) {

				this.fx_(value);
				^nil;

			};

			instrument = dictionary.at(key.asGetter);

			if( instrument.isKindOf(I8TChannel) ) {
				if(value.isNil, {
					instrument.kill;
					^nil
				}, {
					^instrument.setFxChain(value);
				});
			};

			// R12: i.g.a = "test2" (a is a member): that member switches synth.
			// i.g.a = nil is left as it was (does nothing).
			if( instrument.notNil ) {
				if( value.notNil and: { main.respondsTo(\prSwitchGroupMember) } ) {
					main.prSwitchGroupMember(this, key.asGetter, value);
				};
				^instrument
			};

			// a node is added as a new member, as before
			if( value.isKindOf(I8TNode) ) {
				^this.put(key.asGetter, value);
			};

			// R12: anything else (i.g.cutoff = 500) goes to every member
			this.collect({|item|
				if( item.isKindOf(I8TNode) ) { item.perform(key, value) };
			});
			^this

		}, {

			// R7: i.g.zz (no such member) -> one warning and a do-nothing
			// stand-in, so i.g.zz.seq(...) doesn't throw
			// (once per key per logical time, as i.nope: i.g.zz.seq(...); i.g.zz.amp = 1
			// in one evaluation, or a loop over i.g.zz, warn once)
			^dictionary.at(key) ?? {
				if( this.prMissWarned(key) ) { I8TMissing(key) } {
					I8TMissing.lookup(key, dictionary.keys, "INSTRUMENT: group '%' has no member".format(name))
				}
			};

		});

		^nil

    }




	// true if key was already marked at this logical time; marks it either way (I8TMain:prMissWarned)
	prMissWarned {|key|
		var now = thisThread.seconds, seen;
		missWarned = missWarned ?? { IdentityDictionary.new };
		seen = missWarned[key] == now;
		missWarned[key] = now;
		^seen
	}

	chooseInstrument {|probability=0.5|

		var newGroup=();

		this.collect({|v,k|
			if( 1.0.rand > (1-probability.asFloat) ) {
				newGroup[k]=v
			};
		});

		if((newGroup.keys.size==0) && (probability.asFloat > 0)) {
			var key = this.keys.choose;
			newGroup[key]=this[key]
		};


		graph.addMixerGroup( newGroup, name );

	}





	trigger {|parameter,value|


		if( parameter.notNil && value.notNil, {
			switch(parameter,
				\go, {
					this.go(value.val.asInteger);
				},
				\amp, {
					this.amp_(value.val.asFloat);
				},
				\octave, {
					this.octave_(value.val.asInteger);
				},
				\key, {
					if( value.val != \r ) { this.key_(value.val) };
				},
				\scale, {
					if( value.val != \r ) { this.scale_(value.val) };
				},
				\clock, {
					this.clock_(value.val.asFloat);
				},
				\fx, {
					this.fx_(value.val);
				},
				\fxSet, {
					this.fxSet(value.val.asFloat);
				}, {

					this.collect({|instrument|
						instrument.set(parameter,value.val.asFloat);
					});

				}
			);
		});
	}





	fx {|key|
		var channel;
		var fx;

		channel = graph.mixer.getChannel( name );

		if( channel.isKindOf(IdentityDictionary) ) {

			channel = channel['group'];

			if( key.isNil ) {
				^channel.fx;
			};

			fx = channel.fx.at(key);

			if( fx.isKindOf(Synth) ) {
				^fx
			}

		}
	}


	// fx_ {|fx|

	// 	dictionary.collect({|i| i.fx = fx });

	// }



}
