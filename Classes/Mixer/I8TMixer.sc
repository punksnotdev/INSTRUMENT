I8TMixer : Sequenceable
{
	// L13(a), R58: the master safety clipper (I8TMasterLimiter) is on in every new mixer.
	// Set it to false before INSTRUMENT() to start with the stage bypassed.
	classvar <>limiterDefault = true;

	var channels;
	var channelGroups;
	var <master;
	var <fx;
	var <masterFx;
	
	var submixes;
	var sends;
	var returns;

	var <>sequencer;
	var <bus;
	// var <fxBus;
	var <outbus;
	var busSynth;
	var <mixNodeGroup;
	var <groupsNodeGroup;
	var <fxNodeGroup;

	var <masterGroup;
	var <limiter; // I8TMasterLimiter: the last node of masterGroup

	// this mixer's own ServerTree / ServerBoot / ServerQuit functions (and its \newAllocators
	// registration). Each live main's mixer has its own (a createNew main no longer replaces the
	// first one's); I8TMain:kill and free remove them.
	var treeFunc, bootFunc, quitFunc;
	// the server this mixer was built on is gone: it quit, crashed or booted again (serverLost).
	// Its node IDs and buses belong to the old server process and the new allocators hand them
	// out again, so it never rebuilds and its channels send nothing (I8TChannel:prSend)
	var stale;
	// Server:pid of the scsynth this mixer was built on (a main makes its mixer on a running server
	// only, I8TMain:init). nil: sclang did not start that scsynth
	var serverPid;
	// tree epoch (plan PLAN-i8t-sequencer-core M1, I6): treeEpoch counts the rebuild bundles this
	// mixer sent; ackedEpoch is the last one the server answered (/synced to the /sync at the end
	// of the bundle). While one is in flight a further ServerTree run sends nothing.
	// On the ack: this.changed(\rebuilt, epoch). X1 may switch treeEpoch to the main's.
	var <treeEpoch = 0, <ackedEpoch = 0, syncId, syncSince, syncFunc;

	*new {|main_|
		^super.new(main_);
	}


	init {|main_|

		main = main_;
		// this.setupSequencer( main.sequencer );

		channels = IdentityDictionary.new;
		channelGroups = IdentityDictionary.new;


		outbus = main.server.outputBus;

		// stereo: every channel's outSynth writes 2 channels (audioBus), and the master
		// channels read 2 from here; a 1-channel bus let the right side spill into the next bus
		bus = Bus.audio(main.server,2);
		// fxBus = Bus.audio(main.server,1);

		fx = I8TChannelGroup(this, main);

	}

	setupMaster {

		masterGroup = ParGroup.tail(main.parGroup);

		// execution order: instrument channels, group channels, fx channels, master.
		// The master reads the mixer bus, so everything writing to it must run first.
		// (Created in this order so the node IDs stay the same.)
		mixNodeGroup = ParGroup.head(main.parGroup);
		groupsNodeGroup = ParGroup.before(masterGroup);
		fxNodeGroup = ParGroup.before(masterGroup);

		master = this.createMasterChannels();

		masterFx = this.addFxChain('master',nil,master);

		this.registerTreeRebuild;

		// after everything else, so the node IDs above stay the same (and after
		// registerTreeRebuild, whose this.free would free the limiter's /synced responder)
		limiter = I8TMasterLimiter(this, limiterDefault != true);

	}

	// R10: Cmd-. frees every node on the server; the server then runs ServerTree.
	// Only the mixer of main registers (a stand-alone I8TMixer does not).
	// ServerTree also runs on every boot: a ServerBoot hook (run before it) marks the mixer stale.
	// The loss of the server (serverLost) comes from ServerQuit, a quit's newAllocators or that boot.
	registerTreeRebuild {
		var server = main.server;
		if( main.mixer !== this ) { ^this };
		this.free;
		serverPid = server.pid;
		treeFunc = { this.rebuild };
		bootFunc = { this.markStale };
		// a quit or a crash: Server:quit, or the exit of the scsynth this client booted
		// (Server:prOnServerProcessExit -> ServerStatusWatcher:quit), runs ServerQuit when notify is on
		quitFunc = { this.serverLost(\quit) };
		ServerTree.add(treeFunc, server);
		ServerBoot.add(bootFunc, server);
		ServerQuit.add(quitFunc, server);
		NotificationCenter.register(server, \newAllocators, this, { this.allocatorReset });
		// permanent: a Cmd-. while a rebuild is in flight must not lose its /synced
		syncFunc = OSCFunc({|msg| this.synced(msg[1]) }, '/synced', server.addr).permanent_(true);
	}

	// a rebuild was sent and not answered yet. After 2 s (placeholder, not measured) it counts as
	// lost, so a missing reply (or a fake server) cannot block the next Cmd-.
	rebuildInFlight { ^syncId.notNil and: { (Main.elapsedTime - syncSince) < 2 } }

	// a stale mixer never rebuilds, so its tree is never ready (review LOW3)
	treeReady { ^this.isStale.not and: { ackedEpoch == treeEpoch } }

	synced {|id|
		if( syncId.notNil and: { id == syncId } ) {
			syncId = nil;
			ackedEpoch = treeEpoch;
			this.changed(\rebuilt, ackedEpoch);
		};
	}

	// ServerBoot after this mixer was built: the fallback when no quit was seen (a crash with
	// notify off runs no ServerQuit and no newAllocators). Not a loss while the same scsynth runs:
	// SC also runs ServerBoot on a healthy server, when a /status.reply lands between
	// s.notify_(true) and its /done (the status watcher then finalizes a boot). Server:pid is nil
	// from the exit of the scsynth to the next boot, so it is unchanged only on that same one.
	// Without a pid (sclang did not start that scsynth) the two look alike: a loss
	markStale { if( serverPid.isNil or: { main.server.pid != serverPid } ) { this.serverLost(\boot) } }

	// Server:quit calls newAllocators once ServerStatusWatcher:quit has set hasBooted false: a quit,
	// also with notify off (no ServerQuit then), whatever the pid (that scsynth has not exited yet).
	// Server:clientID_ calls it on a server that keeps running (s.notify_(false); s.notify_(true)):
	// not a loss (as I8TMasterLimiter:allocatorReset), unless it is another scsynth: one that
	// crashed and was booted with notify off ran no ServerQuit and no ServerBoot
	allocatorReset {
		var server = main.server;
		if( server.statusWatcher.hasBooted.not or: { server.pid != serverPid } ) { this.serverLost(\quit) };
	}

	// Crash-rebuild step 1 (DESIGN-i8t-crash-rebuild §5): the server this mixer was built on is gone
	// (why: \quit or \boot). Once per mixer, a second signal does nothing: the mixer goes stale, so
	// it never rebuilds and its channels only store their settings (I8TChannel:prSend); the
	// sequencer is held exactly as by Cmd-., through its public panic (R51: i.play restores what was
	// playing); one warning says so.
	serverLost {|why|
		if( stale == true ) { ^this };
		stale = true;
		main.sequencer !? {|seq| seq.panic };
		("INSTRUMENT: %. The sequencer is held (as by Cmd-.) and the mixer sends nothing to its old nodes, whose numbers a new server hands out again. Run `i.kill; i = INSTRUMENT()` with the server up to get a working mixer back (plain INSTRUMENT() returns the same stale one, and refuses i.play).".format(
			if( why == \boot ) { "the server (re)booted, so the mixer cannot be rebuilt there" } { "the server quit or crashed" }
		)).warn;
	}

	isStale { ^stale == true }

	// removes this mixer's server hooks (I8TMain:kill and I8TMain:free call it; safe to call twice).
	// Does not call I8TNode:free (main.free(this)): I8TMain:free is what calls this.
	free {
		var server = main !? { main.server };
		if( server.notNil ) {
			treeFunc !? { ServerTree.remove(treeFunc, server) };
			bootFunc !? { ServerBoot.remove(bootFunc, server) };
			quitFunc !? { ServerQuit.remove(quitFunc, server) };
			NotificationCenter.unregister(server, \newAllocators, this);
		};
		treeFunc = nil;
		bootFunc = nil;
		quitFunc = nil;
		syncFunc !? { syncFunc.free };
		syncFunc = nil;
		syncId = nil;
		// the limiter leaves the server too: its node is freed, or, still waiting for its def, it
		// makes none (a killed main's limiter would otherwise run last, out of reach)
		limiter !? { limiter.free };
	}

	// Re-creates, under their existing node IDs and in one bundle: main's parGroup,
	// the four mixer groups, and every live channel's group, synths and send listeners.
	// This function owns parGroup's /g_new: I8TMain does not re-create any group after
	// Cmd-. (L1's R10 pt1 only keeps the clock and stops the tracks).
	// Instrument synths come back with their next note. Known limits: eq values set by
	// hand are not tracked client side, so the eq comes back flat; with several
	// individual FX on one channel their order is not kept (the chain is a dictionary).
	rebuild {
		var server = main.server, msgs = List.new, chans;
		if( main.mixer !== this ) { ^this };
		if( masterGroup.isNil or: { this.isStale } ) { ^this };
		// double Cmd-.: both ServerTree runs come after both /g_freeAll, so the first bundle is
		// enough. A run after a later /g_freeAll comes after the server answered the first /sync
		// (the server answers in order), so it is never skipped.
		if( this.rebuildInFlight ) { ^this };
		// kept as the fallback when a second run does get here (the first /synced was lost or
		// came after 2 s): free what the first rebuild made (errors off for that one command,
		// so a normal Cmd-. posts nothing)
		msgs.add( ["/error", -1] );
		msgs.add( main.parGroup.freeMsg );
		msgs.add( ["/error", -2] );
		msgs.add( main.parGroup.newMsg(server.defaultGroup, \addToHead) );
		// same actions as setupMaster: mix, groups, fx, master
		msgs.add( masterGroup.newMsg(main.parGroup, \addToTail) );
		msgs.add( mixNodeGroup.newMsg(main.parGroup, \addToHead) );
		msgs.add( groupsNodeGroup.newMsg(masterGroup, \addBefore) );
		msgs.add( fxNodeGroup.newMsg(masterGroup, \addBefore) );
		chans = this.liveChannels.asArray.select {|ch| ch.isFreed.not };
		chans.do {|ch| msgs.addAll( ch.rebuildMsgs ) };
		// listeners sit after their source's outSynth: every channel must exist first
		chans.do {|ch| msgs.addAll( ch.rebuildListenerMsgs ) };
		// the limiter, at the tail of masterGroup, with its level and bypass as they were
		// (none while its def is not on the server yet: the limiter creates the node when it lands)
		limiter !? { limiter.rebuildMsg !? {|m| msgs.add(m) } };
		treeEpoch = treeEpoch + 1;
		syncId = UniqueID.next;
		syncSince = Main.elapsedTime;
		msgs.add( ["/sync", syncId] );
		server.listSendBundle(nil, msgs);
	}


	setupSequencer {|sequencer_|

		sequencer = sequencer_;

	}



	createMasterChannels {



		^Array.fill(2,{|index|

			var masterChannel = I8TChannel(masterGroup, outbus, bus, main_:main);

			var channelName = ("system_out_" ++ index).asSymbol;


			if(masterChannel.notNil) {
				this.setupChannelSequencer( masterChannel );

				masterChannel.setAmp( 1 );
				masterChannel.setPan( index.linlin(0,1,-1,1) );

				masterChannel.setName( channelName );

				masterChannel.addOutput(
					( name: channelName, channel: index )
				);

				masterChannel;


			}
		});

	}


	at {|key|

		^channelGroups[key]

	}


	put {|key, something|
		^this.addChannel( something );

	}
	rm {|key|

		this.channelGroups.removeAt(key);

	}


	isValidSource {|source|
		^ (
			source.isKindOf(I8TInstrument)
			||
			source.isKindOf(InstrumentGroup)
		)

	}



	addChannel {|node,group|


		if( outbus.isKindOf(Bus), {

			if( this.isValidSource( node ) ) {

				var channel, channelGroup;

				if( node.isKindOf( I8TInstrument ) ) {

					if( group.isKindOf(InstrumentGroup), {

						channel = channels[ node.name ];


						if(( channel.isKindOf( I8TChannel ) == false ), {
							channel = I8TChannel(mixNodeGroup,bus, main_:main);
							channel.sequencer = sequencer;
						});


						channelGroup = channelGroups[ group.name ];

						if( channelGroup.isKindOf( IdentityDictionary ), {
							if( channelGroup.keys.includes( node.name ) == false, {
								channelGroup[ node.name ] = channel;

							});

						}, {

							channelGroups[ group.name ] = IdentityDictionary.new;

							channelGroup = channelGroups[ group.name ];

							channelGroup[ node.name ] = channel;

						});

					}, {

						// no group
						// a killed channel (channelGroup nil) counts as absent
						if( ( channels[node.name].isKindOf( I8TChannel ) == false ) or: {
							channels[node.name].getchannelGroup.isNil
						}, {

							channel = I8TChannel(mixNodeGroup, bus, main_:main);

							channel.setupSequencer( sequencer );

							channels[node.name]=channel;

							channel = channels[node.name];

						}, {
							channel = channels[node.name];
						});

					});

					if( channel.notNil ) {

						channel.setInput( node );
						channel.setName( node.name );

						^channel;

					}

				};

				if( node.isKindOf( InstrumentGroup ) ) {

					var instrumentGroup = node;
					var key = instrumentGroup.name;

					var channelGroup = channelGroups[key];
					var groupMainChannel;

					if( channelGroup.isKindOf(IdentityDictionary) == false )
					{
						channelGroup = IdentityDictionary.new;
						channelGroups[key] = channelGroup;
					};


					// create main channel for group


					if( channelGroup['group'].isKindOf(I8TChannel) == false, {

						groupMainChannel=I8TChannel(groupsNodeGroup,bus, main_:main);
						groupMainChannel.name=key;
						groupMainChannel.sequencer = sequencer;

						channelGroup['group']=groupMainChannel;

					}, {

						groupMainChannel = channelGroup['group'];

					});


					instrumentGroup.keysValuesDo({|k,groupedNode|

						var channel = channels[k];

						if(channel.isKindOf(I8TChannel)==false) {
							channel = this.addChannel( groupedNode, instrumentGroup );
						};

						channel.setInput( groupedNode );
						channel.setName( groupedNode.name );

						channel.connect( groupMainChannel );

					});

					^channelGroup['group']

				};


			};

		}, {

			"Mixer: No Outbus defined".warn;

		});



		^nil

	}



	getMasterChannels {
		^master
	}
	getChannels {
		^channelGroups
	}

	getChannel {|key|

		var channelGroup = channelGroups[key.asSymbol];

		^channelGroup
		// if( channelGroup.notNil ) {
		//
		// 	if( channelGroup.keys.size == 1 ) {
		// 		^channelGroup[key];
		// 	};
		// };
	}

	// every channel this mixer holds that has not been killed
	liveChannels {
		var all = IdentitySet.new;
		channels.do({|ch| all.add(ch) });
		channelGroups.do({|group| group.do({|ch| all.add(ch) }) });
		master.do({|ch| all.add(ch) });
		fx.allChannels.do({|ch| all.add(ch) });
		^all.select({|ch| ch.isKindOf(I8TChannel) and: { ch.getchannelGroup.notNil } })
	}

	removeChannel {|key|
		^channelGroups.removeAt(key)
	}



	setupChannelSequencer {|channel_|

		channel_.setupSequencer( sequencer );

	}

	fx_ {|key,value|
		this.addFxChain(key,value);
	}


	addFxChain{|key,fxChain|

		var fxChannel = fx.at(key);

		if( fxChannel.isNil ) {

			fxChannel = I8TChannel(fxNodeGroup, bus, main_:main);
			fxChannel.name=key;

			this.setupChannelSequencer( fxChannel );

			fx.put(key,fxChannel);

			fxChannel.sequencer = sequencer;

		};

		if( fxChain.notNil ) {
			fxChannel.rm('fx');
			fxChannel.setFxChain( fxChain );
		};


		^fxChannel

	}

}
