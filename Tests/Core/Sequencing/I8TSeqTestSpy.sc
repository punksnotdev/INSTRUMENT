// Test doubles for the headless sequencer tests (Tests/Core/Sequencing/runSequencerTests.scd).
// They never touch a real server.

// Instrument that logs [beat, parameter, value] for every trigger; throws when the value matches throwOn.
I8TSeqTestSpy : I8TInstrument {
	var <>log, <>throwOn, <>throwAll = false;
	trigger {|param, event|
		var v = if(event.isKindOf(Dictionary), { event[\val] }, { event });
		if(log.isNil) { log = List.new };
		log.add([thisThread.beats, param, v]);
		if(throwAll or: { throwOn.notNil and: { v.asString == throwOn.asString } }) { Error("spy throw on " ++ v).throw };
	}
	// [beat, value] pairs with lo <= beat < hi
	vals {|lo = 0, hi = inf|
		^(log ? []).select({|e| (e[0] >= (lo - 1e-9)) and: { e[0] < (hi - 1e-9) } }).collect({|e| [e[0], e[2]] }).asArray
	}
}

// Stand-in for a looper, driven by Sequencer.processLoopers.
I8TSeqTestLooperSpy {
	var <>log, <>throwOnRec = false;
	performRec {|l| log = log.add([\rec, thisThread.beats, l]); if(throwOnRec) { Error("looper rec failed").throw } }
	performStart {|l| log = log.add([\start, thisThread.beats, l]) }
	performStop {|l| log = log.add([\stop, thisThread.beats, l]) }
}
