// L13(d) item F2: I8TMain:kill and I8TMain:free(nil) free the controller manager, so a
// dead main's (permanent, L13(c)) MIDIdefs go at once, not on the next Cmd-. or watcher
// poll. Fake MIDI as in Tests/Controllers/TestI8TMixerFixMIDIHotplug.sc (MIDIClient.i8tFake,
// I8TFakeMIDIClient, MIDIIn.doControlAction); no Cmd-. and no watcher here.
// Two mains on DISTINCT sources (uids 9201 / 9202). ASSUMED / not fixed: defs are keyed by
// source uid, so two mains bound to one device share responders, and killing one frees
// the other's; pre-existing, not covered here.
TestI8TMixerFixMainFreesControllers : UnitTest {

	var savedSources, savedDestinations, mains;

	*spec {|name|
		^(name: name, outputs: (knobs: (type: \cc, channel: 0, controllers: [21, 22])))
	}

	setUp {
		savedSources = MIDIClient.sources;
		savedDestinations = MIDIClient.destinations;
		mains = List.new;
		MIDIClient.i8tFake([
			MIDIEndPoint("KillPadA", "KillPadA MIDI 1", 9201),
			MIDIEndPoint("KillPadB", "KillPadB MIDI 1", 9202)
		], []);
	}

	tearDown {
		mains.do {|m| m.kill; m.controllerManager.free };
		MIDIClient.i8tFake(savedSources, savedDestinations);
	}

	// a non-singleton main with MIDI on and one fake device bound
	makeMain {|devName, midiOn = true|
		var m = I8TMain(I8TMixerTestEnv.fake, true), key = devName.toLower.asSymbol;
		mains.add(m);
		if( midiOn ) {
			m.midi = true;
			m.controllerManager.midi.client = I8TFakeMIDIClient.new;
			m.controllerManager.midi.addDevices([devName], ().put(key, this.class.spec(key)));
		};
		^m
	}

	knob {|m, key| ^m.controllerManager.midi.devices[key].controllers[\knobs][0] }

	defsOf {|uid| ^MIDIdef.all.keys.select {|k| k.asString.beginsWith("midi_" ++ uid ++ "_") }.asArray.sort }

	funcsOf {|uid|
		^AbstractResponderFunc.allFuncProxies.values.inject(0) {|n, l|
			n + l.count {|f| f.respondsTo(\srcID) and: { f.srcID == uid } }
		}
	}

	hooks {|m| ^(CmdPeriod.objects ? #[]).count {|o| o === m.controllerManager.midi } }

	turn {|t, uid| var n = t.got.size; MIDIIn.doControlAction(uid, 0, 21, 127); ^t.got.copyToEnd(n) }

	// a dead main: no def, no func, no hook of its source; the live main b as before
	checkGone {|label, a, b, bDefs, t|
		this.assertEquals(this.defsOf(9201), [], "%: no MIDIdef of the dead main".format(label));
		this.assertEquals(this.funcsOf(9201), 0, "%: no responder func of the dead main".format(label));
		this.assertEquals(this.hooks(a), 0, "%: no CmdPeriod hook of its MIDI manager".format(label));
		this.assertEquals(this.defsOf(9202), bDefs, "%: the live main's MIDIdefs untouched".format(label));
		this.assertEquals(this.funcsOf(9202), 2, "%: the live main's responder funcs untouched".format(label));
		this.assertEquals(this.turn(t, 9202), List[[\cutoff, 1.0]], "%: the live main's cc still reaches its target, once".format(label));
	}

	runCase {|label, deathFunc|
		var a = this.makeMain("KillPadA"), b = this.makeMain("KillPadB"), t = I8TMixerTestTarget.new, bDefs;
		b.controllerManager.map(this.knob(b, \killpadb), t, \cutoff, [0, 1]);
		bDefs = this.defsOf(9202);
		this.assertEquals(this.defsOf(9201).size, 2, "%: main a bound two MIDIdefs".format(label));
		this.assertEquals(bDefs.size, 2, "%: main b bound two MIDIdefs".format(label));
		deathFunc.(a);
		this.checkGone(label, a, b, bDefs, t);
		deathFunc.(a);
		this.checkGone(label ++ " twice", a, b, bDefs, t);
	}

	test_kill_freesItsMIDIdefsAtOnce_twiceIsOnce_otherMainUntouched {
		this.runCase("kill", {|m| m.kill });
	}

	test_freeNil_freesItsMIDIdefsAtOnce_twiceIsOnce_otherMainUntouched {
		this.runCase("free(nil)", {|m| m.free(nil) });
	}

	// feature untouched: a main that never turned MIDI on is killed / freed as on main,
	// no MIDI manager made, MIDIdefs and CmdPeriod hooks of others unchanged
	test_untouched_noMidi_killAndFreeLikeMain {
		var defs0 = MIDIdef.all.keys.asArray.sort, a = this.makeMain("KillPadA", false);
		a.free(nil);
		a.kill;
		a.kill;
		this.assert(a.controllerManager.midi.isNil, "no MIDI manager was made");
		this.assertEquals(MIDIdef.all.keys.asArray.sort, defs0, "MIDIdefs unchanged");
	}
}
