// Test-only OSC trap: a NetAddr that never touches the network.
// Every message/bundle is logged as [elapsedTime, bundleTime (nil = plain msg), msgs].
// Used with a never-booted fake Server so tests can inspect the OSC an instrument sends.
I8TTestTrapAddr : NetAddr {
	classvar <>log, fake;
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

	// all logged messages flattened as [elapsedTime, bundleTime, msg]
	*messages {
		var out = List.new;
		(log ? []).do {|e| e[2].do {|m| if(m.isArray) { out.add([e[0], e[1], m]) } } };
		^out
	}
	*isCmd {|m, num, name| ^(m[0] == num) or: { m[0].asString == name } }
	*sNews { ^this.messages.select {|e| this.isCmd(e[2], 9, "/s_new") } }
	*nSets { ^this.messages.select {|e| this.isCmd(e[2], 15, "/n_set") } }
	// /n_set messages that set gate to 0
	*gateOffs {
		^this.nSets.select {|e|
			var m = e[2], k = m.indexOf(\gate) ?? { m.indexOf("gate") };
			k.notNil and: { m[k + 1] == 0 }
		}
	}

	// A fake server at 127.0.0.1:57999 that is never booted and never sends anything.
	*fakeServer {
		var trap;
		if(fake.notNil) { ^fake };
		trap = this.new("127.0.0.1", 57999);
		fake = Server(\agentFake, trap);
		fake.addr = trap;
		fake.latency = 0.2;
		fake.statusWatcher.notified = true;
		fake.statusWatcher.serverRunning = true;
		^fake
	}
}
