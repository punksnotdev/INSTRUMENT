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
