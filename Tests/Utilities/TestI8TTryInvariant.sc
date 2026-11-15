// Invariant: no error catching in Classes/ or Extensions/ outside the
// allowlist. In sclang (issue #232) try's non-local return leaks stack
// slots: a caught error thrown with operands pending corrupts the callers
// and accumulates until sclang segfaults. Library code catches through
// I8TGuard (Classes/Utilities/I8TGuard.sc).
// Counted in code only (comments, strings, symbols and char literals are
// skipped): the words try and protect, .prTry, and assignments to
// exceptionHandler. tryPerform does not match.
// The allowlist is exact: a file listed must use the construct exactly that
// many times, so stale entries fail too. It is per tree: edit it when
// merging (e.g. fix-mixer adds Looper's protect around super.new).
TestI8TTryInvariant : UnitTest {

	// path (relative to the repo root), construct, exact count, why
	*allowlist {
		^[
			["Classes/Utilities/I8TGuard.sc", "exceptionHandler=", 1,
				"the guard routine's own handler"],
			["Extensions/Looper/I8TLooper.sc", "protect", 1,
				"protect around super.new: rethrows, never catches"],
			["Classes/Core/Sequencing/I8TSequencer.sc", "try", 3,
				"every()/when() bodies and looper actions: each try is a statement under keysValuesDo/do in the beat/bar routine; measured 20k failing calls with 8 operands pending without a crash or corrupted values. A guard here would make a stop from inside every() unstoppable"],
		]
	}

	*constructs { ^["try", "protect", "prTry", "exceptionHandler="] }

	root { ^this.class.filenameSymbol.asString.dirname.dirname.dirname }

	// code only: comments (nested /* */ too), "strings", 'symbols', \symbols
	// and $c char literals are replaced by spaces
	stripComments {|src|
		var out = String.new(src.size), i = 0, n = src.size, depth = 0, c, next, quote;
		var isIdent = {|ch| ch.notNil and: { ch.isAlphaNum or: { ch == $_ } } };
		while { i < n } {
			c = src[i];
			next = if( (i + 1) < n ) { src[i + 1] } { nil };
			case
			{ depth > 0 } {
				if( (c == $/) and: { next == $* } ) { depth = depth + 1; i = i + 1 } {
					if( (c == $*) and: { next == $/ } ) { depth = depth - 1; i = i + 1 }
				};
				out.add(if( c == $\n ) { $\n } { $ });
			}
			{ (c == $/) and: { next == $* } } { depth = 1; i = i + 1; out.add($ ) }
			{ (c == $/) and: { next == $/ } } {
				while { (i < n) and: { src[i] != $\n } } { i = i + 1 };
				if( i < n ) { out.add($\n) };
			}
			{ (c == $") or: { c == $' } } {
				quote = c;
				i = i + 1;
				while { (i < n) and: { src[i] != quote } } {
					if( src[i] == $\\ ) { i = i + 1 };
					i = i + 1;
				};
				out.add($ );
			}
			{ c == $$ } {
				// char literal: $c or $\c
				if( next == $\\ ) { i = i + 2 } { i = i + 1 };
				out.add($ );
			}
			{ (c == $\\) and: { isIdent.(next) } } {
				while { ((i + 1) < n) and: { isIdent.(src[i + 1]) } } { i = i + 1 };
				out.add($ );
			}
			{ out.add(c) };
			i = i + 1;
		};
		^out
	}

	count {|code, construct|
		var isIdent = {|ch| ch.notNil and: { ch.isAlphaNum or: { ch == $_ } } };
		var at = {|k| if( (k >= 0) and: { k < code.size } ) { code[k] } { nil } };
		var skipWs = {|k| while { [$ , $\t].includes(at.(k)) } { k = k + 1 }; k };
		var word = if( construct == "exceptionHandler=" ) { "exceptionHandler" } { construct };
		^(code.findAll(word) ? []).count {|k|
			var after = k + word.size, j;
			switch( construct,
				"prTry", { (at.(k - 1) == $.) and: { isIdent.(at.(after)).not } },
				"exceptionHandler=", {
					isIdent.(at.(k - 1)).not and: {
						j = skipWs.(after);
						((at.(j) == $=) and: { at.(j + 1) != $= })
						or: { (at.(after) == $_) and: { at.(skipWs.(after + 1)) == $( } }
					}
				},
				{ isIdent.(at.(k - 1)).not and: { isIdent.(at.(after)).not } }
			)
		}
	}

	test_noCatchingOutsideAllowlist {
		var root = this.root, files = List.new, offences = List.new, seen = Set.new;
		["Classes", "Extensions"].do {|dir|
			PathName(root +/+ dir).filesDo {|p| if( p.extension == "sc" ) { files.add(p.fullPath) } };
		};
		this.assert(files.size > 20, "found the class files (%)".format(files.size));
		files.do {|path|
			var rel = path.copyToEnd(root.size + 1), code = this.stripComments(File.readAllString(path));
			this.class.constructs.do {|construct|
				var n = this.count(code, construct), allowed;
				allowed = this.class.allowlist.detect {|e| (e[0] == rel) and: { e[1] == construct } };
				if( allowed.notNil ) { seen.add(allowed) };
				if( n != (allowed !? { allowed[2] } ? 0) ) {
					offences.add("% uses % % time(s)%".format(rel, construct, n,
						allowed !? { " (allowlist says %)".format(allowed[2]) } ? ""));
				};
			};
		};
		this.class.allowlist.do {|e| if( seen.includes(e).not ) { offences.add("allowlist entry for missing file " ++ e[0]) } };
		this.assert(offences.isEmpty, "error catching only via I8TGuard: %".format(offences));
	}

	// ---- self-tests of the scanner on fixtures
	countIn {|src, construct| ^this.count(this.stripComments(src), construct) }

	test_scanner_lineAndBlockComments {
		this.assertEquals(this.countIn("a // try here\nb", "try"), 0, "line comment");
		this.assertEquals(this.countIn("/* /* */ try */ x", "try"), 0, "nested block comment");
		this.assertEquals(this.countIn("/* a */ try { }", "try"), 1, "code after a block comment");
	}

	test_scanner_stringsSymbolsChars {
		this.assertEquals(this.countIn("x = \"http://x\"; try { 1 }", "try"), 1, "// inside a string is not a comment");
		this.assertEquals(this.countIn("\"try\"; 'try'; \\try; $t", "try"), 0, "string, symbol, \\symbol");
		this.assertEquals(this.countIn("a = $/; try { 1 }", "try"), 1, "$/ is not a comment start");
		this.assertEquals(this.countIn("a = $\"; try { 1 }", "try"), 1, "$\" does not open a string");
		this.assertEquals(this.countIn("\"a \\\" b // c\"; try { }", "try"), 1, "escaped quote inside a string");
	}

	test_scanner_constructs {
		this.assertEquals(this.countIn("b.tryPerform(\\x); c.try { 1 }", "try"), 1, "tryPerform does not match");
		this.assertEquals(this.countIn("{ 1 }.protect { 2 }", "protect"), 1, "protect");
		this.assertEquals(this.countIn("f.prTry; g.prTryX", "prTry"), 1, ".prTry");
		this.assertEquals(this.countIn("t.exceptionHandler = f; t.exceptionHandler_(g); x = t.exceptionHandler == f", "exceptionHandler="), 2, "exceptionHandler assignment");
	}
}
