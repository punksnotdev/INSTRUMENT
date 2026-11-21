// Live-coding crash harness (headless, no server booted, no OSC sent).
//
// Builds a fresh I8TMain on I8THeadless's fake server for every case, starts
// two healthy tracks (a witness \w that counts its events, and \k), lets them
// play, then throws one realistic live-coding mistake at it inside `try` and
// keeps the clock running a few bars so play-time errors surface too.
//
//   QT_QPA_PLATFORM=offscreen timeout 400 sclang -l <conf.yaml> Tests/Integration/crashHarness.scd
//
// conf.yaml: includePaths: [<repo>/Classes, <repo>/Extensions, <repo>/Tests]
// Env:
//   I8T_CRASH_ONLY=12,40   run only these case ids
//   I8T_CRASH_SKIP=7       skip these ids (e.g. a case that hangs the interpreter)
//   I8T_CRASH_FROM=40      start at this case id
//   I8T_CRASH_OUT=file.tsv append one TSV row per case as soon as it finishes
// A case that hangs the interpreter (an infinite loop cannot be interrupted
// from sclang) stops the run; Tests/Integration/runCrashHarness.sh detects the
// stall, records the case as HANG and resumes after it.
//
// Result per case:
//   PASS   no error at call time or play time, witness kept playing, bar/beat routines alive
//   THROW  the call itself threw (performer sees an error, nothing is scheduled)
//   ASYNC  a playing routine threw after the call (bar/beat/track routine dies)
//   STALL  no error, but the witness track stopped producing events
//   (flags after the result: bar-dead, beat-dead, witness-stalled)
// Witness window: `bars` bars from the call. For the \go and \transport cases
// (i.clear / i.restore / i.go / i.k.go act on the next bar line since R9) the
// window starts at the bar line after the call instead, so a call that silences
// everything on that bar line is a STALL, not a PASS from the events still
// played before it (review 2b; case #117 i.clear(nil) went 0 -> 3 before the bar).
// Column "lk" = how likely a performer is to make this mistake mid-set
// (5 = every set, 1 = exotic). It is a judgment call, not a measurement.
//
// Exit code: always 0 when the harness itself completed (the table is the
// output); 2 when the watchdog fired.
(
var cases = List.new, add, frames, recv, routinesOf, alive, installHandlers, runCase, only, skip, from, out, writeRow;
var bar = 0.25;           // seconds per bar at the harness tempo (1920 bpm -> clock tempo 16, 4 beats/bar)
var badPatterns = ["", "   ", "((", "1 2)", ":", "x", "%3/8", "1%0/0", "60:0", "60:-1", "60x0", "ñandú ü 🎹 ∆"];
var skipFrames = IdentitySet[
	'Object:doesNotUnderstand', 'Object:primitiveFailed', 'Object:throw', 'Object:halt',
	'Exception:throw', 'Error:throw', 'Thread:handleError', 'Function:handleError',
	'Meta_Exception:new', 'Meta_Error:new', 'Meta_MethodError:new',
	'Meta_DoesNotUnderstandError:new', 'Meta_PrimitiveFailedError:new',
	'Meta_BinaryOpFailureError:new', 'Object:performBinaryOpOnSomething',
	'Object:getBackTrace'
];

add = {|lk, area, desc, func, bars = 2, check|
	cases.add((id: cases.size + 1, lk: lk, area: area, desc: desc, func: func, bars: bars, check: check,
		afterBar: #[\go, \transport].includes(area)))
};

// top Method frames of a DebugFrame chain, stopping at the harness's own try
frames = {|frame, n = 6|
	var list = List.new;
	while { frame.notNil and: { list.size < n } } {
		var d = frame.functionDef, s;
		if( d.isKindOf(Method) ) {
			s = "%:%".format(d.ownerClass.name, d.name).asSymbol;
			if( #['Function:try', 'Function:prTry', 'Function:protect'].includes(s) ) {
				frame = nil
			} {
				if( skipFrames.includes(s).not ) { list.add(s) };
			};
		};
		frame !? { frame = frame.caller };
	};
	list.join(" < ")
};

recv = {|e|
	if( e.respondsTo(\receiver) ) { " [receiver: %]".format(e.receiver.class.name) } { "" }
};

// every Routine a main owns, with a label
routinesOf = {|m|
	var list = List.new;
	try {
		list.add(\bar -> m.sequencer.barRoutine);
		list.add(\beat -> m.sequencer.beatRoutine);
		m.sequencer.sequencerTracks.keysValuesDo {|tn, tr|
			tr.parameterTracks.keysValuesDo {|pn, pt|
				list.add("%.%".format(tn, pn).asSymbol -> pt.slotAt(\routine));
			};
		};
	} {};
	list
};

alive = {|r| r.notNil and: { r.state != 6 } };   // 6 = done (stopped or died)

// route errors of the main's routines into `sink` (they otherwise just die
// with a post-window dump), then let the routine die exactly as before
installHandlers = {|m, sink|
	routinesOf.(m).do {|a|
		var r = a.value;
		if( r.notNil and: { r.exceptionHandler.isNil } ) {
			r.exceptionHandler = {|err|
				sink.add((where: a.key, err: err.errorString ++ recv.(err),
					bt: (err.protectedBacktrace !? { frames.(err.protectedBacktrace) ++ " <<try<< " } ? "") ++ frames.(err.getBackTrace)));
				Error.handling = false;
				nil.halt;
			};
		};
	};
};

runCase = {|c|
	var m, res, w, w0, poll, setupErr, outcome, barBeats, now;
	res = (id: c.id, lk: c.lk, area: c.area, desc: c.desc, async: List.new, notes: List.new, err: "", bt: "");
	"@@ CASE % %".format(c.id, c.desc).postln;

	setupErr = try {
		m = I8THeadless.makeMain;
		m.tempo = 1920;
		w = I8TCrashPlayer(I8THeadless.synthDef(m, \test), main_: m).crashOn_(inf);
		m.put(\w, w);
		m.w.seq("1 1 1 1");
		m.k = "test";
		m.k.seq("1 0 1 0");
		nil
	} {|e| e };

	if( setupErr.notNil ) {
		res.result = \SETUP; res.err = setupErr.errorString ++ recv.(setupErr); res.bt = frames.(setupErr.protectedBacktrace);
	} {
		poll = Routine({ loop { installHandlers.(m, res.async); 0.005.wait } }).play(AppClock);
		(bar * 1.2).wait;                                  // tracks are now playing
		w0 = w.calls;
		// c[\func], not c.func: an Event *calls* a stored Function on c.func
		// the try's value goes to a plain variable first: in sclang 3.13 a caught
		// error that unwound through a collect frame corrupts pending operands
		// (here: res, the receiver of result_)
		outcome = try { c[\func].value(m); \PASS } {|e|
			res.err = e.errorString ++ recv.(e);
			res.bt = frames.(e.protectedBacktrace);
			\THROW
		};
		res.result = outcome;
		installHandlers.(m, res.async);
		if( c[\afterBar] == true ) {
			// wait for the bar line after the call (+ 0.01 s), count the witness from there
			barBeats = (m.sequencer.tryPerform(\timeSignature) !? {|t| t.tryPerform(\beats) }) ? 4;
			now = m.clock.beats;
			(((((now / barBeats).floor + 1) * barBeats) - now) / m.clock.tempo + 0.01).wait;
			w0 = w.calls;
			res.notes.add("witness counted from the bar line after the call");
		};
		(bar * c.bars + 0.05).wait;
		poll.stop;
		res.witnessEvents = w.calls - w0;
		res.barAlive = alive.(m.sequencer.tryPerform(\barRoutine));
		res.beatAlive = alive.(m.sequencer.tryPerform(\beatRoutine));
		if( c[\check].notNil ) {
			try { c[\check].value(m, res) } {|e| res.notes.add("check threw: " ++ e.errorString) };
		};
		if( (res.result == \PASS) and: { res.async.notEmpty } ) { res.result = \ASYNC };
		if( (res.result == \PASS) and: { res.witnessEvents == 0 } ) { res.result = \STALL };
		I8THeadless.disposeMain(m);
	};
	res
};

// ------------------------------------------------------------------ cases
// m = a playing I8TMain with \w (witness) and \k ("test" synth, "1 0 1 0").

// unknown instruments / typo synth names
add.(5, \unknown, "i.nope.seq(\"1 0 1 0\")", {|m| m.nope.seq("1 0 1 0") });
add.(5, \unknown, "i.k2 = \"nopeSynth\"; i.k2.seq(\"1\")  (typo in synth name)", {|m| m.k2 = "nopeSynth"; m.k2.seq("1") });
add.(4, \unknown, "i.nope.stop", {|m| m.nope.stop });
add.(4, \unknown, "i.nope.amp = 0.5", {|m| m.nope.amp = 0.5 });
add.(4, \unknown, "i.nope.fm.seq(\"1 2\")", {|m| m.nope.fm.seq("1 2") });
add.(3, \unknown, "i[\\k3] = \\nopeSynth (assignment only)", {|m| m[\k3] = \nopeSynth });

// pattern strings: seq (trigger) and note
badPatterns.do {|p| add.(5, \pattern, "i.k.seq(%)".format(p.cs), {|m| m.k.seq(p) }) };
badPatterns.do {|p| add.(4, \pattern, "i.k.note(%)".format(p.cs), {|m| m.k.note(p) }) };
add.(4, \pattern, "i.k.seq(\"1 0 1 0\") control (should PASS)", {|m| m.k.seq("1 0 1 0") });
add.(4, \pattern, "i.k.seq(\\amp, \"0.5 x 1\")", {|m| m.k.seq(\amp, "0.5 x 1") });

// nil / wrong-typed args
add.(3, \args, "i.k.seq(nil)", {|m| m.k.seq(nil) });
add.(3, \args, "i.k.seq(\\amp)  (forgot the pattern)", {|m| m.k.seq(\amp) });
add.(3, \args, "i.k.seq(\\amp, nil)", {|m| m.k.seq(\amp, nil) });
add.(2, \args, "i.k.seq(1.5)", {|m| m.k.seq(1.5) });
add.(2, \args, "i.k.seq(())", {|m| m.k.seq(()) });
add.(3, \args, "i.k.seq([])", {|m| m.k.seq([]) });
add.(2, \args, "i.k.seq([nil])", {|m| m.k.seq([nil]) });
add.(2, \args, "i.k.seq([\"1\", nil])", {|m| m.k.seq(["1", nil]) });
add.(2, \args, "i.k.seq([[]])  (multi-pattern path)", {|m| m.k.seq([[]]) });
add.(3, \args, "i.k.seq([[\"1 0\"], [\"1 1\"]])  (multi-pattern)", {|m| m.k.seq([["1 0"], ["1 1"]]) });
add.(3, \args, "i.k.seq = \"1 1\"  (setter form)", {|m| m.k.seq = "1 1" });

add.(4, \rm, "i.k.rm(\\nope)  (no such parameter)", {|m| m.k.rm(\nope) });
add.(4, \rm, "i.k.rm(\\trigger, 99)  (no such pattern key)", {|m| m.k.rm(\trigger, 99) });
add.(3, \rm, "i.k.rm(\\trigger, \"x\")", {|m| m.k.rm(\trigger, "x") });
add.(3, \rm, "i.k.rm(5)", {|m| m.k.rm(5) });
add.(3, \rm, "i.k.rm; i.k.rm  (twice)", {|m| m.k.rm; m.k.rm });
add.(3, \rm, "i.k.fm.rm  (param never sequenced)", {|m| m.k.fm.rm });

add.(4, \speed, "i.k.speed(0)", {|m| m.k.speed(0) });
add.(3, \speed, "i.k.speed(-1)", {|m| m.k.speed(-1) });
add.(3, \speed, "i.k.speed(nil)", {|m| m.k.speed(nil) });
add.(3, \speed, "i.k.speed(\"2\")", {|m| m.k.speed("2") });
add.(2, \speed, "i.k.speed(inf)", {|m| m.k.speed(inf) });
add.(2, \speed, "i.k.speed(1e-9)", {|m| m.k.speed(1e-9) });
add.(3, \speed, "i.k.speed = 0", {|m| m.k.speed = 0 });

add.(3, \x, "i.k.x(0)", {|m| m.k.x(0) });
add.(3, \x, "i.k.x(-1)", {|m| m.k.x(-1) });
add.(3, \x, "i.k.x(nil)", {|m| m.k.x(nil) });
add.(2, \x, "i.k.x(\"2\")", {|m| m.k.x("2") });
add.(2, \x, "i.k.x(inf)", {|m| m.k.x(inf) });

add.(5, \fx, "i.k.fx = \\nopeFx", {|m| m.k.fx = \nopeFx });
add.(4, \fx, "i.k.fx(\"nopeFx\")", {|m| m.k.fx("nopeFx") });
add.(3, \fx, "i.k.fx(nil)", {|m| m.k.fx(nil) });
add.(2, \fx, "i.k.fx(123)", {|m| m.k.fx(123) });
add.(4, \fx, "i.k.seq(\\fx, \"nope1 nope2\")  (play-time fx names)", {|m| m.k.seq(\fx, "nope1 nope2") });
add.(3, \fx, "i.fx_(\\k, \\nopeFx)  (mixer fx chain)", {|m| m.fx_(\k, \nopeFx) });
add.(3, \fx, "i.fx = \\nopeFx", {|m| m.fx = \nopeFx });

add.(4, \amp, "i.k.amp = nil", {|m| m.k.amp = nil });
add.(3, \amp, "i.k.amp = \"loud\"", {|m| m.k.amp = "loud" });
add.(3, \amp, "i.k.amp = -1", {|m| m.k.amp = -1 });
add.(2, \amp, "i.k.amp = inf", {|m| m.k.amp = inf });
add.(3, \amp, "i.k.amp(nil)", {|m| m.k.amp(nil) });

add.(3, \octave, "i.k.octave = nil  (then notes)", {|m| m.k.octave = nil; m.k.note("0 2 4") });
add.(3, \octave, "i.k.octave = \"x\"  (then notes)", {|m| m.k.octave = "x"; m.k.note("0 2 4") });
add.(2, \octave, "i.k.octave = 100  (then notes)", {|m| m.k.octave = 100; m.k.note("0 2 4") });
add.(3, \octave, "i.k.seq(\\octave, \"3 x 5\")", {|m| m.k.seq(\octave, "3 x 5"); m.k.note("0 2 4") });

add.(3, \clock, "i.k.clock = 0", {|m| m.k.clock = 0 });
add.(3, \clock, "i.k.clock = nil", {|m| m.k.clock = nil });
add.(2, \clock, "i.k.clock = -1", {|m| m.k.clock = -1 });
add.(2, \clock, "i.k.clock = \"2\"", {|m| m.k.clock = "2" });
add.(2, \clock, "i.k.clock = 1000", {|m| m.k.clock = 1000 });

add.(3, \go, "i.k.go(nil)", {|m| m.k.go(nil) });
add.(2, \go, "i.k.go(\"x\")", {|m| m.k.go("x") });
add.(3, \go, "i.k.go(-1)", {|m| m.k.go(-1) });
add.(2, \go, "i.k.go(1e9)", {|m| m.k.go(1e9) });
add.(3, \go, "i.go(nil)", {|m| m.go(nil) });
add.(2, \go, "i.go(\"x\")", {|m| m.go("x") });

add.(3, \shuffle, "i.k.shuffle(nil)", {|m| m.k.shuffle(nil) });
add.(2, \shuffle, "i.k.shuffle(\"x\")", {|m| m.k.shuffle("x") });
add.(2, \shuffle, "i.k.shuffle(0.5, 0)  (grid 0)", {|m| m.k.shuffle(0.5, 0) });
add.(2, \shuffle, "i.k.shuffle(2)  (amount > 1)", {|m| m.k.shuffle(2) });

add.(3, \tempo, "i.tempo = 0", {|m| m.tempo = 0 });
add.(3, \tempo, "i.tempo = nil", {|m| m.tempo = nil });
add.(2, \tempo, "i.tempo = -120", {|m| m.tempo = -120 });
add.(3, \tempo, "i.tempo = \"120\"", {|m| m.tempo = "120" });
add.(4, \tempo, "i.bpm = 140  (is it applied?)", {|m| m.bpm = 140 }, 2, {|m, res|
	if( m.tempo.round(0.001) != 140 ) { res.notes.add("SILENT: bpm_ did not change tempo (tempo is %)".format(m.tempo)) };
});

// reassigning while playing
add.(4, \reassign, "i.k = \"test2\" while playing (other synth)", {|m| m.k = "test2" });
add.(4, \reassign, "i.k = (a: 'test', b: 'test2') while playing (instrument -> group)", {|m| m.k = (a: 'test', b: 'test2') }, 2, {|m, res|
	res.notes.add("i.k is now a %".format(m.k.class.name));
});
add.(3, \reassign, "i.g = (a: 'test'); i.g = \"test\"  (group -> instrument)", {|m| m.g = (a: 'test'); m.g = "test" }, 2, {|m, res|
	res.notes.add("i.g is now a %".format(m.g.class.name));
});
add.(4, \reassign, "i.k = nil; i.k.seq(\"1\")", {|m| m.k = nil; m.k.seq("1") }, 2, {|m, res|
	res.notes.add("after i.k = nil, i.k is %".format(m.k.class.name));
});
add.(3, \removed, "i.removeNode(\\k); i.k.seq(\"1\")", {|m| m.removeNode(\k); m.k.seq("1") });
add.(3, \removed, "i.free(i.k); i.k.seq(\"1\")", {|m| m.free(m.k); m.k.seq("1") });
add.(2, \removed, "i.k.kill; i.k.seq(\"1\")", {|m| m.k.kill; m.k.seq("1") });
add.(3, \removed, "x = i.k; i.k = \"test2\"; x.seq(\"1 1\")  (stale handle)", {|m| var x = m.k; m.k = "test2"; x.seq("1 1") });

// clear / restore / stop / play, twice and in odd orders
add.(4, \transport, "i.restore  (never cleared)", {|m| m.restore });
add.(4, \transport, "i.restore(\\nope)", {|m| m.restore(\nope) });
add.(3, \transport, "i.clear; i.clear; i.restore; i.restore", {|m| m.clear; m.clear; m.restore; m.restore });
add.(3, \transport, "i.clear(\\a); i.restore(\\a); i.restore(\\a)", {|m| m.clear(\a); m.restore(\a); m.restore(\a) });
add.(3, \transport, "i.restore(\\a) before any named clear", {|m| m.restore(\a) });
add.(3, \transport, "i.stop; i.stop; i.play; i.play", {|m| m.stop; m.stop; m.play; m.play });
add.(3, \transport, "i.play; i.play  (already playing)", {|m| m.play; m.play }, 2, {|m, res|
	res.notes.add("bar routine alive: %".format(alive.(m.sequencer.barRoutine)));
});
add.(3, \transport, "i.k.stop; i.k.stop; i.k.play; i.k.play", {|m| m.k.stop; m.k.stop; m.k.play; m.k.play });
add.(3, \transport, "i.stop; i.k.seq(\"1\"); i.play", {|m| m.stop; m.k.seq("1"); m.play });
add.(3, \transport, "i.pause; i.play", {|m| m.pause; m.play });
add.(2, \transport, "i.kill; i.k.seq(\"1\")", {|m| m.kill; m.k.seq("1") });
add.(2, \transport, "i.clear(nil); i.restore(\"a\")  (string name)", {|m| m.clear(nil); m.restore("a") }, 2, {|m, res|
	var st = m.tryPerform(\data) !? {|d| d.tryPerform(\storage) };
	res.notes.add("snapshot a stored: %".format(st.notNil and: { st.keys.any {|k| k.asString == "a" } }));
});

// groups
add.(3, \group, "i.g = []", {|m| m.g = [] });
add.(3, \group, "i.g = [nil]", {|m| m.g = [nil] });
add.(3, \group, "i.g = [\\nope]", {|m| m.g = [\nope] });
add.(3, \group, "i.g = [\\test, nil]", {|m| m.g = [\test, nil] });
add.(3, \group, "i.g = (a: nil)", {|m| m.g = (a: nil) });
add.(4, \group, "i.g = (a: \\nope)", {|m| m.g = (a: \nope) });
add.(3, \group, "i.g = (); i.g.seq(\"1\")", {|m| m.g = (); m.g.seq("1") });
add.(3, \group, "i.g = (); i.g.amp = 0.5", {|m| m.g = (); m.g.amp = 0.5 });
add.(3, \group, "i.g = (); i.g.speed(2)", {|m| m.g = (); m.g.speed(2) });
add.(4, \group, "i.g = (a: 'test'); i.g.zz.seq(\"1\")  (unknown member)", {|m| m.g = (a: 'test'); m.g.zz.seq("1") });
add.(3, \group, "i.g = (a: 'test'); i.g.seq(nil)", {|m| m.g = (a: 'test'); m.g.seq(nil) });
add.(3, \group, "i.g = (a: 'test'); i.g.rm(\\nope)", {|m| m.g = (a: 'test'); m.g.rm(\nope) });
add.(3, \group, "i.g = (a: 'test'); i.g.fx = \\nopeFx", {|m| m.g = (a: 'test'); m.g.fx = \nopeFx });

// chords / degrees / roman numerals / key
add.(4, \harmony, "i.k.chord(\"I IV V\") control (should PASS)", {|m| m.k.chord("I IV V") });
add.(4, \harmony, "i.k.chord(\"Q7 ZZ\")", {|m| m.k.chord("Q7 ZZ") });
add.(4, \harmony, "i.k.chord(\"I IVx V\")", {|m| m.k.chord("I IVx V") });
add.(3, \harmony, "i.k.chord(\"vii°7 bVII9 #iv\")", {|m| m.k.chord("vii°7 bVII9 #iv") });
add.(3, \harmony, "i.k.chord(\"Cmaj Xm\")", {|m| m.k.chord("Cmaj Xm") });
add.(3, \harmony, "i.k.chord(\"\")", {|m| m.k.chord("") });
add.(3, \harmony, "i.k.chord(nil)", {|m| m.k.chord(nil) });
add.(4, \harmony, "i.k.degree(\"0 2 b\")", {|m| m.k.degree("0 2 b") });
add.(3, \harmony, "i.k.degree(\"100 -50\")", {|m| m.k.degree("100 -50") });
add.(3, \harmony, "i.k.degree(nil)", {|m| m.k.degree(nil) });
add.(4, \harmony, "i.key = \\nope", {|m| m.key = \nope; m.k.degree("0 2 4") });
add.(4, \harmony, "i.key = 'Hm'", {|m| m.key = 'Hm'; m.k.degree("0 2 4") });
add.(3, \harmony, "i.scale = \\notAScale", {|m| m.scale = \notAScale; m.k.degree("0 2 4") });
add.(2, \harmony, "i.key = 123", {|m| m.key = 123; m.k.degree("0 2 4") });
add.(3, \harmony, "i.k.key = \\nope (per-instrument)", {|m| m.k.key = \nope; m.k.degree("0 2 4") });
add.(3, \harmony, "i.seq(\\key, \"Dm:2 Zz C\")  (global key track)", {|m| m.seq(\key, "Dm:2 Zz C") });

// parameter proxies on unknown params
add.(5, \param, "i.k.nopeParam.seq(\"1 2 3\")", {|m| m.k.nopeParam.seq("1 2 3") });
add.(4, \param, "i.k.nopeParam = 3", {|m| m.k.nopeParam = 3 });
add.(3, \param, "i.k.nopeParam.rm", {|m| m.k.nopeParam.rm });
add.(3, \param, "i.k.nopeParam.clear; .reset; .stop", {|m| m.k.nopeParam.clear; m.k.nopeParam.reset; m.k.nopeParam.stop });
add.(4, \param, "i.k.fm.seq(\"a b c\")", {|m| m.k.fm.seq("a b c") });
add.(3, \param, "i.k.fm.seq([nil, 1])", {|m| m.k.fm.seq([nil, 1]) });
add.(3, \param, "i.k.fm.seq(nil)", {|m| m.k.fm.seq(nil) });
add.(3, \param, "i.k.fm = nil", {|m| m.k.fm = nil });

// errors inside a playing ParameterTrack routine / beat routine
add.(3, \inject, "one bad event in i.boom's trigger track (3rd event throws)", {|m|
	m.boom = I8TCrashPlayer(I8THeadless.synthDef(m, \test), main_: m).crashOn_(3);
	m.boom.seq("1 1 1 1");
	m.boom.fm.seq("1 2 3 4");
}, 4, {|m, res|
	var tr = m.sequencer.sequencerTracks[\boom];
	res.notes.add("boom.trigger alive: %, boom.fm alive: %, k.trigger alive: %, boom triggers seen: %".format(
		alive.(tr.parameterTracks[\trigger].slotAt(\routine)),
		alive.(tr.parameterTracks[\fm].slotAt(\routine)),
		alive.(m.sequencer.sequencerTracks[\k].parameterTracks[\trigger].slotAt(\routine)),
		m.boom.calls));
});
add.(3, \inject, "i.every(1, { nil.foo })  (error in a repeat function)", {|m| m.every(1, { nil.foo }) }, 3);
add.(3, \inject, "i.when(n, { nil.foo })  (error in a single function)", {|m|
	m.when(m.sequencer.slotAt(\beats) + 2, { nil.foo })
}, 3);
add.(2, \inject, "i.every(\"4\", {...})  (non-integer time)", {|m| m.every("4", { 1 }) });

// ------------------------------------------------------------------ run
only = "I8T_CRASH_ONLY".getenv !? {|s| s.split($,).collect(_.asInteger).asSet };
skip = ("I8T_CRASH_SKIP".getenv ? "").split($,).reject(_.isEmpty).collect(_.asInteger).asSet;
from = ("I8T_CRASH_FROM".getenv ? "1").asInteger;
out = "I8T_CRASH_OUT".getenv;

writeRow = {|r|
	var file, isNew;
	if( out.notNil ) {
		isNew = File.exists(out).not;
		file = File(out, "a");
		if( isNew ) { file.write("id\tlk\tresult\tarea\tdesc\tflags\tcall_error\tcall_backtrace\tplay_errors\tnotes\n") };
		file.write([r.id, r.lk, r.result, r.area, r.desc, r.flags, r.err, r.bt,
			r.async.collect { |a| "[%] % @ %".format(a.where, a.err, a.bt) }.join(" | "),
			r.notes.join("; ")].collect { |x| x.asString.replace("\t", " ").replace("\n", " ") }.join("\t") ++ "\n");
		file.close;
	};
};

AppClock.sched(cases.size * 3 + 60, { "crashHarness: watchdog fired".postln; 2.exit });

Routine({
	var results = List.new, t0 = Main.elapsedTime, throws, counts = Dictionary.new;
	var short = {|s, n = 150| s = s.asString.replace("\n", " "); if( s.size > n ) { s.keep(n) ++ "…" } { s } };

	I8THeadless.setup;
	Exception.debug = false;

	cases.do {|c|
		var r, flags;
		if( (c.id >= from) and: { only.isNil or: { only.includes(c.id) } } and: { skip.includes(c.id).not } ) {
			r = runCase.(c);
			flags = List.new;
			if( r.barAlive == false ) { flags.add("bar-dead") };
			if( r.beatAlive == false ) { flags.add("beat-dead") };
			if( r.witnessEvents == 0 ) { flags.add("witness-stalled") };
			r.flags = flags.join(",");
			writeRow.(r);
			results.add(r);
		};
	};

	"\n==== crashHarness: % cases in % s (fake server, % OSC packets swallowed, none sent) ====".format(
		results.size, (Main.elapsedTime - t0).round(0.1), I8THeadless.sentCount).postln;
	results.do {|r|
		counts[r.result] = (counts[r.result] ? 0) + 1;
		"% lk% %  %  %%".format(r.id.asString.padLeft(3), r.lk, r.result.asString.padRight(5), r.area.asString.padRight(9), r.desc,
			if( r.flags.isEmpty ) { "" } { "  {" ++ r.flags ++ "}" }).postln;
		if( r.err.size > 0 ) { ("        call : " ++ short.(r.err)).postln; ("          at : " ++ r.bt).postln };
		r.async.do {|a| ("        play : [%] %".format(a.where, short.(a.err))).postln; ("          at : " ++ a.bt).postln };
		r.notes.do {|n| ("        note : " ++ n).postln };
	};
	"counts: %".format(counts.asSortedArray.collect {|kv| "% %".format(kv[0], kv[1]) }.join(", ")).postln;

	"\n==== not PASS, most likely first ====".postln;
	throws = results.reject { |r| r.result == \PASS and: { r.flags.isEmpty } and: { r.notes.select { |n| n.beginsWith("SILENT") }.isEmpty } };
	throws.sort { |a, b| (a.lk > b.lk) or: { (a.lk == b.lk) and: { a.id < b.id } } };
	throws.do {|r|
		var why = if( r.err.size > 0 ) { r.err } { r.async.collect { |a| "[%] %".format(a.where, a.err) }.join(" | ") };
		if( why.size == 0 ) { why = r.notes.join("; ") };
		"% lk% %  %  ->  %".format(r.id.asString.padLeft(3), r.lk, r.result.asString.padRight(5), r.desc, short.(why, 110)).postln;
	};

	"@@ DONE".postln;
	0.exit;
}).play(AppClock);
)
