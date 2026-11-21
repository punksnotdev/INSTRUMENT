// R17 (b)+(c): I8TChannel never assigned the outbus it was built with, so every
// outSynth was created with outBus nil and the master strip was bypassed. Now
// instrument, group and fx channels write to the mixer bus, and only the master
// channels (which read the mixer bus) write to the hardware out.
// Judged from the /s_new the fake server received.
TestI8TMixerFixOutbus : I8TMixerTestCase {

	sNewOf {|id| ^I8TMixerTestTrapAddr.sNews.detect {|m| m[2] == id } }

	argOf {|m, key| var k = m.indexOf(key) ?? { m.indexOf(key.asString) }; ^k !? { m[k + 1] } }

	outOnServer {|ch| ^this.sNewOf(ch.outSynth.nodeID) !? {|m| this.argOf(m, \outBus) } }

	checkFeedsMixer {|label, ch|
		var mb = main.mixer.bus.index;
		this.assertEquals(this.outOnServer(ch), mb, "% outSynth writes the mixer bus".format(label));
		this.assertEquals(ch.outbus, main.mixer.bus, "% outbus is the mixer bus".format(label));
		this.assertEquals(ch.currentOutIndex, mb, "% currentOutIndex is the mixer bus".format(label));
	}

	test_instrumentChannel_feedsMixerBus {
		this.checkFeedsMixer("instrument channel", this.putNode(\obk, \kick).channel);
	}

	test_fxChannel_feedsMixerBus {
		var rev;
		main.mixer.fx.perform(\obrev_, \reverb);
		rev = main.mixer.fx.at(\obrev);
		this.checkFeedsMixer("fx channel", rev);
		main.mixer.fx.perform(\obrev_, nil);
	}

	test_groupChannel_feedsMixerBus_membersFeedGroup {
		var g, gch, member;
		main.perform(\obgrp_, (obga: \kick, obgb: \snare));
		g = main.groups[\obgrp];
		gch = main.mixer.at(\obgrp) !? {|cg| cg['group'] };
		this.assert(gch.isKindOf(I8TChannel), "group main channel exists");
		if(gch.isKindOf(I8TChannel)) {
			this.checkFeedsMixer("group channel", gch);
			// member channels sit next to 'group' in the mixer's channel group
			member = main.mixer.at(\obgrp).keys.reject {|k| k == 'group' }.collect {|k| main.mixer.at(\obgrp)[k] };
			this.assert(member.size == 2, "both group members have a channel (%)".format(member.size));
			member.do {|ch|
				this.assertEquals(ch.currentOutIndex, gch.inbus.index, "group member % writes the group channel's inbus".format(ch.name));
			};
		};
		g !? {
			g.collect {|child| child.kill; main.nodes.removeAt(child.name) };
			main.groups.removeAt(\obgrp);
		};
	}

	// (c) the master is in the path: it reads the mixer bus and alone writes the hardware out
	test_master_readsMixerBus_writesHardwareOut {
		var hw = main.server.outputBus.index;
		main.mixer.master.do {|m, i|
			this.assertEquals(m.inbus.index, main.mixer.bus.index, "master % reads the mixer bus".format(i));
			this.assertEquals(m.currentOutIndex, hw, "master % writes the hardware out".format(i));
		};
		// a fresh instrument channel: its path is outSynth -> mixer bus -> master -> hardware
		// outBus nil reached the server as bus 0 (the audit's measured routing)
		this.assert((this.outOnServer(this.putNode(\obk2, \kick).channel) ? 0) != hw,
			"an instrument channel does not write the hardware out directly");
	}
}
