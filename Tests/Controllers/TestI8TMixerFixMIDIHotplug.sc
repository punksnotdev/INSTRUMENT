// L13(c): MIDI responders re-bound on device hotplug (explicit rescan + an
// opt-in source watcher). No MIDI hardware headless: MIDIClient.sources /
// destinations are faked (+ MIDIClient below), the OS side of a rescan is
// I8TFakeMIDIClient, and incoming MIDI is MIDIIn.doControlAction, which is
// what the MIDI primitive calls. Named TestI8TMixerFix* so
// Tests/Mixer/runMixerTests.scd runs it (as TestI8TMixerFixControllerRange).
TestI8TMixerFixMIDIHotplug : UnitTest {

	var savedSources, savedDestinations, managers;

	*spec {
		^(name: \hotplugFake, outputs: (knobs: (type: \cc, channel: 0, controllers: [21, 22])))
	}

	setUp {
		savedSources = MIDIClient.sources;
		savedDestinations = MIDIClient.destinations;
		managers = List.new;
	}

	tearDown {
		managers.do {|cm| cm.tryPerform(\free) };
		MIDIClient.i8tFake(savedSources, savedDestinations);
	}

	// a ControllerManager with MIDI on, one fake source bound with the spec
	makeManager {|owner, uid = 9001|
		var cm = ControllerManager(owner), fake = I8TFakeMIDIClient.new;
		managers.add(cm);
		MIDIClient.i8tFake([MIDIEndPoint("HotplugPad", "HotplugPad MIDI 1", uid)], []);
		cm.midi = true;
		// guarded so test_untouched_bindsLikeMain also runs on a main tree
		if( cm.midi.respondsTo(\client_) ) { cm.midi.client = fake };
		cm.midi.addDevices(["HotplugPad"], (hotplugpad: this.class.spec));
		^cm
	}

	knob {|cm| ^cm.midi.devices[\hotplugpad].controllers[\knobs][0] }

	// what a knob turn (cc 21, value 127, channel 0) from source uid sends to t's \cutoff
	turn {|t, uid| var n = t.got.size; MIDIIn.doControlAction(uid, 0, 21, 127); ^t.got.copyToEnd(n) }

	ccDefs { ^MIDIdef.all.keys.select {|k| k.asString.beginsWith("midi_9001_") } }

	test_replugNewUid_rebindsAndMappedCcReachesTarget {
		var cm = this.makeManager, t = I8TMixerTestTarget.new, rebound;
		cm.map(this.knob(cm), t, \cutoff, [0, 1]);
		this.assertEquals(this.turn(t, 9001).size, 1, "bound: cc from uid 9001 reaches the target");
		// unplug, replug: same device + port, new uid
		MIDIClient.i8tFake([MIDIEndPoint("HotplugPad", "HotplugPad MIDI 1", 7777)], []);
		this.assertEquals(this.turn(t, 7777).size, 0, "before rescan: the new uid is not bound (as main)");
		rebound = cm.midiRescan;
		this.assertEquals(rebound, [\hotplugpad], "rescan re-binds the device by name/port");
		this.assertEquals(cm.midi.client.reconnects, 1, "rescan reconnects the sources once");
		this.assertEquals(this.turn(t, 7777), List[[\cutoff, 1.0]], "after rescan: mapped cc reaches the target again");
		this.assertEquals(this.turn(t, 9001).size, 0, "after rescan: the dead uid is no longer bound");
		this.assertEquals(cm.midi.devices[\hotplugpad].id, 7777, "device id follows the new uid");
	}

	test_rescanTwice_equalsOnce {
		var cm = this.makeManager, t = I8TMixerTestTarget.new, keys1, srcs1;
		cm.map(this.knob(cm), t, \cutoff, [0, 1]);
		MIDIClient.i8tFake([MIDIEndPoint("HotplugPad", "HotplugPad MIDI 1", 7777)], []);
		cm.midiRescan;
		keys1 = this.ccDefs.asArray.sort;
		srcs1 = keys1.collect {|k| MIDIdef.all[k].srcID };
		cm.midiRescan;
		this.assertEquals(this.ccDefs.asArray.sort, keys1, "second rescan adds no MIDIdef");
		this.assertEquals(keys1.collect {|k| MIDIdef.all[k].srcID }, srcs1, "same sources after the second rescan");
		this.assertEquals(this.turn(t, 7777).size, 1, "one cc -> exactly one set (no duplicate responders)");
		this.assertEquals(cm.controlTargetMap[this.knob(cm).name].size, 1, "mapping not duplicated");
	}

	test_watcher_offByDefault {
		var cm = this.makeManager, cmdObjects = (CmdPeriod.objects ? #[]).size;
		this.assert(cm.midiWatch == false, "watcher is off after i.midi = true");
		MIDIClient.i8tFake([MIDIEndPoint("HotplugPad", "HotplugPad MIDI 1", 7777)], []);
		0.3.wait;
		this.assertEquals(cm.midi.client.lists, 0, "no polling");
		this.assertEquals(cm.midi.rescanCount, 0, "no rescan without the watcher");
		this.assertEquals((CmdPeriod.objects ? #[]).size, cmdObjects, "nothing registered with CmdPeriod");
	}

	test_watcher_sourceChange_oneRescan_stopsOnFree {
		var cm = this.makeManager, t = I8TMixerTestTarget.new, polls;
		cm.map(this.knob(cm), t, \cutoff, [0, 1]);
		cm.midiWatch_(true, 0.05);
		this.assert(cm.midiWatch, "watcher on");
		0.3.wait;
		this.assertEquals(cm.midi.rescanCount, 0, "unchanged source list: no rescan");
		this.assert(cm.midi.client.lists > 0, "it polls");
		MIDIClient.i8tFake([MIDIEndPoint("HotplugPad", "HotplugPad MIDI 1", 7777)], []);
		0.4.wait;
		this.assertEquals(cm.midi.rescanCount, 1, "one source change -> exactly one rescan");
		this.assertEquals(this.turn(t, 7777).size, 1, "watcher's rescan re-bound the cc");
		cm.free;
		this.assert(cm.midiWatch.not, "free stops the watcher");
		this.assert((CmdPeriod.objects ? #[]).includes(cm.midi).not, "free leaves no CmdPeriod hook");
		polls = cm.midi.client.lists;
		0.3.wait;
		this.assertEquals(cm.midi.client.lists, polls, "no polling after free");
	}

	test_watcher_stopsOnKill {
		var main = I8TMain(I8TMixerTestEnv.fake, true), cm = main.controllerManager, polls;
		MIDIClient.i8tFake([MIDIEndPoint("HotplugPad", "HotplugPad MIDI 1", 9001)], []);
		main.midi = true;
		managers.add(cm);
		cm.midi.client = I8TFakeMIDIClient.new;
		cm.midiWatch_(true, 0.05);
		0.2.wait;
		this.assert(cm.midiWatch, "watcher on");
		main.kill;
		0.3.wait;
		this.assert(cm.midiWatch.not, "I8TMain:kill stops the watcher");
		this.assert((CmdPeriod.objects ? #[]).includes(cm.midi).not, "kill leaves no CmdPeriod hook");
		polls = cm.midi.client.lists;
		0.3.wait;
		this.assertEquals(cm.midi.client.lists, polls, "no polling after kill");
	}

	test_watcher_cmdPeriodStopsWithoutLeak {
		var cm = this.makeManager;
		cm.midiWatch_(true, 0.05);
		this.assert((CmdPeriod.objects ? #[]).includes(cm.midi), "watching registers one CmdPeriod hook");
		// what CmdPeriod.run does: clear AppClock, then call every object's doOnCmdPeriod
		cm.midi.doOnCmdPeriod;
		this.assert(cm.midiWatch.not, "Cmd-. stops the watcher (ASSUMED: re-enable by hand)");
		this.assert((CmdPeriod.objects ? #[]).includes(cm.midi).not, "and removes its hook");
		cm.midiWatch_(true, 0.05);
		cm.midiWatch_(true, 0.05);
		this.assertEquals((CmdPeriod.objects ? #[]).count {|o| o === cm.midi }, 1, "watch on twice = once");
	}

	test_midiOnAgain_freesOldWatcher {
		var cm = this.makeManager, old = cm.midi;
		cm.midiWatch_(true, 0.05);
		cm.midi = true;
		this.assert(old.watching.not, "replacing the MIDI manager stops the old watcher");
	}

	// Feature untouched: a session that never rescans binds exactly what main's
	// code binds (keys, sources, numbers, channels) and schedules / registers nothing.
	// Written to pass on main too (new API only behind respondsTo): run on a main
	// tree, it shows main binds the same.
	test_untouched_bindsLikeMain {
		var nonDefs = { (CmdPeriod.objects ? #[]).reject {|o| o.isKindOf(MIDIFunc) }.size };
		var cmdObjects = nonDefs.value, cm = this.makeManager, t = I8TMixerTestTarget.new;
		var defs = this.ccDefs.asArray.sort;
		this.assertEquals(defs, [\midi_9001_cc_21_0_21_cc, \midi_9001_cc_22_0_22_cc], "MIDIdef keys as main names them");
		this.assertEquals(defs.collect {|k| var d = MIDIdef.all[k]; [d.srcID, d.msgNum, d.chan, d.msgType] },
			[[9001, 21, 0, \control], [9001, 22, 0, \control]], "bound to the uid it was added with");
		cm.map(this.knob(cm), t, \cutoff, [0, 1]);
		this.assertEquals(this.turn(t, 9001), List[[\cutoff, 1.0]], "cc reaches the target");
		if( cm.midi.respondsTo(\rescanCount) ) {
			this.assertEquals(cm.midi.rescanCount, 0, "no rescan");
			this.assertEquals(cm.midi.client.reconnects + cm.midi.client.lists, 0, "OS MIDI side never called");
			this.assert(cm.midiWatch.not, "no watcher");
		};
		this.assertEquals(nonDefs.value, cmdObjects, "CmdPeriod gets nothing but MIDIdefs (as main)");
		this.assert(defs.every {|k| (CmdPeriod.objects ? #[]).includes(MIDIdef.all[k]) }, "the MIDIdefs are not permanent (Cmd-. frees them, as main)");
	}
}

// The OS side of a rescan, counted. Changing the source list is done with
// MIDIClient.i8tFake (a replug), so list / reconnect have nothing else to do.
I8TFakeMIDIClient {
	var <lists = 0, <reconnects = 0;
	list { lists = lists + 1 }
	reconnect { reconnects = reconnects + 1 }
}

+ MIDIClient {
	*i8tFake {|src, dst| sources = src; destinations = dst }
}
