// The MIDI manager's clock BPM (what MIDI clock out runs at) is its own main's tempo
// in quarter-note BPM (R41/T1: i.tempo == clock.tempo * 60), not TempoClock.default's
// tempo * 120. Named TestI8TMixerFix* so Tests/Mixer/runMixerTests.scd runs it.
TestI8TMixerFixMIDIClockBPM : UnitTest {

	var savedSources, savedDestinations, savedDefault, mains;

	setUp {
		savedSources = MIDIClient.sources;
		savedDestinations = MIDIClient.destinations;
		savedDefault = TempoClock.default.tempo;
		mains = List.new;
		MIDIClient.i8tFake([], []);
	}

	tearDown {
		mains.do {|m| m.kill; m.controllerManager.free };
		TempoClock.default.tempo = savedDefault;
		MIDIClient.i8tFake(savedSources, savedDestinations);
	}

	makeMain {|bpm|
		var m = I8TMain(I8TMixerTestEnv.fake, true);
		mains.add(m);
		m.tempo = bpm;
		m.midi = true;
		^m
	}

	test_bpm_isEachMainsTempo {
		var a, b;
		TempoClock.default.tempo = 3; // 180 in the new unit, 360 in the old one
		a = this.makeMain(90);
		b = this.makeMain(140);
		this.assertEquals(a.controllerManager.midi.bpm, 90, "main a: its own tempo, quarter-note BPM");
		this.assertEquals(b.controllerManager.midi.bpm, 140, "main b: its own tempo");
		a.tempo = 100;
		this.assertEquals(a.controllerManager.midi.bpm, 100, "follows a tempo change");
		this.assertEquals(b.controllerManager.midi.bpm, 140, "the other main's is unchanged");
	}

	test_bpm_noMain_defaultClockInBPM {
		var cm = ControllerManager(nil);
		TempoClock.default.tempo = 1.5;
		cm.midi = true;
		this.assertEquals(cm.midi.bpm, 90, "no main: the default clock, tempo * 60");
		cm.free;
	}

	// untouched: MIDI on, no MIDI clock out (nothing sets one): no MidiClock Tdef plays
	// (passes on main too)
	test_untouched_midiOn_noMidiClockPlays {
		var playing = { Tdef.all[\MidiClock] !? { Tdef(\MidiClock).isPlaying } ? false };
		var before = playing.value;
		this.makeMain(120);
		0.2.wait;
		this.assertEquals(playing.value, before, "no MidiClock Tdef started by i.midi = true");
	}
}
