// Live-coding front end for I8THarmony on instruments and groups.
//
// Instrument: gets the counterpoint voice(s); several voices are sent as chords.
//   i.alto.counterpoint(i.cantus);                // against another track's current notes
//   i.alto.counterpoint("D F E D G F A G F E D"); // against a melody (not played by anyone)
//   i.pad.counterpoint(i.cantus, voices: 4);      // 3 counterpoint voices as chords
//
// Group: members in key order get the melody (unless it comes from another track) and then
// the other voices from low to high.
//   i.voices.counterpoint("D F E D G F A G F E D");
//   i.voices.counterpoint(length: 10);            // generate a cantus and a counterpoint
//   i.voices.voicelead([C(0,\m), C(5,\m), C(7,\M), C(0,\m)]);
//   i.voices.harmonize("E D C D E E E");
//
// Every call returns the result (I8THarmonyResult / I8THarmonyLive) and stores it in
// `.harmony` (an I8THarmonyHistory): i.voices.harmony.history / .recall(n) / .next

+ Sequenceable {

	counterpoint {|melody, voices, scale, key, cantus, ranges, rules, strictness = 1, seed, mode = \phrase, length, ficta = true, degrees = false|
		^I8THarmony.prApply(this, \counterpoint, (
			melody: melody, voices: voices, scale: scale, key: key, cantus: cantus, ranges: ranges,
			rules: rules, strictness: strictness, seed: seed, mode: mode, length: length,
			ficta: ficta, degrees: degrees
		));
	}

	voicelead {|chords, voices, ranges, rules, strictness = 1, seed, mode = \phrase|
		^I8THarmony.prApply(this, \voicelead, (
			chords: chords, voices: voices, ranges: ranges, rules: rules,
			strictness: strictness, seed: seed, mode: mode
		));
	}

	harmonize {|melody, voices, scale, key, cantus, ranges, rules, strictness = 1, seed, mode = \phrase, ficta = true, degrees = false|
		^I8THarmony.prApply(this, \harmonize, (
			melody: melody, voices: voices, scale: scale, key: key, cantus: cantus, ranges: ranges,
			rules: rules, strictness: strictness, seed: seed, mode: mode, ficta: ficta, degrees: degrees
		));
	}

	harmony {
		^I8THarmony.historyFor(this);
	}
}
