I8TMixer : Sequenceable
{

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

	// per server: the ServerTree / ServerBoot functions of the mixer that rebuilds there (the newest one)
	classvar treeFuncs, bootFuncs;
	var treeFunc, bootFunc;
	// the server booted after this mixer was built: its node IDs and buses belong to the old
	// server process and the new allocators hand them out again, so it never rebuilds
	var stale;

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

	}

	// R10: Cmd-. frees every node on the server; the server then runs ServerTree.
	// Only the mixer of main registers (a stand-alone I8TMixer does not), and a newer
	// mixer on the same server replaces the older one's function.
	// ServerTree also runs on every boot: a ServerBoot hook (run before it) marks the mixer stale.
	registerTreeRebuild {
		var server = main.server;
		if( main.mixer !== this ) { ^this };
		this.class.prUnregister(server);
		treeFunc = { this.rebuild };
		bootFunc = { this.markStale };
		treeFuncs[server] = treeFunc;
		bootFuncs[server] = bootFunc;
		ServerTree.add(treeFunc, server);
		ServerBoot.add(bootFunc, server);
	}

	*prUnregister {|server|
		treeFuncs = treeFuncs ?? { IdentityDictionary.new };
		bootFuncs = bootFuncs ?? { IdentityDictionary.new };
		treeFuncs.removeAt(server) !? {|old| ServerTree.remove(old, server) };
		bootFuncs.removeAt(server) !? {|old| ServerBoot.remove(old, server) };
	}

	markStale {
		if( stale != true ) {
			stale = true;
			"INSTRUMENT: the server (re)booted, so the mixer cannot be rebuilt there. Re-create INSTRUMENT() to get its mixer back.".warn;
		};
	}

	isStale { ^stale == true }

	// removes this mixer's server hooks (only if they are still its own: a newer mixer may have replaced them).
	// Does not call I8TNode:free (main.free(this)): I8TMain:free is what calls this.
	free {
		var server = main !? { main.server };
		if( server.notNil and: { treeFuncs.notNil } and: { treeFunc.notNil } and: { treeFuncs[server] === treeFunc } ) {
			this.class.prUnregister(server);
		};
		treeFunc = nil;
		bootFunc = nil;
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
		// a double Cmd-. runs ServerTree twice after the second /g_freeAll: free what the first
		// rebuild made (errors off for that one command, so a normal Cmd-. posts nothing)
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
