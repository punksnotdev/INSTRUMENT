# Clock-beat reads in Classes and Extensions

Every place the library reads the clock's current beat (`thisThread.beats`, `<clock>.beats`,
`nextTimeOnGrid`): what it keeps, and why the float value is safe there.

Why this matters (review B1, 11-21): a beat read is a float that carries rounding from every wait
before it. After 1/3- or 1/speed-steps it is about 1e-14 off the grid beat it stands for. A track's
routine that has run for 1000 beats of `.speed(10)` at beat 1e6 is 2.3e-7 off (measured by the
review, R9a). Stored as an *origin* (a beat that later positions are measured from), that error
moved a resume past a step and the step was skipped. So every stored origin is either the grid beat
itself, or is measured against the track's step grid before use. A read used only locally, to
compute one wait or a bar number for a warning, is harmless.

Grep (re-run on i8t/w1c-api a4298b9 plus the w1c reject fix, 2026-11-21):

```
grep -rnE "thisThread\.beats|[cC]lock(\.default)?\.beats|nextTimeOnGrid" Classes Extensions | grep -vE ":\s*//"
```

The grep finds 16 lines: 14 lines read the beat (15 reads) and 2 lines call `nextTimeOnGrid`. Line
numbers are for this head. A second pass looked for other clock reads (`elapsedBeats`, `beatInBar`,
`secs2beats`, `thisThread.seconds`). It found only `thisThread.seconds` warning throttles
(`I8TMain.sc:1188`, `I8TInstrumentGroup.sc:444`, `I8TParser.sc:42/57/74`). Those keep seconds for
"warn at most every n s" and no musical time.

## Reads that feed stored state (11 lines, 12 reads)

| Site | What it stores | Why it is safe |
|---|---|---|
| `Classes/Core/Sequencing/I8TParameterTrack.sc:102` | `cycleOrigin`, the beat where the cycle was at step 0 (`positionAt`, resume) | With quantize > 0 (play, resume, a go at a bar line), `gridBeat` replaces the read with whole bars x bar length when it is within 1e-6 of one. With quantize 0 (`go(t, now)`, including a go from another track's trigger), the read is NOT on any grid the track knows: it is the caller's beat, with the caller's drift (R9a: -2.3e-7). It is safe because the start `t` has been snapped to a step (`snapToStep`, :88). Every position later measured from this origin goes through `nearestStep` again at the next play (resume), which snaps a drift below 1e-6 beats back onto the step. The resumed play then stores a bar-grid origin. Corrected 11-21: this row used to call the quantize-0 origin "the caller's logical beat", and that is wrong for a drifted caller. |
| `Classes/Core/Sequencing/I8TParameterTrack.sc:161` | `cycleOrigin` after a bar-line restart (re-seq, speed change) | `gridBeat(..., timeSignature.beats)`. `waitOrRestart` only returns true within 1e-6 of a bar line, so this is always that bar (S23). |
| `Classes/Core/Sequencing/I8TParameterTrack.sc:230` | `triggerErrorsFullBar`, the bar of the last "too many errors" warning | `.floor` of beat / bar, an integer. At worst one extra or one missing warning at a bar edge. |
| `Classes/Core/Sequencing/I8TSequencer.sc:128` | `lastTick`, the beat of the beat routine's last tick | `.round`. The beat routine plays at quant 1 and waits `1`, so it always stands for a whole beat. |
| `Classes/Core/Sequencing/I8TSequencer.sc:192` | `functionErrorsFullBar[function]`, as ParameterTrack:230 | Same as ParameterTrack:230. |
| `Classes/Core/Sequencing/I8TSequencer.sc:307` | the bar an `atNextBar` entry aims at (`entry[\bar]`, then `\due`) | `prBarAfter` returns whole bars x bar length (with the 1e-6 rule), so the stored value is on the grid. The read itself is not kept. |
| `Classes/Core/Sequencing/I8TSequencer.sc:383` (2 reads) | `panicNextTick`, the tick the beat routine would have run next | `lastTick + 1` (an integer, see :128) or `clock.beats.ceil` (an integer). The raw read is only compared (`< 1`). |
| `Classes/Core/Sequencing/I8TSequencer.sc:410` (`nextTimeOnGrid(1)`) | `beats`, the beat counter, plus the ticks missed while panicked | `nextTimeOnGrid` returns a whole beat. The difference is `.round.asInteger`. |
| `Classes/Core/Sequencing/I8TSequencerTrack.sc:166` (`nextTimeOnGrid(bar)`) | `at`, the bar line resume plays on. Through `play(positionAt(at))` it becomes the resumed track's origin | A whole-bar beat. `at - cycleOrigin` carries the old origin's error, which `nearestStep` absorbs. The new origin is `gridBeat(bar) - snapped start`. |
| `Classes/Harmony/I8THarmonyLive.sc:84` | `curBeats`, the beat of the last vertical chosen | Raw float, but only compared with a 0.001-beat tolerance ("has the logical time moved on"). No position is derived from it. |
| `Extensions/Looper/I8TLooper.sc:159` | `lastDuration`, the beat a recording started | Raw `TempoClock.default` beat. It is used once, at :124, as end minus start over tempo: a buffer length in seconds, where millisecond precision is enough. It reads `TempoClock.default`, not `main.clock` (Looper tempo-follow is open, audit Q6). |

## Local reads (5 lines)

| Site | What it computes | Why it is safe |
|---|---|---|
| `Classes/Core/Sequencing/I8TParameterTrack.sc:297` | `target` of one `waitOrRestart` call | Used within this call only. The play routine's own time accumulates rounding across waits, which is why nothing stores it raw (see above) and bar-line tests use a 1e-6 tolerance. |
| `Classes/Core/Sequencing/I8TParameterTrack.sc:302` | `now` inside the `waitOrRestart` loop: the bar-line test and the next wait | Compared with a 1e-6 tolerance. |
| `Classes/Core/Sequencing/I8TParameterTrack.sc:349` | `positionWindow`, the float window for a step a rounding error before the start | It only scales the window: `beatEpsilon` = 1e-14 x max(1, \|beat\|), about 45 ulps of the beat. Before w1c it was 1e-9 x \|beat\| (2e-4 at beat 2e5), which replayed a real step 1e-4 beats in the past (S24a/S24b). A drift wider than this window (R9a, Q12) is handled by `nearestStep`, not by the window. |
| `Classes/Core/Sequencing/I8TSequencer.sc:143` | `waitToNextBar`: the bar routine's wait to the next bar line | `+ 1e-6` before `floor`, so a read a hair before a bar does not wait a whole bar. |
| `Extensions/Looper/I8TLooper.sc:124` | `recDuration`, the recording length | See :159. |

## Rule

New code that keeps a beat for later (an origin, an anchor, a "started at") keeps the grid beat it
stands for. Snap it (`ParameterTrack:gridBeat`, `.round` for whole beats) or take it from the grid
(`nextTimeOnGrid`, `prBarAfter`). If no grid is known, as with a go from an arbitrary caller, snap
the positions measured from it to the track's step grid (`ParameterTrack:nearestStep`, 1e-6 beats).
A float window that absorbs rounding is ulp-scaled (`ParameterTrack.beatEpsilon`), never a fixed
fraction that grows into whole steps at large beats.

Limit: `nearestStep` absorbs a drift of up to 1e-6 beats, the same tolerance as the bar line. A
caller that has drifted further, for example after much longer runs at very large beats, is not
covered. The seq-core anchor design (plan E-steps) removes drift at the source.
