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
	var activeSequenceInfo;
	var activeSequenceDuration;

	var <>pendingRestart;
	var cycleOrigin;    // R31b: clock beat where the playing sequence was at step 0 (for resume)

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

	play {|position, quantize|
		var startBeat;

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

		// Stop existing routine if any
		if(routine.notNil) { routine.stop; routine = nil };

		// Don't start if no sequence data
		if(this.adoptSequenceInfo.not) { ^playing };

		// review 11-21 (R9a/Q12): every start position is snapped to the track's step grid, so
		// an origin from a drifted caller (go from another track's trigger) is grid-derived too
		startBeat = this.snapToStep(position ? 0);

		routine = Routine({
			var previousBeatPos, previousShuffledPos, waitBeats, remainingBeats;
			var cycleSequenceInfo, cycleDuration;
			var shuffledPos;
			var restart;
			var triggerError;

			// B1 (review 11-21): an origin is the grid beat it stands for, never a float clock
			// read. Started on the bar grid (quantize > 0: play, resume, go at a bar line), the
			// start is that bar: whole bars x quantize. go(t, now: true) (quantize 0) has no grid:
			// its origin is the caller's beat minus a start already snapped to a step (snapToStep).
			// Then, as the seq-core plan, anchor = B - t.
			cycleOrigin = this.gridBeat(thisThread.beats, quantize) - startBeat;
			loop {
				// Snapshot sequence data for this cycle. Hot-swapped data
				// (pendingRestart) is only adopted on the next bar line.
				cycleSequenceInfo = activeSequenceInfo;
				cycleDuration = activeSequenceDuration;
				restart = false;

				// the track speed may have changed since the cycle was adopted
				if(this.isPlayableCycle(cycleDuration).not) {
					this.warnUnplayableCycle(cycleDuration);
					routine = nil;
					nil.alwaysYield;
				};

				// a start position beyond the cycle wraps around it. The cycle length is a float
				// sum of step durations (6 x 1/6 = 0.99999999999999989) and a resume position
				// (positionAt) carries clock drift: the position is snapped to its step, and the
				// cycle end is step 0 (audit 2026-11-21 M1, S22; review 11-21 R9a)
				previousBeatPos = this.nearestStep((startBeat * speed) % cycleDuration, cycleSequenceInfo, cycleDuration);
				if(previousBeatPos >= cycleDuration) { previousBeatPos = 0 };
				previousShuffledPos = this.applyShuffle(previousBeatPos);

				block {|break|
					cycleSequenceInfo.do {|event, beatPosition|
						shuffledPos = this.applyShuffle(beatPosition);

						// events before the start position (go/position) are skipped
						// without moving the reference point. Defence in depth (B1): a step whose
						// position is less than positionWindow before the start is float error,
						// not an earlier step: it plays now. The window compares positions (it is
						// not applied to the wait, which / speed would rescale it)
						if((shuffledPos - previousShuffledPos) >= this.positionWindow.neg) {
							waitBeats = (shuffledPos - previousShuffledPos).max(0) / speed;
							if(this.waitOrRestart(waitBeats)) { restart = true; break.value };
							triggerError = this.triggerBundled(event);
							if(triggerError.notNil) { this.reportTriggerError(triggerError) };
							// the trigger ran on the guard's routine: if it replaced (go, play)
							// or stopped this track's routine, this one is no longer the
							// track's play routine and ends here
							if(routine !== thisThread) { nil.alwaysYield };
							// a step played inside the window played at the start position: the
							// reference stays there, so the next steps keep the cycle's grid
							previousBeatPos = max(previousBeatPos, beatPosition);
							previousShuffledPos = max(previousShuffledPos, shuffledPos);
						};
					};

					// Wait remaining time to complete the cycle
					remainingBeats = (cycleDuration - previousShuffledPos) / speed;
					if(this.waitOrRestart(remainingBeats.max(0))) { restart = true };
				};

				startBeat = 0;

				if(restart) {
					// waitOrRestart returned true on a bar line: the origin is that bar beat
					// (bar count x bar length), not thisThread.beats, which after 1/3- or
					// 1/speed-steps is ~1e-14 early and put resume a hair past a step (B1)
					cycleOrigin = this.gridBeat(thisThread.beats, main.sequencer.timeSignature.beats);
					if(this.adoptSequenceInfo.not) {
						routine = nil;
						nil.alwaysYield;
					};
				};
			};
		}).play(main.clock, quant: quantize);

		^playing;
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
		activeSequenceInfo = newSequenceInfo;
		activeSequenceDuration = sequenceDuration;
		^true
	}

	// A cycle shorter than 1e-3 beats (after speed) or not finite would make the
	// play routine spin forever without letting the clock advance.
	isPlayableCycle {|duration|
		var cycle;
		if(duration.isNumber.not or: { speed.isNumber.not }) { ^false };
		cycle = duration / speed;
		^(cycle.isNaN.not and: { cycle != inf } and: { cycle >= 1e-3 })
	}

	warnUnplayableCycle {|duration|
		("ParameterTrack %.%: cycle of % beats at speed % is not playable (must be finite and at least 0.001 beats); track silenced"
			.format(track.name, name, duration, speed)).warn;
	}

	// an event duration the sequence can be built from
	isValidDuration {|duration|
		^(duration.isNumber and: { duration.isNaN.not } and: { duration != inf } and: { duration >= 0 })
	}

	// Wait 'beats' (must be called from the play routine), stepping through
	// bar lines. Returns true as soon as a bar line is reached with a
	// pending restart, so the new sequence starts exactly on the bar.
	waitOrRestart {|beats|
		var barLength = main.sequencer.timeSignature.beats;
		var target = thisThread.beats + beats;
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
	// when within 1e-6 of it (the bar-line tolerance of waitOrRestart), else `beats` unchanged
	// (grid 0 = no grid: go(t, now: true) from an arbitrary function)
	gridBeat {|beats, grid|
		var n;
		if(grid.isNil or: { grid <= 0 }) { ^beats };
		n = (beats / grid).round;
		^if((n * grid - beats).abs < 1e-6, { n * grid }, { beats })
	}

	// B1 / review 11-21: the float window, in beats, for a value computed from clock beat `beats`.
	// The origins are on the grid (gridBeat; go(t, now) is the caller's logical beat), so what is
	// left is rounding: a few ulps of the beat (one ulp is 2.2e-16 x |beat|) plus the rounding of
	// a cycle's float sum of step durations. 1e-14 x |beat| is ~45 ulps: it covers that and stays
	// a rounding error at any beat (2e-9 at beat 2e5). It was 1e-9 x |beat| (2e-4 at beat 2e5),
	// wide enough to replay a real step 1e-4 beats in the past (S24 E1/E4).
	*beatEpsilon {|beats| ^1e-14 * max(1, beats.abs) }

	// review 11-21 (R9a/Q12): a cycle position within 1e-6 beats (the bar-line tolerance) of a
	// step position, of 0 or of the cycle end is that step. A go from another track's trigger
	// carries that track's clock drift (-2.3e-7 after 1000 beats at beat 1e6, measured by the
	// review), far wider than beatEpsilon: snapping the start, not widening the window, keeps
	// both the ulp window and the step. A deliberate offset (go(0.0001)) is far wider than 1e-6.
	nearestStep {|pos, info, cycle|
		var tol = 1e-6 * speed;
		if(pos < tol) { ^0 };
		if((cycle - pos) < tol) { ^cycle };
		^(info.indices.detect({|s| (s - pos).abs < tol }) ? pos)
	}

	// a start beat (beats from step 0) moved onto the step it is within 1e-6 beats of
	snapToStep {|beats|
		var pos = (beats * speed) % activeSequenceDuration;
		^beats + ((this.nearestStep(pos, activeSequenceInfo, activeSequenceDuration) - pos) / speed)
	}

	// the window in cycle positions (beats x speed): a beat error grows by speed in positions
	positionWindow { ^this.class.beatEpsilon(thisThread.beats) * max(1, speed) }

	// R31b (Sequencer:resume): the position this track would be at on clock beat `at` had it kept
	// playing since it last started, or nil if it never played
	positionAt {|at| ^cycleOrigin !? {|origin| at - origin } }

	stop {|position|
		playing = false;
		if(routine.notNil) { routine.stop; routine = nil };
		^playing;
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
		if(posInPair >= (shuffleGrid - tolerance)) {
			^(pairStart + (shuffleGrid * (1 + shuffle)) + ((posInPair - shuffleGrid) * (1 - shuffle)))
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
		// next bar line (see waitOrRestart). If playing but idle (no data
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
