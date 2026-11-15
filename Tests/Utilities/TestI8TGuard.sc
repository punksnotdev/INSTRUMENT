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

	// Z3: a Condition wait in the body must not reschedule the calling routine
	test_Z3_conditionWaitInBody_doesNotRescheduleCaller {
		var clock = TempoClock(40), cond = Condition.new, log = List.new, r;
		Routine({
			log.add(thisThread.beats);
			r = I8TGuard.run({ cond.wait; 1 });
			10.wait;
			log.add(thisThread.beats);
			10.wait;
			log.add(thisThread.beats);
		}).play(clock);
		clock.sched(1.5, { cond.test = true; cond.signal; nil });
		(25 / 40 + 0.2).wait;
		clock.stop;
		this.assert(r.notNil and: { r[1].notNil } and: { r[1].errorString.contains("yielded") }, "body wait reported");
		this.assertEquals(log.asArray, [0.0, 10.0, 20.0], "caller keeps its own schedule");
	}

	// Z3 with s.sync on the fake server (no /synced reply ever comes)
	test_Z3_syncInBody_doesNotRescheduleCaller {
		var clock = TempoClock(40), log = List.new, r;
		I8THeadless.server; // fake server, never booted, no OSC leaves the process
		Routine({
			log.add(thisThread.beats);
			r = I8TGuard.run({ I8THeadless.server.sync; 1 });
			10.wait;
			log.add(thisThread.beats);
		}).play(clock);
		(15 / 40 + 0.2).wait;
		clock.stop;
		this.assert(r.notNil and: { r[1].notNil } and: { r[1].errorString.contains("yielded") }, "s.sync in the body reported as yielded (%)".format(r !? { r[1] }));
		this.assertEquals(log.asArray, [0.0, 10.0], "caller keeps its own schedule");
	}

	test_yieldedErrorClass_onlyForYields {
		var clock = TempoClock(40), r;
		this.assert(I8TGuard.run({ 3.yield; 1 })[1].isKindOf(I8TGuardYielded), "yield -> I8TGuardYielded");
		this.assert(I8TGuard.run({ 0.01.wait; 1 })[1].isKindOf(I8TGuardYielded), "wait -> I8TGuardYielded");
		Routine({ r = I8TGuard.run({ Condition.new.wait; 1 }) }).play(clock);
		0.1.wait;
		clock.stop;
		this.assert(r.notNil and: { r[1].isKindOf(I8TGuardYielded) }, "Condition.wait -> I8TGuardYielded");
		this.assert(I8TGuard.run({ nil.foo })[1].isKindOf(I8TGuardYielded).not, "a thrown error is not");
		this.assert(I8TGuard.run({ Error("x").throw })[1].isKindOf(I8TGuardYielded).not, "a thrown Error is not");
		this.assert(I8TGuard.run({ \sym.throw })[1].isKindOf(I8TGuardYielded).not, "a wrapped non-Exception is not");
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
