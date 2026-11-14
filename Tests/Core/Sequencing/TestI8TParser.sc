// Pure-language tests for I8TParser (no server).
TestI8TParser : UnitTest {

	vals {|str| ^I8TParser.parse(str)[0].collect {|e| e.val.asString } }

	// A14: text before the first "(" was cut one character short
	test_A14_textBeforeBracket_noSpace_keepsLastChar {
		this.assertEquals(this.vals("1(2 3)"), this.vals("1 (2 3)"), "\"1(2 3)\" == \"1 (2 3)\"");
		this.assertEquals(this.vals("1(2 3)").first, "1", "the leading 1 is kept");
	}

	test_A14_multiDigitBeforeBracket_isNotTruncated {
		this.assertEquals(this.vals("12(3 4)"), this.vals("12 (3 4)"), "\"12(3 4)\" == \"12 (3 4)\"");
		this.assertEquals(this.vals("12(3 4)").first, "12", "12 stays 12");
	}

	test_A14_spacedForm_unchanged {
		var v = this.vals("1 (2 3)");
		this.assertEquals(v.first, "1", "spaced form keeps the leading 1");
		this.assertEquals(v, ["1", "2", "3"], "bracket contents parsed (%)".format(v));
	}

	// R1: extra spaces before a bracket are rests and must survive
	test_A14_extraSpacesBeforeBracket_areRests {
		this.assertEquals(this.vals("1  (2 3)"), ["1", "r", "2", "3"], "\"1  (2 3)\" = 1 r 2 3");
		this.assertEquals(this.vals(" 1 (2 3)"), ["r", "1", "2", "3"], "\" 1 (2 3)\" = r 1 2 3");
		this.assertEquals(this.vals("C D E  (Dx2 Ex2):1/2x3").keep(4), ["C", "D", "E", "r"], "README example keeps its rest");
	}
}
