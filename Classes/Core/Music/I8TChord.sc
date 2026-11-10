I8TChord
{

	var <>note;
	var <>type;
	var <>inversion;
	var <>add_intervals;
	var chordNames;

	// lazy (scale-aware) chords, resolved when they play:
	var <>roman;        // C(\V7), C("ii"): a roman numeral (see I8TScale:*parseRoman)
	var <>degree;       // i.scale.chord(1): a diatonic chord on a scale degree
	var <>chordSize = 3;
	var <>scale;        // nil: the scale of the instrument that plays it (or the global one)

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

	// i.scale.chord(degree, size, inversion, add)
	*degreeChord {|degree_ = 0, size_ = 3, inversion_ = 0, add_, scale_|
		var c = super.new;
		c.degree = degree_;
		c.chordSize = size_ ? 3;
		c.inversion = inversion_ ? 0;
		c.add_intervals = add_;
		c.scale = scale_;
		^c;
	}

	init{|note_,type_,inversion_,add_intervals_|
		chordNames=[\M, \m, \M7, \m7, \dim, \aug, \Mmaj7, \mmaj7, \M9, \M9m, \m9, \m9m,\sus2,\sus4];

		// C(\V7), C("ii", 1): roman numeral; a number as 2nd argument is the inversion
		if( (note_.isKindOf(Symbol) or: { note_.isString }) and: { I8TScale.isRoman(note_) }, {
			roman = note_.asString;
			inversion = type_.isNumber.if({ type_ }, { inversion_ });
			^this;
		});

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

	isLazy { ^roman.notNil or: { degree.notNil } }

	// semitones above C. Lazy chords use `scale_` (or their own scale, or the global one) and include its root;
	// plain chords are note numbers, so the key root is added like any `.note` number.
	resolve {|scale_|
		var s = scale ?? { scale_ } ?? { I8TScale.global };
		if( roman.notNil ) {
			var r = I8TScale.parseRoman(roman);
			if( r.isNil ) { ^nil };
			r[\inversion] = r[\inversion] + (inversion ? 0);
			^s.romanPitches(r);
		};
		if( degree.notNil ) { ^s.degreeChordPitches(degree, chordSize, inversion, add_intervals) };
		^this.chord !? {|c| c + s.root };
	}

	printOn {|stream|
		case
		{ roman.notNil } { stream << "C(" <<< roman.asSymbol << ", " << (inversion ? 0) << ")" }
		{ degree.notNil } { stream << "I8TChord(degree: " << degree << ", size: " << chordSize << ", inversion: " << (inversion ? 0) << ")" }
		{ stream << "C(" << note << ", " <<< type << ", " << (inversion ? 0) << ")" };
	}

	chord {

		var adds = add_intervals.isArray.if({ add_intervals }, { [] });
		var intervals;

		if( this.isLazy ) { ^this.resolve(nil) };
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
