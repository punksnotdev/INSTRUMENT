// Parse-corpus dump (R13): parses every literal from extract.py with I8TParser.parse and
// writes one line per literal: <literal compile string> TAB <where> TAB <canonical events>.
// Pure language, no server.
//   python3 Tests/Core/Sequencing/parseCorpus/extract.py <repo> corpus.data
//   QT_QPA_PLATFORM=offscreen sclang -l conf.yaml Tests/Core/Sequencing/parseCorpus/parseCorpus.scd corpus.data out.tsv
// Run it on the tree before and after a parser change, then diff.py the two dumps.
(
var args = thisProcess.argv, rows, file, canon, n = 0, errs = 0;
AppClock.sched(600, { "parseCorpus: watchdog".postln; 2.exit });
canon = {|x|
	case
	{ x.isKindOf(Dictionary) } {
		"(" ++ x.keys.asArray.collect(_.asString).sort.collect {|k|
			var key = x.keys.detect {|kk| kk.asString == k };
			k ++ ":" ++ canon.(x[key])
		}.join(",") ++ ")"
	}
	{ x.isString } { x.asCompileString }
	{ x.isKindOf(SequenceableCollection) } { "[" ++ x.asArray.collect(canon).join(",") ++ "]" }
	{ x.asCompileString };
};
Routine({
	rows = File.readAllString(args[0]).interpret;
	file = File(args[1], "w");
	rows.do {|row|
		var res, err, out;
		#res, err = I8TGuard.run({ I8TParser.parse(row[0]) });
		out = if( err.notNil, { "ERROR " ++ err.errorString }, {
			if( res.isNil, { "nil" }, { canon.(res[0].asArray) })
		});
		if( err.notNil ) { errs = errs + 1 };
		file.write(row[0].asCompileString ++ "\t" ++ row[1] ++ "\t" ++ out ++ "\n");
		n = n + 1;
	};
	file.close;
	"parseCorpus: % literals, % parse errors -> %".format(n, errs, args[1]).postln;
	0.exit;
}).play(AppClock);
)
