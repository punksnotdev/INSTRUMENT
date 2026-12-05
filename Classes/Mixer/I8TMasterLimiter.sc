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
	// The server state (review MED-1 of 8775103): the def goes with /d_recv, which is async, and
	// a /sync after it. Its /synced says the def is on the server; only then is the node created,
	// with a plain /s_new that reads level and bypass when it is sent. The setters only store the
	// state until then, and send /n_set once the /s_new has gone (the server runs commands in
	// order, so every /n_set reaches the node after its /s_new). So the node always gets the
	// client's state, in any order of setters, Cmd-., double Cmd-. or createNew.
	// defReady: the /synced came and the /s_new was sent (false again once free sent the /n_free,
	// or once the server quit: serverReset, from ServerQuit or allocatorReset).
	// defSyncId / defFunc: the /sync waited for.
	var <defReady = false, defSyncId, defFunc;
	// a Cmd-. freed every node and the mixer's rebuild has not run yet: masterGroup is not on the
	// server, so a /synced landing now makes no /s_new (it would fail: Group not found); the
	// rebuild carries the node instead (rebuildMsg). A mixer that never rebuilds (not main's)
	// has no masterGroup after a Cmd-. either, so it stays set there.
	var <rebuildPending = false;
	// the server this limiter was made on (its quit hooks are registered there)
	var server;

	*new {|mixer, bypass = false| ^super.new.init(mixer, bypass) }

	init {|mixer_, bypass_|
		mixer = mixer_;
		bypass = bypass_ == true;
		server = mixer.masterGroup.server;
		synth = Synth.basicNew(this.class.defName, server);
		defSyncId = UniqueID.next;
		// permanent: a Cmd-. before the /synced comes must not lose it (the node would never be made)
		defFunc = OSCFunc({|msg| if( msg[1] == defSyncId ) { this.defLoaded } }, '/synced', server.addr).permanent_(true);
		// the def is built here (no file in Sounds/); /sync is answered once the /d_recv is done
		server.sendMsg("/d_recv", this.class.def.asBytes);
		server.sendMsg("/sync", defSyncId);
		CmdPeriod.add(this);
		// review of b496c59 (MED-2): once the server quits (or crashes) and boots again, its node
		// allocator has started over, so this node ID is handed out again, maybe to another node.
		// ServerQuit makes the limiter forget its node (serverReset); a boot marks the mixer stale
		// (I8TMixer:markStale, its own ServerBoot hook), which nodeLive and defLoaded check as well.
		// Neither comes after a quit with notify off (review round 5 of 10f9b30, MED):
		// ServerStatusWatcher:serverRunning_ runs ServerQuit only on a change, and notify_(false)
		// had already made serverRunning false; a different Server object booting on that port
		// marks nothing stale, and a stand-alone mixer has no ServerBoot hook. Server:quit calls
		// newAllocators after statusWatcher.quit, which has set hasBooted to false, so that
		// notification with hasBooted false is a quit too (allocatorReset). Server:clientID_ sends
		// it as well, on a server that keeps running (s.notify_(false); s.notify_(true)): hasBooted
		// stays true there and the node is kept (review round 4 of 41bf977, MED-1)
		NotificationCenter.register(server, \newAllocators, this, { this.allocatorReset });
		ServerQuit.add(this, server);
	}

	doOnServerQuit { this.serverReset }

	// the server's allocators started over: forget the node only when the server is not booted
	// any more (Server:quit), not on a clientID_ while it runs
	allocatorReset { if( server.statusWatcher.hasBooted.not ) { this.serverReset } }

	// the server it was made on quit (or crashed): the node went with it. From now on no command
	// names its ID: no /n_free (kill), no /n_set (the setters only store the state), no /s_new
	// (a late /synced: the wait is dropped; a rebuild: rebuildMsg is nil). Nothing sets
	// defReady again. Safe twice
	serverReset {
		this.stopWaiting;
		defReady = false;
	}

	// the node exists on the server this limiter was made on, so a command may name it
	nodeLive { ^defReady and: { mixer.isStale.not } }

	// CmdPeriod: the server is about to free every node (Server:freeAll), and the mixer's rebuild
	// comes later (ServerTree runs in a fork, after a /sync)
	cmdPeriod { rebuildPending = true }

	// the def is on the server: create the node, with the state as it is now (unless a Cmd-. took
	// masterGroup: then the rebuild creates it, see rebuildPending; nor on a stale mixer: the
	// server rebooted, and that ID may be another node's)
	defLoaded {
		this.stopWaiting;
		if( mixer.isStale ) { ^this };
		defReady = true;
		if( rebuildPending.not ) { synth.server.sendMsg(*this.newMsg) };
	}

	stopWaiting {
		defFunc !? { defFunc.free };
		defFunc = nil;
		defSyncId = nil;
	}

	// I8TMixer:free (I8TMain:kill, I8TMain:free): takes this limiter off the server. A node that
	// was created (or is carried by a rebuild already sent: the server runs commands in order) gets
	// an /n_free; a limiter still waiting for its def stops waiting, so no node comes later. The
	// def itself stays loaded: it is shared by name with every other main's limiter (ASSUMED).
	// After this the setters only store the state. Safe twice.
	free {
		this.stopWaiting;
		CmdPeriod.remove(this);
		NotificationCenter.unregister(server, \newAllocators, this);
		ServerQuit.remove(this, server);
		if( this.nodeLive ) {
			// errors off for this command: after a Cmd-. whose rebuild never came the node is gone
			synth.server.sendBundle(nil, ["/error", -1], synth.freeMsg);
		};
		defReady = false;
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
			this.sendSet(\ceiling, this.ceiling, \knee, this.knee);
		};
	}

	bypass_ {|bool|
		if( (bool == true or: { bool == false }).not ) {
			"INSTRUMENT: limiter bypass must be true or false (got %)".format(bool).warn;
			^this
		};
		if( bool != bypass ) {
			bypass = bool;
			this.sendSet(\bypass, bypass.binaryValue);
		};
	}

	// before the node's /s_new has gone there is no node: the state is only stored, and that
	// /s_new carries it. The set-twice guards above compare against this stored state, which is
	// the node's state once it exists, so they never drop a value the server did not get.
	sendSet {|... args| if( this.nodeLive ) { synth.set(*args) } }

	// the node's /s_new, at the tail of masterGroup, with the current level and bypass
	newMsg { ^synth.newMsg(mixer.masterGroup, this.args, \addToTail) }

	// R10 (I8TMixer:rebuild): re-creates the node, same ID. nil while the def is not on the
	// server yet: the /s_new would fail there, and defLoaded creates the node (with the state as
	// it is then) when the def lands, Cmd-. or not
	rebuildMsg {
		rebuildPending = false;
		^if( defReady ) { this.newMsg }
	}
}
