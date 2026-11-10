// The global key/scale track behind `i.seq(\key, ...)` / `i.seq(\scale, ...)`.
// A Sequenceable with no sound: each step sets the global key (I8TScale.setGlobal), so every
// instrument that has no key of its own follows it from its next note.
//
//   i.seq(\key, "Dm:2 G C F");               // returns the conductor: .speed, .x, .rm, .stop work
//   i.seq(\key, ['D dorian', 'G mixolydian']); // arrays for names with p, f or x (pattern operators)
//   i.conductor.rm(\key); i.conductor.stop;
I8TConductor : Sequenceable {

	*new {|name_|
		var c = super.new;
		c.name = name_ ? \i8tConductor;
		^c;
	}

	trigger {|parameter, event|
		var v = event.isKindOf(Event).if({ event.val }, { event });
		if( v.isNil or: { v == \r } or: { v == "r" } ) { ^this };
		switch( parameter,
			\key, { I8TScale.setGlobal(v) },
			\scale, { I8TScale.setGlobal(v) },
			{ "I8TConductor: only \\key and \\scale can be sequenced globally (got %)".format(parameter).warn }
		);
	}
}
