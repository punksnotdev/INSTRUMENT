# Feature plan: voices (C) and lanes (A) on one instrument

Status: **design for implementation.** Updated 2026-11-20
(wave 3, lane V0) from the 2026-11-14 plan, to encode Rodrigo's rulings R18 and R19.
V1–V8 take their recommended defaults (coordinator handoff 2026-11-14 §4 item 11) **[q]**.

Implemented **[m]** (`git log`, 2026-11-27):
- **C1** landed on main (`d270287`, `8c0ffff`).
- **C2** on `i8t/w3-voices-c2`, as in the C2 row below. Choices made there (R34 minimal safe default, **ASSUMED**):
  - `= nil` drops an override on a **voice** only (and the voice's last synth is `.set` back to the shared value).
    On the instrument itself `i.pad.cutoff = nil` / `amp = nil` keep main's behaviour (nothing happens),
    and `octave = nil` still resets to 4.
  - A voice's `fx`/`fx_` take `(pattern, test)` like `Sequenceable:fx` and pass `test` on. The parent's
    `I8TSynthInstrument:fx {|fx|}` takes one argument on main, so the parent still ignores `test`;
    making a synth instrument sequence `fx` patterns is outside the voices items. So no test can tell a dropped
    `test` apart from a passed one; `test_c2_voiceFxKeepsTestArgument` pins that `voice(1).fx(def, test)` /
    `fx_` store and send what `q.fx(def, test)` does on a plain instrument, for `test` = nil and `\test`
    (red when the voice does not forward; green when it drops `test`, as expected) **[m]**.
  - Pinned by `TestI8TVoices:test_c2_untouchedPlayerSendsWhatMainSends`: an instrument without voices
    (or with voices that never play) sends exactly the OSC main `578158c` sends for a fixed script.
- **C3** on `i8t/w3-voices-c2`: `play`/`stop`/`pause`/`go`/`clock_`/`setClock` on the instrument also reach
  its voices. `voices = n` below the count removes the top voices (stop, `removeNode`, unregister the track,
  one notice naming them); a later grow makes fresh voices without the old patterns.
  The sequenced case is in `TestI8TVoices` (`test_c3_*`), not in an `S22` case file. Choices (**ASSUMED**):
  - `i.play`/`i.stop` call every node, voices included, and the parent forwards to them as well: one `i.play`
    reaches a voice twice, once directly and once through its parent. The second call of such a pair is
    skipped only when it would change nothing: one direct and one parent call (two direct or two parent calls
    never pair), same selector, same logical time, no trigger in between, and the voice's track already where
    the call puts it (play: the track and all its parameter tracks playing; stop: none). The pair clears the
    mark. Without the skip, `i.play` would restart a running voice track on the next bar and `i.stop` would
    release a mono voice twice. Review MED-1 (8969e98): the first version marked by logical time only, so
    `main.play; p.pause; p.play` or `main.play; main.pause; main.play` at one time silenced every voice
    (a pause, or `i.pause`, which stops tracks without calling the nodes, did not clear the mark). Pinned by
    `test_c3_transportAtOneTimeAsPlain` (13 sequences, voices = a plain instrument) and
    `test_c3_skipOnlyDropsANoOp` (one case per condition; each goes red when that condition is removed) **[m]**.
  - Pinned by `TestI8TVoices:test_c3_untouchedTransportAsMain`: on an instrument without voices, `note`,
    `clock_`, `setClock`, `go`, `pause`, `play`, `stop`, `i.play`/`i.stop` and a mono `stop` leave the track
    state and the OSC count main `f1b482f` gives (golden captured on a `git archive f1b482f` tree, 2026-11-28) **[m]**.
  - `pad.play` reaches every voice, even one stopped by hand before (`pad.voice(2).stop; pad.play` plays
    voice 2). After Cmd-. (R51-B; coordinator call 11-28 on review finding p2c) a voice stopped or paused by
    hand while panicked stays stopped on the `i.play` that ends the panic, as a plain node does. That holds on
    the resume path (`resume` skips tracks stopped by hand while panicked) and on the fall-through (`i.stop`
    before or after Cmd-.), where the node loop plays the parent, which passes the play on. For the fall-through,
    `I8TMain:play` keeps its hand-stopped set in `prPanicHandStopped` during the node loop only, and
    `I8TSynthVoice:prFromParent` skips a voice in it. Before the fix, voice 2 played 5 notes in 2 bars where q
    played 0 **[m]**. It holds for that one `i.play`: a later `pad.play`, or `Cmd-.; i.stop; i.play`, plays the
    voice again, and a `pad.play` while panicked reaches it, as `q.play` plays q. Pinned by
    `test_p2c_handStoppedVoiceStaysStoppedAfterPanic` **[m]**.
  - A shrink touches a removed voice's key only if `main.nodes['pad.k']` is that voice or empty and the track
    `'pad.k'` is the voice's or absent: then it stops the voice, removes the node and unregisters the track.
    A node that took the key over (C4 will refuse such keys) keeps its node and its track, and keeps playing;
    only the voice's own mono synth is released. Review LOW 4 (8969e98): the first version called `v.stop`
    before that check, and `Sequencer:stopInstrument` looks the track up by name, so it stopped the other
    node's track. Pinned by `test_c3_shrinkLeavesAnotherNodesKey` **[m]**. A removed voice is stopped once
    (`removeNode` stops the node itself; `v.stop` only when there is no node), so a removed mono voice's synth
    gets one gate-0, not two (review LOW on c5cf3b2; `test_c3_shrinkReleasesMonoVoiceOnce`) **[m]**.
  - A removed voice's controller registration (`controllerManager.addInstrument`) is not removed.
    `I8TControllerManager:removeInstrument` compares the Symbol key with `-1`. That class is not a voices file.
- **C4** on `i8t/w3-voices-c2` (uncommitted at write time): a replaced instrument's voices leave the session with it.
  `I8TSynthPlayer:prDropVoices` removes every voice with C3's shrink code (ownership first, each voice stopped once)
  and returns the removed keys. `I8TMain` calls it in `prReplaceOtherKind` (R11: an instrument replaced by a group,
  and the members of a group replaced by an instrument) and in `prReplaceNodeType` (R15: synth player -> Proxy;
  name, channel and track are kept). It runs **before** the old instrument is stopped, so the stops have no voices
  to reach. The replace notice names the voices ("; its voices pad.1, pad.2 are removed with it"); without voices
  it is main's notice. `put` refuses a key with a `.` (one warning, nothing changes); a nil `put` (a lookup) is as
  on main. `voices`/`voices_`/`voice` on `I8TInstrument` (so on `Proxy`, `Looper`) warn and return an `I8TMissing`.
  This closes review LOW 3 (a replaced parent left `'pad.1'` in `nodes`). Choices (**ASSUMED**):
  - No `lane` stub yet: on `I8TInstrument` it would also shadow today's `i.x.lane` parameter proxy on synth players
    before A2 exists. A2 adds it.
  - The stubs warn on every call (one warning per call, R7), not once per instrument.
  - A voice whose key another node took over (only `addNode` can do that now) is dropped from the parent, and named
    in the notice, but the other node keeps the key, its track and its playing (as the C3 shrink).
  - Not covered by C4; fixed since by chores (d) (`1b814f0`, 2026-12-05) **[m]** (code read):
    - `I8TMain:free(node)` now drops the node's voices with it (C4's `prDropVoicesOf`: each stopped once, node and
      track gone). Before, `'pad.1'` stayed in `nodes` and `i.play` played it again.
    - A member that a group update leaves out is still only marked removed (`I8TInstrumentGroup:markRemoved`) and
      stays in `nodes` with its voices, but the voices now stay stopped: `I8TMain:prRemovedGroupMember` counts a voice
      as out while its parent is, so `i.play` and `restore` don't restart it. Putting the member back brings its
      voices back (**ASSUMED**, accepted by the coordinator; main keeps the member too).
    - Tests: `TestI8TVoices` `test_d_*`; red 20/10 → green 30/0 **[q]** (commit message of `1b814f0`).
  - Still not covered **[m]** (measured 2026-12-05, headless): `i.free(i.pad.voice(1))` takes `'pad.1'` out of
    `nodes`, but pad still lists it (`i.pad.voices` stays 3, `i.pad.voice(1)` returns the freed voice). Listed in
    `docs/audit-2026-11-14.md`, Known issues.
  Tests: `TestI8TVoices` `test_c4_*`; the "untouched == main" pin is `test_c4_untouchedReplaceAsMain` (golden from
  9efb787) **[m]**.

