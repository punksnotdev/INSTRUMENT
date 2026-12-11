TestI8TSequencer : I8TUnitTest
{


	tearDown {

	}


	test_isSequencer {
		this.assert(main.sequencer.isKindOf(Sequencer));
	}

	test_afterInit_hasCorrectTimeSignature {

		var seq = main.sequencer;

		this.assert(
			(seq.timeSignature.beats == 4) &&
			(seq.timeSignature.tick == (1/4))
		)

	}

	test_afterPlay_hasBarRoutine {
		main.sequencer.play;
		this.assert(main.sequencer.barRoutine.isKindOf(Routine));
		main.sequencer.stop;
	}

	test_afterPlay_hasBeatRoutine {
		main.sequencer.play;
		this.assert(main.sequencer.beatRoutine.isKindOf(Routine));
		main.sequencer.stop;
	}

	test_afterStop_barRoutineIsNil {
		main.sequencer.play;
		main.sequencer.stop;
		this.assert(main.sequencer.barRoutine.isNil);
	}

	test_afterStop_beatRoutineIsNil {
		main.sequencer.play;
		main.sequencer.stop;
		this.assert(main.sequencer.beatRoutine.isNil);
	}

	// seq-core E2, FA-6 (plan PLAN-i8t-sequencer-core-2026-11-21 §5.2 E2, R42): on a real main (fake
	// server), the global key track's step applies to the notes of its own beat. The degree track is
	// seq'd first; before E2 each track was its own routine, run in insertion order, so the notes heard
	// the key one step late: 53 48 50 52 (plan, measured P1b). Own main, 4 beats per 0.25 s.
	test_FA6_globalKeyStep_appliesToTheNotesOfItsBeat {
		var m = I8THeadless.makeMain, notes;
		I8TScale.resetGlobal;
		m.clock.tempo = 16;
		m.fa6 = "test";
		I8THeadless.netAddr.clearLog;
		m.fa6.degree("0 0 0 0");
		m.seq(\key, "C D E F");
		(0.25 * 2.9).wait;
		notes = List.new;
		I8THeadless.netAddr.log.do {|e|
			var msgs = if(e[0] == \bundle, { e[1].drop(1) }, { [e[1]] });
			msgs.do {|msg|
				var i;
				if(msg.isArray and: { [9, "/s_new", '/s_new'].includes(msg[0]) }) {
					i = msg.detectIndex {|x| (x == \note) or: { x == "note" } };
					if(i.notNil) { notes.add(msg[i + 1]) };
				};
			};
		};
		this.assertEquals(notes.keep(8).asArray, [48, 50, 52, 53, 48, 50, 52, 53], "/s_new notes of the first two bars");
		I8THeadless.disposeMain(m);
		I8TScale.resetGlobal;
	}

	// seq-core E7 (SYSTEM-06 §1.3): the names of the named clear snapshots, sorted; [] before any.
	// On a real main (fake server); clear(name, true) snapshots right away.
	test_E7_storageNames_namesTheClearSnapshots {
		var m = I8THeadless.makeMain;
		this.assertEquals(m.sequencer.storageNames, [], "a fresh main has no snapshot");
		m.clear(\verse, true);
		m.clear(\chorus, true);
		this.assertEquals(m.sequencer.storageNames, [\chorus, \verse], "two named clears, sorted");
		m.clear(nil, true);
		this.assertEquals(m.sequencer.storageNames, [\chorus, \verse], "an unnamed clear is not a named snapshot");
		I8THeadless.disposeMain(m);
	}

}
