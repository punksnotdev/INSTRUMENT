I8TChord
{

	var <>note;
	var <>type;
	var <>inversion;
	var <>add_intervals;
	var chordNames;

	// root-position voicings (semitones above the root), 4 voices each.
	// a top note one octave above the bass is a doubled bass: it follows the bass through inversions.
	classvar <voicings;

	*initClass {
		voicings = (
			M:     [0, 4, 7, 12],
			m:     [0, 3, 7, 12],
			M7:    [0, 4, 10, 12],
			m7:    [0, 3, 10, 12],
			dim:   [0, 3, 6, 12],
			aug:   [0, 4, 8, 12],
			Mmaj7: [0, 4, 7, 11],
			mmaj7: [0, 3, 7, 11],
			M9:    [0, 4, 7, 14],  // major triad + 9
			M9m:   [0, 4, 7, 13],  // major triad + b9
			m9:    [0, 3, 7, 14],  // minor triad + 9
			m9m:   [0, 3, 7, 13],  // minor triad + b9
			sus2:  [0, 2, 7, 12],
			sus4:  [0, 5, 7, 12]
		);
	}

	// inversion nil = root position, but left free for I8THarmony voicelead (an explicit 0 is kept)
	*new{|note_,type_,inversion_,add_intervals_|
		^super.new.init(note_,type_,inversion_,add_intervals_);
	}

	init{|note_,type_,inversion_,add_intervals_|
		chordNames=[\M, \m, \M7, \m7, \dim, \aug, \Mmaj7, \mmaj7, \M9, \M9m, \m9, \m9m,\sus2,\sus4];

		if( note_.isKindOf( Number), {

			if( chordNames.includes( type_) or: { type_.isKindOf(Array) },
			{
				note = note_;
				type = type_;
				inversion = inversion_;
				add_intervals=add_intervals_;
			}, {
				"Chord type not valid".postln;
			});
		}, {
			"Chord note must be a Number".postln;
		});

	}

	// invert a voicing (semitone offsets) `n` times: inversion n puts chord member n
	// (in root-position order) in the bass and stacks the others above it.
	// n >= number of members continues an octave up; n < 0 inverts downwards.
	// a doubled bass (top == bottom + 12) is re-doubled on the new bass. Result is sorted ascending.
	*invert {|intervals, n = 0|
		var notes = intervals.asArray.copy.sort;
		var doubledBass = (notes.size > 2) and: { notes.last == (notes.first + 12) };
		var idx, octaves, bass;
		if( notes.isEmpty ) { ^notes };
		if( doubledBass ) { notes = notes.drop(-1) };
		n = n.asInteger;
		idx = n.mod(notes.size);
		octaves = (n - idx).div(notes.size);
		bass = notes[idx];
		notes = notes.collect({|m|
			while { m < bass } { m = m + 12 };
			m
		}).sort + (12 * octaves);
		if( doubledBass ) { notes = notes.add(notes.first + 12) };
		^notes;
	}

	chord {

		var adds = add_intervals.isArray.if({ add_intervals }, { [] });
		var intervals;

		if( note.isNil ) { ^nil };

		if( type.isKindOf(Array), {
			intervals = [0] ++ type;
		}, {
			if( chordNames.includes(type), {
				// added intervals replace the top voices, keeping 4 voices in total
				intervals = voicings[type].keep((4 - adds.size).max(0));
			}, {
				^nil;
			});
		});

		^(note + (this.class.invert(intervals, inversion ? 0) ++ adds).sort);

	}


}
