# Changelog

## 2.15.1 — 2026-12-03

- fix: hold the ring's window to what the producer wrote, so a wrap read arrives on a busy host (#79)

## 2.15 — 2026-12-03

- sounds: let a person hear the brightness ceiling and the beds rebuilt since v2.10 (#77)

## 2.14 — 2026-12-02

- sounds: keep the brightness slider from pushing a bed back to flat (#72)

## 2.13 — 2026-12-01

- sounds: give Piano Rain its piano back after three bed rebuilds (#71)

## 2.12 — 2026-12-01

- sounds: thirteen hums become thirteen machines, and each shaping preset says what it is (#70)

## 2.11 — 2026-11-30

- sounds: stop the wind, winter, storm, fire and water beds running flat to Nyquist (#69)

## 2.10 — 2026-11-30

- sounds: rebuild the rain bed on a tilted pink source and soften the drops (#68)
- feat: generate the landing page from the release it describes (#67)

## 2.9 — 2026-11-29

- feat: let people choose the app's language, not only inherit the phone's (#65)

## 2.8 — 2026-11-28

- feat: add a Spanish interface with a parity guard (#63)

## 2.7.1 — 2026-11-25

- ci: retry a failed publish once, from a workflow that runs after it (#61)

## 2.7 — 2026-11-24

- feat: a sleep timer that ends at a clock time, not only after a duration (#59)

## 2.6.3 — 2026-11-23

- docs: let people hear the app before installing it (#57)

## 2.6.2 — 2026-11-23

- fix: wrap Home's transport line instead of ellipsizing it at 200% text (#56)

## 2.6.1 — 2026-11-22

- fix: give every control a spoken name and state, a 48dp target and a readable groove (#54)

## 2.6 — 2026-11-22

- feat: a Quick Settings tile for play/pause (#52)

## 2.5 — 2026-11-21

- ui: show a first-run card with three ways in, once (#49)

## 2.4 — 2026-11-20

- feat: themed nights, presets that are a plan over the night (#48)

## 2.3 — 2026-11-19

- feat: type what you want and get a mix, resolved on the device (#47)

## 2.2.2 — 2026-11-19

- fix: give decoder failures their own journal event (#46)

## 2.2.1 — 2026-11-19

- fix: pause and release the output track only from the thread that owns it (#45)

## 2.2 — 2026-11-19

- ui: make the library navigable with pinned filters, sticky sections and a collapsible outline (#40)

## 2.1.2 — 2026-11-19

- test: guard the level trim table against silent drift (#43)

## 2.1.1 — 2026-11-19

- docs: bring the site and launch copy up to Nightfall 2.0 (#42)

## 2.1 — 2026-11-19

- sounds: add four fire and four water entries, regenerate the level trims (#41)

## 2.0 — 2026-11-19

- feat!: Nightfall 2.0 (#39)

## 1.13 — 2026-11-19

- feat: endless night, an engine that evolves a mix over hours (#35)

## 1.12 — 2026-11-19

- sounds: ship the field recordings as Opus and drop 77 MB of PCM (#38)

## 1.11 — 2026-11-19

- feat: home-screen play/pause widget with a configurable tap (#36)

## 1.10 — 2026-11-19

- feat: add the hidden, opt-in diagnostics journal (#37)

## 1.9.5 — 2026-11-19

- fix: give the two counts that can be one a plural form (#34)

## 1.9.4 — 2026-11-19

- refactor: extract every UI string into resources, and guard the next one (#33)
- docs: the playback-lifecycle scenario count is eleven, not ten (#32)

## 1.9.3 — 2026-11-19

- test: count open decoders per test so a neighbour's teardown cannot break the assertion (#31)

## 1.9.2 — 2026-11-19

- test: run the app suite on an API 36 runtime in CI (#30)

## 1.9.1 — 2026-11-18

- fix: target Android 16, and prove what an API 36 target turns on (#29)

## 1.9 — 2026-11-18

- docs: correct the public copy against v1.8.2, and the counts that moved (#28)
- docs: re-measure the launch kit against v1.8.2 and show the real screens (#27)
- sounds: give every water, wind and winter name its own texture (#25)
- test: wait on the decoder counters instead of sleeping on them (#26)
- release: publish both channels' R8 mapping files as release assets (#24)
- test(release): read the updater entry points from the directory, not a list (#23)

## 1.8.2 — 2026-11-18

- fix: stop reporting a superseded save as a failed one (#22)

## 1.8.1 — 2026-11-18

- test: prove an eight-hour night through the real render path (#21)

## 1.8 — 2026-11-18

- sounds: add the Opus decode path behind a build flag, off by default (#20)

## 1.7.1 — 2026-11-18

- test(screenshots): render the real screens to PNGs on the JVM, and make them the store set (#19)

## 1.7 — 2026-11-18

- sounds: stop the music repeating one four-chord phrase all night (#18)

## 1.6 — 2026-11-18

- feat(update): install new releases on their own, and show what changed (#15)
- sounds: stop the bundled recordings and the wind repeating on a fixed cycle (#17)

## 1.5.2 — 2026-11-18

- fix(build): enable R8 minification and resource shrinking (#16)

## 1.5.1 — 2026-11-18

- docs: rewrite the README as a front door whose every claim is checkable (#14)

## 1.5 — 2026-11-18

- feat(release): publish the F-Droid flavour APK beside the update options (#13)

## 1.4 — 2026-11-18

- sounds: level-match the catalogue and presets, distinguish names, fill preset gaps (#11)
- test: run the playback lifecycle scenarios on Robolectric, ready for CI (#8)

## 1.3.1 — 2026-11-18

- docs: launch kit with verified channel rules, an IzzyOnDroid request, and a no-JS landing page (#12)

## 1.3 — 2026-11-18

- feat(update): one-tap in-app updates on the GitHub channel, no updater in the F-Droid build (#2)

## 1.2.1 — 2026-11-18

- fix: type the output route and the library filter so wording decides nothing (#9)

## 1.2 — 2026-11-18

- sounds: loudness-matched levels, a measured true-peak ceiling and an allocation-free render path (#5)
- fix: show the installed version, name the real control, and stop counting wrong (#7)

## 1.1.3 — 2026-11-18

- docs: inventory every user-visible string and stage the localization extraction (#6)

## 1.1.2 — 2026-11-18

- docs: add contributor, security, roadmap and launch surface (#4)

## 1.1.1 — 2026-11-18

- Audit F-Droid metadata and record two-machine release reproduction (#3)

## 1.1 — 2026-11-18

- ui: rebuild the mixer layer list for per-row state and visible options (#1)

## 1.0.1.2 — 2026-11-12

- hotfix(release): verify signing identity before automatic publication

## 1.0.1.1 — 2026-11-12

- hotfix(release): accept formatted F-Droid version entries

## 1.0.1 — 2026-11-12

- build(release): add signed APK options and four-level release automation

## 1.0

- First public source release of the native offline sleep mixer.
- Independent layers, colored noise, stochastic weather and original ambient music.
- Local presets, JSON exchange, composition studio, sleep timers and smooth fades.
- Foreground media service and Android media controls.
- Three-minute minimum recording cycles with documented free audio licenses.
- Public release ID `io.github.camjampng.nightfall`; earlier development APKs used
  `dev.nightfall` and can export their mixes for import into this release.
- MIT code license with an explicitly voluntary commercial-courtesy request.
