// Base class for the mixer / controller / looper regression tests.
// setUp builds (once) the fake-server I8TMain from I8TMixerTestEnv and clears the OSC log.
I8TMixerTestCase : UnitTest {
	var main, created;

	setUp {
		main = I8TMixerTestEnv.setup;
		I8TMixerTestTrapAddr.resetLog;
	}

	tearDown {
		(created ? []).do {|key|
			var node = main.nodes[key];
			if(node.notNil) {
				try { main.sequencer.unregisterInstrument(node) };
				main.nodes.removeAt(key);
			};
		};
		created = nil;
	}

	// main[key] = value, remembering the key so tearDown removes the node again
	putNode {|key, value|
		created = created.add(key);
		main.put(key, value);
		^main.nodes[key]
	}
}
