// Test helper for the master limiter (L13(a), R58): renders the real I8TMasterLimiter def in
// a non-realtime scsynth (scsynth -N: no audio device, no UDP port, never the default server)
// and returns the samples. The input is written to a float WAV, played by PlayBuf onto buses
// 0-1 (head of the root group), and the limiter, at the tail, rewrites them, as it rewrites
// the hardware outs at the tail of masterGroup.
I8TLimiterNRT {
	classvar <sr = 48000;

	*dir {
		var d = I8TMixerTestEnv.tmpDir +/+ "nrt";
		if( File.exists(d).not ) { File.mkdir(d) };
		^d
	}

	// mode: \on, \bypass or \none (no limiter node: the master path as on main).
	// left, right: sample arrays of the same size. Returns [left, right] as FloatArrays,
	// or nil when scsynth produced no file.
	*render {|left, right, mode = \on, level = -1|
		var dir = this.dir, n = left.size, id = UniqueID.next, data, sf, list, out, frames, res;
		var inPath = dir +/+ "in%.wav".format(id), outPath = dir +/+ "out%.wav".format(id);
		var oscPath = dir +/+ "score%.osc".format(id), logPath = dir +/+ "log%.txt".format(id);
		var src = SynthDef(\i8tLimiterNRTsrc, {|buf = 0| Out.ar(0, PlayBuf.ar(2, buf, 1, loop: 0)) });
		data = FloatArray.newClear(n * 2);
		n.do {|i| data[2 * i] = left[i]; data[2 * i + 1] = right[i] };
		sf = SoundFile.new.headerFormat_("WAV").sampleFormat_("float").numChannels_(2).sampleRate_(sr);
		sf.openWrite(inPath); sf.writeData(data); sf.close;
		list = [
			[0.0, ["/d_recv", src.asBytes]],
			[0.0, ["/d_recv", I8TMasterLimiter.def.asBytes]],
			[0.0, ["/b_allocRead", 0, inPath]],
			[0.0, ["/s_new", "i8tLimiterNRTsrc", 1000, 0, 0, "buf", 0]]
		];
		if( mode != \none ) {
			list = list.add([0.0, ["/s_new", I8TMasterLimiter.defName.asString, 1001, 1, 0,
				"out", 0, "ceiling", level.dbamp, "knee", (level - I8TMasterLimiter.kneeOffset).dbamp,
				"bypass", (mode == \bypass).binaryValue]]);
		};
		// one block past the end, so all n frames are rendered
		list = list.add([(n + 128) / sr, ["/c_set", 0, 0]]);
		Score(list).writeOSCFile(oscPath);
		("scsynth -N % _ % % WAV float -o 2 -i 0 -D 0 > % 2>&1"
			.format(oscPath.shellQuote, outPath.shellQuote, sr, logPath.shellQuote)).systemCmd;
		if( File.exists(outPath).not ) { ^nil };
		sf = SoundFile.openRead(outPath);
		frames = sf.numFrames;
		out = FloatArray.newClear(frames * 2);
		sf.readData(out); sf.close;
		res = [FloatArray.newClear(n), FloatArray.newClear(n)];
		n.min(frames).do {|i| res[0][i] = out[2 * i]; res[1][i] = out[2 * i + 1] };
		[inPath, outPath, oscPath, logPath].do {|p| File.delete(p) };
		^res
	}

	// float32 value of x (what the server holds for a control or a sample)
	*f32 {|x| ^Float.from32Bits(x.as32Bits) }

	*sine {|freq, amp, n| ^FloatArray.fill(n, {|i| amp * sin(2pi * freq * i / sr) }) }

	*peak {|a| ^a.maxItem({|x| x.abs }).abs }

	// all the power that is not at the fundamental (harmonics, aliases included), relative to the
	// fundamental, in percent. n must hold a whole number of periods of freq.
	*thd {|y, freq|
		var n = y.size, c = 0, s = 0, total = 0, fund;
		y.do {|v, i| var ph = 2pi * freq * i / sr; c = c + (v * cos(ph)); s = s + (v * sin(ph)); total = total + (v * v) };
		c = 2 * c / n; s = 2 * s / n;
		fund = (c.squared + s.squared) / 2;
		^100 * (((total / n) - fund).max(0) / fund).sqrt
	}
}
