// chores (e), round 2026-11-28 (redone 12-05): I8TSynthInstrument:init gives every new synth /
// folder player a Group of its own, in parGroup. Its channel's setInput then moves it to the
// channel's group, and nothing kept the first one, so each new player left one empty group on
// the server, and so did each swap that builds a player (R15 Proxy <-> synth, R11 instrument
// <-> group). Measured 12-05 on main 4404e1f with the fake server: +5 live groups over 5
// proxy -> synth -> proxy swaps, +5 over 5 synth -> proxy -> synth, +10 over 5
// instrument -> group -> instrument, +1 per new instrument; 0 over synth -> synth (the same
// player). I8TMain:prAddChannel frees that group once the channel has taken over.
// Judged from the OSC the fake server logged (the group model of TestI8TMixerFixProxyChannel).
TestI8TMixerFixSwapGroup : TestI8TMixerFixProxyChannel {

	// the logged /n_free messages that name node id
	freesOf {|id| ^I8TMixerTestTrapAddr.cmds(11, "/n_free").select {|m| m.drop(1).includes(id) } }

	// live groups made since the log was reset whose parent is parGroup (where a player's own goes)
	liveInParGroup {
		var par = main.parGroup.nodeID;
		^this.liveGroupParents.select {|parent| parent == par }.size
	}

	test_e_aNewInstrumentLeavesOnlyItsChannelGroup {
		var p, live;
		I8TMixerTestTrapAddr.resetLog;
		p = this.putNode(\swgN, \kick);
		live = this.liveGroupParents;
		this.assert(p.group === p.channel.getchannelGroup, "(setup) it plays in its channel's group");
		this.assertEquals(live.size, 1, "one live group made: its channel's (got %)".format(live));
		this.assertEquals(this.liveInParGroup, 0, "no group of its own left in parGroup");
	}

	test_e_proxySynthProxySwapsLeaveNoGroup {
		var p = this.makeProxy, growth;
		p.play;
		this.putNode(\swgA, p);
		main.nodes[\swgA].channel;
		growth = this.groupGrowth({ main.put(\swgA, \kick); 0.1.wait; main.put(\swgA, p) });
		this.assertEquals(growth, 0, "proxy -> synth -> proxy: no group left per swap (synth -> synth leaves 0)");
	}

	test_e_synthProxySynthSwapsLeaveNoGroup {
		var p = this.makeProxy, growth;
		this.putNode(\swgB, \kick);
		growth = this.groupGrowth({ main.put(\swgB, p); 0.1.wait; main.put(\swgB, \kick) });
		this.assertEquals(growth, 0, "synth -> proxy -> synth: no group left per swap");
	}

	// R11: an instrument replaced by a group, and the group by an instrument again
	test_e_r11SwapsLeaveNoGroup {
		var growth;
		this.putNode(\swgD, \kick);
		growth = this.groupGrowth({ main.put(\swgD, (a: \snare)); 0.1.wait; main.put(\swgD, \kick) });
		this.assertEquals(growth, 0, "instrument -> group -> instrument: no group left per swap");
	}

	// R15 / ruling 4b: the old player's group is the channel's, which the Proxy keeps and plays
	// through: it must not be freed with the player
	test_e_synthToProxyKeepsTheChannelGroup {
		var old = this.putNode(\swgC, \kick), ch = old.channel, gid = ch.getchannelGroup.nodeID;
		I8TMixerTestTrapAddr.resetLog;
		main.put(\swgC, this.makeProxy);
		0.3.wait;
		this.assert(main.nodes[\swgC].channelIfAny === ch, "(setup) the proxy keeps the channel");
		this.assertEquals(this.freesOf(gid).size, 0, "the channel's group is not freed");
	}

	// untouched == main: synth -> synth keeps the player (prSynthPlayerFor) and its group
	test_e_untouchedSynthToSynthKeepsItsGroup {
		var old = this.putNode(\swgE, \kick), gid = old.group.nodeID, growth;
		I8TMixerTestTrapAddr.resetLog;
		growth = this.groupGrowth({ main.put(\swgE, \snare); 0.1.wait; main.put(\swgE, \kick) });
		this.assert(main.nodes[\swgE] === old, "the same player");
		this.assertEquals(this.freesOf(gid).size, 0, "its group is not freed");
		this.assertEquals(I8TMixerTestTrapAddr.gNews.size, 0, "no group made");
		this.assertEquals(growth, 0, "no group left");
	}

	// a player already on a channel, put under another key, is not built by that put: it gets a
	// second channel, and the first channel's group stays
	test_e_aPlayerAlreadyOnAChannelKeepsThatGroup {
		var p = this.putNode(\swgK, \kick), ch = p.channel, gid = ch.getchannelGroup.nodeID;
		I8TMixerTestTrapAddr.resetLog;
		this.putNode(\swgK2, p);
		this.assert(p.group !== ch.getchannelGroup, "(setup) its new channel took it over");
		this.assertEquals(this.freesOf(gid).size, 0, "the first channel's group is not freed");
	}

	// guard: the group goes only once the channel has taken over. A player its channel can't
	// move keeps playing in its own group. Marked as built by this main (white box), so only
	// that guard stands between it and the free
	test_e_aPlayerItsChannelDoesNotTakeKeepsItsOwnGroup {
		var p = I8TSwapGroupStayingPlayer(I8THeadless.synthDef(main, \kick), nil, main), own = p.group;
		var built = main.slotAt(\prBuilt) ?? { IdentitySet.new };
		built.add(p); main.slotPut(\prBuilt, built);
		I8TMixerTestTrapAddr.resetLog;
		this.putNode(\swgS, p);
		this.assert(own.isKindOf(Group) and: { p.group === own }, "(setup) it still has its own group");
		this.assertEquals(own !? { this.freesOf(own.nodeID).size }, 0, "its own group is not freed");
	}

	// ------------------------------------------------------------ review MED on 2c26c1c
	// prAddChannel freed the own group of anything put, also of objects the user built that
	// already sounded there. Only a player this main built (prNewPlayer) loses its group now.

	// a stand-alone Looper already playing when put keeps its loopRead (in its own group), and
	// the loopRead follows the channel (I8TLooper:outbus_, 44e0e37), as on main
	test_e_aLooperPlayingBeforePutKeepsItsSound {
		var lp = this.newLooper(0), own = lp.group, play, out, toChannel;
		lp.recordBuffer(0); lp.durations[0] = 2; lp.performStart(0);
		play = lp.playSynths[0];
		I8TMixerTestTrapAddr.resetLog;
		this.putNode(\swgL, lp);
		0.4.wait;
		this.assert(play.isKindOf(Synth) and: { own.isKindOf(Group) }, "(setup) a loopRead playing in the Looper's own group");
		this.assertEquals(this.freesOf(play.nodeID).size, 0, "its loopRead is not freed");
		this.assertEquals(this.freesOf(own.nodeID).size, 0, "its own group (where the loopRead plays) is not freed");
		out = lp.playOut; out = out.tryPerform(\index) ? out;
		toChannel = I8TMixerTestTrapAddr.nSets.any {|m|
			m[1] == play.nodeID and: { m.drop(2).clump(2).any {|kv| kv[0].asString == "out" and: { kv[1] == out } } } };
		this.assert(out != 0 and: { out == lp.channel.inbus.index } and: { toChannel }, "the loopRead now plays into the channel (out %, channel in %)".format(out, lp.channel.inbus.index));
		lp.performStop(0);
	}

	// a player the user built and played before putting it keeps its note and its group
	test_e_aPlayerThatPlayedBeforePutKeepsItsNote {
		var p = I8TSynthPlayer(I8THeadless.synthDef(main, \kick), nil, main), own = p.group, s;
		p.createSynth([\out, 0]); s = p.synth;
		0.1.wait;
		I8TMixerTestTrapAddr.resetLog;
		this.putNode(\swgP, p);
		0.4.wait;
		this.assert(s.isKindOf(Synth) and: { own.isKindOf(Group) }, "(setup) its note plays in its own group");
		this.assertEquals(this.freesOf(s.nodeID).size, 0, "its note is not freed");
		this.assertEquals(this.freesOf(own.nodeID).size, 0, "its own group (where the note plays) is not freed");
	}

	// the build mark ends with the put: a member built for a key some other node holds (setupNode's
	// setContent branch, no prAddChannel) is not left marked, so putting that member again later
	// can't free a group that holds its sound by then
	test_e_theBuildMarkEndsWithThePut {
		var held = this.putNode(\swgm_a, \kick);
		this.putNode(\swgm, (a: I8THeadless.synthDef(main, \snare)));
		this.assert(main.nodes[\swgm_a] === held, "(setup) the member key was held by another node");
		this.assert((main.slotAt(\prBuilt) ? []).isEmpty, "no player left marked (%)".format(main.slotAt(\prBuilt)));
	}

	// a folder whose main item is not a synth (a sub-folder of the same name) makes no player
	// (I8TSynthPlayer answers nil): as on main the put sets nothing and throws nothing, and
	// nothing is marked
	test_e_aFolderWithoutASynthMarksNothing {
		var f = I8TFolder.new, sub = I8TFolder.new, err;
		this.putNode(\swgF0, \kick); // prBuilt exists, so prEndBuild(nil) runs too
		f.name = \swgF; sub.name = \swgF; f.put(\swgF, sub);
		try { this.putNode(\swgF, f) } {|e| err = e };
		this.assert(f.getMainSynthDef === sub, "(setup) the folder's main item is its sub-folder");
		this.assert(err.isNil, "the put throws nothing (%)".format(err !? { err.errorString }));
		this.assert(main.nodes[\swgF].isNil, "nothing set");
		this.assert((main.slotAt(\prBuilt) ? []).isEmpty, "nothing marked (%)".format(main.slotAt(\prBuilt)));
	}
}

// test helper: a synth player whose channel can't move it off its own group (setInput's
// group_ does nothing), as a player would be that no channel took over
I8TSwapGroupStayingPlayer : I8TSynthPlayer {
	group_ {|group_| }
}
