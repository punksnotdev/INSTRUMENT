MIDIDevice {

    var device;

    var <controllers;
    var <controllerTargets;
    var <out; // shorthand for 'controllerTargets'

    var <deviceInput;
    var <>name;
    var <id;
    var <slug;
    var >midi;
    var <protocol;
    var <spec;
    // L13(c): the source's device name and port at bind time (rescan matches on these)
    var <deviceName;
    var <portName;

    *new {|midiManager,device, spec|
        ^super.new.init(midiManager,device, spec);
    }

    init {|midiManager,device_, spec_|

        midi = midiManager;

        protocol = "midi";

        device = device_;

        name = device.device;

        id = device.uid;

        deviceName = device.device;
        portName = device.name;

        slug = name.replace(" ","_").toLower.asSymbol;

		controllers = ();
		controllerTargets = ();

        out = controllerTargets;

        if( spec_.notNil, {

            var port;

            spec = I8TControllerSpec.new(spec_);

            this.setupControllers();

        });

        this.setupMIDIOut();


	}



    sendNote {|key,value|
        this.send(\note,key,value);
    }

    sendControl {|key,value|
        this.send(\cc,key,value);
    }

    send {|target,type,key,value|

        var inputControllers = spec.inputs[target.name].controllers;
        var targetKey = inputControllers[key];

        if( targetKey.notNil && value.notNil ) {

            var targetValue = (value*127).floor.asInteger;

            switch( type,
                \note, {
                    deviceInput.noteOn(0,targetKey,targetValue)
                },
                \cc, {
                    if( spec.outputMap.notNil ) {
                        if( spec.outputMap[type][key].notNil) {
                            // deviceInput.control(0,spec.outputMap.cc[key],value.min(127))
                        };
                    };
                },
            );

        }
    }

	set {|source, param1, param2|

        ^midi.set(source,param1,param2);

	}


    setupMIDIOut {

        var thisDevice = MIDIClient.destinations.detect({|d|
            d.device == device.device
        });

        if( thisDevice.notNil ) {
            deviceInput = MIDIOut.newByName( thisDevice.device, thisDevice.name );
        };

    }


    // every MIDIController this device owns (controllers and controllerTargets,
    // one level of groups deep, as setupControllers builds them)
    prMIDIControllers {
        var list = List.new;
        [controllers, controllerTargets].do({|dict|
            dict.do({|item|
                if( item.isKindOf(MIDIController), {
                    list.add(item);
                }, {
                    if( item.isKindOf(Dictionary) ) {
                        item.do({|c| if( c.isKindOf(MIDIController) ) { list.add(c) } });
                    };
                });
            });
        });
        ^list
    }

    // R10: the responders are permanent, so they go only here
    free {
        this.prMIDIControllers.do(_.free);
    }

    // L13(c): bind every existing responder to `endpoint` (same device / port,
    // possibly a new uid). Controllers keep their names, so mappings still apply.
    rebind {|endpoint|
        device = endpoint;
        id = endpoint.uid;
        this.prMIDIControllers.do(_.rebind(id));
        this.setupMIDIOut();
    }

    setupControllers {

        spec.outputs.keysValuesDo({|groupKey,group|
            switch(group.type,
                \note, {
                    controllers[groupKey]=(
                        MIDIController.new(
                            this,
                            id,
                            group.type,
                            nil,
                            group.channel
                        )
                    );
                },
                \cc, {
                    if( group.controllers.notNil) {
                        if( controllers[groupKey].isNil) {
                            controllers[groupKey] = ();
                        };

                        group.controllers.collect({|v,k|
                            controllers[groupKey][k] = MIDIController.new(
                                this,
                                id,
                                group.type,
                                v,
                                group.channel
                            );
                        });

                    };
                }
            );
        });


        spec.inputs.keysValuesDo({|groupKey,group|
            switch(group.type,
                \note, {
                    controllerTargets[groupKey]=(
                        MIDIControllerTarget.new(
                            this,
                            groupKey,
                            id,
                            group.type,
                            nil,
                            group.channel
                        )
                    );

                    controllerTargets[groupKey].addCallback(\midiDevice,{
                        arg ...args;
                        this.send(args[0],args[1],args[2],args[3]);
                    });
                },
                \cc, {
                    if( group.controllers.notNil, {
                        if( controllerTargets[groupKey].isNil) {
                            controllerTargets[groupKey] = ();
                        };

                        group.controllers.collect({|v,k|
                            controllerTargets[groupKey][k] = MIDIControllerTarget.new(
                                this,
                                groupKey,
                                id,
                                group.type,
                                v,
                                group.channel
                            );
                        });

                    }, {

                        controllerTargets[groupKey] = MIDIController.new(
                            this,
                            id,
                            groupKey,
                            group.type,
                            nil,
                            group.channel
                        );

                    });
                }
            );
        });

    }



    doesNotUnderstand {

        arg selector ... args;

		var value = args[0];


        if (selector.isSetter==false) {
            ^controllers[selector]
		};


    }


}
