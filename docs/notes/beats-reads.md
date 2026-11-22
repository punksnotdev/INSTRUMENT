# Clock-beat reads in Classes and Extensions

Every place the library reads the clock's current beat (`thisThread.beats`, `<clock>.beats`,
`nextTimeOnGrid`), what it keeps from it, and why the float value is safe there.

Why this matters (review B1, 11-21): a beat read is a float that carries rounding from every wait
before it (after 1/3- or 1/speed-steps it is about 1e-14 off the grid beat it stands for). Kept as
an *origin* (a beat that later positions are measured from), that error moved a resume a hair past a
step and the step was skipped. So an origin must be the grid beat itself, never the raw read. A
read used only locally (to compute one wait, or a bar number for a warning) is harmless.

Grep (re-run on the i8t/w1c-api head, 2026-11-21, base 7911670 plus the w1c change):

```
grep -rnE "thisThread\.beats|[cC]lock(\.default)?\.beats|nextTimeOnGrid" Classes Extensions | grep -vE ":\s*//"
```

15 reads of the beat on 14 lines (one comment line, `I8TParameterTrack.sc:153` on 7911670, is not
a read), plus 2 `nextTimeOnGrid` calls. Line numbers are for this head.

## Reads that store an origin (3)

| Site | What it stores | Why it is safe |
|---|---|---|
| `Classes/Core/Sequencing/I8TParameterTrack.sc:99` | `cycleOrigin`, the beat where the cycle was at step 0 (used by `positionAt` for resume) | `gridBeat(thisThread.beats, quantize)`: on the bar grid (play, resume, a go at a bar line) the read is replaced by whole bars x bar length when it is within 1e-6 of one. With quantize 0 (`go(t, now)`) there is no grid and the origin is the caller's logical beat minus `t`. |
| `Classes/Core/Sequencing/I8TParameterTrack.sc:158` | `cycleOrigin` after a bar-line restart (re-seq, speed change) | `gridBeat(..., timeSignature.beats)`: `waitOrRestart` only returns true within 1e-6 of a bar line, so this is always snapped to that bar (S23). |
| `Classes/Core/Sequencing/I8TSequencer.sc:128` | `lastTick`, the beat of the beat routine's last tick (panic uses it to count missed ticks) | `.round`: the beat routine plays at quant 1 and waits `1`, so it always stands for a whole beat. |

## Local reads (12 reads on 11 lines, plus 2 `nextTimeOnGrid`)

| Site | What it computes | Why it is safe |
|---|---|---|
| `Classes/Core/Sequencing/I8TParameterTrack.sc:227` | bar number for "too many distinct errors, once per bar" warnings | `.floor` of beat / bar; at worst one extra or one missing warning at a bar edge. |
| `Classes/Core/Sequencing/I8TParameterTrack.sc:294` | `target` of one `waitOrRestart` call | Used within this call only. The play routine's own time does accumulate rounding across waits, which is why nothing stores it as an origin (see the 3 above) and bar-line tests use a 1e-6 tolerance. |
| `Classes/Core/Sequencing/I8TParameterTrack.sc:299` | `now` inside the `waitOrRestart` loop: bar-line test (1e-6) and the next wait | Local; compared with a 1e-6 tolerance. |
| `Classes/Core/Sequencing/I8TParameterTrack.sc:328` | `positionWindow`, the float window for a step just before the start position | Only scales the window: `beatEpsilon` = 1e-14 x max(1, \|beat\|), about 45 ulps of the beat. Nothing is stored. Before w1c it was 1e-9 x \|beat\| (2e-4 at beat 2e5), which replayed a real step 1e-4 beats in the past (S24a/S24b). |
| `Classes/Core/Sequencing/I8TSequencer.sc:143` | `waitToNextBar` in the bar routine: the wait to the next bar line | Local; `+ 1e-6` before `floor`, so a read a hair before a bar does not wait a whole bar. |
| `Classes/Core/Sequencing/I8TSequencer.sc:192` | bar number for the sequencer's function-error warnings | Same as ParameterTrack:227. |
| `Classes/Core/Sequencing/I8TSequencer.sc:307` | `prNextBarFromHere`: the bar line an `atNextBar` function aims at | `prBarAfter` returns whole bars x bar length (with the 1e-6 rule); the read itself is not kept. |
| `Classes/Core/Sequencing/I8TSequencer.sc:383` (2 reads) | `panicNextTick`, the tick the beat routine would have run next | Built from `lastTick + 1` (an integer, see :128) or `clock.beats.ceil` (an integer). The raw read is only compared (`< 1`). |
| `Classes/Core/Sequencing/I8TSequencer.sc:410` (`nextTimeOnGrid(1)`) | ticks missed while panicked, added to the beat counter | `nextTimeOnGrid` returns a whole beat; the difference is `.round.asInteger`. |
| `Classes/Core/Sequencing/I8TSequencerTrack.sc:166` (`nextTimeOnGrid(bar)`) | `at`, the bar line resume plays on, passed to `positionAt` | A whole-bar beat; `at - cycleOrigin` is then exact up to the origin, which is on the grid. |
| `Classes/Harmony/I8THarmonyLive.sc:80` | `curBeats`: has the logical time moved on since the last vertical | Compared with a 0.001-beat tolerance only. |
| `Extensions/Looper/I8TLooper.sc:124`, `:159` (`TempoClock.default.beats`) | a recording's length (start beat, then end minus start, over tempo) | A duration in seconds for the loop buffer; millisecond precision is enough and no sequencer position is derived from it. It reads `TempoClock.default`, not `main.clock` (Looper tempo-follow is open, audit Q6). |

## Rule

New code that keeps a beat for later (an origin, an anchor, a "started at") stores the grid beat it
stands for: snap it (`ParameterTrack:gridBeat`, `.round` for whole beats) or take it from the grid
(`nextTimeOnGrid`, `prBarAfter`). A float window that absorbs rounding is ulp-scaled
(`ParameterTrack.beatEpsilon`), never a fixed fraction that grows into whole steps at large beats.
