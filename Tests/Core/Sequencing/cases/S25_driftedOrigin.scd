// seq-core E1 (11-28): waitTolerance is gone (track times are computed from the anchor, no drift);
// these cases pass unchanged and now pin the anchor model (locate: an event within 1e-6 beats is due).
// S25 (review 11-21 of w1c, R9a/Q12): an unquantized go (go(t) with quantize 0) stores the caller's
// raw beat minus t as the origin, with no grid snap. When the caller is another track's trigger, that
// beat carries the other track's clock drift (-2.3e-7 after 1000 beats of '0..9'.speed(10) at beat
// 1e6, measured by the review; these cases run 200 beats, about -5e-8 if the drift is linear,
// inferred). On main's code a resume then finds its bar step that drift in the past, and the float
// window (ParameterTrack:waitTolerance, 1e-9 x |beat|: 2e-4 beats at 2e5, 1e-3 at 1e6) plays it
// anyway, so resume plays as if the track had kept playing (R31b). These cases pin that: each is
// run with and without the panic, and the panicked run must play the control's steps (within 1e-6
// beats). w1c route B (11-23): all of them pass on main's code; the stored-origin drift itself is a
// known limit that the seq-core anchor design removes (docs/notes/beats-reads.md).
{|h|
var pair = {|tag, base, beats, setupF, p, r, lo, hi|
	var ctl;
	var mk = {|panic| {|m|
		if(base > 0) { m.clock = TempoClock.new(m.clock.tempo); m.clock.beats = base };
		m.a = h.inst(m, \a);
		setupF.(m, base);
		if(panic) {
			m.clock.schedAbs(base + p, { m.clock.clear; m.sequencer.panic;
				m.clock.schedAbs(base + r, { m.sequencer.resume; nil }); nil });
		} { ctl = m };
	} };
	var rel = {|got| got.collect({|e| [e[0] - base, e[1]] }) };
	[
		(name: tag ++ " [control]", beats: beats, setup: mk.(false), check: {|m| [] }),
		(name: tag, beats: beats, setup: mk.(true),
			check: {|m|
				var f = List.new, got = rel.(m.a.vals(base + lo, base + hi)), want = rel.(ctl.a.vals(base + lo, base + hi));
				h.expect(f, want.size > 0, "control silent in %..%".format(lo, hi));
				h.expect(f, h.sameEvents(got, want), "panic % events vs control % in %..%: % | %".format(
					got.size, want.size, lo, hi, got.keep(3).asCompileString, want.keep(3).asCompileString));
				f })
	]
};
// R9a (shortened to 200 beats so the run stays light): b = '0..9'.speed(bsp) from base + 4; on b's
// first "0" after base + 200.2, b's trigger calls a.go(g) ('1 2 3 4'), and b stops.
// Panic 201.3, resume 202.2: resume on the bar line 204
var r9a = {|base, g, bsp = 10|
	pair.("S25a (R9a) base % b '0..9'.speed(%) 200 beats, b's trigger calls a.go(%); panic 201.3 resume 202.2".format(base, bsp, g),
		base, 212, {|m, base|
			var fired = false;
			m.b = h.inst(m, \b);
			m.b.hook = {|spy, v|
				if(fired.not and: { thisThread.beats > (base + 200.2) } and: { v.asString == "0" }) {
					fired = true; h.pt(m, \a).go(g); h.pt(m, \b).stop } };
			m.clock.schedAbs(base + 0.5, { m.a.seq(\trigger, "1 2 3 4"); m.b.seq(\trigger, "0 1 2 3 4 5 6 7 8 9").speed(bsp); nil });
		}, 201.3, 202.2, 203.9, 209.9)
};
// Q12: a synthetic drifted caller: go(1/3) called d early at 9 + 1/3 (origin 9 - d). Panic 10.3,
// resume 11.2: on the bar line 12 '4' (position 3) is d before the start
var q12 = {|base, d|
	pair.("S25b (Q12) base % go(1/3) called % early at 9+1/3; panic 10.3 resume 11.2: '4' on 12".format(base, d),
		base, 20, {|m, base|
			m.clock.schedAbs(base + 0.5, { m.a.seq(\trigger, "1 2 3 4"); nil });
			m.clock.schedAbs(base + 9 + (1/3) - d, { h.pt(m, \a).go(1/3); nil });
		}, 10.3, 11.2, 11.9, 16.9)
};
var l = List.new;
l.add(r9a.(200000, 1));
[1, 2].do {|g| l.add(r9a.(1000000, g)) };
l.add(r9a.(1000000, 1, 7));
[200000, 1000000].do {|base|
	[1e-9, 3e-9, 1e-8, 1e-7].do {|d| l.add(q12.(base, d)) };
};
// low beats, slow track: the window is in beats (1e-9 x max(1, |beat|)), positions scale by speed
l.add(pair.("S25c low beats (clock base 0), slow track: '1 2 3 4 5' at speed 0.25 from 4, go(1/3, now) at 4.5; panic 9.3 resume 13.2",
	0, 60, {|m, base|
		m.clock.schedAbs(0.5, { m.a.seq(\trigger, "1 2 3 4 5"); h.pt(m, \a).speed = 0.25; nil });
		m.clock.schedAbs(4.5, { h.pt(m, \a).go(1/3); nil });
	}, 9.3, 13.2, 15.9, 40));
l.flatten(1)
}
