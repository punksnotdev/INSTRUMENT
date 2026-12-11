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
	maybe {} rotate {} shift {} lace {} permute {} transport {} transpose {}
	at {}

	// ---- a new pattern: forwarded; the instrument's result is returned only
	// when a pattern argument was given and that call really created a new
	// pattern (play-time overrides such as SynthPlayer.trigger(parameter, value)
	// or InstrumentGroup.fx(key) create none), else this absorber
	seq {|... args| ^this.prForwardPattern(\seq, args) }
	seq_ {|... args| ^this.prForwardPattern(\seq_, args) }
	note {|... args| ^this.prForwardPattern(\note, args) }
	note_ {|... args| ^this.prForwardPattern(\note_, args) }
	trigger {|... args| ^this.prForwardPattern(\trigger, args) }
	trigger_ {|... args| ^this.prForwardPattern(\trigger_, args) }
	chord {|... args| ^this.prForwardPattern(\chord, args) }
	chord_ {|... args| ^this.prForwardPattern(\chord_, args) }
	degree {|... args| ^this.prForwardPattern(\degree, args) }
	degree_ {|... args| ^this.prForwardPattern(\degree_, args) }
	vol {|... args| ^this.prForwardPattern(\vol, args) }
	vol_ {|... args| ^this.prForwardPattern(\vol_, args) }
	pan {|... args| ^this.prForwardPattern(\pan, args) }
	pan_ {|... args| ^this.prForwardPattern(\pan_, args) }
	fx {|... args| ^this.prForwardPattern(\fx, args) }
	fxSet {|... args| ^this.prForwardPattern(\fxSet, args) }
	fxSet_ {|... args| ^this.prForwardPattern(\fxSet_, args) }

	// ---- everything else: forwarded, the instrument mapped back to this
	// (Object defines play/stop/... so they need explicit methods)
	play {|... args| ^this.prForward(\play, args) }
	stop {|... args| ^this.prForward(\stop, args) }
	pause {|... args| ^this.prForward(\pause, args) }
	reset {|... args| ^this.prForward(\reset, args) }
	clear {|... args| ^this.prForward(\clear, args) }
	free {|... args| ^this.prForward(\free, args) }

	doesNotUnderstand {|selector ... args| ^this.prForward(selector, args) }

	prForwardPattern {|selector, args|
		var before = this.prPatternMark, result, created;
		result = instrument.performList(selector, args);
		if( result.isKindOf(I8TFailedSeq) ) { ^result };
		created = args.notEmpty and: { args[0].notNil } and: {
			var after = this.prPatternMark;
			(after.size != before.size) or: { after.any {|p, i| p !== before[i] } }
		};
		^if( created, { result }, { this })
	}

	// identities of the current patterns (a group's: its members')
	prPatternMark {
		^if( instrument.respondsTo(\dictionary) and: { instrument.dictionary.isKindOf(Dictionary) }, {
			instrument.dictionary.keys.asArray.sort {|a, b| a.asString <= b.asString }
				.collect {|k| instrument.dictionary[k].tryPerform(\pattern) }
		}, {
			[instrument.tryPerform(\pattern)]
		})
	}

	prForward {|selector, args|
		var result = instrument.performList(selector, args);
		^if( result === instrument, { this }, { result })
	}
}
