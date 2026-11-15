// Returned by seq when it failed (the "seq: ..." warning is already posted).
// Swallows the rest of the chain - i.k.seq(bad).reverse.x(5).speed(2) - so it
// can't change the pattern that is still playing. Posts nothing.
I8TFailedSeq {
	var <instrument;

	*new {|instrument| ^super.newCopyArgs(instrument) }

	// selectors Object itself defines, which doesNotUnderstand would not catch
	do {}
	reverse {}
	rotate {}
	random {}
	speed {}
	speed_ {}
	x {}
	repeat {}
	one {}
	maybe {}
	mirror {}
	shift {}
	permute {}
	lace {}
	pyramid {}
	seq {}

	doesNotUnderstand {|selector ... args| ^this }
}
