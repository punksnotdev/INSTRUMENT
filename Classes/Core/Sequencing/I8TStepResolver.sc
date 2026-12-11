// R24: the one play-time resolver for the pattern operators `?` (probability) and `|`
// (alternatives). The parser leaves them in a step's val as an operation Event
// (I8TParser.applyMaybeModifier / applyOrModifier):
//   "1?0.3"  -> val: (operation: \maybe, probability: "0.3", val: "1")
//   "1|0.5"  -> val: (operation: \or, val: ["1", "0.5"])
// and every instrument kind that plays steps resolves them here, once per play:
// - \maybe plays its value with the stated probability, else the step is a rest (\r);
// - \or picks one alternative, each equally likely. A third alternative reaches the
//   parser's list as one String ("1|0.5|0.2" -> ["1", "0.5|0.2"]): it is split here, so
//   the three are equally likely (before R24 the 0.2 never played).
// Nested operations ("1?|0.5": the `?` wraps the `|`) resolve outside in, each once.
// An operation that resolves to nothing is a rest: an empty alternative ("|1" -> [nil, "1"],
// "1||0.5" -> ["1", "", "0.5"]), an empty array, an \or with no alternatives, a \maybe with no val.
// A step whose val is no operation is returned as it is (same object, no random draw),
// so a pattern without `?` or `|` plays exactly as before.
I8TStepResolver {

	// R7/R66: the probability warnings already posted (one per offending probability per session,
	// so a malformed step that keeps playing warns once, not every cycle; resetWarnings re-arms
	// them), the last one, and how many were posted
	classvar warned, <lastWarning, <warnCount = 0;

	*isOperation {|v| ^v.isKindOf(Event) and: { v[\operation].notNil } }

	// a step event with its val resolved: the same event when there is nothing to resolve,
	// a copy otherwise (the pattern's own event is never changed, so every play draws again)
	*resolveEvent {|event|
		if( event.isKindOf(Event).not or: { this.isOperation(event[\val]).not } ) { ^event };
		^event.copy.put(\val, this.resolve(event[\val]))
	}

	// a val with every operation in it resolved
	*resolve {|v|
		if( this.isOperation(v).not ) { ^v };
		switch( v[\operation],
			\maybe, { ^if( 1.0.rand < this.probability(v[\probability]) ) { this.restIfEmpty(this.resolve(v[\val])) } { \r } },
			\or, { ^this.restIfEmpty(this.resolve(this.alternatives(v[\val]).choose)) }
		);
		// an operation this resolver does not know: left for the instrument, as before
		^v
	}

	// nil, "" or [] is a rest: an operation that resolved to nothing never reaches an instrument
	// (the synth threw on nil and [], a Proxy triggered "" with amp 0.0 and [] with amp [])
	*restIfEmpty {|v| ^if( v.isNil or: { v.isKindOf(SequenceableCollection) and: { v.isEmpty } } ) { \r } { v } }

	// The parser hands the probability over as a String ("0.5"; "1/4" arrives as "0.25", "1/0"
	// as "inf"); no probability means 0.5, as the parser's bare `?`.
	// R66: one that is no number ("abc", a typo like "o.5", NaN) warns and plays at 0.5; a number
	// outside 0..1 (inf too) warns and is clamped to 0..1.
	*probability {|p|
		var f;
		if( p.isNil ) { ^0.5 };
		f = if( p.isKindOf(SimpleNumber) ) { p.asFloat } { if( this.isNumberString(p.asString) ) { p.asString.asFloat } };
		if( f.isNil or: { f.isNaN } ) {
			this.warnOnce("INSTRUMENT: the probability % after a '?' is not a number: the step plays with 0.5".format(p.asCompileString));
			^0.5
		};
		if( (f < 0) or: { f > 1 } ) {
			this.warnOnce("INSTRUMENT: the probability % after a '?' is outside 0..1: clamped to %".format(p.asCompileString, f.clip(0, 1)));
			^f.clip(0, 1)
		};
		^f
	}

	// a whole number String: "0.5", ".5", "+1", "1e-05", "inf" (the parser's "1/0"), "nan";
	// not "abc", "o.5", "0.5.5", "0,5" (String:asFloat would read those as 0 or 0.5).
	// \A and \z, because ^ and $ also match at a line break: "o.5\n1" passed on its second line,
	// then read as 0. The parser splits steps at spaces only, so in a multi-line pattern the
	// line break that ends a step stays on it ("1?0.25\n 1" hands over "0.25\n"): line breaks and
	// tabs after the number are allowed, any other whitespace makes it no number.
	*isNumberString {|str|
		^"\\A[+-]?(([0-9]+[.]?[0-9]*|[.][0-9]+)([eE][+-]?[0-9]+)?|inf|nan)[\\t\\r\\n]*\\z".matchRegexp(str)
	}

	// the message names the offending probability, so this is once per distinct probability
	*warnOnce {|message|
		if( warned.isNil ) { warned = Set.new };
		if( warned.includes(message).not ) {
			warned.add(message);
			lastWarning = message;
			warnCount = warnCount + 1;
			message.warn;
		};
	}

	// forget the warnings posted, so each offending probability warns again (tests, or by hand)
	*resetWarnings { warned = nil }

	// the alternatives of an \or. The parser hands over a list, with a third alternative glued
	// to the second ("0.5|0.2"): it is split here. A val that is no list (a hand-built String,
	// Symbol or number) is one alternative; nil is a rest (see restIfEmpty).
	*alternatives {|alts|
		if( alts.isKindOf(SequenceableCollection).not or: { alts.isKindOf(String) } ) { alts = [alts] };
		^alts.collect({|a| if( a.isKindOf(String) and: { a.includes($|) } ) { a.split($|) } { [a] } }).flatten(1)
	}
}
