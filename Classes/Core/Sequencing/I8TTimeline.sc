// seq-core E2 (PLAN-i8t-sequencer-core-2026-11-21 §2.2-2.5, §5.2 E2; L12 addendum
// PLAN-i8t-clock-source-L12-2026-11-28 §7.1, E2 row).

// The bar grid: bar lines are anchor + k * beats. Every "is this a bar line" and "which is the next
// bar line" of the tracks goes through here (I9). The anchor stays 0 until E5 (R45) moves it; the bar
// length is the sequencer's time signature, read live, so a setTimeSignature is seen at once.
I8TMeter {
	var <>anchor = 0, sequencer;

	*new {|sequencer_| ^super.new.initMeter(sequencer_) }
	initMeter {|sequencer_| sequencer = sequencer_ }

	beats { ^sequencer.timeSignature.beats }

	// the bar line within eps of b, or nil
	barAt {|b|
		var len = this.beats, bar = anchor + ((((b - anchor) / len).round) * len);
		^if((bar - b).abs < I8TTimeline.eps, { bar }, { nil })
	}
	isBar {|b| ^this.barAt(b).notNil }

	// the first bar line more than eps after b (B1: a request made on a bar line lands on the next one)
	barAfter {|b|
		var len = this.beats;
		^anchor + ((((((b - anchor) + I8TTimeline.eps) / len).floor) + 1) * len)
	}

	// the first bar line at or after b: where a play quantized to the bar starts (what
	// Routine:play(quant: bar) did before E2)
	barAtOrAfter {|b|
		var len = this.beats;
		^anchor + ((((b - anchor) / len).ceil) * len)
	}
}

