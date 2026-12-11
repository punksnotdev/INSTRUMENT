I8TMain : Event
{

	classvar instance;
	classvar servers;
	

	var <server;
	var <parGroup;
	var <currentServer;
	var <isBooted;

	var <>mode;
	var ready;
	var awaitingReadyBeforePlay;

	var <threadID;
	var <clock; // R8: read-only (i.clock = ... is refused by put)

	var <nodes;
	var <rootNode;

	var <playing;
	var <sequencer; // R8: read-only (i.sequencer = ... is refused by put)
	var <mixer; // R8: read-only (i.mixer = ... is refused by put)

	var <controllerManager; // R8: read-only (i.controllerManager = ... is refused by put)

	var nodes;
	var <groups;

	var midi;

	var <gui;

	var <speed;

	var <nextKey;

	var autoMIDI;

	var nextMIDIController;

	var <midiControllers;

	var synths;
	var <synthLoader;

	var <> data;

	var lastMap;

	var currentFolder;

	var clearedGroups;
	var clearedNodes;
	var clearedFunctions;

	var <proxyspace;

	var conductor;

	// last warning posted by put / group setup (tests read it)
	var <lastWarning;
	var putWarned;
	// R7: key -> logical time of its last "no such name" warning, so a typo
	// warns once per evaluation (see doesNotUnderstand)
	var missWarned;
	// chores (e) fix: the synth players this main is building (prNewPlayer, prAddChannel)
	var prBuilt;
	// R51-B (p2c): the nodes stopped by hand while panicked, during the node loop of the i.play that
	// ends the panic only (nil otherwise): a voice in it stays stopped when its parent is played.
	// Reset after the loop (a node whose play throws leaves it set until the loop of the next i.play)
	var <prPanicHandStopped;

	*new {|server_,createNew=false|

		if(( instance.isNil || createNew == true), {

			^super.new.init(server_,createNew);

		}, {

			^instance;

		});

	}
	*initClass {
		// StartUp.add {
			// var i = INSTRUMENT();
		// }
	}

	setServer {|server_|
		currentServer = server_;
	}

	

	addServer {|server_|
		if(server_.isKindOf(Server), {
			
			if( servers[ server_.name ].isNil, {				
				servers[ server_.name ] = server_;				
			});

			^servers[ server_.name ]

		}, {
			"not a server".postln;
		});
	}

	init {|server_,createNew=false|


		mode = "play";



		if( servers.isNil, {
			servers = Dictionary.new;
		});
		
		if(server_.isKindOf(Server), {
			
			var z = this.addServer( server_ );

			if( z.isKindOf(Server), {
				server = z;
				// Keep top-level serial for stable bus routing order.
				parGroup = Group.new( server );
				parGroup.register;
			});
			

		}, {
			server = Server.local;
			// Keep top-level serial for stable bus routing order.
			parGroup = Group.new( server );
			parGroup.register;
		});

		// R41/R55: one clock beat is one quarter note; a fresh session is 120 BPM (clock.tempo 2).
		// L12: the default queue (256 slots) holds 85 items, the 86th sched fails "scheduler queue is full"
		// (measured, L12 lane run B1, 11-28); 2048 slots hold 682 [inferred: 3 slots per item].
		clock = TempoClock.new( 120 / 60, queueSize: 2048 );
		// R10: Cmd-. must not stop the clock (the session survives, i.play resumes)
		clock.permanent = true;

		ready = false;
		

		if( server.serverRunning, {

			if( createNew==false ) {
				instance = this;
			};

			// R10: Cmd-. is a panic (see cmdPeriod), not a kill
			CmdPeriod.add(this);


			nodes = Dictionary.new;
			sequencer = Sequencer.new(this);

			mixer = I8TMixer.new(this);

			mixer.setupSequencer(sequencer);		
			mixer.setupMaster();

			controllerManager = ControllerManager.new(this);

			nodes = IdentityDictionary.new;
			groups = IdentityDictionary.new;


			nextKey = 0;

			rootNode = I8TNode.new(this,"rootNode");

			this.addNode( rootNode );
			midiControllers = ();
			midiControllers.inputs = List.new;
			midiControllers.outputs = List.new;

			autoMIDI = false;
			nextMIDIController = -1;

			// this.setupGUI();


			ready = true;

			if( awaitingReadyBeforePlay == true ) {
				this.play;
			};

			thisThread.randSeed = 10e6.rand;
			threadID = 10e12.rand;

			this.play;

			"".postln;
			"".postln;
			"I N S T R U M E N T".postln;
			"".postln;
			"".postln;

			isBooted = true;

		});



		// warn user if SC not running when starting INSTRUMENT manually
		if(
			server.serverRunning == false
		) {
			"please boot".warn;

			if( I8TSynthLoader.synthsLoaded.notNil, {
				if( mode=="play" ) {
				};
			});

			isBooted = false;

		};

		// dictionary for placing custom data:
		data = ();

		data.synths = () ;
		data.synths.parameters = ();

		
		synthLoader = I8TSynthLoader();

		synths = synthLoader.loadSynths();
		
		currentFolder = synths;

		// INSTRUMENT.all / current: every main that init answers, whatever its server's state.
		// With the server down and no createNew, init answers nil and nobody gets this one: not listed.
		if( createNew == true or: { instance === this } ) { INSTRUMENT.prAddMain(this) };

		if( createNew == true, {

			^this

		}, {

			^instance

		});


	}


	loadSynths {|path, parent|

		var folder;

		folder = synthLoader.loadSynths(path,parent);

		if( parent.isNil ) {
			synths = folder;
		};

	}



	setupNode {|node,key|

		var item;

		if( node.isKindOf(I8TNode) ) {


			if( nodes[key].isNil, {
					
				item = this.addNode(node,key);

				if( playing == true ) {
					item.play;
				};

				if( item.playing == true ) {
					item.play;
				};

				if( node.isKindOf(Proxy) == false ) {
					node.channel = this.prAddChannel( node );
				};
	
				// L13(d): a Proxy has no channel until it needs one (it frees its own locut then)
				if( node.isKindOf(Proxy).not and: { node.name.asString.find("kick").notNil } ) {
					node.channel.free(\locut);
				};
			}, {

				item = nodes[key];

				// R15: a Proxy replaced by a synth / folder player or the other
				// way round (or a new Proxy): setContent can't change the type
				if( node !== item and: { node.isKindOf(Proxy) or: { item.isKindOf(Proxy) } } ) {
					^this.prReplaceNodeType(item, node, key)
				};

				if( item.playing == true ) {
					item.play;
				};

				item.setContent(node);

			});

			^item;

		};

		// not a node (e.g. I8TSynthPlayer returned nil): nothing was set up
		^nil

	}

	// R15: the instrument under key changes type (synth / folder player <->
	// Proxy). The old one is stopped and unregistered from the nodes; the new
	// one takes the same name and the same sequencer track, so the patterns
	// carry over, and plays if the old one was playing. The new one keeps the
	// name's channel (ruling 4b); a Proxy plays through it (L13(d)).
	prReplaceNodeType {|old, node, key|
		var wasPlaying = old.playing == true, item;
		var oldChannel = this.prChannelOf(old);
		// C4: a Proxy has no voices: the old player's voices leave first (each stopped once,
		// by removeNode), so old.stop below has none to reach
		var dropped = this.prDropVoicesOf(old);
		old.stop;
		nodes.removeAt(key);
		item = this.addNode(node, key);
		if( node.isKindOf(Proxy).not and: { node.respondsTo(\channel_) } ) {
			// the name's channel, if still live: the same one the old synth had
			node.channel = this.prAddChannel( node );
		};
		// ruling 4b / R15: a Proxy keeps the old instrument's channel ("same channel"), so it
		// is neither leaked nor replaced and comes back with the next synth under this name.
		// L13(d): Proxy:channel_ makes it the channel's input, so the proxy plays through it.
		if( node.isKindOf(Proxy) and: { oldChannel.isKindOf(I8TChannel) } and: { oldChannel.getchannelGroup.notNil } ) {
			node.channel = oldChannel;
		};
		if( wasPlaying or: { playing == true } ) { item.play };
		this.prWarn("INSTRUMENT: i.% is now a % (was a %); patterns carried over".format(key, node.class.name, old.class.name)
			++ this.prDroppedVoicesNotice(dropped));
		^item
	}

	// chores (e): I8TSynthInstrument:init gives a new synth / folder player a Group of its own,
	// in parGroup. Its channel's setInput then moves it to the channel's group, and nothing kept
	// the first one, so every new player left one empty group on the server (measured 12-05 on
	// main 4404e1f, fake server: +1 per new instrument, +5 over 5 proxy -> synth -> proxy swaps,
	// +10 over 5 instrument -> group -> instrument; synth -> synth keeps the player: 0).
	// That group is freed once the channel has taken over, and only for a player this main
	// built itself (prNewPlayer; review MED on 2c26c1c): an object the user built and put (a
	// Looper, a player that already played, a player already on a channel) keeps its group and
	// whatever sounds in it, as on main.
	prAddChannel {|node|
		var own = node.tryPerform(\group), built = prBuilt.notNil and: { prBuilt.includes(node) }, channel;
		if( built ) { prBuilt.remove(node) };
		channel = mixer.addChannel(node);
		if( built and: { node.tryPerform(\group) !== own } ) { own.free };
		^channel
	}

	// a synth player this main builds (i.x = \def, a group member, a swap): marked until the
	// setupNode that follows has run, so prAddChannel may free the empty group it was born with.
	// Not a synthdef (a folder whose main item is a folder): no player, nothing marked (nil).
	prNewPlayer {|synthdef|
		var player = I8TSynthPlayer(synthdef, main_: this);
		if( player.notNil ) {
			if( prBuilt.isNil ) { prBuilt = IdentitySet.new };
			prBuilt.add(player)
		};
		^player
	}
	prEndBuild {|node| if( prBuilt.notNil ) { prBuilt.remove(node) } }

	// C4: the voices of an instrument that is replaced (R11 / R15) leave the session with it
	// (I8TSynthPlayer:prDropVoices; any other node has none). Returns their keys.
	prDropVoicesOf {|node| ^(node.tryPerform(\prDropVoices) ? []) }
	// the part of the replace notice naming the dropped voices ("" when there were none,
	// so an instrument without voices gets main's notice)
	prDroppedVoicesNotice {|keys|
		^if( keys.isEmpty, { "" }, {
			"; its voices % are removed with it".format(keys.collect(_.asString).join(", ")) })
	}

	// a node's mixer channel for INSTRUMENT's own reads: a Proxy's channel is lazy (L13(d)),
	// and reading Proxy:channel would make one, so ask it for the one it has, if any
	prChannelOf {|node|
		if( node.respondsTo(\channelIfAny) ) { ^node.channelIfAny };
		if( node.respondsTo(\channel) ) { ^node.channel };
		^nil
	}

	addNode {|node,key|

		if( key.isNil) {
			key = nextKey;

		};
		if( nodes[key].notNil ) {
			nodes.removeAt(key);
		};

		if( node.name != "rootNode", {

			node.name = key;

			nodes[key] = node;

			if( node.isKindOf(Sequenceable), {
				node.sequencer = sequencer;
				sequencer.registerInstrument(node);
				controllerManager.addInstrument( node, key );
			})

		});

		^nodes[key]

	}

	removeNode{|key|
		nodes[key].stop;
		nodes.removeAt(key);
	}



	free {|node|
		if( node.isNil, {
			// the whole main goes: out of INSTRUMENT.all first, so it leaves even if a step below throws
			INSTRUMENT.prRemoveMain(this);
			mixer.free;
			// its MIDIdefs are permanent (Cmd-. keeps them): they go here, not on a later Cmd-.
			controllerManager !? { controllerManager.free };
			nodes.do({|n| n.free; });
			nodes.clear;
		}, {
			// chores (d): its voices ('pad.1', ...) leave the session with it, as on a replace (C4):
			// each stopped once, node and track gone (main kept them in nodes: i.play played them)
			this.prDropVoicesOf(node);
			if( node.isKindOf(Sequenceable), {
				sequencer.unregisterInstrument(node);
				node.free;
			});
			nodes[node.name] = nil;
		});
	}

	speed_ {|speed_|
		sequencer.speed = speed_;
	}

	// R10: Cmd-. (CmdPeriod calls this): stop every track and routine, keep the
	// instruments, patterns and clock. i.play resumes.
	cmdPeriod {
		if( sequencer.notNil ) { sequencer.panic };
	}

	play {
		var wasPlaying, idle, resumed = false, handStopped, seqd;

		// crash-rebuild (brief item 4): the server was lost (I8TMixer:serverLost), so stay held:
		// resuming would send notes to node numbers a new server hands out again. R7: one warning,
		// not repeated by a further i.play unless another INSTRUMENT warning came in between
		if( mixer.notNil and: { mixer.isStale } ) {
			var msg = "INSTRUMENT: i.play ignored: the server % was lost, so this INSTRUMENT stays held. Re-create it with the server up: i.kill; i = INSTRUMENT()".format(server.name);
			if( lastWarning != msg ) { this.prWarn(msg) };
			^this
		};

		if( ready == true, {

			// Cmd-. leaves `playing` alone: true here means the last transport
			// call was i.play, i.e. Cmd-. (if any) interrupted a playing session
			wasPlaying = playing == true;
			playing = true;

			// R10 + review B1: after Cmd-., resume restarts what the panic stopped
			// (on the next bar, from step 0). That alone is i.play only when the
			// panic interrupted a playing session and held something: then a node
			// stopped by hand before Cmd-. stays stopped. Otherwise (Cmd-. after
			// or before i.stop / i.pause, or a panic that held nothing) i.play
			// falls through and plays every node as after a plain i.stop. A track
			// resume (or the user, while panicked) already started is not doubled:
			// ParameterTrack:play on a running track only restarts it from step 0
			// on the next bar (review B1': skipping such a node left its other
			// parameters, e.g. an amp pattern, off). "Resume started something" is
			// read off the parameter tracks that were idle before it.
			// A node stopped by hand while panicked stays out of both (review MEDIUM).
			if( sequencer.isPanicked == true ) {
				handStopped = sequencer.panicStoppedInstruments.copy;
				seqd = sequencer.panicSeqdInstruments.copy;
				idle = List.new;
				sequencer.sequencerTracks.do({|t|
					t.parameterTracks.do({|p| if( p.playing != true ) { idle.add(p) } })
				});
				sequencer.resume;
				resumed = idle.any({|p| p.playing == true });
				if( wasPlaying and: { resumed } ) {
					// R10 + R31b ("S; Cmd-.; i.play" plays as "S; i.play"): a node seq'd while
					// panicked is a node the user asked for, so as the fall-through's node.play
					// would, its tracks resume did not start (e.g. the amp of a node stopped by
					// hand before Cmd-.) play too. Tracks already running keep their phase.
					seqd.do({|node|
						if( handStopped.includes(node).not ) {
							sequencer.sequencerTracks[node.name] !? {|t|
								t.parameterTracks.do({|p| if( p.playing != true ) { p.play } })
							}
						}
					});
					^this
				};
			};

			prPanicHandStopped = handStopped;
			nodes.collect({|node|

				var wasCleared = false;
				
				// TODO: también checar con storage:
				if(clearedNodes.notNil, {
					if(clearedNodes.includes(node)){
						wasCleared = true;
					};
				});
				if( (wasCleared==false) && data.storage.notNil, {
					data.storage.keysValuesDo({|k,v|
						wasCleared = wasCleared || v.nodes.includes(node);
					});
				});

				// a member its group dropped on re-evaluation stays stopped
				if( (wasCleared == false) and: { this.prRemovedGroupMember(node).not }
					and: { handStopped.isNil or: { handStopped.includes(node).not } } ) {
					node.play;
				};
			});
			prPanicHandStopped = nil;
			if( conductor.notNil ) { conductor.play };
			sequencer.play;

		}, {
			awaitingReadyBeforePlay = true;
		});
	}

	pause {
		playing=false;
		sequencer.pause;
	}
	

	clearCheckGroup {|group,name|
	
		var wasCleared = false;

		if( data.storage.notNil, {
			data.storage.keysValuesDo({|k,v|
				if( k != name ) {
					wasCleared = wasCleared || v.groups.includes(group);
				};
			});
		});	

		
		if( clearedGroups.notNil ) {
			wasCleared = wasCleared || clearedGroups.includes(group);			
		};


		^wasCleared
	
	}

	clearCheckNode {|node,name|
		
		var wasCleared = false;

		if( data.storage.notNil, {
			data.storage.keysValuesDo({|k,v|
				if( k != name ) {
					wasCleared = wasCleared || v.nodes.includes(node);
				};
			});
		});	

		if( clearedNodes.notNil ) {
			wasCleared = wasCleared || clearedNodes.includes(node);			
		};

		^wasCleared
	
	}

	isTrackPlaying {|item|

		var track;

		if( item.isNil ) {
			^false;
		};

		if( sequencer.notNil && item.respondsTo(\name), {
			track = sequencer.sequencerTracks[item.name];
			if( track.notNil ) {
				^(track.playing == true);
			};
		});

		if( item.respondsTo(\playing), {
			^(item.playing == true);
		});

		^false

	}


	// R9: at the next bar line (snapshot, pause and jump to 0 all happen there);
	// now: true does it right away
	clear {|name, now = false|
		if( now == true, { this.prClear(name) }, { sequencer.atNextBar({ this.prClear(name) }) });
	}

	prClear {|name|

		var clearName;
		var snapshotGroups;
		var snapshotNodes;
		var snapshotEmpty;

		clearName = if( name.notNil, { name.asSymbol }, { nil });

		snapshotGroups = groups.values.reject({|g| this.clearCheckGroup(g, clearName) });
		snapshotNodes = nodes.values.reject({|n| this.clearCheckNode(n, clearName) });

		// Preserve stop state by only snapshotting tracks that are currently active.
		snapshotGroups = snapshotGroups.select({|g| this.isTrackPlaying(g) });
		snapshotNodes = snapshotNodes.select({|n| this.isTrackPlaying(n) });

		// a second clear sees nothing playing: keep the earlier snapshot
		// instead of replacing it with an empty one
		snapshotEmpty = snapshotGroups.isEmpty and: { snapshotNodes.isEmpty } and: { sequencer.repeatFunctions.isEmpty };

		if( name.notNil, {

			if( data.storage.isNil ) {
				data.storage = ();
			};

			if( snapshotEmpty.not or: { data.storage[clearName].isNil } ) {
				data.storage[clearName] = (
					groups: snapshotGroups.copy,
					nodes: snapshotNodes.copy,
					functions: sequencer.repeatFunctions.copy,
				);
			};

		}, {

			if( snapshotEmpty.not or: { clearedFunctions.isNil } ) {
				clearedGroups = snapshotGroups.copy;
				clearedNodes = snapshotNodes.copy;

				clearedFunctions = sequencer.repeatFunctions.copy;
			};

		});


		snapshotGroups.collect({|g|

			g.pause;

		});

		snapshotNodes.collect({|n|

			n.pause;

		});

		this.clearSequencerFunctions();

		sequencer.go(0, true);

	}

	// R9: at the next bar line, like clear; now: true does it right away
	restore {|name, now = false|
		if( now == true, { this.prRestore(name) }, { sequencer.atNextBar({ this.prRestore(name) }) });
	}

	prRestore {|name|
		if( name.notNil, {


			if( data.storage.notNil and: { data.storage[name.asSymbol].notNil }, {
			
				sequencer.repeatFunctions = data.storage[name.asSymbol].functions.copy;

				data.storage[name.asSymbol].nodes.collect({|n|
					if( this.prRemovedGroupMember(n).not ) { n.play };
				});
				data.storage[name.asSymbol].groups.collect({|g|
					g.play;
				});

			}, {

				( "Key '" ++ name ++ "' not found in storage" ).warn;

			});


		}, {

			// restore without an earlier clear: keep the current functions
			// (a nil table kills the beat routine on the next beat)
			if( clearedFunctions.notNil ) {
				sequencer.repeatFunctions=clearedFunctions.copy;
			};

			(clearedNodes ? []).collect({|n|
				if( this.prRemovedGroupMember(n).not ) { n.play };
			});
			(clearedGroups ? []).collect({|g|
				g.play;
			});
			
			clearedNodes = List.new;
			clearedGroups = List.new;

		});

		sequencer.go(0, true);

	}

	stop {

		playing=false;

		nodes.collect({|node|
			node.stop;
		});

		sequencer.stop;

		if( mode=="play" ) {
			"I N S T R U M E N T stopped".postln;
		};

	}

	// R9: jump to `time` on the next bar line; now: true jumps right away
	go {|time=0, now = false|

		time = time ? 0;
		if( time.isNumber.not ) {
			("go: time must be a number, got " ++ time.cs).warn;
			^this
		};
		sequencer.go(time, now);

	}

	when {|time, function|
		if( time.isInteger, {
			if( ((time.notNil) && ( function.isKindOf(Function) )),{

				sequencer.singleFunctions[time] = function;

			}, {

				if(sequencer.singleFunctions[time].isKindOf(Function), {
					sequencer.singleFunctions.removeAt(time);
				});

			});

		}, {
			"time should be an Integer".postln;
		});
	}

	clearSequencerFunctions {
		sequencer.clearRepeatFunctions();
	}

	every {|time, function, wait|
		if( time.isInteger, {
			if(function.notNil,{
			if( ((time.isInteger) && ( function.isKindOf(Function) )),{
				if( sequencer.repeatFunctions[time].isKindOf(List), {
					sequencer.repeatFunctions[time].add( ( function:function, offset: wait ));
				}, {
					sequencer.repeatFunctions[time] = List.new;
					sequencer.repeatFunctions[time].add( ( function:function, offset: wait ) );
				});

			}, {

				if(sequencer.repeatFunctions[time].isKindOf(Function), {
					sequencer.repeatFunctions.removeAt(time);
				});

			});

			}, {
				sequencer.repeatFunctions[time] = nil;

			});
		}, {
			"time should be an Integer".postln;
		});

	}

	//
	// dontPlay {|instruments, lengths|
	//
	// 	var payload;
	//
	// 	payload = ();
	//
	// 	if( instruments.notNil, {
	//
	// 		payload.instruments = instruments;
	//
	// 		if( (instruments.isKindOf(I8TInstrument)), {
	// 			payload.instruments = [instruments];
	// 		});
	//
	// 	});
	// 	if( lengths.notNil, {
	//
	// 		payload.lengths = lengths;
	//
	// 		if( (lengths.isInteger||lengths.isFloat), {
	// 			payload.lengths = [lengths];
	// 		});
	//
	// 	});
	//

	//
	//
	// }
	//
	// for {}

	mapController {|ctlDesc|
		if(ctlDesc.controllers.isArray, {
			ctlDesc.controllers.collect({|controller|
				//,index|

				// controller.index = index;

				controllerManager.map(
					controller, InstrumentController()
				);

			});
		});

	}


	map {|controller,target,parameter,range|

		if( controller.isKindOf(MIDIController), {

			if( (
				target.isKindOf(Sequenceable)
				||
				target.isKindOf(InstrumentGroup)
				||
				target.isKindOf(MIDIControllerTarget)
			), {
				controllerManager.map(controller,target,parameter,range);
				("mapped: "++controller.name++" > "++target.name++": "++parameter).postln;
			}, {
				"Target not of class 'I8TInstrument'"
			});

		}, {
			"Controller not of class 'MIDIController'"
		});

	}
	unmap {|controller,target,parameter|
		^controllerManager.unmap(controller,target,parameter);
	}

	setupGUI {

		^gui = I8TGUI(this);

	}

	midi_ {|on=false|

		^controllerManager.midi_( on );
	}

	startMidi {
		controllerManager.midi_( true );
	}

	midi {
		^controllerManager.midi.devices;
	}


	// R41/R48: quarter-note BPM (clock.tempo is beats per second)
	tempo {
		^clock.tempo*60;
	}
	bpm {
		^this.tempo();
	}

	tempo_ {|bpm|
		var value = bpm;
		// nil and Strings hung sclang, 0 / negatives failed in TempoClock
		if( value.isString ) { value = value.asFloat };
		if( value.isNumber.not or: { value.isNaN } or: { value.abs == inf } or: { value <= 0 } ) {
			("tempo: expected a number > 0, got " ++ bpm.cs ++ " (tempo stays " ++ this.tempo ++ ")").warn;
			^this
		};
		clock.tempo = value/60;

		if( proxyspace.isKindOf(ProxySpace)) {
			proxyspace.makeTempoClock(clock.tempo,'instrument',clock);
		};

	}

	bpm_ {|bpm|
		this.tempo_( bpm );
	}

	// ------------------------------------------------------------ scale / key (see I8TScale)

	// i.key = 'Dm'; i.scale = \dorian; i.key = 'D dorian'; i.key = nil (back to C major, unset)
	scale { ^I8TScale.current }
	scale_ {|spec| I8TScale.setGlobal(spec) }
	key { ^I8TScale.current }
	key_ {|spec| I8TScale.setGlobal(spec) }

	// global key/scale track: i.seq(\key, "Dm:2 G C F"). Returns the conductor (a Sequenceable).
	seq {|parameter, pattern, test|
		^this.conductor.seq(parameter, pattern, test);
	}

	conductor {
		if( conductor.isNil ) {
			conductor = I8TConductor.new;
			if( sequencer.notNil ) { conductor.setupSequencer(sequencer) };
		};
		^conductor;
	}

	proxyspace_{|proxyspace_|

		if( proxyspace_.isKindOf(ProxySpace)) {
			proxyspace = proxyspace_;
			proxyspace.makeTempoClock(clock.tempo,'instrument',clock);
		};

	}


	put {|key,something|

		var item;

		if( [\scale, \key].includes(key) ) {
			if( something.notNil ) {
				"INSTRUMENT: '%' is reserved for the scale/key (i.% = ...). Choose another name for the instrument.".format(key, key).warn;
			};
			^nil
		};

		// R8: a name that is a method of the main (engine accessors such as
		// sequencer / mixer / clock / server, transport such as play / stop,
		// Event / Object methods such as size): i.<name> would call the method,
		// never reach the instrument, so refuse it
		if( this.respondsTo(key) ) {
			if( something.notNil ) {
				this.prWarn("INSTRUMENT: '%' is reserved (i.% is an INSTRUMENT method). Choose another name for the instrument.".format(key, key));
			};
			^nil
		};

		// C4: 'pad.1', 'pad.2', ... are the keys of pad's voices (i.pad.voices = n); a user
		// instrument under such a key would take a voice's node and track
		if( something.notNil and: { key.asString.includes($.) } ) {
			this.prWarn("INSTRUMENT: '%' has a '.': such names are kept for voices (i.pad.voices = 3 makes 'pad.1', 'pad.2'). Choose another name for the instrument.".format(key));
			^nil
		};

		nextKey = key;
		putWarned = false;

		if( something.isNil, {

			if( nodes[key].notNil, {
				^nodes[key]
			});

			if( groups[key].notNil, {
				^groups[key]
			});

			^nil;

		}, {


				// create node(s) depending on input type:

				if( something.isKindOf(I8TNode), {
					item = this.setupNode( something, key );
				});


				// a folder name is handled by the folder branch below
				if( synthLoader.validateSynthName(something) and: { synthLoader.validateFolderName(something).not } ) {

					var synthdef = this.prResolveSynthDef(something);
					if( synthdef.notNil and: { synthLoader.validateSynthDef(synthdef) } ) {
						item = this.prSynthPlayerFor(synthdef, key);
					}

				};

				if( (
						something.isKindOf(SynthDef)
						||
						something.isKindOf(SynthDefVariant)
					)
				) {

					item = this.prSynthPlayerFor(something, key);

				};

				if( something.isKindOf(I8TFolder) ) {

					item = this.prFolderPlayerFor(something, key);

				};


				if( synthLoader.validateFolderName(something) ) {

					item = this.prFolderPlayerFor(synthLoader.getFolderByName(something), key);

				};


				if((
					(
						something.isKindOf(Collection)
						&&
						(something.isKindOf(SynthDefVariant)==false)
					)
					&&
					(something.isKindOf(I8TFolder)==false)
					&&
					(something.isKindOf(String)==false)
				)) {

					item = this.upsertGroup( something, key );

				};


				if( something.isKindOf(NodeProxy)) {

					item = Proxy(something);
					// setupNode registers it under key (R15: replacing a synth
					// player keeps the track and its patterns)
					item = this.setupNode( item, key );
				};



				if( item.isNil ) {
					// a more specific warning may already have been posted
					this.prMissWarned(key);
					if( putWarned != true ) {
						if( something.isString or: { something.isKindOf(Symbol) } ) {
							this.prWarn("INSTRUMENT: no synth or folder named '" ++ something ++ "' (i." ++ key ++ " not set)"
								++ if( this.prKnownInLibrary(something), { " - the synth library may still be loading: re-evaluate" }, { "" }));
						} {
							this.prWarn("INSTRUMENT: can't make an instrument from " ++ something.cs.keep(80) ++ " (i." ++ key ++ " not set)");
						};
					};
					^nil
				};

				// MIDI:

				if( midiControllers.inputs.notNil ) {

					if( (autoMIDI == true) && (midiControllers.inputs.size > 0),{

						if( item.notNil ) {

							if( item.isKindOf(InstrumentGroup) || item.isKindOf(I8TInstrument) ) {

								var nextIndex;
								var next;
								var shouldIncrement = true;

								controllerManager.controlTargetMap.collect({
									|mapping_,key_|

									var mapping, key;

									if( mapping_.isKindOf(List) ) {
										mapping = mapping_[0];
									};


									if( mapping_.isKindOf(Event) ) {

										mapping = mapping_;

										if( mapping.target.name == item.name ) {

											shouldIncrement = false;

											midiControllers.inputs.collect({|input|

												if(input.isKindOf(MIDIController)){

													if(input.key==key) {
														next=input
													}
												}

											});

										}
									};

								});

								if( shouldIncrement == true ) {
									nextMIDIController =  ( nextMIDIController + 1 ) % midiControllers.inputs.size;
									next = midiControllers.inputs[nextMIDIController];
								};

								(["SHOULD AUTOMIDI!",next,item]).postln;

								if( (next.notNil && item.notNil),{

									this.map( next, item, \amp,[0,1]);

								});

							}

						};

						autoMIDI = false;
						("Assigned MIDI controller:"++nextMIDIController).postln;
						"Auto MIDI disabled".postln;
					});

				};

				this.prReplaceOtherKind(key, item);

				super.put(key,item);

				^item;

			});

	}


	// R11: i.k = <group> where i.k was an instrument, or the other way round.
	// Called only once the new item was built: the old one is stopped and
	// unregistered (a group with its members), and the new item gets a fresh
	// sequencer track (tracks are keyed by name, so it would otherwise inherit
	// the old one's patterns). An old instrument's mixer channel is killed (R32);
	// so are an old group's members' channels (ruling 4a, ASSUMED).
	prReplaceOtherKind {|key, item|
		var old = if( item.isKindOf(InstrumentGroup), { nodes[key] }, { groups[key] }), dropped;
		if( old.isNil or: { old === item } ) { ^this };
		// C4: the voices of the old instrument (or of an old group's members) go first, each
		// stopped once (by removeNode), so the stops below have none to reach
		dropped = if( old.isKindOf(InstrumentGroup), {
			old.dictionary.values.collect {|m| this.prDropVoicesOf(m) }.flatten
		}, { this.prDropVoicesOf(old) });
		this.prWarn("INSTRUMENT: i.% was % and is replaced by %; the old one is stopped and its patterns are not carried".format(
			key, if( old.isKindOf(InstrumentGroup), "a group", "an instrument" ), if( item.isKindOf(InstrumentGroup), "a group", "an instrument" ))
			++ this.prDroppedVoicesNotice(dropped));
		if( old.isKindOf(InstrumentGroup), {
			old.stop;
			old.dictionary.values.do {|m|
				if( m.isKindOf(Sequenceable) and: { nodes[m.name] === m } ) {
					m.stop;
					// ruling 4a (ASSUMED): free the member's mixer channel, as R32 does for an instrument
					this.prChannelOf(m) !? {|ch| if( ch.isKindOf(I8TChannel) ) { ch.kill } };
					sequencer.unregisterInstrument(m);
					nodes.removeAt(m.name);
				};
			};
			groups.removeAt(key);
		}, {
			old.stop;
			// R32: free its mixer channel (a killed channel counts as absent,
			// so a later instrument under this name gets a new one)
			this.prChannelOf(old) !? {|ch| if( ch.isKindOf(I8TChannel) ) { ch.kill } };
			nodes.removeAt(key);
		});
		sequencer.unregisterInstrument(item);
		sequencer.registerInstrument(item);
		if( playing == true ) { item.play };
	}

	// true when a group dropped this node when it was re-evaluated. chores (d): a voice is out
	// while its parent is ('g_c.1' with g_c), so i.play / restore don't restart it on its own
	prRemovedGroupMember {|node|
		if( node.isKindOf(I8TSynthVoice) ) { node = node.parent };
		^groups.notNil and: {
			groups.values.any {|g|
				g.isKindOf(InstrumentGroup) and: { g.removedKeys.notNil } and: {
					g.removedKeys.any {|k| g.dictionary[k] === node }
				}
			}
		}
	}

	prWarn {|message|
		lastWarning = message;
		putWarned = true;
		message.warn;
	}

	// R7: i.nope (no such key) returns a do-nothing I8TMissing after one
	// warning, so i.nope.seq(...) doesn't throw. Event's own lookup (a stored
	// value, i.x = ... setters) is unchanged.
	doesNotUnderstand {|selector ... args|
		if( know and: { selector.isSetter.not } and: { this.at(selector).isNil } ) {
			// i.k2 = "typo"; i.k2.seq(...); i.k2.amp = 1: a put or an earlier
			// lookup already warned about this key in this same evaluation
			// (same logical time): don't warn again
			if( this.prMissWarned(selector) ) { ^I8TMissing(selector) };
			^I8TMissing.lookup(selector, this.keys, "INSTRUMENT: no instrument named", { |msg| lastWarning = msg })
		};
		// R8: i.sequencer = x (a getter with no setter): refuse in put with
		// one warning, instead of Event storing x under a name nobody can read
		if( know and: { selector.isSetter } and: { this.respondsTo(selector.asGetter) } ) {
			^this.put(selector.asGetter, args[0])
		};
		^this.superPerformList(\doesNotUnderstand, selector, args)
	}

	// true if key was already marked at this logical time; marks it either way
	prMissWarned {|key|
		var now = thisThread.seconds, seen;
		missWarned = missWarned ?? { IdentityDictionary.new };
		seen = missWarned[key] == now;
		missWarned[key] = now;
		^seen
	}

	// A synth name -> a SynthDef usable by I8TSynthPlayer, or nil (after a warning).
	// getSynthDefByName may give a SynthDesc: its .def is only a real SynthDef
	// after SynthDef.add; after .store, for defs read from disk and for library
	// synths while the loader's refs are still being built it is an empty
	// SynthDef with name nil.
	prResolveSynthDef {|name|
		var synthdef = synthLoader.getSynthDefByName(name), found;
		if( synthdef.isKindOf(SynthDef) or: { synthdef.isKindOf(SynthDefVariant) } ) { ^synthdef };
		if( synthdef.isKindOf(SynthDesc) ) {
			if( synthdef.def.notNil and: { synthdef.def.name.notNil } ) { ^synthdef.def };
			found = this.prFindLibraryDef(name);
			if( found == \ambiguous ) {
				this.prWarn("INSTRUMENT: '%' is not ready yet: the synth library may still be loading, re-evaluate".format(name));
				^nil
			};
			if( found.notNil ) { ^found };
			this.prWarn("INSTRUMENT: '%' was stored, not added: use SynthDef(...).add (if it is a library synth, the library may still be loading: re-evaluate)".format(name));
			^nil
		};
		^nil
	}

	// The SynthDef named `name` in the loaded synth folders (they hold the
	// SynthDefs from Sounds/SynthDefs even before the loader's aliases exist),
	// nil if there is none, or \ambiguous when the settled library could
	// resolve the name to something else: more than one def of that name,
	// a folder of that name, or another def whose name contains it (the
	// loader makes family folders such as cymbal -> cymbalElectro).
	prFindLibraryDef {|name|
		var info = this.prLibraryMatches(name);
		if( info.exact.isEmpty ) { ^nil };
		if( (info.exact.size > 1) or: { info.related.size > 1 } or: { info.folder } ) { ^\ambiguous };
		^info.exact.asArray.first
	}

	// true when `name` appears in the loaded synth folder tree (as a def name
	// or as a key) although it isn't resolvable at the top level yet: the
	// loader builds those aliases (kick, hihat, ...) in a Task shortly after
	// loading. A plain typo is found nowhere.
	prKnownInLibrary {|name|
		var info = this.prLibraryMatches(name);
		^info.exact.notEmpty or: { info.key }
	}

	// (exact: defs named `name`, related: defs whose name contains it,
	//  folder: whether a folder of that name exists), case-insensitive except exact
	prLibraryMatches {|name|
		var defs = IdentitySet.new, folders = Set.new, keys = Set.new, visited = IdentitySet.new, visit;
		var lower = name.asString.toLower;
		visit = {|folder|
			if( folder.isKindOf(Dictionary) and: { visited.includes(folder).not } ) {
				visited.add(folder);
				folder.keysValuesDo {|k, v|
					keys.add(k.asString.toLower);
					if( v.isKindOf(SynthDef) and: { v.name.notNil } ) { defs.add(v) };
					if( v.isKindOf(I8TFolder) ) {
						folders.add(k.asString.toLower);
						v.name !? {|n| folders.add(n.asString.toLower) };
						visit.(v);
					};
				};
			};
		};
		visit.(synthLoader.synths);
		^(
			exact: defs.select {|d| d.name.asString == name.asString },
			related: defs.select {|d| d.name.asString.toLower.contains(lower) },
			folder: folders.includes(lower),
			key: keys.includes(lower)
		)
	}

	prFolderPlayerFor {|folder, key|
		var synthdef = folder.getMainSynthDef;
		if( synthdef.isNil ) {
			this.prWarn("INSTRUMENT: folder '%' has no synth of its own: use one of the synths inside it (i.% not set)".format(folder.name, key));
			^nil
		};
		^this.prSynthPlayerFor(synthdef, key)
	}

	// i.x = <synthdef> on a key that already holds a SynthPlayer swaps its
	// synthdef instead of building a new player. (A new player on that key would
	// go to setupNode's setContent branch, which never calls prAddChannel, so the
	// group it was born with would stay on the server.)
	prSynthPlayerFor {|synthdef, key|
		var item = nodes[key], player;
		if( item.isKindOf(I8TSynthPlayer) ) {
			item.synthdef = synthdef;
			if( item.playing == true ) { item.play };
			^item
		};
		player = this.prNewPlayer(synthdef);
		item = this.setupNode(player, key);
		this.prEndBuild(player);
		^item
	}


	upsertGroup {|group_,key_|

		if( key_.notNil && group_.isKindOf(Collection) ) {

			var item;

			if( this.validateGroupItems(group_), {

				// if group already exists, update, otherwise create
				if( groups[key_].notNil, {

					item = this.updateGroup( key_, group_ );

					mixer.addChannel( item );

				}, {

					item = this.createGroup( key_, group_ );

					if( group_.size > 0 and: { item.keys.size == 0 } ) {
						this.prWarn("INSTRUMENT: none of the members of i.% could be created (group not set)".format(key_));
						^nil
					};

					groups[key_] = item;

					mixer.addChannel( item );
					sequencer.registerInstrument(item);
					controllerManager.addInstrument( item, key_ );

					if( playing ) {
						item.play;
					};

				});


			}, {

				if( mode=="play" ) {
					"Not a valid InstrumentGroup".warn;
				};

			});


			^item;

		};

	}


	// mixer


    fx {

		^mixer.fx;

    }

    fx_ {|key,fx|
		^mixer.addFxChain(key,fx)
    }



	updateMixerGroup {|group|

		if( group.isKindOf(InstrumentGroup)) {

			if( group.name.notNil, {

				^this.upsertGroup(group,group.name);

			}, {

				"Main: cannot update group with nil name".postln;

			});

		}

	}





	displayTracks {

		var tracks = List.new;

		sequencer.sequencerTracks.keysValuesDo({|k,v|
			var track = ();

			track.name=v.name;

			if( v.playing == true ) {
				track.playing=true
			};

			tracks.add(track);
		});

		if( gui.notNil ) {
			gui.tracks = tracks.asArray;
		}

	}

	selectPlayingTracks{|selection|

		[selection].postln;
		// sequencer.sequencerTracks.collect({|track,index|
		// 	if( selection.indexOf(index).notNil, {
		// 		"play".postln;
		// 		track.play;
		// 	}, {
		// 		// if(track.playing == true) {
		// 			"stop".postln;
		// 			track.stop;
		// 		// }
		// 	});
		// })


	}

	displayNextPattern {|nextPattern|

		if( gui.notNil ) {
			gui.currentPattern = nextPattern;
		}
	}

	autoMIDI {|enabled|
		if( ( enabled.isKindOf(Number) || enabled.isNil), {
			if(enabled != false ){

				autoMIDI = true;
				if( (enabled.isKindOf(Number) )) {
					if( ( enabled>=0 ) && (enabled < midiControllers.inputs.size )) {
						nextMIDIController = enabled-1;
					};
				};
				"Auto MIDI enabled".postln;
			};
		}, {
			autoMIDI = false;
			"Auto MIDI disabled".postln;
		});
	}

	autoMIDI_ {|enabled|
		this.autoMIDI(enabled);
	}


	synths {
		^synthLoader.synths
	}

	synths_ {|list|
		^synthLoader.synths_(list);
	}


	listSynths {|item|
		^synthLoader.listSynths(item);
	}





	kill {
		// out of INSTRUMENT.all first, so it leaves even if a step below throws
		INSTRUMENT.prRemoveMain(this);
		// re-inits piled dead mains up in CmdPeriod.objects (each would panic on Cmd-.)
		CmdPeriod.remove(this);
		// the mixer's ServerTree / ServerBoot hooks go now (I8TMixer:free only removes hooks, so
		// a later I8TMain:free calling it again is harmless)
		mixer !? { mixer.free };
		// the controllers' MIDIdefs are permanent: free them now, not on the next Cmd-. /
		// watcher poll (ControllerManager:free is idempotent, so kill twice == once)
		controllerManager !? { controllerManager.free };
		if( instance.notNil ) {
			this.stop();
			// a non-singleton main (I8TMain(server, true)) must not drop the singleton
			if( instance === this ) { instance = nil };

			nodes = Dictionary.new;
			if( mode=="play" ) {
				"I N S T R U M E N T killed.".warn;
			};
		}
	}

	// validations:

	validateFolderName{|synthName|
		^synthLoader.validateFolderName(synthName);
	}

	validateSynthName{|synthName|
		^synthLoader.validateSynthName(synthName);
	}

	validateSynthDef{|synthDef|
		^synthLoader.validateSynthDef(synthDef);
	}

	getSynthDefByName {|synthName|
		^synthLoader.getSynthDefByName(synthName);
	}

	getFolderByName {|folderName|
		^synthLoader.getFolderByName(folderName);
	}


	validateFx{|fx|

        ^(
            fx.isKindOf(SynthDef)
            || fx.isKindOf(Collection)
            || fx.isKindOf(SynthDefVariant)
            || fx.isKindOf(Symbol)
            || fx.isKindOf(String)
            // || fx.isNil
            || (fx===false)
        )

	}


	volume_ {|volume|

		mixer.master.collect({|channel|
			channel.outSynth.set(\amp,volume);
			["set",channel.outSynth,volume].postln;
		});

	}



	validateGroupItems {|group_|
		var allValid = true;
		group_.collect({|childItem|
			if( (
					( childItem.isKindOf(SynthDef) )
					||
					( childItem.isKindOf(SynthDefVariant) )
					||
					(synthLoader.validateSynthName(childItem))
					||
					(synthLoader.validateFolderName(childItem))
					||
					( childItem.isKindOf(I8TNode) )
					||
					( childItem.isKindOf(I8TFolder) )
				) == false) {

				if( mode=="play" ) {
					("Not a valid Group item: "++childItem.asString).warn;
				};


				allValid = false;
			};
		});

		^allValid
	}



	createGroup {|key_, group_|

		var newGroup;

		if( group_.isKindOf(InstrumentGroup), {

			newGroup = group_;

			newGroup.name = key_;

			newGroup.prSetMain(this);


		}, {

			newGroup = InstrumentGroup.new;

			newGroup.name = key_;

			newGroup.prSetMain(this);

			group_.collect({

			  arg childItem,childItemKey;

			  var node;

			  if( childItem.isKindOf(InstrumentGroup), {

				if( groups.includes(childItem) ) {
				  newGroup.put( childItem.name, childItem );
				};

			  }, {

				  // if new key:
				  node = this.createGroupChildNode( newGroup, childItem, childItemKey );


				  newGroup.put( childItemKey, node );

			  });

			});

		});


		^newGroup

	}


	createGroupChildNode {|group,childItem,childItemKey|

		var newKey;
		var node;

		newKey = (group.name++'_'++childItemKey).asString.toLower.asSymbol;


		// a group can't be a member here: taking it as the node would rename it
		// and register it under the member key
		if( childItem.isKindOf(InstrumentGroup) ) {
			this.prWarn("INSTRUMENT: group member % is a group; nested groups are not supported here (skipped)".format(childItemKey.cs));
			^nil
		};

		if( childItem.isKindOf(I8TNode) ) {
			
		  node = childItem;
		};

		if( (
			childItem.isKindOf(SynthDef)
			||
			childItem.isKindOf(SynthDefVariant)
		) ) {
			
			node = this.prNewPlayer(childItem);


		};

		// a folder name is handled by the folder branch below
		if( synthLoader.validateSynthName(childItem) and: { synthLoader.validateFolderName(childItem).not } ) {


			var synthdef = this.prResolveSynthDef(childItem);
			node = this.prGroupMemberFor(newKey, synthdef);


		};

		if( synthLoader.validateFolderName(childItem) ) {


			var synthdef = synthLoader.getFolderByName(childItem).getMainSynthDef;
			if( synthdef.isNil ) {
				this.prWarn("INSTRUMENT: folder '%' has no synth of its own".format(childItem));
			};
			node = this.prGroupMemberFor(newKey, synthdef);


		};

		if( node.isNil ) {
			this.prWarn("INSTRUMENT: group member % (%) not created".format(childItemKey.cs, childItem.cs.keep(60)));
			^nil
		};

		node.name = newKey;

		["node",node].postln;

		this.setupNode( node, newKey );
		this.prEndBuild(node);


		^node

	}

	// the node for a group member: an existing node under newKey is reused
	// (and switched to synthdef, so a member re-added with another synth
	// doesn't keep the old one), else a new SynthPlayer; nil if neither
	prGroupMemberFor {|newKey, synthdef|
		var node = nodes[newKey];
		if( node.notNil, {
			if( synthdef.notNil and: { node.isKindOf(I8TSynthPlayer) } ) { node.synthdef = synthdef };
			^node
		});
		^synthdef !? { this.prNewPlayer(synthdef) }
	}

	// an existing member `key` of `group` switches to the synth that childItem
	// names (synth / folder name, SynthDef, SynthPlayer, folder); used by
	// re-evaluating the group and by i.g.<member> = ... (R12)
	prSwitchGroupMember {|group, key, childItem|

		var synthdef, member;

		// only a SynthPlayer node has a synthdef (a group member does not)
		if( childItem.isKindOf(I8TSynthPlayer) ) {
			synthdef = childItem.synthdef;
		};
		if( (
			childItem.isKindOf(SynthDef)
			||
			childItem.isKindOf(SynthDefVariant)
		) ) {
			synthdef = childItem;
		};

		if( (
			childItem.isKindOf(I8TFolder)
		) ) {
			synthdef = childItem.getMainSynthDef;
		};

		if( synthLoader.validateSynthName(childItem) and: { synthLoader.validateFolderName(childItem).not } ) {
			synthdef = this.prResolveSynthDef(childItem);
		};

		if( synthLoader.validateFolderName(childItem) ) {
			synthdef = synthLoader.getFolderByName(childItem).getMainSynthDef;
		};

		// dictionary.at, not group.at: for an array group the keys
		// are integers and InstrumentGroup.at(Integer) returns the group
		// itself (pattern-key selection), so .synthdef = went to nil
		member = group.dictionary.at(key);

		// back in the group after a re-evaluation removed it
		group.unmarkRemoved(key);

		if( synthdef.isNil or: { member.isKindOf(I8TSynthPlayer).not }, {
			this.prWarn("INSTRUMENT: group member % (%) left as it was: no synth to switch to".format(key.cs, childItem.cs.keep(60)));
		}, {
			member.synthdef = synthdef;

			// Only restart if not already playing - avoids
			// bar-boundary quantization delay on hot-swap
			if( member.playing != true ) {
				member.play;
			};
		});

	}

	updateGroup {|key_, group_|

		var currentGroup = groups[key_];
		var newKeys;

		// disable any synths not included in new groups
		group_.collect({|childItem,childItemKey|
			// if key already exists in group:
			if( currentGroup.keys.includes(childItemKey) == true,
			{

				this.prSwitchGroupMember(currentGroup, childItemKey, childItem);

			},
			{
				// if new key:
				var node = this.createGroupChildNode( currentGroup, childItem, childItemKey );

				currentGroup.put( childItemKey, node );


			});
		});


		// stop discarded instruments (an Array has no .keys: use its indices)
		// and mark them removed, so a later group play doesn't bring them back
		newKeys = if( group_.isKindOf(Dictionary), { group_.keys }, { (0..group_.size - 1) });
		currentGroup.collect({|childItem,childItemKey|
			if(  newKeys.includes(childItemKey) == false ) {
				currentGroup.stop(childItemKey);
				currentGroup.markRemoved(childItemKey);
			};
		});


		^currentGroup;

	}


}


