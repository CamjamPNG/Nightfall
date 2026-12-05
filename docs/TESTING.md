# Verification record

## Executed checks

- The JVM tests in `app/src/testGithub/java/dev/nightfall/update` cover the update channel: release-manifest
  parsing (untrusted documents, wrong types, unknown and duplicate architectures,
  addresses that are not this repository's release assets, oversized input),
  every trust refusal (`UpdatePolicy`), version-name ordering, and the downloader
  against a local socket server (redirect following, progress ordering, a
  response larger than the manifest allows, and a connection that dies mid-file).
  The release-tool suite covers the manifest generator's schema, URLs and
  rejection cases, and asserts that each F-Droid recipe block selects the flavour
  its own tag defines.
- The JVM tests in `app/src/testGithub/java/dev/nightfall/diagnostics` cover the hidden diagnostics
  surface, and they measure the file and the screen rather than a mock. `JournalTest` runs against a
  temporary directory: an entry is neither written nor held while the switch is off; five entries
  under a three-entry cap leave the three newest, in order; sixty entries under a 400-byte cap keep
  the newest ones and encode to no more than the cap; an entry older than thirty days is dropped
  whole; entries written by one journal are read by a second one over the same file, which is what
  proves they reached storage; erasing leaves no file, no entries and a report with zero of both, and
  it also removes the `.writing` file an interrupted write leaves behind — that assertion was run
  against the previous `erase()` and failed there, so it bites — and an erase that cannot delete the
  file reports a failure instead of returning success.
- The consent boundary is pinned in two places. `ConsentTest` (5) drives the real preferences: a
  fresh install starts with no cutoff, the first consent is it, it only ever moves forward so a later
  consent cannot re-open an interval collection was off for, an already-imported exit is never
  re-opened, turning the switch on sets the cutoff to that moment, and the switch is off until it is
  turned on. `SessionClockTest` (4) pins the other half: a session is measured from start to stop, a
  night that ran while collection was off records nothing, turning collection off abandons the run
  rather than pausing it so re-enabling mid-night measures only the part that was watched, and one
  session is recorded once.
  `TapGateTest` pins the gesture as arithmetic: four taps never open, five inside three seconds do,
  five spread over ten seconds do not, a tap past the window restarts the run, and the tap after a
  completed run does not continue it. `DiagnosticsGestureTest` drives the app's own version row in
  Settings' own `LazyColumn` through the real activity: four taps leave Settings as it was, five
  inside three seconds reveal the section with its copy, and five spread over ten seconds reveal
  nothing. Every timed scenario asserts that the shadow clock actually advanced, so a clock that
  refused to move would fail there instead of passing as if the gesture were merely inert.
- The diagnostics half of `tools/check_release.py` is pinned from both sides, because a negative
  assertion is only worth something when the build that must contain the names provably does: the
  GitHub APK has to carry code from every file in `app/src/github/java/dev/nightfall/diagnostics`
  (refused otherwise), `fdroid_violation` reports an F-Droid APK containing any of those class
  descriptors, and an APK with neither package is still clean. Nine tool tests cover that, including
  a class nested inside the one stub the F-Droid channel must carry and the surface's own copy found
  in a resource table, and the names are compared as whole dex descriptors so `Diagnostics` cannot be
  matched by `DiagnosticsSurface`. The entry-point groups are read from the directory — a file's own
  name, the facade class Kotlin gives a file of top-level functions, and every type it declares — so
  a class added to the package is covered the day it is written. Measured on the built APKs: the
  GitHub dex holds 54 diagnostics descriptors, the F-Droid dex holds one (`DiagnosticsSurface`, the
  stub), and the switch's copy appears in the GitHub resource table and nowhere in the F-Droid one.

- The manifest's release notes are exercised in three shapes: present (version,
  date and the notes themselves, as the generator writes them), absent (a document
  without `log` or `schemaVersion`, which parses as schema 1 with an empty log and
  an unchanged version code, certificate and APK list), and hostile (`log` that is
  not a list, entries that are not objects, versions that are not versions, notes
  that are not strings, a note with a newline in its date, repeated versions, two
  hundred releases and a two-thousand-character line of control characters). Every
  hostile case is asserted to leave the version, code, certificate and APK list
  byte-identical to the clean parse and to bound what the view can draw: at most
  eight entries, four notes each, 160 characters a note, no control characters. A
  declared schema newer than this build is read, not refused.
- `UpdateAutomationTest` pins the playback guard as a truth table and as the
  sequence it exists for: with the setting on, an install started by the app is
  refused for `PLAYING` and for `UNKNOWN` (a foreground entry before the app has
  reported playback), and allowed only for `STOPPED`; a night that begins in
  playback and ends when audio stops produces exactly one install, at the stop. It
  also pins that the setting gates the app's own request, that the fifteen-minute
  floor and the six-hour interval both apply, that a failed attempt never spends the
  six hours, that a corrected clock is expired rather than a lock, and that a
  download from an earlier session resumes only while it is still newer and its file
  is still on disk.
- `InstallWindowTest` pins the second, commit-time half of the guard. Writing a
  ninety-megabyte APK into an installer session takes seconds while Play and the
  media-session controls stay live, so the window is read again immediately before
  the commit: playback that starts during the copy abandons the session and never
  reaches the commit, playback that starts and stops again during the copy still
  commits, and a tap the owner made is not vetoed by the copy-time fact. The test
  drives the real `InstallWindow.copyThenCommit` with a copy that moves the
  playback fact, so it asserts the ordering — copy, then window, then commit or
  abandon — rather than a copy of it.
