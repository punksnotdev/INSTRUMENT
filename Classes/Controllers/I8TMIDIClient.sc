// L13(c): the OS side of a MIDI rescan, behind one seam so headless tests can
// fake it (no MIDI hardware there). Only MIDIManager:rescan and its watcher call it.
I8TMIDIClient {
	// refresh MIDIClient.sources (no-op before MIDIClient.init)
	*list {
		if( MIDIClient.initialized ) { MIDIClient.list };
	}

	// ASSUMED: MIDIIn.connectAll inits MIDIClient if it never was; otherwise it
	// disconnects every source, re-lists and connects them all again. No dispose
	// + init: on Linux each init opens fresh client ports.
	*reconnect {
		MIDIIn.connectAll(false);
	}
}
