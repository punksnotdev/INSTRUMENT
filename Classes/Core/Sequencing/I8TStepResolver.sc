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
// A step whose val is no operation is returned as it is (same object, no random draw),
// so a pattern without `?` or `|` plays exactly as before.
I8TStepResolver {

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
			\maybe, { ^if( 1.0.rand < this.probability(v[\probability]) ) { this.resolve(v[\val]) } { \r } },
			\or, { ^this.resolve(this.alternatives(v[\val]).choose) }
		);
		// an operation this resolver does not know: left for the instrument, as before
		^v
	}

	// the parser hands the probability over as a String ("0.5"; "1/4" arrives as "0.25");
	// no number means 0.5, as the parser's bare `?`
	*probability {|p| ^if( p.isNil ) { 0.5 } { p.asString.asFloat } }

	*alternatives {|alts|
		^alts.collect({|a| if( a.isKindOf(String) and: { a.includes($|) } ) { a.split($|) } { [a] } }).flatten(1)
	}
}
