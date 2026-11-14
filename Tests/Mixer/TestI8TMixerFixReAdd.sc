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

	// R3: a channel killed by hand must not be handed back on re-add.
	test_reAddAfterKill_buildsNewChannel {
		var old, err;
		this.putNode(\r3d, \kick);
		old = main[\r3d].channel;
		old.kill;
		main.free(main[\r3d]);
		try { this.putNode(\r3d, \snare) } {|e| err = e.errorString };
		this.assert(err.isNil, "re-add after kill does not throw (%)".format(err));
		this.assert(main[\r3d].channel.isKindOf(I8TChannel) and: { main[\r3d].channel !== old },
			"re-added node gets a new channel");
		this.assert(main[\r3d].channel.getchannelGroup.notNil, "new channel has a group");
	}
}
