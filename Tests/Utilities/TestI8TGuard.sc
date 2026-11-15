// Pure-language tests for I8TGuard (no server).
TestI8TGuard : UnitTest {

	test_success_returnsResultAndNoError {
		var r = I8TGuard.run({ 40 + 2 });
		this.assertEquals(r[0], 42, "result");
		this.assert(r[1].isNil, "no error");
	}

	test_error_withPendingOperands_leavesCallerIntact {
		var s;
		// operand position: the bug that try has (issue #232)
		s = "% %".format(1, I8TGuard.run({ [1, nil.foo] })[1].class.name);
		this.assertEquals(s, "1 DoesNotUnderstandError", "caller frame intact");
	}

	test_Y1a_thrownNonException_isWrapped {
		var r = I8TGuard.run({ \notAnError.throw; 1 });
		this.assert(r[1].isKindOf(Exception), "error is an Exception (%)".format(r[1].class));
		this.assert(r[1].errorString.contains("notAnError"), "names what was thrown (%)".format(r[1].errorString));
		this.assert(r[0].isNil, "no result");
	}

	test_Y1b_bodyThatYields_isReported {
		var r = I8TGuard.run({ 3.yield; 1 });
		this.assert(r[1].isKindOf(Exception), "yield reported as an error (%)".format(r[1]));
		this.assert(r[1].errorString.contains("yielded"), "says it yielded (%)".format(r[1].errorString));
		r = I8TGuard.run({ 0.01.wait; 1 });
		this.assert(r[1].notNil and: { r[1].errorString.contains("yielded") }, "wait reported too");
	}
}

// Z2: I8THeadless.removeStaleDirs only removes exact, real, dead-pid run dirs
TestI8THeadlessSweep : UnitTest {
	test_Z2_sweepRemovesOnlyDeadRunDirs {
		var base = Platform.defaultTempDir +/+ ("i8t-sweep-test-" ++ thisProcess.pid), q = {|p| p.shellQuote };
		var keep = ["i8t-headless-synthdefs-12abc", "i8t-headless-synthdefs-notes-777777",
			"i8t-headless-synthdefs-888888", "i8t-headless-synthdefs-666666",
			"i8t-headless-synthdefs-1", "i8t-headless-synthdefs-" ++ thisProcess.pid];
		("rm -rf -- %; mkdir -p %/canary".format(q.(base), q.(base)).systemCmd);
		("touch %/canary/keep.txt".format(q.(base))).systemCmd;
		["i8t-headless-synthdefs-12abc", "i8t-headless-synthdefs-notes-777777", "i8t-headless-synthdefs-1",
			"i8t-headless-synthdefs-" ++ thisProcess.pid, "i8t-headless-synthdefs-999999"].do {|n|
			("mkdir -p %/%".format(q.(base), n)).systemCmd;
		};
		("touch %/i8t-headless-synthdefs-888888".format(q.(base))).systemCmd;          // a regular file
		("ln -s %/canary %/i8t-headless-synthdefs-666666".format(q.(base), q.(base))).systemCmd; // a symlink (pid not alive)
		I8THeadless.removeStaleDirs(base);
		this.assert(File.exists(base +/+ "i8t-headless-synthdefs-999999").not, "dead-pid run dir removed");
		keep.do {|n|
			this.assert(("test -e %/% -o -L %/%".format(q.(base), n, q.(base), n)).systemCmd == 0, "% kept".format(n));
		};
		this.assert(File.exists(base +/+ "canary/keep.txt"), "symlink target untouched");
		("rm -rf -- %".format(q.(base))).systemCmd;
	}
}
