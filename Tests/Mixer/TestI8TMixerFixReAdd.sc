// M3: re-adding a freed instrument name left its channel nil
// (i.free(i.a); i.a = \snare; i.a.fx = \reverb -> nil.rm).
TestI8TMixerFixReAdd : I8TMixerTestCase {
	test_reAddFreedName_hasChannel {
		var err;
		this.putNode(\m3a, \kick);
		main.free(main[\m3a]);
		this.putNode(\m3a, \snare);
		this.assert(main[\m3a].channel.isKindOf(I8TChannel), "re-added node has a channel");
		try { main[\m3a].fx = \reverb } {|e| err = e.errorString };
		this.assert(err.isNil, "fx on re-added node does not throw (%)".format(err));
	}
}