Provenance tags, used on every claim:
- **[m]** measured: I read the code or ran the command.
- **[i]** inferred: from the code or rulings, not run.
- **[q]** quoted: from the doc named.

Line numbers are **[m]** at `605d930`, the tree of this branch (`i8t/w3-voices`), read on 2026-11-20.
Where wave 1 moves or adds code, the line is given at that branch's head as `w1-api …:N`
(`384bd81`), `w1-seq …:N` (`e7c68dd`) or `w1-mixer …:N` (`9238c53`), read the same day.
Wave 1 and wave 2 are not merged into `i8t/audit-fixes` yet **[m]** (`git log i8t/audit-fixes` shows `605d930`).
So every item below is built on the integration head after those merges, not on `605d930`.

## Rulings encoded

Quoted from `prompts/open/HANDOFF-i8t-audit-fixes-2026-11-14.md` §2 **[q]**:

- **R18**: build both, **C first** (shared channel/FX), then A (lanes).
- **R19**:
  - lanes share the instrument's parameters, and a parameter set on a lane overrides the shared value;
  - lanes are poly-only at first;
  - lane syntax is `i.bass.lane(1).note(...)`;
  - C syntax is `i.pad.voices = 3`, and voices are addressed as `i.pad.voice(0)`.

R2 (plan only) is superseded by R18 **[q]**. Option B (several events per timeline slot) stays rejected.
The reasons are in the 2026-11-14 version of this file (`git show 605d930:docs/features/multichannel-voices.md`).

## What happens today

- One instrument has one `SequencerTrack`. It holds one `ParameterTrack` per parameter name, in
  `parameterTracks[parameter]` (`I8TSequencerTrack.sc:50`, created at `:75`) **[m]**.
- Each `ParameterTrack` runs one Routine over one timeline, `newSequenceInfo`, an `Order` keyed by beat.
  A second event at the same beat replaces the first (`I8TParameterTrack.sc:635-646`) **[m]**.
- The play routine calls `track.instrument.trigger(name, event)` with the plain parameter name
  (`I8TParameterTrack.sc:170`, `:177`) **[m]**.
- Sequencer tracks are keyed by the instrument's name (`I8TSequencer.sc:364-366`) **[m]**.
- An `I8TSynthPlayer` keeps one `synth_parameters` dictionary (`I8TSynthPlayer.sc:9`). In poly mode it makes a new
  synth per note (`:368-389`). In mono mode it reuses one synth (`:391-447`). Live parameter changes reach only the
  last synth made, in `synth` (`:601-603`, `:634-638`) **[m]**.
- The mixer gives each instrument one channel (`I8TMain.sc:279-281`, `I8TMixer.sc:172-190`).
  `I8TChannel:setInput` points the instrument's `group` at the channel's group and its `outbus` at the channel's
  `inbus` (`I8TChannel.sc:156-162`). Synths are created at the head of that group (`I8TSynthPlayer.sc:137-145`) **[m]**.
- A group (`i.g = [...]`) gives every member its own channel, connected to a group channel
  (`I8TMixer.sc:205-253`). `i.g.fx = x` sets a group FX on **each member's** channel (`I8TInstrumentGroup.sc:247-271`).
  So N members means N channels and N FX chains **[m]**.

## One rule for both features

