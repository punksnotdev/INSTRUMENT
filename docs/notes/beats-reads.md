# Clock-beat reads in Classes and Extensions

Every place the library reads the clock's current beat (`thisThread.beats`, `<clock>.beats`,
`nextTimeOnGrid`): what it keeps, and why the float value is safe there, or where it is not.

Why this matters (review B1, 11-21): a beat read is a float that carries rounding from every wait
before it. After 1/3- or 1/speed-steps it is about 1e-14 off the grid beat it stands for. A track's
routine that has run for 1000 beats of `.speed(10)` at beat 1e6 is 2.3e-7 off (measured by the
review, R9a). Stored as an *origin* (a beat that later positions are measured from), that error
can put a resume a hair past a step. Main handles this two ways: origins started on the bar grid
are snapped to it (`ParameterTrack:gridBeat`), and a computed wait a little below 0 plays now
(`ParameterTrack:waitTolerance`, 1e-9 x max(1, |beat|)). A read used only locally, to compute one
wait or a bar number for a warning, is harmless.

Grep (measured: re-run on i8t/w1c-mixer e96b784, which has main e9294d8 merged in, 2026-11-23 ~18:05 CST):

```
grep -rnE "thisThread\.beats|[cC]lock(\.default)?\.beats|nextTimeOnGrid" Classes Extensions | grep -vE ":\s*//"
```

The grep finds 17 lines: 15 lines read the beat (16 reads) and 2 lines call `nextTimeOnGrid`. Line
numbers are for e96b784. Since the 16-line census on main 6fd75ed: the Looper's recording-start read
moved from :159 to :160, and the Looper gained a raw read at :166 (the duration kept when Cmd-. frees
the rec synth, w1b-mixer item 4). w1c-mixer changed no beat read: its mixer edits (fxSet, treeReady,
the ServerTree/ServerBoot hooks, I8TMain:kill freeing the mixer) read no clock beat. The mixer's
rebuild-in-flight window (`I8TMixer:rebuildInFlight`, `syncSince`) uses `Main.elapsedTime`, wall
seconds, not a clock beat, so the grep does not list it. A second pass looked for other clock reads (`elapsedBeats`,
`beatInBar`, `secs2beats`, `thisThread.seconds`). It found only `thisThread.seconds` warning
throttles (`I8TMain.sc:1188`, `I8TInstrumentGroup.sc:444`, `I8TParser.sc:42/57/74`). Those keep
seconds for "warn at most every n s" and no musical time.

Seq-core T1 (R41 quarter-note tempo, L12 queue size; measured: same grep on i8t/seq-core over
df76ec9, 2026-11-28 ~12:20 CST): still 17 lines, none moved. T1 adds and changes no beat read. It
changes what a beat is worth in seconds: `i.tempo = bpm` sets `clock.tempo = bpm / 60` (was
`/ 120`), and the main's clock is built as `TempoClock.new(120 / 60, queueSize: 2048)` instead of
from `TempoClock.default.tempo`. Every read below keeps beats, so none changes meaning. Reads that
turn beats into seconds divide by a clock's tempo: the Looper's :124/:166 divide by
`TempoClock.default.tempo`, which T1 does not touch (still not `main.clock`, M2). Outside this
census, `I8TMIDIManager.sc:211` reads `TempoClock.default.tempo*120` as the MIDI-clock BPM: it
ignores the main's clock and still uses the old `* 120` factor (not changed here; Controllers lane).

## Reads that feed stored state (11 lines, 12 reads)

