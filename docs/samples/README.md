# Hearing Nightfall

Thirteen short clips of what the app sounds like, rendered offline by the same synthesis code the
phone runs and then encoded. Every one is 48 kHz stereo, faded in and out over two seconds at each
end, and together they are 2,013,032 bytes (1.92 MiB) of Opus. Eight have been here since v2.10; the
other five were added after the v2.10–v2.14 rebuilds, so the hums, the brightness slider and the
Piano Rain rebalance could be heard rather than only measured.

They are not recordings of a phone. Nothing here was captured from a speaker, no device decoder was
involved, and the hardware path — Android's `MediaCodec`, an `AudioTrack`, a DAC, a pair of
headphones — is not exercised by any of them. What they are is the engine outputting samples, which
is the part this repository can prove on a build machine.

## The clips

| Clip | What it is | Length | Peak | Loudness | Size |
|---|---|---|---|---|---|
| [nine-layer-dream.ogg](nine-layer-dream.ogg) | the Nine-Layer Dream preset | 30.0 s | −10.2 dBFS | −24.7 LUFS | 206,767 B |
| [storm-that-passes.ogg](storm-that-passes.ogg) | Storm That Passes, its opening phase | 24.0 s | −13.5 dBFS | −25.0 LUFS | 163,036 B |
| [heavy-rain-metal-roof-fire.ogg](heavy-rain-metal-roof-fire.ogg) | the phrase "heavy rain on a metal roof with a fire" | 24.0 s | −12.9 dBFS | −23.9 LUFS | 165,864 B |
| [lo-fi-sleep-music.ogg](lo-fi-sleep-music.ogg) | the phrase "lo-fi sleep music" | 24.0 s | −20.4 dBFS | −30.3 LUFS | 207,654 B |
| [rain-on-tent.ogg](rain-on-tent.ogg) | the phrase "rain on a tent" | 20.0 s | −19.2 dBFS | −30.1 LUFS | 137,515 B |
| [ocean-waves.ogg](ocean-waves.ogg) | the phrase "ocean waves" | 20.0 s | −16.9 dBFS | −30.0 LUFS | 137,411 B |
| [campfires.ogg](campfires.ogg) | the phrase "campfires" | 20.0 s | −17.0 dBFS | −29.9 LUFS | 139,034 B |
| [brown-noise.ogg](brown-noise.ogg) | the phrase "brown noise" | 20.0 s | −15.1 dBFS | −30.1 LUFS | 138,519 B |
| [piano-rain.ogg](piano-rain.ogg) | the Piano Rain preset, after its v2.13 rebalance | 24.0 s | −12.4 dBFS | −25.1 LUFS | 167,351 B |
| [thunderstorm.ogg](thunderstorm.ogg) | the phrase "thunderstorm" | 24.0 s | −16.6 dBFS | −30.3 LUFS | 136,438 B |
| [howling-wind.ogg](howling-wind.ogg) | the phrase "howling wind" | 20.0 s | −16.3 dBFS | −28.1 LUFS | 137,404 B |
| [airplane-cabin.ogg](airplane-cabin.ogg) | the phrase "airplane cabin" | 20.0 s | −17.9 dBFS | −30.1 LUFS | 138,311 B |
| [rain-on-tent-brightness-1.ogg](rain-on-tent-brightness-1.ogg) | the phrase "rain on a tent" with the brightness slider at 1.0 | 20.0 s | −20.2 dBFS | −29.8 LUFS | 137,728 B |

Peak and loudness are measured on the render, before encoding. Opus moves the integrated loudness by
at most 0.6 LU and does not move the sample peak; a true-peak meter on the encoded file reads up to
3 dB higher than the sample peak above, which is what a true peak is for.

**Levels are as the app ships them, not matched between clips.** A preset sums several layers and
carries a master trim chosen to land at −24 LUFS, so a nine-layer mix is about six decibels louder
than a phrase that asked for one sound: the phrase interpreter gives it 50% gain and the default
master, and the mixer does not normalise a sum. If you play the whole set back to back, expect that
jump. It is the product's behaviour, not an encoding artefact, and changing it is not something a
sample set gets to do.

## Exact settings

Each clip is the mixer at its shipped 48 kHz rate and 1024-frame block size, driven by the bundled
recordings in `app/src/pcm/assets/audio/` exactly as the app loads them. A per-layer gain of 0.50 is
the interpreter's level 3, its default when a phrase carries no intensity word.

- **nine-layer-dream** — the `Nine-Layer Dream` preset, unmodified: lo-fi-sleep-music 0.45, brown
  0.30, moderate-rain 0.50, blizzard 0.34, hail 0.30, rolling-thunder 0.45, wind-through-pine-trees
  0.40, fireplace 0.45, 440-hz-ambient-music 0.30; master 0.40.
- **storm-that-passes** — the `Storm That Passes` themed night, rendered from second zero, which is
  its opening phase: heavy-rain 0.52, thunderstorm 0.45, howling-wind 0.38, moderate-rain 0.48,
  rain-on-metal-roof 0.45, rolling-thunder 0.38, strong-wind 0.34, light-drizzle 0.50,
  rain-over-distant-ocean 0.62, quiet-room 0.32; master 0.34; endless night on, so its companions and
  tone drift are live during the clip as they are on a phone.