**A voice or a lane shares the instrument's settings. Whatever you set on it overrides the shared value for it alone.**

- R19 states this rule for lanes **[q]**.
- Applying it to C voices is my recommendation (open question **V1**). The 2026-11-14 plan said voices would keep
  their own parameters. Under that reading, `i.pad.cutoff = 500` would change voice 0 only.

---

## C: voices (`i.pad.voices = 3`)

### Semantics

```supercollider
i.pad = \saw;
i.pad.voices = 3;                  // voice 0 is i.pad itself; voices 1 and 2 are new, silent, same synth
i.pad.voices;                      // -> 3
i.pad.voice(0).note("0:4");        // same as i.pad.note("0:4")
i.pad.voice(1).note("7 5 3 5");
i.pad.voice(2).note("12 . 14 .").x(2);

i.pad.fx = \reverb;                // ONE chain: every voice plays through pad's channel
i.pad.cutoff = 500;                // shared: every voice that has not overridden cutoff
i.pad.voice(1).cutoff = 900;       // override for voice 1 only
i.pad.voice(1).cutoff = nil;       // drop the override: back to the shared 500
i.pad.voice(2).octave = 5;         // override (octave, amp, key/scale and mode follow the same rule)

i.pad.stop;                        // transport on i.pad reaches all its voices
i.pad.voice(2).stop;               // one voice
i.pad = \fm;                       // every voice switches synth (the synth is instrument-wide)
i.pad.voices = 2;                  // voice 2 stops and is removed with a notice; its patterns are dropped
i.pad.voice(7).note("0");          // R7: one warning ("pad has 2 voices, 0..1"), a do-nothing stand-in
```

- Every voice is a full instrument line. It has its own `SequencerTrack`, so its own patterns, keys (`at`),
  repeats, transforms, `go`, `stop` and track speed. Its synths go into the instrument's channel **[i]**.
- Mono works per voice. Each voice owns its own mono synth (`synth` and `pressedKeys` are per instance,
  `I8TSynthPlayer.sc:11-17`) **[m]**. A mono voice that plays a second note only glides **its own** synth **[i]**.
  This is the one thing C does that A, being poly-only, will not.
- A new voice starts with no patterns, and it plays when the session plays.
- `voices = n` takes an integer from 1 to 16. Anything else posts a warning and changes nothing.
  The cap is my call; see open question V4.
- `i.pad.voice(k).fx = x`, `.send`, `.connect` act on the shared channel. That is the same as doing it on `i.pad`.
  It posts a one-line notice (open question V6).

### Classes and methods

| Where | Change |
|---|---|
| **new** `Classes/Core/Sequencing/I8TSynthVoice.sc` | `I8TSynthVoice : I8TSynthPlayer`. `var <parent`, `var <index`. It forwards `group`, `outbus` and `channel` to `parent`, and frees the Group its `I8TSynthInstrument` init makes (`I8TSynthInstrument.sc:23`). Settings it has not overridden resolve through `parent`: `octave` (left nil instead of `I8TInstrument.sc:29`'s 4), `mode`, `scale`/`resolvePitches` (parent's spec, then its own). `fx`/`fx_` post the notice and forward to `parent`. |
| `I8TSynthPlayer.sc` | New `var voiceList` (index 0 = this). New `voices` (count), `voices_ {|n|}` (create or remove), `voice {|k|}` (this, a voice, or R7 stand-in). `synthdef_` (`:106-117`) passes the synth on to every voice. `mode_` stays the accessor (`:7`); a voice overrides `mode`. `stop` (`:684-689`), plus `play`, `pause`, `go`, `clock_`, `setClock` reach the voices (new overrides calling super, then each voice). |
| `I8TSynthPlayer.sc` seams (read through `this.`, so a voice can redirect them) | `createSynth` uses `this.group` instead of var `group` (`:141`). Synth args use `this.outbus` (`:376`, `:412`, `:578`, `:709`). `playPitchEvent` uses `this.octave` (`:329`). A new `effectiveSynthParameters` replaces the direct `synth_parameters` reads in `playMidiNote` (`:353-362`), the `\trigger` branch (`:566-577`) and `getPolyGateBeats` (`:294-296`). `I8TSynthVoice` overrides it as `parent.effectiveSynthParameters ++ own overrides`. |
| `I8TSynthPlayer.sc` live updates | `set` (`:617-641`), `amp_` (`:658-669`) and the default trigger branch (`:590-606`) also `.set` the last synth of every voice that has not overridden that parameter. This extends today's "last synth only" behaviour (`:601-603`) and does not change it for voice 0. |
| `I8TInstrument.sc` (base of `Proxy` and `I8TSynthPlayer`) | Stubs `voices`, `voices_`, `voice`, `lane`. Each warns "voices/lanes: only synth instruments" once and returns an `I8TMissing` (R7). They live here and **not** on `Sequenceable`, so `InstrumentGroup` does not get them (see R8 below). |
| `I8TMain.sc` | Voice nodes are registered with `addNode(voice, key)` (`:307-333`). That gives them `nodes`, a sequencer track and controller registration, but no mixer channel, because `setupNode` (`:260-305`) is not called. Removal uses `removeNode` (`:335-338`) plus `sequencer.unregisterInstrument`. Replacements drop voices (see R11/R15). `put` refuses keys containing `.` (see track keys). |

Voice keys are `'pad.1'`, `'pad.2'`, … (open question V2). Voice 0 keeps the key `pad`.

Why voices are real `I8TSynthPlayer` nodes and not a group with a shared-channel flag **[i]**:
- `i.pad` is an instrument. Turning it into a group is an R11 replace, and R11 drops its patterns.
- A node in `main.nodes` gets `i.play`/`i.stop` (`I8TMain.sc:360-393`, `:577-591`), `clear`/`restore`
  snapshots (`:467-575`), `free`/`kill`, R10 panic and resume (every sequencer track, `w1-seq I8TSequencer.sc:300-325`)
  and the track display. None of that needs new code.

