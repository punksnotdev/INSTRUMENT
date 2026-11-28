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

	// R10: Cmd-. without clearing AppClock (doOnCmdPeriod alone) still leaves one watcher
	test_watcher_cmdPeriodHook_rearmsWithoutLeak {
		var cm = this.makeManager, polls;
		cm.midiWatch_(true, 0.1);
		this.assertEquals(this.hooks(cm), 1, "one CmdPeriod hook");
		cm.midi.doOnCmdPeriod;
		cm.midi.doOnCmdPeriod;
		this.assert(cm.midiWatch, "Cmd-. keeps the watcher on (R10)");
		this.assertEquals(this.hooks(cm), 1, "still one hook");
		cm.midiWatch_(true, 0.1);
		this.assertEquals(this.hooks(cm), 1, "watch on twice = once");
		polls = cm.midi.client.lists;
		1.0.wait;
		this.assert((cm.midi.client.lists - polls).inclusivelyBetween(1, 13),
			"one routine polls (~10 in 1 s at 0.1 s; doubled would be ~20): %".format(cm.midi.client.lists - polls));
	}

	// ---------------------------------------------------------------- R10: Cmd-.

	// how many times this manager is registered with CmdPeriod
	hooks {|cm| ^(CmdPeriod.objects ? #[]).count {|o| o === cm.midi } }

	// every responder func alive (MIDIdef.all and AbstractResponderFunc's registry)
	liveFuncs { ^AbstractResponderFunc.allFuncProxies.values.inject(0) {|n, l| n + l.size } }

	// A real CmdPeriod.run (it clears SystemClock and AppClock and calls every hook),
	// with two guards. freeServers off: it must never message a server (57110).
	// ASSUMED: only the MIDI hooks (and `alsoKeep`, e.g. the test's own I8TMain) are
	// kept for the run, so the I8TMains and mixer hooks other tests of this process
	// left registered are not panicked by it.
	realCmdPeriod {|...alsoKeep|
		var saved = (CmdPeriod.objects ? #[]).copy, freeServers = CmdPeriod.freeServers, keep, others;
		keep = saved.select {|o| o.isKindOf(AbstractResponderFunc) or: { o.isKindOf(MIDIManager) } or: { alsoKeep.includes(o) } };
		others = saved.reject {|o| keep.includes(o) };
		CmdPeriod.objects = List.newFrom(keep);
		CmdPeriod.freeServers = false;
		CmdPeriod.run;
		CmdPeriod.freeServers = freeServers;
		// a List again (List ++ may answer an Array, whose add does not grow in place)
		CmdPeriod.objects = List.newFrom(CmdPeriod.objects.asArray ++ others.asArray);
	}

	test_cmdPeriod_respondersSurvive_noDuplicates {
		var cm = this.makeManager, t = I8TMixerTestTarget.new, keys = this.ccDefs.asArray.sort, funcs;
		cm.map(this.knob(cm), t, \cutoff, [0, 1]);
		funcs = this.liveFuncs;
		this.realCmdPeriod;
		this.assertEquals(this.turn(t, 9001), List[[\cutoff, 1.0]], "after Cmd-.: the mapped cc still reaches the target, once");
		this.assertEquals(this.ccDefs.asArray.sort, keys, "same MIDIdefs after Cmd-.");
		this.assert(keys.every {|k| MIDIdef.all[k].permanent and: { (CmdPeriod.objects ? #[]).includes(MIDIdef.all[k]).not } },
			"the MIDIdefs are permanent (not CmdPeriod's to free)");
		this.realCmdPeriod;
		this.assertEquals(this.turn(t, 9001).size, 1, "double Cmd-.: one cc -> one set");
		this.assertEquals(this.ccDefs.asArray.sort, keys, "double Cmd-.: no MIDIdef added");
		this.assertEquals(this.liveFuncs, funcs, "double Cmd-.: no responder func added");
		this.assertEquals(this.hooks(cm), 1, "the manager's one CmdPeriod hook stays");
	}

	test_cmdPeriodThenRescan_rebindsWithoutStrays {
		var cm = this.makeManager, t = I8TMixerTestTarget.new, funcs;
		cm.map(this.knob(cm), t, \cutoff, [0, 1]);
		funcs = this.liveFuncs;
		this.realCmdPeriod;
		MIDIClient.i8tFake([MIDIEndPoint("HotplugPad", "HotplugPad MIDI 1", 7777)], []);
		cm.midiRescan;
		this.assertEquals(this.turn(t, 7777), List[[\cutoff, 1.0]], "Cmd-. then rescan: cc from the new uid reaches the target once");
		this.assertEquals(this.ccDefs.size, 2, "two cc MIDIdefs, as before");
		this.assertEquals(this.liveFuncs, funcs, "rescan adds no responder func");
		this.assert(this.ccDefs.every {|k| MIDIdef.all[k].permanent }, "re-bound defs stay permanent");
	}

	test_free_leavesNoDefs {
		var defs0 = MIDIdef.all.size, funcs0 = this.liveFuncs, cm = this.makeManager, t = I8TMixerTestTarget.new;
		cm.map(this.knob(cm), t, \cutoff, [0, 1]);
		this.assertEquals(MIDIdef.all.size - defs0, 2, "two MIDIdefs bound");
		cm.free;
		this.assertEquals(MIDIdef.all.size, defs0, "free: no MIDIdef left");
		this.assertEquals(this.liveFuncs, funcs0, "free: no responder func left");
		this.assertEquals(this.hooks(cm), 0, "free: no CmdPeriod hook");
		this.assertEquals(this.turn(t, 9001).size, 0, "free: the cc reaches nothing");
		cm.free;
		this.assertEquals(MIDIdef.all.size, defs0, "free twice == once");
	}

	test_midiOnAgain_freesOldDefs {
		var defs0 = MIDIdef.all.size, cm = this.makeManager;
		cm.midi = true;
		this.assertEquals(MIDIdef.all.size, defs0, "replacing the MIDI manager frees the old one's MIDIdefs");
	}

	// I8TMain:kill frees the controller manager itself (04ab625; pinned in
	// TestI8TMixerFixMainFreesControllers). This pins that a Cmd-. after the kill
	// leaves nothing behind either.
	test_kill_thenCmdPeriod_leavesNoDefs {
		var defs0 = MIDIdef.all.size, funcs0 = this.liveFuncs, main = I8TMain(I8TMixerTestEnv.fake, true), cm = main.controllerManager;
		MIDIClient.i8tFake([MIDIEndPoint("HotplugPad", "HotplugPad MIDI 1", 9001)], []);
		main.midi = true;
		managers.add(cm);
		cm.midi.client = I8TFakeMIDIClient.new;
		cm.midi.addDevices(["HotplugPad"], (hotplugpad: this.class.spec));
		this.assertEquals(MIDIdef.all.size - defs0, 2, "two MIDIdefs bound");
		this.realCmdPeriod(main);
		this.assertEquals(MIDIdef.all.size - defs0, 2, "a live main's Cmd-. keeps them");
		this.assert(cm.midi.devices[\hotplugpad].notNil, "and its device");
		main.kill;
		this.realCmdPeriod;
		this.assertEquals(MIDIdef.all.size, defs0, "killed main, then Cmd-.: no MIDIdef left");
		this.assertEquals(this.liveFuncs, funcs0, "no responder func left");
		this.assertEquals(this.hooks(cm), 0, "no CmdPeriod hook left");
	}

	test_kill_watcherOn_freesDefs {
		var defs0 = MIDIdef.all.size, main = I8TMain(I8TMixerTestEnv.fake, true), cm = main.controllerManager;
		MIDIClient.i8tFake([MIDIEndPoint("HotplugPad", "HotplugPad MIDI 1", 9001)], []);
		main.midi = true;
		managers.add(cm);
		cm.midi.client = I8TFakeMIDIClient.new;
		cm.midi.addDevices(["HotplugPad"], (hotplugpad: this.class.spec));
		cm.midiWatch_(true, 0.05);
		main.kill;
		0.4.wait;
		this.assertEquals(MIDIdef.all.size, defs0, "killed main + watcher: no MIDIdef left");
		this.assert(cm.midiWatch.not, "and stops");
	}

	test_watcher_survivesRealCmdPeriod_exactlyOne {
		var cm = this.makeManager, t = I8TMixerTestTarget.new, polls;
		cm.map(this.knob(cm), t, \cutoff, [0, 1]);
		cm.midiWatch_(true, 0.1);
		this.realCmdPeriod;
		this.realCmdPeriod;
		this.assert(cm.midiWatch, "Cmd-. (twice) keeps the watcher on");
		this.assertEquals(this.hooks(cm), 1, "one CmdPeriod hook");
		polls = cm.midi.client.lists;
		1.0.wait;
		this.assert((cm.midi.client.lists - polls).inclusivelyBetween(1, 13),
			"still polling after Cmd-., one routine (~10 in 1 s; two would be ~20): %".format(cm.midi.client.lists - polls));
		MIDIClient.i8tFake([MIDIEndPoint("HotplugPad", "HotplugPad MIDI 1", 7777)], []);
		0.5.wait;
		this.assertEquals(cm.midi.rescanCount, 1, "a replug after Cmd-. -> exactly one rescan");
		this.assertEquals(this.turn(t, 7777).size, 1, "and the cc reaches the target once");
	}

	// ------------------------------------- two ports of one device (cmdp LOW1)

	*port {|n, uid| ^MIDIEndPoint("HotplugPad", "HotplugPad MIDI " ++ n, uid) }

	// the MIDIdefs bound to source uid
	defsFor {|uid| ^MIDIdef.all.keys.select {|k| k.asString.beginsWith("midi_" ++ uid ++ "_") }.size }

	// a ControllerManager with MIDI on and both ports of HotplugPad added directly
	// (addDevice; addDevices binds only a device's first port, as main)
	makeTwoPorts {|owner|
		var cm = ControllerManager(owner);
		managers.add(cm);
		MIDIClient.i8tFake([this.class.port(1, 9001), this.class.port(2, 9002)], []);
		cm.midi = true;
		cm.midi.client = I8TFakeMIDIClient.new;
		MIDIClient.sources.do {|src| cm.midi.addDevice(src, this.class.spec) };
		^cm
	}

	knobOf {|cm, key| ^cm.midi.devices[key].controllers[\knobs][0] }

	// two targets, port 1's knob mapped to t1, port 2's to t2
	mapTwo {|cm, t1, t2|
		cm.map(this.knobOf(cm, \hotplugpad), t1, \cutoff, [0, 1]);
		cm.map(this.knobOf(cm, \hotplugpad_hotplugpad_midi_2), t2, \cutoff, [0, 1]);
	}

	test_twoPorts_bothLive_eachFiresOnce {
		var cm = this.makeTwoPorts, t1 = I8TMixerTestTarget.new, t2 = I8TMixerTestTarget.new;
		this.assertEquals(cm.midi.devices.keys.asArray.sort, [\hotplugpad, \hotplugpad_hotplugpad_midi_2],
			"port 1 keeps the device key, port 2 gets device_port");
		this.assertEquals([this.defsFor(9001), this.defsFor(9002)], [2, 2], "both ports' MIDIdefs live");
		this.mapTwo(cm, t1, t2);
		this.assertEquals([this.turn(t1, 9001).size, t2.got.size], [1, 0], "port 1's cc reaches port 1's target only, once");
		this.assertEquals([this.turn(t2, 9002).size, t1.got.size], [1, 1], "port 2's cc reaches port 2's target only, once");
	}

	test_twoPorts_reAddSamePort_replaces {
		var cm = this.makeTwoPorts, t1 = I8TMixerTestTarget.new, defs = MIDIdef.all.size, funcs = this.liveFuncs;
		cm.midi.addDevice(MIDIClient.sources[0], this.class.spec);
		cm.midi.addDevice(MIDIClient.sources[1], this.class.spec);
		this.assertEquals(cm.midi.devices.size, 2, "re-adding either port replaces it: still two devices");
		this.assertEquals([MIDIdef.all.size, this.liveFuncs], [defs, funcs], "no MIDIdef or responder func added");
		cm.map(this.knobOf(cm, \hotplugpad), t1, \cutoff, [0, 1]);
		this.assertEquals(this.turn(t1, 9001).size, 1, "one cc -> one set");
	}

	test_twoPorts_cmdPeriodAndRescan_rebindEachPort {
		var cm = this.makeTwoPorts, t1 = I8TMixerTestTarget.new, t2 = I8TMixerTestTarget.new, funcs, rebound;
		this.mapTwo(cm, t1, t2);
		funcs = this.liveFuncs;
		this.realCmdPeriod;
		this.realCmdPeriod;
		this.assertEquals([this.turn(t1, 9001).size, this.turn(t2, 9002).size], [1, 1], "after Cmd-. x2: each port fires once");
		this.assertEquals(this.liveFuncs, funcs, "Cmd-.: no responder func added");
		// replug both ports: new uids, listed in the other order
		MIDIClient.i8tFake([this.class.port(2, 7778), this.class.port(1, 7777)], []);
		rebound = cm.midiRescan;
		cm.midiRescan;
		this.assertEquals(rebound.asArray.sort, [\hotplugpad, \hotplugpad_hotplugpad_midi_2], "rescan re-binds both ports");
		this.assertEquals([cm.midi.devices[\hotplugpad].id, cm.midi.devices[\hotplugpad_hotplugpad_midi_2].id], [7777, 7778],
			"each by its own port name");
		this.assertEquals([this.turn(t1, 7777).size, this.turn(t2, 7778).size], [1, 1], "each port's new uid fires once");
		this.assertEquals([t1.got.size, t2.got.size], [2, 2], "and only its own target");
		this.assertEquals([this.turn(t1, 9001).size, this.turn(t2, 9002).size], [0, 0], "the dead uids are unbound");
		this.assertEquals(this.liveFuncs, funcs, "rescan x2: no responder func added");
	}

	test_twoPorts_free_leavesNoDefs {
		var defs0 = MIDIdef.all.size, funcs0 = this.liveFuncs, cm = this.makeTwoPorts;
		this.assertEquals(MIDIdef.all.size - defs0, 4, "four MIDIdefs bound");
		cm.midi.removeDevice(\hotplugpad_hotplugpad_midi_2);
		this.assertEquals([this.defsFor(9001), this.defsFor(9002)], [2, 0], "removing port 2 leaves port 1");
		cm.free;
		cm.free;
		this.assertEquals([MIDIdef.all.size, this.liveFuncs, this.hooks(cm)], [defs0, funcs0, 0], "free (x2): nothing left");
	}

	test_twoPorts_kill_leavesNoDefs {
		var defs0 = MIDIdef.all.size, funcs0 = this.liveFuncs, main = I8TMain(I8TMixerTestEnv.fake, true), cm;
		MIDIClient.i8tFake([this.class.port(1, 9001), this.class.port(2, 9002)], []);
		main.midi = true;
		cm = main.controllerManager;
		managers.add(cm);
		cm.midi.client = I8TFakeMIDIClient.new;
		MIDIClient.sources.do {|src| cm.midi.addDevice(src, this.class.spec) };
		this.assertEquals(MIDIdef.all.size - defs0, 4, "four MIDIdefs bound");
		main.kill;
		this.realCmdPeriod;
		this.assertEquals([MIDIdef.all.size, this.liveFuncs, this.hooks(cm)], [defs0, funcs0, 0], "kill, then Cmd-.: nothing left");
	}

	// untouched: one device, one port binds under the device-name key, as main
	// (also passes on main)
	test_untouched_onePort_keyLikeMain {
		var cm = this.makeManager;
		this.assertEquals(cm.midi.devices.keys.asArray, [\hotplugpad], "one port: the device-name key");
		cm.midi.addDevice(MIDIClient.sources[0], this.class.spec);
		this.assertEquals(cm.midi.devices.keys.asArray, [\hotplugpad], "re-added: the same key");
	}

	test_midiOnAgain_freesOldWatcher {
		var cm = this.makeManager, old = cm.midi;
		cm.midiWatch_(true, 0.05);
		cm.midi = true;
		this.assert(old.watching.not, "replacing the MIDI manager stops the old watcher");
	}

	// Feature untouched (watcher off, no rescan, no Cmd-.): binds exactly what main's
	// code binds (keys, sources, numbers, channels) and schedules / polls nothing.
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
		// main registers only its MIDIdefs; R10 makes them permanent and registers the
		// manager instead (its Cmd-. hook), nothing else
		this.assertEquals((CmdPeriod.objects ? #[]).reject {|o| o.isKindOf(MIDIFunc) or: { o === cm.midi } }.size, cmdObjects,
			"CmdPeriod gets nothing but the MIDIdefs or this manager");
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
