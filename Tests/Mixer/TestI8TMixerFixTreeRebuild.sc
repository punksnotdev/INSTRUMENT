// R10 pt3: after Cmd-. the server frees every node and runs ServerTree, but nothing
// re-created INSTRUMENT's groups or mixer synths, so every later note went into a
// group that no longer existed. The mixer now rebuilds them under their existing
// node IDs. Driven through Server:freeAll (the server side of Cmd-.: /g_freeAll 0,
// then initTree -> ServerTree.run) on the fake server; judged from the OSC it logged.
TestI8TMixerFixTreeRebuild : I8TMixerTestCase {
	var kids, parent;

	argOf {|m, key| var k = m.indexOf(key) ?? { m.indexOf(key.asString) }; ^k !? { m[k + 1] } }

	isSNew {|m| ^I8TMixerTestTrapAddr.isCmd(m, 9, "/s_new") }
	creations { ^I8TMixerTestTrapAddr.messages.select {|m|
		this.isSNew(m) or: { I8TMixerTestTrapAddr.isCmd(m, 21, "/g_new") } or: { I8TMixerTestTrapAddr.isCmd(m, 63, "/p_new") } } }

	createdIDs {
		var ids = List.new;
		this.creations.do {|m| if(this.isSNew(m)) { ids.add(m[2]) } { m.drop(1).clump(3).do {|t| ids.add(t[0]) } } };
		^ids
	}

	// replays the creations into a node tree (root 0); returns depth-first execution order
	replay {
		var out = List.new, walk, place;
		kids = IdentityDictionary.new; parent = IdentityDictionary.new;
		// the default group (1), which initTree re-creates before ServerTree runs
		kids[0] = List[1]; kids[1] = List.new; parent[1] = 0;
		place = {|id, action, target|
			kids[id] = kids[id] ?? { List.new };
			switch(action,
				0, { kids[target] !? {|l| l.addFirst(id); parent[id] = target } },
				1, { kids[target] !? {|l| l.add(id); parent[id] = target } },
				2, { parent[target] !? {|p| var l = kids[p]; l.insert(l.indexOf(target), id); parent[id] = p } },
				3, { parent[target] !? {|p| var l = kids[p]; l.insert(l.indexOf(target) + 1, id); parent[id] = p } }
			);
		};
		this.creations.do {|m|
			if(this.isSNew(m)) { place.(m[2], m[3], m[4]) } {
				m.drop(1).clump(3).do {|t| place.(t[0], t[1], t[2]) };
			};
		};
		walk = {|id| (kids[id] ? []).do {|k| out.add(k); walk.(k) } };
		walk.(0);
		^out
	}

	inside {|id, groupID| var p = parent[id]; while { p.notNil and: { p != groupID } } { p = parent[p] }; ^p == groupID }

	sNewOf {|id| ^I8TMixerTestTrapAddr.sNews.detect {|m| m[2] == id } }

	test_cmdPeriod_rebuildsMixerTree {
		var mx = main.mixer, k, rev, dead, deadIDs, order, ids, expect, pos, listener, ko;
		k = this.putNode(\trk, \kick).channel;
		main.mixer.fx.perform(\trrev_, \reverb); rev = main.mixer.fx.at(\trrev);
		main.mixer.fx.perform(\trdead_, \delay1); dead = main.mixer.fx.at(\trdead);
		deadIDs = [dead.getchannelGroup.nodeID, dead.inSynth.nodeID, dead.outSynth.nodeID];
		main.mixer.fx.perform(\trdead_, nil);
		k.setFxChain(\delay1);
		main.nodes[\trk].send(rev);
		k.setAmp(0.7);

		I8TMixerTestTrapAddr.resetLog;
		I8TMixerTestEnv.fake.freeAll;
		0.5.wait;

		order = this.replay;
		ids = this.createdIDs;
		this.assert(ids.includes(main.parGroup.nodeID), "parGroup re-created");
		this.assertEquals(parent[main.parGroup.nodeID], 1, "parGroup inside the default group");
		expect = [mx.mixNodeGroup, mx.groupsNodeGroup, mx.fxNodeGroup, mx.masterGroup].collect(_.nodeID);
		pos = expect.collect {|id| order.indexOf(id) };
		this.assert(pos.every(_.notNil) and: { pos == pos.copy.sort }, "mixer groups re-created in order mix, groups, fx, master (%)".format(pos));

		// a channel that had free() called is not rebuilt (TestI8TMixerFixFree leaves one)
		mx.liveChannels.reject(_.isFreed).do {|ch|
			var cg = ch.getchannelGroup.nodeID, n = ch.name;
			[cg, ch.inSynth.nodeID, ch.inputsSynth.nodeID, ch.outSynth.nodeID].do {|id|
				this.assertEquals(ids.occurrencesOf(id), 1, "% node % re-created once".format(n, id));
			};
			this.assert(this.inside(ch.outSynth.nodeID, cg) and: { this.inside(ch.inSynth.nodeID, cg) }, "% synths inside its group".format(n));
			this.assert(order.indexOf(ch.inputsSynth.nodeID) < order.indexOf(ch.inSynth.nodeID)
				and: { order.indexOf(ch.inSynth.nodeID) < order.indexOf(ch.outSynth.nodeID) }, "% inputsSynth, inSynth, outSynth in order".format(n));
			this.assertEquals(this.argOf(this.sNewOf(ch.outSynth.nodeID), \outBus), ch.currentOutIndex, "% outSynth outBus kept".format(n));
		};
		this.assert(this.inside(k.getchannelGroup.nodeID, mx.mixNodeGroup.nodeID), "instrument channel inside the mix group");
		this.assert(this.inside(rev.getchannelGroup.nodeID, mx.fxNodeGroup.nodeID), "fx channel inside the fx group");
		mx.master.do {|m| this.assert(this.inside(m.getchannelGroup.nodeID, mx.masterGroup.nodeID), "master inside the master group") };
		this.assertEquals(this.argOf(this.sNewOf(k.outSynth.nodeID), \amp), 0.7, "channel amp kept");
		this.assertEquals(mx.master.collect {|m| this.argOf(this.sNewOf(m.outSynth.nodeID), \pan) }, [-1, 1], "master pans kept");

		// the channel's own fx: before outSynth, inside the channel
		ko = k.fx.values.select(_.isKindOf(I8TSynth)).collect {|fx| fx.synth.nodeID };
		this.assert(ko.notEmpty and: { ko.every {|id| this.inside(id, k.getchannelGroup.nodeID) and: { order.indexOf(id) < order.indexOf(k.outSynth.nodeID) } } },
			"channel fx re-created before its outSynth (%)".format(ko));

		// the send: listener after the source's outSynth, writing the target's inputsBus
		listener = I8TMixerTestTrapAddr.sNews.detect {|m| this.argOf(m, \outBus) == rev.inputsBus.index and: { this.argOf(m, \inBus) == k.bus.index } };
		this.assert(listener.notNil and: { listener[3] == 3 } and: { listener[4] == k.outSynth.nodeID }, "send listener re-created after the source's outSynth");

		this.assert(deadIDs.every {|id| ids.includes(id).not }, "a removed fx channel is not re-created");
		mx.liveChannels.select(_.isFreed).do {|ch| this.assert(ids.includes(ch.outSynth.nodeID).not, "freed channel % not re-created".format(ch.name)) };

		main.mixer.fx.perform(\trrev_, nil);
		k.setFxChain(nil);
	}

	// reviewer follow-up 2: a send whose source channel was later killed or freed was
	// re-sent on every Cmd-., targeting the source's dead outSynth (never re-created).
	// The rebuild must drop it, and the target must forget that listener.
	sendFromDeadSource {|nodeKey, fxKey, endSource|
		var a = this.putNode(nodeKey, \kick).channel, rev, key, deadIDs, deadBus, hit, ids;
		main.mixer.fx.perform((fxKey ++ "_").asSymbol, \reverb); rev = main.mixer.fx.at(fxKey);
		main.nodes[nodeKey].send(rev);
		key = a.name;
		this.assert(rev.instVarAt(\listenerSources)[key].notNil, "% send registered on the fx".format(nodeKey));
		deadIDs = [a.getchannelGroup.nodeID, a.inSynth.nodeID, a.inputsSynth.nodeID, a.outSynth.nodeID];
		deadBus = a.bus.index;
		endSource.(a);

		I8TMixerTestTrapAddr.resetLog;
		I8TMixerTestEnv.fake.freeAll;
		0.5.wait;

		ids = this.createdIDs;
		hit = I8TMixerTestTrapAddr.sNews.select {|m| deadIDs.includes(m[4]) or: { deadIDs.includes(m[2]) } };
		this.assert(hit.isEmpty, "% rebuild: no node targets the dead source (%)".format(nodeKey, hit.collect(_.cs)));
		hit = I8TMixerTestTrapAddr.sNews.select {|m| this.argOf(m, \outBus) == rev.inputsBus.index and: { this.argOf(m, \inBus) == deadBus } };
		this.assert(hit.isEmpty, "% rebuild: no listener reads the dead source's bus".format(nodeKey));
		this.assert(rev.instVarAt(\listenerSources)[key].isNil and: { rev.instVarAt(\sourceListeners)[key].isNil },
			"% listener entry dropped from the fx".format(nodeKey));
		this.assert(ids.includes(rev.outSynth.nodeID), "% fx channel itself still rebuilt".format(nodeKey));

		main.mixer.fx.perform((fxKey ++ "_").asSymbol, nil);
	}

	test_cmdPeriod_dropsSendFromKilledSource {
		this.sendFromDeadSource(\trska, \trskrev, {|ch| ch.kill });
	}

	test_cmdPeriod_dropsSendFromFreedSource {
		this.sendFromDeadSource(\trsfa, \trsfrev, {|ch| ch.free });
	}

	// a stand-alone mixer must not register: only main's mixer rebuilds
	test_standaloneMixer_doesNotRebuild {
		var mx = I8TMixer.new(main), ids;
		mx.setupMaster;
		I8TMixerTestTrapAddr.resetLog;
		I8TMixerTestEnv.fake.freeAll;
		0.5.wait;
		ids = this.createdIDs;
		this.assert(ids.includes(mx.masterGroup.nodeID).not, "stand-alone mixer not rebuilt");
		this.assert(ids.includes(main.mixer.masterGroup.nodeID), "main's mixer still rebuilt");
		mx.master.do(_.kill);
		[mx.mixNodeGroup, mx.groupsNodeGroup, mx.fxNodeGroup, mx.masterGroup].do(_.free);
	}
}
