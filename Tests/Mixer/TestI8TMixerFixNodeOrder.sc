// R17 (e): the mixer's master group was created at the tail of parGroup first, so
// the groups and fx groups, added at the tail after it, ran AFTER the master:
// whatever they write to the mixer bus is read by the master too late (silent).
// Judged by replaying the /g_new and /p_new a fresh mixer sends into a node tree.
TestI8TMixerFixNodeOrder : I8TMixerTestCase {

	// execution order (depth first) of the groups created under parent, from the log
	groupOrder {|parent|
		var kids = IdentityDictionary.new, out = List.new, walk;
		kids[parent] = List.new;
		I8TMixerTestTrapAddr.messages.do {|m|
			if(I8TMixerTestTrapAddr.isCmd(m, 21, "/g_new") or: { I8TMixerTestTrapAddr.isCmd(m, 63, "/p_new") }) {
				m.drop(1).clump(3).do {|t|
					var id = t[0], action = t[1], target = t[2], list;
					kids[id] = List.new;
					switch(action,
						0, { kids[target] !? {|l| l.addFirst(id) } },
						1, { kids[target] !? {|l| l.add(id) } },
						2, { kids.do {|l| var i = l.indexOf(target); if(i.notNil) { l.insert(i, id) } } },
						3, { kids.do {|l| var i = l.indexOf(target); if(i.notNil) { l.insert(i + 1, id) } } }
					);
				};
			};
		};
		walk = {|id| (kids[id] ? []).do {|k| out.add(k); walk.(k) } };
		walk.(parent);
		^out
	}

	test_masterRunsAfterGroupsAndFx {
		var mx, order, pos;
		I8TMixerTestTrapAddr.resetLog;
		mx = I8TMixer.new(main);
		mx.setupMaster;
		order = this.groupOrder(main.parGroup.nodeID);
		pos = [mx.mixNodeGroup, mx.groupsNodeGroup, mx.fxNodeGroup, mx.masterGroup].collect {|g| order.indexOf(g.nodeID) };
		this.assert(pos.every(_.notNil), "all four mixer groups created under parGroup (%)".format(pos));
		if(pos.every(_.notNil)) {
			this.assert(pos[0] < pos[1], "instrument channels run before group channels");
			this.assert(pos[1] < pos[2], "group channels run before fx channels");
			this.assert(pos[2] < pos[3], "fx channels run before the master");
			this.assert(pos[1] < pos[3], "group channels run before the master");
		};
		mx.master.do(_.kill);
		[mx.mixNodeGroup, mx.groupsNodeGroup, mx.fxNodeGroup, mx.masterGroup].do(_.free);
	}
}
