// Returned by seq when it failed (the "seq: ..." warning is already posted).
// The pattern-chain calls that would otherwise change the pattern still
// playing - i.k.seq(bad).reverse.x(5).speed(2) - are swallowed silently.
// Everything else is forwarded to the instrument, so a stored handle
// (p = i.k.seq(bad); p.play; p.seq("5 6")) behaves like the instrument.
I8TFailedSeq {
	var <instrument;

	*new {|instrument| ^super.newCopyArgs(instrument) }

	// ---- swallowed: pattern-chain modifiers / transforms
	x {} repeat {} do {} one {}
	speed {} speed_ {} waitBefore {}
	reverse {} mirror {} mirror1 {} mirror2 {} pyramid {} random {}
	maybe {} rotate {} shift {} lace {} permute {} transport {}

	// ---- forwarded (Object defines some of these, so doesNotUnderstand
	// would not see them)
	seq {|... args| ^instrument.performList(\seq, args) }
	seq_ {|... args| ^instrument.performList(\seq_, args) }
	play {|... args| ^instrument.performList(\play, args) }
	stop {|... args| ^instrument.performList(\stop, args) }
	pause {|... args| ^instrument.performList(\pause, args) }
	reset {|... args| ^instrument.performList(\reset, args) }
	clear {|... args| ^instrument.performList(\clear, args) }
	free {|... args| ^instrument.performList(\free, args) }
	at {|... args| ^instrument.performList(\at, args) }

	doesNotUnderstand {|selector ... args| ^instrument.performList(selector, args) }
}