Why voices forward `group`/`outbus`/`channel` and keep no copy **[i]**:
- `pad.group` and `pad.outbus` are set again whenever pad's channel is set up again. That happens through
  `setInput`, `I8TChannel.sc:156-162`, when `mixer.addChannel` recreates a killed channel
  (`I8TMixer.sc:176-177`), after R32/R15, and after the R10 part-3 rebuild.
- Voices that read through `parent` follow every one of those without a hook.
- R10 part 3 (the ServerTree rebuild of groups and channel synths) is assigned to the mixer lane
  (`BRIEF-i8t-wave1-2026-11-15.md:30` **[q]**). It is **not** in `w1-mixer`, committed or uncommitted
  (`git grep -i ServerTree` finds nothing **[m]**). The rebuild must call `setInput` on the instrument again, or set
  its `group`/`outbus` the same way. Then voices are covered.

---

## A: lanes (`i.bass.lane(1).note(...)`)

### Semantics

```supercollider
i.bass = \sub;                       // poly
i.bass.note("0 3 7 3");              // lane 0, exactly as today
i.bass.lane(1).note("0:4");          // a held note under the line, same synth, same channel
i.bass.lane(2).note("12 . 10");      // 3 steps against 4: polymeter
i.bass.lane(1).note("0:4").x(2);     // transforms and repeat act on lane 1's pattern
i.bass.lane(1).at(1).note("5:4");    // pattern keys inside a lane chain as they do today

i.bass.cutoff = 600;                 // shared by every lane
i.bass.lane(1).cutoff = 300;         // lane 1 overrides it
i.bass.lane(1).cutoff.seq("300 900");// a parameter pattern on a lane writes lane 1's override only
i.bass.lane(1).cutoff = nil;         // drop the override
i.bass.lane(1).octave = 2;           // octave and amp can be overridden too

i.bass.lane(1).rm(\note);            // lane 1 only
i.bass.lane(1).stop; i.bass.lane(1).play;
i.bass.lane(0);                      // the instrument itself (open question V5)

i.bass.mode = \mono;
i.bass.lane(1).note("0");            // refused: warning "lanes are poly-only", nothing created (R19)
```

- A lane is a complete `ParameterTrack` per parameter. Each has its own routine and timeline, its own swap at the
  bar, shuffle, `go` and `rm`. Nothing in the timing engine changes; there are only more routines of the same kind **[i]**.
- `trigger` stays poly by construction: one synth per trigger (`I8TSynthPlayer.sc:578`) **[m]**. So
  `i.drum.lane(1).trigger("1 . . 1")` works.
- Track-level speed and `clock_` apply to every lane. `SequencerTrack:speed_` iterates `parameterTracks`
  (`I8TSequencerTrack.sc:147-152`) **[m]**, and lanes live in that dictionary (below).
  A per-lane clock is not in the first version.
- Key, scale and the synth are shared only in the first version. Only synth parameters, `amp` and `octave`
  can be overridden on a lane.

### Classes and methods

**Lane storage: composite keys in the existing dictionary.**
- Lane 0 stays under `\note`. Lane n > 0 is stored under `'note@n'` in the same `parameterTracks`.
- Every site that iterates `parameterTracks` then covers lanes with no change **[i]**. I found these by
  `git grep parameterTracks` on `605d930` and `w1-api` **[m]**:
  - `SequencerTrack` `play`/`stop`/`speed_`/`shuffle`/`go` (`I8TSequencerTrack.sc:59`, `:66`, `:149`, `:155`, `:162`);
  - `w1-api SequencerTrack resumeParameterTracks` (`:167-171`) and `w1-seq Sequencer panic` (`:308`);
  - `Sequenceable:go` (`w1-api I8TSequenceable.sc:336`);
  - `InstrumentGroup:speed` (`I8TInstrumentGroup.sc:211`);
  - `I8TSynth.sc:25`.
- Only keyed lookups need the composite key.

