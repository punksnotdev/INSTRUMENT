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

Seq-core E1 (position from the anchor, plan §5.2 E1; measured: same grep on i8t/seq-core over
e02eecc, 2026-11-28 ~12:50 CST): **14 lines**: 13 lines read the beat (14 reads: `Sequencer:383` has two)
and 1 line calls `nextTimeOnGrid`. Removed:
`ParameterTrack:291` (the relative `target` of `waitOrRestart`, now `waitUntil(target)` with an
absolute target), `ParameterTrack:317` (`waitTolerance`, gone with the drift it tolerated) and
`SequencerTrack:166` (resume computed `at` for `positionAt`; resume now keeps the anchor and reads
no beat). Moved: `ParameterTrack:99 -> :103`, `:155 -> :117`, `:224 -> :255`, `:296 -> :325`. A
track no longer accumulates waits: every wake time is `anchor + (c * cycle + pos[j]) / speed`, one
expression from stored values (F3-6 passes: drift below 1e-9 beats over more than 20,000
steps of 1/6 beat from beat 4e6, measured 11-28; it failed with 1.1e-5 on e02eecc). So `thisThread.beats` inside a track's trigger is an exact event time, which
removes the drift source of the known limit below.

E1 review fix (lane e1fix; measured: same grep on i8t/seq-core 52c520b + the fix, 2026-12-05 ~03:45 CST):
still 14 lines (13 lines with 14 reads, 1 `nextTimeOnGrid`). The fix adds no beat read: resume's lower
bound (`resumeFloor`, the time of the first event not yet fired when the play routine stopped) is
`timeOf(cursor)`, computed from the anchor. Moved: `ParameterTrack:103 -> :106`, `:117 -> :133`,
`:255 -> :278`, `:325 -> :348`.

E1 review LOW1 (lane e2 item A; measured: same grep on i8t/seq-core 9cbbcff + item A, 2026-12-05 ~05:00 CST):
still 14 lines (13 lines with 14 reads, 1 `nextTimeOnGrid`). Item A adds no beat read: every path that
ends a play routine records `resumeFloor` through `prEndRoutine` (`timeOf(cursor)`, from the anchor),
and the routine's bar-line exit when it cannot adopt records the bar it already holds (the grid value
from :138, no new read). Moved: `ParameterTrack:133 -> :138`, `:278 -> :287`, `:348 -> :357` (:106
stays). The table rows below are for 9cbbcff + item A.

## Reads that feed stored state (10 lines after E1: 9 lines with 10 reads, 1 `nextTimeOnGrid`)