- `UpdateChannelStateTest` pins the channel's two pacing rules (a fifteen-minute
  floor for every request, a six-hour interval only for the app's own check, a
  failed attempt never starting that interval, a corrected clock treated as
  expired), the minutes reported to the user, and the rule that hiding a banner
  suppresses only that release's notice, including the notice that an update is
  waiting for playback. The installer-outcome plumbing, the foreground
  reconciliation, the "What's new" once-only record and the Compose surfaces are
  Android-bound and are not unit-tested.
- Both channels build and pass lint: `:app:assembleGithubDebug`,
  `:app:assembleFdroidDebug`, `:app:assembleGithubRelease`,
  `:app:assembleFdroidRelease`, `:app:lintGithubDebug`, `:app:lintFdroidDebug`
  (`abortOnError = true`). `tools/check_release.py --fdroid-apk` asserts the
  F-Droid APK declares none of the network or install permissions and that no
  class from the updater package appears in any dex. That list is read from
  `app/src/github/java/dev/nightfall/update` at check time — the file's own name
  plus every type it declares — rather than kept by hand, so a class added to the
  package is covered the day it is written; `--apk` asserts the GitHub APK
  declares all the permissions and carries code from every one of those files,
  which is what stops the negative half from passing vacuously if a name is
  dropped from the minified build. The recipe check reads `app/build.gradle.kts`
  at each pinned tag, and the CI job fetches tags so that comparison runs instead
  of being skipped.

- The release-tool suite covers all four version levels, ordering and resets,
  classification of mixed changes, synchronized Android/store/F-Droid metadata,
  rejection of duplicate versions and preservation of code/audio in ABI options.
  Signed APK variants are additionally checked with Android's apksigner, aapt,
  zipalign and source-tag audio hashes before publication.
- 166 JVM tests in `core/src/test` pass (164 executed, 2 skipped by design: the
  opt-in `NIGHTFALL_CALIBRATE=1` level-calibration generator and the
  `NIGHTFALL_SWEEP=1` slider-sweep table printer). Three of them
  (`NightRunTest`, `ThemedNightRunTest`, `EndlessNightRunTest`) render a whole eight-hour
  night through the real render path. They cover nine
  simultaneous non-silent sources, 512 allocated layers, unrelated-source phase
  continuity, independent gain/master/mute/solo, limiting, colored-noise
  behavior, musical tuning/seeds, local-state serialization, timers and fades,
  plus the loudness ledger and per-source level calibration, which re-measures every
  catalogue entry and fails when a stored trim has drifted from it, true-peak ceiling,
  zero per-block allocation, click size at layer add/remove, loop seams on the
  bundled recordings, spectral slope, DC offset and tuning in cents. `RainSpectrumTest`
  and `FamilySpectrumTest` hold the synthesized families to a spectrum: rain to a
  published peak in the low kilohertz, and wind, winter, thunder, fire and water to
  the band each physical source occupies, which is what stops a bed drifting back to
  noise that is flat to Nyquist. `SynthAuditTest` does the same for the three paths
  those two rounds never measured: every noise colour against the slope its own name
  states, every hum against a low-band motor and against every other hum (thirteen
  names had measured one room at thirteen pitches), and the eighteen music profiles
  against the four symptoms of ear-less synthesis — aliasing, a flat or rising top end,
  a hard-edged crest, and a mix that is really one tone. `SliderSweepTest` measures the
  layer controls themselves, which every figure above was taken at the default of: a
  5x5 brightness-by-intensity sweep for a representative of every family, all eleven
  noise colours, three music profiles and two recordings, with the high- and low-pass at
  the ends of their sliders, holds each bed to the shape its family is already held to at
  the default, requires that no setting puts more than its family's share in the top,
  that the shipped default still measures exactly where it did before the sweep existed,
  and that brightness still moves every source above 0.7.
- Endless night is measured rather than described. Its schedule is a function of rendered frames, so
  the tests hold it directly: the same seed renders bit-identical output and another seed differs; the
  pattern does not repeat at any lag (a repeat would agree at one lag far more than at the lags either
  side of it); the envelope moves at 0.02 a second and never steps across sixteen hours; a source
  arriving or leaving is as smooth as the material around it; and the level the person set is held to
  hundredths of a LU while a source enters. Companions are drawn only from the families the mix's own
  layers belong to, never from music. A second night test renders eight hours of an evolving preset
  beside the same preset with the night off — same layer ids, so the two nights differ only by what
  the night itself did — and reports the hourly level difference, the CPU per block, and how far the
  evolving night's spectrum sits from the plain mix's at the same instant. It also reports the
  ten-minute spectrum drift both ways, because that number is *not* the night's: for a rain-dominated
  preset the material's own swells move it as much as the night does, and the honest measure of the
  feature is composition (which sources are sounding) rather than a slow tilt of the whole spectrum.
- Themed nights are measured the same way, and they are one schedule rather than two. A themed mix's
  `endless.phases` replaces endless night's shape table outright: `NightPlan.of` returns a plan with no
  companions, so neither the shape table nor the companion draw can touch a themed night, and the test
  asserts a phase's answer is exactly its share rather than a share multiplied by a presence duty. The
  schedule is still a function of rendered frames alone. `ThemedNightTest` holds it directly: the plan
  survives a JSON round trip and an old mix without the field still decodes as it did; every phase is
  answered for its own layer set; across every real boundary of every theme the share moves at most
  .0083 a second and never steps; and a phase boundary, rendered from the two tables that meet at it,
  moves the level less between the half second either side than the same night moves between any other
  two adjacent half seconds. Each phase is rendered on its own and compared by band profile — the
  closest pair inside a theme is 0.6 dB and the closest phase to an existing preset 0.57 dB, against
  the catalogue's own 0.1 dB "same texture" boundary and a 0.5 dB bound here. Phase levels are measured
  uncompensated: a theme's phases differ by up to 2.6 LU, which is what the mixer's make-up gain spans
  (at most 1.14× on the shipped themes). `ThemedNightRunTest` renders eight hours of a themed preset
  beside the same preset with the plan switched off and reports the whole night's level, the hourly
  column, the hourly spread and the CPU per block. Zero allocation is measured on a clean
  two-thousand-block window by `ThemedNightTest`, because the eight-hour test allocates on purpose to
  keep its hours. Four paths that a model test cannot reach are held too: applying a preset renames
  the layers, so `Mix.reidentify` carries the phase targets through it and `ThemedPresetPlayTest`
  saves a theme into Your mixes, taps its chip on Home and asserts the plan answers 1.0 at the start
  and 0.0 at five hours; muting one layer does not move the level of the rest (muted against removed,
  measured within a tenth of a LU on both nights); another themed night starts its clock at zero while
  a gain edit continues the running one; and phases thirty seconds apart take over from the value that
  was actually playing rather than from a target never reached. None of it is a listening test: nobody
  has heard a themed night.
