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

	// Looper(bus) built against this test's main. Looper *new takes its main from
	// I8TNode.graph (the first main created in the process), which in a shared
	// process may belong to another suite: point it at ours just for the call.
	newLooper {|bus|
		var saved = I8TNode.graph, lp;
		I8TNode.graph = main;
		protect { lp = Looper(bus) } { I8TNode.graph = saved };
		^lp
	}

	// main[key] = value, remembering the key so tearDown removes the node again
	putNode {|key, value|
		created = created.add(key);
		main.put(key, value);
		^main.nodes[key]
	}
}
