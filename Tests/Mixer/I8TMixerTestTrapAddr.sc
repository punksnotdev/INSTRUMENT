// Test-only OSC trap: a NetAddr that never touches the network.
// Every message/bundle is logged as [elapsedTime, bundleTime (nil = plain msg), msgs].
// Copied from Tests/Core/Instruments/I8TTestTrapAddr.sc under its own name so both
// lanes' test helpers can live in one class library.
I8TMixerTestTrapAddr : NetAddr {
	classvar <>log;
	// a /sync gets its /synced back after ackDelay s on AppClock, like a server would (the
	// mixer's rebuild waits for it). ackSync = false withholds it; *ack sends one by hand.
	classvar <>ackSync = true, <>ackDelay = 0.05;
	*resetLog { log = List.new }
	sendMsg {|... args|
		if(log.isNil) { this.class.resetLog };
		log.add([Main.elapsedTime, nil, [args]]);
		this.ackSyncs([args]);
	}
	sendBundle {|time ... msgs|
		if(log.isNil) { this.class.resetLog };
		log.add([Main.elapsedTime, time, msgs]);
		this.ackSyncs(msgs);
	}
	ackSyncs {|msgs|
		if( ackSync ) {
			msgs.do {|m|
				if( m.isArray and: { this.class.isCmd(m, 52, "/sync") } ) {
					AppClock.sched(ackDelay, { this.class.ack(m[1], this); nil });
				};
			};
		};
	}
	// delivers ['/synced', id] as if this address had sent it
	*ack {|id, addr| thisProcess.recvOSCmessage(Main.elapsedTime, addr, nil, ['/synced', id]) }
	// ids of the /sync messages logged so far
	*syncIDs { ^this.cmds(52, "/sync").collect {|m| m[1] } }
	sendRaw {|raw| if(log.isNil) { this.class.resetLog }; log.add([Main.elapsedTime, \raw, []]) }
	sendClumpedBundles {|time ... msgs| this.sendBundle(time, *msgs) }
	sendStatusMsg { }
	sync {|condition, bundles, latency| }

	// all logged OSC messages, flattened
	*messages {
		var out = List.new;
		(log ? []).do {|e| e[2].do {|m| if(m.isArray) { out.add(m) } } };
		^out
	}
	// commands arrive as numbers, "/name" strings or \name symbols
	*isCmd {|m, num, name|
		var s = m[0].asString;
		^(m[0] == num) or: { s == name } or: { ("/" ++ s) == name }
	}
	*cmds {|num, name| ^this.messages.select {|m| this.isCmd(m, num, name) } }
	*sNews { ^this.cmds(9, "/s_new") }
	*gNews { ^this.cmds(21, "/g_new") }
	*nSets { ^this.cmds(15, "/n_set") }
	// node IDs named in /n_free messages
	*freedIDs {
		var ids = List.new;
		this.cmds(11, "/n_free").do {|m| ids.addAll(m.drop(1)) };
		^ids
	}
	*bufFreed { ^this.cmds(32, "/b_free").collect {|m| m[1] } }
}
