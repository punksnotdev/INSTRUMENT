// Headless test support: build a real I8TMain (sequencer, mixer, nodes)
// without booting anything and without sending a single network packet.
//
// HARD RULE (docs/HANDOFF.md "Testing rules"): never boot, quit or free the
// default server (localhost:57110). Nothing here boots any server:
// - I8TFakeServer only *claims* to be running, so I8TMain.init builds its
//   sequencer and mixer.
// - I8TFakeNetAddr records every OSC message/bundle in memory instead of
//   sending it, so not even the fake port (57999) receives traffic.
// - I8THeadless.setup makes the fake the Server.default *before* any
//   SynthDef is stored, because SynthDescLib.global sends stored defs to
//   Server.default.

I8TFakeNetAddr : NetAddr {
	var <log, <total = 0, <>keep = 2000;

	*new {|hostname = "127.0.0.1", port = 57999|
		^super.new(hostname, port).initFake
	}
	initFake { log = List.new; total = 0 }

	rec {|kind, payload|
		total = total + 1;
		log.add([kind, payload]);
		if( log.size > (keep * 2) ) { log = log.copyToEnd(log.size - keep).as(List) };
	}
	clearLog { log = List.new }

	sendRaw {|rawArray| this.rec(\raw, rawArray) }
	sendMsg {|... args| this.rec(\msg, args) }
	sendBundle {|time ... args| this.rec(\bundle, [time] ++ args) }
	sendClumpedBundles {|time ... args| this.rec(\bundle, [time] ++ args) }
	sendStatusMsg {}
	connect {}
	disconnect {}
	tryConnectTCP {}
	isConnected { ^false }
}

I8TFakeServer : Server {
	var <>fakeRunning = false;
	// false while Server.init runs (so clientID / defaultGroup get set up),
	// then true so I8TMain.init builds its sequencer and mixer
	serverRunning { ^fakeRunning == true }
	// hasBooted stays false on purpose: SynthDef.add only targets booted servers.
}

