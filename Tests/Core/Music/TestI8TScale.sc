// Tests for the scale/key module (I8TScale, roman numerals, degrees, lazy chords, key inheritance,
// the shared pitch resolver in Proxy/SynthPlayer, the global key track and the I8THarmony fallback).
// Pure language: no server is booted or contacted. Synth/proxy output is captured by spies.
// Run headless: QT_QPA_PLATFORM=offscreen sclang Tests/Core/Music/runScaleTests.scd
TestI8TScale : UnitTest {

	classvar clock; // shared, never stopped

	var fakeMain, sequencer, wasPosting;

	setUp {
		I8TScale.resetGlobal;
		wasPosting = I8THarmony.post;
		I8THarmony.post = false;
	}

	tearDown {
		I8TScale.resetGlobal;
		I8THarmony.post = wasPosting;
		fakeMain = nil;
	}

	// ------------------------------------------------------------ helpers

	makeMain {
		fakeMain = (
			clock: clock ?? { clock = TempoClock.new(2) },
			server: (latency: 0.05, makeBundle: {|self, latency, func| func.value })
		);
		sequencer = Sequencer.new(fakeMain);
		fakeMain[\sequencer] = sequencer;
	}

	makeInstrument {|name|
		var inst = I8TInstrument.new;
		inst.name = name;
		if( sequencer.notNil ) { inst.setupSequencer(sequencer) };
		^inst;
	}

	// I8TInstrument:parseNote as it was before the scale module (copied from c2d1a21), for the compatibility guard.
	// One intended change: 'Fb' and 'F#' were missing there and played C (W13, test_W13_FsharpFflatAreNotes).
	oldParseNote {|raw|
		var noteStrings = ['A','B','C','D','E','F','G'];
		var notes = ('Cb': -1, 'C': 0, 'C#': 1, 'Db': 1, 'D': 2, 'D#': 3, 'Eb': 3, 'E': 4, 'E#':5, 'Fb': 4, 'F': 5,
			'F#': 6, 'Gb': 6, 'G': 7, 'G#': 8, 'Ab': 8, 'A': 9, 'A#': 10, 'Bb': 10, 'B': 11, 'B#': 12);
		var noteNumber = 4, noteName = "", note;
		if( raw.isKindOf(String) || raw.isKindOf(Symbol), {
			var str = raw.asString;
			if( (str.size > 0) && (noteStrings.includes(str[0].asString.toUpper.asSymbol) == true), {
				str.do({|c|
					if(c.isDecDigit, { noteNumber = c.asString.asInteger }, {
						if( noteName.size == 0, { noteName = noteName ++ c.asString.toUpper }, { noteName = noteName ++ c.asString });
					});
				});
				note = notes[noteName.asSymbol];
				if( note.notNil, { note = (note + ((noteNumber-4)*12)).asInteger }, { note = 0 });
			}, { note = raw.asFloat.min(128) });
		}, { note = raw.asFloat.min(128) });
		^note;
	}

	synthNotes {|spy| ^spy.log.collect {|args| args[args.indexOf(\note) + 1] } }

	// ------------------------------------------------------------ parsing

	test_parse_keyAndScaleNames {
		var cases = [
			['Dm', 2, [0, 2, 3, 5, 7, 8, 10]],
			['D', 2, [0, 2, 4, 5, 7, 9, 11]],
			['F#m', 6, [0, 2, 3, 5, 7, 8, 10]],
			['Bb', 10, [0, 2, 4, 5, 7, 9, 11]],
			['Ebmaj', 3, [0, 2, 4, 5, 7, 9, 11]],
			['D dorian', 2, [0, 2, 3, 5, 7, 9, 10]],
			['D_dorian', 2, [0, 2, 3, 5, 7, 9, 10]],
			[\d_dorian, 2, [0, 2, 3, 5, 7, 9, 10]],
			["A minor", 9, [0, 2, 3, 5, 7, 8, 10]],
			['E phrygian', 4, [0, 1, 3, 5, 7, 8, 10]],
			['G mixolydian', 7, [0, 2, 4, 5, 7, 9, 10]],
			['Cb', 11, [0, 2, 4, 5, 7, 9, 11]]
		];
		cases.do {|c|
			var s = I8TScale(c[0]);
			this.assertEquals(s.root, c[1], "% root".format(c[0]));
			this.assertEquals(s.degrees, c[2], "% steps".format(c[0]));
		};
	}

	test_parse_modeOnlyScaleObjectsArraysNumbers {
		this.assertEquals(I8TScale.parse(\dorian)[\root], nil, "a mode name has no root");
		this.assertEquals(I8TScale.parse(\dorian)[\degrees], [0, 2, 3, 5, 7, 9, 10], "mode steps");
		this.assertEquals(I8TScale(Scale.phrygian).degrees, [0, 1, 3, 5, 7, 8, 10], "SC Scale object");
		this.assertEquals(I8TScale(Scale.phrygian).modeName, \phrygian, "SC Scale name");
		this.assertEquals(I8TScale([0, 2, 3, 7, 8]).degrees, [0, 2, 3, 7, 8], "custom array");
		this.assertEquals(I8TScale([0, 2, 3, 7, 8]).modeName, \custom, "custom name");
		this.assertEquals(I8TScale.parse(7), (root: 7), "a number is a root");
		this.assertEquals(I8TScale.parse('xyz'), nil, "garbage -> nil");
		this.assertEquals(I8TScale.parse('H dorian'), nil, "bad root -> nil");
		this.assertEquals(I8TScale(\minorPentatonic).size, 5, "SC library names");
		this.assertEquals(I8TScale('D dorian').name, "D dorian", "name");
	}

	// ------------------------------------------------------------ degrees

	test_degrees_wrapNegativeAccidentalsFractions {
		var c = I8TScale('C'), d = I8TScale('D'), p = I8TScale('A minorPentatonic');
		this.assertEquals((0..7).collect {|i| c.degreeToSemi(i) }, [0, 2, 4, 5, 7, 9, 11, 12], "C major 0..7");
		this.assertEquals([-1, -7, -8, 14].collect {|i| c.degreeToSemi(i) }, [-1, -12, -13, 24], "negative / two octaves");
		this.assertEquals(d.degreeToPitch(0), 2, "pitch includes root");
		this.assertEquals(d.degreeToPitch(2), 6, "D major 3rd = F#");
		this.assertEquals(d.degreeToPitch(2, -1), 5, "accidental");
		this.assertEquals(c.degreeToSemi(2.5), 4.5, "fractional degrees interpolate");
		this.assertEquals((0..5).collect {|i| p.degreeToSemi(i) }, [0, 3, 5, 7, 10, 12], "pentatonic wraps after 5");
		this.assertEquals(c.semiToDegree(7), 4, "semiToDegree");
		this.assertEquals(c.semiToDegree(-1), -1, "semiToDegree below");
		this.assertEquals(c.semiToDegree(6), nil, "not in scale");
		this.assertEquals(d.pitchClasses, Set[2, 4, 6, 7, 9, 11, 1], "pitch classes");
		this.assert(d.includes(13) and: { d.includes(0).not }, "includes");
	}

	test_parseDegree_suffixAccidentals {
		this.assertEquals(I8TScale.parseDegree("2b"), [2, -1]);
		this.assertEquals(I8TScale.parseDegree("3#"), [3, 1]);
		this.assertEquals(I8TScale.parseDegree("2bb"), [2, -2]);
		this.assertEquals(I8TScale.parseDegree("-1"), [-1, 0]);
		this.assertEquals(I8TScale.parseDegree("2.5"), [2.5, 0]);
		this.assertEquals(I8TScale.parseDegree("x"), nil);
		this.assertEquals(I8TScale.transposeDegreeToken("2b", 2), "4b", "transpose keeps accidentals");
		this.assertEquals(I8TScale.transposeDegreeToken("0,2,4#", 1), "1,3,5#", "transpose a degree chord");
		this.assertEquals(I8TScale.transposeDegreeToken(\r, 1), \r, "rests untouched");
	}

	test_modeSelector_frozenSemitonesOrScale {
		this.assertEquals(I8TScale.current.dorian([0, 1, 3]), [0, 2, 5], "i.scale.dorian([0,1,3])");
		I8TScale.setGlobal('D');
		this.assertEquals(I8TScale.current.dorian([0, 1, 3]), [0, 2, 5], "semitones above the root (.note adds the key)");
		this.assertEquals(I8TScale.current.dorian, I8TScale('D dorian'), "no arg: a scale with that mode, root kept");
		this.assertEquals(I8TScale.phrygian.degrees, [0, 1, 3, 5, 7, 8, 10], "class side");
	}

	// ------------------------------------------------------------ global key

	test_global_setKeyScaleReset {
		this.assert(I8TScale.globalIsSet.not, "unset by default");
		this.assertEquals(I8TScale.global, I8TScale('C'), "default C major");
		I8TScale.setGlobal('D');
		this.assertEquals(I8TScale.global, I8TScale('D major'), "bare D = D major");
		I8TScale.setGlobal(\dorian);
		this.assertEquals(I8TScale.global, I8TScale('D dorian'), "scale changes the mode, keeps the root");
		I8TScale.setGlobal('Dm');
		this.assertEquals(I8TScale.global.degrees, [0, 2, 3, 5, 7, 8, 10], "Dm = aeolian");
		I8TScale.setGlobal(5);
		this.assertEquals(I8TScale.global, I8TScale('F minor'), "a number changes the root only");
		this.assert(I8TScale.globalIsSet, "set");
		I8TScale.setGlobal(nil);
		this.assert(I8TScale.globalIsSet.not and: { I8TScale.global == I8TScale('C') }, "nil resets");
	}

	test_main_scaleKeyMethodsAndReservedNames {
		var i = TestI8TScaleMain.raw;
		i.key = 'Dm';
		this.assertEquals(i.key, I8TScale('Dm'), "i.key = 'Dm'");
		i.scale = \dorian;
		this.assertEquals(i.scale, I8TScale('D dorian'), "i.scale = \\dorian");
		this.assert(i.scale.live, "i.scale is live");
		this.assertEquals(i.scale.dorian([0, 1, 3]), [0, 2, 5], "i.scale.dorian([0,1,3])");
		this.assertEquals(i.put(\scale, 123), nil, "can't name an instrument 'scale'");
		this.assertEquals(i.put(\key, 123), nil, "can't name an instrument 'key'");
		i.key = nil;
		this.assert(I8TScale.globalIsSet.not, "i.key = nil unsets");
	}

	// ------------------------------------------------------------ resolver

	test_pitchesFor_noteNumbersMoveNamesStay {
		var d = I8TScale('D');
		this.assertEquals(I8TScale.pitchesFor("0", \note, d), [2], "numbers get the root");
		this.assertEquals(I8TScale.pitchesFor(5, \note, d), [7], "numbers get the root");
		this.assertEquals(I8TScale.pitchesFor("2.25", \note, d), [4.25], "microtones");
		this.assertEquals(I8TScale.pitchesFor("Eb", \note, d), [3], "note names are absolute");
		this.assertEquals(I8TScale.pitchesFor("C3", \note, d), [-12], "note names with octave");
		this.assertEquals(I8TScale.pitchesFor("C,Eb,G", \note, d), [0, 3, 7], "name chords");
		this.assertEquals(I8TScale.pitchesFor("0,4,7", \note, d), [2, 6, 9], "number chords");
		this.assertEquals(I8TScale.pitchesFor([0, 4, 7], \note, d), [2, 6, 9], "arrays");
		this.assertEquals(I8TScale.pitchesFor(\r, \note, d), nil, "rest");
		this.assertEquals(I8TScale.pitchesFor(nil, \note, d), nil, "nil");
	}

	test_pitchesFor_degrees {
		var d = I8TScale('D');
		this.assertEquals(I8TScale.pitchesFor("0", \degree, d), [2]);
		this.assertEquals(I8TScale.pitchesFor("2", \degree, d), [6]);
		this.assertEquals(I8TScale.pitchesFor("2b", \degree, d), [5]);
		this.assertEquals(I8TScale.pitchesFor("3#", \degree, d), [8]);
		this.assertEquals(I8TScale.pitchesFor("-1", \degree, d), [1]);
		this.assertEquals(I8TScale.pitchesFor("7", \degree, d), [14]);
		this.assertEquals(I8TScale.pitchesFor(4, \degree, d), [9]);
		this.assertEquals(I8TScale.pitchesFor("0,2,4", \degree, d), [2, 6, 9], "degree chord");
		this.assertEquals(I8TScale.pitchesFor([0, 2, 4], \degree, d), [2, 6, 9], "degree array chord");
		this.assertEquals(I8TScale.pitchesFor("Eb", \degree, d), [3], "names stay absolute in degree patterns");
	}

	// ------------------------------------------------------------ backward compatibility

	test_backwardCompatibility_noKeyMeansIdenticalPitches {
		var inst = this.makeInstrument(\compat), values, ok = true;
		values = ["0", "2", "3", "5", "7", "12", "-5", "2.25", "3.75", 0, 7, 11.5, "C", "D", "Eb", "F#", "C3", "D4", "Eb5",
			"F6", "Bb2", "Db3", "b", "bb3", "e", "G#", "Cb", "B#"];
		[3, 4, 5, 6].do {|oct|
			inst.octave = oct;
			values.do {|v|
				var expected = (oct * 12) + this.oldParseNote(v);
				var got = inst.midiNotesFor(v, \note);
				if( got != [expected] ) { ok = false; "compat: % oct % -> % (expected %)".format(v, oct, got, expected).postln };
			};
		};
		this.assert(ok, "no key set: .note numbers, names and octaves give exactly the old pitches");
		inst.octave = 4;
		this.assertEquals(inst.midiNotesFor("C,Eb,G,Bb", \note), [48, 51, 55, 58], "comma chords");
		this.assertEquals(inst.midiNotesFor(I8TPattern([C(0, \m)]).pattern[0][\val], \note), 48 + C(0, \m).chord, "C(0,\\m) chords");
		this.assertEquals(inst.midiNotesFor([C(7, \M, 1)].collect(_.chord)[0], \note), 48 + C(7, \M, 1).chord, "C inversions");
		this.assertEquals(inst.parseNote(I8THarmonyLiveNote.new((noteAt: {|self, v, s| 5 }), 0, 0)), 5.0,
			"parseNote keeps the raw.asFloat fallback");
	}

	test_backwardCompatibility_synthPlayerNoKey {
		var spy = TestI8TScaleSynthSpy.spy;
		spy.trigger(\note, (val: "0", amplitude: 0.5, duration: 1));
		spy.trigger(\note, (val: "Eb", amplitude: 0.5, duration: 1));
		spy.trigger(\note, (val: "C3", amplitude: 0.5, duration: 1));
		spy.trigger(\note, (val: [0, 4, 7], amplitude: 0.5, duration: 1));
		spy.trigger(\note, (val: \r, amplitude: 0.5, duration: 1));
		this.assertEquals(this.synthNotes(spy), [48, 51, 36, 48, 52, 55], "SynthPlayer notes unchanged without a key");
	}

	// ------------------------------------------------------------ instruments and groups

	test_instrument_inheritOverrideReset {
		var a = this.makeInstrument(\a);
		I8TScale.setGlobal('Dm');
		this.assertEquals(a.scale, I8TScale('Dm'), "inherits the global key");
		a.scale = \phrygian;
		this.assertEquals(a.scale, I8TScale('D phrygian'), "own mode over the global root");
		I8TScale.setGlobal('E');
		this.assertEquals(a.scale, I8TScale('E phrygian'), "a mode-only override follows the global root");
		a.key = 'G';
		this.assertEquals(a.scale, I8TScale('G major'), "own key");
		I8TScale.setGlobal('A');
		this.assertEquals(a.scale, I8TScale('G major'), "own key ignores the global key");
		a.scale = nil;
		this.assertEquals(a.scale, I8TScale('A major'), "nil -> inherit again");
		this.assertEquals(a.keyRoot, 9, "keyRoot");
	}

	test_instrument_keyMovesNoteNumbersOnly {
		var a = this.makeInstrument(\a);
		a.octave = 4;
		a.key = 'D';
		this.assertEquals(a.midiNotesFor("0", \note), [50], "numbers move with the key");
		this.assertEquals(a.midiNotesFor("Eb", \note), [51], "names don't");
		this.assertEquals(a.midiNotesFor("2", \degree), [54], "degree 2 in D major = F#");
		a.scale = \dorian;
		this.assertEquals(a.midiNotesFor("2", \degree), [53], "degree 2 in D dorian = F");
	}

	test_group_pushesToMembers {
		var g = InstrumentGroup.new, a = this.makeInstrument(\ga), b = this.makeInstrument(\gb);
		g.dictionary.put(\a, a); g.dictionary.put(\b, b);
		g.key = 'F';
		this.assertEquals([a.scale, b.scale, g.scale], I8TScale('F') ! 3, "group key pushed");
		g.scale = \lydian;
		this.assertEquals(a.scale, I8TScale('F lydian'), "group mode pushed");
		b.key = 'Bb';
		this.assertEquals(b.scale, I8TScale('Bb major'), "member override after the group");
		g.scale = nil;
		I8TScale.setGlobal('E');
		this.assertEquals([a.scale, b.scale], I8TScale('E') ! 2, "group nil -> members inherit again");
	}

	// ------------------------------------------------------------ roman numerals and chords

	test_roman_supportedForms {
		var c = I8TScale('C'), am = I8TScale('A minor');
		var cases = [
			["I", [0, 4, 7]], ["ii", [2, 5, 9]], ["iii", [4, 7, 11]], ["IV", [5, 9, 12]], ["V", [7, 11, 14]],
			["vi", [9, 12, 16]], ["viio", [11, 14, 17]], ["V7", [7, 11, 14, 17]], ["ii7", [2, 5, 9, 12]],
			["Imaj7", [0, 4, 7, 11]], ["IVM7", [5, 9, 12, 16]], ["viiø7", [11, 14, 17, 21]], ["viim7b5", [11, 14, 17, 21]],
			["viio7", [11, 14, 17, 20]], ["bVII", [10, 14, 17]], ["bIII", [3, 7, 10]], ["bVI", [8, 12, 15]], ["#ivo", [6, 9, 12]],
			["I+", [0, 4, 8]], ["Vsus4", [7, 12, 14]], ["V7sus4", [7, 12, 14, 17]], ["V9", [7, 11, 14, 17, 21]],
			["V7/V", [14, 18, 21, 24]], ["V/vi", [16, 20, 23]], ["viio7/V", [18, 21, 24, 27]], ["IV/V", [12, 16, 19]],
			["I^1", [4, 7, 12]], ["V7^3", [17, 19, 23, 26]]
		];
		cases.do {|x| this.assertEquals(c.roman(x[0]), x[1], "C: %".format(x[0])) };
		this.assertEquals(am.roman("i"), [9, 12, 16], "A minor i");
		this.assertEquals(am.roman("III"), [12, 16, 19], "A minor III = C");
		this.assertEquals(am.roman("V7"), [16, 20, 23, 26], "A minor V7 = E7 (case gives the third)");
		this.assertEquals(am.roman("VII"), [19, 23, 26], "A minor VII = G");
		["X", "IIII", "Vi", "V13", "C", "b3", "3"].do {|bad| this.assertEquals(c.roman(bad), nil, "not roman: %".format(bad)) };
	}

	// R28 (Rodrigo, 2026-11-20): "7" after a roman numeral follows chord symbols, not the scale.
	// IV7 in C is F7 (F A C Eb, dominant), not the diatonic Fmaj7; maj7/M7 asks for the major 7th.
	test_roman_R28_sevenIsChordSymbol {
		var c = I8TScale('C'), a = this.makeInstrument(\r28);
		a.octave = 0;
		this.assertEquals(c.roman("IV7"), [5, 9, 12, 15], "IV7 in C = F7 (dominant), not Fmaj7");
		this.assertEquals(c.roman("I7"), [0, 4, 7, 10], "I7 in C = C7, not Cmaj7");
		this.assertEquals(c.roman("IVmaj7"), [5, 9, 12, 16], "IVmaj7 in C = Fmaj7");
		this.assertEquals(c.roman("iii7"), [4, 7, 11, 14], "lower case 7 = minor 7th");
		this.assertEquals(C(\IV7).resolve, [5, 9, 12, 15], "C(\\IV7) = F7");
		this.assertEquals(a.midiNotesFor("IV7", \chord), [5, 9, 12, 15], "\"IV7\" in .chord = F7");
		I8TScale.setGlobal('G');
		this.assertEquals(a.midiNotesFor("IV7", \chord), [12, 16, 19, 22], "IV7 in G = C7 (the key moves, the rule stays)");
	}

	// W13 (spec V1, measured on every ref 2026-11-21): F# and Fb were missing from the note
	// table and played C. Every other letter already had its sharp and flat.
	test_W13_FsharpFflatAreNotes {
		var a = this.makeInstrument(\w13);
		a.octave = 0;
		[["F#", 6], ["Fb", 4], ["f#", 6], ["fb", 4], ["F#3", -6], ["Fb5", 16], ["Gb", 6], ["E", 4]].do {|row|
			this.assertEquals(I8TScale.parseNote(row[0]), row[1], "parseNote(%) = %".format(row[0], row[1]));
		};
		this.assertEquals(a.midiNotesFor("F#", \note), [6], "\"F#\" in .note plays F#, not C");
		this.assertEquals(a.midiNotesFor("D,F#,A", \note), [2, 6, 9], "F# inside a comma chord");
	}

	// oct lane (2026-11-21): the octave after a note name is a signed integer of any length.
	// Before: "c-1" and "f-1" played C (the '-' broke the name lookup) and "C10" was octave 0
	// (each digit replaced the octave). c3, c4 and c5 keep their values.
	test_octave_negativeAndMultiDigit {
		[["c3", -12], ["c4", 0], ["c5", 12], ["C", 0], ["c-1", -60], ["f-1", -55], ["fb-1", -56], ["f#-1", -54],
			["Bb-1", -50], ["C10", 72], ["g10", 79], ["C0", -48], ["c-2", -72], ["Eb12", 99]].do {|row|
			this.assertEquals(I8TScale.parseNote(row[0]), row[1], "parseNote(%) = %".format(row[0], row[1]));
		};
		this.assertEquals(I8TScale.parseNote('f-1'), -55, "a Symbol parses the same");
		this.assertEquals(I8TInstrument.new.parseNote("C10"), 72, "I8TInstrument:parseNote is the same rule");
	}

	// every name in every octave from -1 to 10 (C-1 .. B#10), and the ends the players accept:
	// MIDI 0..127 (I8TSynthPlayer:playMidiNote, I8TProxy:playPitches). At the default octave 4
	// C0 is MIDI 0 and G10 is MIDI 127; B-1 (-1) and G#10 (128) are just outside and are not played.
	test_octave_sweepAndPlayableEnds {
		var names = ('Cb': -1, 'C': 0, 'C#': 1, 'Db': 1, 'D': 2, 'D#': 3, 'Eb': 3, 'E': 4, 'E#': 5, 'Fb': 4, 'F': 5,
			'F#': 6, 'Gb': 6, 'G': 7, 'G#': 8, 'Ab': 8, 'A': 9, 'A#': 10, 'Bb': 10, 'B': 11, 'B#': 12);
		var bad = List.new, spy, p;
		(-1..10).do {|oct|
			names.keysValuesDo {|name, pc|
				[name.asString, name.asString.toLower].do {|n|
					var str = n ++ oct, want = pc + ((oct - 4) * 12);
					if( I8TScale.parseNote(str) != want ) { bad.add([str, I8TScale.parseNote(str), want]) };
				};
			};
		};
		this.assertEquals(bad.asArray, [], "every name, octaves -1..10");
		spy = TestI8TScaleSynthSpy.spy;
		["B-1", "C0", "G10", "G#10"].do {|v| spy.trigger(\note, (val: v, amplitude: 0.5, duration: 1)) };
		this.assertEquals(this.synthNotes(spy), [0, 127], "SynthPlayer at octave 4: C0 = 0 and G10 = 127 play, B-1 and G#10 do not");
		spy.log.clear;
		spy.octave = 5;
		["c-1", "c-2"].do {|v| spy.trigger(\note, (val: v, amplitude: 0.5, duration: 1)) };
		this.assertEquals(this.synthNotes(spy), [0], "at octave 5, c-1 is MIDI 0 and c-2 is below it");
		p = TestI8TScaleProxySpy.spy;
		["B-1", "C0", "G10", "G#10"].do {|v| p.trigger(\note, (val: v)) };
		this.assertEquals(p.proxy.log.collect {|args| args[3] }, [0, 127], "Proxy at octave 4: the same ends");
	}

	test_chords_lazyFollowLiveKey {
		var a = this.makeInstrument(\a), pat, ii, deg, fixed;
		a.octave = 0;
		pat = I8TPattern([C(\ii), C(\V7, 1), C(0, \m)]);
		ii = pat.pattern[0][\val];
		this.assert(ii.isKindOf(I8TChord) and: { ii.isLazy }, "roman chords stay lazy in the pattern");
		this.assertEquals(pat.pattern[2][\val], [0, 3, 7, 12], "plain C() still resolved when created");
		this.assertEquals(a.midiNotesFor(ii, \note), [2, 5, 9], "ii in C");
		I8TScale.setGlobal('D');
		this.assertEquals(a.midiNotesFor(ii, \note), [4, 7, 11], "same object, now ii in D: follows the key");
		this.assertEquals(a.midiNotesFor(pat.pattern[1][\val], \note), [13, 16, 19, 21], "V7 first inversion in D");
		this.assertEquals(a.midiNotesFor(pat.pattern[2][\val], \note), [2, 5, 9, 14], "plain chords move like numbers");
		this.assertEquals(a.midiNotesFor("ii", \chord), [4, 7, 11], "roman strings in .chord");
		deg = I8TScale.current.chord(1);
		this.assertEquals(a.midiNotesFor(deg, \note), [4, 7, 11], "i.scale.chord(1) in D");
		a.scale = \dorian;
		this.assertEquals(a.midiNotesFor(deg, \note), [4, 7, 11], "ii in D dorian is still E G B");
		this.assertEquals(a.midiNotesFor(I8TScale.current.chord(2, 4), \note), [5, 9, 12, 16], "iii7 of D dorian: F A C E");
		fixed = I8TScale('G').chord(4, 4, 1);
		this.assertEquals(a.midiNotesFor(fixed, \note), [18, 21, 24, 26], "a chord from a fixed scale keeps it (D7/F#)");
		this.assertEquals(I8TScale('C').chord(0, 3, 0, [8]).resolve, [0, 4, 7, 14], "add: scale steps above the root");
	}

	test_synthPlayer_degreesChordsKeySequencing {
		var spy = TestI8TScaleSynthSpy.spy;
		spy.key = 'D';
		spy.trigger(\note, (val: "0", amplitude: 0.5, duration: 1));
		spy.trigger(\degree, (val: "0,2,4", amplitude: 0.5, duration: 1));
		spy.trigger(\degree, (val: [4], amplitude: 0.5, duration: 1));
		spy.trigger(\chord, (val: "V7", amplitude: 0.5, duration: 1));
		this.assertEquals(this.synthNotes(spy), [50, 50, 54, 57, 57, 57, 61, 64, 67], "note, degree chord, degree array, roman");
		spy.log.clear;
		spy.trigger(\key, (val: "Gm"));
		spy.trigger(\degree, (val: "2", amplitude: 0.5, duration: 1));
		spy.trigger(\key, (val: \r));
		spy.trigger(\scale, (val: "dorian"));
		spy.trigger(\degree, (val: "5", amplitude: 0.5, duration: 1));
		this.assertEquals(this.synthNotes(spy), [58, 64], "\\key / \\scale steps change the key from the next note");
	}

	test_proxy_degreesAndChords {
		var p = TestI8TScaleProxySpy.spy;
		p.key = 'D';
		p.trigger(\note, (val: "0"));
		p.trigger(\degree, (val: "2"));
		p.trigger(\degree, (val: "0,2,4"));
		p.trigger(\chord, (val: "ii"));
		this.assertEquals(p.proxy.log.collect {|args| args[3] }, [50, 54, 50, 52], "proxy gets the resolved notes (chords: root on \\note)");
	}

	test_transport_diatonicForDegrees {
		var a, pe;
		this.makeMain;
		a = this.makeInstrument(\tr);
		a.degree("0 2b 4,6");
		a.transport(1);
		pe = sequencer.sequencerTracks[\tr].parameterTracks[\degree].newSequenceInfo.asArray.collect(_[\val]);
		this.assertEquals(pe, ["1", "3b", "5,7"], "degree transport keeps accidentals");
	}

	// ------------------------------------------------------------ sequencing keys

	test_seqKey_instrumentAndGlobalTracks {
		var a, i, c;
		this.makeMain;
		a = this.makeInstrument(\seqk);
		a.seq(\key, "Dm:2 G C F");
		this.assert(sequencer.sequencerTracks[\seqk].parameterTracks[\key].notNil, "instrument \\key track");
		i = TestI8TScaleMain.raw;
		i.sequencer = sequencer;
		c = i.seq(\key, "Dm:2 G");
		this.assert(c.isKindOf(I8TConductor), "i.seq returns the conductor");
		this.assert(sequencer.sequencerTracks[c.name].parameterTracks[\key].notNil, "global \\key track");
		c.trigger(\key, (val: "G"));
		this.assertEquals(I8TScale.global, I8TScale('G'), "conductor step sets the global key");
		c.trigger(\scale, (val: 'E phrygian'));
		this.assertEquals(I8TScale.global, I8TScale('E phrygian'), "conductor \\scale step");
		this.assertEquals(a.scale, I8TScale('E phrygian'), "instruments without a key follow");
	}

	// ------------------------------------------------------------ I8THarmony fallback

	test_harmony_fallbackOrder {
		var mel = [2, 5, 4, 2, 7, 5, 9, 7, 5, 4, 2], a = this.makeInstrument(\h);
		this.assertEquals(I8THarmony.resolveScale(nil, nil, mel)[\name], "D dorian", "unset: inferred from the melody");
		I8TScale.setGlobal('G mixolydian');
		this.assertEquals(I8THarmony.resolveScale(nil, nil, mel)[\name], "G mixolydian", "global key used");
		this.assertEquals(I8THarmony.resolveScale(nil, nil, mel)[\inferred], false, "not inferred");
		this.assertEquals(I8THarmony.resolveScale(\aeolian, nil, mel)[\name], "G aeolian", "explicit scale + global root");
		this.assertEquals(I8THarmony.resolveScale("D dorian", nil, mel)[\name], "D dorian", "explicit scale with root wins");
		this.assertEquals(I8THarmony.resolveScale(nil, "F", mel)[\name], "F major", "explicit key wins");
		a.key = 'E phrygian';
		this.assertEquals(I8THarmony.resolveScale(nil, nil, mel, a)[\name], "E phrygian", "instrument scale as context");
	}

	test_harmony_keyedInstruments_absolutePitches {
		var lead, alto, r, sent;
		this.makeMain;
		lead = this.makeInstrument(\lead);
		alto = this.makeInstrument(\alto);
		lead.key = 'D';
		alto.key = 'F';
		lead.note("0 2 4 2 0");        // D E F# E D
		r = alto.counterpoint(lead, seed: 3);
		this.assertEquals(r.voices[r.cantusIndex], [2, 4, 6, 4, 2], "the harmony reads the lead as it sounds (key included)");
		this.assertEquals(r.scale[\root], 5, "context scale = alto's key (F)");
		sent = sequencer.sequencerTracks[\alto].parameterTracks[\note].newSequenceInfo.asArray.collect(_[\val]);
		this.assertEquals(sent.collect {|v| alto.resolvePitches(v, \note)[0] }, r.counterpoints[0], "alto plays the absolute voice despite its key");
	}
}

