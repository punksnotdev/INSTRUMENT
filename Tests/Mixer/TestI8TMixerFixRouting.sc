// Review B1/B2 of the kill fix: whatever sequence of connect / disconnect / kill
// runs, no live channel may keep writing into a bus that was freed (and so may be
// handed to another channel) unless it explicitly connected to that channel.
TestI8TMixerFixRouting : I8TMixerTestCase {
	var conns;

	fx {|key, def| main.mixer.fx.perform((key ++ "_").asSymbol, def); ^main.mixer.fx.at(key) }

	// last outBus the trap saw sent to this channel's outSynth (nil if none since setUp)
	serverOut {|ch|
		var m = I8TMixerTestTrapAddr.nSets.select {|m| m[1] == ch.outSynth.nodeID and: { m.includes(\outBus) } }.last;
		^m !? { m[m.indexOf(\outBus) + 1] }
	}

	// outBus the channel's outSynth was created with (nil if created before setUp)
	createdOut {|ch|
		var m = I8TMixerTestTrapAddr.sNews.detect {|m| m[2] == ch.outSynth.nodeID };
		^m !? { var k = m.indexOf(\outBus); k !? { m[k + 1] } }
	}

	// where a channel writes when nothing connected it: the mixer bus it was built
	// with (R17 b), and again after a disconnect / re-point (routeToDefault, R17 g)
	isDefaultOut {|out| ^out == main.mixer.bus.index }

	// connect / disconnect through here so the test knows which writes are explicit
	conn {|src, target| conns = conns ?? { IdentityDictionary.new }; conns[src] = target; src.connect(target) }
	disc {|src| conns !? { conns.removeAt(src) }; src.disconnect }

	// Judged from the OSC the trap saw (all connects happen after setUp's log reset):
	// every channel's effective outBus is its default (isDefaultOut) or the inbus of the live channel it last
	// explicitly connected to.
	checkRouting {|label, chans|
		chans.do {|ch|
			var out = this.serverOut(ch) ?? { this.createdOut(ch) }, target = (conns ? ()).at(ch);
			if(ch.getchannelGroup.notNil) {
				this.assert(this.isDefaultOut(out) or: {
					target.notNil and: { target.getchannelGroup.notNil } and: { target.inbus.index == out }
				}, "% %: writes to a non-default bus % only through an explicit connect".format(label, ch.name, out));
				if(ch.respondsTo(\currentOutIndex)) {
					this.assertEquals(ch.currentOutIndex, out, "% %: currentOutIndex matches the server".format(label, ch.name));
				};
			};
		};
	}

	test_connectDisconnectKill {
		var a = this.putNode(\b1a, \kick).channel, ra = this.fx(\b1ra, \reverb), d;
		this.conn(a, ra);
		this.disc(a);
		this.assertEquals(this.serverOut(a), main.mixer.bus.index, "disconnect sends outSynth to the mixer bus");
		this.fx(\b1ra, nil);
		d = this.fx(\b1d, \delay1);
		this.checkRouting("connect/disconnect/kill", [a, d]);
		this.fx(\b1d, nil);
	}

	test_connectTwiceKillBoth {
		var b = this.putNode(\b2b, \snare).channel, pa = this.fx(\b2pa, \reverb), pb = this.fx(\b2pb, \delay1), d;
		this.conn(b, pa);
		this.conn(b, pb);
		this.fx(\b2pb, nil);
		this.checkRouting("after kill B", [b, pa]);
		this.fx(\b2pa, nil);
		d = this.fx(\b2d, \delay1);
		this.checkRouting("after kill A + new fx", [b, d]);
		this.fx(\b2d, nil);
	}

	test_chainKillBothEnds {
		var s = this.putNode(\b3s, \kick).channel, fa = this.fx(\b3a, \reverb), fb = this.fx(\b3b, \delay1), d;
		this.conn(s, fa);
		this.conn(fa, fb);
		this.fx(\b3b, nil);
		this.checkRouting("after kill B", [s, fa]);
		this.assertEquals(this.serverOut(fa), main.mixer.bus.index, "A re-pointed to the mixer bus when B died");
		this.assertEquals(this.serverOut(s), fa.inbus.index, "explicit s -> A kept");
		this.fx(\b3a, nil);
		d = this.fx(\b3d, \delay1);
		this.checkRouting("after kill A + new fx", [s, d]);
		this.fx(\b3d, nil);
	}

	test_sourceOfDoubleKilledTarget {
		var s = this.putNode(\b4s, \kick).channel, k = this.fx(\b4k, \reverb), d;
		this.conn(s, k);
		k.kill;
		k.kill;
		this.fx(\b4k, nil);
		d = this.fx(\b4d, \delay1);
		this.checkRouting("after double kill + new fx", [s, d]);
		this.assertEquals(this.serverOut(s), main.mixer.bus.index, "source re-pointed to the mixer bus");
		this.fx(\b4d, nil);
	}

	test_reconnectAfterRepoint {
		var s = this.putNode(\b5s, \kick).channel, k = this.fx(\b5k, \reverb), k2 = this.fx(\b5k2, \delay1), err;
		this.conn(s, k);
		this.fx(\b5k, nil);
		try { this.conn(s, k2); this.disc(s); this.conn(s, k2) } {|e| err = e.errorString };
		this.assert(err.isNil, "connect/disconnect after a re-point (%)".format(err));
		this.assertEquals(this.serverOut(s), k2.inbus.index, "connected to k2");
		this.checkRouting("reconnect", [s, k2]);
		this.fx(\b5k2, nil);
		this.checkRouting("after kill k2", [s]);
	}

	// review N2: a stereo writer starting one bus below a freed range still overlaps it
	test_oddOffsetWriter_isReleased {
		var k = this.putNode(\n2k, \kick).channel, rc = this.fx(\n2rc, \reverb);
		// one below the lowest bus rc frees (its inputsBus, inbus and bus are contiguous)
		k.setOutbus([rc.inputsBus, rc.inbus, rc.bus].collect(_.index).minItem - 1);
		this.fx(\n2rc, nil);
		this.assertEquals(this.serverOut(k), main.mixer.bus.index, "writer overlapping a freed bus re-pointed to the mixer bus");
	}
}
