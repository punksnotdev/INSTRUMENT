ControllerManager {



	var controllers;
	var instruments;
	var controllerNames;
	var <>targets;

	var <controlTargetMap;

	var < midi;

	var instrument;

	*new {|instrument_|
		^super.new.init(instrument_);
	}

	init {|instrument_|

		instrument = instrument_;

		controllers = IdentityDictionary.new;
		controllerNames = IdentityDictionary.new;
		instruments = IdentityDictionary.new;
		targets = List.new;

		controlTargetMap = IdentityDictionary.new;




	}


	// the I8TMain this manager belongs to (nil in standalone tests)
	owner { ^instrument }

	// L13(c) hotplug (ASSUMED API: i.controllerManager.midiRescan / .midiWatch).
	// nil while MIDI was never started (i.midi = true / i.startMidi).
	midiRescan { ^midi !? { midi.rescan } }

	midiWatch { ^midi.notNil and: { midi.watching } }

	// off by default; interval in seconds (ASSUMED default 2), polled on AppClock
	midiWatch_ {|on = false, interval|
		if( midi.notNil ) {
			if( interval.notNil ) { midi.watchInterval = interval };
			midi.watch = on;
		};
	}

	free { midi !? { midi.free } }

	set {|source, param1, param2 |

		var min, max;
		var outRange, minOutVal;
		var normalizedValue;
		var outValue;


		var controllerList;
		var inputValue;
		var outputValue;
		var inputMap;


		controllerList = controlTargetMap[source.name];

	 	outputValue = param1;


		// if( source.target.isKindOf(MIDIDevice) ) {
		// 	var spec = source.target.spec;
		// 	if( spec.isKindOf(I8TControllerSpec) ) {
		// 		var mapTarget;
		// 		switch(source.type,
		// 			\note, {
		// 				mapTarget = spec.getInput(\note,param1);
		// 				source.target.send(\note,mapTarget,param2);
		// 			},
		// 			\cc, {
		// 				mapTarget = spec.getInput(\cc,param1);
		// 			}
		// 		);
		//
		// 		source.target.send(source.type,mapTarget,param2);
		//
		// 	};
		// };



		if( ( controllerList.isKindOf(Collection) && (controllerList.size > 0) ), {

			controllerList.collect({|controller|


				var target = controller.target;
				var name = controller.name;
				var parameter = controller.parameter;
				var range = controller.range;
				var protocol = controller.protocol;
				var type = controller.controller.type;

				switch( type,
					\cc, {

						var value = outputValue / 127;

						if( range.notNil, {

							// value is cc / 127 (0..1); inverted ranges map high to low
							outValue = value.linlin(0, 1, range[0], range[1]);

						}, {

							outValue = value;

						});

						target.set(
							parameter,
							outValue
						);

					},

					\note, {

						target.set(\note,(val: param1, amplitude: param2/127));

					}

				);


			});

		}, {

			["ControllerManager:", "no controller set", source, param1, param2].postln;

		});
	}


	map {|controller,target,parameter,range|

		var mapping = (
			controller: controller,
			target: target,
			parameter: parameter,
			range: range,
			name: controller.name,
			protocol: controller.protocol,
		);


		// var newKey = target.name ++ '-' ++ target.parameter;

		if( controlTargetMap[controller.name].isKindOf(List) == false, {

			controlTargetMap[controller.name] = List.new;

		}, {

			// drop any existing target + parameter mapping
			controlTargetMap[controller.name].removeAllSuchThat({| item |
				item.target == target && item.parameter == parameter
			});

		});


		controlTargetMap[controller.name].add( mapping );

		^mapping

	}


	unmap {|controller,target,parameter|


		if( controlTargetMap[controller.name].isKindOf(List) == true, {

			// target nil removes every mapping of this controller
			controlTargetMap[controller.name].removeAllSuchThat({| item |
				target.isNil or: { item.target == target && item.parameter == parameter }
			});


		});

		^true


	}



	addTarget {|target|

		targets.add( target );

	}


	addInstrument {|instrument, key|

		var ctlName;


		// if( instruments[key].notNil, {
		// 	this.removeInstrument( instruments[key] );
		// });
		if( instrument.isKindOf(I8TNode), {

			instruments[key] = instrument;

			if(controllerNames[ key ].notNil, {

				ctlName = controllerNames[ key ];

				controllers[ctlName].target.target = instrument;

			});

		}, {
			// TODO: "I8TControllerManager: To Do: Implement Groups"
			"I8TControllerManager: To Do: Implement Groups"
		});

	}


	removeInstrument {|instrument|

		var ctlName;
		var index = instrument.name;

		if( index > - 1 ) {

			instruments.removeAt( index );

			if( controllerNames[ index ].notNil, {

				ctlName = controllerNames[ index ];

				controllers[ctlName].target.target = nil;

			});

		}


	}



	midi_ {|on=false|

		if( on, {

			var srcNames = List.new;

			// L13(c): a replaced manager's watcher (if any) must not keep polling
			midi !? { midi.free };

			midi = MIDIManager(this);

			Tdef(\initMidi, { 1.do{

			// MIDIClient.init(verbose:false);

			// 3.wait;

			MIDIClient.sources.collect({|src,i|
				srcNames.add( src.device.asSymbol );
			});


			midi.setupMIDIOut();

			// if( instrument.gui.notNil, {
			//
			// 	var callback = {|id|
			// 		midi.addDevice( midi, MIDIClient.sources[id] );
			// 	};
			//
			// 	instrument.gui.setMIDIDevices(
			// 		srcNames.asArray, callback
			// 	);
			//
			// });

		 	}}).play;

		}, {});

		^midi
	}


}
