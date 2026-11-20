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
