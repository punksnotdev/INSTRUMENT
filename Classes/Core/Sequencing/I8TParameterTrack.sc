ParameterTrack
{
	classvar serials = 0;

	var track;
	var <>name;
	var main;
	var <patterns;
	var <sequence;
	var <patternEvents;

	// seq-core E2: a request (play, stop, go, speed, a re-seq) only changes this state; the
	// sequencer's I8TTimeline (I8TTimeline.sc) fires the events at their times
	var <state = \stopped;   // \stopped, \playing or \held (by a panic, Sequencer:panic)
	var <serial;             // creation order: the order of tracks within one instant (D8)
	var silent = true;       // playing, but nothing to play (no data, or a cycle that cannot play)
	var located = false;     // the cursor points into the adopted layout (events from it may have fired)
	var pendingAt;           // the beat a pending change is aimed at (stamped when asked, I8), or nil
	var pendingMode;         // \start (anchor = at - offset), \resume (anchor kept), \restart (adopt, anchor = at)
	var pendingOffset;       // \start: the go offset
	var startedAt;           // the beat of the last start applied, until the track fires an event
	var soundingName, sounding;   // isSounding, cached for `name`

	var <>repeats;
	var speed;          // the speed in force since the anchor
	var pendingSpeed;   // R16: a speed set while playing, adopted on the next bar line
	var currentSpeed;
	var <>beats;

	var netAddr;

	var <sequenceInfo;
	var <newSequenceInfo;
	var <sequenceDuration;

	var currentPlayingKey;

	// Compatibility: TestI8TApiFixes:32 and crashHarness.scd:84/347 read slotAt(\routine) and call a
	// track alive when it is not nil and its state is not 6. Since E2 a track has no routine: the slot
	// holds a Routine that is never played (standIn) while the track plays and has something to
	// play, nil otherwise.
	var routine, standIn;

	// seq-core E1 (plan PLAN-i8t-sequencer-core-2026-11-21 §2.2): the adopted sequence as arrays, the
	// anchor and a cursor. Position is a function of the clock beat b, nothing accumulates:
	//   time of event j in cycle c = anchor + (c * cycle + shuffle(pos[j])) / speed
	var <anchor;        // clock beat of step 0 of cycle 0 (kept across stop and panic: R31b resume)
	var pos;            // position of each event in the cycle, in pattern beats (before speed)
	var events;         // the events, in position order
	var <cycle;         // cycle length in pattern beats, snapped (see *snapCycle)
	var cursorC = 0, cursorJ = 0;   // the next event to fire: cycle, index
	var resumeFloor;    // resume's lower bound: just after the last event the track fired (prFireNext)
	// E7b (the step hook's slot fields): per slot of the sequence (index = event.key), [patternEvent,
	// start, repetition length, repetitions] in pattern beats; built with newSequenceInfo, adopted with it
	var newSlots, slots;

	var <>shuffle;
	var <>shuffleGrid;

	// distinct error messages already warned about by the track
	var <triggerErrors;
	var triggerErrorsFullBar;   // bar of the last "too many distinct errors" warning

	*new{|track_,name_,main_|
		^super.new.init(track_,name_,main_);
	}
	init{|track_,name_,main_|

		track = track_;
		name = name_;
		main = main_;
		serials = serials + 1; serial = serials;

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

	// \trigger, \note, \degree, \chord, with or without @n: the notes of an instant (phase 4); any other
	// parameter is a parameter step (phase 3), heard by the notes of its beat (R42)
	*isSoundingName {|n|
		^#[\trigger, \note, \degree, \chord].includes(n.asString.split($@).first.asSymbol)
	}
	isSounding {
		if(soundingName !== name) { soundingName = name; sounding = this.class.isSoundingName(name) };
		^sounding
	}

	playing { ^state == \playing }
	// "instrument.parameter", for warnings
	label { ^"%.%".format(track.tryPerform(\name), name) }
	// R16: a re-seq or speed change waiting for its bar line
	pendingRestart { ^pendingMode == \restart }

	timeline { ^main.sequencer.timeline }

	// position: start at this pattern time (go). keepAnchor: resume (R31b) with the stored anchor,
	// as if the track had kept playing. Otherwise the start (the bar line, or now) is step 0.
	// quantize: 0 = start now, else on the first multiple of it at or after now (default: the bar).
	// A start on a later beat is a pending change aimed at that beat (I8).
	play {|position, quantize, keepAnchor = false|
		var now, start, mode, landAt, landMode, landOffset;

		// already playing and no position asked for: keep it sounding and restart it from step 0
		// on the next bar line (no gap until the bar, and a track that was off the bar grid, e.g.
		// after a mid-bar go, is back on it)
		if(position.isNil and: { state == \playing } and: { silent.not }) {
			this.prRequestRestart;
			^true
		};

		// D3 (plan §8, R56; E1 review MED1): a change that was pending at the panic lands, on
		// resume, as if it had: on the bar it was aimed at
		if(keepAnchor and: { pendingAt.notNil } and: { pendingMode != \resume }) {
			landAt = pendingAt; landMode = pendingMode; landOffset = pendingOffset;
		};

		located = false;
		this.prClearPending;
		state = \playing;
		quantize = quantize ? main.sequencer.timeSignature.beats;

		// Don't start if no sequence data
		if(this.adoptSequenceInfo.not) { this.prSetSilent(true); ^true };
		if(landAt.notNil) {
			// (resumeFloor needs no change: every event fired was fired before the panic, before landAt)
			anchor = if(landMode == \start, { landAt - this.snapOffset(landOffset ? 0) }, { landAt });
		};
		if(keepAnchor and: { anchor.isNil }) { keepAnchor = false };
		mode = if(keepAnchor, \resume, \start);

		// B1: an anchor is the grid beat it stands for, never a float clock read. On the bar grid
		// (quantize > 0: play, resume, go at a bar line) the start is that grid beat; go(t, now: true)
		// (quantize 0) starts at the caller's logical beat. anchor = start - t.
		now = this.timeline.now;
		start = case
			{ quantize <= 0 } { now }
			{ quantize == main.sequencer.timeSignature.beats } { this.timeline.meter.barAtOrAfter(now) }
			{ true } { (now / quantize).ceil * quantize };
		this.prSetSilent(false);
		if(start <= now, {
			this.prApplyStart(start, mode, position);
		}, {
			pendingAt = start; pendingMode = mode; pendingOffset = position;
		});
		if(silent.not) { this.timeline.add(this) };
		^true
	}

	// R31b (SequencerTrack:resumeParameterTracks): restart on the next bar line at the position
	// the stored anchor gives there, as if the track had kept playing. D3: a start still pending at
	// the panic (a track that never played) lands on the bar it was aimed at, so the track resumes as
	// if it had started there (seq at 0.5, panic at 1.3, resume at 6.2: '2' of '1 2 3' on 8, S28).
	// Only a track with no anchor at all (it never had data) starts from step 0 on the resume bar.
	resume { ^this.play(nil, nil, true) }

	// on resume, an event this many beats before the resume bar line still plays (on the bar).
	// Far above a drifted caller's error (about 1e-6 at beat 1e6), far below a step (1e-4 beats is
	// 50 microseconds at 120 BPM)
	*resumeLateWindow { ^1e-4 }

	// a re-seq or speed change while playing: adopt it on the target bar, from step 0 (R16). A start
	// still pending on its bar line becomes this restart (the restart adopts there and anchors there).
	prRequestRestart {
		var target = this.timeline.targetBar;
		// asked at the very beat the track started, before it played anything there (seq then
		// .speed(6) in one go): the change applies to that start, as a routine waiting for the bar did
		if(located and: { startedAt.notNil } and: { (startedAt - this.timeline.now).abs < I8TTimeline.eps }) { target = startedAt };
		pendingAt = if(pendingAt.isNil, { target }, { min(pendingAt, target) });
		pendingMode = \restart; pendingOffset = nil;
		this.timeline.changed(this);
	}

	// setTimeSignature (I8TTimeline:reaim): a pending restart moves to the new target bar
	prReaim {|target| if(pendingMode == \restart) { pendingAt = target } }

	prClearPending { pendingAt = nil; pendingMode = nil; pendingOffset = nil }

	prSetSilent {|bool|
		silent = bool;
		if(bool) { located = false; if(main.notNil) { this.timeline.remove(this) } };
		this.prUpdateStandIn;
	}

	prUpdateStandIn {
		routine = if((state == \playing) and: { silent.not }, {
			if(standIn.isNil or: { standIn.state == 6 }) { standIn = Routine({}) };
			standIn
		}, { nil });
	}

	// the clock beat of the next thing this track does (a pending change or its next event), or nil
	nextTime {
		var n;
		if(state != \playing) { ^nil };
		if(pendingAt.notNil and: { pendingMode != \restart }) { ^pendingAt };
		if(silent.not and: { located }) { n = this.timeOf(cursorC, cursorJ) };
		if(pendingAt.notNil and: { n.isNil or: { pendingAt < n } }) { ^pendingAt };
		^n
	}

	// phase 3 (I8TTimeline): adopt the pending change if it is aimed at t. Answers whether it did.
	prAdoptDue {|t|
		if((state != \playing) or: { pendingAt.isNil } or: { pendingAt > (t + I8TTimeline.eps) }) { ^false };
		this.prApplyPending;
		^true
	}

	prApplyPending {
		var at = pendingAt, mode = pendingMode, offset = pendingOffset;
		this.prClearPending;
		// a re-seq or speed change lands: the new sequence starts here from step 0 (R16)
		if((mode == \restart) and: { this.adoptSequenceInfo.not }) {
			// (resumeFloor stays just after the last event fired, before the bar: S30c)
			this.prSetSilent(true);
			^this
		};
		this.prApplyStart(at, mode, offset);
	}

	// the track starts at beat `at`: set the anchor by mode, then point the cursor there
	prApplyStart {|at, mode, offset|
		var lo;
		switch(mode,
			\start, { anchor = at - this.snapOffset(offset ? 0) },
			\restart, { anchor = at },
			\resume, { if(anchor.isNil) { anchor = at } }
		);
		// the track speed may have changed since the cycle was adopted
		if(this.isPlayableCycle(cycle).not) {
			this.warnUnplayableCycle(cycle);
			this.prSetSilent(true);
			^this
		};
		if(mode == \resume, {
			// E1 review BLOCKER (resume only, R60): the anchor may carry its caller's drift (a go(t)
			// from a user Routine with relative waits: -1.16e-6 after 5000 x 0.1.wait at 1e6), so the
			// step meant for this bar can lie a hair before it. An event up to *resumeLateWindow
			// before the bar is due and plays on the bar, but never one at or before the last event
			// the track fired (resumeFloor is just after it, prFireNext), so the window only reaches
			// events that never played: it cannot double a step (E1 review LOW1). The floor also
			// bounds locate's own 1e-6 tolerance. It is a time, not a cursor: every event at or after
			// the resume bar comes after the stop and cannot have fired, whatever changed during the
			// panic (speed, clock, group speed, shuffle, a re-seq: item A review MED, P9 K). A floor
			// past the bar (an event fired a hair after it) starts the cursor after that event.
			lo = at - this.class.resumeLateWindow;
			if(resumeFloor.notNil) { lo = max(lo, resumeFloor) };
			if(lo > at) { this.locate(lo, 0) } { this.locate(at, at - lo) };
		}, {
			this.locate(at);
		});
		located = true;
		startedAt = at;
		this.prSetSilent(false);
	}

	// phases 3 and 4 (I8TTimeline): fire every event due at t (within eps, or earlier), in order. A
	// trigger may stop, move or restart this track: each step re-reads the state. (A pending change
	// within eps of an instant was already adopted in phase 3, prAdoptDue: on its bar line the new
	// sequence plays, not the old one's step a hair before it, S29a.) Answers whether it did anything.
	prFireDue {|t|
		var n, did = false;
		while { (n = this.nextTime).notNil and: { n <= (t + I8TTimeline.eps) } } {
			did = true;
			if(pendingAt.notNil and: { pendingAt <= n }, { this.prApplyPending }, { this.prFireNext });
		};
		^did
	}

	// fire the cursor's event and move the cursor on; then the step hook (E7b), if a listener is set
	prFireNext {
		var event = events[cursorJ], triggerError, t = this.timeOf(cursorC, cursorJ), hooks = main.sequencer.prStepHooks, at;
		// what the hook reports, kept from before the trigger: a trigger may jump or re-lay this track
		if(hooks.notNil) { at = [cursorC, cursorJ, pos, events, slots, anchor, cycle, speed] };
		// resume's lower bound: this event has played
		if(t.isNaN.not and: { t.abs != inf }) { resumeFloor = t + 1e-9 };
		startedAt = nil;
		cursorJ = cursorJ + 1;
		if(cursorJ >= pos.size) { cursorJ = 0; cursorC = cursorC + 1 };
		triggerError = this.triggerBundled(event);
		if(triggerError.notNil) { this.reportTriggerError(triggerError) };
		if(hooks.notNil) { this.prStep(event, triggerError, at) };
	}

	// E7b: call the sequencer's stepAction, then the class-level step listeners (Sequencer:*addStepListener),
	// for the event just fired (at: prFireNext), in phase 3 or 4:
	//   stepAction.value(trackName, paramName, event, triggerError, stepBeats, info)
	// event is the live event of the adopted sequence (read it, don't change it). Still on the
	// instant's thread, so thisThread.seconds + latency is the time tag of the event's bundle
	// (triggerBundled). Through I8TGuard: a listener that throws or waits never reaches the timeline,
	// the sound (already sent), the other listeners or the other tracks; its first error is warned, and one
	// that leaves with a ^ is removed (Sequencer:prCallStepHook). info, a new Event per call (one
	// listener cannot change another's):
	//   main        the I8TMain whose track fired (a step listener hears every main's)
	//   instrument  the instrument (SYSTEM-06's track.instrument)
	//   beat        the step's logical clock beat (the instant); it sounds latency seconds later
	//   time        the logical time in seconds of the step's bundle: its OSC time tag (sound time)
	//   latency     the latency it was sent with (addr.sendBundle(latency, ...) here gets the same tag)
	//   cycle       the track loop's cycle number since its anchor
	//   index       the step's index in the loop (every slot and repetition, in time order)
	//   slot        the pattern slot's index in the track's sequence (event.key)
	//   patternKey  that slot's key (the key given to seq, i.k[n])
	//   rep         the slot's repetition (x/repeat), from 0
	//   step        the step's index within that repetition of the slot, from 0
	//   patternString  the slot's pattern string (nil for an array pattern); event.idx is the step's
	//               index in the parsed list of that string
	//   position    the step's position in the cycle, in pattern beats (before shuffle and speed)
	//   cycleStart  the clock beat the cycle started on (the playhead anchor)
	//   cycleBeats  the cycle's length in clock beats
	// stepBeats is the step's length in clock beats (event.duration / speed).
	// The beat and the time tag are read here, on the instant's thread; the rest is built inside the
	// guard, so nothing in it can stop the instant either.
	prStep {|event, triggerError, at|
		var latency = main.server.latency, time = thisThread.seconds + (latency ? 0), beat = this.timeline.now;
		var info;
		main.sequencer.prCallStepHooks({|func|
			I8TGuard.run({
				info = info ?? { this.prStepInfo(event, at, beat, time, latency) };
				func.value(track.name, name, event, triggerError, event[\duration] / at[7], info.copy)
			})[1]
		}, this);
	}

	prStepInfo {|event, at, beat, time, latency|
		var c, j, pos_, events_, slots_, anchor_, cycle_, speed_, slot = event[\key], s, rep, start, k;
		#c, j, pos_, events_, slots_, anchor_, cycle_, speed_ = at;
		s = slots_[slot]; k = j;
		// the repetition from the position (a slot of length 0 has one; a last step of length 0 in the
		// last repetition lies on the slot's end: still that repetition); the step by counting back to
		// that repetition's start (a slot's events are consecutive in the loop: updateSequenceInfo lays
		// slots and repetitions out one after the other)
		rep = if(s[2] > 0, { min((((pos_[j] - s[1]) / s[2]) + 1e-9).floor.asInteger, s[3] - 1) }, { 0 });
		start = s[1] + (rep * s[2]) - 1e-9;
		while { (k > 0) and: { events_[k - 1][\key] == slot } and: { pos_[k - 1] >= start } } { k = k - 1 };
		^(
			main: main, instrument: track.instrument, beat: beat, time: time, latency: latency,
			cycle: c, index: j, slot: slot, patternKey: s[0].time, rep: rep, step: j - k,
			patternString: s[0].pattern.source,
			position: pos_[j], cycleStart: anchor_ + ((c * cycle_) / speed_), cycleBeats: cycle_ / speed_
		)
	}

	// Cmd-. (Sequencer:panic): a playing track is held. The anchor is kept (R31b resume), and so is a
	// pending change (D3: resume lands it on the bar it was aimed at).
	hold {
		located = false;
		if(state == \playing) { state = \held };
		this.prUpdateStandIn;
		if(main.notNil) { this.timeline.remove(this) };
	}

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

	// Run the instrument's trigger for one event and send what it sent as one bundle at
	// server.latency: what server.makeBundle(latency, { trigger }) sends, made safe for the
	// timeline's callback. Returns the error, or nil.
	// - The trigger runs under I8TGuard, not try: sclang 3.13's try leaks stack slots for
	//   errors thrown with operands pending and crashes sclang after ~100 of them
	//   (upstream #232). A trigger that throws sends nothing for that event (as
	//   makeBundle discards its bundle on error: no s_new without its gate-off).
	//   A trigger that waits or yields is stopped and reported; what it sent
	//   before the wait is sent.
	// - server.addr is always restored afterwards, so a trigger stopped inside its own
	//   server.bind cannot leave the server bundling and swallow every later send.
	// - A server.sync inside the trigger would make closing the bundle wait for /synced in
	//   the timeline's callback (and leave server.addr bundling while it waits): the bundle's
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

	// Warn once per distinct error message (the track would otherwise warn on every event).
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
			bar = (this.timeline.now / main.sequencer.timeSignature.beats).floor;
			if(triggerErrorsFullBar != bar) {
				triggerErrorsFullBar = bar;
				("ParameterTrack %.%: trigger failed, event skipped (too many distinct errors, reporting at most once per bar): %"
					.format(track.name, name, message)).warn;
			};
		};
	}

	// R16: a speed change while the track plays applies on the next bar line, from step 0
	// (a pending restart, like a pattern change); otherwise at once.
	// R31c: speed returns the speed playing now; pendingSpeed returns the latest speed asked for
	// (the pending one until the bar line, else the current one), so relative changes
	// (group speed: pendingSpeed * ratio) compose within a bar.
	speed { ^speed }
	pendingSpeed { ^pendingSpeed ? speed }
	speed_ {|newSpeed|
		if( (state == \playing) and: { silent.not }, {
			pendingSpeed = newSpeed;
			this.prRequestRestart;
		}, {
			speed = newSpeed;
			pendingSpeed = nil;
		});
	}

	// Take over the latest sequence data (and a pending speed) for playback.
	// Returns false when there is nothing playable.
	adoptSequenceInfo {
		if(pendingSpeed.notNil) { speed = pendingSpeed; pendingSpeed = nil };
		if(newSequenceInfo.isNil) { ^false };
		if(newSequenceInfo.size == 0) { ^false };
		if(sequenceDuration.isNil) { ^false };
		if(this.isPlayableCycle(sequenceDuration).not) {
			this.warnUnplayableCycle(sequenceDuration);
			^false
		};
		this.prLayout(newSequenceInfo, sequenceDuration);
		slots = newSlots;
		^true
	}

	// A cycle shorter than 1e-3 beats (after speed) or not finite would make the
	// timeline spin forever without letting the clock advance.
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

	stop {|position|
		located = false;
		state = \stopped;
		this.prClearPending;
		this.prUpdateStandIn;
		if(main.notNil) { this.timeline.remove(this) };
		^false;
	}

	go {|time|
		if(time.isNil) { time = 0 };
		beats = time;
		if(state == \playing) {
			// restart at the new position (play records what the track fired): now, or on the
			// coming bar line when called from a Sequencer:atNextBar function (which runs just
			// before the bar, R9)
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
		newSlots = Array.newClear(sequence.size);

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

				// E7b: where this slot lies in the cycle (for the step hook's slot, rep and step)
				newSlots[key] = [patternEvent, totalSequenceDurations, totalSequenceEventDurations, repetitions];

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

		// If currently playing, the track swaps to the new data on the next bar line (a pending
		// restart). If playing but silent (no data before, or a cycle that could not play), start it
		// now, quantized to the bar.
		if(state == \playing) {
			if(silent, { this.play }, { this.prRequestRestart });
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