| Where | Change |
|---|---|
| `I8TSequencerTrack.sc` | `*laneKey {|parameter, lane|}`: `parameter` for lane 0 or nil, else `(parameter ++ "@" ++ lane).asSymbol`. `addPattern` (`:71-91`) takes a trailing `lane` arg, stores under `laneKey`, and builds `ParameterTrack.new(this, parameter, main, lane)` (`:75`). New `lanes` (the lane numbers in use) and `removeLane {|lane|}` (stop and remove that lane's tracks). |
| `I8TParameterTrack.sc` | `var <lane` (0 by default), set in `init` (`:42-61`, `w1-seq :43`). In `updateSequenceInfo`, at the copy (`:635`, `w1-seq :652`), `modifiedEvent[\lane] = lane` when lane > 0. Lane-0 events stay byte-for-byte as today. `eventName` (`:348-353`) and the warnings (`:204`, `:210`, `:243`, `:671`) name the lane. |
| `I8TSequencer.sc` | `addPattern` (`:282-326`, `w1-seq :366`) takes a trailing `lane` and passes it on. It prints `bass.note@1: 0`. `updateSequenceInfo`, `removePattern`, `clearPatterns` and `getPattern` (`:327-349`) get the composite key from the caller and stay as they are. Add a nil guard to `updateSequenceInfo` (`:330` has none). |
| `I8TSequenceable.sc` | `var currentLane`. `prSeq` (`:79-185`) gets a private sibling `prSeqIn {|lane, key, parameter, pattern, test|}`, which passes `lane` to `sequencer.addPattern` (`:159-166`). `seq` keeps calling it with lane 0 and `nextPatternKey`. `updateSequence` (`:538-543`, `w1-api :543`) uses `SequencerTrack.laneKey(currentParameter, currentLane)`. `currentParameter` stays the plain name because `transport` uses it as the pitch kind (`:531`). |
| **new** `Classes/Core/Sequencing/I8TLane.sc` | `I8TLane`: `var instrument, index, nextKey`. Its `seq`/`note`/`degree`/`chord`/`trigger`/`vol`/`pan` call `instrument.prSeqIn(index, nextKey, …)` and return the lane (open question V7). `at` keeps its own `nextKey`. The transforms (`speed`, `repeat`/`x`/`do`/`one`, `waitBefore`, `reverse`, `mirror*`, `pyramid`, `random`, `maybe`, `rotate`, `shift`, `lace`, `permute`, `transport`; `I8TSequenceable.sc:392-533`) forward to `instrument` and return the lane. `rm`/`patterns`/`sequence`/`stopParameter`/`stop`/`play` use the composite key. A `doesNotUnderstand` setter means a lane override (`= nil` drops it). The getter returns an `I8TParameterProxy(laneObject, \cutoff)` (`I8TParameterProxy.sc` is reused unchanged: it only calls `target.seq/set/rm/parameters/stopParameter/patterns/sequence`). |
| `I8TSynthPlayer.sc` | `lane {|n|}`: `this` for 0, a cached `I8TLane` for n > 0, and an R7 stand-in plus a warning for a non-integer or a negative. `var laneParameters` (lane -> IdentityDictionary) and `var laneSynths` (lane -> last synth). `effectiveSynthParameters {|lane|}` (the seam from C) = `synth_parameters ++ laneParameters[lane]`. In `trigger` (`:480-613`), `value[\lane]` picks the lane: the default branch (`:590-606`) writes `laneParameters[lane]` and `.set`s `laneSynths[lane]`. `playMidiNote`/`playPitchEvent` (`:326-477`) read the lane's octave and parameters. Mono with lane > 0: the note is dropped with one warning per lane (open question V3). `lane(n).seq` on a mono instrument is refused (`I8TFailedSeq`). |

The lane rides in the event, not in a third `trigger` argument. So `Proxy:trigger`
(`Classes/Core/Instruments/I8TProxy.sc:89`), `InstrumentGroup:trigger` (`I8TInstrumentGroup.sc:442`) and the test
spies keep their signatures **[m]** (signatures read). `I8TSynthPlayer:trigger` copies the event first (`:487`), so
the tag survives into `playPitchEvent`'s per-note copies (`:332`) **[m]**.

---

## Interactions

**R7 (do-nothing stand-in).**
- `voice(k)` out of range, `lane(-1)`, `lane(\x)`, and the stubs on `Proxy` all return `I8TMissing` after one
  warning. `I8TMissing` is in `w1-api I8TMain.sc:1753-1787` **[m]**.
- Chained calls (`.note(...).x(2)`) then do nothing and throw nothing **[i]**.
- The crash harness must stay at 0 THROW.

**R8 (reserved names).** `voices`, `voice` and `lane` become method names on `I8TInstrument` and its subclasses only.
- The `I8TMain` names are unchanged. R8 refuses a key only if `I8TMain` `respondsTo` it (`w1-api I8TMain.sc:878`) **[m]**.
  So `i.voices = [...]` as a **group name** stays legal. The harmony docs use it (`extSequenceableHarmony.sc:10-13`) **[m]**.
  C4's test pins this.
- On an instrument, `i.x.voices = n` used to reach `I8TNode:doesNotUnderstand` and set a synth control called `voices`
  (`I8TNode.sc:124-141`) **[m]**. Afterwards a SynthDef control named `voices`, `voice` or `lane` can only be set
  with `i.x.set(\voices, n)`.
  - No SynthDef under `Sounds/` has such a control. A grep finds only a comment in
    `Sounds/SynthDefs/Manual/Organ/organ_tonewheel{0,1}.scd:5` **[m]**.
- On a NodeProxy instrument (`i.z = Proxy(~z)`) the C4 stubs on `I8TInstrument` also shadow the Proxy's control sugar
  (`Proxy:doesNotUnderstand`): `i.z.voices = 2` used to set a NodeProxy control named `voices`, and `i.z.voices`
  returned its parameter proxy. Now `voices`, `voices = n` and `voice(k)` warn and return an `I8TMissing`
  (`test_c4_proxyVoicesStub`). Ruling (coordinator, 11-28): keep the warning; they are reserved names under R8. Such a
  control is still set with `i.z.set(\voices, 2)` **[m]** (measured 2026-12-05, headless: `voices = 2` warns and leaves
  the control at 1; `set(\voices, 2)` sets it to 2).
- `InstrumentGroup` does **not** get the methods, so members named `voice` or `lane` stay reachable.
  `i.g.voices = 3` falls to R12's "anything else broadcasts", via `item.perform(key, value)`
  (`w1-api I8TInstrumentGroup.sc:413-417`) **[m]**. Every member then gets 3 voices **[i]**.
  `i.g.lane(1)` warns "group has no member lane" (`w1-api :421-425`) **[m]**. See open question V8.
- Keys containing `.` are refused in `put`, so no user instrument can take a voice key.

**R10 (Cmd-.).**
- Voice tracks are ordinary sequencer tracks. Lanes are entries in `parameterTracks`. Both are stopped by `panic`,
  held, and restarted by `resume` (`w1-seq I8TSequencer.sc:300-330`). A lane that gets its first pattern while panicked
  goes through `prHoldForResume` on main today (`I8TSequencerTrack.sc:83-89` at main `25e98a1`) **[m]** (code read).
  `i8t/w1b-api` removes that method (R31d: a pattern seq'd while panicked plays at once), so once it lands the lane
  plays at once too **[quoted: AUDIT-i8t-scheduling-2026-11-21.md L8]**. Re-read this bullet after that land.
- Voices read `group`/`outbus` through `parent`, so they follow the part-3 rebuild once it sets pad's channel up again
  (see C). That rebuild does not exist yet **[m]**.
- Mono voices: `stop` releases the mono synth (`I8TSynthPlayer.sc:685-687`) **[m]**. After Cmd-. the server has
  freed it anyway **[i]**.

**Sequencer timing (inherited).** Voices and lanes run on the ordinary sequencer, so they inherit its open timing
defects from `prompts/open/AUDIT-i8t-scheduling-2026-11-21.md` **[quoted]**:
- H1: a parameter step lands one step late against the note on the same beat (each parameter is its own routine).
  Every voice track has it, and every lane override (`lane(1).cutoff.seq(...)`) is one more racing routine.
- M4 / M5: gate length ignores the track speed (`clock =`, group `speed`), and a parameter pattern added after
  `group.speed(n)` runs at speed 1.
  A voice track `'pad.k'` also misses group speed: `InstrumentGroup:speed` walks only the members' own tracks (audit L8) **[i]**.
- These are fixed by the R42 / R43 sequencer lane (`prompts/open/PLAN-i8t-sequencer-core-2026-11-21.md`), not by
  the voices items. Voices tests must not pin the current late / wrong-length timing.

**R11 / R15 (replace).**
- R11, `i.pad = [..]` over an instrument with voices: `prReplaceOtherKind` (`w1-api I8TMain.sc:1075-1104`) stops the
  old one, kills its channel (R32) and `nodes.removeAt(key)` **[m]**. Without a change, voices `'pad.1'…` would stay in
  `nodes` and the sequencer, writing into a freed bus. C4 adds `old.prDropVoices` there: stop, unregister, remove,
  with one notice. Lanes need nothing: R11 gives the new item a fresh track (`:1099-1100`) **[m]**, so lanes go with
  the old track, as R11 says patterns are not carried.
- R15, synth player to Proxy (`prReplaceNodeType`, `w1-api I8TMain.sc:322-333`): the track is carried **[m]**. Voices
  are dropped (a Proxy has none). Lanes > 0 are removed with a notice (`SequencerTrack:removeLane`), because a Proxy
  would play them as plain notes **[i]**. Proxy to synth player: nothing to drop.
- `i.pad = \other` (same type, `prSynthPlayerFor`, `I8TMain.sc:1105-1114`) only calls `synthdef_` **[m]**. Voices
  follow through C1's `synthdef_`. Lanes are untouched.
- A sequenced `\synthdef` pattern sets the var directly (`I8TSynthPlayer.sc:519-527`) **[m]**. C1 routes it through
  `synthdef_`, so voices follow it too.

**R17 (routing: one channel per instrument).**
- Voices and lanes add **no** channel. All their synths are created at the head of the instrument's channel group,
  writing to its `inbus`. The channel's `inSynth` reads that bus at the tail of the same group
  (`I8TChannel.sc:46-51`, `:72-79`) **[m]**. So order and FX are the instrument's **[i]**.
- With wave 1's routing (`outbus` = mixer bus, group and fx channels before the master; `w1-mixer I8TChannel.sc`
  `outbus = outbus_`, `I8TMixer.sc` `ParGroup.before(masterGroup)`) **[m]**, nothing changes for voices.
- A voice instrument inside a group is routed through the member's channel, then the group channel **[i]**.

**Sequencer track keys.**
- Voices: one track per voice, keyed `'pad.k'` (`Sequencer:trackKey` uses `name`, `I8TSequencer.sc:364-366`) **[m]**.
  Do not use `pad_k`. Group members are already named `group_key` (`I8TMain.sc:1439`) **[m]**, so `pad_1` would
  collide after an R11 swap between `i.pad = \saw` and `i.pad = [..]` **[i]**.
- Lanes: no new sequencer track. Keys `'note@n'` live inside the instrument's `SequencerTrack`.
- The highlight `stepAction` hook (wave 2, `PLAN-i8t-pattern-highlight-2026-11-20.md` §3.1) passes
  `(track.name, name, event, error)` **[q]**. Voices appear as track `'pad.1'`. Lanes appear as `event[\lane]`
  (nil for lane 0), so the highlight registry must key on it. The plan expected "a third name" **[q]**, and this is it.
- Harmony reads `parameterTracks[\note]`/`[\degree]` (`I8THarmony.sc:411-414`) **[m]**: lane 0 only.
  Writing harmony output to voices or lanes is a later step.

**Wave-2 code these items sit on.**
- The play-time `?`/`|` resolver is `I8TStepResolver` (R24, d45681e). `I8TSynthPlayer:trigger` and `Proxy:trigger` call `resolveEvent` once per play, and the old `doOperation`/`doValue` methods are gone **[m]** (grep).
- The highlight hook and L5's dead code (`calculateSyncOffset`, `totalBeats`) are in `I8TParameterTrack.sc` **[m]** (grep).
- So C1–C3 wait for L4, and A1 waits for L5 and the hook.

---

## Test plan

Everything is headless on a fake server. Nothing touches localhost:57110.
- Unit tests: `TestI8TSynthPlayerFixes`-style. The fake server's `NetAddr` is `I8TTestTrapAddr`
  (`Tests/Core/Instruments/I8TTestTrapAddr.sc`), with helpers `sNews`, `nSets`, `gateOffs`.
  Mixer checks use `I8TMixerTestEnv`/`I8TMixerTestTrapAddr` (`gNews`, `sNews`, `freedIDs`) **[m]**.
- Sequencer timing: case files `Tests/Core/Sequencing/cases/S2x_*.scd` with `I8TSeqTestSpy`. The spy needs one
  addition: log `event[\lane]`. Cases are found by glob (`runSequencerTests.scd:60`) **[m]**.
- New unit classes go into `Tests/runAllHeadless.scd`'s list. Its "unlisted" check fails on a forgotten one (`:71-73`) **[m]**.
- Run as `flock /home/furenku/orca/workspaces/INSTRUMENT/.sclang.lock env QT_QPA_PLATFORM=offscreen timeout 900 sclang -l <conf> Tests/runAllHeadless.scd`.
  Also run the crash harness (`Tests/Integration/runCrashHarness.sh <conf> <out.tsv>`; it takes the same lock itself, so it needs no `flock` wrapper) and `TestI8TTryInvariant` (no new `try`; catch through `I8TGuard`).
- Most checks call `trigger(\note, (val: "0", duration: 1, amplitude: 0.5))` directly, so the OSC is deterministic.
  One sequenced case per feature checks timing.

What each test captures. "Fails today" is **[i]**, from the dispatch path read; it is shown failing in each item's
commit before the fix.

| Item | Test (fails without the fix) | OSC / state checked |
|---|---|---|
| C1 | `i.pad.voices = 3; i.pad.voice(1).trigger(\note, ev)` makes a synth in pad's channel. Fails today: `voice(1)` is an `I8TParameterProxy` and `.trigger` returns nil, so there is no `s_new`. | One `/s_new` of pad's def, add action 0 (head), target = `pad.channel.getchannelGroup.nodeID`, `\out` = `pad.channel.inbus.index`. **No** new `/g_new` and no new `audioBus` `/s_new` after `voices = 3`, so no channel was made. `main.sequencer.sequencerTracks` has `'pad.1'`, `'pad.2'`. `i.pad = \other` changes the def name in voice 1's next `/s_new`. |
| C2 | `i.pad.cutoff = 500; i.pad.voice(1).cutoff = 900`. Voice 1's `/s_new` has `cutoff 900`, voice 0 and 2 have `500`. `= nil` restores 500. Fails today: voice 1 has no parent, so its args lack `cutoff`. | `/s_new` args. `/n_set cutoff` goes to the last node of voices 0 and 2 only. With `mode = \mono` on voices 0 and 1, `/n_set freq` goes to two distinct node IDs. |
| C3 | `i.pad.stop` stops all voices' tracks. `voices = 3` then `voices = 1` removes `'pad.1'`/`'pad.2'` from `nodes` and the sequencer. Fails today: `stop` touches pad's track only. | Sequenced case: no `/s_new` from voice 1 after `stop` or after the shrink. `sequencerTracks` keys. |
| C4 | (1) R11: `i.pad = [\a, \b]` after voices leaves no `'pad.*'` node or track. (2) `put('pad.1', \saw)` is refused. (3) `i.voices = [\a, \b]` (group name) is still accepted. (4) `i.p = <NodeProxy>; i.p.voices = 2` warns and the stand-in absorbs `.voice(1).note("0")`. Fails today: (1) leaves voice nodes behind, (2) is accepted. | `nodes`, `sequencerTracks`, `lastWarning`. No `/s_new` from `'pad.1'` after the replace. 0 THROW. |
| A1 | `sequencer.addPattern(\bass, \note, 0, pat, nil, nil, 1)` next to a lane-0 pattern: two ParameterTracks, `\note` and `'note@1'`. A spy at the same beat logs both events, lane 1 tagged. `panic` then `resume`, `go`, `speed_` reach both. Fails today: `addPattern` has no lane arg, so the second call replaces key 0 in the one timeline. | Spy log `[beat, \note, val, lane]`. `parameterTracks.keys`. `panicTracks` includes the lane track. |
| A2 | `i.bass.lane(1).note("0:4")` next to `i.bass.note("0 3 7 3")`. `.reverse` and `.x(2)` on the lane change only `'note@1'`'s sequence. `lane(1).at(1)` adds key 1 in the lane. On `mode = \mono`, `lane(1).note` returns `I8TFailedSeq` and creates no track. Fails today: `lane` is a parameter proxy, so nothing is created. | Beat 0: two `/s_new` in bundles with the same timestamp (poly overlap). `sequence` of each key. |
| A3 | `i.bass.cutoff = 600; i.bass.lane(1).cutoff = 300`: lane 1's notes have `cutoff 300`, lane 0's `600`. `lane(1).cutoff.seq("300 900")` changes only lane 1's notes. `lane(1).octave = 2` changes only lane 1's `freq`/`note`. Switching to mono drops lane 1's notes with one warning. Fails today: no lane parameters exist. | `/s_new` args per lane (tagged through the test's own events). `/n_set` goes to the lane's last node only. Warning count. |
| A4 | `lane(1).rm(\note)` and `.stop` leave lane 0 playing. R15: replacing with a Proxy removes lanes > 0 with a notice and keeps lane 0's patterns. R11: the new item has no lanes. Fails today: no lane `rm`; R15 carries lane tracks to the Proxy. | `parameterTracks.keys` before and after. `/s_new` count from lane 0 is unchanged. `lastWarning`. |

