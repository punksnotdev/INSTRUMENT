// L13(a), ruling R58: the master safety clipper. i.mixer.limiter.
//
// A zero-latency memoryless waveshaper at the tail of the master path: the last node of the
// mixer's masterGroup, after both master channels (their eq, compressor and locut/HPF) and
// after the master FX (the 'master' fx channel runs earlier, in fxNodeGroup). It rewrites the
// two hardware-out channels the master channels write (ReplaceOut). No look-ahead, no delay
// line, no oversampling: output sample n depends only on input sample n, so latency is 0 and
// live instruments / MIDI input are never delayed.
//
// The curve, per sample, on |x| (the sign is kept), with k = knee, c = ceiling, w = c - k:
//   |x| <= k : y = x                       (linear: Select passes the input sample itself, bit-identical)
//   |x| >  k : y = k + w * tanh((|x| - k) / w)
// tanh's slope is 1 at 0 and its second derivative is 0 there, so the curve meets the linear
// part with the same value, slope and curvature (C2 at the knee); it rises monotonically and
// only approaches c. It never exceeds c in float32 either: k >= c/2, so w = c - k is exact
// (Sterbenz), tanh <= 1, and rounding is monotonic, so k + w * tanh(..) <= k + w = c. No extra
// clamp is needed (a min(c) here was dead code: removing it changed no render).
//
// Not covered (only audio routed through the master is limited): defs that write Out.ar(0)
// directly, raw { }.play, NodeProxy monitors that skip the mixer, sessions without INSTRUMENT.
I8TMasterLimiter {
	// the knee sits this many dB under the ceiling (-1 dBFS ceiling -> -3 dBFS knee)
	classvar <kneeOffset = 2;
	// accepted ceilings, in dBFS
	classvar <minLevel = -24, <maxLevel = 0;

	var <mixer, <synth, <level = -1, <bypass = false;

	*new {|mixer, bypass = false| ^super.new.init(mixer, bypass) }

	init {|mixer_, bypass_|
		var server, msg;
		mixer = mixer_;
		bypass = bypass_ == true;
		server = mixer.masterGroup.server;
		synth = Synth.basicNew(this.class.defName, server);
		// the def is built here (no file in Sounds/): send it with the node as its completion
		// message, so the node is never created before the server has the def
		msg = synth.newMsg(mixer.masterGroup, this.args, \addToTail);
		server.sendMsg("/d_recv", this.class.def.asBytes, msg);
	}

	*defName { ^\i8tMasterLimiter }

	*def {
		^SynthDef(this.defName, {|out = 0, ceiling = 0.8912509381337, knee = 0.70794578438414, bypass = 0|
			var in = In.ar(out, 2);
			ReplaceOut.ar(out, Select.ar(bypass > 0, [this.shape(in, knee, ceiling), in]));
		})
	}

	// the memoryless curve (see the header); in: UGen or Array of UGens
	*shape {|in, knee, ceiling|
		var w = ceiling - knee, mag = in.abs;
		var soft = (knee + (w * ((mag - knee) / w).tanh)) * in.sign;
		^Select.ar(mag > knee, [in, soft])
	}

	// ceiling and knee as amplitudes
	ceiling { ^level.dbamp }
	knee { ^(level - kneeOffset).dbamp }
	kneeLevel { ^level - kneeOffset }

	// the stage adds no delay (R58); SYSTEM reads this as insertUs
	latency { ^0 }

	outIndex {
		var ob = mixer.outbus;
		if( ob.isKindOf(Bus) ) { ^(ob.index ? 0) };
		if( ob.isNumber ) { ^ob.asInteger };
		^0
	}

	args { ^[\out, this.outIndex, \ceiling, this.ceiling, \knee, this.knee, \bypass, bypass.binaryValue] }

	// the ceiling in dBFS, minLevel..maxLevel; anything else is refused with a warning
	level_ {|db|
		if( db.isNumber.not or: { db.isNaN } or: { db.abs == inf } or: { db < minLevel } or: { db > maxLevel } ) {
			"INSTRUMENT: limiter level must be a number of dBFS from % to % (got %); kept %".format(minLevel, maxLevel, db, level).warn;
			^this
		};
		db = db.asFloat;
		if( db != level ) {
			level = db;
			synth.set(\ceiling, this.ceiling, \knee, this.knee);
		};
	}

	bypass_ {|bool|
		if( (bool == true or: { bool == false }).not ) {
			"INSTRUMENT: limiter bypass must be true or false (got %)".format(bool).warn;
			^this
		};
		if( bool != bypass ) {
			bypass = bool;
			synth.set(\bypass, bypass.binaryValue);
		};
	}

	// R10 (I8TMixer:rebuild): re-creates the node, same ID, at the tail of masterGroup, with the
	// current level and bypass
	rebuildMsg { ^synth.newMsg(mixer.masterGroup, this.args, \addToTail) }
}
