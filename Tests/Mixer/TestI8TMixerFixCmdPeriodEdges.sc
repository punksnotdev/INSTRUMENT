// w1b-mixer item 4.
// (a) Double Cmd-.: both ServerTree runs land after both /g_freeAll, so the second rebuild
//     re-created every node the first had just made (duplicate node ID FAILUREs, ~49 on a
//     real server per the 11-20 gate). The rebuild now frees main's parGroup first, with
//     errors off for that one command.
// (b) A send whose source channel is killed or freed: the listener dies with the source's
//     group, but the target kept it until the next Cmd-. (and freed the dead node on removeSource).
// Judged from the OSC the fake server logged, replayed by a small node model.
TestI8TMixerFixCmdPeriodEdges : I8TMixerTestCase {

	// a test that turns the auto-ack off must not leak that into later tests, even if it throws
	tearDown {
		I8TMixerTestTrapAddr.ackSync = true;
		super.tearDown;
	}

	argIs {|m, cmdNum, name| ^I8TMixerTestTrapAddr.isCmd(m, cmdNum, name) }

	// replays the logged OSC into a node model: answers (dups: creations of a node that already
	// exists, live: id -> parent). /g_freeAll 0 empties the tree; /n_free removes a node and its subtree.
	simulate {
		var live = IdentityDictionary.new, dups = List.new, add, drop;
		add = {|id, action, target|
			if( live.includesKey(id) ) { dups.add(id) } {
				live[id] = if( [0, 1].includes(action) ) { target } { live[target] };
			};
		};
		drop = {|id|
			var gone = IdentitySet[id], grew = true;
			while { grew } {
				grew = false;
				live.keysValuesDo {|k, p| if( gone.includes(p) and: { gone.includes(k).not } ) { gone.add(k); grew = true } };
			};
			gone.do {|k| live.removeAt(k) };
		};
		I8TMixerTestTrapAddr.messages.do {|m|
			case
			{ this.argIs(m, 24, "/g_freeAll") and: { m[1] == 0 } } { live.clear }
			{ this.argIs(m, 11, "/n_free") } { m.drop(1).do {|id| drop.(id) } }
			{ this.argIs(m, 9, "/s_new") } { add.(m[2], m[3], m[4]) }
			{ this.argIs(m, 21, "/g_new") or: { this.argIs(m, 63, "/p_new") } } { m.drop(1).clump(3).do {|t| add.(t[0], t[1], t[2]) } };
		};
		^(dups: dups, live: live)
	}

	test_doubleCmdPeriod_noDuplicateNodes {
		var mx = main.mixer, r, want, missing, quiet;
		I8TMixerTestTrapAddr.resetLog;
		I8TMixerTestEnv.fake.freeAll;
		I8TMixerTestEnv.fake.freeAll;
		0.8.wait;
		r = this.simulate;
		// the default group is SC's own: each initTree sends /g_new 1 (Server:sendDefaultGroups), not the mixer
		r.dups = r.dups.reject {|id| id == I8TMixerTestEnv.fake.defaultGroup.nodeID };
		this.assert(r.dups.isEmpty, "double Cmd-.: no node created twice (% dups, e.g. %)".format(r.dups.size, r.dups.keep(5)));
		want = [main.parGroup, mx.masterGroup, mx.mixNodeGroup, mx.groupsNodeGroup, mx.fxNodeGroup].collect(_.nodeID)
			++ mx.master.collect {|ch| ch.outSynth.nodeID };
		missing = want.reject {|id| r.live.includesKey(id) };
		this.assert(missing.isEmpty, "the mixer tree is there after the double Cmd-. (missing %)".format(missing));
		// the parGroup free is silenced: /error -1 before it in the same bundle, errors back on after it
		quiet = I8TMixerTestTrapAddr.log.select {|e|
			e[2].any {|m| m.isArray and: { this.argIs(m, 11, "/n_free") } and: { m[1] == main.parGroup.nodeID } }
		}.every {|e|
			var i = e[2].detectIndex {|m| this.argIs(m, 11, "/n_free") };
			(i > 0) and: { e[2][i - 1] == ["/error", -1] } and: { e[2][i + 1] == ["/error", -2] }
		};
		this.assert(quiet, "the parGroup free is wrapped in /error -1 ... -2");
	}

	// review LOW4: item 5's in-flight skip means the test above sends one rebuild bundle, so it stays
	// green without the parGroup free. Here both ServerTree runs come after both /g_freeAll and the
	// first /sync is acked between them (as when the first /synced lands before the second run),
	// so both bundles go out: the second must free what the first made.
	test_doubleCmdPeriod_ackedBetween_secondBundleFreesFirst {
		var fake = I8TMixerTestEnv.fake, r, bundles, pid = main.parGroup.nodeID, i, b2;
		0.3.wait; // let an earlier rebuild's ack land
		I8TMixerTestTrapAddr.ackSync = false;
		I8TMixerTestTrapAddr.resetLog;
		fake.sendMsg("/g_freeAll", 0);
		fake.sendMsg("/g_freeAll", 0);
		ServerTree.run(fake);
		I8TMixerTestTrapAddr.syncIDs.do {|id| I8TMixerTestTrapAddr.ack(id, fake.addr) };
		ServerTree.run(fake);
		I8TMixerTestTrapAddr.syncIDs.do {|id| I8TMixerTestTrapAddr.ack(id, fake.addr) };
		I8TMixerTestTrapAddr.ackSync = true;
		bundles = I8TMixerTestTrapAddr.log.select {|e| e[2].any {|m| m.isArray and: { this.argIs(m, 52, "/sync") } } };
		this.assertEquals(bundles.size, 2, "both rebuild bundles sent");
		r = this.simulate;
		this.assert(r.dups.isEmpty, "second bundle: no node created twice (% dups, e.g. %)".format(r.dups.size, r.dups.keep(5)));
		b2 = bundles.last !? {|e| e[2] } ? [];
		i = b2.detectIndex {|m| m.isArray and: { this.argIs(m, 11, "/n_free") } and: { m[1] == pid } };
		this.assert(i.notNil and: { i > 0 } and: { b2[i - 1] == ["/error", -1] } and: { b2[i + 1] == ["/error", -2] },
			"the second bundle frees the parGroup inside /error -1 ... -2 (index %)".format(i));
	}

	listenerFromDeadSource {|nodeKey, fxKey, endSource|
		var a = this.putNode(nodeKey, \kick).channel, rev, key, lid;
		main.mixer.fx.perform((fxKey ++ "_").asSymbol, \reverb); rev = main.mixer.fx.at(fxKey);
		main.nodes[nodeKey].send(rev);
		key = a.name;
		lid = rev.instVarAt(\sourceListeners)[key] !? (_.nodeID);
		this.assert(lid.notNil, "% listener registered".format(nodeKey));
		endSource.(a);
		this.assert(rev.instVarAt(\sourceListeners)[key].isNil and: { rev.instVarAt(\listenerSources)[key].isNil },
			"% the target forgets the listener at once (no Cmd-. needed)".format(nodeKey));
		I8TMixerTestTrapAddr.resetLog;
		rev.removeSource(a);
		this.assert(I8TMixerTestTrapAddr.freedIDs.includes(lid).not, "% no /n_free of the dead listener".format(nodeKey));
		main.mixer.fx.perform((fxKey ++ "_").asSymbol, nil);
	}

	test_killedSource_targetForgetsListener {
		this.listenerFromDeadSource(\cpeka, \cpekrev, {|ch| ch.kill });
	}

	test_freedSource_targetForgetsListener {
		this.listenerFromDeadSource(\cpefa, \cpefrev, {|ch| ch.free });
	}
}
