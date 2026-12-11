// Test doubles for the headless sequencer tests (Tests/Core/Sequencing/runSequencerTests.scd).
// They never touch a real server.

// Instrument that logs [beat, parameter, value] for every trigger; throws when the value matches throwOn.
// throwMode \pending throws on every event with 8 operands pending (the sclang 3.13 try stack bug's
// trigger). With `server` set it sends /spy and, through a nested server.bind, /spyNested per event.
// `hook`, if set, is called as hook.(spy, value) after logging (to wait, stop, go ... from inside).
I8TSeqTestSpy : I8TInstrument {
	var <>log, <>throwOn, <>throwAll = false, <>throwMode, <>server, <>hook;
	trigger {|param, event|
		var v = if(event.isKindOf(Dictionary), { event[\val] }, { event });
		if(log.isNil) { log = List.new };
		log.add([thisThread.beats, param, v]);
		hook.value(this, v);
		if(server.notNil) {
			server.sendMsg("/spy", v.asString);
			server.bind { server.sendMsg("/spyNested", v.asString) };
		};
		if(throwMode == \pending) { ^Array.with(1, 2, 3, 4, 5, 6, 7, nil.i8tSeqTestPending) };
		if(throwAll or: { throwOn.notNil and: { v.asString == throwOn.asString } }) { Error("spy throw on " ++ v).throw };
	}
	// a step hook that leaves with a ^ on the steps whose value is v (S34: no guard can catch that)
	hatOn {|v| ^{|trackName, paramName, event| if(event[\val].asString == v.asString) { ^this } } }
	// [beat, value] pairs with lo <= beat < hi
	vals {|lo = 0, hi = inf|
		^(log ? []).select({|e| (e[0] >= (lo - 1e-9)) and: { e[0] < (hi - 1e-9) } }).collect({|e| [e[0], e[2]] }).asArray
	}
}

// an error that fails when it is asked what it is (S34)
I8TSeqTestBadError : Error { errorString { ^nil.i8tSeqTestPending } }

// Stand-in for a looper, driven by Sequencer.processLoopers.
I8TSeqTestLooperSpy {
	var <>log, <>throwOnRec = false;
	performRec {|l| log = log.add([\rec, thisThread.beats, l]); if(throwOnRec) { Error("looper rec failed").throw } }
	performStart {|l| log = log.add([\start, thisThread.beats, l]) }
	performStop {|l| log = log.add([\stop, thisThread.beats, l]) }
}

// In-process stand-in for the fake server's address: every send is counted and dropped,
// so the sequencer tests put no packet on the network (not even on the fake port 57999).
// With record = true, sendBundle / sendClumpedBundles also keep [thisThread.seconds, time, messages] (the logical time the
// bundle's OSC time tag would be computed from) in `captured`.
I8TSeqTestTrapAddr : NetAddr {
	var <total = 0, <>record = false, <captured;

	*new {|hostname = "127.0.0.1", port = 57999| ^super.new(hostname, port) }

	trap { total = total + 1 }
	sendRaw {|rawArray| this.trap }
	sendMsg {|... args| this.trap }
	sendBundle {|time ... args|
		this.trap;
		if(record) { captured = captured.add([thisThread.seconds, time, args]) };
	}
	sendClumpedBundles {|time ... args|   // what Server:makeBundle sends through
		this.trap;
		if(record) { captured = captured.add([thisThread.seconds, time, args]) };
	}
	sendStatusMsg { this.trap }
	connect {}
	disconnect {}
	tryConnectTCP {}
	isConnected { ^false }
}

// seq-core E1 (FA-4): a ParameterTrack with no instrument and no clock, laid out from a list of
// durations through the same code path a sequence adoption uses, to test timeOf / locate alone.
I8TSeqTestBareTrack : ParameterTrack {
	*durs {|durs, speed_ = 1, anchor_ = 0|
		^this.new((repeats: 1, speed: speed_), \bare, nil).initBare(durs, anchor_)
	}
	initBare {|durs, anchor_|
		var info = Order.new, acc = 0;
		durs.do {|d, i| info[acc] = (val: i + 1, duration: d); acc = acc + d };
		this.prLayout(info, acc);
		this.prSetAnchor(anchor_);
	}
}
