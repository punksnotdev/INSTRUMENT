// Returned by seq when it failed (the "seq: ..." warning is already posted).
// The pattern-chain calls that would otherwise change the pattern still
// playing - i.k.seq(bad).reverse.x(5).speed(2) - are swallowed silently.
// Everything else is forwarded to the instrument, so a stored handle
// (p = i.k.seq(bad); p.play; p.seq("5 6")) behaves like the instrument;
// a forwarded call that returns the instrument returns this absorber
// instead, so the rest of the chain (p.amp_(0.5).x(9)) stays swallowed.
I8TFailedSeq {
	var <instrument;

	*new {|instrument| ^super.newCopyArgs(instrument) }

	// ---- swallowed: pattern-chain modifiers / transforms, and at (the
	// pattern-key selector: seq(bad)[0].x(9))
	x {} repeat {} do {} one {}
	speed {} speed_ {} waitBefore {}
	reverse {} mirror {} mirror1 {} mirror2 {} pyramid {} random {}
	maybe {} rotate {} shift {} lace {} permute {} transport {}
	at {}

	// ---- a new pattern: forwarded, and the instrument's own result is
	// returned (this, or a new absorber if that seq failed too)
	seq {|... args| ^instrument.performList(\seq, args) }
	seq_ {|... args| ^instrument.performList(\seq_, args) }
	note {|... args| ^instrument.performList(\note, args) }
	note_ {|... args| ^instrument.performList(\note_, args) }
	trigger {|... args| ^instrument.performList(\trigger, args) }
	trigger_ {|... args| ^instrument.performList(\trigger_, args) }
	chord {|... args| ^instrument.performList(\chord, args) }
	chord_ {|... args| ^instrument.performList(\chord_, args) }
	degree {|... args| ^instrument.performList(\degree, args) }
	degree_ {|... args| ^instrument.performList(\degree_, args) }
	vol {|... args| ^instrument.performList(\vol, args) }
	vol_ {|... args| ^instrument.performList(\vol_, args) }
	pan {|... args| ^instrument.performList(\pan, args) }
	pan_ {|... args| ^instrument.performList(\pan_, args) }
	fx {|... args| ^instrument.performList(\fx, args) }
	fxSet {|... args| ^instrument.performList(\fxSet, args) }
	fxSet_ {|... args| ^instrument.performList(\fxSet_, args) }

	// ---- everything else: forwarded, the instrument mapped back to this
	// (Object defines play/stop/... so they need explicit methods)
	play {|... args| ^this.prForward(\play, args) }
	stop {|... args| ^this.prForward(\stop, args) }
	pause {|... args| ^this.prForward(\pause, args) }
	reset {|... args| ^this.prForward(\reset, args) }
	clear {|... args| ^this.prForward(\clear, args) }
	free {|... args| ^this.prForward(\free, args) }

	doesNotUnderstand {|selector ... args| ^this.prForward(selector, args) }

	prForward {|selector, args|
		var result = instrument.performList(selector, args);
		^if( result === instrument, { this }, { result })
	}
}
