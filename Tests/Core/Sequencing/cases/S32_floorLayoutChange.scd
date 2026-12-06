// S32 (item A review MED, rev-A 12-05, probes P9 K/K2): resume's lower bound must not drop steps of a
// layout changed during the panic. 0d8e5d3 kept, as the floor, the time of the first event not yet
// fired, in the layout of before the panic; when the floor was past the resume bar it started the
// cursor there, so every step of the new layout in [bar, floor) was skipped. Every event at or after
// the resume bar comes after the stop and cannot have fired, so the bound is now just after the last
// event fired (a time), whatever changed while panicked: the track's speed, the instrument's clock_,
// a group's speed, shuffle. S30b and S30c (a step fired a hair before the bar is not played again)
// stay as they are.
// '1:8' seq'd at 0.5 (anchor 4: steps at 4, 12, 20); panic 13 (floor 20 in the old layout); the change
// at 13.5; resume 14 -> bar 16. Bases 0 and 1e6.
{|h|
var fmt = {|got| got.collect({|e| [e[0].round(1e-9), e[1]] }).asCompileString };
var same = {|got, want| (got.size == want.size) and: { got.every({|e, i| ((e[0] - want[i][0]).abs < 1e-9) and: { e[1].asString == want[i][1].asString } }) } };
var chain = {|m, base, steps|
	var run; run = {|i| if(i < steps.size) { m.clock.schedAbs(base + steps[i][0], { steps[i][1].value; run.(i + 1); nil }) } };
	run.(0)
};
var newClock = {|m, base| if(base > 0) { m.clock = TempoClock.new(m.clock.tempo); m.clock.beats = base } };
var case = {|tag, base, pattern, change, lo, hi, want, panicAt = 13, changeAt = 13.5, resumeAt = 14|
	(name: "S32 base % %".format(base, tag), beats: 26, setup: {|m|
		newClock.(m, base); m.a = h.inst(m, \a);
		m.clock.schedAbs(base + 0.5, { m.a.seq(\trigger, pattern); nil });
		chain.(m, base, [[panicAt, { m.clock.clear; m.sequencer.panic }], [changeAt, { change.(m) }], [resumeAt, { m.sequencer.resume }]]);
	}, check: {|m|
		var f = List.new, got = m.a.vals(base + lo, base + hi).collect({|e| [e[0] - base, e[1]] });
		h.expect(f, same.(got, want), "events %..% = %".format(lo, hi, fmt.(got)));
		f })
};
var l = List.new;
[0, 1000000].do {|base|
	// P9 K: speed 2 while panicked (steps every 4 beats from 4): 16 20 24 (0d8e5d3: 20 24)
	l.add(case.("P9 K: track speed 2 set while panicked: steps on 16, 20, 24", base, "1:8",
		{|m| h.pt(m, \a).speed = 2 }, 15.5, 24.5, [[16, 1], [20, 1], [24, 1]]));
	// P9 K2: speed 4/3 (steps every 6 beats from 4): 16 22 (0d8e5d3: 22)
	l.add(case.("P9 K2: track speed 4/3 set while panicked: steps on 16, 22", base, "1:8",
		{|m| h.pt(m, \a).speed = 4/3 }, 15.5, 24.5, [[16, 1], [22, 1]]));
	// the instrument's clock_ (Sequencer:setSpeed -> SequencerTrack:speed_) while panicked
	l.add(case.("instrument clock_(2) set while panicked: steps on 16, 20, 24", base, "1:8",
		{|m| m.a.clock_(2) }, 15.5, 24.5, [[16, 1], [20, 1], [24, 1]]));
	// a group's speed (InstrumentGroup:speed sets each member parameter track's speed) while panicked
	l.add(case.("group speed(2) set while panicked: steps on 16, 20, 24", base, "1:8",
		{|m| var g = InstrumentGroup.new; g.name = \g; g.setupSequencer(m.sequencer); g.put(\a, m.a); g.speed(2) },
		15.5, 24.5, [[16, 1], [20, 1], [24, 1]]));
	// shuffle taken off while panicked, floor past the bar: '1:4 2:4' (cycle 8) with shuffle 0.5 on a
	// grid of 4 puts '2' at 6 of the cycle: 4, 10, 12, 18, 20; panic 12.5 (floor 18), shuffle 0 at 12.7,
	// resume 13 -> bar 16: '2' on 16 (0d8e5d3: '1' on 20 first)
	l.add((name: "S32 base % shuffle taken off while panicked, old floor 18 past bar 16: '2' on 16".format(base), beats: 26,
		setup: {|m|
			newClock.(m, base); m.a = h.inst(m, \a);
			m.clock.schedAbs(base + 0.5, { m.a.seq(\trigger, "1:4 2:4"); h.pt(m, \a).shuffle = 0.5; h.pt(m, \a).shuffleGrid = 4; nil });
			chain.(m, base, [[12.5, { m.clock.clear; m.sequencer.panic }], [12.7, { h.pt(m, \a).shuffle = 0 }], [13, { m.sequencer.resume }]]);
		}, check: {|m|
			var f = List.new, before = m.a.vals(base + 4, base + 12.5).collect({|e| [e[0] - base, e[1]] }),
				got = m.a.vals(base + 15.5, base + 24.5).collect({|e| [e[0] - base, e[1]] });
			h.expect(f, same.(before, [[4, 1], [10, 2], [12, 1]]), "precondition: shuffled events 4..12.5 = " ++ fmt.(before));
			h.expect(f, same.(got, [[16, 2], [20, 1], [24, 2]]), "events 15.5..24.5 = " ++ fmt.(got));
			f }));
	// control (layout unchanged): nothing in [bar, old floor), so 20 is the first step, as before
	l.add(case.("control: nothing changed while panicked: first step 20", base, "1:8",
		{|m| nil }, 15.5, 24.5, [[20, 1]]));
};
l
}
