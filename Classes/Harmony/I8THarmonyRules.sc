// I8THarmonyRules: the single-step, two-step and history rules of I8THarmony (prUnary, prPair,
// prHist) compiled once per relaxation level from ctx[\modes] (PLAN-i8t-harmony-fast-2026-11-27
// §5.1.1, commit 1; ported from the plan's prototype FHEval). The build (prTuples) and the search
// (prBeam) call it; prUnary / prPair / prHist stay the reference: the rule report (prCheckPath),
// I8THarmony.check, the live mode and the tests' oracle use them.
//
// Contract: unary(notes, meta, t) == I8THarmony.prUnary(ctx, [notes, meta, 0], t),
// pair(a, b, t) == I8THarmony.prPair(ctx, a, b, t) and hist(path, cand) ==
// I8THarmony.prHist(ctx, path, cand, t), exactly, for every input (TestI8THarmony, test_fast_*). So every
// soft weight is added in the reference's order (a different order could change the last bit of a
// sum of non-dyadic weights such as 0.3); a hard rule returns nil at once, as the reference does
// without `collect`. The rules are loops over precomputed tables, without closures in the hot path.
// A candidate may carry a 4th element: the bit mask of the voice pairs at an imperfect interval
// (3rds / 6ths, see `mask`), which parallelThirds reads; it is computed when absent.
I8THarmonyRules {
	var <modes;
	var nv, c, last, kind, fp, final, fictaOn, supertonic, isCp, isCantus, isHz;
	var wP5, wP8, wHid, wCon, wOver, wBad, wStep, wRep, wCad, wFic, wProg;
	var wLeap, wOsc, wPT;
	var stepVoice, leapVoice, freeVoice, contra, pI, pJ, np, bits, cadSteps2, prog, finalM2;
	var uCross, uRange, uDia, uDis, uCT, uCC, uO5, uDbl, uD3, uInv, uRoot, uST, uUni, uSpa, uPI, uSP, uFP;
	var ranges, inScale, tonic, leadingPc, consBass, dissUp, perfect;

	*new {|ctx| ^super.new.init(ctx) }

	// true while these rules were compiled from modes equal to ctx's
	matches {|ctx| ^modes == ctx[\modes] }

	init {|ctx|
		var m = ctx[\modes];
		modes = m.copy;
		nv = ctx[\nv]; c = ctx[\cantus]; last = ctx[\steps] - 1; kind = ctx[\kind];
		fp = ctx[\fictaPc]; final = ctx[\final]; fictaOn = ctx[\ficta]; supertonic = ctx[\supertonic];
		isCp = kind == \counterpoint; isCantus = kind == \cantus; isHz = kind == \harmonize;
		wP5 = m[\parallelFifths]; wP8 = m[\parallelOctaves]; wHid = m[\hiddenPerfects];
		wCon = m[\contraryMotion]; wOver = m[\voiceOverlap]; wBad = m[\badLeaps];
		wStep = m[\stepwise]; wRep = m[\repeatedNotes]; wCad = m[\cadence]; wFic = m[\ficta];
		wProg = m[\progression];
		// prHist adds nothing for a rule set to \hard (only soft weights count there)
		wLeap = m[\leapRecovery]; if( wLeap == \hard ) { wLeap = nil };
		wOsc = m[\oscillation]; if( wOsc == \hard ) { wOsc = nil };
		wPT = m[\parallelThirds]; if( wPT == \hard ) { wPT = nil };
		freeVoice = nv.collect {|v| v != c };
		stepVoice = nv.collect {|v| (v != c) and: { isCp or: { isCantus } or: { v != 0 } } };
		leapVoice = nv.collect {|v| (v != c) and: { ((kind != \voicelead) and: { kind != \harmonize }) or: { v != 0 } } };
		contra = Array.fill(nv * nv, false);
		pI = List.new; pJ = List.new;
		// voice pairs in prPair's order (i ascending, then j ascending)
		nv.do {|i| (nv - 1 - i).do {|kk| var j = i + 1 + kk;
			contra[(i * nv) + j] = c.notNil.if({ (i == c) or: { j == c } }, { (i == 0) and: { j == (nv - 1) } });
			pI.add(i); pJ.add(j);
		} };
		pI = pI.asArray; pJ = pJ.asArray; np = pI.size;
		bits = (0..((2 ** np).asInteger - 1)).collect {|x| var n = 0; while { x > 0 } { n = n + (x & 1); x = x >> 1 }; n };
		cadSteps2 = ((fictaOn == true) and: { fp.notNil }).not; // true: steps [1, 2] are allowed into the final
		prog = I8THarmony.progressionCosts;
		finalM2 = final !? { (final - 2) % 12 };
		uCross = m[\crossing]; uRange = m[\range]; uDia = m[\diatonic]; uDis = m[\dissonance];
		uCT = m[\chordTones]; uCC = m[\completeChord]; uO5 = m[\omitFifth]; uDbl = m[\doubling];
		uD3 = m[\doubledThird]; uInv = m[\inversion]; uRoot = m[\rootPosition]; uST = m[\startTonic];
		uUni = m[\unison]; uSpa = m[\spacing]; uPI = m[\perfectInterior]; uSP = m[\startPerfect]; uFP = m[\finalPerfect];
		ranges = ctx[\ranges]; tonic = ctx[\tonic]; leadingPc = ctx[\leadingPc];
		inScale = Array.fill(12, {|pc| ctx[\pcs].includes(pc) });
		consBass = Array.fill(12, {|ic| [0, 3, 4, 7, 8, 9].includes(ic) });
		dissUp = Array.fill(12, {|ic| [1, 2, 10, 11].includes(ic) });
		perfect = Array.fill(12, {|ic| (ic == 0) or: { ic == 7 } });
	}

	// == I8THarmony.prUnary(ctx, [notes, meta, 0], t): nil when a hard rule breaks, else the soft
	// cost. Same rules in the same order.
	unary {|notes, meta, t|
		var cost = 0, k = 0, v, w, pc, r, ic, x, n, bass = notes[0], interior = (t > 0) and: { t < last }, pcs, lst;
		if( uCross.notNil ) {
			k = 0;
			while { k < (nv - 1) } {
				if( notes[k + 1] < notes[k] ) { if( uCross == \hard ) { ^nil }; cost = cost + uCross };
				k = k + 1;
			};
		};
		if( uRange.notNil and: { ranges.notNil } ) {
			v = 0;
			while { v < nv } {
				r = ranges[v];
				if( (v != c) and: { r.notNil } and: { (notes[v] < r[0]) or: { notes[v] > r[1] } } ) {
					if( uRange == \hard ) { ^nil }; cost = cost + uRange;
				};
				v = v + 1;
			};
		};
		if( uDia.notNil ) {
			v = 0;
			while { v < nv } {
				pc = notes[v] % 12;
				if( (v != c) and: { inScale[pc].not } ) {
					if( ((pc == fp) and: { (t == (last - 1)) or: { meta.notNil and: { meta[\ficta] == true } } }).not ) {
						if( uDia == \hard ) { ^nil }; cost = cost + uDia;
					};
				};
				v = v + 1;
			};
		};
		if( uDis.notNil ) {
			v = 1;
			while { v < nv } {
				if( consBass[(notes[v] - bass).abs % 12].not ) { if( uDis == \hard ) { ^nil }; cost = cost + uDis };
				w = v + 1;
				while { w < nv } {
					if( dissUp[(notes[w] - notes[v]).abs % 12] ) { if( uDis == \hard ) { ^nil }; cost = cost + uDis };
					w = w + 1;
				};
				v = v + 1;
			};
		};
		if( meta.notNil ) {
			pcs = meta[\pcs];
			if( uCT.notNil ) {
				v = 0;
				while { v < nv } {
					if( (v != c) and: { pcs.includes(notes[v] % 12).not } ) { if( uCT == \hard ) { ^nil }; cost = cost + uCT };
					v = v + 1;
				};
			};
			if( uCC.notNil ) {
				meta[\required].do {|q|
					var found = false, u = 0;
					while { found.not and: { u < nv } } { if( (notes[u] % 12) == q ) { found = true }; u = u + 1 };
					if( found.not ) { if( uCC == \hard ) { ^nil }; cost = cost + uCC };
				};
			};
			if( uO5.notNil and: { meta[\fifth].notNil } ) {
				x = meta[\fifth]; n = 0; v = 0;
				while { v < nv } { if( (notes[v] % 12) == x ) { n = n + 1 }; v = v + 1 };
				if( n == 0 ) { if( uO5 == \hard ) { ^nil }; cost = cost + uO5 };
			};
			if( uDbl.notNil ) {
				lst = meta[\noDouble];
				if( isHz and: { pcs.includes(leadingPc) } ) { lst = lst ++ [leadingPc] };
				lst.do {|q|
					var cnt = 0, u = 0;
					while { u < nv } { if( (notes[u] % 12) == q ) { cnt = cnt + 1 }; u = u + 1 };
					if( cnt > 1 ) { if( uDbl == \hard ) { ^nil }; cost = cost + (uDbl * (cnt - 1)) };
				};
			};
			if( uD3.notNil and: { meta[\third].notNil } ) {
				x = meta[\third]; n = 0; v = 0;
				while { v < nv } { if( (notes[v] % 12) == x ) { n = n + 1 }; v = v + 1 };
				if( n > 1 ) { if( uD3 == \hard ) { ^nil }; cost = cost + uD3 };
			};
			if( uInv.notNil and: { meta[\bassPc].notNil } and: { (bass % 12) != meta[\bassPc] } ) {
				if( uInv == \hard ) { ^nil }; cost = cost + uInv;
			};
			if( uRoot.notNil and: { meta[\bassPc].isNil } and: { (bass % 12) != meta[\rootPc] } ) {
				x = (((bass % 12) == meta[\fifth]).if(3, 1)) * (((t == 0) or: { t == last }).if(3, 1));
				if( uRoot == \hard ) { ^nil }; cost = cost + (uRoot * x);
			};
			if( uST.notNil and: { t == 0 } and: { meta[\degree] != 0 } ) { if( uST == \hard ) { ^nil }; cost = cost + uST };
		};
		if( interior and: { uUni.notNil } ) {
			k = 0;
			while { k < (nv - 1) } {
				if( notes[k + 1] == notes[k] ) { if( uUni == \hard ) { ^nil }; cost = cost + uUni };
				k = k + 1;
			};
		};
		if( uSpa.notNil and: { nv > 1 } ) {
			if( nv == 2 ) {
				if( (notes[1] - notes[0]) > 16 ) { if( uSpa == \hard ) { ^nil }; cost = cost + uSpa };
			} {
				if( (notes[1] - notes[0]) > 19 ) { if( uSpa == \hard ) { ^nil }; cost = cost + uSpa };
				k = 0;
				while { k < (nv - 2) } {
					if( (notes[k + 2] - notes[k + 1]) > 12 ) { if( uSpa == \hard ) { ^nil }; cost = cost + uSpa };
					k = k + 1;
				};
			};
		};
		if( interior and: { uPI.notNil } ) {
			k = 0;
			while { k < (nv - 1) } {
				if( perfect[(notes[k + 1] - bass).abs % 12] ) { if( uPI == \hard ) { ^nil }; cost = cost + uPI };
				k = k + 1;
			};
		};
		if( (t == 0) and: { uSP.notNil } ) {
			case
			{ isCantus } { if( notes[0] != tonic ) { if( uSP == \hard ) { ^nil }; cost = cost + uSP } }
			{ isCp } {
				if( nv == 2 ) {
					if( perfect[(notes[1] - notes[0]).abs % 12].not ) { if( uSP == \hard ) { ^nil }; cost = cost + uSP };
				};
				if( c.notNil and: { c != 0 } and: { ((notes[c] - bass).abs % 12) != 0 } ) { if( uSP == \hard ) { ^nil }; cost = cost + uSP };
			};
		};
		if( (t == last) and: { uFP.notNil } ) {
			case
			{ isCantus } { if( notes[0] != tonic ) { if( uFP == \hard ) { ^nil }; cost = cost + uFP } }
			{ isCp } {
				if( (bass % 12) != final ) { if( uFP == \hard ) { ^nil }; cost = cost + uFP };
				k = 0;
				while { k < (nv - 1) } {
					ic = (notes[k + 1] - bass).abs % 12;
					if( (nv == 2).if({ ic != 0 }, { ((ic == 0) or: { ic == 7 } or: { ic == 4 }).not }) ) {
						if( uFP == \hard ) { ^nil }; cost = cost + uFP;
					};
					k = k + 1;
				};
			}
			{ isHz } {
				if( (meta[\degree] != 0) or: { (bass % 12) != meta[\rootPc] } ) { if( uFP == \hard ) { ^nil }; cost = cost + uFP };
			};
		};
		^cost
	}


	// the imperfect-interval mask of a vertical: bit p set when voice pair p (pI[p], pJ[p]) is a 3rd or 6th
	mask {|notes|
		var m = 0, p = 0, ic;
		while { p < np } {
			ic = (notes[pJ[p]] - notes[pI[p]]).abs % 12;
			if( (ic == 3) or: { ic == 4 } or: { ic == 8 } or: { ic == 9 } ) { m = m | (1 << p) };
			p = p + 1;
		};
		^m
	}

	maskOf {|cand| ^cand[3] ?? { this.mask(cand[0]) } }

	// == I8THarmony.prPair(ctx, a, b, t): nil when a hard rule breaks, else the soft cost.
	// The voice pairs first, then the voices, then the cadence and the progression, as prPair.
	pair {|a, b, t|
		var an = a[0], bn = b[0], cost = 0, v = 0, mv, amv, x, p = 0, i, j, ia, ib, mi, mj, ok, am, bm;
		while { p < np } {
			i = pI[p]; j = pJ[p];
			mi = bn[i] - an[i]; mj = bn[j] - an[j];
			if( (mi != 0) and: { mj != 0 } ) {
				ia = (an[j] - an[i]).abs % 12; ib = (bn[j] - bn[i]).abs % 12;
				if( (ia == 7) and: { ib == 7 } and: { wP5.notNil } ) { if( wP5 == \hard ) { ^nil }; cost = cost + wP5 };
				if( (ia == 0) and: { ib == 0 } and: { wP8.notNil } ) { if( wP8 == \hard ) { ^nil }; cost = cost + wP8 };
				if( (mi > 0) == (mj > 0) ) {
					if( wHid.notNil and: { (ib == 0) or: { ib == 7 } } and: { ia != ib } ) {
						if( (nv == 2) or: { (i == 0) and: { j == (nv - 1) } and: { mj.abs > 2 } } ) {
							if( wHid == \hard ) { ^nil }; cost = cost + wHid;
						};
					};
					if( wCon.notNil and: { contra[(i * nv) + j] } ) { if( wCon == \hard ) { ^nil }; cost = cost + wCon };
				};
			};
			if( (j == (i + 1)) and: { wOver.notNil } and: { (bn[j] < an[i]) or: { bn[i] > an[j] } } ) {
				if( wOver == \hard ) { ^nil }; cost = cost + wOver;
			};
			p = p + 1;
		};
		while { v < nv } {
			if( freeVoice[v] ) {
				mv = bn[v] - an[v]; amv = mv.abs;
				if( wBad.notNil ) {
					if( (amv == 6) or: { amv == 9 } or: { amv == 10 } or: { amv == 11 } or: { amv > 12 } or: { mv == -8 } ) {
						if( wBad == \hard ) { ^nil }; cost = cost + wBad;
					};
					if( fp.notNil and: { ((mv == 3) and: { (bn[v] % 12) == fp }) or: { (mv == -3) and: { (an[v] % 12) == fp } } } ) {
						if( wBad == \hard ) { ^nil }; cost = cost + wBad;
					};
				};
				if( wStep.notNil and: { amv > 2 } and: { stepVoice[v] } ) {
					x = if( amv <= 4 ) { 1 } { if( amv <= 7 ) { 2 } { if( amv <= 12 ) { 3 } { 4 } } };
					if( wStep == \hard ) { ^nil }; cost = cost + (wStep * x);
				};
				if( (mv == 0) and: { wRep.notNil } ) { if( wRep == \hard ) { ^nil }; cost = cost + wRep };
			};
			v = v + 1;
		};
		if( t == last ) {
			if( wCad.notNil ) {
				case
				{ isCantus } { if( an[0] != supertonic ) { if( wCad == \hard ) { ^nil }; cost = cost + wCad } }
				{ isCp } {
					ok = false; v = 0;
					while { ok.not and: { v < nv } } {
						mv = bn[v] - an[v];
						if( ((bn[v] % 12) == final) and: { (mv == 1) or: { cadSteps2 and: { mv == 2 } } } ) { ok = true };
						v = v + 1;
					};
					if( ok.not ) { if( wCad == \hard ) { ^nil }; cost = cost + wCad };
				}
				{ isHz } {
					x = a[1][\degree];
					if( ((x == 3) or: { x == 4 } or: { x == 6 }).not ) { if( wCad == \hard ) { ^nil }; cost = cost + wCad };
				};
			};
			if( wFic.notNil and: { fp.notNil } and: { isCp } ) {
				v = 0;
				while { v < nv } {
					if( freeVoice[v] ) {
						mv = bn[v] - an[v];
						if( ((an[v] % 12) == finalM2) and: { mv == 2 } ) { if( wFic == \hard ) { ^nil }; cost = cost + wFic };
						if( ((an[v] % 12) == fp) and: { mv != 1 } ) { if( wFic == \hard ) { ^nil }; cost = cost + wFic };
					};
					v = v + 1;
				};
			};
		};
		if( wProg.notNil ) {
			am = a[1]; bm = b[1];
			if( am.notNil and: { bm.notNil } and: { am[\degree].notNil } ) {
				if( wProg == \hard ) { ^nil };
				cost = cost + (wProg * prog[am[\degree]][bm[\degree]]);
			};
		};
		^cost
	}

	// == I8THarmony.prHist(ctx, path, cand, t): path = the candidates of the steps before cand.
	// parallelThirds adds its weight once per voice pair, in pair order, as prHist does.
	hist {|path, cand|
		var n = path.size, cost = 0, nn = cand[0], p1, p2, v, m1, m2, a1, mm, p;
		if( n >= 2 ) {
			p1 = path[n - 1][0]; p2 = path[n - 2][0];
			if( wLeap.notNil ) {
				v = 0;
				while { v < nv } {
					if( leapVoice[v] ) {
						m1 = p1[v] - p2[v]; m2 = nn[v] - p1[v]; a1 = m1.abs;
						if( a1 >= 5 ) {
							if( ((m2.sign == m1.sign.neg) and: { m2.abs <= 2 } and: { m2 != 0 }).not ) { cost = cost + wLeap };
						} {
							if( (a1 >= 3) and: { m2.abs >= 3 } and: { m1.sign == m2.sign } ) { cost = cost + wLeap };
						};
					};
					v = v + 1;
				};
			};
			if( wOsc.notNil ) {
				v = 0;
				while { v < nv } {
					if( freeVoice[v] and: { nn[v] == p2[v] } and: { nn[v] != p1[v] } ) { cost = cost + wOsc };
					v = v + 1;
				};
			};
		};
		if( (n >= 3) and: { wPT.notNil } ) {
			mm = this.maskOf(cand) & this.maskOf(path[n - 1]) & this.maskOf(path[n - 2]) & this.maskOf(path[n - 3]);
			p = bits[mm];
			while { p > 0 } { cost = cost + wPT; p = p - 1 };
		};
		^cost
	}
}
