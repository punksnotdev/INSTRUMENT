// Child scenario for TestI8TLooperEndToEnd (run in its own headless sclang by
// TestI8TLooperEndToEnd:runChild; it kills the first main it builds).
//
// No server is booted: I8THeadless's fake server swallows every OSC message in
// memory (Tests/Utilities/I8THeadless.sc). /n_end replies are injected with
// thisProcess.recvOSCmessage from the fake address, so NodeWatcher / onFree fire.
//
// For a first main and again after a re-init (first main killed and its clock
// stopped, a new I8TMain built, I8TNode.graph NOT touched, the looper re-added):
//   layers 0 and 1: rec -> bar -> start -> bar -> stop -> bar
//   layer 0 again:  start -> bar -> re-rec while playing -> bar -> start -> bar
//                   (old buffer kept until the old play synth's /n_end) -> stop -> bar
// Between the two, on the first main: Cmd-. (R10: a panic -- loopers stay stopped,
// the looper and its queued rec are kept) then i.play (the rec applies on the bar).
// After every step it checks the sequencer's looper state (unchanged half a beat
// before the bar, applied half a beat after it), that the bar routine is still
// playing, and the OSC the step produced.
//
// Output: one line per check, "I8T-LOOPER <phase> ok <what>" or
// "I8T-LOOPER <phase> FAIL <what> | expected: ... | got: ... | osc: ...",
// then "I8T-LOOPER-DONE ok=<n> fail=<n>". Exit 0 when nothing failed.
(
var tempo = 8;            // beats per second on each main's clock: one 4-beat bar = 0.5 s
var nOk = 0, nFail = 0;
var net, srv, msgs, cmdName, sel, argOf, oscText, check, state, runPhase, panicPhase;

AppClock.sched(150, { "I8T-LOOPER-DONE watchdog (scenario hung)".postln; 2.exit });

// every OSC message the fake server swallowed since the last clearLog, bundles flattened
msgs = {
	var out = List.new;
	net.log.do {|e|
		if(e[0] == \msg) { out.add(e[1]) };
		if(e[0] == \bundle) { e[1].drop(1).do {|m| if(m.isArray) { out.add(m) } } };
	};
	out
};
cmdName = {|m|
	switch(m[0], 9, "s_new", 11, "n_free", 15, "n_set", 21, "g_new", 63, "p_new",
		{ m[0].asString.replace("/", "") })
};
sel = {|name, def| msgs.value.select {|m| (cmdName.(m) == name) and: { def.isNil or: { m[1].asString == def } } } };
argOf = {|m, key| var k = m.indexOf(key) ?? { m.indexOf(key.asString) }; k !? { m[k + 1] } };
oscText = { msgs.value.collect {|m| m.collect(_.asString).join(" ") }.join(" ; ") };

check = {|phase, what, cond, expected, got|
	if(cond == true) {
		nOk = nOk + 1;
		"I8T-LOOPER % ok %".format(phase, what).postln;
	} {
		nFail = nFail + 1;
		"I8T-LOOPER % FAIL % | expected: % | got: % | osc: %".format(phase, what, expected, got, oscText.value).postln;
	};
};

state = {|m, lp, layer| m.sequencer.slotAt(\loopers) !? {|d| d[lp] } !? {|d| d[layer] } };

// Runs on m.clock, so thisThread.beats is the clock's logical beat.
runPhase = {|m, phase, cond|
	Routine({ try {
		var lp, b, bufnums = (), reads = (), writes = (), nend, waitTo, alive, layerCycle;

		waitTo = {|beat| (beat - thisThread.beats).max(0).wait };
		nend = {|id| thisProcess.recvOSCmessage(Main.elapsedTime, net, 57120, ['/n_end', id, 1, -1, -1, 0]) };
		alive = {|what|
			check.(phase, what ++ ": bar routine playing", m.sequencer.barRoutine.notNil and: { m.sequencer.barRoutine.isPlaying },
				true, m.sequencer.barRoutine !? {|r| r.isPlaying });
		};

		// half a beat after a bar line
		b = ((thisThread.beats / 4).floor + 1) * 4;
		waitTo.(b + 0.5);

		m[\loop1] = Looper(0);
		lp = m[\loop1];
		check.(phase, "looper added to this main", lp.isKindOf(Looper) and: { lp.sequencer === m.sequencer },
			"Looper with this main's sequencer", [lp, lp !? { lp.sequencer === m.sequencer }]);

		// one rec -> start -> stop cycle on a layer; leaves thisThread at bar + 0.5
		layerCycle = {|layer|
			var w, r, rel;

			// ---- rec
			net.clearLog;
			lp.rec(layer);
			check.(phase, "L% rec queued".format(layer), state.(m, lp, layer) == \awaitingRec, \awaitingRec, state.(m, lp, layer));
			waitTo.(b + 3.5);
			check.(phase, "L% rec not applied before the bar".format(layer),
				(state.(m, lp, layer) == \awaitingRec) and: { sel.("b_alloc").isEmpty },
				"awaitingRec, no /b_alloc", [state.(m, lp, layer), sel.("b_alloc").size]);
			waitTo.(b + 4.5); b = b + 4;
			bufnums[layer] = lp.buffers[layer] !? (_.bufnum);
			w = sel.("s_new", "loopWrite");
			check.(phase, "L% rec applied on the bar".format(layer), state.(m, lp, layer) == \recording, \recording, state.(m, lp, layer));
			check.(phase, "L% /b_alloc 60 s mono".format(layer),
				(sel.("b_alloc").size == 1) and: { sel.("b_alloc")[0][1] == bufnums[layer] } and: { sel.("b_alloc")[0][2] == (48000 * 60) } and: { sel.("b_alloc")[0][3] == 1 },
				"one [b_alloc, %, 2880000, 1]".format(bufnums[layer]), sel.("b_alloc"));
			check.(phase, "L% loopWrite in the looper group, writing the new buffer".format(layer),
				(w.size == 1) and: { w[0][3] == 0 } and: { w[0][4] == lp.group.nodeID } and: { argOf.(w[0], \buffer) == bufnums[layer] },
				"one loopWrite, addToHead of %, buffer %".format(lp.group.nodeID, bufnums[layer]), w);
			writes[layer] = w[0] !? {|x| x[2] };
			alive.("L% rec".format(layer));

			// ---- start
			net.clearLog;
			lp.start(layer);
			check.(phase, "L% start queued".format(layer), state.(m, lp, layer) == \awaitingStart, \awaitingStart, state.(m, lp, layer));
			waitTo.(b + 3.5);
			check.(phase, "L% start not applied before the bar".format(layer),
				(state.(m, lp, layer) == \awaitingStart) and: { sel.("s_new", "loopRead").isEmpty },
				"awaitingStart, no loopRead", [state.(m, lp, layer), sel.("s_new", "loopRead").size]);
			waitTo.(b + 4.5); b = b + 4;
			r = sel.("s_new", "loopRead");
			check.(phase, "L% start applied on the bar".format(layer), state.(m, lp, layer) == \playing, \playing, state.(m, lp, layer));
			check.(phase, "L% rec synth freed on start".format(layer),
				writes[layer].notNil and: { sel.("n_free").any {|x| x.drop(1).includes(writes[layer]) } },
				"[n_free, %]".format(writes[layer]), sel.("n_free"));
			check.(phase, "L% loopRead reads the recorded buffer".format(layer),
				(r.size == 1) and: { argOf.(r[0], \buffer) == bufnums[layer] } and: { (argOf.(r[0], \duration) ? 0) > 0 }
				and: { r[0][4] == lp.group.nodeID },
				"one loopRead in group %, buffer %, duration > 0".format(lp.group.nodeID, bufnums[layer]), r);
			check.(phase, "L% no buffer freed on start".format(layer), sel.("b_free").isEmpty, "no /b_free", sel.("b_free"));
			reads[layer] = r[0] !? {|x| x[2] };
			alive.("L% start".format(layer));

			// ---- stop
			net.clearLog;
			lp.stop(layer);
			check.(phase, "L% stop queued".format(layer), state.(m, lp, layer) == \awaitingStop, \awaitingStop, state.(m, lp, layer));
			waitTo.(b + 3.5);
			check.(phase, "L% stop not applied before the bar".format(layer),
				(state.(m, lp, layer) == \awaitingStop) and: { sel.("n_set").isEmpty },
				"awaitingStop, no /n_set", [state.(m, lp, layer), sel.("n_set")]);
			waitTo.(b + 4.5); b = b + 4;
			rel = sel.("n_set").select {|x| (x[1] == reads[layer]) and: { argOf.(x, \gate).notNil } and: { argOf.(x, \gate) <= 0 } };
			check.(phase, "L% stop applied on the bar".format(layer), state.(m, lp, layer) == \stopped, \stopped, state.(m, lp, layer));
			check.(phase, "L% loopRead released, buffer kept".format(layer),
				(rel.size == 1) and: { sel.("b_free").isEmpty }, "[n_set, %, gate, 0], no /b_free".format(reads[layer]), sel.("n_set") ++ sel.("b_free"));
			alive.("L% stop".format(layer));

			// the server ends the released synth
			nend.(reads[layer]);
			0.05.wait;
			check.(phase, "L% play synth forgotten after /n_end".format(layer), lp.playSynths[layer].isNil, nil, lp.playSynths[layer]);
		};

		layerCycle.(0);
		layerCycle.(1);
		check.(phase, "layers 0 and 1 use different buffers", bufnums[0] != bufnums[1], "two bufnums", [bufnums[0], bufnums[1]]);

		// ---- layer 0 again: re-record while it plays
		{
			var old = bufnums[0], oldRead, newBuf, newRead, w;

			net.clearLog;
			lp.start(0);
			waitTo.(b + 4.5); b = b + 4;
			oldRead = sel.("s_new", "loopRead")[0] !? {|x| x[2] };
			check.(phase, "re-rec: L0 playing the first take", (state.(m, lp, 0) == \playing) and: { oldRead.notNil }
				and: { argOf.(sel.("s_new", "loopRead")[0], \buffer) == old },
				"playing, loopRead on buffer %".format(old), [state.(m, lp, 0), sel.("s_new", "loopRead")]);

			net.clearLog;
			lp.rec(0);
			waitTo.(b + 4.5); b = b + 4;
			newBuf = lp.buffers[0] !? (_.bufnum);
			w = sel.("s_new", "loopWrite");
			check.(phase, "re-rec: recording into a new buffer", (state.(m, lp, 0) == \recording) and: { newBuf.notNil } and: { newBuf != old }
				and: { sel.("b_alloc").size == 1 } and: { (w.size == 1) and: { argOf.(w[0], \buffer) == newBuf } },
				"recording, one /b_alloc and one loopWrite on a bufnum other than %".format(old), [state.(m, lp, 0), newBuf, sel.("b_alloc"), w]);
			check.(phase, "re-rec: first take not freed while it plays", sel.("b_free").isEmpty and: { sel.("n_free").every {|x| x.drop(1).includes(oldRead).not } },
				"no /b_free, play synth % kept".format(oldRead), sel.("b_free") ++ sel.("n_free"));
			alive.("re-rec");

			net.clearLog;
			lp.start(0);
			waitTo.(b + 4.5); b = b + 4;
			newRead = sel.("s_new", "loopRead")[0] !? {|x| x[2] };
			check.(phase, "re-rec: start plays the new take", (state.(m, lp, 0) == \playing) and: { newRead.notNil }
				and: { argOf.(sel.("s_new", "loopRead")[0], \buffer) == newBuf },
				"playing, loopRead on buffer %".format(newBuf), [state.(m, lp, 0), sel.("s_new", "loopRead")]);
			check.(phase, "re-rec: first take's play synth released",
				sel.("n_set").any {|x| (x[1] == oldRead) and: { (argOf.(x, \gate) ? 1) <= 0 } }, "[n_set, %, gate, 0]".format(oldRead), sel.("n_set"));
			check.(phase, "re-rec: first take's buffer still held before /n_end", sel.("b_free").isEmpty, "no /b_free", sel.("b_free"));

			net.clearLog;
			nend.(oldRead);
			0.05.wait;
			check.(phase, "re-rec: first take's buffer freed on /n_end",
				sel.("b_free").collect {|x| x[1] } == [old], "[b_free, %]".format(old), sel.("b_free"));

			net.clearLog;
			lp.stop(0);
			waitTo.(b + 4.5); b = b + 4;
			check.(phase, "re-rec: stop applied", (state.(m, lp, 0) == \stopped) and: {
				sel.("n_set").any {|x| (x[1] == newRead) and: { (argOf.(x, \gate) ? 1) <= 0 } } } and: { sel.("b_free").isEmpty },
				"stopped, [n_set, %, gate, 0], new take kept".format(newRead), [state.(m, lp, 0), sel.("n_set"), sel.("b_free")]);
			alive.("re-rec stop");
			nend.(newRead);
		}.value;

	} {|e| check.(phase, "phase threw", false, "no error", e.errorString) };
		cond.unhang;
	}).play(m.clock);
};

// R10: Cmd-. then i.play on a main whose looper ran runPhase. doOnCmdPeriod is what
// CmdPeriod.run does for the main (CmdPeriod.run itself is NOT called: it would message
// every server this client knows). Layer 2 rec is queued while panicked.
panicPhase = {|m, cond|
	var phase = "panic";
	Routine({ try {
		var lp = m[\loop1], b, waitTo;
		waitTo = {|beat| (beat - thisThread.beats).max(0).wait };
		b = ((thisThread.beats / 4).floor + 1) * 4;
		waitTo.(b + 0.5);
		m.doOnCmdPeriod;
		check.(phase, "Cmd-. panics the sequencer", m.sequencer.isPanicked == true, true, m.sequencer.isPanicked);
		check.(phase, "Cmd-. stops the bar routine", m.sequencer.barRoutine.isNil, nil, m.sequencer.barRoutine);
		check.(phase, "the looper survives Cmd-.", (m[\loop1] === lp) and: { lp.sequencer === m.sequencer }, "same Looper, same sequencer", m[\loop1]);
		net.clearLog;
		lp.rec(2);
		waitTo.(b + 4.5); b = b + 4;
		check.(phase, "L2 rec held while panicked (no bar routine)",
			(state.(m, lp, 2) == \awaitingRec) and: { sel.("b_alloc").isEmpty },
			"awaitingRec, no /b_alloc", [state.(m, lp, 2), sel.("b_alloc").size]);
		m.play;
		check.(phase, "i.play leaves the panic", m.sequencer.isPanicked.not, false, m.sequencer.isPanicked);
		waitTo.(b + 3.5);
		check.(phase, "L2 rec not applied before the bar after i.play",
			(state.(m, lp, 2) == \awaitingRec) and: { sel.("b_alloc").isEmpty },
			"awaitingRec, no /b_alloc", [state.(m, lp, 2), sel.("b_alloc").size]);
		waitTo.(b + 4.5); b = b + 4;
		check.(phase, "L2 rec applied on the bar after i.play", state.(m, lp, 2) == \recording, \recording, state.(m, lp, 2));
		check.(phase, "L2 /b_alloc and loopWrite after i.play",
			(sel.("b_alloc").size == 1) and: { sel.("s_new", "loopWrite").size == 1 },
			"one /b_alloc, one loopWrite", [sel.("b_alloc"), sel.("s_new", "loopWrite")]);
		check.(phase, "i.play: bar routine playing", m.sequencer.barRoutine.notNil and: { m.sequencer.barRoutine.isPlaying },
			true, m.sequencer.barRoutine !? {|r| r.isPlaying });
	} {|e| check.(phase, "phase threw", false, "no error", e.errorString) };
		cond.unhang;
	}).play(m.clock);
};

Routine({
	var m1, m2, cond;

	I8THeadless.setup;
	srv = I8THeadless.server;
	net = I8THeadless.netAddr;
	srv.statusWatcher.slotPut(\sampleRate, 48000); // Looper:recordBuffer needs a sample rate

	// ---- first main (the singleton, as INSTRUMENT() builds it)
	m1 = I8TMain(srv);
	m1.clock.tempo = tempo;
	cond = Condition.new;
	runPhase.(m1, "first", cond);
	cond.hang;

	// ---- Cmd-. on the first main: a panic (R10), then i.play
	cond = Condition.new;
	panicPhase.(m1, cond);
	cond.hang;

	// ---- re-init: the first main killed and its clock stopped, a new I8TMain built.
	// Before R10 Cmd-. did this (its CmdPeriod hook called kill); now it is a deliberate
	// re-init (i.kill, then INSTRUMENT() again), still the path 4529922 guards.
	// I8TNode.graph is left alone.
	m1.kill;
	m1.clock.stop;
	m2 = I8TMain(srv);
	m2.clock.tempo = tempo;
	check.("reinit", "graph still points at the first main", I8TNode.graph === m1, "graph === first main", I8TNode.graph === m1);
	check.("reinit", "new main is a different instance", m2 !== m1, "new I8TMain", m2 === m1);
	cond = Condition.new;
	runPhase.(m2, "reinit", cond);
	cond.hang;

	"I8T-LOOPER-DONE ok=% fail=%".format(nOk, nFail).postln;
	(nFail == 0).if({ 0 }, { 1 }).exit;
}).play(AppClock);
)
