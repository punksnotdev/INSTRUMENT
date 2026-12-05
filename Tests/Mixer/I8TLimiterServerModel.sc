// L13(a) review MED-1: a test double for the part of scsynth the limiter depends on, with an
// async stage. It replays the OSC an I8TMixerTestTrapAddr logged, in order, and tracks one
// limiter node (I8TMasterLimiter): the def, the node, its controls, and every command that
// would fail on a real server ("SynthDef not found", "Node not found", "Group not found",
// "duplicate node ID").
// The async stage: a /d_recv of the limiter def is only done (def loaded, its completion message
// run) at an \acked marker in the log: I8TLimiterServerModel.ackAll puts one there and then
// answers every /sync logged so far, as a server does once its async commands are done.
I8TLimiterServerModel {
	var <nodeID, <groupIDs, <defLoaded = false, <node, <failures, <groupAlive = false, pending, read = 0;

	// groupIDs: the IDs whose /n_free or re-creation take the limiter's place with them
	// (main's parGroup, then masterGroup, which holds the node)
	*new {|nodeID, parGroupID, masterGroupID| ^super.new.init(nodeID, [parGroupID, masterGroupID]) }

	init {|id, groups| nodeID = id; groupIDs = groups; failures = List.new; pending = List.new }

	// the \acked marker, then a /synced for every /sync not answered yet (acked: a Set the caller keeps)
	*ackAll {|addr, acked|
		I8TMixerTestTrapAddr.log.add([Main.elapsedTime, \acked, []]);
		I8TMixerTestTrapAddr.syncIDs.do {|id|
			if( acked.includes(id).not ) { acked.add(id); I8TMixerTestTrapAddr.ack(id, addr) };
		};
	}

	is {|m, num, name| ^I8TMixerTestTrapAddr.isCmd(m, num, name) }

	// does a /d_recv's def data name the limiter def
	isLimiterDef {|bytes|
		var key = I8TMasterLimiter.defName.asString.ascii, a;
		if( bytes.isKindOf(ArrayedCollection).not ) { ^false };
		a = bytes.as(Array);
		if( a.size < key.size ) { ^false };
		^(0 .. (a.size - key.size)).any {|i| a.copyRange(i, i + key.size - 1) == key }
	}

	// replays the log entries not read yet (call it again after more traffic)
	feed {
		var log = I8TMixerTestTrapAddr.log ? [];
		// (read .. size - 1) would count down when nothing is new: count the new entries instead
		(log.size - read).max(0).do {|k|
			var e = log[read + k];
			if( e[1] == \acked ) { this.done } { e[2].do {|m| if( m.isArray ) { this.msg(m) } } };
		};
		read = log.size;
	}

	// the async commands are done: the def is there, the completion messages run
	done {
		var p = pending;
		pending = List.new;
		p.do {|c| defLoaded = true; c !? { this.msg(c) } };
	}

	msg {|m|
		var drop;
		case
		{ this.is(m, 37, "/d_recv") } {
			if( this.isLimiterDef(m[1]) ) { pending.add(if( m[2].isArray ) { m[2] }) };
		}
		{ this.is(m, 9, "/s_new") and: { m[2] == nodeID } } {
			case
			{ defLoaded.not } { failures.add("/s_new: SynthDef not found") }
			{ groupAlive.not } { failures.add("/s_new: Group % not found".format(m[4])) }
			{ node.notNil } { failures.add("/s_new: duplicate node ID") }
			{ node = IdentityDictionary.new; this.put(m.drop(5)) };
		}
		{ this.is(m, 15, "/n_set") and: { m[1] == nodeID } } {
			if( node.isNil ) { failures.add("/n_set: Node % not found".format(nodeID)) } { this.put(m.drop(2)) };
		}
		{ this.is(m, 24, "/g_freeAll") } { node = nil; groupAlive = false }
		{ this.is(m, 11, "/n_free") } {
			drop = m.drop(1);
			if( drop.includes(nodeID) ) { node = nil };
			if( drop.any {|id| groupIDs.includes(id) } ) { node = nil; groupAlive = false };
		}
		{ this.is(m, 21, "/g_new") or: { this.is(m, 63, "/p_new") } } {
			m.drop(1).clump(3).do {|t| if( t[0] == groupIDs[1] ) { groupAlive = true } };
		};
	}

	put {|pairs| pairs.clump(2).do {|p| if( p.size == 2 ) { node[p[0].asSymbol] = p[1] } } }

	// "" when the node exists with the limiter's client state and nothing failed, else why not
	check {|lim|
		var why = List.new;
		failures.do {|f| why.add(f) };
		if( node.isNil ) { why.add("no node") } {
			if( ((node[\ceiling] ? -1) - lim.ceiling).abs > 1e-6 ) { why.add("ceiling % != %".format(node[\ceiling], lim.ceiling)) };
			if( ((node[\knee] ? -1) - lim.knee).abs > 1e-6 ) { why.add("knee % != %".format(node[\knee], lim.knee)) };
			if( node[\bypass] != lim.bypass.binaryValue ) { why.add("bypass % != %".format(node[\bypass], lim.bypass.binaryValue)) };
		};
		^why.join("; ")
	}
}
