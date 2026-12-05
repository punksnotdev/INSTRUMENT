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
// its stamped beat T it runs, in this order:
//   phase 3  every pending change aimed at T is adopted (ParameterTrack:prAdoptDue); then every
//            parameter step due at T
//   phase 4  every note step due at T (\trigger, \note, \degree, \chord, with or without @n)
//   phase 5  afterInstant.value(T), the hook for the clock follower's check (L12 §5.1), through I8TGuard
// and re-arms once. Within a phase the order is track creation order (D8). Phases 3-4 repeat while a
// trigger made something else due at T (a go or a play from inside a trigger), so nothing due is left.
// "Due at T" is within eps of T, or earlier: the instant fires whatever the cursors say is due, however
// far the clock moved (a resume's late window, a clock step forward), and its bundles all carry T.
// Phases 0-2 (timed actions, bar functions, every()/when()) are still the sequencer's routines until
// E3/E4; on a whole beat this callback lets them run first (R42/R54, see prInstant).
// L12 §7.1: the beat is read in one method (now); the timeline re-arms only with schedAbs to a stamped
// beat, never by returning a delta.
// A request (play, stop, seq, speed, go, resume) only changes a track's state and asks the timeline
// to arm (changed); inside an instant the instant re-arms once at its end.
I8TTimeline {
	classvar <eps = 1e-6;

	var main, sequencer, <meter;
	var tracks;            // ParameterTracks with something to do (playing), in creation order
	var token = 0;         // bumped by every (re-)arm and by reset: only the latest callback runs
	var <armedAt;          // the beat the live callback is armed for, or nil
	var <instant;          // T while an instant runs, else nil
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

	// an instant is running and this is its thread (or a guard routine under it: same logical beat).
	// A callback that died on a library error leaves `instant` set; a later caller does not match it.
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
	reset { token = token + 1; armedAt = nil }

	// Arm the one callback for beat t (never before now: a time already past is due now, and its
	// bundles carry now), unless it is already armed for t or earlier. A callback whose beat passed
	// without running (a cleared clock queue) is replaced.
	armFor {|t|
		var tok, now;
		if(t.isNil) { ^this };
		now = this.now;
		if(t < now) { t = now };
		if(armedAt.notNil and: { armedAt <= t } and: { armedAt >= (now - eps) }) { ^this };
		token = token + 1; tok = token; armedAt = t;
		main.clock.schedAbs(t, I8TTimelineCall(this, t, tok, false));
	}

	// arm for the earliest next time of all tracks
	arm {
		var t;
		tracks.do {|p| var n = p.nextTime; if(n.notNil and: { t.isNil or: { n < t } }) { t = n } };
		this.armFor(t);
	}

	prInstant {|t, tok, deferred|
		var error, fired;
		if(tok != token) { ^this };
		// R42/R54 (every()/when() first on a beat) until E4 moves them into this callback as phase 2:
		// on a whole beat, while the sequencer's beat or bar routine runs, queue this instant once more
		// at t. Their wake-up for t was queued before now (a beat or a bar ahead), and same-time items
		// run in queue order, so they run first.
		if(deferred.not and: { sequencer.beatRoutine.notNil or: { sequencer.barRoutine.notNil } }
			and: { (t - t.round).abs < eps }) {
			token = token + 1; tok = token; armedAt = t;
			main.clock.schedAbs(t, I8TTimelineCall(this, t, tok, true));
			^this
		};
		armedAt = nil;
		instant = t;
		// (no I8TGuard around the phases: each trigger already runs under one)
		fired = true;
		while { fired } {
			fired = false;
			// phase 3: adoption, then parameter steps
			tracks.copy.do {|p| if(p.prAdoptDue(t)) { fired = true } };
			tracks.copy.do {|p| if(p.isSounding.not and: { p.prFireDue(t) }) { fired = true } };
			// phase 4: notes
			tracks.copy.do {|p| if(p.isSounding and: { p.prFireDue(t) }) { fired = true } };
		};
		// phase 5
		if(afterInstant.notNil) {
			error = I8TGuard.run({ afterInstant.value(t) })[1];
			if(error.notNil) { ("I8TTimeline: afterInstant failed: %".format(error.tryPerform(\errorString) ? error)).warn };
		};
		instant = nil;
		this.arm;
	}
}

// What the timeline puts in the clock queue: an object, not a Function. A Function made in armFor
// would keep armFor's frame as its context, and through its callers the instant that armed it, and
// so on back: a chain of every instant's frames, never freed. Measured 12-05: under load sclang then
// grew past 4 GB, and an error made inside a trigger after a try (Exception:new walks the frames,
// getBackTrace) never returned. TempoClock calls awake with the scheduled beat; nil = don't reschedule.
I8TTimelineCall {
	var timeline, t, tok, deferred;
	*new {|timeline_, t_, tok_, deferred_| ^super.newCopyArgs(timeline_, t_, tok_, deferred_) }
	awake { timeline.prInstant(t, tok, deferred); ^nil }
}
