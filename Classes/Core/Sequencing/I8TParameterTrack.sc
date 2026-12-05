ParameterTrack
{

	var track;
	var <>name;
	var main;
	var <patterns;
	var <sequence;
	var <patternEvents;

	var <playing;

	var <>repeats;
	var speed;          // the speed the play routine runs at
	var pendingSpeed;   // R16: a speed set while playing, adopted on the next bar line
	var currentSpeed;
	var <>beats;

	var netAddr;

	var <sequenceInfo;
	var <newSequenceInfo;
	var <sequenceDuration;

	var currentPlayingKey;

	var routine;

	var <>pendingRestart;

	// seq-core E1 (plan PLAN-i8t-sequencer-core-2026-11-21 §2.2): the adopted sequence as arrays, the
	// anchor and a cursor. Position is a function of the clock beat b, nothing accumulates:
	//   time of event j in cycle c = anchor + (c * cycle + shuffle(pos[j])) / speed
	var <anchor;        // clock beat of step 0 of cycle 0 (kept across stop and panic: R31b resume)
	var pos;            // position of each event in the cycle, in pattern beats (before speed)
	var events;         // the events, in position order
	var <cycle;         // cycle length in pattern beats, snapped (see *snapCycle)
	var cursorC = 0, cursorJ = 0;   // the next event to fire: cycle, index
	var routineStarted = false;     // the play routine has located its cursor (it may have fired events)
	var resumeFloor;    // the time of the first event not yet fired when a play routine last ended (prEndRoutine)

	var <>shuffle;
	var <>shuffleGrid;

	// distinct error messages already warned about by the play routine
	var <triggerErrors;
	var triggerErrorsFullBar;   // bar of the last "too many distinct errors" warning

	*new{|track_,name_,main_|
		^super.new.init(track_,name_,main_);
	}
	init{|track_,name_,main_|

		track = track_;
		name = name_;
		main = main_;

		repeats = track.repeats;
		speed = track.speed;
		currentSpeed = speed;

		beats = 0;

		shuffle = 0;
		shuffleGrid = 0.5;

		patterns = IdentityDictionary.new();
		patternEvents = IdentityDictionary.new();
		sequence = List.new();

	}

	// position: start at this pattern time (go). keepAnchor: resume (R31b) with the stored anchor,
	// as if the track had kept playing. Otherwise the start (the bar line, or now) is step 0.
	play {|position, quantize, keepAnchor = false|

		// already running and no position asked for: keep it sounding and restart
		// it from step 0 exactly on the next bar line (no gap until the bar, and a
		// track that was off the bar grid, e.g. after a mid-bar go, is back on it)
		if(position.isNil and: { routine.notNil } and: { routine.state != 6 }) {
			playing = true;
			pendingRestart = true;
			^playing
		};

		playing = true;
		quantize = quantize ? main.sequencer.timeSignature.beats;

		// Stop existing routine if any (recording what it fired: E1 review LOW1, 12-05)
		this.prEndRoutine;

		// Don't start if no sequence data
		if(this.adoptSequenceInfo.not) { ^playing };
		if(keepAnchor and: { anchor.isNil }) { keepAnchor = false };

		// The routine is only a driver: it computes the next event's time from the anchor, waits
		// the difference to now (stopping at bar lines for a pending restart), and fires. No wait
		// is added to another, so there is no drift (F3 M3).
		routineStarted = false;
		routine = Routine({
			var start, next, triggerError, bar, lo;

			// B1: an anchor is the grid beat it stands for, never a float clock read. Started on
			// the bar grid (quantize > 0: play, resume, go at a bar line) the start is that bar;
			// go(t, now: true) (quantize 0) starts at the caller's logical beat. anchor = start - t.
			start = this.gridBeat(thisThread.beats, quantize);
			if(keepAnchor.not) { anchor = start - this.snapOffset(position ? 0) };
			if(keepAnchor) {
				// E1 review BLOCKER (resume only): the anchor may carry its caller's drift (a go(t)
				// from a user Routine with relative waits: -1.16e-6 after 5000 x 0.1.wait at 1e6),
				// so the step meant for this bar can lie a hair before it. An event up to
				// *resumeLateWindow before the bar is due and plays on the bar, but never one before
				// resumeFloor: every path that ends a play routine that fired events
				// (stop, a play that replaces it, and the routine ending itself) records there the
				// time of its first unfired event (prEndRoutine), and a routine that never started
				// fired nothing. So the window only reaches events no routine has played: it cannot
				// double a step. The floor also bounds locate's own 1e-6 tolerance (a step 5e-7
				// before the bar that played before the stop is not played again), and a floor
				// past the bar starts the cursor at the floor's event.
				lo = start - this.class.resumeLateWindow;
				if(resumeFloor.notNil) { lo = max(lo, resumeFloor - 1e-9) };
				if(lo > start) { this.locate(lo, 0) } { this.locate(start, start - lo) };
			} {
				this.locate(start);
			};
			routineStarted = true;
			loop {
				// the track speed may have changed since the cycle was adopted
				if(this.isPlayableCycle(cycle).not) {
					this.warnUnplayableCycle(cycle);
					this.prEndRoutine(false);
					nil.alwaysYield;
				};
				next = this.timeOf(cursorC, cursorJ);
				if(this.waitUntil(next)) {
					// a pending restart (re-seq, speed change) on a bar line: the new sequence
					// starts there from step 0. The bar is the grid value, not the float read.
					bar = this.gridBeat(thisThread.beats, main.sequencer.timeSignature.beats);
					if(this.adoptSequenceInfo.not) {
						// nothing at or after the bar fired (adopt may have changed the speed,
						// so the cursor's time no longer means what it did)
						resumeFloor = bar;
						routineStarted = false;
						routine = nil;
						nil.alwaysYield;
					};
					anchor = bar;
					this.locate(bar);
				} {
					next = events[cursorJ];
					cursorJ = cursorJ + 1;
					if(cursorJ >= pos.size) { cursorJ = 0; cursorC = cursorC + 1 };
					triggerError = this.triggerBundled(next);
					if(triggerError.notNil) { this.reportTriggerError(triggerError) };
					// the trigger ran on the guard's routine: if it replaced (go, play)
					// or stopped this track's routine, this one is no longer the
					// track's play routine and ends here
					if(routine !== thisThread) { nil.alwaysYield };
				};
			};
		}).play(main.clock, quant: quantize);

		^playing;
	}

	// R31b (SequencerTrack:resumeParameterTracks): restart on the next bar line at the position
	// the stored anchor gives there, as if the track had kept playing (a track that never played
	// starts from step 0)
	resume { ^this.play(nil, nil, true) }

	// on resume, an event this many beats before the resume bar line still plays (on the bar).
	// Far above a drifted caller's error (about 1e-6 at beat 1e6), far below a step (1e-4 beats is
	// 50 microseconds at 120 BPM)
	*resumeLateWindow { ^1e-4 }

	// ---- E1 arithmetic (no clock; FA-4 tests it alone)

	// the cycle, snapped to the nearest fraction with a denominator up to 10,000 when within 1e-9
	// of it: 6 x 1/6 sums to 0.99999999999999989 and 3 x "1:1/3" to 0.99999999999999001 (F3 M1)
	*snapCycle {|duration|
		var frac, snapped;
		if(duration.isNumber.not or: { duration.isNaN } or: { duration.abs == inf } or: { duration <= 0 }) { ^duration };
		frac = duration.asFraction(10000, false);
		snapped = frac[0] / frac[1];
		^if((snapped - duration).abs < 1e-9, { snapped }, { duration })
	}

	// lay out an Order of events (key = position) with the cycle length
	prLayout {|info, duration|
		pos = info.indices.asArray;
		events = info.array.asArray;
		cycle = this.class.snapCycle(duration);
		cursorC = 0; cursorJ = 0;
	}

	// PRIVATE, for tests only (I8TSeqTestBareTrack): set the anchor without playing
	prSetAnchor {|beat| anchor = beat }

	// the clock beat of event j in cycle c
	timeOf {|c, j| ^anchor + (((c * cycle) + this.applyShuffle(pos[j])) / speed) }

	// point the cursor at the first event whose time is at or after b - tolerance beats (default
	// 1e-6, plan §2.2; a resume passes its late window, bounded by resumeFloor); answers [c, j]
	locate {|b, tolerance = 1e-6|
		var x, tol = tolerance * speed, c, r, j;
		if(pos.isNil or: { pos.size == 0 } or: { anchor.isNil }) { ^[cursorC, cursorJ] };
		x = (b - anchor) * speed;
		c = ((x + tol) / cycle).floor;
		r = x - (c * cycle);
		j = pos.detectIndex {|p| this.applyShuffle(p) >= (r - tol) };
		if(j.isNil) { c = c + 1; j = 0 };
		cursorC = c; cursorJ = j;
		^[c, j]
	}

	// a start offset (go(t)) a rounding error away from a step or a cycle boundary is that step:
	// go(1 + 5e-15, now) plays step 2 with its next step exactly a beat later (S24e)
	snapOffset {|t|
		var x, c, r, j;
		if(pos.isNil or: { pos.size == 0 } or: { cycle.isNil }) { ^t };
		x = t * speed;
		c = ((x + 1e-9) / cycle).floor;
		r = x - (c * cycle);
		j = pos.detectIndex {|p| (p - r).abs < 1e-9 };
		if(j.notNil) { ^((c * cycle) + pos[j]) / speed };
		if((cycle - r).abs < 1e-9) { ^((c + 1) * cycle) / speed };
		^t
	}

	// Warn once per distinct error message (the routine would otherwise warn on every event).
	// Run the instrument's trigger for one event and send what it sent as one bundle at
	// server.latency: what server.makeBundle(latency, { trigger }) sends, made safe for the
	// play routine. Returns the error, or nil.
	// - The trigger runs under I8TGuard, not try: sclang 3.13's try leaks stack slots for
	//   errors thrown with operands pending and crashes sclang after ~100 of them
	//   (upstream #232). A trigger that throws sends nothing for that event (as
	//   makeBundle discards its bundle on error: no s_new without its gate-off).
	//   A trigger that waits or yields is stopped and reported; what it sent
	//   before the wait is sent.
	// - server.addr is always restored afterwards, so a trigger stopped inside its own
	//   server.bind cannot leave the server bundling and swallow every later send.
	// - A server.sync inside the trigger would make closing the bundle wait for /synced in
	//   the play routine (and leave server.addr bundling while it waits): the bundle's
	//   messages are sent without the sync instead, and it is reported.
	triggerBundled {|event|
		var server = main.server, realAddr, bundleAddr, bundle, error, synced;
		// a stand-in server that only has makeBundle (e.g. the harmony tests' stub)
		if( server.isKindOf(Server).not ) {
			server.makeBundle(server.latency, {
				error = I8TGuard.run({ track.instrument.trigger(name, event) })[1];
			});
			^error
		};
		realAddr = server.addr;
		server.openBundle;
		bundleAddr = server.addr;
		error = I8TGuard.run({ track.instrument.trigger(name, event) })[1];
		// normally the trigger's bundle is still the open one: close it without sending
		// (restores server.addr); otherwise put the real address back by hand
		if( server.addr === bundleAddr, { server.closeBundle(false) }, { server.addr = realAddr });
		bundle = bundleAddr.bundle ? [];
		synced = bundle.any({|item| item[0] === \syncFlag });
		if(synced) {
			bundle = bundle.collect({|item| if(item[0] === \syncFlag, { item[1] ? [] }, { [item] }) }).flatten(1);
			error = error ? Error("server.sync inside a trigger is not supported; the event was sent without waiting");
		};
		// thrown (not a wait/yield stopped by the guard): discard the event's bundle
		if( error.notNil and: { error.isKindOf(I8TGuardYielded).not } and: { synced.not } ) {
			^error
		};
		realAddr.sendClumpedBundles(server.latency, *bundle);
		^error
	}

	// At most 16 distinct messages are stored (bounded over a long set); once full,
	// new messages are not stored and are warned at most once per bar.
	reportTriggerError {|error|
		var message = if(error.respondsTo(\errorString), { error.errorString }, { error.asString });
		var bar;
		if(triggerErrors.isNil) { triggerErrors = Set.new };
		if(triggerErrors.includes(message)) { ^this };
		if(triggerErrors.size < 16) {
			triggerErrors.add(message);
			("ParameterTrack %.%: trigger failed, event skipped (further identical errors are not reported): %"
				.format(track.name, name, message)).warn;
		} {
			bar = (thisThread.beats / main.sequencer.timeSignature.beats).floor;
			if(triggerErrorsFullBar != bar) {
				triggerErrorsFullBar = bar;
				("ParameterTrack %.%: trigger failed, event skipped (too many distinct errors, reporting at most once per bar): %"
					.format(track.name, name, message)).warn;
			};
		};
	}

	// R16: a speed change while the play routine runs applies on the next bar line, from step 0
	// (through pendingRestart, like a pattern change); otherwise at once.
	// R31c: speed returns the speed playing now; pendingSpeed returns the latest speed asked for
	// (the pending one until the bar line, else the current one), so relative changes
	// (group speed: pendingSpeed * ratio) compose within a bar.
	speed { ^speed }
	pendingSpeed { ^pendingSpeed ? speed }
	speed_ {|newSpeed|
		if( routine.notNil and: { routine.state != 6 }, {
			pendingSpeed = newSpeed;
			pendingRestart = true;
		}, {
			speed = newSpeed;
			pendingSpeed = nil;
		});
	}

	// Take over the latest sequence data (and a pending speed) for playback.
	// Returns false when there is nothing playable.
	adoptSequenceInfo {
		pendingRestart = false;
		if(pendingSpeed.notNil) { speed = pendingSpeed; pendingSpeed = nil };
		if(newSequenceInfo.isNil) { ^false };
		if(newSequenceInfo.size == 0) { ^false };
		if(sequenceDuration.isNil) { ^false };
		if(this.isPlayableCycle(sequenceDuration).not) {
			this.warnUnplayableCycle(sequenceDuration);
			^false
		};
		this.prLayout(newSequenceInfo, sequenceDuration);
		^true
	}

	// A cycle shorter than 1e-3 beats (after speed) or not finite would make the
	// play routine spin forever without letting the clock advance.
	isPlayableCycle {|duration|
		var beats;
		if(duration.isNumber.not or: { speed.isNumber.not }) { ^false };
		beats = duration / speed;
		^(beats.isNaN.not and: { beats != inf } and: { beats >= 1e-3 })
	}

	warnUnplayableCycle {|duration|
		("ParameterTrack %.%: cycle of % beats at speed % is not playable (must be finite and at least 0.001 beats); track silenced"
			.format(track.name, name, duration, speed)).warn;
	}

	// an event duration the sequence can be built from
	isValidDuration {|duration|
		^(duration.isNumber and: { duration.isNaN.not } and: { duration != inf } and: { duration >= 0 })
	}

	// Wait until clock beat `target` (must be called from the play routine), stepping through
	// bar lines. Returns true as soon as a bar line is reached with a pending restart, so the new
	// sequence starts exactly on the bar; false at the target (or at once if it is past).
	waitUntil {|target|
		var barLength = main.sequencer.timeSignature.beats;
		var tolerance = 1e-6;
		var now, nextBar;

		loop {
			now = thisThread.beats;
			if((pendingRestart == true) && (((now / barLength).round * barLength - now).abs < tolerance)) {
				^true
			};
			if(now >= (target - tolerance)) { ^false };
			nextBar = (((now + tolerance) / barLength).floor + 1) * barLength;
			(min(target, nextBar) - now).wait;
		};
	}

	// B1: the grid beat `beats` stands for: the nearest multiple of `grid` (whole grid steps x grid)
	// when within 1e-6 of it (the bar-line tolerance of waitUntil), else `beats` unchanged
	// (grid 0 = no grid: go(t, now: true) from an arbitrary function)
	gridBeat {|beats, grid|
		var n;
		if(grid.isNil or: { grid <= 0 }) { ^beats };
		n = (beats / grid).round;
		^if((n * grid - beats).abs < 1e-6, { n * grid }, { beats })
	}

	stop {|position|
		playing = false;
		this.prEndRoutine;
		^playing;
	}

	// End the play routine (stop it unless it is ending itself) and record resume's lower bound:
	// every event it fired is before the cursor's event. A routine that never started fired
	// nothing, and an earlier floor still holds. Every path that ends or replaces a play routine
	// comes here (stop, go through stop, play, the routine's unplayable-cycle exit) or sets the
	// floor itself (the routine's bar-line exit when adopting fails: re-seq to empty, clear).
	prEndRoutine {|stopIt = true|
		var t;
		if(routine.isNil) { ^this };
		if(routineStarted and: { anchor.notNil } and: { pos.notNil } and: { pos.size > 0 }) {
			t = this.timeOf(cursorC, cursorJ);
			// (an unplayable speed can make it inf or nan: then the earlier floor holds)
			if(t.isNaN.not and: { t.abs != inf }) { resumeFloor = t };
		};
		routineStarted = false;
		if(stopIt) { routine.stop };
		routine = nil;
	}

	go {|time|
		if(time.isNil) { time = 0 };
		beats = time;
		if(playing == true) {
			// Restart routine at new position: now, or on the coming bar line when called
			// from a Sequencer:atNextBar function (which runs just before the bar, R9)
			this.stop;
			playing = true;
			this.play(time, if( main.sequencer.inBarLead == true, { main.sequencer.timeSignature.beats }, { 0 }));
		};
	}

	addPattern {|key,pattern,play_parameters,test|

		var eventName;
		var newKey;
		var newPatternEvent;

		var isKeyValid;


		if(key.isKindOf(Integer), {
			var largest = 0;

			patterns.keys.do({|k| if( k > largest) { largest = k; }; });

			if( key > (largest+1),  {
				isKeyValid = false;
				("Invalid key: keys must be sequential. Next valid key is: "++(largest+1)).warn;

			}, {
				isKeyValid = true;
			});

		}, {
			"Invalid key: key must be a number".warn;
			key = nil;
		});


		if( isKeyValid == true, {

			if( key == nil, {

				var found = -1;
				block{|break|
					patterns.keysValuesDo({|key_,item|
						if( (
							item.isKindOf(I8TPattern) && pattern.isKindOf(I8TPattern)
						), {

							if( item.pattern == pattern.pattern, {
								found = key_;
								break.value;
							});

						});
					});
				};

				if( found >= 0, {
					if( patterns[found] != nil, {
						key = found;
					});
				}, {
					key = patterns.size;
				});


			});


			eventName = (
				"pattern-" ++
				track.name ++ "-" ++
				name.asString ++ "-" ++
				key.asString
			).toLower;

			if( pattern.isKindOf(I8TPattern), {

				newPatternEvent = PatternEvent.new( pattern, eventName);

			}, {

				newPatternEvent = PatternEvent.new( I8TPattern(pattern), eventName);

			});


			if( play_parameters.isArray, {
				var paramDict = play_parameters.asDict;
				newPatternEvent.parameters[\repeat] = paramDict[\repeat];
				newPatternEvent.parameters[\speed] = paramDict[\speed];
				newPatternEvent.parameters[\waitBefore] = paramDict[\waitBefore];
			});

			if(patternEvents[key]==nil,{
				patternEvents[key] = List.new;
			});

			newPatternEvent.time=key;


			if( test.isNil || (test.asSymbol != \test) ) {

				// one pattern event per key (re-running a key replaces it), and the
				// sequence follows key order. (It used to be indexed by position,
				// which no longer matched the keys after a removal.)
				patternEvents[key] = List[ newPatternEvent ];
				patterns[ key ] = pattern;

				sequence = List.newFrom(
					patternEvents.keys.asArray.sort.collect({|k| patternEvents[k].last }).reject(_.isNil)
				);


				this.updateSequenceInfo();

			};

			^newPatternEvent;

		});

		"Pattern not added".warn;


	}

	removePattern {|key|

		var eventKey;
		if(key.isKindOf(I8TPattern),{
			var pattern;
			var k;

			pattern = key;
			k = this.findArray( pattern );

			if( patterns[k] != nil, {

				this.removePatternEvents(k);

				if( patternEvents[k].size <= 0, {
					patterns[k] = nil;
					patternEvents[k] = nil;
				});

			});

		},{
			if( key.isKindOf(Integer) || key.isKindOf(Symbol), {
				eventKey = key;
				patterns[key] = nil;
// ["rmvpatternEvents",name,key].postln;
				this.removePatternEvents(key);

			})
		});

		this.updateSequenceInfo();

	}


	removePatterns {|pattern|

		if(pattern.isKindOf(I8TPattern),{
			patterns.do({|p,k|
				if(p==k,{
					patterns[k] = nil;
						this.removePatternEvents(k);
					})
			});
		});

		this.updateSequenceInfo();

	}

	clear {

		// (removing pattern by pattern while iterating `patterns` skipped entries,
		// and the sequence info was never rebuilt: the last pattern kept playing)
		patterns = IdentityDictionary.new;
		patternEvents = IdentityDictionary.new;
		sequence = List.new;

		// a playing track goes quiet at the next bar; a later seq revives it
		this.updateSequenceInfo;

	}



	getPattern{|key|

		if( key.isArray, {
			^patterns[patterns.findKey( key )];
		}, {
			^patterns[key]
		});
	}

	getPatterns{
		^patterns

	}

	setPattern{|key,play_parameters,pattern|
		// this.removePattern(pattern);
		// this.seq(pattern,play_parameters);
	}

	removePatternEvents {|key|

		patternEvents[key].do({|pattEvent|

			var seqindex;


			sequence.reverseDo({|se,si|

				if( se == pattEvent, {
					seqindex = (sequence.size-1)-si;
				});
			});

			if(seqindex.notNil, {

				if(sequence[seqindex].notNil, {
					sequence.removeAt(seqindex);
				});
			});

		});

		// the key has no pattern event any more (addPattern rebuilds the sequence from these)
		patternEvents.removeAt(key);
	}

	totalBeats {

		var totalBeatsInSeq = 0;

		sequence.do({|e|

			var seRepeats;
			var seSpeed;

			if( e.parameters[\repeat] == nil, {
				seRepeats = track.sequencer.repeat;
			}, {
				seRepeats = e.parameters[\repeat];
			});

			if( e.parameters[\speed] == nil, {
				seSpeed = track.sequencer.speed;
			}, {
				seSpeed = e.parameters[\speed];
			});

			totalBeatsInSeq = totalBeatsInSeq + (e.pattern.pattern.size * ( seRepeats ));
			totalBeatsInSeq = totalBeatsInSeq.max(1);
			// totalBeatsInSeq = totalBeatsInSeq + (e.pattern.pattern.size * ( seRepeats / seSpeed ));

		});

		^totalBeatsInSeq;

	}


	getScaledDuration {| event, patternEvent |

		var patternSpeed = patternEvent.parameters[\speed];
		var duration = event.duration;

		if( patternSpeed.isNil ) { patternSpeed = 1 };
		if( duration.isNil ) { duration = 1 };

		^(duration / patternSpeed)

	}

	applyShuffle {|beatPosition|
		var pairLen, pairStart, posInPair, tolerance;
		if(shuffle <= 0) { ^beatPosition };

		pairLen = shuffleGrid * 2;
		pairStart = (beatPosition / pairLen).floor * pairLen;
		posInPair = beatPosition - pairStart;
		tolerance = shuffleGrid * 0.1;

		// second half of each pair: piecewise warp, so the off-beat moves by
		// shuffle * grid (as before) and the rest of the half is compressed to
		// end on the next pair. (A plain shift carried events past the next one.)
		// E1 review LOW1: never past the cycle end (7 steps of 0.25 with shuffle 0.8 put step 7 at
		// 1.9 of a 1.75 cycle, after the next downbeat, which then came late with it)
		if(posInPair >= (shuffleGrid - tolerance)) {
			^min(pairStart + (shuffleGrid * (1 + shuffle)) + ((posInPair - shuffleGrid) * (1 - shuffle)), cycle ? inf)
		};
		^beatPosition
	}

	updateSequenceInfo {

		var totalSequenceEventBeats;
		var totalSequenceDurations;
		var skippedEvents = 0;

		newSequenceInfo = Order.new;

		totalSequenceEventBeats = 0;
		totalSequenceDurations = 0;

		sequenceInfo = Order.new;

		sequence.do({|patternEvent, key|

			var numBeats;
			var repetitions;

			var totalSequenceEventDurations = 0;

			repetitions = track.sequencer.repeat.max(1);

			if( patternEvent.pattern.pattern.isArray, {

				if( patternEvent.parameters.isKindOf(Dictionary), {
					if( patternEvent.parameters[\repeat] != nil, {
						repetitions = patternEvent.parameters[\repeat];
					});
				});

				numBeats = patternEvent.pattern.pattern.size * repetitions;

				// sequenceInfo[ totalSequenceEventBeats ] = patternEvent.pattern;

				patternEvent.pattern.pattern.do({|event|

					var duration = this.getScaledDuration(event,patternEvent);
					// negative or non-finite durations are skipped (they would hang or garble the cycle)
					if( this.isValidDuration(duration), {
						totalSequenceEventDurations = totalSequenceEventDurations  + duration;
					}, {
						skippedEvents = skippedEvents + 1;
					});

				});


				repetitions.do({|index|
					var repetitionStart = totalSequenceDurations + (totalSequenceEventDurations * index);

					var lastEventMoment = 0;


					patternEvent.pattern.pattern.do({|event|

						var modifiedEvent = event.copy;
						var eventMoment = repetitionStart + lastEventMoment;

						modifiedEvent.duration = this.getScaledDuration(event,patternEvent);
						modifiedEvent.key = key;

						// modifiedEvent.durationModified = true;

						// this.getScaledDuration(event,patternEvent);

						if( this.isValidDuration(modifiedEvent.duration) ) {

							newSequenceInfo[ eventMoment ] = modifiedEvent;

							lastEventMoment = lastEventMoment + modifiedEvent.duration;

						};

					});

				});

				totalSequenceDurations = totalSequenceDurations + (totalSequenceEventDurations * repetitions);

				sequenceDuration = totalSequenceDurations;

				totalSequenceEventBeats = totalSequenceEventBeats + numBeats;

			});



		});

		if( skippedEvents > 0 ) {
			("ParameterTrack %.%: skipped % event(s) with a negative or non-finite duration"
				.format(track.name, name, skippedEvents)).warn;
		};

		// If currently playing, the routine swaps to the new data on the
		// next bar line (see waitUntil). If playing but idle (no data
		// before) or its routine died, start it now, quantized to the bar.
		// (state 6 = done; a routine still waiting for its first bar is state 0)
		if(playing == true) {
			if(routine.isNil or: { routine.state == 6 }, { this.play }, { pendingRestart = true });
		};

	}

	showSequenceInfo {

		Task.new({

			1.wait;

			1.wait;

			newSequenceInfo.do({|event,index|
				["newSequenceInfo", index, newSequenceInfo[ index ]].postln;
				0.1.wait;
			});

		}).play;
	}

	findArray{|pattern|
		var i;
		block{|break|
			patterns.keysValuesDo({|k,v|
				if( v.pattern == pattern.pattern, {
					i = k;
					break.value;
				});
			})
		}
		^i;
	}


	calculateSyncOffset{|a,b|

		var dA,dB;

		dA=a.collect({|item|if(item.duration.notNil, {item.duration}, {1})}).sum;
		dB=b.collect({|item|if(item.duration.notNil, {item.duration}, {1})}).sum;

		^(dA - dB);

	}

}
