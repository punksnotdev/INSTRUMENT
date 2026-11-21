// w1b-mixer item 2: the Cmd-. rebuild (R10 pt3, I8TMixer:rebuild) re-created a
// channel's fx in dictionary order, its eq flat and its fx without the parameters
// given inline ("lpf(freq:300)"). It must re-create what the server had before:
// fx in the order they were added, the eq values set by hand, the inline params.
// Driven through Server:freeAll on the fake server; judged from the OSC it logged.
TestI8TMixerFixRebuildState : I8TMixerTestCase {
	var kids, parent;

	// the LAST value given for key: /s_new applies controls in order, so the last wins
	lastArgOf {|m, key|
		var v;
		m.drop(5).clump(2).do {|p| if( (p[0] == key) or: { p[0] == key.asString } ) { v = p[1] } };
		^v
	}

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

	sNewOf {|id| ^I8TMixerTestTrapAddr.sNews.detect {|m| m[2] == id } }

	cmdPeriod {
		I8TMixerTestTrapAddr.resetLog;
		I8TMixerTestEnv.fake.freeAll;
		0.5.wait;
	}

	fxNode {|ch, key| ^ch.fx[key] !? {|fx| fx.synth.nodeID } }

	// live, each new fx goes right before outSynth, so the chain runs in the order
	// the fx were added; re-adding one moves it to the end
	test_cmdPeriod_keepsFxOrder {
		var k = this.putNode(\rsord, \kick).channel, names, expect, order, pos;
		names = [\lpf, \delay1, \reverb, \chorus, \distortion, \resonz, \ringMod];
		k.setFxChain(names);
		k.addFx(\lpf);
		names = names.drop(1) ++ [\lpf];
		expect = names.collect {|n| this.fxNode(k, n) };
		this.assert(expect.every(_.notNil), "every fx is in the chain (%)".format(expect));

		this.cmdPeriod;
		order = this.replay;
		pos = expect.collect {|id| order.indexOf(id) };
		this.assert(pos.every(_.notNil) and: { pos == pos.copy.sort },
			"fx re-created in the order they were added: % (positions %)".format(names, pos));
		this.assert(pos.notEmpty and: { pos.every {|p| p.notNil and: { p < order.indexOf(k.outSynth.nodeID) } } },
			"all fx before outSynth");
		k.setFxChain(nil);
	}

	test_cmdPeriod_keepsEqSetByHand {
		var k = this.putNode(\rseq, \kick).channel, eqID, m;
		k.set(\low, 0.8);
		k.set(\high, 0.25);
		eqID = k.instVarAt(\eq).nodeID;

		this.cmdPeriod;
		m = this.sNewOf(eqID);
		this.assert(m.notNil, "eq re-created");
		this.assertFloatEquals(this.lastArgOf(m, \low) ? -1, 0.8, "eq low kept");
		this.assertFloatEquals(this.lastArgOf(m, \high) ? -1, 0.25, "eq high kept");
		this.assert(this.lastArgOf(m, \middle).isNil or: { this.lastArgOf(m, \middle) == 0.5 }, "eq middle untouched");

		// a fresh eq (toggle off and on) is flat on the server: the rebuild must not bring old values back
		k.toggle(\eq, false);
		k.toggle(\eq, true);
		eqID = k.instVarAt(\eq).nodeID;
		this.cmdPeriod;
		m = this.sNewOf(eqID);
		this.assert(m.notNil and: { this.lastArgOf(m, \low).isNil }, "a re-created eq comes back flat");
	}

	test_cmdPeriod_keepsInlineFxParams {
		var k = this.putNode(\rsinl, \kick).channel, id, m;
		k.setFxChain("lpf(freq:300, q:0.4)");
		id = this.fxNode(k, \lpf);
		this.cmdPeriod;
		m = this.sNewOf(id);
		this.assert(m.notNil, "inline fx re-created");
		this.assertFloatEquals(this.lastArgOf(m, \freq) ? -1, 300, "inline freq kept");
		this.assertFloatEquals(this.lastArgOf(m, \q) ? -1, 0.4, "inline q kept");

		// a later .set wins over the inline value, as on the live server
		k.fx[\lpf].set(\freq, 500);
		this.cmdPeriod;
		m = this.sNewOf(id);
		this.assertFloatEquals(this.lastArgOf(m, \freq) ? -1, 500, "a later set wins");

		// re-adding the fx without params gives a new synth without the old inline values
		k.setFxChain(nil);
		k.setFxChain(\lpf);
		id = this.fxNode(k, \lpf);
		this.cmdPeriod;
		m = this.sNewOf(id);
		this.assert(m.notNil and: { this.lastArgOf(m, \q).isNil }, "old inline q not brought back (%)".format(m));
		k.setFxChain(nil);
	}
}
