// Child-run cases for S33 (cases/S33_lateCallback.scd; run by sequencerLateCase.scd, one test at a
// time in its own sclang). They depend on wall-clock order (a busy lang, SystemClock requests, a clock
// step), so they must not share the lang with the concurrently running timed tests: another test's
// busy moment moves them. Evaluates to a Function {|h| Event of case name -> [test, ...] }; a test is
// (name:, endAt:, setup: {|m|}, check: {|m| failures }), as in runSequencerTests.scd.
{|h|
var fmt = {|got| got.collect({|e| [e[0].round(1e-9), e[1], e[2]] }).asCompileString };
var newClock = {|m, base| if(base > 0) { m.clock = TempoClock.new(m.clock.tempo); m.clock.beats = base } };
var at = {|m, base, t, f| m.clock.schedAbs(base + t, { f.value; nil }) };
var sysAt = {|m, base, t, f| SystemClock.schedAbs(m.clock.beats2secs(base + t), { f.value; nil }) };
// the lang is busy (a SystemClock function) from b0 to b1: the timeline's callback for 9 runs late
var busy = {|m, base, b0, b1| sysAt.(m, base, b0, { var u = m.clock.beats2secs(base + b1); while { Main.elapsedTime < u } { } }) };
// two (three) instruments logging into one list: the list is the order they ran in
var two = {|m| m.a = h.inst(m, \a); m.b = h.inst(m, \b); m.b.log = m.a.log };
// [beat - base, param, value] of the shared log with lo <= beat < hi
var win = {|m, base, lo, hi| m.a.log.select({|e| (e[0] >= (base + lo - 1e-9)) and: { e[0] < (base + hi - 1e-9) } }).collect({|e| [e[0] - base, e[1], e[2]] }) };
var sameAs = {|got, want| (got.size == want.size) and: { got.every({|e, i|
	((e[0] - want[i][0]).abs < 1e-6) and: { e[1] == want[i][1] } and: { e[2].asString == want[i][2].asString } }) } };
var d = ();
[0, 1000000].do {|base|
	// L1: a plays; b has data, stopped. Lang busy 8.9..9.6; SystemClock b.play at 9.2 runs before the
	// overdue callback for 9. main: 9:2 10:3 11:4, b from 12 (4ed6cbd: 12:2 12:3 12:4)
	d[\L1] = d[\L1].add((name: "S33a (P11 L1) base %: a late request (b.play from SystemClock while the callback for 9 is overdue) keeps a on 9 10 11".format(base),
		beats: 16, endAt: base + 16,
		setup: {|m|
			newClock.(m, base); two.(m);
			at.(m, base, 0.5, { m.a.seq(\trigger, "1 2 3 4"); m.b.seq(\trigger, "5 6 7 8") });
			at.(m, base, 2.5, { h.pt(m, \b).stop });
			busy.(m, base, 8.9, 9.6);
			sysAt.(m, base, 9.2, { h.pt(m, \b).play });
		},
		check: {|m| var f = List.new, got = win.(m, base, 8.5, 12.5);
			h.expect(f, sameAs.(got.reject({|e| e[0] >= 12 }), [[9, \trigger, 2], [10, \trigger, 3], [11, \trigger, 4]])
				and: { got.select({|e| e[0] >= 12 }).collect(_[2]).asString.asSymbol == ['1', '5'].asString.asSymbol }, "events 8.5..12.5 = " ++ fmt.(got));
			f }));
};
[0, 1000000].do {|base|
	// L1b: the late request is a re-seq of a playing slow track (b '9:8' -> '7:8', target bar 12)
	d[\L1b] = d[\L1b].add((name: "S33b (P11 L1b) base %: a late re-seq from SystemClock keeps a on 9 10 11; b's new seq lands on 12".format(base),
		beats: 16, endAt: base + 16,
		setup: {|m|
			newClock.(m, base); two.(m);
			at.(m, base, 0.5, { m.a.seq(\trigger, "1 2 3 4"); m.b.seq(\trigger, "9:8") });
			busy.(m, base, 8.9, 9.6);
			sysAt.(m, base, 9.2, { m.b.seq(\trigger, "7:8") });
		},
		check: {|m| var f = List.new, got = win.(m, base, 8.5, 12.5);
			h.expect(f, sameAs.(got.reject({|e| e[0] >= 12 }), [[9, \trigger, 2], [10, \trigger, 3], [11, \trigger, 4]])
				and: { got.select({|e| e[0] >= 12 }).collect(_[2]).asString.asSymbol == ['1', '7'].asString.asSymbol }, "events 8.5..12.5 = " ++ fmt.(got));
			f }));
};
[0, 1000000].do {|base|
	// L2: no busy lang; the clock steps 0.6 forward at 9.5 (a clock follower) and b.play in the same
	// function. 10 is overdue when the request runs: it still plays on 10 (4ed6cbd: 10 and 11 on 12)
	d[\L2] = d[\L2].add((name: "S33c (P10 L2) base %: a clock step (+0.6 at 9.5) then a request keeps a on 10 and 11".format(base),
		beats: 16, endAt: base + 16,
		setup: {|m|
			newClock.(m, base); two.(m);
			at.(m, base, 0.5, { m.a.seq(\trigger, "1 2 3 4"); m.b.seq(\trigger, "5 6 7 8") });
			at.(m, base, 2.5, { h.pt(m, \b).stop });
			sysAt.(m, base, 9.5, { m.clock.beats = m.clock.beats + 0.6; h.pt(m, \b).play });
		},
		check: {|m| var f = List.new, got = win.(m, base, 8.5, 12.5);
			h.expect(f, sameAs.(got.reject({|e| e[0] >= 12 }), [[9, \trigger, 2], [10, \trigger, 3], [11, \trigger, 4]])
				and: { got.select({|e| e[0] >= 12 }).collect(_[2]).asString.asSymbol == ['1', '5'].asString.asSymbol }, "events 8.5..12.5 = " ++ fmt.(got));
			f }));
};
[0, 1000000].do {|base|
	// backlog order: notes on a, an amp track on c (created after a), b stopped. A clock.clear without a
	// panic at 9.5 drops the callback for 10; b.play from SystemClock at 11.5 finds it gone and arms the
	// earliest due time of all tracks (now): the catch-up instant at 11.5 fires 10 then 11, amp before
	// the note on each, then 12 as usual (4ed6cbd: everything on 12, c's amp 3 4 1 before a's 3 4 1)
	d[\backlog] = d[\backlog].add((name: "S33d base %: a catch-up instant fires the backlog in time order across tracks, amp before note per due time".format(base),
		beats: 16, endAt: base + 16,
		setup: {|m|
			newClock.(m, base); two.(m); m.c = h.inst(m, \c); m.c.log = m.a.log;
			at.(m, base, 0.5, { m.a.seq(\trigger, "1 2 3 4"); m.b.seq(\trigger, "5 6 7 8"); m.c.seq(\amp, "1 2 3 4") });
			at.(m, base, 2.5, { h.pt(m, \b).stop });
			sysAt.(m, base, 9.5, { m.clock.clear });
			sysAt.(m, base, 11.5, { h.pt(m, \b).play });
		},
		// (the backlog is 10 and 11, or 9 to 11 when a busy lang elsewhere in the run let the clear run
		// before the callback for 9: either way in time order, amp before the note of each step)
		check: {|m| var f = List.new, got = win.(m, base, 9.5, 12.5), back, want;
			back = got.select({|e| e[0] < (12 - 1e-6) });
			want = [[11.5, \amp, 2], [11.5, \trigger, 2], [11.5, \amp, 3], [11.5, \trigger, 3], [11.5, \amp, 4], [11.5, \trigger, 4]];
			want = want.copyToEnd(want.size - back.size.max(4));
			h.expect(f, sameAs.(got, want ++ [[12, \amp, 1], [12, \trigger, 1], [12, \trigger, 5]]), "events 9.5..12.5 = " ++ fmt.(got));
			f }));
};
d
}
