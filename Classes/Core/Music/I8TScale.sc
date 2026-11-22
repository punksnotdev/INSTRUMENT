// I8TScale: a root (pitch class 0-11) plus a mode (semitone steps above the root).
//
//   I8TScale('D dorian'), I8TScale('Dm'), I8TScale(\d_dorian), I8TScale(Scale.dorian), I8TScale([0,2,3,7,8])
//   s.degreeToSemi(2)      // 3      semitones above the root
//   s.degreeToPitch(2)     // 5      semitones above C (root included): what `.degree` plays
//   s.dorian([0,1,3])      // [0,2,3] frozen semitones above the root (what `.note` adds the key to)
//   s.chord(1)             // lazy I8TChord: diatonic triad on degree 1
//   s.roman("V7")          // [7, 11, 14, 17] (in C)
//
// The global scale (what `i.scale` / `i.key` set) is I8TScale.global. Until something sets it,
// I8TScale.globalIsSet is false and the default (C major) changes nothing: `.note` numbers get
// root 0 added, so patches without a key sound exactly as before.
I8TScale {

	classvar <global, <globalIsSet = false;
	classvar <romanSuffixes, <majorSteps;

	var <root, <degrees, <modeName, <octaveSize = 12;
	var <>live = false; // true for the scale returned by i.scale / i.x.scale: lazy chords made from it follow whoever plays them

	*initClass {
		global = this.prMake(0, [0, 2, 4, 5, 7, 9, 11], \major);
		majorSteps = [0, 2, 4, 5, 7, 9, 11];
		// chord-symbol suffixes for roman numerals: [intervals for UPPER numeral, intervals for lower numeral]
		romanSuffixes = (
			'':      [[0, 4, 7], [0, 3, 7]],
			'M':     [[0, 4, 7], [0, 4, 7]],
			'm':     [[0, 3, 7], [0, 3, 7]],
			'7':     [[0, 4, 7, 10], [0, 3, 7, 10]],
			'maj7':  [[0, 4, 7, 11], [0, 3, 7, 11]],
			'M7':    [[0, 4, 7, 11], [0, 3, 7, 11]],
			'm7':    [[0, 3, 7, 10], [0, 3, 7, 10]],
			'o':     [[0, 3, 6], [0, 3, 6]],
			'dim':   [[0, 3, 6], [0, 3, 6]],
			'o7':    [[0, 3, 6, 9], [0, 3, 6, 9]],
			'dim7':  [[0, 3, 6, 9], [0, 3, 6, 9]],
			'ø':     [[0, 3, 6, 10], [0, 3, 6, 10]],
			'ø7':    [[0, 3, 6, 10], [0, 3, 6, 10]],
			'm7b5':  [[0, 3, 6, 10], [0, 3, 6, 10]],
			'+':     [[0, 4, 8], [0, 4, 8]],
			'aug':   [[0, 4, 8], [0, 4, 8]],
			'+7':    [[0, 4, 8, 10], [0, 4, 8, 10]],
			'9':     [[0, 4, 7, 10, 14], [0, 3, 7, 10, 14]],
			'maj9':  [[0, 4, 7, 11, 14], [0, 3, 7, 11, 14]],
			'sus2':  [[0, 2, 7], [0, 2, 7]],
			'sus4':  [[0, 5, 7], [0, 5, 7]],
			'sus':   [[0, 5, 7], [0, 5, 7]],
			'7sus4': [[0, 5, 7, 10], [0, 5, 7, 10]]
		);
	}

	*new {|spec|
		var p, s;
		if( spec.isKindOf(I8TScale) ) { ^spec.copy.live_(false) };
		p = this.parse(spec);
		s = this.prMake(0, [0, 2, 4, 5, 7, 9, 11], \major);
		if( p.isNil ) {
			if( spec.notNil ) { "I8TScale: can't read % as a scale or key; using C major".format(spec.asCompileString).warn };
			^s;
		};
		^s.applySpec(p);
	}

	*prMake {|root, degrees, modeName, octaveSize = 12|
		^super.new.prInit(root, degrees, modeName, octaveSize);
	}

	prInit {|root_, degrees_, modeName_, octaveSize_ = 12|
		root = root_ ? 0;
		degrees = degrees_.asArray;
		modeName = modeName_;
		octaveSize = octaveSize_ ? 12;
	}

	// nil -> the global scale; anything else -> I8TScale(spec)
	*resolve {|spec|
		if( spec.isNil ) { ^global };
		^this.new(spec);
	}

	// ------------------------------------------------------------ global scale

	// what i.scale / i.key return: the global scale, flagged as live
	*current { ^global.copy.live_(true) }

	*globalIfSet { ^globalIsSet.if({ global }, { nil }) }

	// apply a key/scale spec to the global scale (root and/or mode). nil resets to C major (unset).
	*setGlobal {|spec|
		var p;
		if( spec.isNil ) { ^this.resetGlobal };
		p = this.parse(spec);
		if( p.isNil ) {
			"I8TScale: can't read % as a scale or key".format(spec.asCompileString).warn;
			^global;
		};
		global = global.applySpec(p);
		globalIsSet = true;
		^global;
	}

	// whole-number floats -> Integers (Scale gives 2.0, 3.0, ...)
	*prTidy {|steps| ^steps.collect {|x| (x.frac == 0).if({ x.asInteger }, { x }) } }

	*resetGlobal {
		global = this.prMake(0, [0, 2, 4, 5, 7, 9, 11], \major);
		globalIsSet = false;
		^global;
	}

	// ------------------------------------------------------------ parsing

	// spec -> (root:, degrees:, mode:, octaveSize:) with only the parts the spec gives, or nil if unreadable.
	//   'D' -> root 2 + major       'Dm' -> root 2 + minor (aeolian)    'F#m', 'Bb', 'Ebmaj'
	//   'D dorian', 'D_dorian', \d_dorian -> root + mode
	//   \dorian, Scale.dorian, [0,2,3,5,7,9,10] -> mode only (root kept)
	//   2 -> root only (mode kept)
	*parse {|spec|
		var str, tokens, k, m;
		case
		{ spec.isNil } { ^nil }
		{ spec.isKindOf(I8TScale) } {
			^(root: spec.root, degrees: spec.degrees, mode: spec.modeName, octaveSize: spec.octaveSize)
		}
		{ spec.isKindOf(Scale) } {
			^(degrees: this.prTidy(spec.semitones), mode: spec.name.asString.toLower.replace(" ", "_").asSymbol,
				octaveSize: spec.octaveRatio.ratiomidi.round(0.0001))
		}
		{ spec.isNumber } { ^(root: spec.round.asInteger % 12) }
		{ spec.isArray and: { spec.isString.not } } {
			if( spec.isEmpty or: { spec.every(_.isNumber).not } ) { ^nil };
			^(degrees: spec.copy, mode: \custom)
		}
		{ spec.isKindOf(Symbol) or: { spec.isString } } {
			str = spec.asString.replace("_", " ").stripWhiteSpace;
			tokens = str.split($ ).reject(_.isEmpty);
			if( tokens.isEmpty ) { ^nil };
			if( tokens.size == 1 ) {
				m = this.prModeNamed(tokens[0]);
				if( m.notNil ) { ^(degrees: m[0], mode: m[1]) };
				k = this.parseKey(tokens[0]);
				if( k.isNil ) { ^nil };
				m = this.prModeNamed(k[1] ? \major);
				^(root: k[0], degrees: m[0], mode: m[1]);
			};
			k = this.parseKey(tokens[0]);
			m = this.prModeNamed(tokens.drop(1).join("_"));
			if( m.isNil ) { m = this.prModeNamed(tokens[1]) };
			if( k.isNil or: { m.isNil } ) { ^nil };
			^(root: k[0], degrees: m[0], mode: m[1]);
		};
		^nil;
	}

	// "D" -> [2, nil], "Dm" -> [2, \minor], "Bbmaj" -> [10, \major], "Ebdorian" -> [3, \dorian]; nil if not a key
	*parseKey {|str|
		var letters = (c: 0, d: 2, e: 4, f: 5, g: 7, a: 9, b: 11), pc, rest, quality;
		str = str.asString.stripWhiteSpace;
		if( str.isEmpty ) { ^nil };
		pc = letters[str[0].toLower.asString.asSymbol];
		if( pc.isNil ) { ^nil };
		rest = str.drop(1);
		while { rest.notEmpty and: { (rest[0] == $#) or: { rest[0] == $b } } } {
			pc = pc + if( rest[0] == $#, 1, -1 );
			rest = rest.drop(1);
		};
		quality = case
		{ rest.isEmpty } { nil }
		{ ["m", "min", "minor", "-"].includesEqual(rest) } { \minor }
		{ ["M", "maj", "major"].includesEqual(rest) } { \major }
		{ this.prModeNamed(rest).notNil } { this.prModeNamed(rest)[1] }
		{ ^nil };
		^[pc % 12, quality];
	}

	// a mode name (SC Scale library, case-insensitive first letter) -> [semitones, name] or nil
	*prModeNamed {|name|
		var str = name.asString, s, sym;
		if( str.isEmpty ) { ^nil };
		[str, str[0].toLower.asString ++ str.drop(1), str.toLower].do {|cand|
			if( s.isNil ) {
				sym = cand.asSymbol;
				s = Scale.at(sym);
			};
		};
		if( s.isNil ) { ^nil };
		^[this.prTidy(s.semitones), sym];
	}

	// a new scale with the given parts of a parsed spec replaced
	applySpec {|p|
		if( p.isNil ) { ^this.copy.live_(false) };
		^this.class.prMake(
			p[\root] ? root,
			p[\degrees] ? degrees,
			p[\mode] ?? { p[\degrees].notNil.if({ \custom }, { modeName }) },
			p[\degrees].notNil.if({ p[\octaveSize] ? 12 }, { octaveSize })
		);
	}

	// merge two partial specs (later one wins per part); nil spec clears
	*mergeSpecs {|old, new|
		var p = this.parse(new), m;
		if( new.isNil ) { ^nil };
		if( p.isNil ) {
			"I8TScale: can't read % as a scale or key".format(new.asCompileString).warn;
			^old;
		};
		m = (old ? ()).copy;
		p.keysValuesDo {|k, v| m[k] = v };
		^m;
	}

	withMode {|mode| ^this.applySpec(this.class.parse(mode.asSymbol) ?? { (degrees: nil) }) }
	withRoot {|key|
		var r = key.isNumber.if({ key.round.asInteger % 12 }, { this.class.parseKey(key.asString) !? {|k| k[0] } });
		^this.applySpec((root: r));
	}

	// ------------------------------------------------------------ queries

	size { ^degrees.size }
	pitchClasses { ^degrees.collect {|d| (d + root) % 12 }.asSet }
	pcs { ^degrees.collect {|d| ((d + root) % 12) } }
	includes {|pitch| ^this.pcs.any {|pc| (pc - (pitch % 12)).abs < 0.001 } }

	name { ^"% %".format(this.class.noteName(root), modeName) }
	asScale { ^Scale(degrees, octaveSize.round.asInteger.max(1), name: this.name) }
	// spec for I8THarmony.resolveScale: a mode name it can look up, or the steps
	harmonySpec { ^Scale.at(modeName).notNil.if({ modeName }, { degrees }) }

	*noteName {|pc|
		^["C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B"][pc.round.asInteger % 12];
	}

	== {|that|
		^that.isKindOf(I8TScale) and: { root == that.root } and: { degrees == that.degrees }
	}
	hash { ^[root, degrees].hash }

	printOn {|stream| stream << "I8TScale(" << this.name << ")" }
	storeOn {|stream| stream << "I8TScale(" <<< this.name << ")" }

	// ------------------------------------------------------------ degrees

	// semitones above the root. 0-based; past the scale size wraps up an octave, negatives go down.
	// Fractional degrees interpolate between neighbouring steps (microtonal).
	degreeToSemi {|degree, accidental = 0|
		var i = degree.floor.asInteger, frac = degree - i, step;
		step = {|k| degrees.wrapAt(k) + (octaveSize * k.div(degrees.size)) };
		if( frac.abs < 1e-9 ) { ^step.(i) + accidental };
		^step.(i) + ((step.(i + 1) - step.(i)) * frac) + accidental;
	}

	// semitones above C (root included)
	degreeToPitch {|degree, accidental = 0| ^root + this.degreeToSemi(degree, accidental) }

	// a pitch (semitones above C) -> its degree, or nil if it isn't in the scale
	semiToDegree {|pitch|
		var rel = pitch - root, oct = (rel / octaveSize).floor, pc = rel - (oct * octaveSize), i;
		i = degrees.detectIndex {|d| (d - pc).abs < 0.001 };
		^i !? { i + (oct * degrees.size).asInteger };
	}

	// frozen semitones above the root for an Array (or one number) of degrees
	degreesToSemis {|degs|
		if( degs.isNumber ) { ^this.degreeToSemi(degs) };
		^degs.asArray.collect {|d| d.isNumber.if({ this.degreeToSemi(d) }, { d }) };
	}

	// "2b" -> [2, -1], "3#" -> [3, 1], "-1" -> [-1, 0], "2.5" -> [2.5, 0]; nil if not a degree
	*parseDegree {|str|
		var acc = 0, body;
		str = str.asString.stripWhiteSpace;
		while { str.notEmpty and: { (str.last == $#) or: { str.last == $b } } } {
			acc = acc + if( str.last == $#, 1, -1 );
			str = str.drop(-1);
		};
		if( this.isNumberString(str).not ) { ^nil };
		body = str.asFloat;
		if( body.frac == 0 and: { str.includes($.).not } ) { body = body.asInteger };
		^[body, acc];
	}

	*isNumberString {|str|
		var digits = false, dots = 0;
		if( str.isEmpty ) { ^false };
		str.do {|ch, i|
			case
			{ ch.isDecDigit } { digits = true }
			{ ch == $. } { dots = dots + 1 }
			{ ((ch == $-) or: { ch == $+ }) and: { i == 0 } } { }
			{ ^false };
		};
		^(digits and: { dots <= 1 });
	}

	// "2b" -> "3b" for n = 1 (accidentals kept); numbers move too; anything else is returned unchanged
	*transposeDegreeToken {|token, n|
		var p, accStr;
		if( token.isNumber ) { ^token + n };
		if( token.isString.not and: { token.isKindOf(Symbol).not } ) { ^token };
		if( token.asString.includes($,) ) {
			^token.asString.split($,).collect {|t| this.transposeDegreeToken(t, n) }.join(",");
		};
		p = this.parseDegree(token.asString);
		if( p.isNil ) { ^token };
		accStr = (p[1] > 0).if({ String.fill(p[1], $#) }, { String.fill(p[1].neg, $b) });
		^(p[0] + n).asString ++ accStr;
	}

	// ------------------------------------------------------------ chords

	// diatonic chord on `degree`: `size` stacked thirds (3 triad, 4 seventh, 5 ninth), inversion,
	// `add`: extra scale steps above the chord root (e.g. [8] = the 9th). Returns a lazy I8TChord that is
	// resolved when it plays: with this scale, or (for i.scale / i.x.scale) with the player's scale.
	chord {|degree = 0, size = 3, inversion = 0, add|
		^I8TChord.degreeChord(degree, size, inversion, add, live.if({ nil }, { this }));
	}

	// semitones above C for a diatonic chord (used by I8TChord)
	degreeChordPitches {|degree = 0, size = 3, inversion = 0, add|
		var steps = Array.fill(size.asInteger.max(1), {|k| degree + (2 * k) }) ++ (add ? []).asArray.collect {|a| degree + a };
		var semis = steps.collect {|d| this.degreeToSemi(d) };
		var bass = semis[0];
		^root + bass + I8TChord.invert(semis - bass, inversion ? 0);
	}

	// roman numeral -> semitones above C, or nil if `str` isn't one. See *parseRoman.
	roman {|str|
		var r = this.class.parseRoman(str);
		^r !? { this.romanPitches(r) };
	}

	romanRoot {|r|
		^if( r[\of].notNil, {
			this.romanRoot(r[\of]) + majorSteps[r[\degree]] + r[\acc]
		}, {
			root + this.degreeToSemi(r[\degree]) + r[\acc]
		});
	}

	romanPitches {|r|
		^this.romanRoot(r) + I8TChord.invert(r[\intervals], r[\inversion]);
	}

	// Roman numerals (chord-symbol style):
	//   [accidentals b/#] numeral I..VII (UPPER = major third, lower = minor third) [suffix] [^inversion] [/numeral]
	//   suffixes: 7 (b7: dominant or m7), maj7 M7, m m7, o dim, o7 dim7, ø ø7 m7b5, + aug +7, 9 maj9, sus2 sus4 7sus4, M
	//   the root is the scale degree (bVII = the scale's 7th lowered); "/" = applied chord: V7/V, viio7/ii
	//   ^1, ^2 = inversions
	// -> (degree:, acc:, upper:, intervals:, inversion:, of:) or nil
	*parseRoman {|str|
		var s, acc = 0, numeral = "", rest, upper, degree, intervals, inversion = 0, of, slash, caret, suffix;
		var numerals = ["I", "II", "III", "IV", "V", "VI", "VII"];
		s = str.asString.stripWhiteSpace;
		if( s.isEmpty ) { ^nil };
		slash = s.indexOf($/);
		if( slash.notNil ) {
			of = this.parseRoman(s.copyToEnd(slash + 1));
			if( of.isNil ) { ^nil };
			s = s.copyRange(0, slash - 1);
		};
		caret = s.indexOf($^);
		if( caret.notNil ) {
			if( this.isNumberString(s.copyToEnd(caret + 1)).not ) { ^nil };
			inversion = s.copyToEnd(caret + 1).asInteger;
			s = s.copyRange(0, caret - 1);
		};
		while { s.notEmpty and: { (s[0] == $b) or: { s[0] == $# } } } {
			acc = acc + if( s[0] == $#, 1, -1 );
			s = s.drop(1);
		};
		while { s.notEmpty and: { "IViv".includes(s[0]) } } {
			numeral = numeral ++ s[0];
			s = s.drop(1);
		};
		if( numeral.isEmpty ) { ^nil };
		upper = numeral.every(_.isUpper);
		if( upper.not and: { numeral.every(_.isLower).not } ) { ^nil };
		degree = numerals.indexOfEqual(numeral.toUpper);
		if( degree.isNil ) { ^nil };
		suffix = romanSuffixes[s.asSymbol];
		if( suffix.isNil ) { ^nil };
		intervals = upper.if({ suffix[0] }, { suffix[1] });
		^(degree: degree, acc: acc, upper: upper, intervals: intervals, inversion: inversion, of: of);
	}

	*isRoman {|str| ^this.parseRoman(str).notNil }

	// ------------------------------------------------------------ note values -> pitches

	// note name -> semitones above C4-relative octave (same as I8TInstrument:parseNote): "C3" = -12, "Eb" = 3.
	// The octave is an integer with an optional minus sign: "C10" = 72, "c-1" = -60, "f#-1" = -54
	// (the parser's note grammar `[a-g][b#]?-?[0-9]*`). At the default octave 4 a player adds 48,
	// so C0 is MIDI 0 and G10 is MIDI 127, the ends the players accept.
	// Strings that don't start with A-G fall back to asFloat; non-strings to raw.asFloat.
	*parseNote {|raw|
		var noteStrings = ['A','B','C','D','E','F','G'];
		var notes = (
			'Cb': -1, 'C': 0, 'C#': 1, 'Db': 1, 'D': 2, 'D#': 3, 'Eb': 3, 'E': 4, 'E#':5, 'Fb': 4, 'F': 5,
			'F#': 6, 'Gb': 6, 'G': 7, 'G#': 8, 'Ab': 8, 'A': 9, 'A#': 10, 'Bb': 10, 'B': 11, 'B#': 12
		);
		var noteNumber = 4, noteName = "", note, run, sign = 1;
		if( raw.isKindOf(String) || raw.isKindOf(Symbol), {
			var str = raw.asString;
			if( (str.size > 0) && (noteStrings.includes(str[0].asString.toUpper.asSymbol) == true), {
				str.do({|c, i|
					// a run of digits is one number (the last run is the octave, as before);
					// a '-' right before a digit is its sign
					case
					{ c.isDecDigit } {
						run = (run ? 0) * 10 + c.digit;
						noteNumber = run * sign;
					}
					{ (c == $-) and: { str[i + 1].notNil and: { str[i + 1].isDecDigit } } } {
						run = nil;
						sign = -1;
					}
					{
						run = nil;
						sign = 1;
						if( noteName.size == 0, {
							noteName = noteName ++ c.asString.toUpper;
						}, {
							noteName = noteName ++ c.asString;
						});
					};
				});
				note = notes[noteName.asSymbol];
				if( note.notNil, {
					note = (note + ((noteNumber-4)*12)).asInteger;
				}, {
					note = 0;
				});
			}, {
				note = raw.asFloat.min(128);
			});
		}, {
			note = raw.asFloat.min(128);
		});
		^note;
	}

	*isNoteName {|str|
		str = str.asString;
		^(str.size > 0) and: { "ABCDEFGabcdefg".includes(str[0]) };
	}

	// The one place where a sequenced value becomes pitches.
	// kind: \note (numbers are semitones, moved by the key root), \degree (numbers are scale degrees),
	//       \chord (like \note; strings may also be split on spaces).
	// Note names ("Eb", "C3") are absolute; roman numerals and lazy chords resolve with `scale`.
	// Returns an Array of semitones above C (octave not included), or nil for a rest / nothing.
	*pitchesFor {|val, kind = \note, scale|
		var out = List.new, add;
		scale = scale ?? { global };
		add = {|v|
			case
			{ v.isNil } { }
			{ (v == \r) or: { v == "r" } or: { v == \rest } } { }
			{ v.isKindOf(I8TChord) } { (v.resolve(scale) ? []).do {|p| out.add(p) } }
			{ v.isKindOf(Event) } { }
			{ v.isString or: { v.isKindOf(Symbol) } } { this.prTokenPitches(v.asString, kind, scale, out, add) }
			{ v.isArray } { v.do {|x| add.(x) } }
			{ v.isNumber } {
				out.add( (kind == \degree).if({ scale.degreeToPitch(v) }, { v.min(128) + scale.root }) )
			}
			{ v.respondsTo(\asFloat) } {
				// e.g. I8THarmonyLiveNote: a note number decided when it plays
				out.add( (kind == \degree).if({ scale.degreeToPitch(v.asFloat) }, { v.asFloat.min(128) + scale.root }) )
			};
		};
		add.(val);
		^out.isEmpty.if({ nil }, { out.asArray });
	}

	*prTokenPitches {|str, kind, scale, out, add|
		var p, r;
		str = str.stripWhiteSpace;
		if( str.isEmpty or: { str == "r" } ) { ^this };
		if( str.includes($,) ) {
			str.split($,).reject(_.isEmpty).do {|t| add.(t) };
			^this;
		};
		if( (kind == \chord) and: { str.includes($ ) } ) {
			str.split($ ).reject(_.isEmpty).do {|t| add.(t) };
			^this;
		};
		r = this.parseRoman(str);
		if( r.notNil ) { scale.romanPitches(r).do {|x| out.add(x) }; ^this };
		if( this.isNoteName(str) ) { out.add(this.parseNote(str)); ^this };
		if( kind == \degree ) {
			p = this.parseDegree(str);
			if( p.notNil ) { out.add(scale.degreeToPitch(p[0], p[1])); ^this };
			out.add(scale.degreeToPitch(str.asFloat));
			^this;
		};
		out.add(str.asFloat.min(128) + scale.root);
	}

	// ------------------------------------------------------------ i.scale.dorian([0,1,3])

	doesNotUnderstand {|selector ... args|
		var m = this.class.prModeNamed(selector);
		if( m.notNil ) {
			m = this.withMode(selector);
			if( args.size > 0 and: { args[0].notNil } ) { ^m.degreesToSemis(args[0]) };
			^m;
		};
		^this.superPerformList(\doesNotUnderstand, [selector] ++ args);
	}

	// class side: I8TScale.dorian -> C dorian
	*doesNotUnderstand {|selector ... args|
		var m = this.prModeNamed(selector);
		if( m.notNil ) {
			m = this.prMake(0, m[0], m[1]);
			if( args.size > 0 and: { args[0].notNil } ) { ^m.degreesToSemis(args[0]) };
			^m;
		};
		^this.superPerformList(\doesNotUnderstand, [selector] ++ args);
	}
}
