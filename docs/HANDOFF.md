# INSTRUMENT — Handoff (2026-11-09)

State of the work from the 2026-11-05 → 11-09 session, for review and for
whoever picks it up next. All of it is committed on `main`.

## Status at a glance

| Area | Commit | State |
|---|---|---|
| Proxy chord crash, chords → `notes` control | `e8d627a` | Done; checked without a server |
| Pattern re-assignment waits for the next bar | `0afd182` | Done; timing harness + unit tests |
| `I8TChord` inversions and voicings | `c2d1a21` | Done; 875 assertions |
| Harmony module (counterpoint, voicelead, harmonize) | `6c38304` | Done; 433 tests; **not tried live** |
| Scale/key module, `.degree`, roman numerals | `bdb7475` | Done; 187 tests; **not tried live; review pending** |

None of this has been played on a real server yet. All tests ran headless,
with no server (see "Testing rules").

## 1. Proxy note/chord fixes (`e8d627a`)

- `i.x.note([C(0,\m), ...])` crashed with `'&&' not understood` on Array.
- Chords now go through `Proxy:setChord`. It targets `\notes`, or a `\note`
  control that is an array, repeating chord notes to fill the control's size,
  and also sets `\freqs` if it exists. Proxies with only a single `note`/`freq`
  get the chord's root.
- A proxy is not routed to the output by `i.play`. Run `~y.play` yourself.
  `Proxy(...)` prints "input not a nodeproxy" twice even when it works; this is
  harmless noise.

## 2. Bar-quantized re-assignment (`0afd182`)

- Re-running `i.x.seq(...).speed(n)` now switches on the **next bar line**.
  Before, it switched at the end of the routine's own cycle, which was
  mid-bar for patterns that aren't whole bars, and could hit twice.
- `ParameterTrack` keeps an active snapshot. `waitOrRestart` adopts new data
  only on a bar line. `applyPendingRestarts` was removed from `I8TSequencer`.
- Also fixed: `go(time)` started one step late.
- `clear`/`rm` now play on until the next bar. A re-run restarts that
  parameter track from step 0 at the next bar.

## 3. Chords (`c2d1a21`)

- There is now one `voicings` table and a generic `*invert`: inversion n puts
  member n in the bass, output is ascending, and chords stay 4 notes wide.
- Fixed: `\Mmaj7` 3rd inversion, `\mmaj7` inversions, doubled octaves in
  triad inversions, `\sus4` (now `[0,5,7,12]`), and chordarray inversions.
- The 9th chords were shifted one slot and are fixed. `\m9` used to play
  major + b9. Old patches that use `\M9m`/`\m9`/`\m9m` will sound different.
- `\M7` = dominant 7th without the 5th (kept as it was).

## 4. Harmony module (`6c38304`)

The old `I8THarmony.generateVoicings` was effectively random: its parallel
guard could never fire. It is **deleted** and replaced. Files are in
`Classes/Harmony/`.

```supercollider
i.alto.counterpoint(i.cantus);                  // counterpoint to a playing track
i.voices.counterpoint("D F E D G F A G F E D"); // group: first member = melody
i.voices.voicelead([C(0,\m), C(5,\m,1), C(7,\M7), C(0,\m)]);
i.voices.harmonize("E D C D E E E", key: "C");
i.voices.counterpoint(length: 10, scale: \phrygian);   // generate the cantus too
i.voices.counterpoint("D F E D ...", mode: \live);     // notes chosen while playing
i.voices.harmony.next; i.voices.harmony.recall(-1); i.voices.harmony.history;
I8THarmony.check([[2,5,4,2],[9,12,11,9]]);             // public rule checker
// options: rules: (parallelFifths: false), strictness: 0..1, seed:, cantus: \above,
//          ranges:, voices: 2..4, scale:, key:, ficta:
```

- Phrase mode searches for a solution under strict rules. Every rule can be
  overridden (`false`/`\soft`/`\hard`/weight). If there is no solution, it
  relaxes rules, warns, and returns the best attempt.
- Live mode picks notes from rule-weighted chances at play time and can't look
  ahead. About 92–95% of steps are clean.
- Group voices are assigned in **alphabetical order of member names**, so use
  `v1..v4`.
