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
    // It stops on watch = false and free. R10: Cmd-. (which clears AppClock) re-arms
    // it, one routine. I8TMain:kill and free free the manager (and so stop it); a
    // manager whose main left CmdPeriod some other way is freed on its next poll.
    watch_ {|on = false|
        if( on == true ) { this.prStartWatch } { this.prStopWatch };
    }

    // stop the watcher and drop every device's responders (they are permanent,
    // Cmd-. does not free them). Free twice == once.
    free {
        this.prStopWatch;
        devices.do({|dev| dev.free });
        devices = ();
        CmdPeriod.remove(this);
    }

    // R10: Cmd-. is a panic. The responders (permanent MIDIdefs) survive it; a
    // watcher that was on is re-armed (CmdPeriod.run cleared AppClock), exactly one.
    // A manager whose I8TMain was killed is freed here, as Cmd-. freed main's
    // non-permanent responders.
    cmdPeriod {
        var old;
        if( this.prOwnerGone ) { ^this.free };
        if( watcher.notNil ) {
            old = watcher;
            watcher = nil;
            if( old !== thisThread ) { old.stop };
            this.prStartWatch;
        };
    }

    // the I8TMain this manager belongs to, once it is seen in CmdPeriod.objects
    prNoteOwner {
        owner = controllerManager !? { controllerManager.owner };
        if( owner.notNil and: { (CmdPeriod.objects ? #[]).includes(owner) } ) { ownerRegistered = true };
    }

    prOwnerGone {
        ^ownerRegistered and: { (CmdPeriod.objects ? #[]).includes(owner).not }
    }

    prStartWatch {
        var routine;
        if( watcher.notNil ) { ^this };
        this.prNoteOwner;
        lastSignature = this.sourceSignature;
        CmdPeriod.add(this);
        routine = Routine({
            while { watcher === thisThread } {
                watchInterval.wait;
                if( watcher === thisThread ) {
                    if( this.prOwnerGone, {
                        this.free;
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

    // the CmdPeriod hook stays while devices are bound (see cmdPeriod)
    prStopWatch {
        var routine = watcher;
        watcher = nil;
        if( devices.isEmpty ) { CmdPeriod.remove(this) };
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

    // The devices key of a source (device + port). A device's first port gets the
    // device-name slug, as main keyed every device; the same device + port again
    // gets its key back (re-adding replaces it). Another port of a device already
    // bound gets device_port, so it no longer replaces port 1 (and frees its defs).
    prDeviceKey {|endpoint|
        var slug = {|s| s.asString.replace(" ","_").toLower };
        var key = slug.(endpoint.device).asSymbol;
        var same = devices.findKeyForValue(devices.detect({|dev|
            (dev.deviceName == endpoint.device) and: { dev.portName == endpoint.name }
        }));
        if( same.notNil ) { ^same };
        if( devices[key].isNil ) { ^key };
        ^(slug.(endpoint.device) ++ "_" ++ slug.(endpoint.name)).asSymbol
    }

    addDevice{|device,spec|

        var key = this.prDeviceKey(device);

        // R10: re-adding a device (same device + port) replaces it; its old responders go
        devices[key] !? {|old| old.free };
        devices[key] = MIDIDevice(this,device,spec);
        // the hook cmdPeriod needs (permanent responders, killed owner)
        this.prNoteOwner;
        CmdPeriod.add(this);

        ^devices[key]

    }

    removeDevice{|deviceName|
        devices.removeAt( deviceName ) !? {|dev| dev.free };
    }


    set {|key,param1,param2|

        ^controllerManager.set(key,param1,param2);

    }


    // R41/T1: the BPM a MIDI clock out runs at is the owning main's tempo
    // (quarter-note BPM from its own clock: clock.tempo * 60). A manager with no
    // main falls back to the default clock, in the same unit.
    bpm {
        var main = controllerManager !? { controllerManager.owner };
        if( main.respondsTo(\tempo) ) { ^main.tempo };
        ^TempoClock.default.tempo * 60
    }

    // MIDI clock out. Inert: nothing sets mainMIDIOutput, and the Tdef sends no
    // MIDI yet (it only waits).
    setupMIDIOut {

        "MM setupMIDIOut".warn;

        if( mainMIDIOutput.notNil, {


            Tdef(\MidiClock).set(\bpm, this.bpm);

            Tdef(\MidiClock, {
            	var period, tick;


            	inf.do{

                    period = 1/2;//(60/bpm);
                    tick = period/24;

            		tick.wait;
            	}

            });

            Tdef(\MidiClock).play;

        });

    }

}
