// Invariant: no try / protect in Classes/ or Extensions/ outside the
// allowlist. In sclang (issue #232) a caught error thrown with operands
// pending corrupts the caller's stack and leaks until sclang segfaults;
// library code catches through I8TGuard (Classes/Utilities/I8TGuard.sc).
// Comments are ignored; tryPerform is not matched.
TestI8TTryInvariant : UnitTest {

	// path (relative to the repo root), word, how many uses are allowed, why
	*allowlist {
		^[
			["Extensions/Looper/I8TLooper.sc", "protect", 1,
				"protect around super.new: rethrows, never catches"],
			// TEMPORARY: removed by the synth lane (904c26b, \"drop try from
			// Proxy.hasControl and controlSize\"); delete this entry once merged
			["Classes/Core/Instruments/I8TProxy.sc", "try", 2,
				"hasControl / controlSize on branches without 904c26b"],
		]
	}

	root { ^this.class.filenameSymbol.asString.dirname.dirname.dirname }

	// source without // and /* */ comments (string literals are not parsed)
	stripComments {|src|
		var out = String.new(src.size), i = 0, n = src.size, inBlock = false;
		while { i < n } {
			if( inBlock, {
				if( (src[i] == $*) and: { (i + 1) < n } and: { src[i + 1] == $/ } ) { inBlock = false; i = i + 1 };
			}, {
				if( (src[i] == $/) and: { (i + 1) < n } and: { src[i + 1] == $/ }, {
					while { (i < n) and: { src[i] != $\n } } { i = i + 1 };
					if( i < n ) { out.add($\n) };
				}, {
					if( (src[i] == $/) and: { (i + 1) < n } and: { src[i + 1] == $* }, {
						inBlock = true; i = i + 1;
					}, {
						out.add(src[i]);
					});
				});
			});
			i = i + 1;
		};
		^out
	}

	countWord {|src, word|
		^src.findRegexp("(^|[^A-Za-z0-9_])" ++ word ++ "([^A-Za-z0-9_]|$)").size div: 3
	}

	test_noTryOrProtectOutsideAllowlist {
		var root = this.root, files = List.new, offences = List.new;
		["Classes", "Extensions"].do {|dir|
			PathName(root +/+ dir).filesDo {|p| if( p.extension == "sc" ) { files.add(p.fullPath) } };
		};
		this.assert(files.size > 20, "found the class files (%)".format(files.size));
		files.do {|path|
			var rel = path.copyToEnd(root.size + 1), src = this.stripComments(File.readAllString(path));
			["try", "protect"].do {|word|
				var n = this.countWord(src, word), allowed;
				allowed = this.class.allowlist.detect {|e| (e[0] == rel) and: { e[1] == word } };
				if( n > (allowed !? { allowed[2] } ? 0) ) {
					offences.add("% uses % % time(s)%".format(rel, word, n,
						allowed !? { " (allowed %)".format(allowed[2]) } ? ""));
				};
			};
		};
		this.assert(offences.isEmpty, "try/protect only via I8TGuard: %".format(offences));
	}

	test_stripComments_andWordMatch {
		var src = this.stripComments("a // try here\n/* protect */ b.tryPerform(\\x); c.try { 1 }\n");
		this.assertEquals(this.countWord(src, "try"), 1, "only the code try counts");
		this.assertEquals(this.countWord(src, "protect"), 0, "commented protect ignored");
	}
}