## Items, in order (one commit each, each with its fail-without-fix test)

Sizes are **[i]**: estimates from reading the code, not measured.

| # | What | Files (only these) | Waits for |
|---|---|---|---|
| **C1** | `I8TSynthVoice`. `voices`/`voices_`/`voice` on `I8TSynthPlayer`. Seams `this.group`/`this.outbus`/`this.octave`. Voices registered by `addNode` under `'pad.k'`. The synth (`synthdef_`, sequenced `\synthdef`) is shared. ~150 lines. | new `Classes/Core/Sequencing/I8TSynthVoice.sc`; `Classes/Core/Sequencing/I8TSynthPlayer.sc`; new `Tests/Core/Instruments/TestI8TVoices.sc`; `Tests/Core/Instruments/runSynthTests.scd` (class list, `:11`) | wave 1 merged (it uses `I8TMissing`); L4 merged (`I8TSynthPlayer.sc`) |
| **C2** | `effectiveSynthParameters` and per-voice overrides (parameters, `amp`, `octave`, scale, `mode`). Live `.set` fan-out to voices. ~80 lines. | `I8TSynthPlayer.sc`; `I8TSynthVoice.sc`; `TestI8TVoices.sc` | C1 |
| **C3** | Transport (`stop`/`play`/`pause`/`go`/`clock_`/`setClock`) reaches the voices. Shrinking with `voices = n` (stop, `removeNode`, unregister, notice). ~60 lines. | `I8TSynthPlayer.sc`; `I8TSynthVoice.sc`; `TestI8TVoices.sc`; new `Tests/Core/Sequencing/cases/S22_voices.scd` | C2 |
| **C4** | `prDropVoices` called from `prReplaceOtherKind` (R11) and `prReplaceNodeType` (R15). `put` refuses keys with `.`. Stubs on `I8TInstrument` for `Proxy`. ~50 lines. | `Classes/Core/I8TMain.sc`; `Classes/Core/Sequencing/I8TInstrument.sc`; `I8TSynthPlayer.sc` (`prDropVoices`); `TestI8TVoices.sc`; `Tests/runAllHeadless.scd` only if C4's tests need `I8TUnitTest.main` | C3; wave 1 merged (`I8TMain.sc`) |
| **A1** | Lane keys in the engine: `SequencerTrack.laneKey`, the `lane` arg on `addPattern` (Sequencer and SequencerTrack), `ParameterTrack.lane`, event tag, names in warnings, the `updateSequenceInfo` nil guard, `removeLane`. ~70 lines. | `Classes/Core/Sequencing/I8TSequencerTrack.sc`; `I8TParameterTrack.sc`; `I8TSequencer.sc`; `Tests/Core/Sequencing/I8TSeqTestSpy.sc` (log the lane); new `Tests/Core/Sequencing/cases/S23_lanes.scd` | wave 1 (`w1-seq`); highlight `stepAction` hook and L5 dead code (both in `I8TParameterTrack.sc`) |
| **A2** | `lane(n)` syntax: `I8TLane`, `Sequenceable.prSeqIn`/`currentLane`/`updateSequence`, `I8TSynthPlayer.lane`, poly-only refusal. ~120 lines. | new `Classes/Core/Sequencing/I8TLane.sc`; `Classes/Core/Sequencing/I8TSequenceable.sc`; `I8TSynthPlayer.sc`; new `Tests/Core/Instruments/TestI8TLanes.sc`; `runSynthTests.scd`; `S23_lanes.scd` | A1; C4 (`I8TSynthPlayer.sc`) |
| **A3** | Lane parameters: `laneParameters`/`laneSynths`, `trigger` by `value[\lane]`, lane octave and `amp`. Lane setters and parameter proxies in `I8TLane`. Mono drop and warning. ~90 lines. | `I8TSynthPlayer.sc`; `I8TLane.sc`; `TestI8TLanes.sc` | A2 |
| **A4** | Lane `rm`/`stop`/`play`/`patterns`/`sequence`/`stopParameter`. R15 removes lanes > 0 on a Proxy swap. ~50 lines. | `I8TLane.sc`; `I8TMain.sc` (`prReplaceNodeType`); `TestI8TLanes.sc` | A3 |
| **D** | User docs: README section and this file's status. | `README.md`; `docs/features/multichannel-voices.md` | A4 |