- Duplicate noise layers have independent random streams. Pausing in the final
  timer fade preserves the fade level. Expired layer schedules stop source
  reads/rendering and can resume with a new schedule.
- Every available library entry produces finite, nonzero output in the core
  catalogue test. This is a signal test, not a listening-quality certification.
- Every bundled recording cycle exceeds three minutes after overlap; the raw
  capture's hashes and the containers' packet tables are validated.
- Every bundled Opus container decodes with a conformant decoder that is not
  ours. `OpusAssetDecodeTest` reads the NFOP layout on its own, without
  `OpusFile`, and decodes all seven containers with Concentus, a pure-Java port
  of the reference `libopus`, in test scope only so no APK carries it. Measured
  on 19 November 2026: 9,076 to 12,051 packets each, 181.5 to 241.0 seconds,
  decoded sample counts equal to each header's total, RMS -46.0 to -22.8 dBFS,
  peak 0.409 to 0.571, 7.4 seconds for the suite. That proves the container
  layout, packet table, identification header and payload are decodable Opus. It
  does not prove Android's `MediaCodec` binding to them, which no device has
  run, and the actual sound of all seven recordings remains unheard. The asset
  directories are declared inputs of `:core:test`, so a changed or truncated
  container re-runs the suite instead of leaving an up-to-date green behind.
- A read head that reaches the end of its file waits: `OpusCursor` waits on "ring full OR at end",
  and the regression test measures the worker's CPU time over a quiet interval rather than its
  decode count, because a busy loop at end-of-file issues no decodes. Verified red on the old
  condition and green on the new one: less than 200 ms of CPU in two seconds, against a full
  interval's worth before.
- A read head that walks past the end of its container arrives at the top of it, and it arrives
  while the host is busy. The ring's window test assumed `next` only moves forward; a reseek moves it
  back to the held packet's own start, so with `start` set to the head the worker wrote a ring-length
  from `start` while writing from `next` — 440 samples past the head, over the very slot the read was
  waiting for. The read then re-queued its own seek once per 20 ms wake and returned silence at the
  500 ms deadline, which is the "expected 1000.0 but was 0.0" one local run reported during #77.
  `aWrapReadArrivesWhileTheHostIsBusy` holds it: more busy threads than the box has CPUs and twelve
  wraps, red on the old arithmetic (8% to 87% of rounds returned 0.0 from one busy thread to twelve on
  2 vCPUs; 0 of 200 unloaded) and green on the new (0 of 40–60 at every one of those loads). That the
  load is part of the claim is measured too — with this fake decoder the worker fills the whole ring in
  under a millisecond, and only a reader kept off the CPU for that millisecond ever sees a full ring,
  which is why the suite was green while a loaded box was red.
- The seek guard is cleared when it stops describing anything. `seeking` keeps a waiting read from
  queueing a seek that is already in flight, so it may only live while that seek can still serve the
  read: once the ring moves a window past it, stepping can never cover that index again and a flag kept
  there refuses every later read of it for the full 500 ms — a stall on the render path over a seek no
  read can repeat. `aReadAfterATimedOutSeekIsServedWhenItComesRoundAgain` builds that state on purpose:
  a decoder that holds packet 2 past the deadline makes the read at 1000 time out mid-seek, one read at
  90,000 then raises the oldest sample the ring holds to 42,000 without asking for 1000, and the return
  to 1000 has to be served. Measured 0.955 s, red without the clear (499 ms, a second stall, 0.0) and
  green with it (18 ms, one stall). Its `stalls` assertion is what stops it passing vacuously if the
  window never moves, and the wait for the fill is a fact rather than a sleep: one decode past where the
  worker stood, then a quiet interval, because a decode being held moves no counter and a quiet interval
  alone would read a held decode as an idle worker.
- Debug and unsigned release APKs build. Release lint reports zero errors;
  remaining warnings include dependency-version advisories and intentional
  foreground-media/wake-lock patterns.
- F-Droid metadata parses, is formatted by fdroidserver, and passes metadata
  lint with the current upstream category definitions.
- F-Droid's source scanner reports no errors or warnings; it only removes
  standard Gradle wrapper files. Its APK scanner exits successfully on the
  unsigned release. These automated results do not replace maintainer review.
- Two local release builds, one from a separate source export without Git
  metadata, produce byte-identical unsigned APKs. Release VCS metadata is
  disabled. This is not an independent F-Droid build or signing verification.
- Gradle's official wrapper/distribution checksums are checked, and resolved
  dependencies have SHA-256 verification metadata. The release dependency
  inventory has no GMS, Firebase, billing, ad or tracking SDK from the checked
  denylist. F-Droid's independent review remains necessary.

