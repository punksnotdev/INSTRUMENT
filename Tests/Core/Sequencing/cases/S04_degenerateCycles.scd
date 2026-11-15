// S4: a cycle shorter than 1e-3 beats or with a non-finite duration must be refused (not spin),
// and events with negative or non-finite durations are skipped. Each case runs in a child sclang.
// The nan/inf/neg cases write the durations into the built I8TPattern, below its own sanitizing.
{|h| [
	(name: "S4 seq \"1:0.000000001\" is refused, no hang", hang: \tiny),
	(name: "S4 pattern speed(1e7) is refused, no hang", hang: \speed),
	(name: "S4 NaN event duration reaching the track is refused, no hang", hang: \nan),
	(name: "S4 inf event duration reaching the track is refused", hang: \inf),
	(name: "S4 negative-duration event reaching the track is skipped: 1 2 3 with 1 at -1 plays 2 3", hang: \neg)
] }
