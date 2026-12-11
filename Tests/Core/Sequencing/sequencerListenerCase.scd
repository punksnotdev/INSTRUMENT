// Child script for runSequencerTests.scd (S34s, S34t: E7 step listeners). Sequencer.addStepListener is
// class-level: in the runner's own process it would hear every other test's sequencer, and S34e's pin
// ("nothing set") would not hold. Run with the case name as argument:
//   QT_QPA_PLATFORM=offscreen timeout 90 sclang -l <conf> sequencerListenerCase.scd <listeners|mains>
// Posts "## ok <check>" or "## BAD <check>"; exit 0 when every check passed, 1 otherwise. No server is booted.
(
var bad = 0, mains = 0, cases = IdentityDictionary.new, spyMain, play, transcript, removeAll;
var ok = {|label, cond, detail = ""|
	if(cond == true, { ("## ok " ++ label).postln }, { bad = bad + 1; ("## BAD " ++ label ++ " " ++ detail).postln });
};

// a main on its own clock and never-booted server (every packet trapped), with two instruments
spyMain = {
	var trap = I8TSeqTestTrapAddr("127.0.0.1", 57999), m, log = List.new;
	mains = mains + 1;
	trap.record = true;
	m = (clock: TempoClock.new(8), server: Server(("hookFake" ++ mains).asSymbol, trap), trap: trap);
	m.server.latency = 0.05;
	m[\sequencer] = Sequencer.new(m);
	[\a, \b].do {|n|
		var x = I8TSeqTestSpy.new;
		x.name = n; x.log = log; x.server = m.server; x.setupSequencer(m.sequencer);
		m[n] = x;
	};
	m
};
// play three tracks for 16 beats, with a re-seq, after hooks.(main); the listeners are removed at the end
play = {|hooks|
	var m = spyMain.value, t0 = Main.elapsedTime;
	m.clock.schedAbs(0.5, {
		hooks.value(m);
		m.a.seq(\trigger, "1 2 3 4"); m.b.seq(\trigger, "5 6:0.5 7:0.5"); m.b.seq(\amp, "0.1 0.2");
		nil
	});
	m.clock.schedAbs(8.5, { m.a.seq(\trigger, "8 9"); nil });
	m.clock.schedAbs(16.6, { m.sequencer.stop; m.keys = Sequencer.stepListenerKeys; removeAll.value; m.done = true; nil });
	while { (m.done != true) and: { (Main.elapsedTime - t0) < 15 } } { 0.1.wait };
	m
};
removeAll = { Sequencer.stepListenerKeys.do {|k| Sequencer.removeStepListener(k) } };
// the steps and the bundles they sent, in order, with their beats
transcript = {|m|
	m.a.log.collect {|e| "%|%|%".format(e[0].round(1e-6), e[1], e[2]) } ++ ["--"] ++
	m.trap.captured.select {|c| c[2].any {|msg| msg[0].asString == "/spy" } }
		.collect {|c| "%|%|%".format(m.clock.secs2beats(c[0]).round(1e-6), c[1], c[2].collect {|msg| msg.join(" ") }) }
};

cases[\listeners] = {
	var f = { 1 }, g = { 2 }, keys = { Sequencer.stepListenerKeys }, seq = spyMain.value.sequencer;
	var plain, m, n, count = IdentityDictionary.new, hit = {|k| count[k] = (count[k] ? 0) + 1 };
	var order = List.new, infos = List.new, throws, late, target, cond = Condition.new;

	// ---- the set
	ok.("no listener by default, and then a step has nothing to call", keys.value.isEmpty and: { seq.prStepHooks.isNil });
	Sequencer.addStepListener(\x, f); Sequencer.addStepListener(\y, f);
	ok.("two keys", keys.value == [\x, \y], keys.value);
	ok.("a listener is something to call", seq.prStepHooks.notNil);
	Sequencer.addStepListener(\x, f); Sequencer.addStepListener("y", g);
	ok.("the same key again replaces in place; a String is its Symbol", (keys.value == [\x, \y]) and: { Sequencer.prStepListener(\y)[1] === g }, keys.value);
	Sequencer.removeStepListener(\nobody); Sequencer.removeStepListener(nil); Sequencer.addStepListener(nil, f);
	ok.("an unknown or nil key does nothing", keys.value == [\x, \y], keys.value);
	Sequencer.addStepListener(\x, nil);
	ok.("a nil function removes", keys.value == [\y], keys.value);
	Sequencer.removeStepListener("y");
	ok.("removing the last leaves nothing to call", keys.value.isEmpty and: { seq.prStepHooks.isNil }, keys.value);

	plain = play.value;
	n = plain.a.log.size;
	ok.("the reference run played", n > 40, n);

	// ---- isolation: listeners that throw, wait, write into info, remove themselves, change the set
	throws = {
		hit.(\throws);
		Array.with(1, 2, 3, Error((if(count[\reAdded].notNil) { "boom again" } { "boom" }) ++ " <<" ++ count[\throws] ++ ">>").throw)
	};
	target = { hit.(\target); order.add(\target) };
	late = { hit.(\late) };
	m = play.({|m|
		m.sequencer.stepAction = {|tn, pn, ev, err, sb, info| hit.(\action); order.add(\action); info.keys.asArray.do {|k| info[k] = \junk } };
		Sequencer.addStepListener(\self, { hit.(\self); order.add(\self); Sequencer.removeStepListener(\self) });
		Sequencer.addStepListener(\changer, {
			hit.(\changer); order.add(\changer);
			Sequencer.removeStepListener(\victim);
			Sequencer.addStepListener(\target, target);
			Sequencer.addStepListener(\late, late);
		});
		Sequencer.addStepListener(\throws, throws);
		Sequencer.addStepListener(\waits, { hit.(\waits); (0.1 + (count[\waits] * 0.001)).wait });
		Sequencer.addStepListener(\writes, {|tn, pn, ev, err, sb, info| hit.(\writes); info.keys.asArray.do {|k| info[k] = \junk } });
		Sequencer.addStepListener(\victim, { hit.(\victim) });
		Sequencer.addStepListener(\target, { hit.(\oldTarget) });
		Sequencer.addStepListener(\rec, {|tn, pn, ev, err, sb, info| hit.(\rec); infos.add([info, thisThread.beats]) });
		// the same function again: still the same listener, so no second warning; another one warns anew
		m.clock.schedAbs(8.3, { count[\reAdded] = 1; Sequencer.addStepListener(\throws, throws); nil });
		m.clock.schedAbs(12.3, { Sequencer.addStepListener(\throws, { hit.(\throws); hit.(\other); Error("other <<" ++ count[\other] ++ ">>").throw }); nil });
	});
	ok.("sound and timing as with no listener", transcript.(m) == transcript.(plain));
	ok.("every step calls the stepAction and each listener once", [\action, \changer, \throws, \waits, \writes, \target, \rec].every {|k| count[k] == n }, [n, count]);
	ok.("the stepAction first, then the listeners in the order of their keys", order.asArray.keep(7) == [\action, \self, \changer, \target, \action, \changer, \target], order.keep(7));
	ok.("a listener that removes itself is not called again", count[\self] == 1, count[\self]);
	ok.("one removed or replaced from inside a call is not called any more", count[\victim].isNil and: { count[\oldTarget].isNil }, count);
	ok.("one added from inside a call is called from the next step on", count[\late] == (n - 1), [n, count[\late]]);
	ok.("each gets its own info", infos.every {|r| (r[0][\main] === m) and: { r[0][\beat] == r[1] } and: { r[0][\step].isKindOf(Integer) } });

	// ---- listeners stopped half-way through a bundle of their own
	m = play.({|m|
		Sequencer.addStepListener(\bindWait, { m.server.bind { m.server.sendMsg("/x"); 0.1.wait } });
		Sequencer.addStepListener(\sync, { m.server.makeBundle(0.1, { m.server.sendMsg("/x"); m.server.sync; m.server.sendMsg("/y") }) });
		Sequencer.addStepListener(\openThrow, { m.server.openBundle; Error("openThrow").throw });
		Sequencer.addStepListener(\cond, { m.server.makeBundle(0.1, { m.server.sendMsg("/x"); cond.wait; m.server.sendMsg("/y") }) });
		m.clock.schedAbs(10.3, { cond.test = true; cond.signal; nil });
	});
	ok.("a bundle left open by a listener does not mute the server", (transcript.(m) == transcript.(plain)) and: { m.server.addr === m.trap }, m.server.addr.class);

	// ---- listeners that leave with a ^
	count.clear;
	m = play.({|m|
		m.sequencer.stepAction = { hit.(\action) };
		Sequencer.addStepListener(\before, { hit.(\before) });
		Sequencer.addStepListener(\hat1, "{ ^nil }".interpret);
		Sequencer.addStepListener(\hat2, "{ ^0.5 }".interpret);
		Sequencer.addStepListener(\hat3, m.b.hatOn("6"));
		Sequencer.addStepListener(\hat4, "{|m| { m.server.bind { m.server.sendMsg(\"/x\"); ^nil } } }".interpret.(m));
		Sequencer.addStepListener(\after, { hit.(\after) });
	});
	ok.("a listener with a ^ costs no step and doubles none", transcript.(m) == transcript.(plain), [n, m.a.log.size]);
	ok.("it is removed, the others stay", m[\keys] == [\before, \after], m[\keys]);
	ok.("every step still calls all the others", [\action, \before, \after].every {|k| count[k] == n }, [n, count]);

	// the stepAction too; and only the function with the ^ goes, not one it has just set in its own place
	count.clear;
	target = { hit.(\target) };
	m = play.({|m|
		m.sequencer.stepAction = "{|seq, new| { seq.stepAction = new; ^nil } }".interpret.(m.sequencer, target);
		Sequencer.addStepListener(\swap, "{|new| { Sequencer.addStepListener(\\swap, new); ^nil } }".interpret.(target));
		Sequencer.addStepListener(\after, { hit.(\after) });
	});
	ok.("a stepAction with a ^ costs no step and doubles none", transcript.(m) == transcript.(plain), [n, m.a.log.size]);
	ok.("a function set from inside the one with the ^ stays", (m.sequencer.stepAction === target) and: { m[\keys] == [\swap, \after] }, m[\keys]);
	ok.("it is called from the next step on, the other listeners for every step", (count[\target] == ((n - 1) * 2)) and: { count[\after] == n }, [n, count]);
};

// real mains on I8THeadless's fake server
cases[\mains] = {
	var rows = List.new, m1, m2, m3, net, def, start, window, vals, sounds;
	I8THeadless.setup;
	net = I8THeadless.netAddr;
	def = SynthDef(\e7hook, {|out = 0, amp = 0.1| Out.ar(out, SinOsc.ar(440, 0, amp * Line.kr(1, 0, 0.05, doneAction: 2))) });
	start = {|m, name| m.tempo = 960; m.put(name, def); m.nodes[name].seq(\trigger, "1 2"); 1.wait };
	Sequencer.addStepListener(\tool, {|tn, pn, ev, err, sb, info| rows.add([info[\main], tn, ev[\val]]) });

	m1 = I8THeadless.makeMain(false);
	start.(m1, \x);
	ok.("a main's steps reach the listener", rows.notEmpty and: { rows.every {|r| r[0] === m1 } }, rows.size);
	m1.kill; rows.clear; 0.5.wait;
	ok.("a killed main calls nothing", rows.isEmpty, rows.size);

	m2 = I8THeadless.makeMain(false);
	start.(m2, \x);
	ok.("the listener outlives kill and a new main", (m2 !== m1) and: { Sequencer.stepListenerKeys == [\tool] } and: { rows.notEmpty } and: { rows.every {|r| r[0] === m2 } }, rows.size);

	m2.cmdPeriod; m2.clock.clear; rows.clear; 0.5.wait;
	ok.("Cmd-. stops the steps", rows.isEmpty, rows.size);
	m2.play; 1.wait;
	ok.("the listener outlives Cmd-.", (Sequencer.stepListenerKeys == [\tool]) and: { rows.notEmpty }, rows.size);

	m3 = I8THeadless.makeMain;
	m3.sequencer.stepAction = {};
	start.(m3, \y);
	rows.clear; 0.5.wait;
	ok.("info.main tells two mains apart", [[m2, \x], [m3, \y]].every {|p| rows.any {|r| (r[0] === p[0]) and: { r[1] == p[1] } } }
		and: { rows.every {|r| ((r[0] === m2) and: { r[1] == \x }) or: { (r[0] === m3) and: { r[1] == \y } } } }, rows.collect {|r| r[1] }.asSet);
	ok.("the stepAction is per sequencer", m2.sequencer.stepAction.isNil);
	m2.stop; 0.5.wait;

	// rests, ? and | on a real player: the hook fires, and event.val is as written whatever the player did
	window = {|pattern|
		m3.nodes[\y].seq(\trigger, pattern);
		0.8.wait;   // past the bar line
		rows.clear; net.clearLog;
		0.8.wait;
		vals = rows.collect {|r| r[2] };
		sounds = net.log.count {|e| (e[0] == \bundle) and: { e[1].any {|msg| msg.isArray and: { (msg[0] == 9) or: { msg[0].asString == "/s_new" } } } } };
	};
	window.("1 2");
	ok.("a played step makes a synth", (vals.size > 8) and: { sounds == vals.size }, [vals.size, sounds]);
	window.("r");
	ok.("a rest calls the hook with \"r\" and makes none", (vals.size > 8) and: { sounds == 0 } and: { vals.every {|v| v == "r" } }, [vals.size, sounds]);
	window.("1?0");
	ok.("a ? step that does not play calls the hook with the choice as written", (vals.size > 8) and: { sounds == 0 }
		and: { vals.every {|v| v == (operation: \maybe, val: "1", probability: "0") } }, [vals.size, sounds, vals.first]);
	window.("1|2");
	ok.("a | step calls the hook with the choice as written", (vals.size > 8) and: { sounds == vals.size }
		and: { vals.every {|v| v == (operation: \or, val: ["1", "2"]) } }, [vals.size, sounds, vals.first]);
};

Routine({
	var name = thisProcess.argv.first.asSymbol;
	("## case " ++ name).postln;
	try { cases[name].value } {|e| ok.("the case ran", false, e.errorString) };
	if(bad == 0, { "## completed".postln; 0.exit }, { 1.exit });
}).play(AppClock);
)