- The per-app language is measured on the surfaces that can measure it. `LanguageConfigTest`
  (plain JVM, no Android) reads `app/src/main/res/xml/locales_config.xml`, the `values-*` trees and
  the manifest, and refuses the build when the config and the trees disagree in either direction,
  when the manifest does not point at the config, or when the declared default is not the
  unqualified `values/` tree — planting a `fr` entry made it fail, which is what makes it a guard
  rather than decoration. `LanguageSettingsTest` drives the real Settings screen: the row names
  itself and states the current choice in semantics a screen reader reads, its touch bounds are at
  least 48dp, every shipped language plus "System default" is offered with exactly the current one
  marked selected, choosing Español writes `es` to `LocaleManager` and re-reading the row shows the
  new value, "System default" writes the empty locale list back, and the config parses out of the
  app's own resource table — the copy the framework actually reads. `LanguageBelowThirteenTest`
  runs at API 30: the row is absent, the Appearance section around it is not, and the setter is
  inert. Removing the version guard, or the row's state description, made those assertions fail
  before they were trusted. What none of this shows is Android's own Settings → Apps → Nightfall →
  Language screen, or the activity the platform recreates after a choice; both stay in the README's
  unverified table.
- The Robolectric scenarios in `app/src/test` pass in both channels (see below), plus the
  GitHub-only diagnostics gesture scenarios described above. They replace the instrumented
  attempt that never went green: playback through navigation, activity recreation,
  backgrounding, audio-focus loss, a back gesture and service teardown; the home-screen widget
  and the Quick Settings tile; and `Android16RuntimeTest`, whose assertions need the API 36
  sandbox CI now runs. How many there are is the generated table in [README](../README.md), not
  a number repeated here.

Machine-readable results: `docs/verification/update-channel.json`,
`release-checks.json`, `dependency-audit.json`, `reproducibility.json`, and
`release-dependencies.txt`.

## Playback lifecycle tests (Robolectric, JVM)

`app/src/test/java/dev/nightfall` runs the real `NightfallApp`, `NightfallRuntime`,
the Compose screens, `PlaybackService`, `AudioHost`, its PCM worker thread and the
core `PcmMixer` on a JVM. Only the Android edges are shadowed: `AudioTrack` is a
float sink that records what the mixer wrote and plays nothing, `AudioManager`
records the focus request without arbitrating between apps, plus the power,
notification and activity managers. Twelve scenarios, all asserting measured
behavior rather than that a method was called:

- `NineLayerPlaybackTest`: the transport control starts the nine-layer mix; the
  worker writes non-silent, finite PCM; the service reaches foreground with its
  notification attached and does not stop itself; the media session reports
  `STATE_READY`, `playWhenReady`, the mix title and nine layers; navigating to the
  Library and recreating the activity keep audio flowing and the mix intact.
- `LayerEditingTest`: adding a layer (9 → 10) and removing three (10 → 7) while
  playing keep samples flowing, keep the output finite, and update the layer count
  the media session reports. Its closing assertion on the app's save error is read
  after the edited mix is on disk (`PlaybackHarness.awaitSaved`), not at whatever
  moment the test reaches the line: the earlier version added and removed layers
  faster than the 250 ms debounce could write them, so under CPU load it asserted
  on a save that was still in flight and failed at random.
- `SavingTest`: an edit that arrives after the debounce has expired — a second
  drag while the first write is still inside DataStore — is not reported as a
  failed save, and the newest state is the one on disk. It is the scenario the
  flaky teardown turned out to be, and it reproduces on the unfixed code without
  needing a slow machine: the first write is put in flight by advancing the main
  clock past the debounce, then the next edit supersedes it.
- `BackgroundPlaybackTest`: with the activity moved to CREATED the worker keeps
  writing, the wake lock stays held and the foreground notification stays
  attached; the sleep timer fades, then stops playback and releases the wake lock
  without an error, and the audio thread stops writing.
- `AudioFocusTest`: the request is `AUDIOFOCUS_GAIN` for `USAGE_MEDIA`; a
  transient loss stops the samples and releases the wake lock without abandoning
  the request, and a gain resumes both; a permanent loss stops playback and a
  later gain does not restart it; a user pause abandons the request.
- `StateRestorationTest`: a gain and a setting reach the DataStore file on disk,
  and a fresh runtime restores them, including nine layers.
- `BackGestureTest`: back on a tab returns to Home and back on Home closes the
  screen, and after the screen is finished the audio thread is still writing
  samples and the foreground service has not stopped itself.
- `EndlessNightToggleTest`: the endless-night switch is on the mix screen below the
  fold, so it is reached by scrolling; clicking it writes the mix, the setting
  survives a save, and playback keeps running while the mixer carries the extra
  beds.
- `TeardownTest`: destroying the service ends the `Nightfall PCM` thread, drops
  playback state, releases the wake lock, and stops sample writes.

Limits of this harness, stated plainly:

- No audio hardware, driver or route is exercised. A float sink receiving samples
  is not a speaker producing sound, and underruns are shadowed counters.
- Robolectric does not arbitrate audio focus between apps, and `SystemClock` is
  virtual, so timer expiry is deterministic but does not show that a phone keeps
  the CPU awake for an hour with the screen off.
- "Background" here means the activity layer does not stop playback; process
  death, Doze and OEM task killers are not simulated.
- The transport control's label is asserted only where a click drives the change.
  A state flip arriving from the focus handler does not reliably recompose the
  Compose tree under Robolectric, so those scenarios assert sample flow and wake
  lock state instead.
- One JVM per test class (`forkEvery = 1`) is required: in a shared JVM a later
  class restores state left by an earlier one and two scenarios time out.

### Build wiring