// One armed callback on main.clock drives every ParameterTrack of a sequencer (I3). When it fires at
// its stamped beat T it runs phases 3 and 4 for every due time d up to T, earliest first:
//   phase 3  every pending change aimed at d is adopted (ParameterTrack:prAdoptDue); then every
//            parameter step due at d
//   phase 4  every note step due at d (\trigger, \note, \degree, \chord, with or without @n)
// then once
//   phase 5  afterInstant.value(T), the hook for the clock follower's check (L12 §5.1), through I8TGuard
// and re-arms once. Within a phase the order is track creation order (D8). Normally every due time is
// T. A catch-up instant (events due before T: a resume's late window, a callback re-armed at now after
// it was lost) fires its backlog in time order across all tracks, with the R42/R54 phase order per due
// time (E2 review MED). Its bundles all carry T. Something a trigger makes due at T (a go or a play
// from inside a trigger) is fired in the same instant.
// "Due at d" is within eps of d: the instant fires whatever the cursors say is due, however far the
// clock moved (L12 §7.1).
// Phases 0-2 (timed actions, bar functions, every()/when()) are still the sequencer's routines until
// E3/E4; on a whole beat this callback lets them run first (R42/R54, see prInstant).
// L12 §7.1: the beat is read in one method (now); the timeline re-arms only with schedAbs to a stamped
// beat, never by returning a delta.
// A request (play, stop, seq, speed, go, resume) only changes a track's state and asks the timeline
// to arm (changed); inside an instant the instant re-arms once at its end. Whatever thread a request
// comes from, the earliest due instant stays armed (armFor).
// A library error inside an instant (not in a trigger: each trigger has its own guard) cannot stop the
// timeline: a watch queued behind each instant (prWatch) finds it unfinished, silences the track that
// failed with a warning, and runs the instant again for the others. (Not I8TGuard around the phases:
// a Routine per instant cost about 30% more CPU per instant, measured 12-05 on the P3 probe.)
I8TTimeline {
	classvar <eps = 1e-6;

	var main, sequencer, <meter;
	var tracks;            // ParameterTracks with something to do (playing), in creation order
	var token = 0;         // bumped by every (re-)arm and by reset: only the latest callback runs
	var <armedAt;          // the beat the live callback is armed for, or nil
	var armedCall;         // the live callback (an I8TTimelineCall in main.clock's queue), or nil
	var <instant;          // T while an instant runs, else nil
	var running;           // the track the instant is working on (prWatch blames it for an error)
	var <hookCall;         // while a step hook runs (Sequencer:prCallStepHook), what prWatch does if it never returns
	var <>afterInstant;    // phase 5: a Function {|T| }, run through I8TGuard; nil = none

	*new {|main_, sequencer_| ^super.new.initTimeline(main_, sequencer_) }
	initTimeline {|main_, sequencer_|
		main = main_;
		sequencer = sequencer_;
		meter = I8TMeter(sequencer_);
		tracks = List.new;
	}

	// The one clock-beat read of the tracks and the timeline: inside an instant its T, else the
	// clock's beat (the caller's logical beat when the caller is a thread on main.clock)
	now { ^if(this.prInInstant, { instant }, { main.clock.beats }) }

	// an instant is running and this is its thread (or a guard routine under it: same logical beat)
	prInInstant { ^instant.notNil and: { thisThread.beats == instant } }

	// the bar a request made now lands on: inside an atNextBar function its own bar line (while it
	// still is one), else the first bar line more than eps from now (B1)
	targetBar {
		var lead = sequencer.leadBar;
		if((sequencer.inBarLead == true) and: { lead.notNil } and: { meter.isBar(lead) }) { ^lead };
		^meter.barAfter(this.now)
	}

	activeTracks { ^tracks.copy }

	// a track with something to do: kept in creation order (ParameterTrack:serial), then armed for
	add {|track|
		var i;
		if(tracks.includes(track).not) {
			i = tracks.detectIndex {|t| t.serial > track.serial };
			if(i.isNil, { tracks.add(track) }, { tracks.insert(i, track) });
		};
		this.changed(track);
	}
	// a stopped, held or silent track; a callback armed for it fires, finds nothing and re-arms
	remove {|track| tracks.remove(track) }

	// a request changed `track`: arm for its next time (inside an instant the instant re-arms at its end)
	changed {|track| if(this.prInInstant.not) { this.armFor(track.nextTime) } }

	// setTimeSignature (Sequencer:prReaimPending): a pending restart moves to the target bar of the
	// new signature, as the E1 routines found it on the new grid. A pending start keeps its beat (a
	// quantized Routine:play kept its schedule). The meter anchor and the full re-aim are E5 (R45).
	reaim {
		var target = this.targetBar;
		tracks.do {|p| p.prReaim(target) };
		if(this.prInInstant.not) { this.arm };
	}

	// Cmd-. (Sequencer:panic): the clock queue is (or will be) cleared, so no callback is live any more
	reset { token = token + 1; armedAt = nil; armedCall = nil }

	// Arm the one callback for beat t (never before now: a time already past is due now, and its
	// bundles carry now), unless it is already armed for t or earlier.
	// E2 review MED: an armed callback whose beat has passed but which has not run yet stays armed. A
	// request from another thread (SystemClock, AppClock, a MIDI/OSC responder, a busy interpreter) or
	// after a clock step forward can run before it; replacing it with a later one would move every
	// overdue event to the request's bar. It still fires at its own stamped beat. Only a callback that
	// can no longer run (gone from the clock queue: a clock.clear without a panic) is replaced, and
	// then by the earliest next time of all tracks, not only the requester's.
	armFor {|t|
		var now, e;
		if(armedAt.notNil and: { this.prArmedLive.not }) {
			armedAt = nil; armedCall = nil;
			e = this.prEarliest;
			if(e.notNil and: { t.isNil or: { e < t } }) { t = e };
		};
		if(t.isNil) { ^this };
		now = this.now;
		if(t < now) { t = now };
		if(armedAt.notNil and: { armedAt <= t }) { ^this };
		this.prSchedule(t, false);
	}

	// the armed callback will still run: its beat has not passed, or it is still in the clock queue
	// (only scanned when it is overdue). A clock without a readable queue: assumed live.
	prArmedLive {
		var queue;
		if(armedAt >= (this.now - eps)) { ^true };
		queue = main.clock.tryPerform(\queue);
		^queue.isNil or: { queue.includes(armedCall) }
	}

	prSchedule {|t, deferred|
		token = token + 1; armedAt = t;
		armedCall = I8TTimelineCall(this, t, token, deferred);
		main.clock.schedAbs(t, armedCall);
	}

	// arm for the earliest next time of all tracks
	arm { this.armFor(this.prEarliest) }

	// the earliest next time of all tracks, or nil
	prEarliest {
		var t;
		tracks.do {|p| var n; running = p; n = p.nextTime; if(n.notNil and: { t.isNil or: { n < t } }) { t = n } };
		running = nil;
		^t
	}

	prInstant {|t, tok, deferred|
		var error, next;
		if(tok != token) { ^this };
		// R42/R54 (every()/when() first on a beat) until E4 moves them into this callback as phase 2:
		// on a whole beat, while the sequencer's beat or bar routine runs, queue this instant once more
		// at t. Their wake-up for t was queued before now (a beat or a bar ahead), and same-time items
		// run in queue order, so they run first.
		if(deferred.not and: { sequencer.beatRoutine.notNil or: { sequencer.barRoutine.notNil } }
			and: { (t - t.round).abs < eps }) {
			this.prSchedule(t, true);
			^this
		};
		armedAt = nil; armedCall = nil;
		instant = t; running = nil;
		// the watch runs right after this callback (same beat, queued behind it): see prWatch
		main.clock.schedAbs(t, I8TTimelineCall(this, t, nil, \watch));
		this.prPhases(t);
		// phase 5
		if(afterInstant.notNil) {
			error = I8TGuard.run({ afterInstant.value(t) })[1];
			if(error.notNil) { ("I8TTimeline: afterInstant failed: %".format(error.tryPerform(\errorString) ? error)).warn };
		};
		next = this.prEarliest;
		instant = nil;
		this.armFor(next);
	}

	// phases 3 and 4 for each due time d up to t, earliest first (E2 review MED: a backlog fires in
	// time order across all tracks, phase order per due time)
	prPhases {|t|
		var d;
		while { (d = this.prEarliest).notNil and: { d <= (t + eps) } } {
			// phase 3: adoption, then parameter steps
			tracks.copy.do {|p| running = p; p.prAdoptDue(d) };
			tracks.copy.do {|p| running = p; if(p.isSounding.not) { p.prFireDue(d) } };
			// phase 4: notes
			tracks.copy.do {|p| running = p; if(p.isSounding) { p.prFireDue(d) } };
			running = nil;
		};
	}

	// (the token: a number returned with that ^ makes the clock run this instant's callback again)
	hookCall_ {|func| hookCall = func; if(instant.notNil) { token = token + 1 } }

	// Queued behind every instant at its beat. The instant finished (instant is nil): nothing to do.
	// It did not: a library error in a track's step (ParameterTrack code, not its trigger: that has its
	// own guard) ended the callback; the clock reported it. The track it was working on is silenced with
	// a warning (it plays again on its next seq or play), so it cannot fail on every instant, and the
	// instant runs again at t for the others. An error no track is blamed for is warned, and the
	// timeline re-arms. So no error leaves `instant` set or the timeline unarmed.
	// A step hook (stepAction, step listener) that left with a ^ ends the callback too, but it is the hook
	// that goes, not the track: the step was sent and the cursor moved before the hook ran, so the
	// instant run again plays only what it had not reached. hookCall removes the hook and calls the step's
	// other hooks, still inside the instant: if one of them does the same, the watch queued here finds it.
	prWatch {|t|
		var culprit, hook = hookCall;
		if(instant != t) { ^this };
		if(hook.notNil) {
			hookCall = nil;
			main.clock.schedAbs(t, I8TTimelineCall(this, t, nil, \watch));
			hook.value;
			running = nil; instant = nil;
			this.prSchedule(t, true);
			^this
		};
		culprit = running; running = nil; instant = nil;
		if(culprit.notNil, {
			("I8TTimeline: track % failed at beat %, silenced until it is seq'd or played again (error above)"
				.format(culprit.label, t)).warn;
			culprit.prSetSilent(true);
			this.prSchedule(t, true);
		}, {
			("I8TTimeline: the instant at beat % failed (error above)".format(t)).warn;
			armedAt = nil; armedCall = nil;
			this.arm;
		});
	}
}

// What the timeline puts in the clock queue: an object, not a Function. A Function made in armFor
// would keep armFor's frame as its context, and through its callers the instant that armed it, and
// so on back: a chain of every instant's frames, never freed. Measured 12-05: under load sclang then
// grew past 4 GB, and an error made inside a trigger after a try (Exception:new walks the frames,
// getBackTrace) never returned. TempoClock calls awake with the scheduled beat; nil = don't reschedule.
// deferred: false, true (a deferred or repeated instant: no deferral check), or \watch (prWatch).
I8TTimelineCall {
	var timeline, t, tok, deferred;
	*new {|timeline_, t_, tok_, deferred_| ^super.newCopyArgs(timeline_, t_, tok_, deferred_) }
	awake { if(deferred == \watch, { timeline.prWatch(t) }, { timeline.prInstant(t, tok, deferred) }); ^nil }
}
