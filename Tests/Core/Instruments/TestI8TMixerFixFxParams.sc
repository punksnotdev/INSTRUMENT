// K1 (audit "Known issues"): fx.room = 0.9 hit I8TSynth's debug doesNotUnderstand stub (posted, sent
// nothing), and SynthPlayer.fxSet wrote to an fxSynth that is never created (silent no-op).
// Named TestI8TMixerFix* so Tests/Mixer/runMixerTests.scd picks it up (it selects by that prefix) and
// runAllHeadless does not list it as NOT RUN. Fake server only: I8TMixerTestEnv's trapped NetAddr.
TestI8TMixerFixFxParams : I8TMixerTestCase {

	// a SynthPlayer with \reverb (controls wet room damp amp) on its channel
	prPlayerWithReverb {|key|
		var p = this.putNode(key, \snare), fx;
		p.channel.setFxChain(\reverb);
		fx = p.channel.fxChain.values.detect(_.isKindOf(I8TSynth));
		^[p, fx]
	}

	// /n_set messages to nodeID that carry param, as [param, value] pairs
	prSetsOf {|nodeID, param|
		^I8TMixerTestTrapAddr.nSets.select {|m| m[1] == nodeID }
			.collect {|m| m.drop(2).clump(2) }.flatten(1)
			.select {|kv| kv[0].asSymbol == param }
	}

	test_fxSetter_sendsNSetToFxNode {
		var pf = this.prPlayerWithReverb(\k1a), p = pf[0], fx = pf[1], sets, err;
		this.assert(fx.notNil, "reverb fx set up");
		I8TMixerTestTrapAddr.resetLog;
		try { fx.room = 0.9 } {|e| err = e.errorString };
		this.assert(err.isNil, "fx.room = 0.9 does not throw (%)".format(err));
		sets = this.prSetsOf(fx.synth.nodeID, \room);
		this.assertEquals(sets.size, 1, "one /n_set room to the fx node (%)".format(I8TMixerTestTrapAddr.nSets));
		this.assert(sets.any {|kv| kv[1] == 0.9 }, "value 0.9 (%)".format(sets));
		this.assert(fx.userParams[\room] == 0.9, "recorded like .set, so it survives re-creation");
		// the typed form from the README: i.x.fx.reverb.room = 0.5
		I8TMixerTestTrapAddr.resetLog;
		p.fx.reverb.room = 0.5;
		sets = this.prSetsOf(fx.synth.nodeID, \room);
		this.assert(sets.any {|kv| kv[1] == 0.5 }, "i.x.fx.reverb.room = 0.5 reaches the fx node (%)".format(sets));
	}

	test_fxGetter_readsControl {
		var fx = this.prPlayerWithReverb(\k1b)[1];
		this.assertEquals(fx.room, 0.75, "default from the SynthDef");
		fx.room = 0.25;
		this.assertEquals(fx.room, 0.25, "value set by the user");
	}

	test_fxUnknownControl_warnsOnceSendsNothing {
		var fx = this.prPlayerWithReverb(\k1c)[1], err, typo = ("rooom" ++ 1000000.rand).asSymbol;
		I8TMixerTestTrapAddr.resetLog;
		try { 2.do { fx.perform((typo ++ "_").asSymbol, 1) } } {|e| err = e.errorString };
		this.assert(err.isNil, "an unknown control does not throw (%)".format(err));
		this.assertEquals(I8TMixerTestTrapAddr.nSets.size, 0, "nothing sent");
		this.assertEquals((I8TSynth.warned ? []).count {|m| m.contains(typo.asString) }, 1, "one warning for two typos");
		// close to a real control: the warning names it
		fx.perform(\rom_, 1);
		this.assert((I8TSynth.warned ? []).any {|m| m.contains("'rom'") and: { m.contains("did you mean 'room'") } },
			"suggests room for rom (%)".format(I8TSynth.warned));
	}

	test_playerFxSet_setsFxControl {
		var pf = this.prPlayerWithReverb(\k1d), p = pf[0], fx = pf[1], sets, err;
		I8TMixerTestTrapAddr.resetLog;
		try { p.fxSet(\room, 0.3) } {|e| err = e.errorString };
		this.assert(err.isNil, "fxSet does not throw (%)".format(err));
		sets = this.prSetsOf(fx.synth.nodeID, \room);
		this.assert(sets.any {|kv| kv[1] == 0.3 }, "fxSet(\\room, 0.3) reaches the fx node (%)".format(I8TMixerTestTrapAddr.nSets));
	}

	test_playerFxSet_unknownWarnsNoThrow {
		var pf = this.prPlayerWithReverb(\k1e), p = pf[0], err;
		I8TMixerTestTrapAddr.resetLog;
		try { p.fxSet(\nopeParam, 1) } {|e| err = e.errorString };
		this.assert(err.isNil, "unknown name does not throw (%)".format(err));
		this.assertEquals(I8TMixerTestTrapAddr.nSets.size, 0, "nothing sent");
	}

	// a sequenced step: only keys that name an FX control are sent (not val, dur, ...)
	test_playerFxSetStep_sendsOnlyFxControls {
		var pf = this.prPlayerWithReverb(\k1f), p = pf[0], fx = pf[1], keys, err;
		I8TMixerTestTrapAddr.resetLog;
		try { p.trigger(\fxSet, (room: 0.2, val: 1, dur: 1, tok: 3)) } {|e| err = e.errorString };
		this.assert(err.isNil, "step does not throw (%)".format(err));
		keys = I8TMixerTestTrapAddr.nSets.select {|m| m[1] == fx.synth.nodeID }
			.collect {|m| m.drop(2).clump(2).collect {|kv| kv[0].asSymbol } }.flatten;
		this.assert(keys.includes(\room), "room sent (%)".format(keys));
		this.assert(keys.includesAny([\val, \dur, \tok]).not, "event keys not sent (%)".format(keys));
	}
}