The suite is configured in the repository: `app/build.gradle.kts` sets
`testOptions { unitTests.isIncludeAndroidResources = true }` and
`unitTests.all { it.forkEvery = 1 }`, and `testImplementation` carries the Compose
BOM, `androidx.test:core`, `androidx.test.ext:junit`, `androidx.compose.ui:ui-test-junit4`
and Robolectric 4.18.1 alongside the JUnit that was already there. Because the two
channels are flavours rather than one variant, the scenarios run twice — under
`:app:testGithubDebugUnitTest` and `:app:testFdroidDebugUnitTest` — and the CI job
runs both, so the F-Droid build's playback lifecycle is gated as well as the
GitHub build's.

`gradle/verification-metadata.xml` carries the SHA-256 entries for every
transitive artifact these dependencies resolve, so dependency verification stays
strict without a second pass. Robolectric downloads the platform jar for the
sandbox it runs — Android 35 for the `unit` job, Android 16 for the `api36`
job — on first use, so each CI job needs network access the first time it runs on
a runner. A cold Gradle home on Temurin 21 resolves the same descriptors the
Temurin 17 job does, so the 21 job needed no new verification entries.

The sandbox level is a build input, not a test constant: Robolectric reads `sdk`
from `robolectric.properties` on the test classpath and has no system-property
override, so `app/build.gradle.kts` puts one of two checked-in files on that
classpath — `src/robolectricApi35/resources/` by default and
`src/robolectricApi36/resources/` for `-PnightfallRobolectricSdk=36`. The tests
are identical in both; only the platform runtime beneath them changes.

## Android emulator observations

An API 35 software-emulated Pixel 7 profile rendered the native Home and Library
screens. The development build created one active 48 kHz stereo floating-point
AudioTrack; Android's media session reported PLAYING with the Nine-Layer Dream
name and nine layers while the screen was off. The two PNGs from that run were
the store screenshots until 18 November 2026; they are no longer, and the emulator
itself is not reproducible here (see below).

## Store screenshots (Robolectric, JVM)

`fastlane/metadata/android/en-US/images/phoneScreenshots/` now holds six frames
generated from the shipped UI by `app/src/testGithub/java/dev/nightfall/render/`,
not by a screen-capture of a running phone. The reasons are the ones in this file:
these machines have no `/dev/kvm`, so an emulator does not run, and the two
emulator captures had not been recaptured since 12 November 2026, so they showed
an app without the update channel, the automatic install and the changelog —
screens and copy the app no longer has.

