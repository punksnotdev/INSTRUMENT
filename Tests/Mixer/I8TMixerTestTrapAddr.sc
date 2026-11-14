// Test-only OSC trap: a NetAddr that never touches the network.
// Every message/bundle is logged as [elapsedTime, bundleTime (nil = plain msg), msgs].
// Copied from Tests/Core/Instruments/I8TTestTrapAddr.sc under its own name so both
// lanes' test helpers can live in one class library.
I8TMixerTestTrapAddr : NetAddr {
	classvar <>log;
	*resetLog { log = List.new }
	sendMsg {|... args|
		if(log.isNil) { this.class.resetLog };
		log.add([Main.elapsedTime, nil, [args]]);
	}
	sendBundle {|time ... msgs|
		if(log.isNil) { this.class.resetLog };
		log.add([Main.elapsedTime, time, msgs]);
	}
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
