# Feature plan: parallel voices ("lanes") on one instrument

Status: **plan only, nothing implemented.** Written 2026-11-14 to decide whether
this is a good idea at all, or whether to keep one line per instrument.

## What happens today

```
instrument ── SequencerTrack ── ParameterTrack(\note)    ── 1 Routine, 1 timeline
                              ├─ ParameterTrack(\trigger) ── 1 Routine, 1 timeline
                              └─ ParameterTrack(\amp) ...
```

- One instrument has one `SequencerTrack`. It holds one `ParameterTrack` per
  parameter name (`I8TSequencerTrack.sc`, `parameterTracks[parameter]`).
- Each `ParameterTrack` runs **one Routine** that walks **one timeline**
  (`newSequenceInfo`, an `Order` keyed by beat position).
- Because the key is the beat position, **a timeline can hold only one event
  per moment**. A second event at the same beat replaces the first
  (`newSequenceInfo[eventMoment] = modifiedEvent` in `updateSequenceInfo`).
- `i.bass.at(1).note(...)` does not add a parallel line. Keys 0, 1, 2… are
  played **one after another** as a chain.
- Simultaneous notes exist only inside one event: chords (`C(...)`, `"0,4,7"`,
  roman numerals). All notes of a chord share one start time and one duration.
  This is the "step-by-step parser with exception methods for chords" noted in
  `docs/HANDOFF.md`.
- Truly independent lines need separate instruments, usually an
  `InstrumentGroup` (`i.voices = [...]`). Each member has its own synth
  player, its own mixer channel and its own FX chain.

So the answer to "is it a single item per instrument?" is: yes, one line per
parameter per instrument.

## What is missing

Two lines on the **same sound** that differ in rhythm or length:

- a held bass note under a moving line, on one synth and one channel;
- a 3-step line against a 4-step line (polymeter) on one instrument;
- two hands of a keyboard part through the same FX chain;
- counterpoint or `voicelead` output played by one instrument instead of a
  group of four.

A group can do all of these today, at the price of N channels, N FX chains and
N names to manage.

## Three ways to do it

### A. Lanes: several ParameterTracks per parameter (recommended if we do it)

```
instrument ── SequencerTrack ── ParameterTrack(\note, lane 0) ── Routine
                              ├─ ParameterTrack(\note, lane 1) ── Routine
                              └─ ParameterTrack(\amp,  lane 0) ── Routine
```

- `parameterTracks` is keyed by `(parameter, lane)` instead of `parameter`.
  Lane 0 is what exists today, so old code behaves the same.
- Every lane is a complete `ParameterTrack`: its own patterns, speed, repeat,
  shuffle, bar-quantized swap, `rm`, `clear`, `go`. Nothing in the timing
  engine changes; there are just more of the same routine.
- The lane calls `instrument.trigger(\note, event)` with the plain parameter
  name. In poly mode `I8TSynthPlayer` already makes one synth per note, so two
  lanes simply overlap.
- Possible syntax (to be chosen):

  ```supercollider
  i.bass.lane(1).note("0  . . 7");      // explicit lane
  i.bass.note("0 3 7 3", "0:4");        // one string per lane
  i.bass.note(["0 3 7 3", "0:4"]);      // clashes with today's array meaning
  i.bass.lane(1).rm(\note);  i.bass.lane(1).speed(2);
  ```

- Cost: mostly bookkeeping in `SequencerTrack`, `Sequenceable` (a "current
  lane" like today's `nextPatternKey`), `rm`/`clear`/`stop`/`patterns`, and the
  parameter proxy. Estimated at a few hundred lines. This estimate is
  **inferred** from reading the code, not measured.

### B. One timeline, several events per moment

- Keep one Routine per parameter; make each timeline slot a list of events.
- Simultaneous events go out in one bundle, which is the tightest option.
- But lanes of different lengths have to be unrolled to a common length
  (3 against 4 becomes 12 steps; 7 against 16 becomes 112). Swapping one lane
  rebuilds the merged timeline, so per-lane swap, speed, shuffle and `rm` all
  become special cases.
- It rewrites the part of the system that was just made correct
  (`0afd182`, bar-quantized swap). Not recommended.

### C. No new engine: make groups cheaper

- Keep one line per instrument. Add a helper that builds a group of N copies
  of one synth sharing **one** mixer channel and FX chain:

  ```supercollider
  i.pad = \saw ! 3;          // or  i.pad.voices = 3
  i.pad[0].note("0:4");  i.pad[1].note("7 5 3 5");
  i.pad.fx = \reverb;        // one chain
  ```

- Harmony (`counterpoint`, `voicelead`) already targets groups.
- Each voice keeps its own parameters, which is sometimes what you want
  (different `cutoff` per voice) and sometimes not.
- Smallest change. The work is in the mixer (shared channel for a group), not
  in the sequencer.

## Things that must be decided before A is built

1. **Mono mode.** A mono instrument has one synth. Two note lanes would fight
   over it. Options: lanes are poly-only; or each lane owns its own mono synth
   (then it is really option C).
2. **Parameter lanes.** `\amp`, `\cutoff` and the rest are stored once per
   instrument (`synth_parameters`). A parameter pattern in lane 1 changes the
   sound of lane 0 too. Either lanes only exist for `note`/`degree`/`chord`/
   `trigger`, or parameters become per-lane, which is a larger change in
   `I8TSynthPlayer`.
3. **Array syntax.** `seq` already treats an array of arrays as "one pattern
   per group member" (`I8TSequenceable.sc`, the `subarrays` branch). Lanes need
   syntax that does not collide with it.
4. **Chords.** Chords stay as they are. Lanes are for different rhythms;
   chords are for same-rhythm stacks.
5. **Proxy instruments.** A `Proxy` wraps one NodeProxy with fixed controls,
   so lanes there only make sense for a `\notes` array control. Probably out
   of scope for a first version.
6. **Harmony.** `voicelead`/`counterpoint` could write one voice per lane on a
   single instrument. Nice, but a second step.
7. **Group forwarding.** `i.group.lane(1).note(...)` must forward the lane to
   children.

## Recommendation

- Start with **C** if the real need is "several lines through one channel and
  FX chain". It is the smallest change and leaves the sequencer alone.
- Choose **A** if the need is "one instrument, one name, several rhythms",
  and accept the first version as poly-only with lanes limited to pitch and
  trigger parameters.
- Do not do **B**.
- Either way the rule "one Routine walks one timeline" stays. A adds more
  routines of the same kind; it does not make any routine more complex. That
  is the sense in which we keep the current single thread per line.

## Open questions for Rodrigo

1. Which need is it: shared channel/FX (C), or one name with several rhythms (A)?
2. Should lanes share parameters (`amp`, `cutoff`), or have their own?
3. Is poly-only acceptable for a first version?
4. Preferred syntax: `i.bass.lane(1).note(...)`, `i.bass.note("…", "…")`, or
   something else?