I8THeadless {
	classvar server, <netAddr, ownDir;

	// repo root of the checkout this class was compiled from
	*root { ^this.filenameSymbol.asString.dirname.dirname.dirname }

	*server {
		if( server.isNil ) {
			netAddr = I8TFakeNetAddr("127.0.0.1", 57999);
			server = I8TFakeServer(\agentFake, netAddr);
			server.fakeRunning = true;
		};
		^server
	}

	// Call from inside a Routine (it waits for I8TSynthLoader's deferred Task).
	*setup {|synthDefDir|
		var dir, folder;
		Server.default = this.server;
		this.assertSafe;

		// .store writes .scsyndef files; keep them out of the user's synthdefs dir
		dir = synthDefDir ?? { "I8T_SYNTHDEF_DIR".getenv };
		if( dir.isNil ) {
			this.removeStaleDirs;
			// per process: concurrent runs sharing one dir raced on .scsyndef
			// files; removed again when sclang shuts down
			dir = Platform.defaultTempDir +/+ ("i8t-headless-synthdefs-" ++ thisProcess.pid);
			ownDir = dir;
			ShutDown.add({ this.removeOwnDir });
		};
		if( dir.last != $/ ) { dir = dir ++ "/" };
		File.mkdir(dir);
		SynthDef.synthDefDir = dir;

		if( I8TSynthLoader.synthsLoaded.isNil ) {
			folder = I8TSynthLoader().loadSynths(this.root +/+ "Sounds/SynthDefs/*");
			// the default (userExtensionDir) load names its root folder 'root'
			folder.name = 'root';
			1.wait; // refInAncestors / addVariants / makeRefs run in a 0.4 s Task
		};
	}

	// delete the per-process synthdef dir this class created (never one given
	// by argument or I8T_SYNTHDEF_DIR)
	*removeOwnDir {
		if( ownDir.notNil and: { ownDir.contains("i8t-headless-synthdefs-") } and: { File.exists(ownDir) } ) {
			File.deleteAll(ownDir);
		};
		ownDir = nil;
	}

	// Delete i8t-headless-synthdefs-<pid> dirs left by killed runs (the crash
	// harness driver SIGTERMs a hung sclang, so its ShutDown never runs).
	// Only exact names (digits after the prefix), only real directories
	// (no files, no symlinks), only pids that are not alive (ps -p, which
	// also sees other users' processes), never this process; deleted with
	// rm -rf, which does not follow symlinks. base: the dir to sweep.
	*removeStaleDirs {|base|
		base = (base ? Platform.defaultTempDir).withoutTrailingSlash;
		(base +/+ "i8t-headless-synthdefs-*").pathMatch.do {|match|
			var path = match.withoutTrailingSlash, name = path.basename, pid;
			if( "^i8t-headless-synthdefs-[0-9]+$".matchRegexp(name) ) {
				pid = name.split($-).last.asInteger;
				if( (pid > 0) and: { pid != thisProcess.pid }
					and: { ("test -d % -a ! -L %".format(path.shellQuote, path.shellQuote)).systemCmd == 0 }
					and: { ("ps -p % >/dev/null 2>&1".format(pid)).systemCmd != 0 } ) {
					("rm -rf -- %".format(path.shellQuote)).systemCmd;
				};
			};
		};
	}

	// Refuse to continue if anything points at the real default server.
	*assertSafe {
		if( Server.default !== server ) {
			Error("I8THeadless: Server.default is not the fake server").throw
		};
		if( Server.local.serverRunning or: { Server.local.hasBooted } ) {
			// the user's server is up and this client knows about it: we still never
			// touch Server.local, but say so loudly
			"I8THeadless: localhost server is running; it will not be touched".warn;
		};
	}

	// Every test and harness path must build its main here, never with
	// I8TMain() / INSTRUMENT(): with no Server argument I8TMain.init falls back
	// to Server.local, and Group.new would send /g_new to localhost:57110,
	// the live-coding server.
	// A fresh I8TMain on the fake server. createNew = true keeps it out of the
	// I8TMain singleton so each harness case gets its own instance.
	*makeMain {|createNew = true|
		var m = I8TMain(this.server, createNew);
		m.mode = "test";
		^m
	}

	// Stop everything a main scheduled. Never frees or quits any server.
	*disposeMain {|m|
		if( m.isNil ) { ^nil };
		try { m.stop } {};
		// clear, not stop: sclang aborted at exit (std::system_error, exit 134)
		// or hung there after a run had stopped many TempoClocks
		try { m.clock.clear } {};
		// review 11-21: a disposed main leaves CmdPeriod.objects (as I8TMain.kill does), so a
		// later CmdPeriod.run in the same process doesn't panic every main disposed before it
		CmdPeriod.remove(m);
		// every main allocates mixer/fx buses; on the fake server, hand them all
		// back so a long run of mains doesn't exhaust the bus allocator
		if( m.server === server ) { server.newBusAllocators };
	}

	// a SynthDef the way `i.x = "name"` resolves it (folder main def first;
	// getSynthDefByName alone can return a SynthDesc, which I8TSynthPlayer rejects)
	*synthDef {|m, name|
		var f = m.getFolderByName(name), sd;
		if( f.notNil ) { ^f.getMainSynthDef };
		sd = m.getSynthDefByName(name);
		^if( sd.isKindOf(SynthDesc) ) { sd.def } { sd }
	}

	// number of OSC messages/bundles the fake server has swallowed
	*sentCount { ^netAddr.total }
}

// Test-only instrument whose N-th \trigger event throws inside the playing
// ParameterTrack routine: shows what a single bad play-time event kills.
// crashEvery: throw on every N-th \trigger instead (keeps throwing).
// pending: throw with operands pending ([1, nil.foo]), the shape that
// triggers sclang 3.13's try stack-corruption bug when the error is caught.
I8TCrashPlayer : I8TSynthPlayer {
	var <>crashOn = 3, <>crashEvery, <>pending = false, <calls = 0;
	trigger {|parameter, value_|
		if( parameter == \trigger ) {
			calls = calls + 1;
			if( (calls == crashOn) or: { crashEvery.notNil and: { calls % crashEvery == 0 } } ) {
				if( pending ) { ^[1, nil.i8tInjectedPendingError] };
				Error("I8TCrashPlayer: injected play-time error").throw
			};
		};
		^super.trigger(parameter, value_)
	}
}