- **heavy-rain-metal-roof-fire** — heavy-rain 0.71 ("heavy" is the interpreter's level 4),
  rain-on-metal-roof 0.50, fireplace 0.50; master 0.50.
- **lo-fi-sleep-music** — lo-fi-sleep-music 0.50; master 0.50.
- **rain-on-tent** — rain-on-tent 0.50; master 0.50.
- **ocean-waves** — ocean-waves 0.50; master 0.50.
- **campfires** — campfires 0.50; master 0.50.
- **brown-noise** — brown 0.50; master 0.50.
- **piano-rain** — the `Piano Rain` preset, unmodified: soft-piano 0.90, rain-on-window 0.50;
  master 0.47. The piano sits above the rain from 160 to 315 Hz, which is the balance v2.13 gave it.
- **thunderstorm** — thunderstorm 0.50; master 0.50.
- **howling-wind** — howling-wind 0.71 ("howling" is the interpreter's level 4); master 0.50.
- **airplane-cabin** — airplane-cabin 0.50; master 0.50. Its own machine row since v2.12, so this is
  one hum alone rather than the shared bed it was named over before.
- **rain-on-tent-brightness-1** — the same layer as `rain-on-tent`, rain-on-tent 0.50; master 0.50,
  with one knob moved: brightness at 1.0, the top of its range. The clip exists to be the control
  that clip's own measurement cannot be: what the slider does to a rain bed at its harshest.

Every phrase above is read by `LocalPhraseInterpreter` with no unrecognised word and no substitution;
`Samples.kt` refuses one that would not be.

The two `rain-on-tent` clips differ in one knob, and that is the measurement the slider needed. At its
shipped 0.50 the bed renders −2.46 dB/oct with 6.0% of its energy above 5 kHz and a 1,547 Hz spectral
centroid; at 1.0 the same layer renders −2.13 dB/oct, 7.6% and 1,734 Hz. A third of an octave of
tilt across the slider's whole range, measured through the same mixer the phone runs — the ceiling
is brighter, not a different bed, which is what v2.14's knee was changed to hold. Nothing here has
heard it: a spectrum is not a listening result, and whether 7.6% sounds harsh to a person is exactly
the question these files exist to let someone answer.

## The format

Ogg Opus at 64 kbps, variable bit rate, stereo, 48 kHz — the mixer's own rate and channel count, so
the encoder is the only thing between the render and the file. MP3 was measured as an alternative and
rejected: at 96 kbps it moved `rain-on-tent` from −30.1 to −32.2 LUFS, and at 128 kbps to −31.5,
where Opus at 64 kbps holds it at −30.7 for 141 kB against MP3's 241 and 321. A sample that
misstates the level by two decibels cannot honestly demonstrate an engine that trims every source to
one loudness.

Opus in Ogg plays in current Chrome, Edge, Firefox and Safari. GitHub's own file view is the surface
these links open on, and whether it draws a player or offers only a download was not verifiable from
the machine that produced the files — either way the bytes are the bytes, and any browser can open
the raw file.

## Regenerating

```sh
bash tools/render_samples.sh
```

That renders every clip to `core/build/samples/*.wav` through the Gradle task `:core:renderSamples`,
prints each clip's peak and loudness, and encodes the WAVs into this directory with `ffmpeg`. It
needs a JDK and an `ffmpeg` with `libopus`; it is not part of the build gate, so CI never encodes
anything. `NIGHTFALL_SAMPLE_BITRATE=96k` changes the bitrate if a future codec or a different
tradeoff warrants it.

Run from a pristine tree of this commit — `git archive`, no build directory, the clips deleted
first — it reproduced all thirteen files at the same byte lengths (2,013,032 in total) and the same
measurements. The bytes themselves are not bit-identical from run to run: the Opus encoder is not
reproducible across processes, so the encoder's own output differs while the render under it does not.

A listening pass wants more of the same night than a preview. The renderer takes an audition length
in seconds as its second argument, and the Gradle property passes it through:

```sh
./gradlew :core:renderSamples -PnightfallSampleSeconds=90
```

That renders the same recipes at 90 seconds into `core/build/samples/` — still build products, not
committed, and `SampleClipTest` keeps checking the committed previews against the length their
recipe asks for rather than against a file in the tree. A length shorter than twice the two-second
fade is refused, because a clip that is all fade is not a clip.

`./gradlew :core:test` runs `SampleClipTest`, which reads every file in this directory and asserts it
is a real Ogg Opus stream at 48 kHz stereo, that its length is the length its recipe asks for, and
that a fresh render of that recipe peaks within 0.5 dB of the figure published above. A synth change
that moves a level therefore fails the suite instead of leaving these files quietly wrong, and the
failure message says to regenerate.

## What was never checked

Nobody has listened to these with an ear. Nothing here has been played through a phone's audio path,
through Bluetooth, through a sleep mask or through a speaker, and no listening test of any kind was
run — not for quality, not for loudness at the listener, not for whether a clip sounds like the thing
it is named after. The claims above are about bytes and measurements: a render, an encode, a decoder
reading the header back, and a number from a meter. Whether Nightfall sounds like a night is still
something only a person can say.
