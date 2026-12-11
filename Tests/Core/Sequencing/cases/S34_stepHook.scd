// S34 (seq-core E7b, plan PLAN-i8t-sequencer-core-2026-11-21 §3.6 and E7; SYSTEM-06 §1): the step
// hook. Sequencer:stepAction, nil by default, is called once per fired event after its trigger as
//   stepAction.value(trackName, paramName, event, triggerError, stepBeats, info)
// with the live event and, in info, SYSTEM's telemetry and playhead fields (ParameterTrack:prStep).
// A listener that throws or waits never reaches the timeline, the sound or the other tracks.
{|h|
// a listener that records [trackName, paramName, event, triggerError, stepBeats, info, beats, seconds]
var rec = {|m| {|tn, pn, ev, err, sb, info| m.calls = m.calls.add([tn, pn, ev, err, sb, info, thisThread.beats, thisThread.seconds]) } };
var near = {|a, b| if(a.isNumber and: { b.isNumber }, { (a.asFloat - b).abs < 1e-9 }, { a == b }) };   // (asFloat: -2147483648.abs is negative)
var sameRows = {|got, want| (got.size == want.size) and: { got.every {|r, i| r.size == want[i].size and: { r.every {|x, k| near.(x, want[i][k]) } } } } };
// the pin scenario: two instruments, two slots with repeat and x, a parameter track, a re-seq on a bar
var pinSetup = {|m, listener|
	h.ownServer(m); m.server.addr.record = true;
	m.a = h.inst(m, \a); m.a.server = m.server;
	m.b = h.inst(m, \b); m.b.server = m.server; m.b.log = m.a.log;
	if(listener.notNil) { m.sequencer.stepAction = listener };
	m.clock.schedAbs(0.5, {
		m.sequencer.addPattern(\a, \trigger, 0, "1 2:0.5 3:0.5", [repeat: 2]);
		m.sequencer.addPattern(\a, \trigger, 1, "4x2 5");
		m.b.seq(\amp, "0.1 0.2 0.3");
		m.b.seq(\trigger, "7 8:0.5 9:1.5");
		nil
	});
	m.clock.schedAbs(9.5, { m.sequencer.addPattern(\a, \trigger, 0, "6 7"); nil });
};
// what the spies logged and what went out, up to beat 22: "beat|param|val" and "beat|latency|messages"
var transcript = {|m|
	var log = (m.a.log ? []).select {|e| e[0] < 22 }.collect {|e| "%|%|%".format(e[0].round(1e-6), e[1], e[2]) };
	var bundles = (m.trap.captured ? []).collect {|c| [m.clock.secs2beats(c[0]), c] }
		.select {|x| (x[0] < 22) and: { x[1][2].any {|msg| msg[0].asString == "/spy" } } }   // (not what a listener sent)
		.collect {|x| "%|%|%".format(x[0].round(1e-6), x[1][1], x[1][2].collect {|msg| msg.join(" ") }.join(";")) };
	(log ++ ["--"] ++ bundles).join("\n")
};
// S34e's transcript: captured on the branch, then confirmed equal on 26450e6 (the base, no hook: S34e
// passes there), 2026-12-06
var pinGolden = [
		"4.0|amp|0.1", "4.0|trigger|1", "4.0|trigger|7", "5.0|amp|0.2",
		"5.0|trigger|2", "5.0|trigger|8", "5.5|trigger|3", "5.5|trigger|9",
		"6.0|amp|0.3", "6.0|trigger|1", "7.0|amp|0.1", "7.0|trigger|2",
		"7.0|trigger|7", "7.5|trigger|3", "8.0|amp|0.2", "8.0|trigger|4",
		"8.0|trigger|8", "8.5|trigger|9", "9.0|amp|0.3", "9.0|trigger|4",
		"10.0|amp|0.1", "10.0|trigger|5", "10.0|trigger|7", "11.0|amp|0.2",
		"11.0|trigger|1", "11.0|trigger|8", "11.5|trigger|9", "12.0|amp|0.3",
		"12.0|trigger|6", "13.0|amp|0.1", "13.0|trigger|7", "13.0|trigger|7",
		"14.0|amp|0.2", "14.0|trigger|4", "14.0|trigger|8", "14.5|trigger|9",
		"15.0|amp|0.3", "15.0|trigger|4", "16.0|amp|0.1", "16.0|trigger|5",
		"16.0|trigger|7", "17.0|amp|0.2", "17.0|trigger|6", "17.0|trigger|8",
		"17.5|trigger|9", "18.0|amp|0.3", "18.0|trigger|7", "19.0|amp|0.1",
		"19.0|trigger|4", "19.0|trigger|7", "20.0|amp|0.2", "20.0|trigger|4",
		"20.0|trigger|8", "20.5|trigger|9", "21.0|amp|0.3", "21.0|trigger|5",
		"--", "4.0|0.05|/spy 0.1;/spyNested 0.1", "4.0|0.05|/spy 1;/spyNested 1", "4.0|0.05|/spy 7;/spyNested 7",
		"5.0|0.05|/spy 0.2;/spyNested 0.2", "5.0|0.05|/spy 2;/spyNested 2", "5.0|0.05|/spy 8;/spyNested 8", "5.5|0.05|/spy 3;/spyNested 3",
		"5.5|0.05|/spy 9;/spyNested 9", "6.0|0.05|/spy 0.3;/spyNested 0.3", "6.0|0.05|/spy 1;/spyNested 1", "7.0|0.05|/spy 0.1;/spyNested 0.1",
		"7.0|0.05|/spy 2;/spyNested 2", "7.0|0.05|/spy 7;/spyNested 7", "7.5|0.05|/spy 3;/spyNested 3", "8.0|0.05|/spy 0.2;/spyNested 0.2",
		"8.0|0.05|/spy 4;/spyNested 4", "8.0|0.05|/spy 8;/spyNested 8", "8.5|0.05|/spy 9;/spyNested 9", "9.0|0.05|/spy 0.3;/spyNested 0.3",
		"9.0|0.05|/spy 4;/spyNested 4", "10.0|0.05|/spy 0.1;/spyNested 0.1", "10.0|0.05|/spy 5;/spyNested 5", "10.0|0.05|/spy 7;/spyNested 7",
		"11.0|0.05|/spy 0.2;/spyNested 0.2", "11.0|0.05|/spy 1;/spyNested 1", "11.0|0.05|/spy 8;/spyNested 8", "11.5|0.05|/spy 9;/spyNested 9",
		"12.0|0.05|/spy 0.3;/spyNested 0.3", "12.0|0.05|/spy 6;/spyNested 6", "13.0|0.05|/spy 0.1;/spyNested 0.1", "13.0|0.05|/spy 7;/spyNested 7",
		"13.0|0.05|/spy 7;/spyNested 7", "14.0|0.05|/spy 0.2;/spyNested 0.2", "14.0|0.05|/spy 4;/spyNested 4", "14.0|0.05|/spy 8;/spyNested 8",
		"14.5|0.05|/spy 9;/spyNested 9", "15.0|0.05|/spy 0.3;/spyNested 0.3", "15.0|0.05|/spy 4;/spyNested 4", "16.0|0.05|/spy 0.1;/spyNested 0.1",
		"16.0|0.05|/spy 5;/spyNested 5", "16.0|0.05|/spy 7;/spyNested 7", "17.0|0.05|/spy 0.2;/spyNested 0.2", "17.0|0.05|/spy 6;/spyNested 6",
		"17.0|0.05|/spy 8;/spyNested 8", "17.5|0.05|/spy 9;/spyNested 9", "18.0|0.05|/spy 0.3;/spyNested 0.3", "18.0|0.05|/spy 7;/spyNested 7",
		"19.0|0.05|/spy 0.1;/spyNested 0.1", "19.0|0.05|/spy 4;/spyNested 4", "19.0|0.05|/spy 7;/spyNested 7", "20.0|0.05|/spy 0.2;/spyNested 0.2",
		"20.0|0.05|/spy 4;/spyNested 4", "20.0|0.05|/spy 8;/spyNested 8", "20.5|0.05|/spy 9;/spyNested 9", "21.0|0.05|/spy 0.3;/spyNested 0.3",
		"21.0|0.05|/spy 5;/spyNested 5"
	].join("\n");
var pinCheck = {|m, f|
	var t = transcript.(m);
	if(t != pinGolden) { f.add("transcript differs from the base's (26450e6). Got:\n" ++ t) };
};
[
	(
		name: "S34a E7b hook arguments: names, the live event, cycle/index/slot/patternKey/rep/step, patternString, positions, stepBeats",
		beats: 20,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, {
				m.sequencer.stepAction = rec.(m);
				m.sequencer.addPattern(\a, \trigger, 0, "1 2", [repeat: 2]);
				m.sequencer.addPattern(\a, \trigger, 1, "3:0.5 4:0.5 5");
				nil
			});
		},
		check: {|m|
			var f = List.new, pt = h.pt(m, \a), calls = m.calls ? [], want, got;
			// beat, val, cycle, index, slot, patternKey, rep, step, event.idx, position, stepBeats, patternString, cycleStart
			want = [
				[4, "1", 0, 0, 0, 0, 0, 0, 0, 0, 1, "1 2", 4],
				[5, "2", 0, 1, 0, 0, 0, 1, 1, 1, 1, "1 2", 4],
				[6, "1", 0, 2, 0, 0, 1, 0, 0, 2, 1, "1 2", 4],
				[7, "2", 0, 3, 0, 0, 1, 1, 1, 3, 1, "1 2", 4],
				[8, "3", 0, 4, 1, 1, 0, 0, 0, 4, 0.5, "3:0.5 4:0.5 5", 4],
				[8.5, "4", 0, 5, 1, 1, 0, 1, 1, 4.5, 0.5, "3:0.5 4:0.5 5", 4],
				[9, "5", 0, 6, 1, 1, 0, 2, 2, 5, 1, "3:0.5 4:0.5 5", 4],
				[10, "1", 1, 0, 0, 0, 0, 0, 0, 0, 1, "1 2", 10]
			];
			got = calls.keep(8).collect {|c| var i = c[5];
				[i[\beat], c[2][\val].asString, i[\cycle], i[\index], i[\slot], i[\patternKey], i[\rep], i[\step], c[2][\idx], i[\position], c[4], i[\patternString], i[\cycleStart]] };
			h.expect(f, sameRows.(got, want), "fields: got % want %".format(got.asCompileString, want.asCompileString));
			// every key reads as info.key too: none is the name of an Event method (Object:source would answer the Event)
			calls.first !? {|c| var clash = c[5].keys.select {|k| Event.new.respondsTo(k) };
				h.expect(f, clash.isEmpty, "info keys that Event answers itself: %".format(clash)) };
			calls.keep(8).do {|c, k| var i = c[5];
				h.expect(f, (c[0] == \a) and: { c[1] == \trigger } and: { c[3].isNil }, "call %: names % %, triggerError %".format(k, c[0], c[1], c[3]));
				h.expect(f, i[\instrument] === m.a, "call %: info.instrument is not the instrument".format(k));
				h.expect(f, near.(i[\cycleBeats], 6), "call %: cycleBeats % (want 6)".format(k, i[\cycleBeats]));
				h.expect(f, near.(c[6], i[\beat]), "call %: thisThread.beats in the listener % != info.beat %".format(k, c[6], i[\beat]));
				h.expect(f, pt.newSequenceInfo.array.any {|e| e === c[2] }, "call %: event is not the adopted sequence's own object".format(k));
				h.expect(f, i[\latency] == m.server.latency, "call %: latency %".format(k, i[\latency]));
			};
			f
		}
	),
	(
		// the time tag: info.time is the logical time the step's bundle was sent with plus its latency,
		// so a listener's sendBundle(info.latency, ...) carries the sound's time tag (SYSTEM's /sys/ev)
		name: "S34b E7b info.time equals the step's bundle time tag; the listener runs at the instant's logical time",
		beats: 16,
		setup: {|m|
			h.ownServer(m); m.server.addr.record = true;
			m.a = h.inst(m, \a); m.a.server = m.server;
			m.clock.schedAbs(0.5, { m.sequencer.stepAction = rec.(m); m.a.seq(\trigger, "1 2:0.5 3:0.5 4"); nil });
			m.clock.schedAbs(8.3, { m.server.latency = 0.3; nil });
			m.clock.schedAbs(12.3, { m.server.latency = nil; nil });
		},
		check: {|m|
			var f = List.new, cap = m.server.addr.captured ? [], calls = m.calls ? [];
			h.expect(f, [0.05, 0.3, nil].every {|x| calls.any {|c| c[5][\latency] == x } }, "not every latency was seen: %".format(calls.collect {|c| c[5][\latency] }));
			h.expect(f, calls.size >= 8, "only % calls".format(calls.size));
			h.expect(f, cap.size == calls.size, "% bundles for % calls (want one each)".format(cap.size, calls.size));
			calls.do {|c, k| var i = c[5], b = cap[k];
				if(b.isNil) { f.add("call %: no bundle".format(k)) } {
					h.expect(f, i[\time] == (b[0] + (b[1] ? 0)), "call %: info.time % != bundle time %".format(k, i[\time], b[0] + (b[1] ? 0)));
					h.expect(f, c[7] == b[0], "call %: listener's thisThread.seconds % != the bundle's logical time %".format(k, c[7], b[0]));
					h.expect(f, b[2].any {|msg| (msg[0].asString == "/spy") and: { msg[1].asString == c[2][\val].asString } },
						"call %: bundle % is not the step's (%)".format(k, b[2], c[2][\val]));
				};
			};
			f
		}
	),
	(
		// stepBeats = event.duration / speed, with the pattern speed (in the duration) and the track speed
		name: "S34c E7b stepBeats, positions and cycle fields at pattern speed 2 and track speed 2",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.sequencer.setSpeed(\a, 2);
			m.clock.schedAbs(0.5, {
				m.sequencer.stepAction = rec.(m);
				m.sequencer.addPattern(\a, \trigger, 0, "1:2 1 1:0.5", [speed: 2]);
				nil
			});
		},
		check: {|m|
			var f = List.new, calls = m.calls ? [], got, want;
			// beat, stepBeats, position, cycle, index, cycleStart, cycleBeats
			want = [[4, 0.5, 0, 0, 0, 4, 0.875], [4.5, 0.25, 1, 0, 1, 4, 0.875], [4.75, 0.125, 1.5, 0, 2, 4, 0.875],
				[4.875, 0.5, 0, 1, 0, 4.875, 0.875]];
			got = calls.keep(4).collect {|c| var i = c[5]; [i[\beat], c[4], i[\position], i[\cycle], i[\index], i[\cycleStart], i[\cycleBeats]] };
			h.expect(f, sameRows.(got, want), "got % want %".format(got.asCompileString, want.asCompileString));
			f
		}
	),
	(
		name: "S34d E7b a failed trigger is passed as triggerError; the hook still runs for it",
		beats: 12,
		setup: {|m|
			m.a = h.inst(m, \a); m.a.throwOn = "2";
			m.clock.schedAbs(0.5, { m.sequencer.stepAction = rec.(m); m.a.seq(\trigger, "1 2 3 4"); nil });
		},
		check: {|m|
			var f = List.new, calls = (m.calls ? []).keep(4);
			h.expect(f, calls.collect {|c| c[2][\val].asString } == ["1", "2", "3", "4"], "calls for % (want 1 2 3 4)".format(calls.collect {|c| c[2][\val] }));
			h.expect(f, calls.collect {|c| c[3].notNil } == [false, true, false, false], "triggerError per call: %".format(calls.collect {|c| c[3] }));
			h.expect(f, (calls[1] !? {|c| c[3].tryPerform(\errorString) } ? "").contains("spy throw on 2"), "the error is not the trigger's");
			f
		}
	),
	(
		// untouched == base: nothing sets the hook, so the sound and the OSC are the base's
		name: "S34e E7b pin: stepAction is nil by default and nil changes nothing: transcript identical to the base's",
		beats: 22,
		setup: {|m| m.hookAtStart = m.sequencer.tryPerform(\stepAction); pinSetup.(m, nil) },
		check: {|m| var f = List.new; h.expect(f, m.hookAtStart.isNil, "stepAction is not nil by default"); pinCheck.(m, f); f }
	),
	(
		name: "S34e2 E7b a listener that does nothing changes nothing: transcript identical to the base's",
		beats: 22,
		setup: {|m| pinSetup.(m, {|...args| m.noop = (m.noop ? 0) + 1 }) },
		check: {|m| var f = List.new; h.expect(f, (m.noop ? 0) > 20, "the listener ran % times".format(m.noop)); pinCheck.(m, f); f }
	),
	(
		name: "S34f E7b a listener set at 4.5 and unset at 8.5 while playing: called for 5..8 only, the sound unchanged",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(4.5, { m.sequencer.stepAction = rec.(m); nil });
			m.clock.schedAbs(8.5, { m.sequencer.stepAction = nil; nil });
		},
		check: {|m|
			var f = List.new, beats = (m.calls ? []).collect {|c| c[5][\beat] };
			h.expect(f, sameRows.(beats.collect {|b| [b] }, [[5], [6], [7], [8]]), "called on % (want 5 6 7 8)".format(beats));
			h.expect(f, h.sameEvents(m.a.vals(4, 16), (4..15).collect {|b| [b, (((b - 4) % 4) + 1).asString] }), "grid: %".format(m.a.vals(4, 16)));
			f
		}
	),
	(
		name: "S34g E7b set twice = set once: one call per step",
		beats: 12,
		setup: {|m|
			m.a = h.inst(m, \a);
			// (m[\hookFn], not m.hookFn: an Event evaluates a Function it holds when read as a method)
			m.clock.schedAbs(0.5, { var l = rec.(m); m[\hookFn] = l; m.sequencer.stepAction = l; m.sequencer.stepAction = l; m.a.seq(\trigger, "1 2 3 4"); nil });
		},
		check: {|m|
			var f = List.new, beats = (m.calls ? []).collect {|c| c[5][\beat] }.select {|b| b < 8 };
			h.expect(f, m.sequencer.stepAction === m[\hookFn], "the slot holds another object");
			h.expect(f, sameRows.(beats.collect {|b| [b] }, [[4], [5], [6], [7]]), "calls on % (want 4 5 6 7)".format(beats));
			f
		}
	),
	(
		// a listener that throws (with operands pending) on one track and waits on the other: both
		// tracks keep their grid and the listener keeps being called
		name: "S34h E7b a listener that throws or waits never stops a track or the timeline",
		beats: 16,
		setup: {|m|
			m.a = h.inst(m, \a); m.b = h.inst(m, \b);
			m.sequencer.stepAction = {|tn|
				m.hookN = (m.hookN ? 0) + 1;
				if(tn == \a, { Array.with(1, 2, 3, nil.i8tSeqTestPending) }, { 0.1.wait });
			};
			m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4"); m.b.seq(\trigger, "5 6:0.5 7:0.5"); nil });
		},
		check: {|m|
			var f = List.new;
			h.expect(f, h.sameEvents(m.a.vals(4, 16), (4..15).collect {|b| [b, (((b - 4) % 4) + 1).asString] }), "a: %".format(m.a.vals(4, 16)));
			h.expect(f, h.sameEvents(m.b.vals(4, 8), [[4, "5"], [5, "6"], [5.5, "7"], [6, "5"], [7, "6"], [7.5, "7"]]), "b: %".format(m.b.vals(4, 8)));
			h.expect(f, (m.hookN ? 0) >= (m.a.vals(4, inf).size + m.b.vals(4, inf).size), "listener ran % times for % steps".format(m.hookN, m.a.vals(4, inf).size + m.b.vals(4, inf).size));
			f
		}
	),
	(
		name: "S34i E7b 20,000 throwing listener calls on 20 tracks: exit 0, every track on its grid, one warning",
		hang: \hook20k, script: "sequencerHookCase.scd", timeout: 120,
		posts: ["## completed", "stepAction failed at", "boom <<1>>"],
		noPosts: ["boom <<2>>"]
	),
	(
		// a slot of length 0 lies on the next cycle's downbeat; its repetitions are one event
		name: "S34k E7b a slot of length 0 (\"3:0\" x3) reports rep 0, step 0 at its position",
		beats: 12,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, {
				m.sequencer.stepAction = rec.(m);
				m.sequencer.addPattern(\a, \trigger, 0, "1 2");
				m.sequencer.addPattern(\a, \trigger, 1, "3:0", [repeat: 3]);
				nil
			});
		},
		check: {|m|
			var f = List.new, got = (m.calls ? []).select {|c| c[2][\val].asString == "3" }.keep(2)
				.collect {|c| var i = c[5]; [i[\beat], i[\slot], i[\rep], i[\step], i[\position]] };
			h.expect(f, sameRows.(got, [[6, 1, 0, 0, 2], [8, 1, 0, 0, 2]]), "got %".format(got.asCompileString));
			f
		}
	),
	(
		// "1 2:0" x2: rep 1's "1" replaces rep 0's "2" (same position), and rep 1's "2" lies on the
		// slot's end (the next cycle's downbeat): rep 1, step 1, not a third repetition
		name: "S34l E7b a last step of length 0 in the last repetition reports that repetition",
		beats: 12,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.sequencer.stepAction = rec.(m); m.sequencer.addPattern(\a, \trigger, 0, "1 2:0", [repeat: 2]); nil });
		},
		check: {|m|
			var f = List.new, got = (m.calls ? []).keep(3).collect {|c| var i = c[5]; [i[\beat], c[2][\val].asString, i[\rep], i[\step], i[\position]] };
			h.expect(f, sameRows.(got, [[4, "1", 0, 0, 0], [5, "1", 1, 0, 1], [6, "2", 1, 1, 2]]), "got %".format(got.asCompileString));
			f
		}
	),
	(
		// E2 lets a trigger move its own track. The hook describes the step as it was fired, not the layout
		// the trigger left: at 5 the trigger of "2" jumps to 0 (the anchor moves to 5); at 8 the trigger of
		// "4" (index 3) re-seqs to two steps and jumps, so the new layout has no index 3
		name: "S34m E7b a trigger that jumps or re-lays its own track: the hook still describes the fired step",
		beats: 12,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.a.hook = {|spy, v|
				if((v.asString == "2") and: { m.jumped.isNil }) { m.jumped = true; m.sequencer.go(0, true) };
				if((v.asString == "4") and: { m.relaid.isNil }) {
					m.relaid = true;
					m.sequencer.addPattern(\a, \trigger, 0, "7 8");
					m.sequencer.go(0, true);
				};
			};
			m.clock.schedAbs(0.5, { m.sequencer.stepAction = rec.(m); m.a.seq(\trigger, "1 2 3 4"); nil });
		},
		check: {|m|
			// beat, val, index, position, cycleStart, cycleBeats, patternString
			var f = List.new, want = [
				[4, "1", 0, 0, 4, 4, "1 2 3 4"], [5, "2", 1, 1, 4, 4, "1 2 3 4"],
				[5, "1", 0, 0, 5, 4, "1 2 3 4"], [6, "2", 1, 1, 5, 4, "1 2 3 4"], [7, "3", 2, 2, 5, 4, "1 2 3 4"],
				[8, "4", 3, 3, 5, 4, "1 2 3 4"], [8, "7", 0, 0, 8, 2, "7 8"], [9, "8", 1, 1, 8, 2, "7 8"]
			];
			var got = (m.calls ? []).keep(8).collect {|c| var i = c[5];
				[i[\beat], c[2][\val].asString, i[\index], i[\position], i[\cycleStart], i[\cycleBeats], i[\patternString]] };
			h.expect(f, sameRows.(got, want), "got % want %".format(got.asCompileString, want.asCompileString));
			f
		}
	),
	(
		// the re-seq at 5.5 waits for the bar line 8: until then the hook describes what plays
		name: "S34v E7 a re-seq that waits for its bar line does not change what the hook reports before it",
		beats: 12,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.sequencer.stepAction = rec.(m); m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(5.5, { m.sequencer.addPattern(\a, \trigger, 0, "7 8", [repeat: 2]); nil });
		},
		check: {|m|
			var f = List.new, got = (m.calls ? []).keep(7).collect {|c| var i = c[5]; [i[\beat], i[\patternString], i[\rep], i[\step]] };
			h.expect(f, sameRows.(got, [[4, "1 2 3 4", 0, 0], [5, "1 2 3 4", 0, 1], [6, "1 2 3 4", 0, 2], [7, "1 2 3 4", 0, 3],
				[8, "7 8", 0, 0], [9, "7 8", 0, 1], [10, "7 8", 1, 0]]), "got %".format(got.asCompileString));
			f
		}
	),
	(
		name: "S34n E7 info.main is the main whose track fired the step",
		beats: 8,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.sequencer.stepAction = rec.(m); m.a.seq(\trigger, "1 2"); nil });
		},
		check: {|m|
			var f = List.new, calls = m.calls ? [];
			h.expect(f, calls.notEmpty and: { calls.every {|c| c[5][\main] === m } }, "info.main: %".format(calls.collect {|c| c[5][\main].class }));
			f
		}
	),
	(
		// pins what the README says (the real player's side is in S34t)
		name: "S34o E7 rests, ? and | call the hook: event.val is \"r\" or \\r, or the choice as written",
		beats: 20,
		setup: {|m|
			m.a = h.inst(m, \a); m.b = h.inst(m, \b); m.c = h.inst(m, \c);
			m.clock.schedAbs(0.5, {
				m.sequencer.stepAction = rec.(m);
				m.a.seq(\trigger, "1 r  2%1/2 1?0 1|2");
				m.b.seq(\trigger, [5, nil]);
				nil
			});
		},
		check: {|m|
			var f = List.new, vals = {|name, n| (m.calls ? []).select {|c| c[0] == name }.keep(n).collect {|c| c[2][\val] } };
			var a = vals.(\a, 7), b = vals.(\b, 2);
			h.expect(f, a.keep(5) == ["1", "r", \r, "2", \r], "written rest, extra space, Euclid gap: %".format(a.asCompileString));
			h.expect(f, a[5] == (operation: \maybe, val: "1", probability: "0"), "1?0: %".format(a[5].asCompileString));
			h.expect(f, a[6] == (operation: \or, val: ["1", "2"]), "1|2: %".format(a[6].asCompileString));
			h.expect(f, b == [5, \r], "a nil in an array: %".format(b.asCompileString));
			f
		}
	),
	(
		name: "S34p E7 event.idx is the index in the expanded pattern: (1 2)x2 gives 0 1 2 3",
		beats: 8,
		setup: {|m|
			m.a = h.inst(m, \a);
			m.clock.schedAbs(0.5, { m.sequencer.stepAction = rec.(m); m.a.seq(\trigger, "(1 2)x2"); nil });
		},
		check: {|m|
			var f = List.new, got = (m.calls ? []).keep(4).collect {|c| c[2][\idx] };
			h.expect(f, got == [0, 1, 2, 3], "idx %".format(got));
			f
		}
	)
] ++ [
	// a stepAction stopped half-way through a bundle of its own (the E7b review: it left the server
	// bundling, and nothing sounded any more). The last one is signalled later: its stopped thread must not go on
	["waits inside server.bind", {|m| { m.server.bind { m.server.sendMsg("/x"); 0.1.wait } } }],
	["syncs inside server.makeBundle", {|m| { m.server.makeBundle(0.1, { m.server.sendMsg("/x"); m.server.sync; m.server.sendMsg("/y") }) } }],
	["opens a bundle and throws", {|m| { m.server.openBundle; Error("S34q").throw } }],
	["waits inside makeBundle for a Condition signalled later", {|m|
		var c = Condition.new;
		m.clock.schedAbs(12.3, { c.test = true; c.signal; nil });
		{ m.server.makeBundle(0.1, { m.server.sendMsg("/x"); c.wait; m.server.sendMsg("/y") }) }
	}]
].collect {|x| (
	name: "S34q E7 a stepAction that % does not mute the server: transcript identical to the base's".format(x[0]),
	beats: 22,
	setup: {|m| pinSetup.(m, x[1].(m)) },
	check: {|m| var f = List.new; pinCheck.(m, f); h.expect(f, m.server.addr === m.trap, "server.addr was left a %".format(m.server.addr.class)); f }
) } ++ [
	// a stepAction that ends the instant (the E7b review: the track was silenced for it)
	["leaves with a ^ in interpreted code", {|m| "{ ^nil }".interpret }],
	["leaves with a ^ and a number (which reschedules the clock item)", {|m| "{ ^0.5 }".interpret }],
	["leaves with a ^ and a number below 0 (which reschedules it at once)", {|m| "{ ^-1 }".interpret }],
	["leaves, on one value, with the ^ of a method that has returned", {|m| I8TSeqTestSpy.new.hatOn("8") }],
	["leaves with a ^ inside server.bind", {|m| "{|m| { m.server.bind { m.server.sendMsg(\"/x\"); ^nil } } }".interpret.(m) }],
	["throws an error whose errorString throws", {|m| { I8TSeqTestBadError.new.throw } }]
].collect {|x| (
	name: "S34r E7 a stepAction that % is removed; no track stops, no step is lost or doubled".format(x[0]),
	beats: 22,
	setup: {|m| pinSetup.(m, x[1].(m)) },
	check: {|m| var f = List.new; pinCheck.(m, f); h.expect(f, m.sequencer.stepAction.isNil, "the stepAction is still set"); f }
) } ++ [
	(
		// a ^ in a hook is told from any other error that ends the instant: here the stand-in server throws
		// for a's step at 9, outside every guard
		name: "S34u E7 an error in a track's own step is still the track's: a is silenced, the stepAction stays",
		beats: 14,
		setup: {|m|
			m.server = (latency: 0.05, makeBundle: {|ev, lat, func| func.value; if(m.boom == true) { m.boom = false; Error("S34u stand-in server failed").throw } });
			m.a = h.inst(m, \a); m.b = h.inst(m, \b);
			m.a.hook = {|spy, v| if((v.asString == "2") and: { thisThread.beats > 8.5 }) { m.boom = true } };
			m.clock.schedAbs(0.5, { m.sequencer.stepAction = rec.(m); m.a.seq(\trigger, "1 2 3 4"); m.b.seq(\trigger, "5 6 7 8"); nil });
		},
		check: {|m|
			var f = List.new, calls = (m.calls ? []).select {|c| c[5][\beat] > 9.5 };
			h.expect(f, m.sequencer.stepAction.notNil, "the stepAction was removed");
			h.expect(f, m.a.vals(9.5).isEmpty, "a played on: %".format(m.a.vals(9.5)));
			h.expect(f, h.sameEvents(m.b.vals(9.5, 14), [[10, "7"], [11, "8"], [12, "5"], [13, "6"]]), "b: %".format(m.b.vals(9.5, 14)));
			h.expect(f, calls.notEmpty and: { calls.every {|c| c[0] == \b } }, "calls after 9.5: %".format(calls.collect {|c| c[0] }));
			f
		}
	),
	(
		name: "S34s E7 step listeners: the set, isolation, bundles left open, ^ (sequencerListenerCase.scd listeners)",
		hang: \listeners, script: "sequencerListenerCase.scd", timeout: 90,
		posts: ["## completed", "step listener 'throws' failed at", "boom <<1>>", "other <<1>>", "step listener 'waits' failed at",
			"step listener 'hat1' removed", "step listener 'hat2' removed", "step listener 'hat3' removed", "step listener 'hat4' removed", "Sequencer: stepAction removed"],
		noPosts: ["boom <<2>>", "boom again", "other <<2>>", "yielded (0.102)", "silenced until", "## BAD"]
	),
	(
		name: "S34t E7 step listeners on real mains: kill, a new main, Cmd-., two mains; ?, | and rests on a real player (sequencerListenerCase.scd mains)",
		hang: \mains, script: "sequencerListenerCase.scd", timeout: 90,
		posts: ["## completed"], noPosts: ["## BAD"]
	),
	(
		// E7 (SYSTEM-06 §1.3): a main without storage (this fake one) has no snapshot names
		name: "S34j E7 storageNames on a main without storage is []",
		beats: 0,
		check: {|m| var f = List.new; h.expect(f, m.sequencer.storageNames == [], "storageNames %".format(m.sequencer.storageNames)); f }
	)
]
}