| Site | What it stores | Why it is safe |
|---|---|---|
| `Classes/Core/Sequencing/I8TParameterTrack.sc:99` | `cycleOrigin`, the beat where the cycle was at step 0 (`positionAt`, resume) | With quantize > 0 (play, resume, a go at a bar line), `gridBeat` replaces the read with whole bars x bar length when it is within 1e-6 of one. With quantize 0 (`go(t)` outside a bar lead, including a go from another track's trigger), `gridBeat` returns the read unchanged: the origin is the RAW caller beat minus `t`, with no grid snap, and it carries the caller's drift (R9a: -2.3e-7). The code comment at :98 calls it "the caller's logical beat"; for a drifted caller it is not. It is tolerated, not removed: a later resume computes its start from this origin, and the step that drift puts in the past has a wait a little below 0, which the `waitTolerance` window (:317) plays now. Known limit, see below. |
| `Classes/Core/Sequencing/I8TParameterTrack.sc:155` | `cycleOrigin` after a bar-line restart (re-seq, speed change) | `gridBeat(..., timeSignature.beats)`. `waitOrRestart` only returns true within 1e-6 of a bar line, so this is always that bar (S23). |
| `Classes/Core/Sequencing/I8TParameterTrack.sc:224` | `triggerErrorsFullBar`, the bar of the last "too many errors" warning | `.floor` of beat / bar, an integer. At worst one extra or one missing warning at a bar edge. |
| `Classes/Core/Sequencing/I8TSequencer.sc:128` | `lastTick`, the beat of the beat routine's last tick | `.round`. The beat routine plays at quant 1 and waits `1`, so it always stands for a whole beat. |
| `Classes/Core/Sequencing/I8TSequencer.sc:192` | `functionErrorsFullBar[function]`, as ParameterTrack:224 | Same as ParameterTrack:224. |
| `Classes/Core/Sequencing/I8TSequencer.sc:307` | the bar an `atNextBar` entry aims at (`entry[\bar]`, then `\due`) | `prBarAfter` (:329) returns whole bars x bar length (with the 1e-6 rule), so the stored value is on the grid. The read itself is not kept. |
| `Classes/Core/Sequencing/I8TSequencer.sc:383` (2 reads) | `panicNextTick`, the tick the beat routine would have run next | `lastTick + 1` (an integer, see :128) or `clock.beats.ceil` (an integer). The raw read is only compared (`< 1`). |
| `Classes/Core/Sequencing/I8TSequencer.sc:410` (`nextTimeOnGrid(1)`) | `beats`, the beat counter, plus the ticks missed while panicked | `nextTimeOnGrid` returns a whole beat. The difference is `.round.asInteger`. |
| `Classes/Core/Sequencing/I8TSequencerTrack.sc:166` (`nextTimeOnGrid(bar)`) | `at`, the bar line resume plays on. Through `play(positionAt(at))` it becomes the resumed track's origin | A whole-bar beat, and the resumed play runs at bar quantize, so its new origin is `gridBeat(bar) - start`. The start `at - cycleOrigin` carries the old origin's error (raw drift for a quantize-0 origin). A start within 1e-9 of a cycle boundary snaps to step 0 (ParameterTrack:119, S22); any other step the error puts a little in the past plays now through the `waitTolerance` window. |
| `Classes/Harmony/I8THarmonyLive.sc:89` | `curBeats`, the beat of the last vertical chosen | Raw float, but only compared with a 0.001-beat tolerance ("has the logical time moved on"). No position is derived from it. |
| `Extensions/Looper/I8TLooper.sc:160` | `lastDuration`, the beat a recording started | Raw `TempoClock.default` beat. It is used at :124 (stopRecording) and :166 (Cmd-. frees the rec synth), each time as end minus start over tempo: a buffer length in seconds, where millisecond precision is enough. It reads `TempoClock.default`, not `main.clock` (Looper tempo-follow is open, audit Q6). |

## Local reads (6 lines)

| Site | What it computes | Why it is safe |
|---|---|---|
| `Classes/Core/Sequencing/I8TParameterTrack.sc:291` | `target` of one `waitOrRestart` call | Used within this call only. The play routine's own time accumulates rounding across waits, which is why bar-line tests use a 1e-6 tolerance. |
| `Classes/Core/Sequencing/I8TParameterTrack.sc:296` | `now` inside the `waitOrRestart` loop: the bar-line test and the next wait | Compared with a 1e-6 tolerance. |
| `Classes/Core/Sequencing/I8TParameterTrack.sc:317` | `waitTolerance`, the float window for a step whose wait is a little below 0 (used at :131) | 1e-9 x max(1, \|beat\|). It scales with the beat: about 1e-8 at beat 10, 2e-4 at beat 2e5, 1e-3 at beat 1e6 (arithmetic). That width is what tolerates a drifted quantize-0 origin (S25, R9a, Q12). It also means a real step up to that far in the past plays as if due now at large beats (review E1/E4: a step 1e-4 beats in the past replays at beat 2e5); that case is left to the seq-core lane. |
| `Classes/Core/Sequencing/I8TSequencer.sc:143` | `waitToNextBar`: the bar routine's wait to the next bar line | `+ 1e-6` before `floor`, so a read a hair before a bar does not wait a whole bar. |
| `Extensions/Looper/I8TLooper.sc:124` | `recDuration`, the recording length | See :160. |
| `Extensions/Looper/I8TLooper.sc:166` | `durations[nextLayer]` when Cmd-. frees the rec synth (its `onFree`): the length recorded up to then | Same as :124: end minus the :160 start over tempo, a buffer length in seconds, where millisecond precision is enough. Also `TempoClock.default`, not `main.clock`. |

## Rule

New code that keeps a beat for later (an origin, an anchor, a "started at") keeps the grid beat it
stands for when it has one: snap it (`ParameterTrack:gridBeat`, `.round` for whole beats) or take
it from the grid (`nextTimeOnGrid`, `prBarAfter`).

## Known limit: stored-origin drift

A quantize-0 origin (`go(t)` from an arbitrary caller, e.g. another track's trigger) is the raw
caller beat. Its drift is not corrected; it is only tolerated, by the 1e-9 x |beat| window, when a
later resume measures positions from it. Two consequences: a drift wider than the window at small
beats is not covered, and at large beats the same window is wide enough to replay a real step
slightly in the past (E1/E4). The seq-core anchor design (plan E-steps) removes the drift at the
source, and the E1/E4 and tighter-window cases move to that lane. History: w1c tried an ulp-scaled
window plus a snap of starts to the step grid; three rounds each exposed drift elsewhere, and the
coordinator backed it out (route B, 11-23).
