// sequencerTracks se va a tomar de nodegraph!
//defaultRepetitions

Sequencer : I8TNode
{

	var <sequencerTracks;

	var <>speed;
	var <>repeat;

	var patterns;
	var sequence;

	var <barRoutine;
	var <beatRoutine;

	var playing;

	var beats;

	var <singleFunctions;
	var <>repeatFunctions;

	var main;


	var loopers;


	var >printBeats;

	// function -> Set of error messages already warned about (processSingle/RepeatFunctions)
	var <functionErrors;
	var functionErrorsFullBar;   // function -> bar of the last "too many distinct errors" warning


	// V2
	var <queue;
	var <timeSignature;

	// true while an atNextBar function runs (just before the bar line)
	var <inBarLead = false;
	var <leadBar;              // the bar line the running atNextBar function is for
	var pendingBars;           // atNextBar entries not yet run (setTimeSignature re-aims them, N1)

	// R10: panic (Cmd-.) state
	var <isPanicked = false;
	var panicTracks;          // ParameterTracks to restart on resume
	var panicRoutines = false; // were the bar/beat routines running at panic
	var lastTick;             // R31b: clock beat of the beat routine's last tick
	var panicNextTick;        // R31b: clock beat of the tick the beat routine would have run next at panic
	var panicStopped;         // instruments stopped by hand while panicked: resume and i.play leave them stopped
	var panicSeqd;            // instruments seq'd while panicked: i.play plays their idle tracks too (as without Cmd-.)
	var barGeneration = 0;    // bumped by panic and stop: cancels atNextBar functions queued before them

	// END V2

	// seq-core E2: one armed callback drives every ParameterTrack (phases 3-5), I8TTimeline.sc
	var <timeline;

	// seq-core E7b: the step hook (highlight stepAction v2, R33, + SYSTEM-06 §1 telemetry and playhead),
	// nil by default (R63): stepAction.value(trackName, paramName, event, triggerError, stepBeats, info)
	// once per fired event after its trigger, through I8TGuard (ParameterTrack:prStep; README "Step hook")
	// stepAction is the user's slot, per sequencer. stepListeners is for tools: class-level, so it outlives
	// any one INSTRUMENT() (kill, a new main, Cmd-.), and every sequencer calls it, after its stepAction.
	var <>stepAction;
	var stepActionWarned;      // the listener whose error was warned about
	classvar stepListeners;    // nil = none, else an Array of [key, function, has its error been warned about]



	*new {|main_|
		// ^super.new.initV2(main_);
		^super.new.init(main_);
	}

	init {|main_|

		this.initV2(main_);

		main = main_;
		timeline = I8TTimeline(main, this);

		SequencerTrack.classSequencer = this;
		SequencerEvent.classSequencer = this;

		singleFunctions = IdentityDictionary.new;
		repeatFunctions = IdentityDictionary.new;

		sequencerTracks = IdentityDictionary.new();

		loopers = IdentityDictionary.new;

		beats = 0;
		speed = 1;
		repeat = 1;

		playing = true;

		printBeats = false;

	}



	setupLooper{|looper|
		loopers[looper]=IdentityDictionary.new;
		8.do{|j|
			loopers[looper][j]=IdentityDictionary.new;
		}
	}


	play {

		playing = true;

		// Stop existing routines if any
		if(barRoutine.notNil) { barRoutine.stop; barRoutine = nil };
		if(beatRoutine.notNil) { beatRoutine.stop; beatRoutine = nil };

		// Bar callback — fires at bar boundaries for queue/looper processing
		barRoutine = Routine({
			loop {
				this.queueDo(\stop);
				this.queueDo(\go);
				this.queueDo(\play);
				this.processLoopers;
				// wait to the next multiple of the bar length from beat 0 (the rule
				// ParameterTrack:waitUntil uses), not N beats from the last bar,
				// so both agree after a time-signature change
				this.waitToNextBar;
			};
		}).play(main.clock, quant: timeSignature.beats);

		// Beat callback — fires every beat for functions and beat counting
		beatRoutine = Routine({
			loop {
				// B1: the beat routine ticks on whole beats (quant 1, 1.wait): store the beat itself
				lastTick = thisThread.beats.round;
				this.processSingleFunctions;
				this.processRepeatFunctions;

				if( printBeats ) { beats.postln };

				beats = beats + 1;
				1.wait;
			};
		}).play(main.clock, quant: 1);

	}

	// must be called from the bar routine
	waitToNextBar {
		var barLength = timeSignature.beats, tolerance = 1e-6, now = thisThread.beats;
		((((now + tolerance) / barLength).floor + 1) * barLength - now).wait;
	}

	processLoopers {
		// keys are the looper objects and their layer indices
		loopers.keysValuesDo({|looper, stateArray|
			stateArray.keysValuesDo({|stateIndex, state|
				// one failing looper must not kill the bar routine; its pending action is dropped
				try {
					switch( state,
						\awaitingRec, {
							looper.performRec(stateIndex);
							loopers[looper][stateIndex] = \recording;
						},
						\awaitingStart, {
							looper.performStart(stateIndex);
							loopers[looper][stateIndex] = \playing;
						},
						\awaitingStop, {
							looper.performStop(stateIndex);
							loopers[looper][stateIndex] = \stopped;
						}
					);
				} {|error|
					loopers[looper][stateIndex] = \failed;
					("Sequencer: looper % layer % (%) failed: %".format(looper, stateIndex, state, error.tryPerform(\errorString) ? error)).warn;
				};
			});
		});
	}

	// warn once per function per distinct error message (a failing every() would warn on each call).
	// Bounded over a long set: entries of functions no longer scheduled are dropped, and at most
	// 16 distinct messages are stored per function; once full, new ones are warned at most once per bar.
	reportFunctionError {|function, label, error|
		var message = (error.tryPerform(\errorString) ? error).asString;
		var messages, bar;
		if(functionErrors.isNil) { functionErrors = IdentityDictionary.new; functionErrorsFullBar = IdentityDictionary.new };
		if(functionErrors[function].isNil) {
			this.pruneFunctionErrors;
			functionErrors[function] = Set.new;
		};
		messages = functionErrors[function];
		if(messages.includes(message)) { ^this };
		if(messages.size < 16) {
			messages.add(message);
			("Sequencer: % failed (further identical errors are not reported): %".format(label, message)).warn;
		} {
			bar = (timeline.now / timeSignature.beats).floor;
			if(functionErrorsFullBar[function] != bar) {
				functionErrorsFullBar[function] = bar;
				("Sequencer: % failed (too many distinct errors, reporting at most once per bar): %".format(label, message)).warn;
			};
		};
	}

	// drop error records of functions that are no longer in repeatFunctions / singleFunctions
	pruneFunctionErrors {
		var live = IdentitySet.new;
		repeatFunctions.do({|list| list.do({|rf| live.add(rf[\function]) }) });
		singleFunctions.do({|f| live.add(f) });
		functionErrors.keys.copy.do({|f|
			if(live.includes(f).not) { functionErrors.removeAt(f); functionErrorsFullBar.removeAt(f) };
		});
	}

	processSingleFunctions {
		if( singleFunctions[beats].isKindOf(Function) ) {
			// one failing function must not kill the beat routine
			try { singleFunctions[beats].value() } {|error|
				this.reportFunctionError(singleFunctions[beats], "function at beat %".format(beats), error);
			};
		};
	}

	processRepeatFunctions {
		repeatFunctions.keysValuesDo({|k, f|
			f.do({|rf, l|
				var offset = 0;
				if(rf.offset.isInteger) {
					offset = rf.offset;
				};
				if( (beats - offset) % k.asInteger == 0 ) {
					// one failing function must not kill the beat routine
					try { rf.function.value() } {|error|
						this.reportFunctionError(rf[\function], // (rf.function would call it again)
							"function every % beats".format(k), error);
					};
				};
			});
		});
	}

	pause {
		playing = false;
		if(barRoutine.notNil) { barRoutine.stop; barRoutine = nil };
		if(beatRoutine.notNil) { beatRoutine.stop; beatRoutine = nil };
		sequencerTracks.do({|track| track.stop });
	}

	// R31a: also cancels atNextBar functions queued before it (a queued go, and with it the bar-line
	// jump of a queued I8TMain clear/restore), as panic does.
	stop {
		barGeneration = barGeneration + 1;
		pendingBars = List.new;   // review LOW 4: the cancelled entries are dropped now
		// i.stop stops every node (each through stopInstrument): that is not a hand stop of one
		// node, so while panicked i.play still plays them all (as after a plain i.stop)
		if( isPanicked ) { panicStopped = IdentitySet.new; panicSeqd = IdentitySet.new };
		playing = false;
		if(barRoutine.notNil) { barRoutine.stop; barRoutine = nil };
		if(beatRoutine.notNil) { beatRoutine.stop; beatRoutine = nil };
		sequencerTracks.do({|track| track.stop });
		this.go(0, true);
	}

	rewind {
		this.go(0, true);
	}


	// Jump every track (and the beat counter) to `time`.
	// now: false (R9) -- at the next bar line on main.clock (see atNextBar);
	// now: true -- right away (what go did before R9). nil time = 0.
	go {|time, now = false|
		time = time ? 0;
		if( time.isNumber.not or: { time.isNaN } or: { time.abs == inf } ) {
			("Sequencer: go ignored, time must be a finite number (got %)".format(time.asCompileString)).warn;
			^this
		};
		if( now == true, { this.prGoNow(time) }, { this.atNextBar({ this.prGoNow(time) }) });
	}

	prGoNow {|time|
		beats = time;
		sequencerTracks.do({|track|
			track.go( time );
		});
	}

	// Run func once at the next bar line (bar = timeSignature.beats, bar lines at multiples of it
	// from beat 0) on main.clock, through I8TGuard (an error is warned, never thrown). Returns at once.
	// - Called within 1e-6 beats of a bar line (either side), it runs on the FOLLOWING bar line (B1):
	//   on the bar some tracks may already have played their downbeat (clock ties run in insertion
	//   order, and the tracks' own bar times drift by ~1e-15), so landing there could play it twice.
	// - Called from inside an atNextBar function, it runs on that same bar line (a go nested in
	//   I8TMain clear/restore lands with them).
	// - func runs barLeadBeats before the bar line, so it runs before any track's downbeat. While func
	//   runs, inBarLead is true and ParameterTrack:go restarts a track on the bar line instead of now
	//   (ParameterTrack:play already quantizes to it).
	// - A panic or stop between the call and the bar line cancels func.
	// - setTimeSignature before the bar line re-aims func at the next bar line of the new
	//   signature (N1), where ParameterTrack:play (which quantizes to it) restarts the tracks.
	atNextBar {|func|
		var entry = (func: func, generation: barGeneration, token: 0);
		pendingBars = pendingBars ?? { List.new };
		pendingBars.add(entry);
		this.prAimAtBar(entry, this.prNextBarFromHere);
	}

	// the bar line an atNextBar function aims at from here: inside an atNextBar function its own
	// bar line, while that is still one (a setTimeSignature in it may have moved them: review LOW 2),
	// else the first bar line more than 1e-6 beats from now. The same rule as a track's pending
	// change (seq-core E2: I8TTimeline:targetBar, through the meter)
	prNextBarFromHere {
		^timeline.targetBar
	}

	// N1: called by setTimeSignature. Pending atNextBar functions move to the next bar line of the
	// new signature (inside an atNextBar function: its bar line, if still one), earlier or later.
	prReaimPending {
		var target;
		timeline.reaim;
		if( pendingBars.isNil or: { pendingBars.isEmpty } ) { ^this };
		target = this.prNextBarFromHere;
		pendingBars.copy.do({|entry|
			case
			{ entry[\generation] != barGeneration } { pendingBars.remove(entry) }
			{ entry[\bar] != target } { this.prAimAtBar(entry, target) };
		});
	}

	// Aim entry at barLine. Each entry has one live clock schedule (\due): aiming later only moves
	// \bar, and the live schedule re-schedules itself when it comes due; only aiming earlier than
	// it adds a schedule (the old one, superseded by the token, then does nothing). So re-aims never
	// pile up in the clock queue (review LOW 1: 100+ setTimeSignature in a bar filled it).
	prAimAtBar {|entry, barLine|
		entry[\bar] = barLine;
		if( entry[\due].isNil or: { barLine - this.class.barLeadBeats < (entry[\due] - 1e-9) } ) {
			this.prScheduleEntry(entry, barLine - this.class.barLeadBeats);
		};
	}

	prScheduleEntry {|entry, due|
		var token = entry[\token] + 1;
		entry[\token] = token; entry[\due] = due;
		main.clock.schedAbs(due, {
			if( entry[\token] == token ) {
				if( entry[\bar] - this.class.barLeadBeats > (due + 1e-9), {
					this.prScheduleEntry(entry, entry[\bar] - this.class.barLeadBeats);
				}, {
					pendingBars.remove(entry);
					this.prRunAtBar(entry[\bar], entry[\func], entry[\generation]);
				});
			};
			nil
		});
	}

	prRunAtBar {|barLine, func, generation|
		var error;
		if( generation != barGeneration ) { ^this };
		inBarLead = true; leadBar = barLine;
		error = I8TGuard.run(func)[1];
		inBarLead = false; leadBar = nil;
		if( error.notNil ) {
			("Sequencer: function at the bar line failed: %".format(error.tryPerform(\errorString) ? error)).warn;
		};
	}

	*barLeadBeats { ^1e-7 }

	// R10 (Cmd-.): hold every track (anchors and pending changes kept, ParameterTrack:hold) and stop
	// the bar/beat routines, never restart on its own.
	// Instruments, tracks and patterns are kept; atNextBar functions (a queued go, ...) queued
	// before the panic are cancelled. Safe to call before or after Cmd-. clears the clock queue
	// (the cleared routines are left suspended, so they are stopped and dropped here).
	panic {
		barGeneration = barGeneration + 1;
		pendingBars = List.new;   // review LOW 4: the cancelled entries are dropped now
		if( isPanicked.not ) { panicTracks = IdentitySet.new; panicStopped = IdentitySet.new; panicSeqd = IdentitySet.new; panicRoutines = false; panicNextTick = nil };
		if( beatRoutine.notNil ) {
			panicNextTick = if( lastTick.notNil and: { main.clock.beats - lastTick < 1 }, { lastTick + 1 }, { main.clock.beats.ceil });
		};
		if( barRoutine.notNil or: { beatRoutine.notNil } ) { panicRoutines = true };
		playing = false;
		if(barRoutine.notNil) { barRoutine.stop; barRoutine = nil };
		if(beatRoutine.notNil) { beatRoutine.stop; beatRoutine = nil };
		sequencerTracks.do({|track|
			track.parameterTracks.do({|p| if( p.playing == true ) { panicTracks.add(p) } });
			track.hold;
		});
		// Cmd-. clears the clock queue: the timeline's armed callback is gone (resume arms again)
		timeline.reset;
		isPanicked = true;
	}

	// Restart what panic stopped on the next bar line, on the same instruments and tracks; a track
	// seq'd while panicked already plays and is left alone (R31d). Tracks removed meanwhile are skipped. Not panicked: does nothing.
	// R31b (ASSUMED reading of "keeps phase"): as if it had kept playing -- each track resumes at
	// the position it would be at by then, and the beat counter (when/every) moves on by the beats
	// that passed. D3 (seq-core E2): a change pending at the panic lands on the bar it was aimed at.
	resume {
		var held;
		if( isPanicked.not ) { ^this };
		isPanicked = false;
		held = panicTracks; panicTracks = nil; panicStopped = nil; panicSeqd = nil;
		sequencerTracks.do({|track| track.resumeParameterTracks(held) });
		if( panicRoutines ) {
			// the beat routine restarts on the next beat (play, quant 1): count the ticks it missed
			// (an Integer: singleFunctions are looked up by the counter)
			if( panicNextTick.notNil ) { beats = beats + (main.clock.nextTimeOnGrid(1) - panicNextTick).round.asInteger.max(0) };
			this.play;
		};
	}


	// review MEDIUM: instruments stopped by hand while panicked (i.play skips them); empty when not panicked
	panicStoppedInstruments { ^panicStopped ? IdentitySet.new }
	// instruments seq'd while panicked (and not stopped by hand since); empty when not panicked
	panicSeqdInstruments { ^panicSeqd ? IdentitySet.new }

	playInstrument {|instrument, position|

		// played by hand while panicked: no longer a hand-stopped instrument
		if( isPanicked and: { panicStopped.notNil } ) { panicStopped.remove(instrument) };
		sequencerTracks[instrument.name].play;
		// this.addToQueue(\play,(
		// 	item: sequencerTracks[instrument.name],
		// 	data: (
		// 		position: position
		// 	)
		// ));

		main.displayTracks();
	}

	// review MEDIUM: a stop while panicked takes the instrument out of what resume and i.play
	// restart (its held parameter tracks are dropped; i.play's fall-through skips it).
	// Sequencer:panic and stop stop the tracks directly, not through here.
	stopInstrument {|instrument|
		var track = sequencerTracks[instrument.name];
		if( isPanicked ) {
			if( panicTracks.notNil and: { track.notNil } ) { track.parameterTracks.do({|p| panicTracks.remove(p) }) };
			panicStopped = panicStopped ?? { IdentitySet.new };
			panicStopped.add(instrument);
			if( panicSeqd.notNil ) { panicSeqd.remove(instrument) };
		};
		sequencerTracks[instrument.name].stop();
		// this.addToQueue(\stop,(
		// 	item: sequencerTracks[instrument.name],
		// ));
		main.displayTracks();
	}


	registerInstrument {|instrument|
		this.createTrack(instrument);
	}
	unregisterInstrument {|instrument|
		this.deleteTrack(instrument);
	}


	seq {|track,parameter,key,pattern,play_parameters,test|
		^this.addPattern(track,parameter,key,pattern,play_parameters,test);
	}

	addPattern {|track,parameter,key,pattern,parameters,test|

		var patternEvent;
		var sequencerTrack;

		sequencerTrack = sequencerTracks[ track ];


		if( sequencerTrack.notNil, {

			// seq'd while panicked (it plays, R31d): no longer a hand-stopped instrument
			if( isPanicked and: { panicStopped.notNil } and: { test.isNil or: { test.asSymbol != \test } } ) {
				panicStopped.remove(sequencerTrack.instrument);
				panicSeqd = panicSeqd ?? { IdentitySet.new };
				panicSeqd.add(sequencerTrack.instrument);
			};
			patternEvent = sequencerTrack.addPattern(parameter,key,pattern,parameters,test);

			if( patternEvent.isKindOf(PatternEvent)) {

				if( patternEvent.pattern.totalDuration > 0 ) {

					var patternInfo = (
						track: track,
						pattern: pattern,
						beats:patternEvent.pattern.totalDuration,
						param:parameter,
						key:key,
						event: patternEvent
					);


					if( test.asSymbol != \test, {
						("Added pattern: "++track++"."++parameter++": "++key).postln;
					}, {
						("Test pattern: "++track++"."++parameter++": "++key).postln;
					});
					("Duration: " ++ patternEvent.pattern.totalDuration).postln;

				}
				^patternEvent;

			};

		}, {

			"Sequencer Track is nil".warn;

		});

	}
	updateSequenceInfo {|track,parameter|
		var sequencerTrack = sequencerTracks[track];
		if(sequencerTrack.notNil) {
			sequencerTrack.parameterTracks[parameter].updateSequenceInfo;
		};
	}
	removePattern {|track,parameter,key|
		var sequencerTrack = sequencerTracks[ track ];
		sequencerTrack.removePattern(parameter,key);
	}
	clearPatterns {|track,parameter|
		var sequencerTrack = sequencerTracks[ track ];
		if(sequencerTrack.notNil) {
			sequencerTrack.clearPatterns(parameter);
		};
	}

	getPattern {|track,parameter,key|
		var sequencerTrack = sequencerTracks[ track ];
		if(sequencerTrack.notNil) {
			^sequencerTrack.getPattern(parameter,key);
		};
	}

	getPatterns {|track,parameter|
		var sequencerTrack = sequencerTracks[ track ];
		if(sequencerTrack.notNil) {
			^sequencerTrack.getPatterns(parameter);
		};
	}

	setPatternParameters {|track,parameter,key,play_parameters|
		^sequencerTracks[ track ].setPatternParameters(parameter,key,play_parameters);
	}

	// the key a track is stored under: the name for any Sequenceable
	// (I8TInstrument, InstrumentGroup, ...), the object itself otherwise
	trackKey {|instrument|
		^if( instrument.isKindOf(Sequenceable), { instrument.name }, { instrument });
	}

	createTrack {|instrument|

		var key = this.trackKey(instrument);
		var isNew = sequencerTracks[key].isNil;

		if( ( instrument.isKindOf(Sequenceable) ), {
		// if( ( instrument.isKindOf(I8TInstrument) || instrument.isKindOf(InstrumentGroup) ), {

			if( isNew, {
				sequencerTracks[key] = SequencerTrack.new(instrument, main );
			}, {
				sequencerTracks[key].instrument = instrument;
			});

		}, {

			if( isNew, {
				sequencerTracks[key] = SequencerTrack.new(instrument);
			});

		});

		// For a Sequenceable this used to look the track up by the object, so it
		// never ran: only a new, empty one is played now, so re-registering an
		// instrument does not restart a track that was stopped.
		if( isNew or: { instrument.isKindOf(Sequenceable).not } ) { sequencerTracks[key].play };

	}

	deleteTrack {|instrument|

		var key = this.trackKey(instrument);

		if( sequencerTracks[key].notNil ) {
			sequencerTracks[key].stop;
			sequencerTracks.removeAt(key);
		};

		main.displayTracks();


	}

	setSpeed{|name_,speed_|
		sequencerTracks[name_].speed = speed_;
	}


	makeCanonVoice {|voice|

		var voiceStr = "";

	    voice.notes.do({|n,i|
			voiceStr = voiceStr ++ n.asString;
			if( voice.durs[i] > 0, {
				voiceStr = voiceStr ++ ":"++voice.durs[i].asString
			});
			voiceStr = voiceStr ++ " "
	    });

		^voiceStr

	}

	clearRepeatFunctions {
		repeatFunctions = IdentityDictionary.new;
	}

	// E7b: a stepAction listener failed (ParameterTrack:prStep). Warned once per listener: a listener
	// that fails on every step would otherwise warn on every step.
	prStepActionFailed {|action, error, label|
		if( stepActionWarned === action ) { ^this };
		stepActionWarned = action;
		("Sequencer: stepAction failed at % (further errors of this listener are not reported): %"
			.format(label, error.tryPerform(\errorString) ? error)).warn;
	}

	// E7: step listeners, called as stepAction is (README "Step hook"), in the order their keys were
	// added. The same key again replaces (the same function again changes nothing); a nil function removes.
	// A listener may call these: what changes applies to the rest of that step's calls, except that a key it
	// adds is called from the next step on.
	*addStepListener {|key, func|
		var i;
		if( key.isNil ) { "Sequencer.addStepListener: needs a key".warn; ^this };
		if( func.isNil ) { ^this.removeStepListener(key) };
		key = key.asSymbol;
		i = (stepListeners ? []).detectIndex {|l| l[0] === key };
		if( i.isNil ) { stepListeners = (stepListeners ? []) ++ [[key, func, false]]; ^this };
		if( stepListeners[i][1] !== func ) { stepListeners[i] = [key, func, false] };
	}
	// an unknown key does nothing
	*removeStepListener {|key|
		var kept = (stepListeners ? []).reject {|l| l[0] === key.asSymbol };
		stepListeners = if( kept.notEmpty, { kept }, { nil });
	}
	*stepListenerKeys { ^(stepListeners ? []).collect {|l| l[0] } }

	// nil when a fired step has nothing to call: the one check per step (ParameterTrack:prFireNext)
	prStepHooks { ^stepAction ?? { stepListeners } }
	*prStepListener {|key| ^stepListeners !? { stepListeners.detect {|l| l[0] === key } } }

	// call a fired step's hooks, the stepAction and then the step listeners: call.value(function) calls
	// one through I8TGuard and answers its error, or nil (track: the ParameterTrack; see its prStep)
	prCallStepHooks {|call, track|
		var keys = Sequencer.stepListenerKeys, k = -1, next;
		next = {   // (evaluated again after a hook that ended the callback: goes on with the one after it)
			while { k < keys.size } {
				k = k + 1;
				if( k == 0, {
					if( stepAction.notNil ) { this.prCallStepHook(nil, stepAction, call, track, next) };
				}, {
					// the listener as it is now: one called before it may have removed or replaced it
					Sequencer.prStepListener(keys[k - 1]) !? {|l| this.prCallStepHook(l, l[1], call, track, next) };
				});
			};
		};
		next.value;
	}

	// listener: a step listener's entry, or nil for the stepAction
	prCallStepHook {|listener, func, call, track, next|
		var server = main.server, addr = server.addr, error;
		// a function stopped half-way through its own server.bind or makeBundle (a wait, a sync, a ^, an
		// error after openBundle) leaves the server bundling, and no later step would sound
		var restoreAddr = { if( server.addr !== addr ) { server.addr = addr } };
		// a ^ in func cannot be caught, and the error it threw may fail to say what it is: either ends the
		// timeline's callback, and I8TTimeline:prWatch finds this
		timeline.hookCall = { restoreAddr.value; this.prDropStepHook(listener, func, track.label); next.value };
		error = call.value(func);
		if( error.notNil ) {
			if( listener.isNil, { this.prStepActionFailed(func, error, track.label) }, { Sequencer.prStepListenerFailed(listener, error, track.label) });
		};
		timeline.hookCall = nil;
		restoreAddr.value;
	}

	prDropStepHook {|listener, func, label|
		var what = "stepAction";
		if( listener.isNil, {
			if( stepAction === func ) { stepAction = nil };
		}, {
			what = "step listener " ++ listener[0].cs;
			if( Sequencer.prStepListener(listener[0]) === listener ) { Sequencer.removeStepListener(listener[0]) };
		});
		("Sequencer: % removed (at %): it ended the sequencer's callback (a ^ in its function, or the error above)"
			.format(what, label)).warn;
	}

	// a step listener failed: warned once per listener, like a stepAction
	*prStepListenerFailed {|listener, error, label|
		if( listener[2] ) { ^this };
		listener[2] = true;
		("Sequencer: step listener % failed at % (further errors of this listener are not reported): %"
			.format(listener[0].cs, label, error.tryPerform(\errorString) ? error)).warn;
	}

	// E7 (SYSTEM-06 §1.3): the names of the named clear snapshots (i.clear(\name), restored with
	// i.restore(\name)), sorted; [] when there are none. On the Sequencer and not on I8TMain: I8TMain
	// is an Event, so a method there would hide an instrument of the same name.
	storageNames {
		var storage = main.tryPerform(\data) !? {|data| data.tryPerform(\at, \storage) };
		^if( storage.isKindOf(Dictionary), {
			storage.keys.asArray.sort({|a, b| a.asString <= b.asString })
		}, { [] })
	}


	recLooper {|looper,layer|
		if( layer.isNil ) {
			layer = 0;
		};
		if( loopers[looper].isNil, {
			this.setupLooper( looper );
		});
		loopers[looper][layer] = \awaitingRec;
	}
	startLooper {|looper,layer|
		if( layer.isNil ) {
			layer = 0;
		};
		if( loopers[looper].isNil ) {
			"Sequencer: startLooper ignored, this looper never recorded".warn;
			^this
		};
		loopers[looper][layer] = \awaitingStart;
	}
	stopLooper {|looper,layer|
		if( layer.isNil ) {
			layer = 0;
		};
		if( loopers[looper].isNil ) {
			"Sequencer: stopLooper ignored, this looper never recorded".warn;
			^this
		};
		loopers[looper][layer] = \awaitingStop;
	}
}
