// R20: the Looper plays \loopRead and records with \loopWrite, but those defs live in
// Extensions/Looper/looper/ and nothing loaded them (I8TSynthLoader reads
// Sounds/SynthDefs): on a real server every rec / start failed with "SynthDef not
// found". Constructing a Looper now loads and sends them, once per process.
TestI8TMixerFixLooperDefs : I8TMixerTestCase {

	dRecvs { ^I8TMixerTestTrapAddr.messages.select {|m| I8TMixerTestTrapAddr.isCmd(m, 5, "/d_recv") } }

	// does the def bytes of a /d_recv contain name (a def file names its defs in ascii)
	sent {|name|
		var key = name.ascii;
		^this.dRecvs.any {|m|
			var a = m[1];
			a.isKindOf(ArrayedCollection) and: { a = a.as(Array); (0 .. (a.size - key.size)).any {|i| a.copyRange(i, i + key.size - 1) == key } }
		}
	}

	test_looper_loadsAndSendsItsDefs {
		Looper.defsLoaded = false;
		SynthDescLib.global.removeAt(\loopRead);
		SynthDescLib.global.removeAt(\loopWrite);
		I8TMixerTestTrapAddr.resetLog;
		this.newLooper(0);
		this.assert(SynthDescLib.global.at(\loopRead).notNil, "loopRead in SynthDescLib");
		this.assert(SynthDescLib.global.at(\loopWrite).notNil, "loopWrite in SynthDescLib");
		this.assert(this.sent("loopRead"), "loopRead sent to the server (/d_recv)");
		this.assert(this.sent("loopWrite"), "loopWrite sent to the server (/d_recv)");
		I8TMixerTestTrapAddr.resetLog;
		this.newLooper(1);
		this.assertEquals(this.dRecvs.size, 0, "a second Looper does not send them again");
	}
}