| Site | What it stores | Why it is safe |
|---|---|---|
| `Classes/Core/Sequencing/I8TParameterTrack.sc:106` | `anchor`, the clock beat of step 0 of cycle 0 (`timeOf`, `locate`, resume) | `start` is `gridBeat(read, quantize)`: with quantize > 0 (play, resume, a go at a bar line) the read is replaced by whole bars x bar length when within 1e-6 of one. The anchor is `start - snapOffset(t)` (an offset a rounding error, 1e-9, from a step is that step's exact position, S24e). With quantize 0 (`go(t)` outside a bar lead) `gridBeat` returns the read unchanged: the anchor is the caller's logical beat minus `t`. A caller that is another track's trigger now has an exact event time (no drift since E1); an arbitrary user Routine's beat is taken as it is (its drift is why resume takes an event up to 1e-4 beats before the bar as due, `resumeLateWindow`, E1 review BLOCKER). Resume (`keepAnchor`) does not write the anchor at all. Pinned by S29b (mutant M6). |
| `Classes/Core/Sequencing/I8TParameterTrack.sc:138` | `anchor` after a bar-line restart (re-seq, speed change) | `gridBeat(..., timeSignature.beats)`. `waitUntil` only returns true within 1e-6 of a bar line, so this is always that bar (S23; S29a pins the snap, mutant M6). |
| `Classes/Core/Sequencing/I8TParameterTrack.sc:287` | `triggerErrorsFullBar`, the bar of the last "too many errors" warning | `.floor` of beat / bar, an integer. At worst one extra or one missing warning at a bar edge. |
| `Classes/Core/Sequencing/I8TSequencer.sc:128` | `lastTick`, the beat of the beat routine's last tick | `.round`. The beat routine plays at quant 1 and waits `1`, so it always stands for a whole beat. |
| `Classes/Core/Sequencing/I8TSequencer.sc:192` | `functionErrorsFullBar[function]`, as ParameterTrack:287 | Same as ParameterTrack:287. |
| `Classes/Core/Sequencing/I8TSequencer.sc:307` | the bar an `atNextBar` entry aims at (`entry[\bar]`, then `\due`) | `prBarAfter` (:329) returns whole bars x bar length (with the 1e-6 rule), so the stored value is on the grid. The read itself is not kept. |
| `Classes/Core/Sequencing/I8TSequencer.sc:383` (2 reads) | `panicNextTick`, the tick the beat routine would have run next | `lastTick + 1` (an integer, see :128) or `clock.beats.ceil` (an integer). The raw read is only compared (`< 1`). |
| `Classes/Core/Sequencing/I8TSequencer.sc:410` (`nextTimeOnGrid(1)`) | `beats`, the beat counter, plus the ticks missed while panicked | `nextTimeOnGrid` returns a whole beat. The difference is `.round.asInteger`. |
| `Classes/Harmony/I8THarmonyLive.sc:89` | `curBeats`, the beat of the last vertical chosen | Raw float, but only compared with a 0.001-beat tolerance ("has the logical time moved on"). No position is derived from it. |
| `Extensions/Looper/I8TLooper.sc:160` | `lastDuration`, the beat a recording started | Raw `TempoClock.default` beat. It is used at :124 (stopRecording) and :166 (Cmd-. frees the rec synth), each time as end minus start over tempo: a buffer length in seconds, where millisecond precision is enough. It reads `TempoClock.default`, not `main.clock` (Looper tempo-follow is open, audit Q6). |

## Local reads (4 lines after E1)

| Site | What it computes | Why it is safe |
|---|---|---|
| `Classes/Core/Sequencing/I8TParameterTrack.sc:357` | `now` inside the `waitUntil` loop: the bar-line test and the next wait to an absolute target (`timeOf`) | Compared with a 1e-6 tolerance. The wait is `min(target, nextBar) - now`, so the routine wakes at the target itself (`now + (target - now)` is exact for nearby doubles), and nothing carries to the next event. |
| `Classes/Core/Sequencing/I8TSequencer.sc:143` | `waitToNextBar`: the bar routine's wait to the next bar line | `+ 1e-6` before `floor`, so a read a hair before a bar does not wait a whole bar. |
| `Extensions/Looper/I8TLooper.sc:124` | `recDuration`, the recording length | See :160. |
| `Extensions/Looper/I8TLooper.sc:166` | `durations[nextLayer]` when Cmd-. frees the rec synth (its `onFree`): the length recorded up to then | Same as :124: end minus the :160 start over tempo, a buffer length in seconds, where millisecond precision is enough. Also `TempoClock.default`, not `main.clock`. |

## Rule

New code that keeps a beat for later (an origin, an anchor, a "started at") keeps the grid beat it
stands for when it has one: snap it (`ParameterTrack:gridBeat`, `.round` for whole beats) or take
it from the grid (`nextTimeOnGrid`, `prBarAfter`).

## Known limit: stored-origin drift (before E1)

A quantize-0 origin (`go(t)` from an arbitrary caller, e.g. another track's trigger) is the raw
caller beat. Its drift is not corrected; it is only tolerated, by the 1e-9 x |beat| window, when a
later resume measures positions from it. Two consequences: a drift wider than the window at small
beats is not covered, and at large beats the same window is wide enough to replay a real step
slightly in the past (E1/E4). The seq-core anchor design (plan E-steps) removes the drift at the
source, and the E1/E4 and tighter-window cases move to that lane. **E1 status:** track times no
longer drift, `waitTolerance` is gone, and `locate` takes an event within a fixed 1e-6 beats (not
scaled by the beat) as due. S24 and S25 pass unchanged on E1 (measured). **E1 review fix:** a quantize-0
anchor still carries a user caller's drift (a Routine with relative waits), so on resume only `locate`
takes an event up to 1e-4 beats before the resume bar as due (`ParameterTrack:resumeLateWindow`), never
one at or before the last event fired before the stop (`resumeFloor`); the track is silent since the
panic, so this cannot double a step (S27). History: w1c tried an ulp-scaled
window plus a snap of starts to the step grid; three rounds each exposed drift elsewhere, and the
coordinator backed it out (route B, 11-23).
