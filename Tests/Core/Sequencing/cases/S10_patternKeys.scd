// S10: re-running a key replaces that key's pattern, order follows key order,
// and patternEvents[key] does not grow.
{|h| [
	(
		name: "S10 rm one key then re-seq others: keys map to their own patterns",
		setup: {|m| m.a = h.inst(m, \a) },
		check: {|m|
			var f = List.new, pt, seqVals, infoVals;
			m.a.at(0).seq(\trigger, "1"); m.a.at(1).seq(\trigger, "2"); m.a.at(2).seq(\trigger, "3");
			pt = h.pt(m, \a);
			seqVals = { pt.sequence.collect({|pe| pe.pattern.pattern.collect(_.val) }).asArray };
			infoVals = { pt.newSequenceInfo.asArray.collect(_.val) };
			m.a.rm(\trigger, 0);
			h.expect(f, seqVals.value == [["2"], ["3"]], "after rm key 0: " ++ seqVals.value.asCompileString);
			m.a.at(1).seq(\trigger, "9");
			h.expect(f, seqVals.value == [["9"], ["3"]], "after key 1 = 9: " ++ seqVals.value.asCompileString);
			m.a.at(1).seq(\trigger, "8");
			h.expect(f, pt.patternEvents[1].size == 1, "patternEvents[1].size = " ++ pt.patternEvents[1].size);
			m.a.at(0).seq(\trigger, "0");
			h.expect(f, seqVals.value == [["0"], ["8"], ["3"]], "after key 0 = 0: " ++ seqVals.value.asCompileString);
			h.expect(f, infoVals.value == ["0", "8", "3"], "sequence info order: " ++ infoVals.value.asCompileString);
			f
		}
	)
] }
