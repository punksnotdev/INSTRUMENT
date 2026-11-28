MIDIManager {

    var <devices;

    var >controllerManager;

    var mainMIDIOutput;

    // L13(c) hotplug (ASSUMED API, SYSTEM's design text may amend it).
    // client: what rescan / the watcher call to refresh the OS source list
    // (I8TMIDIClient; tests put a fake here). Nothing calls it unless rescan
    // or the watcher is used, so a session that uses neither behaves as before.
    var <>client;
    var <rescanCount = 0;
    var watcher, <>watchInterval = 2, lastSignature, owner, ownerRegistered = false;

    *new {|controllerManager_|
        ^super.new.init(controllerManager_);
    }

    init {|controllerManager_|
        controllerManager = controllerManager_;
        devices = ();
        client = I8TMIDIClient;
    }

    // ------------------------------------------------------------ L13(c) hotplug

    // [device, port, uid] of every source MIDIClient lists now
    sourceSignature {
        ^(MIDIClient.sources ? #[]).collect({|s| [s.device, s.name, s.uid] })
    }

    // the listed source with this device name and port name (first one if repeated)
    findSource {|deviceName, portName|
        ^(MIDIClient.sources ? #[]).detect({|s| (s.device == deviceName) and: { s.name == portName } })
    }

    // Re-list and reconnect the OS sources, then re-bind every EXISTING device's
    // responders to the source with the same device name and port (its uid may
    // have changed on replug). Devices not listed now keep their old binding;
    // new sources are not added. Responders keep their keys and names, so the
    // controller mappings (keyed by controller name) still apply. Idempotent:
    // a MIDIdef redefined under its key replaces itself.
    // Returns the keys of the devices re-bound.
    rescan {
        var rebound = List.new;
        client.reconnect;
        rescanCount = rescanCount + 1;
        lastSignature = this.sourceSignature;
        devices.keysValuesDo({|key, dev|
            var src = this.findSource(dev.deviceName, dev.portName);
            if( src.notNil ) {
                dev.rebind(src);
                rebound.add(key);
            };
        });
        ^rebound.asArray
    }

    watching { ^watcher.notNil }

    // Off by default. On: an AppClock routine (not the music clock) re-lists the
    // sources every watchInterval seconds and rescans once when the list changed.
    // It stops on watch = false, free, Cmd-. and when the owning I8TMain is killed
    // (I8TMain:kill takes it out of CmdPeriod).
    watch_ {|on = false|
        if( on == true ) { this.prStartWatch } { this.prStopWatch };
    }

    free { this.prStopWatch }

    // Cmd-. (CmdPeriod.run clears AppClock first): drop the routine, leave no hook
    cmdPeriod { this.prStopWatch }

    prOwnerGone {
        ^ownerRegistered and: { (CmdPeriod.objects ? #[]).includes(owner).not }
    }

    prStartWatch {
        var routine;
        if( watcher.notNil ) { ^this };
        owner = controllerManager !? { controllerManager.owner };
        ownerRegistered = owner.notNil and: { (CmdPeriod.objects ? #[]).includes(owner) };
        lastSignature = this.sourceSignature;
        CmdPeriod.add(this);
        routine = Routine({
            while { watcher === thisThread } {
                watchInterval.wait;
                if( watcher === thisThread ) {
                    if( this.prOwnerGone, {
                        this.prStopWatch;
                    }, {
                        client.list;
                        if( this.sourceSignature != lastSignature ) { this.rescan };
                    });
                };
            };
        });
        watcher = routine;
        routine.play(AppClock);
    }

    prStopWatch {
        var routine = watcher;
        watcher = nil;
        CmdPeriod.remove(this);
        if( routine.notNil and: { routine !== thisThread } ) { routine.stop };
    }

    addDevices{|midiDevicesNames,specs|
        // find device inside midi sources list

        MIDIClient.sources.collect({|device|
            var midiDevice;
            midiDevicesNames.collect({|midiDeviceName|
                // only use controller's first MIDI out
                var key = device.device.replace(" ","_").toLower();

                key = key.asSymbol;

                if( devices[key].isNil ) {
                    
                    if( device.name == midiDeviceName, {
                        midiDevice = device;
                    }, {
                        if( device.device == midiDeviceName, {
                            midiDevice = device;
                        });
                    });
                    if( midiDevice.notNil, {
                        if( specs.notNil, {

                            this.addDevice( midiDevice, specs[ midiDeviceName.asString.toLower.replace(" ","_").asSymbol ] );
                        }, {
                            this.addDevice( midiDevice );
                        });

                    });

                };
            });
        });

        ^devices

    }

    addDevice{|device,spec|

        var key = device.device.replace(" ","_").toLower();

        key = key.asSymbol;

        devices[key] = MIDIDevice(this,device,spec);

        ^devices[key]

    }

    removeDevice{|deviceName|
        devices.removeAt( deviceName );
    }


    set {|key,param1,param2|

        ^controllerManager.set(key,param1,param2);

    }


    setupMIDIOut {

        "MM setupMIDIOut".warn;

        if( mainMIDIOutput.notNil, {


            Tdef(\MidiClock).set(\bpm, TempoClock.default.tempo*120);

            Tdef(\MidiClock, {
            	var period, tick;


            	inf.do{

                    period = 1/2;//(60/(TempoClock.default.tempo*120));
                    tick = period/24;

            		tick.wait;
            	}

            });

            Tdef(\MidiClock).play;

        });

    }

}
