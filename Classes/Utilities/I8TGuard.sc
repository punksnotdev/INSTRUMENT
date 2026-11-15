// Run a function and catch its error without try's stack bug.
//
// Why: in sclang (upstream issue #232, not fixed in any release up to
// 3.14.1), try's non-local return never resets the stack pointer. When the
// caught error was thrown while some frame had operands pending (inside a
// collect closure, [1, nil.foo], f.(g.(x)) ...), the leaked operands corrupt
// frames below the try that sit in operand position ('format' not
// understood, 'put' sent to a Symbol) and accumulate until sclang
// segfaults. Wrapping the try in another method does not help.
//   g = { try { [1, nil.foo] } { nil } };  "%".format(g.value)  // breaks
// I8TGuard.run evaluates func on its own Routine (its own stack). An error
// parks that routine, and the caller's stack is never unwound.
//
//   #result, error = I8TGuard.run({ ... });   error is nil on success
//
// Contract for func: no ^ (non-local return) out of it and no wait/yield
// in it. block/break is a non-local return too: it must not break out
// through a collect or out of an argument. A body that yields is stopped
// and reported as an Error.
// error is always an Exception: a thrown non-Exception (\sym.throw) is
// wrapped in an Error("thrown: ...").
I8TGuard {
	*run {|func|
		var result, error, routine, yielded;
		routine = Routine({ result = func.value; \i8tGuardDone.yield });
		routine.exceptionHandler = {|e| error = e; \i8tGuardFailed.yield };
		// a Condition.wait (s.sync ...) in the body would otherwise store the
		// caller as the thread to resume, and reschedule it when signalled
		routine.threadPlayer = routine;
		yielded = routine.next;
		if( error.notNil and: { error.isKindOf(Exception).not } ) {
			error = Error("thrown: " ++ error.asString);
		};
		if( error.isNil and: { yielded != \i8tGuardDone } ) {
			routine.stop;
			result = nil;
			error = I8TGuardYielded("I8TGuard body yielded (" ++ yielded.asString ++ "): no wait/yield allowed");
		};
		^[result, error]
	}
}

// The error I8TGuard.run returns when the body waited or yielded (wait,
// yield, Condition.wait, s.sync) instead of throwing; every thrown error,
// wrapped non-Exceptions included, keeps its own class.
I8TGuardYielded : Error {}
