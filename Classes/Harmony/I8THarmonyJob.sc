// I8THarmonyJob: one harmony search that pauses (plan PLAN-i8t-harmony-bounded-2026-11-21 §3.4).
//
// The solve runs inside its own Routine. The search calls `tick` once per rule evaluation (unit);
// every `clockEvery` ticks, and on `tick(true)` right after a call that cannot be interrupted (a
// sort), the job reads the clock and yields once the slice has run `sliceTime` seconds. A driver
// resumes it:
//   blocking driver: job.block  (while { job.done.not } { job.resume }), used by I8THarmony.run;
//   a background driver (resume one slice, wait, repeat) is plan commit 5 (FB Q2), not here.
// The clock decides when a slice ends, never what the search computes: build, plan and search in
// I8THarmony.sc read no clock. The only other clock read is the wall-clock net (pastDeadline),
// whose behaviour is unchanged (ASSUMED, FB Q1 open: the beam narrows, best result so far), at
// I8THarmony.timeBudget = safetyNetSeconds = 30 s instead of w2-parser's 5 s.
//
// Each slice is resumed through I8TGuard.run({ routine.next }), never try/protect. The guard's own
// body does not yield: the yield happens inside the job's routine and comes back to the guard's
// body as the value of `routine.next`. An error thrown inside a slice comes back as the guard's
// error: the job is marked \failed, keeps the error and drops its routine.
//
// state: \ready, \paused (between slices), \running, \done, \failed, \cancelled.
I8THarmonyJob {

	// sliceTime in seconds; clockEvery: ticks between clock reads. Both only pace, neither can change
	// a result. Read once per job, so changing them during a search cannot split it.
	classvar <>sliceTime = 0.004, <>clockEvery = 8;
	// test hook: a function called with the tick count on every tick (a stall injector), or nil
	classvar <>onTick;

	var routine, <state, <result, <error, <slices = 0, <ticks = 0;
	var <budget, <deadline, slice, every, sliceEnd = 0, hook;

	// func receives the job; budget: the wall-clock net in seconds (nil: none)
	*new {|func, budget|
		^super.new.init(func, budget);
	}

	init {|func, budget_|
		budget = budget_;
		slice = sliceTime;
		every = clockEvery.max(1);
		hook = onTick;
		state = \ready;
		routine = Routine({
			result = func.value(this);
			state = \done;
			nil
		});
	}

	done { ^[\done, \failed, \cancelled].includes(state) }

	// one slice. Returns this.
	resume {
		var err;
		if( this.done ) { ^this };
		if( deadline.isNil ) { deadline = Main.elapsedTime + (budget ? inf) };
		state = \running;
		slices = slices + 1;
		sliceEnd = Main.elapsedTime + slice;
		err = I8TGuard.run({ routine.next })[1];
		case
		{ err.notNil } { error = err; state = \failed; routine = nil }
		{ state == \done } { routine = nil }
		{ state = \paused };
	}

	// the blocking driver: run every slice now. Returns this (see state / result / error).
	block {
		while { this.done.not } { this.resume };
	}

	cancel {
		if( this.done.not ) { routine = nil; state = \cancelled };
	}

	// one unit of work. `now`: read the clock regardless of the count (after an uninterruptible call).
	// Yields only from inside this job's own routine (never the caller's thread).
	tick {|now = false|
		ticks = ticks + 1;
		hook !? { hook.value(ticks) };
		if( (now or: { (ticks % every) == 0 }) and: { thisThread === routine } ) {
			if( Main.elapsedTime >= sliceEnd ) { \i8tHarmonySlice.yield };
		};
	}

	// the wall-clock net (ASSUMED, FB Q1 open: as on w2-parser, at 30 s). True once the budget is
	// used up, posting the warning; the caller narrows the beam.
	pastDeadline {|step, steps|
		if( Main.elapsedTime > (deadline ? inf) ) {
			"I8THarmony: time budget (% s) used up at step % of %; finishing greedily (best result so far). This result depends on the host load.".format(budget, step, steps).warn;
			^true
		};
		^false
	}
}
