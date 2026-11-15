// Run a function and catch its error without try's stack bug.
//
// In sclang 3.13, when try catches an error that was thrown while some frame
// on the way had operands pending (e.g. inside a collect closure:
// res.add(f.value)), the operand stack of the frames *below* the try that
// were themselves in operand position gets corrupted, whatever wrapping the
// try has. Pure-SC repro:
//   g = { try { [1, nil.foo] } { nil } };  "%".format(g.value)  // 'format' not understood
// I8TGuard.run evaluates func on its own Routine (its own stack). An error
// parks that routine, and the caller's stack is never unwound.
//
//   #result, error = I8TGuard.run({ ... });   error is nil on success
I8TGuard {
	*run {|func|
		var result, error, routine;
		routine = Routine({ result = func.value; \done.yield });
		routine.exceptionHandler = {|e| error = e; \failed.yield };
		routine.next;
		^[result, error]
	}
}