// SynthPlayer that records createSynth args instead of making synths
TestI8TScaleSynthSpy : I8TSynthPlayer {
	var <log;
	*spy { ^this.raw.spyInit }
	*raw {|maxSize = 0| _BasicNew ^this.primitiveFailed }
	spyInit {
		mode = \poly;
		pressedKeys = IdentityDictionary.new;
		synth_parameters = IdentityDictionary.new;
		creatingSynth = false;
		octave = 4;
		log = List.new;
	}
	createSynth {|parameters| log.add(parameters) }
}

// Proxy with a fake NodeProxy that records set calls
TestI8TScaleProxySpy : Proxy {
	*spy { ^this.raw.spyInit }
	*raw {|maxSize = 0| _BasicNew ^this.primitiveFailed }
	spyInit {
		proxy = TestI8TScaleFakeNodeProxy.new;
		octave = 4;
	}
}

TestI8TScaleFakeNodeProxy {
	var <log;
	*new { ^super.new.init }
	init { log = List.new }
	set {|... args| log.add(args) }
	controlNames { ^[] }
}

// an I8TMain without init (no server): only the scale/key/seq methods are used
TestI8TScaleMain : I8TMain {
	*raw {|maxSize = 0| _BasicNew ^this.primitiveFailed }
	// R8 made I8TMain:sequencer read-only; this test double still injects one
	sequencer_ {|s| sequencer = s }
}
