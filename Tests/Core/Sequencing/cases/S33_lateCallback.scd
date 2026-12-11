// S33 (E2 review 12-05 MED, rev-e2 probes P10 L2 and P11 L1/L1b): an armed timeline callback that is
// overdue (its beat passed, it has not run yet) is never replaced by a later one. A request from
// another thread, or after the clock stepped forward, can run before it; at 4ed6cbd armFor took the
// callback for lost and armed the requester's bar instead, so every overdue event slipped to that bar
// (head 12:2 12:3 12:4, main 9:2 10:3 11:4). Every request path leaves the earliest due instant armed.
// A catch-up instant fires its backlog in time order across all tracks, phase order per due time
// (S33d). An error inside an instant cannot stop the timeline (S33e/f, review "not checked").
{|h|
var fmt = {|got| got.collect({|e| [e[0].round(1e-9), e[1], e[2]] }).asCompileString };
var newClock = {|m, base| if(base > 0) { m.clock = TempoClock.new(m.clock.tempo); m.clock.beats = base } };
var at = {|m, base, t, f| m.clock.schedAbs(base + t, { f.value; nil }) };
// two (three) instruments logging into one list: the list is the order they ran in
var two = {|m| m.a = h.inst(m, \a); m.b = h.inst(m, \b); m.b.log = m.a.log };
// [beat - base, param, value] of the shared log with lo <= beat < hi
var win = {|m, base, lo, hi| m.a.log.select({|e| (e[0] >= (base + lo - 1e-9)) and: { e[0] < (base + hi - 1e-9) } }).collect({|e| [e[0] - base, e[1], e[2]] }) };
var sameAs = {|got, want| (got.size == want.size) and: { got.every({|e, i|
	((e[0] - want[i][0]).abs < 1e-6) and: { e[1] == want[i][1] } and: { e[2].asString == want[i][2].asString } }) } };
var l = List.new;
// S33a-d run in a child sclang, one test at a time (they need the lang to themselves): lateCases.scd
[[\L1, "S33a (P11 L1): a late request (b.play from SystemClock while the callback for 9 is overdue) keeps a on 9 10 11"],
 [\L1b, "S33b (P11 L1b): a late re-seq from SystemClock keeps a on 9 10 11; b's new seq lands on 12"],
 [\L2, "S33c (P10 L2): a clock step (+0.6 at 9.5) then a request keeps a on 10 and 11"],
 [\backlog, "S33d: a catch-up instant fires the backlog in time order across tracks, amp before note per due time"]
].do {|c| l.add((name: c[1] ++ " (bases 0 and 1e6, child)", hang: c[0], script: "sequencerLateCase.scd", timeout: 90,
	posts: ["## done"], noPosts: ["## FAIL"])) };
[0, 1000000].do {|base|
	// an error in an instant outside any trigger's guard, after a's cursor moved: a stand-in server
	// whose makeBundle throws for a's step at 9. a is silenced (warned), b plays on (4ed6cbd: the
	// instant died with `instant` set, nothing more played until the next request); a re-seq of a
	// at 12.5 plays it again from 16
	l.add((name: "S33e base %: a library error in a's step (server stand-in throws) silences a only; b plays on; a re-seq revives a".format(base),
		beats: 20,
		setup: {|m|
			newClock.(m, base);
			m.server = (latency: 0.05, makeBundle: {|ev, lat, func| func.value; if(m.boom == true) { m.boom = false; Error("S33e stand-in server failed").throw } });
			two.(m);
			m.a.hook = {|spy, v| if((v.asString == "2") and: { thisThread.beats > (base + 8.5) } and: { m.armed.isNil }) { m.armed = true; m.boom = true } };
			at.(m, base, 0.5, { m.a.seq(\trigger, "1 2 3 4"); m.b.seq(\trigger, "5 6 7 8") });
			at.(m, base, 12.5, { m.a.seq(\trigger, "11 12 13 14") });
		},
		check: {|m| var f = List.new, got = win.(m, base, 8.5, 17.5);
			h.expect(f, sameAs.(got, [[9, \trigger, 2], [9, \trigger, 6], [10, \trigger, 7], [11, \trigger, 8], [12, \trigger, 5],
				[13, \trigger, 6], [14, \trigger, 7], [15, \trigger, 8], [16, \trigger, 11], [16, \trigger, 5], [17, \trigger, 12], [17, \trigger, 6]]),
				"events 8.5..17.5 = " ++ fmt.(got));
			f }));
	// an error before a's cursor can move (shuffle set to nil at 9.5: every timeOf of a throws, so a
	// would fail on every instant): a is silenced once, b plays on (4ed6cbd: the timeline stopped)
	l.add((name: "S33f base %: a track whose next time throws (shuffle = nil) is silenced; b plays on".format(base),
		beats: 16,
		setup: {|m|
			newClock.(m, base); two.(m);
			at.(m, base, 0.5, { m.a.seq(\trigger, "1 2 3 4"); m.b.seq(\trigger, "5 6 7 8") });
			at.(m, base, 9.5, { h.pt(m, \a).shuffle = nil });
		},
		check: {|m| var f = List.new, got = win.(m, base, 8.5, 13.5);
			h.expect(f, sameAs.(got, [[9, \trigger, 2], [9, \trigger, 6], [10, \trigger, 7], [11, \trigger, 8], [12, \trigger, 5], [13, \trigger, 6]]),
				"events 8.5..13.5 = " ++ fmt.(got));
			f }));
	// R60 + R42: a's '4' lies 5e-5 before the resume bar 12 (go(1/3) called 5e-5 early); c's amp is on 12.
	// Pin: the resume adopts both tracks in phase 3 of the bar's instant, so a's step from the late window
	// fires in phase 4, after c's amp, as on 4ed6cbd (the time-ordered catch-up does not change it)
	l.add((name: "S33g base %: resume late window: the drifted step meant for the bar hears the bar's amp step".format(base),
		beats: 20,
		setup: {|m|
			newClock.(m, base); m.a = h.inst(m, \a); m.c = h.inst(m, \c); m.c.log = m.a.log;
			at.(m, base, 0.5, { m.a.seq(\trigger, "1 2 3 4"); m.c.seq(\amp, "1 2 3 4") });
			at.(m, base, 9 + (1/3) - 5e-5, { h.pt(m, \a).go(1/3) });
			m.clock.schedAbs(base + 10.3, { m.clock.clear; m.sequencer.panic;
				m.clock.schedAbs(base + 11.2, { m.sequencer.resume; nil }); nil });
		},
		check: {|m| var f = List.new, got = win.(m, base, 11.9, 12.1);
			h.expect(f, sameAs.(got, [[12, \amp, 1], [12, \trigger, 4]]), "events on 12 = " ++ fmt.(got));
			f }));
};
l
}