// R7: what i.nope / i.g.zz return when there is no such instrument / member.
// Absorbs every call and returns itself, so i.nope.seq("1").x(2),
// i.nope.amp = 0.5 and i.nope.fm.seq("1 2") do nothing instead of throwing.
// It holds no reference to any instrument, forwards nothing, registers
// nothing. It is not nil: isNil / notNil / ? / ?? are inlined by the sclang
// compiler (no method dispatch), so i.nope.isNil is false - test whether a
// name exists with i[\k].isNil (Event.at is unchanged).
I8TMissing {
	classvar <lastWarning, <warnCount = 0; // warnCount: warnings posted, for tests
	var <name;

	*new {|name| ^super.newCopyArgs(name) }

	// post one warning naming `name` (with the closest of `candidates`, if any
	// is close), call onWarn with the message, return a new stand-in
	*lookup {|name, candidates, prefix, onWarn|
		var near = this.closest(name, candidates);
		lastWarning = "% '%'%: ignored".format(prefix, name,
			near !? { " (did you mean '%'?)".format(near) } ? "");
		onWarn.value(lastWarning);
		warnCount = warnCount + 1;
		lastWarning.warn;
		^this.new(name)
	}

	// the candidate nearest to name by edit distance (case-insensitive),
	// nil unless it is within a third of the name's length (at least 1)
	*closest {|name, candidates|
		var s = name.asString.toLower, best, bestD = inf;
		candidates.do {|c|
			var d = s.editDistance(c.asString.toLower);
			if( d < bestD ) { best = c; bestD = d };
		};
		^if( best.notNil and: { bestD <= max(1, s.size div: 3) } ) { best }
	}

	doesNotUnderstand { ^this }
	// Object defines these; they do nothing here either
	play {} stop {} pause {} reset {} clear {} free {} release {}
	at {} put {} do {} collect {} value {} set {}

	printOn {|stream| stream << "I8TMissing(" << name.cs << ")" }
	storeOn {|stream| this.printOn(stream) }
}
