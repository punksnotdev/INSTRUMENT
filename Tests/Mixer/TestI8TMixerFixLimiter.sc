// L13(a), R58: the master safety clipper's API and lifecycle (i.mixer.limiter), judged from
// the OSC the fake server logged. The audio itself: TestI8TMixerFixLimiterNRT.
TestI8TMixerFixLimiter : I8TMixerTestCase {
	var kids, parent;

	lim { ^main.mixer.limiter }

	tearDown {
		super.tearDown;
		I8TMixer.limiterDefault = true;
		main.mixer.limiter !? {|l| l.level_(-1); l.bypass_(false) };
	}

	argOf {|m, key| var v; m.drop(5).clump(2).do {|p| if( (p[0] == key) or: { p[0].asString == key.asString } ) { v = p[1] } }; ^v }

	// the /s_new a fresh mixer sends for its limiter, once its def is on the server (the fake
	// answers the /sync after the /d_recv 0.05 s later: wait for it before calling this)
	limiterSNew {|mx| ^I8TMixerTestTrapAddr.sNews.detect {|m| m[2] == mx.limiter.synth.nodeID } }

	// the value given for key in an /n_set
	setArg {|m, key| ^this.argOf([0, 0, 0] ++ m, key) }

	// n_set messages for node id
	nSetsOf {|id| ^I8TMixerTestTrapAddr.nSets.select {|m| m[1] == id } }

	isSNew {|m| ^I8TMixerTestTrapAddr.isCmd(m, 9, "/s_new") }
	creations { ^I8TMixerTestTrapAddr.messages.select {|m|
		this.isSNew(m) or: { I8TMixerTestTrapAddr.isCmd(m, 21, "/g_new") } or: { I8TMixerTestTrapAddr.isCmd(m, 63, "/p_new") } } }

	// replays the creations into a node tree (root 0); returns depth-first execution order
	replay {
		var out = List.new, walk, place;
		kids = IdentityDictionary.new; parent = IdentityDictionary.new;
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

	cmdPeriod {
		I8TMixerTestTrapAddr.resetLog;
		I8TMixerTestEnv.fake.freeAll;
		0.5.wait;
	}

	// a fresh mixer (as INSTRUMENT() makes one); its nodes are freed by the caller
	freshMixer { var mx = I8TMixer.new(main); mx.setupMaster; ^mx }
	dropMixer {|mx| mx.master.do(_.kill); [mx.mixNodeGroup, mx.groupsNodeGroup, mx.fxNodeGroup, mx.masterGroup].do(_.free) }

	test_defaultOn_atTheTailOfTheMaster {
		var mx, m;
		this.assertEquals(I8TMixer.limiterDefault, true, "I8TMixer.limiterDefault is true");
		this.assert(this.lim.isKindOf(I8TMasterLimiter), "i.mixer.limiter is the stage");
		this.assertEquals(this.lim.bypass, false, "on by default");
		this.assertEquals(this.lim.level, -1, "ceiling -1 dBFS");
		this.assertEquals(this.lim.kneeLevel, -3, "knee -3 dBFS");
		I8TMixerTestTrapAddr.resetLog;
		mx = this.freshMixer;
		this.assert(this.limiterSNew(mx).isNil, "no /s_new before the def is on the server");
		this.assert(I8TMixerTestTrapAddr.cmds(37, "/d_recv").notEmpty and: { I8TMixerTestTrapAddr.syncIDs.notEmpty }, "the def goes with /d_recv, then a /sync");
		0.2.wait;
		m = this.limiterSNew(mx);
		this.assert(m.notNil, "the /synced brings the node's /s_new");
		m !? {
			this.assertEquals(m[2], mx.limiter.synth.nodeID, "for the limiter's node");
			this.assertEquals([m[3], m[4]], [1, mx.masterGroup.nodeID], "added to the tail of masterGroup");
			this.assertEquals(this.argOf(m, \bypass), 0, "not bypassed");
			this.assertFloatEquals(this.argOf(m, \ceiling), -1.dbamp, "ceiling arg -1 dBFS");
			this.assertFloatEquals(this.argOf(m, \knee), -3.dbamp, "knee arg -3 dBFS");
			this.assertEquals(this.argOf(m, \out), mx.outbus.index, "writes the bus the master channels write");
		};
		this.dropMixer(mx);
	}

	// the master channels are added at the head of masterGroup: the limiter stays last, after
	// their eq / compressor / locut (HPF); the master fx channel runs before masterGroup
	test_limiterRunsAfterTheMasterChannels {
		var mx = main.mixer, order, lid, last;
		this.cmdPeriod;
		order = this.replay;
		lid = mx.limiter.synth.nodeID;
		this.assert(this.inside(lid, mx.masterGroup.nodeID), "limiter inside masterGroup");
		mx.master.do {|ch| this.assert(order.indexOf(ch.outSynth.nodeID) < order.indexOf(lid), "after master channel %'s outSynth".format(ch.name)) };
		this.assert(order.indexOf(mx.masterFx.outSynth.nodeID) < order.indexOf(lid), "after the master fx channel");
		last = order.select {|id| this.inside(id, mx.masterGroup.nodeID) }.last;
		this.assertEquals(last, lid, "the last node of masterGroup");
	}

	test_limiterDefaultFalse_startsBypassed {
		var mx, m;
		I8TMixer.limiterDefault = false;
		I8TMixerTestTrapAddr.resetLog;
		mx = this.freshMixer;
		I8TMixer.limiterDefault = true;
		0.2.wait;
		m = this.limiterSNew(mx);
		this.assertEquals(mx.limiter.bypass, true, "limiterDefault false: the stage starts bypassed");
		this.assertEquals(m !? { this.argOf(m, \bypass) }, 1, "and its node is created with bypass 1");
		this.dropMixer(mx);
	}

	test_latencyIsZero {
		this.assertEquals(this.lim.latency, 0, "latency 0 (no look-ahead, no delay)");
		this.lim.bypass_(true);
		this.assertEquals(this.lim.latency, 0, "latency 0 bypassed too");
	}

	test_bypass_setTwiceIsSetOnce {
		var id = this.lim.synth.nodeID, sets;
		I8TMixerTestTrapAddr.resetLog;
		this.lim.bypass_(true);
		this.lim.bypass_(true);
		sets = this.nSetsOf(id);
		this.assertEquals(sets.size, 1, "bypass_(true) twice: one /n_set");
		this.assertEquals(sets.first !? { this.setArg(sets.first, \bypass) }, 1, "n_set bypass 1");
		this.assertEquals(this.lim.bypass, true, "bypassed");
		this.lim.bypass_(false);
		this.assertEquals(this.nSetsOf(id).last !? { this.setArg(this.nSetsOf(id).last, \bypass) }, 0, "bypass_(false): n_set bypass 0");
		I8TMixerTestTrapAddr.resetLog;
		[nil, 1, \yes, "true"].do {|v| this.lim.bypass_(v) };
		this.assertEquals(this.lim.bypass, false, "a non-Boolean bypass is refused");
		this.assertEquals(this.nSetsOf(id).size, 0, "and sends nothing");
	}

	test_level_validatedAndSetTwiceIsSetOnce {
		var id = this.lim.synth.nodeID, sets;
		I8TMixerTestTrapAddr.resetLog;
		this.lim.level_(-6);
		this.lim.level_(-6);
		sets = this.nSetsOf(id);
		this.assertEquals(sets.size, 1, "level_(-6) twice: one /n_set");
		sets.first !? {|m|
			this.assertFloatEquals(this.setArg(m, \ceiling), -6.dbamp, "ceiling -6 dBFS");
			this.assertFloatEquals(this.setArg(m, \knee), -8.dbamp, "knee 2 dB under it");
		};
		this.assertEquals(this.lim.level, -6, "level -6");
		I8TMixerTestTrapAddr.resetLog;
		[3, 0.5, -30, nil, "x", \loud, inf, -inf, 0/0, [1]].do {|v| this.lim.level_(v) };
		this.assertEquals(this.lim.level, -6, "out-of-range / non-number levels are refused");
		this.assertEquals(this.nSetsOf(id).size, 0, "and send nothing");
		this.lim.level_(0);
		this.assertEquals(this.lim.level, 0, "0 dBFS accepted");
		this.lim.level_(-24);
		this.assertEquals(this.lim.level, -24, "-24 dBFS accepted");
	}

	// R10: Cmd-. (Server:freeAll -> ServerTree) re-creates the limiter, same node, same state
	test_survivesCmdPeriod {
		var id = this.lim.synth.nodeID, mine;
		this.lim.level_(-4);
		this.lim.bypass_(true);
		2.do {|pass|
			this.cmdPeriod;
			mine = I8TMixerTestTrapAddr.sNews.select {|m| m[2] == id };
			this.assertEquals(mine.size, 1, "Cmd-. #%: the limiter node is re-created once".format(pass + 1));
			mine.first !? {|m|
				this.assertEquals([m[3], m[4]], [1, main.mixer.masterGroup.nodeID], "Cmd-. #%: at the tail of masterGroup".format(pass + 1));
				this.assertFloatEquals(this.argOf(m, \ceiling), -4.dbamp, "Cmd-. #%: ceiling kept".format(pass + 1));
				this.assertEquals(this.argOf(m, \bypass), 1, "Cmd-. #%: bypass kept".format(pass + 1));
			};
		};
		this.assertEquals([this.lim.level, this.lim.bypass, this.lim.synth.nodeID], [-4, true, id], "client state unchanged");
		this.lim.bypass_(false);
		this.cmdPeriod;
		mine = I8TMixerTestTrapAddr.sNews.detect {|m| m[2] == id };
		this.assertEquals(mine !? { this.argOf(mine, \bypass) }, 0, "a change after Cmd-. is what the next rebuild re-creates");
	}

	// the rebuild itself (I8TMixer:rebuild), called directly: the limiter is part of its bundle
	test_rebuildBundleHasTheLimiter {
		var mx = main.mixer, id = this.lim.synth.nodeID, b;
		I8TMixerTestTrapAddr.resetLog;
		mx.rebuild;
		b = (I8TMixerTestTrapAddr.log ? []).detect {|e| e[2].any {|m| m.isArray and: { this.isSNew(m) } and: { m[2] == id } } };
		this.assert(b.notNil, "the rebuild bundle re-creates the limiter");
		b !? {
			this.assert(b[2].indexOf(b[2].detect {|m| m.isArray and: { this.isSNew(m) } and: { m[2] == id } })
				> b[2].indexOf(b[2].detect {|m| m.isArray and: { I8TMixerTestTrapAddr.isCmd(m, 21, "/g_new") or: { I8TMixerTestTrapAddr.isCmd(m, 63, "/p_new") } } and: { m.drop(1).clump(3).any {|t| t[0] == mx.masterGroup.nodeID } } }),
				"after masterGroup's /g_new in the same bundle");
		};
		0.5.wait; // let the /synced come back
	}
}
