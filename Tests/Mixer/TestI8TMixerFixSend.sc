// M5: I8TChannel:addSource overwrote the previous listener without freeing it
// (+1 node per repeated i.a.send(ch)).
TestI8TMixerFixSend : I8TMixerTestCase {
	test_repeatedSend_freesOldListener {
		var a = this.putNode(\m5a, \kick), b = this.putNode(\m5b, \snare);
		var inputs, ids, freed;
		I8TMixerTestTrapAddr.resetLog;
		3.do { a.send(b.channel) };
		inputs = b.channel.inputsBus.index;
		ids = I8TMixerTestTrapAddr.sNews.select {|m|
			var k = m.indexOf(\outBus) ?? { m.indexOf("outBus") };
			m[1].asSymbol == \audioBus and: { k.notNil } and: { m[k + 1] == inputs }
		}.collect {|m| m[2] };
		freed = I8TMixerTestTrapAddr.freedIDs;
		this.assertEquals(ids.size, 3, "three listeners created");
		this.assert(ids.drop(-1).every {|id| freed.includes(id) }, "older listeners freed");
		this.assert(freed.includes(ids.last).not, "current listener kept");
	}
}