Collisions, for scheduling **[i]**:
- C1–C3 and A2–A3 share `I8TSynthPlayer.sc` with L4. A1 shares `I8TParameterTrack.sc` with L5 and the highlight hook.
- C4 and A4 share `I8TMain.sc`, and A2 `I8TSequenceable.sc`, with wave-1 L1. Those wait for the merges above.
- Inside wave 3, C1–C4 and A1 touch disjoint files. A1 can run **in parallel with C1–C3**.
- The R13 tokenizer (`I8TParser.sc`, `I8TPattern.sc`) is disjoint from every item here. So for Q26, running it in
  parallel with voices C does not collide by file.
- A2 onward is serial after C4, because they share `I8TSynthPlayer.sc`.

Observation, not a reopening of R18 **[i]**: once A exists, what is left that only C does is a mono line per voice,
and a clock, `go` and `stop` per line. Shared FX and one name are covered by both.

## Open questions for Rodrigo

Each has a default that the worker takes if there is no answer (the R34 rule: minimal safe version, logged).

- **V1. C voices and parameters.**
  (a) Shared plus per-voice override, the same rule as lanes. · (b) Every voice keeps its own copy, as the
  2026-11-14 plan said. · (c) Copies, but a set on `i.pad` is broadcast to all voices.
  **Rec (a):** one rule for both features. `i.pad.cutoff` then means the same thing with or without voices.
