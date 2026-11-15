// M7: removeAt inside collect skipped entries (unmapping 4 mappings left 2).
TestI8TMixerFixUnmap : UnitTest {
	test_unmapAll_removesEveryMapping {
		var cm = ControllerManager(nil), ctl = (name: \m7knob, protocol: \midi, type: \cc);
		4.do {|i| cm.map(ctl, I8TMixerTestTarget.new, (\p ++ i).asSymbol) };
		this.assertEquals(cm.controlTargetMap[\m7knob].size, 4, "four mappings");
		cm.unmap(ctl, nil);
		this.assertEquals(cm.controlTargetMap[\m7knob].size, 0, "unmap(ctl, nil) removes all");
	}

	test_map_removesEveryDuplicate {
		var cm = ControllerManager(nil), ctl = (name: \m7dup, protocol: \midi, type: \cc);
		var t = I8TMixerTestTarget.new;
		cm.map(ctl, t, \cutoff);
		3.do { cm.controlTargetMap[\m7dup].add((target: t, parameter: \cutoff)) };
		cm.map(ctl, t, \cutoff);
		this.assertEquals(cm.controlTargetMap[\m7dup].size, 1, "re-map leaves one mapping");
	}

	test_unmapOne_keepsOthers {
		var cm = ControllerManager(nil), ctl = (name: \m7one, protocol: \midi, type: \cc);
		var t = I8TMixerTestTarget.new;
		4.do {|i| cm.map(ctl, t, (\p ++ i).asSymbol) };
		cm.unmap(ctl, t, \p1);
		this.assertEquals(cm.controlTargetMap[\m7one].collect(_.parameter).asArray, [\p0, \p2, \p3], "only p1 removed");
	}
}