- `C()` inversion now defaults to `nil`, which lets voicelead choose freely.
  `.chord` output is unchanged.
- Not done: species 2–5, 7th chords in harmonize, more than 4 voices, and live
  mode through a real Proxy/SynthPlayer.
- Tests: `QT_QPA_PLATFORM=offscreen timeout 300 sclang Tests/Harmony/runHarmonyTests.scd`

## 5. Scale/key module (`bdb7475`)

New classes are `I8TScale` and `I8TConductor`, in `Classes/Core/Music/`.

```supercollider
i.key = 'Dm';  i.key = 'D dorian';  i.scale = \phrygian;  i.key = nil;  // nil = C
i.key = 'D';  i.bass.note("0 4 7");      // D F# A: numbers move with the key
              i.bass.note("C Eb G");     // names stay absolute
i.bass.degree("0 2 4 7");  i.bass.degree("-1 2b 3# 14");  i.bass.degree("0,2,4  3,5,7");
i.bass.scale = \phrygian;  i.lead.key = 'F';  i.voices.key = 'G';  i.lead.key = nil;
i.scale.dorian([0,1,3]);                 // frozen semitone array
i.pad.chord("ii7 V7 I:2");  i.pad.chord("V7/V V7 I");  i.pad.note([C(\ii), i.scale.chord(4,4)]);
i.bass.seq(\key, "Dm:2 G C F");          // per-instrument key track
i.seq(\key, "Dm:2 Gm:2 C F").speed(1/4); // global key track (i.conductor)
```

- With no key set, every pitch is identical to before. A test guards this.
- Key changes apply from the next note. Roman-numeral and scale chords are
  worked out at play time, so they follow key changes.
- Proxy and SynthPlayer now share one pitch resolver (`I8TScale.pitchesFor`).
- Behaviour changes:
  - `i.x.chord(...)` on SynthPlayer now plays chords. It used to set a synth
    parameter called `chord`.
  - Comma chords are fixed on both instrument types.
  - New reserved names: `scale` and `key` (on `i`, instruments and groups),
    plus `seq` and `conductor` on `i`.
- Harmony uses the active scale when `scale:` isn't given.
- Tests: `QT_QPA_PLATFORM=offscreen timeout 120 sclang Tests/Core/Music/runScaleTests.scd`

### Defaults awaiting the user's decision (easy to flip)

1. `7` in roman numerals always adds a minor 7th, like chord symbols:
   `IV7` = F7, and `IVmaj7` gives the major 7th. The alternative is to take
   the 7th from the scale.
2. `IV/V` is an applied chord (IV of V), not a slash chord. Bass notes come
   only from inversions (`^n`).
3. `bVII` lowers the scale's own 7th degree.
4. Inside pattern strings, `p`, `f` and `x` are operators, so
   `"D_phrygian"`, `"G_mixolydian"` and `"f#m"` break. The workaround is an
   array, `['E phrygian']`. Short aliases are possible.
5. Melodies given to harmony as strings or arrays are absolute; the key isn't
   added. Tracks used as melodies do include their key.

Left out: snapping notes to the scale, Spanish/solfège names, a separate
transpose, and key changes surviving `i.clear`/`i.restore`.

## Open items / next steps

- **Review and try live:** the scale module (`bdb7475`) touches the
  note-playing path for every instrument. Harmony live mode is untested on a
  real server.
- Settle the 5 roman-numeral/scale defaults above.
- The user noted that the architecture is "a step-by-step parser with
  exception methods for chords". It is worth a design discussion on storing
  polyphony properly.
- `TestI8TSequencer:test_serverLatency_isSet` fails, and failed before these
  changes too (nothing sets the latency to 0.05).
- Possible small follow-ups:
  - `i.play` starts a Proxy's output itself;
  - `i.play` skips tracks that are already playing;
  - remove the "input not a nodeproxy" noise.

## Testing rules (important)

- **Never** boot, quit or free the default server (localhost:57110) from
  tests or agents, because the user live-codes on it. Earlier test runs that
  did this killed the user's server.
- Use pure-language tests, or a never-booted fake
  `Server(\agentFake, NetAddr("127.0.0.1", 57999))`.