Each frame is 1078×2399 (411×914 dp at 420 dpi, a Pixel 7's logical size) and is
the app's own window, drawn by a real Skia canvas under Robolectric's native
graphics: `MainActivity`'s decor view is drawn into an off-screen bitmap. The
screens are reached through the app's own controls — the navigation bar for tabs,
a layer's own options button for the panel — and the mix is `Presets.all.last()`,
so the title, the layer names, the gains and the layer count on screen are read
out of the model the audio thread mixes. Regenerate with:

```sh
./gradlew :app:testGithubDebugUnitTest --tests 'dev.nightfall.render.*'
```

which writes `app/build/screenshots/github/`, uploads that directory with the CI
run, and fails on the two ways a render goes quiet instead of wrong: a frame with
too few distinct colours (it did not draw) and a frame identical to an earlier
one (a screen stopped rendering).

The six frames the store and the landing page show are copied from that directory
without further drawing: the 1078×2399 PNG goes to
`fastlane/metadata/android/en-US/images/phoneScreenshots/`, and the copy in
`docs/site/shots/` is the same frame resized to 540 px wide. `docs/site/shots/` also
carries one frame the store does not — `07-first-run-card.png`, the first-run card on
Home, taken from `18-first-run-dark.png`.

What these frames are not: a device. They have no status bar, no gesture bar and
zero window insets, so their content sits 24–32 dp higher than on a phone that
shows its status bar; the waveform is a single phase of an animation that is
switched off for the render; `02-home-layers.png` is a scrolled frame, not the
whole mixer; and the render-load and underrun numbers Settings prints are
Robolectric's, not a phone's. No emulator or hardware render of the current UI
exists.

The automated Android instrumentation attempt did not pass. It terminated with
`Process crashed`; Android process-exit diagnostics identified a startup ANR.
System UI also showed ANRs and the emulator Bluetooth stack repeatedly aborted.
The heavily constrained software emulator produced audio underruns and is not a
valid phone-performance or audio-quality benchmark. No Bluetooth hardware or
instrumentation passes are claimed from this run. Startup restoration was then
moved off the main thread; this does not establish that every device issue has
been resolved. That never-green `PlaybackIntegrationTest` has since been replaced
by the Robolectric scenarios above, which run on a JVM without an emulator.

## Library navigation tests (Robolectric, JVM)

`app/src/test/java/dev/nightfall`, run under both channels in CI and in the API 36 job. Every
scenario drives the shipped `SoundLibrary` through the real activity at a phone's own size
(`@Config(qualifiers = "w411dp-h914dp-420dpi")`): the app-level default window is 320×470 px, in
which the list's viewport is 249 px and a matching row is simply not composed, so an assertion there
measures the window rather than the screen.

- `LibraryNavigationTest` (5): a category chip leaves one section with its own count and the first
  entry of that category, and takes the catalogue's first row away rather than leaving it four
  screens up; a search narrows the list to the names that match; the empty state appears and its
  "Show all sounds" action empties the field (asserted through `EditableText`, not through a
  substring of the placeholder), restores the catalogue and removes itself; both filters are still
  applied after leaving the tab for Presets and returning, which the tab's own
  `SaveableStateProvider` does and this now pins; and a section closes to nothing but its header and
  opens again, asserted through the header's `stateDescription`.
- `LibraryAddTest` (1, its own JVM because it writes the runtime's persisted state): the row's own
  add control adds that sound in one activation, and the one entry no recording is bundled for says
  "Recording not bundled" with its add control disabled.
- `LibraryNavigationRenderTest` writes six frames — the grouped list, the list scrolled twelve
  items, one category, a closed section, the empty state, and the longest section entered at its far
  end — and pins the two things a still frame cannot state. The search field's top edge is compared
  before and after the scroll and must be unchanged, which is what "pinned" means. And the longest
  section's header is reached by scrolling to a key 21 rows into it and must sit at the list
  viewport's own top within 60 px, which is what a sticky header surviving a long section means; that
  section is Nature at 23 of the catalogue's 106 entries.

Measured on the frames rather than by eye: the top 336 px of the library at rest and after scrolling
twelve items are byte-identical (0.0000% of sampled pixels differ) while the list area below differs
by 34.8%, and the same band in the before pair — the screen as it shipped at this change's base —
differs by 80.7%, which is the controls scrolling away. Every fully visible card band in every frame
matches one of four heights (85-89, 119-120, 150-152 px, set by how many lines an entry's subtitle
takes), so the layout neither distorts nor clips a row; the one shorter band in a scrolled frame is
the row the viewport's bottom edge cuts.

What this cannot show: a finger on glass. Whether the pinned rail feels right, whether a sticky
header is where the eye expects it after a fast fling, and whether a 411 dp-tall window (the rail is
then 31% of its height; 14% on a phone) has enough list left are judgements no JVM test makes.

## Describe-a-mix phrase interpreter (core, JVM; screen, Robolectric)

`core/src/test/kotlin/dev/nightfall/core/PhraseInterpreterTest.kt`: the interpreter is a parser, so it
is held to a corpus rather than to a claim. 68 phrases are tabulated with the exact layers and gains
each must become, and the table is compared as one assertion that names every phrase that parsed
wrong instead of stopping at the first. The corpus covers the brief's own examples, each intensity
word on its own and on two layers at once, names the person typed that carry their own intensity,
surfaces that would
otherwise be read as "rain" plus something, negation, timers in five spellings, a sound the catalogue
lacks (reported with the closest entry), a contradiction, and phrases that must produce nothing.
Three rows are regressions from review: `very quiet room` (a two-word intensity phrase must outrank
the catalogue name that shares one of its words), `rain, don't play thunder` in both apostrophe
styles (a contraction is one word, not "don t"), and `rain for 2147483648m` (a nonsense duration is
clamped to the timer's own 24-hour ceiling before it can multiply into an overflow).

Three more assertions guard the table rather than a phrase: every available catalogue entry resolves
to itself when asked for by its own name (which is what catches an alias shadowing a name), every gain
is one of the five on the documented scale and every target is an available entry, and the same phrase
encodes to byte-identical JSON twice — including the music seeds — so a mix someone liked is
reproducible by typing it again.

`app/src/test/java/dev/nightfall/DescribeMixTest.kt` drives the shipped card through the real
activity at a phone's size: the chips the route turned into are what the runtime then holds after one
is removed and the mix is played, a phrase that names a timer sets it on the runtime, an unrecognised
phrase says so and its action opens the Library, and a contradiction is explained with neither word
dropped quietly. Four classes, one scenario each, because this suite runs one JVM per class: a JVM
that has already driven several activities drops an injected touch silently, so the controls are
pressed through their own semantics action.

`DescribeMixRenderTest` (GitHub channel) writes two frames of the same understood phrase, dark and
light. What they cannot show is the same limit every frame here has: no device, no finger, and no
animation.

## Home-screen widget tests (Robolectric, JVM)

`app/src/test/java/dev/nightfall`, run under both channels in CI and in the API 36 job:

- `WidgetStoppedToPlayTest`: from a fresh install, the widget reads `Stopped` while the runtime
  reports a stopped mix; a tap on the widget — through `SessionToggle`, a real `MediaController`
  and the real `PlaybackService` — starts playback, the float sink receives non-silent samples,
  and the widget then reads `Playing` with the pause glyph and the description "Pause soundscape.
  Playing.".
- `WidgetPlayingToPauseTest`: a tap while playing pauses the session, the widget reads `Paused`,
  and a 250 ms window after the block already in flight writes zero samples. The label alone
  could lie about running audio; the sample count cannot.
- `WidgetPausedToPlayTest`: a tap on a paused widget resumes the loaded mix rather than starting
  another one — the layer count is compared across the resume.
- `WidgetFollowsSessionTest`: no tap happens anywhere. Home's pause control, then the media
  session resumed behind the notification, then "Stop all" (which must read `Stopped`, not
  `Paused`), then the service being destroyed while playing — the widget follows each one.
- `WidgetLayoutTest`: reads the provider declaration (no polling, one target cell, reconfigurable,
  both resize axes) and measures both layouts at the Pixel 7's cell sizes, 68×68 dp and 150×70 dp.
  Every corner of the button is required to lie inside the surface's 20 dp rounded rect, the label
  must not be ellipsised, and the label must sit beside the button in the wide layout.
- `WidgetTapModeTest`: the two tap behaviours are two intents — a broadcast to the provider with
  no window, or an activity intent with `NEW_TASK` and no action — the announced action follows the
  tap mode ("Open Nightfall. Playing." rather than a pause that will not happen), and the choice
  survives an edit and dies with the widget.
- `WidgetRebootStateTest`: a state written an hour into a previous boot reads as stopped, stays
  stopped once this boot's uptime passes that mark, and is replaced on disk rather than skipped
  past — the window in which a skip-over guard would resurrect "playing".
- `WidgetCompactSelectionTest` (API 30 sandbox): before Android 12 there is no size-keyed map, so
  the widget reads the launcher's reported width and picks the layout — one cell gets the compact
  one, two cells the wide one, and a resize swaps them.
- `WidgetConfigureTest`: the configure screen is driven as a person drives it; picking "Open
  Nightfall" and pressing Done records the choice, returns `RESULT_OK` with the widget id, and a
  second visit keeps the behaviour the widget already had. A screen opened with no widget id
  answers cancelled and adds nothing.

`app/src/testGithub/java/dev/nightfall/render/WidgetRenderTest` draws the widget itself — real
`RemoteViews`, real Skia canvas, the launcher's `xxhdpi` density — at 1x1 and 2x1 in both theme
variants, writes them to `build/screenshots/github`, and fails if a frame has too few colours or
if light and dark come out identical.

What none of this can show: a launcher's own corner radius and cell padding, the wallpaper behind
the widget, or the bind that creates the service when Nightfall is not running. Robolectric never
starts a service by binding, so the tests create the service and hand its binder to the bind.

## Android 16 (API 36) compatibility

`compileSdk` and `targetSdk` are 36 from this change; `minSdk` stays 26. The build
moves with them: **Android Gradle plugin 8.10.1**, which is the first line whose
release notes state that the maximum API level it supports is 36, paired with the
**Gradle 8.11.1** the wrapper already pinned (8.10's minimum is exactly 8.11.1, so
the wrapper — and its distribution checksum — did not move). Kotlin, the Compose
BOM and every dependency stay where they were.

Targeting 16 turns on the behaviours below. Each one was checked against the
platform note that introduces it, and each is either already satisfied by the code
that was there or covered by a test that measures it.

- **Edge to edge, with no opt-out.** "For apps targeting Android 16 (API level 36),
  `R.attr#windowOptOutEdgeToEdgeEnforcement` is deprecated and disabled, and your
  app can't opt-out of going edge-to-edge." The app never set that attribute and
  has always called `enableEdgeToEdge` in `MainActivity.kt`; what the change puts on
  it is the insets. All five tabs and the layer options inside them are drawn by one
  `Scaffold`, whose content padding is the system-bar inset, and the navigation bar
  carries its own bottom inset; `UpdateOverlay` is the only thing drawn outside
  that `Scaffold` and it calls `statusBarsPadding`. `SystemBarInsetsRenderTest`
  hands the window a 100 px status bar and a 100 px gesture bar and measures both
  moves: the header lands exactly 100 px lower, the navigation bar stays above the
  gesture bar, and the frame with bars is written beside the store set as
  `app/build/screenshots/github/07-home-with-system-bars.png`.
- **Predictive back by default.** "For apps targeting Android 16 (API level 36) or
  higher ... the predictive back system animations ... are enabled by default.
  Additionally, `onBackPressed` is not called and `KeyEvent.KEYCODE_BACK` is not
  dispatched anymore." The app's only back handling is `BackHandler`
  (`NightfallScreen.kt:88`), which registers on `OnBackPressedDispatcher` — the API
  predictive back drives — so nothing was reading the key event that stops
  arriving. `BackGestureTest` drives the dispatcher the way a committed gesture
  does: back on a tab returns to Home, back on Home closes the screen, and after
  the screen is finished the audio thread is still writing samples and the
  foreground service has not stopped itself.
- **Fixed-rate work scheduling.** "When targeting Android 16, at most one missed
  execution of `scheduleAtFixedRate` is immediately executed when the app returns to
  a valid lifecycle." Nothing in `app/` or `core/` schedules fixed-rate work: no
  `WorkManager`, `JobScheduler`, `AlarmManager`, `ScheduledExecutor` or
  `scheduleAtFixedRate` call exists, and the sleep timer is a pure function of
  `elapsedRealtime` in `core`.
- **Adaptive layouts on large screens.** "For apps targeting Android 16 (API level
  36), orientation, resizability, and aspect ratio restrictions no longer apply on
  displays with smallest width >= 600dp." The manifest declares no
  `screenOrientation`, `resizableActivity` or aspect-ratio attribute, so there is
  nothing to stop applying; what the change can expose is a wide, short window this
  app has never drawn. `WideScreenRenderTest` draws the mixer and the catalogue at
  914×411 dp, writes them beside the store set as `08-home-wide.png` and
  `09-library-wide.png`, and asserts the catalogue is still reachable.
- **Elegant font APIs.** "Android 16 deprecates the `elegantTextHeight` attribute,
  and the attribute will be ignored once your app targets Android 16." The app sets
  no `TextView` font attributes at all: every string is Compose text, and the
  attribute has no Compose equivalent.
- **Unchanged, and required either way:** the notification runtime permission is
  already requested on API 33+ (`MainActivity.kt`), and playback declares the
  `mediaPlayback` foreground-service type with `FOREGROUND_SERVICE_MEDIA_PLAYBACK`.

Not applicable, with the reason: the health and fitness permissions (no
`BODY_SENSORS`), the Bluetooth bond-loss intents (no Bluetooth code), MediaStore
version lockdown (no `MediaStore` use), and GPU syscall filtering (the app issues no
Mali ioctls). Local Network Permission and Safer Intents are both opt-in in Android
16 and the app opts into neither; the updater's only socket is an HTTPS request to
GitHub on the public internet, not a local network address.

The 16 KB page-size change is the one that needed measuring rather than reading,
because the app does carry native code: `libandroidx.graphics.path.so` and
`libdatastore_shared_counter.so`, four ABIs each, from AndroidX. Both are aligned in
the release APK — `zipalign -c -P 16` reports every `.so` `(OK)` and
`readelf -l` shows a `p_align` of `0x4000` — so Android 16 runs the app directly
instead of offering it page-size compatibility mode.

Two runtimes, two jobs. Robolectric's SDK 36 sandbox refuses to start on the
Temurin 17 that builds the release APK and the F-Droid recipe ("Android SDK 36
requires Java 21"), so the `unit` job keeps running the whole suite on the
**API 35 runtime** with the app's `targetSdk` at 36, and it is what ships. The
`api36` job runs the same tests on Temurin 21 with the **API 36 runtime**: the
platform classes are Android 16's own rather than 15's.

What the 36 sandbox adds is measured, not asserted in prose: on API 36 the
window's back dispatcher is a `ProxyOnBackInvokedDispatcher` that forwards to a
`WindowOnBackInvokedDispatcher` once the view is attached, the app has a callback
registered on it at `PRIORITY_DEFAULT` (the priority AndroidX's `ComponentActivity`
uses), and invoking that callback — what the system does when a predictive-back
gesture commits — returns to Home without finishing the activity, with the PCM
worker still writing more samples after the screen closed and `PlaybackService`
not stopped by itself. The same runtime is handed a 132 px
status bar and a 96 px gesture bar: the header moves from 16 px to 148 px and the
navigation bar's bottom from 463 px to 367 px, so the screens consume the window's
own non-zero insets on a platform that no longer allows the edge-to-edge opt-out.

On the 35 runtime the two scenarios are reported skipped rather than passed, so
the `api36` job checks its own result: a step after Gradle fails the job unless
both flavours' `TEST-dev.nightfall.Android16RuntimeTest.xml` reports
`tests="2" skipped="0"`, which is what stops a job that lost the sandbox property
from staying green while measuring nothing. Breaking the app's `BackHandler` turns
the predictive-back assertion red ("back reported through OnBackInvokedDispatcher
closed the screen instead of returning to Home"), which is what makes it an
assertion rather than a re-run.

What this still does not prove: a phone. No gesture is generated, no system bar is
real, and `SystemClock` is virtual. Predictive back and the insets above are
measured on a JVM against the 36 platform classes; whether a physical Android 16
device reports the same insets and animation stays unverified and is part of the
hardware list below. The `unit` job's runtime is unchanged: on Temurin 17 those
two scenarios are skipped and every other test still runs on API 35.

## Update channel that was not exercised

The install path was not run on hardware. This workspace has no `/dev/kvm`, so no
emulator and no device was available: `PackageInstaller` sessions, the
`STATUS_PENDING_USER_ACTION` fallback, the "install unknown apps" screen and the
post-install restart are described from Android's documented behaviour, not from a
measured run. Nothing here claims a silent install was observed.

The same applies to everything this release adds around that path: no install, no
unattended restart and no post-install "What's new" has been observed on a device.
The automatic download of a published release, the waiting state that follows it
while audio plays, the install that a play-to-pause transition triggers, the
resumption of a verified download after the process was killed, and the once-only
changelog on the next launch are all covered as rules and state transitions in JVM
tests in `app/src/testGithub/java/dev/nightfall/update` and not as observed device
behaviour. The Compose
surfaces — the Settings toggle, the waiting row and the changelog dialog — were
compiled and linted, never rendered on a screen. The commit-time re-check is
tested as an ordering over a fake session, not against Android's installer.

Also unverified: a real download of a published release from GitHub (the tests use
a local server with the same protocol), behaviour behind a captive portal or a
proxy, and how each OEM image prompts. Releasing a version with this channel and
installing it on a physical device is the check that closes this gap.

## Hidden diagnostics that were not exercised

The diagnostics surface was drawn and driven on a JVM and never on a phone. The gesture is measured
against the real Settings screen, but Robolectric supplies its own touch dispatch and its own clock;
whether five real taps inside three seconds feel like a natural hidden gesture, and whether the
version row still reads as ordinary copy with the gesture on it, is not something a JVM can answer.

Three things in the collection path have no measurement behind them at all. `ActivityManager
.getHistoricalProcessExitReasons` is called on API 30 and newer and returns nothing meaningful under
Robolectric, so no crash and no ANR record has ever been read out of a real device by this code; the
token mapping is written from the platform's documented reason codes. The share sheet was never
opened: `Share report` builds a `text/plain` `ACTION_SEND` intent and starts a chooser, and no test
asserts that a device routes it. And playback sessions, playback failures and update outcomes are
recorded as subscribers to flows that the JVM tests drive by hand — the wiring between a real night's
playback and a journal entry has not been observed on hardware.

What is verified is the part that could quietly become a hoard or a leak: the caps, the oldest-first
drop, the emptiness before the switch is on, the erase, the closed token set, and the absence of the
whole package from the F-Droid APK.

## Pending hardware checks

Verify the public package on a physical Pixel 7 with the intended Bluetooth
sleep mask/headphones: media buttons, disconnect/reconnect, focus interruption,
app navigation, configuration changes, lock-screen controls, independent layer
adjustments, timer expiration, acoustic quality and an overnight battery/
underrun run. Manufacturer-independent all-night playback is not guaranteed.

## Reproduce

```sh
./gradlew :core:test :app:testGithubDebugUnitTest :app:testFdroidDebugUnitTest \
  :app:assembleGithubRelease :app:assembleFdroidRelease :app:lintRelease
python3 tools/check_release.py --apk app/build/outputs/apk/github/release/app-github-release-unsigned.apk --fdroid-apk app/build/outputs/apk/fdroid/release/app-fdroid-release-unsigned.apk
```

The core acceptance test creates `artifacts/nine-layer-dream.wav` and host JVM
render measurements. The playback lifecycle tests report under
`app/build/reports/tests/testGithubDebugUnitTest/` and
`app/build/reports/tests/testFdroidDebugUnitTest/`. Neither is a Pixel 7 CPU,
battery or listening result. `:app:connectedGithubDebugAndroidTest` is no longer
part of the record: there is no instrumented test left, and no `/dev/kvm` on the
machines that run these checks.
