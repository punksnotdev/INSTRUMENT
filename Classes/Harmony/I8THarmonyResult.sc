// The outcome of an I8THarmony call: the voices (low -> high), the melody's rhythm,
// the seed and input that produced it, and a rule report.
I8THarmonyResult {

	var <kind, <voices, <durations, <amps, <rels, <cantusIndex, <seed, <>args, <scale;
	var <relaxed, <violations, <hits, <cost, <ctx;
	var <>id, <>receiver, <>assign, <playSpeed;

	*newFrom {|job, solved, args, seed|
		^super.new.initFrom(job, solved, args, seed);
	}

	initFrom {|job, solved, args_, seed_|
		var path = solved[\path], k = 0;
		kind = job[\kind];
		ctx = job[\ctx];
		args = args_;
		seed = seed_;
		scale = job[\scale];
		cantusIndex = job[\cantus];
		relaxed = solved[\relaxed];
		cost = solved[\cost];
		this.prRhythm(job[\events]);
		voices = job[\nv].collect {|v|
			job[\events].collect {|e, s|
				if( job[\keep].includes(s) ) { path[job[\keep].indexOf(s)][0][v] } { \r }
			}
		};
		// keep the melody exactly as given (microtones, chord tops) where it was rounded
		if( cantusIndex.notNil ) {
			job[\keep].do {|s| voices[cantusIndex][s] = job[\events][s][\val] };
		};
		hits = I8THarmony.prCheckPath(ctx, path);
		violations = hits.select(_[\hard]);
	}

	prRhythm {|events|
		durations = events.collect {|e| e[\duration] ? 1 };
		amps = events.collect {|e| e[\amplitude] };
		rels = events.collect {|e| e[\rel] };
	}

	// --- access

	melody { ^cantusIndex !? { voices[cantusIndex] } }
	counterpoints { ^voices.reject {|v, i| i == cantusIndex } }
	numVoices { ^voices.size }
	steps { ^durations.size }
	ok { ^violations.isEmpty }
	input { ^args !? { args[\melody] ?? { args[\chords] } } }

	// Events for voice k (val:, duration:, amplitude:), ready for `.note`
	events {|k, offset = 0|
		^voices[k].collect {|n, s| this.prEvent(n.isNumber.if({ n + offset }, { n }), s) };
	}

	// one Event per step with all (or the given) voices as a chord: for `notes` controls / chord synths
	chords {|which, offset = 0|
		which = which ?? { (0..(voices.size - 1)) };
		^durations.collect {|d, s|
			var notes = which.collect {|v| voices[v][s] };
			this.prEvent(notes.every(_.isNumber).if({ notes + offset }, { \r }), s)
		};
	}

	prEvent {|val, s|
		var e = (val: val, duration: durations[s]);
		amps[s] !? { e[\amplitude] = amps[s] };
		rels[s] !? { e[\rel] = rels[s] };
		^e;
	}

	// --- live use

	// send the voices to the instruments they were made for
	apply {
		assign.do {|a|
			var target = a[0], which = a[1], offset = a[2];
			target.note(this.prEventsFor(which, offset));
			playSpeed !? { target.speed(playSpeed) };
		};
	}

	// like `.speed` on a pattern: i.voices.counterpoint(...).speed(2). Kept for recall / next.
	speed {|n|
		playSpeed = n;
		assign.do {|a| a[0].speed(n) };
	}

	prEventsFor {|which, offset|
		^(which.size == 1).if({ this.events(which[0], offset) }, { this.chords(which, offset) });
	}

	// a new result for the same input with a new seed (re-sent to the same instruments)
	next {
		var a = args.copy, r;
		a[\seed] = nil;
		if( receiver.notNil ) {
			r = I8THarmony.prApply(receiver, kind, a);
			if( r.notNil and: { playSpeed.notNil } ) { r.speed(playSpeed) };
			^r;
		};
		^I8THarmony.run(kind, a);
	}

	// --- reporting

	summary {
		^"% #% · %% voices · % steps · seed % · %".format(
			kind, id ? "-", scale !? { scale[\name] ++ " · " } ? "", voices.size, this.steps, seed,
			this.ok.if({ "ok" }, { "% rule violations".format(violations.size) })
			++ relaxed.notEmpty.if({ " (relaxed: %)".format(relaxed.join(" ")) }, { "" })
		);
	}

	report {
		var str = this.summary ++ "\n", soft;
		voices.reverseDo {|v, i|
			var idx = voices.size - 1 - i;
			str = str ++ "  v%%: %\n".format(idx, (idx == cantusIndex).if({ "*" }, { " " }),
				v.collect {|n| n.isNumber.if({ n.asString.padLeft(3) }, { "  -" }) }.join(" "));
		};
		violations.do {|h| str = str ++ "  ! " ++ h[\text] ++ "\n" };
		soft = hits.reject(_[\hard]);
		if( soft.notEmpty ) {
			str = str ++ "  soft: " ++ soft.collect(_[\rule]).asBag.contents.asSortedArray
			.collect {|kv| "% x%".format(kv[0], kv[1]) }.join(", ") ++ "\n";
		};
		str.postln;
		^str;
	}

	printOn {|stream|
		stream << this.class.name << "(" << this.summary << ")";
	}
}


// Keeps the last I8THarmony.historySize results made for one instrument or group.
I8THarmonyHistory {

	var <list, <owner;

	*new {|owner| ^super.newCopyArgs(List.new, owner) }

	add {|result|
		list.add(result);
		while { list.size > I8THarmony.historySize } { list.removeAt(0) };
		^result;
	}

	// post and return the stored results, oldest first
	history {
		list.do {|r| r.summary.postln };
		^list.asArray;
	}

	last { ^list.last }
	size { ^list.size }
	clear { list.clear }

	// n > 0: the result with that id (#n); n <= 0: relative to the latest (0 = latest, -1 = the one before)
	at {|n = 0|
		^if( n <= 0 ) { list[list.size - 1 + n] } { list.detect {|r| r.id == n } };
	}

	// re-send a stored result to its instruments
	recall {|n = 0|
		var r = this.at(n);
		if( r.isNil ) { "I8THarmony: nothing to recall at %".format(n).warn; ^nil };
		r.apply;
		if( I8THarmony.post ) { ("recalled " ++ r.summary).postln };
		^r;
	}

	// regenerate the latest call with a new seed
	next { ^list.last !? {|r| r.next } }

	printOn {|stream|
		stream << "I8THarmonyHistory(" << list.size << " results: "
		<< list.collect {|r| "#" ++ r.id }.join(" ") << ")";
	}
}