- **V2. Voice key.**
  (a) `'pad.1'`, and `put` refuses `.` in names. · (b) `pad_1`, which collides with group member names after an
  R11 swap. · (c) Not in `main.nodes`, with pad forwarding all transport. That is more code, and it misses
  `clear`/`restore` for free.
  **Rec (a).**
- **V3. Mono after lanes exist** (`i.bass.mode = \mono` with a lane 1).
  (a) Lane 1's notes are dropped with one warning; back to poly, they sound again. · (b) Lanes play through the one
  mono synth. · (c) Refuse the mode change while lanes have patterns.
  **Rec (a):** it keeps R19's poly-only rule, and the patterns are not lost.
- **V4. Voice cap.** (a) 1–16, warn otherwise · (b) no cap.
  **Rec (a):** 16 is my number (inferred), not measured. It stops a typo like `voices = 300` from making 299
  players and tracks.
- **V5. `lane(0)`.** (a) The instrument itself, so overrides on lane 0 are the shared values. · (b) Lane 0 has its
  own override layer like the others.
  **Rec (a):** "lane 0 is what exists today", and it needs no new state.
- **V6. `i.pad.voice(1).fx = x`.** (a) Change the shared chain with a one-line notice. · (b) Refuse.
  · (c) Silently change it.
  **Rec (a):** one channel per instrument (R17), and the notice says so.
- **V7. What `i.bass.lane(1).note(...)` returns.** (a) The lane, so `.x(2)`, `.cutoff = 300` and `.rm` chain on the
  lane. · (b) The instrument, as `seq` does today; then `.cutoff = 300` after it would set the shared value.
  **Rec (a).**
- **V8. Groups.** `i.g.voices = 3` already broadcasts to every member under R12 (inferred from `w1-api`).
  (a) Keep that; `i.g.lane(n)` is not in the first version. · (b) Add `InstrumentGroup:lane` now. That reserves the
  member name `lane` (R8).
  **Rec (a).**
