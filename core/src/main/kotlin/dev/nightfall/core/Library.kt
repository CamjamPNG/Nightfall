// SPDX-License-Identifier: MIT
package dev.nightfall.core

/**
 * One catalogue entry.
 *
 * [intensity], [brightness] and [eventRate] are the layer defaults for the knobs the synthesis for
 * [kind] actually reads, so a name behaves the way it is named: a strong wind is brighter than a
 * breeze, heavy rain has denser drops than drizzle, ice storm lands harder than sleet, and thunder's
 * interval follows how frequent the name says it is. Output level is not decided here: `Levels` owns
 * that, so changing a source's character does not change how loud its slider is (re-run
 * `LevelCalibrationTest` when these defaults change).
 */
data class Sound(
    val id: String,
    val name: String,
    val category: String,
    val kind: String,
    val variant: Int = 0,
    val intensity: Float = .5f,
    val brightness: Float = .5f,
    val eventRate: Float = .4f,
    val description: String = "Locally synthesized",
    val asset: String? = null,
) {
    val music
        get() = kind == "music"

    val available
        get() = kind != "unavailable"
}

object Library {
    private val synthesis = "Continuous spectral synthesis"


    private fun entry(
        name: String,
        category: String,
        kind: String,
        variant: Int = 0,
        intensity: Float = .5f,
        brightness: Float = .5f,
        eventRate: Float = .4f,
        description: String = synthesis,
        asset: String? = null,
    ) =
        Sound(
            slug(name),
            name,
            category,
            kind,
            variant,
            intensity,
            brightness,
            eventRate,
            description = description,
            asset = asset,
        )

    private fun recording(name: String, category: String) =
        entry(
            name,
            category,
            "recording",
            description = "Bundled field recording • see Audio credits",
            asset = slug(name),
        )

    val all: List<Sound> = buildList {
        listOf(
                "White",
                "Pink",
                "Brown",
                "Red",
                "Blue",
                "Violet",
                "Purple",
                "Gray",
                "Green",
                "Black",
                "Velvet",
            )
            .forEachIndexed { i, n ->
                add(
                    entry(
                        n,
                        "Noise",
                        "noise",
                        i,
                        description =
                            when (i) {
                                2 -> "1/f² spectrum. Red noise is another name for this spectrum"
                                3 -> "1/f² spectrum. Red noise is another name for brown noise"
                                5 -> "Differentiated white noise. Purple noise is the same spectrum"
                                6 -> "Differentiated white noise. Purple and violet name one spectrum"
                                7 ->
                                    "Shaping preset, not a standard colour: a low rumble with a thin veil of white over it"
                                8 ->
                                    "Shaping preset, not a standard colour: a band around 1 kHz, thin at both ends"
                                9 ->
                                    "Shaping preset, not a standard colour: sub-bass rumble only, almost nothing above 30 Hz"
                                10 ->
                                    "Shaping preset, not a standard colour: white-noise spectrum built from sparse clicks"
                                else -> synthesis
                            },
                    )
                )
            }
        listOf(
                "Light drizzle" to .12f,
                "Moderate rain" to .40f,
                "Heavy rain" to .85f,
                "Rain on window" to .30f,
                "Rain on tent" to .55f,
                "Rain on leaves" to .45f,
                "Rain on metal roof" to .90f,
                "Rain on car roof" to .70f,
                "Rain in forest" to .25f,
                "Rain over distant ocean" to .15f,
            )
            .forEachIndexed { i, (n, rate) ->
                add(entry(n, "Rain", "rain", i, eventRate = rate))
            }
        listOf(
                Triple("Distant thunder", .15f, .4f),
                Triple("Rolling thunder", .30f, .5f),
                Triple("Close thunder", .50f, .7f),
                Triple("Thunderstorm", .55f, .5f),
                Triple("Occasional lightning-associated thunder", .05f, .4f),
                Triple("Tropical storm", .70f, .5f),
                Triple("Severe rainstorm", .90f, .5f),
                Triple("Windy thunderstorm", .60f, .5f),
            )
            .forEachIndexed { i, (n, rate, intensity) ->
                add(entry(n, "Storms", "thunder", i, intensity = intensity, eventRate = rate))
            }
        listOf(
                Triple("Blizzard", .70f, .50f),
                Triple("Gentle snowfall atmosphere", .30f, .08f),
                Triple("Heavy snowfall with wind", .85f, .70f),
                Triple("Hail", .80f, .85f),
                Triple("Sleet", .60f, .45f),
                Triple("Ice storm", .75f, .95f),
                Triple("Arctic wind", .55f, .15f),
                Triple("Snow against windows", .40f, .30f),
            )
            .forEachIndexed { i, (n, bright, rate) ->
                add(entry(n, "Winter", "winter", i, brightness = bright, eventRate = rate))
            }
        listOf(
                Triple("Gentle breeze", .20f, .35f),
                Triple("Strong wind", .60f, .85f),
                Triple("Wind through pine trees", .45f, .75f),
                Triple("Wind through deciduous trees", .50f, .70f),
                Triple("Mountain wind", .35f, .80f),
                Triple("Ocean wind", .30f, .65f),
                Triple("Wind against cabin walls", .10f, .50f),
                Triple("Howling wind", .90f, .90f),
            )
            .forEachIndexed { i, (n, bright, intensity) ->
                add(entry(n, "Wind", "wind", i, intensity = intensity, brightness = bright))
            }
        listOf(
                "Ocean waves" to
                    "Rolling surf: a slow swell, a long low wash and a little spray",
                "Beaches" to "Wash on sand: a faster swell with more spray than open surf",
                "Streams" to "Fast shallow water: mostly midband hiss with a quick flutter",
                "Rivers" to "Wider water moving slowly: a low body with a gentle roll",
                "Waterfalls" to "Falling water: a heavy low roar under a dense bright spray",
                "Lakes" to "Still water: a soft low body with ripples barely moving",
                "Rapids" to "Fast shallow water over rocks: a bright chatter with a quick swell",
                "Creeks" to "Small water winding over stones: a gurgling midband bed",
                "Waves on shingle" to
                    "Slow surf on a stone shore: a deep swell with a fine grit over it",
                "Lapping water" to
                    "Water moving against a hull or a stone edge: slow low laps, little hiss",
            )
            .forEachIndexed { i, (n, description) ->
                add(entry(n, "Nature", "water", i, description = description))
            }
        listOf(
                Triple("Wind in leaves", .70f, .45f),
                Triple("Caves", .02f, .40f),
                Triple("Mountain ambience", .50f, .60f),
            )
            // Variants 8 to 10: these three shared the first three slots with the breeze, the strong
            // wind and the pines, which made them nearly the same texture with a different filter.
            .forEachIndexed { i, (n, bright, intensity) ->
                add(entry(n, "Nature", "wind", i + 8, intensity = intensity, brightness = bright))
            }
        listOf("Campfires" to .25f, "Crackling wood" to .85f).forEachIndexed { i, (n, rate) ->
            add(entry(n, "Nature", "fire", i, eventRate = rate))
        }
        // The four later fire names are their own textures too, not one crackle behind a different
        // filter: the variant decides how dull the bed is, how fast a pop dies away and how high it
        // rings.
        listOf("Embers" to .35f, "Wood stove" to .45f, "Fire pit" to .60f, "Bonfire" to .90f)
            .forEachIndexed { i, (n, rate) -> add(entry(n, "Nature", "fire", i + 2, eventRate = rate)) }
        // Field recordings are explicitly distinct from physical-model textures.
        listOf("Forest birds", "Crickets", "Frogs", "Nighttime forest").forEach {
            add(recording(it, "Nature"))
        }
        add(entry("Fireplace", "Indoor", "fire", 0, eventRate = .50f))
        // The hum model derives its motor rumble from `variant`, so the index is unique per entry:
        // reusing one index across groups made nine of the thirteen hums the identical signal.
        listOf(
                "Box fan" to 0,
                "Ceiling fan" to 2,
                "Air conditioner" to 3,
                "Air purifier" to 4,
                "Heating system" to 5,
                "Quiet room" to 6,
            )
            .forEach { (n, v) -> add(entry(n, "Indoor", "hum", v)) }
        add(
            Sound(
                "distant-household-ambience",
                "Distant household ambience",
                "Indoor",
                "unavailable",
                description = "Recording not bundled; no substitute audio",
            )
        )
        add(entry("Ticking clock", "Indoor", "clock", 0))
        listOf(
                "Airplane cabin" to 7,
                "Train interior" to 1,
                "Ship cabin" to 8,
                "Distant train" to 9,
                "Gentle vehicle ambience" to 10,
            )
            .forEach { (n, v) -> add(entry(n, "Travel", "hum", v)) }
        add(recording("Quiet library", "Other"))
        add(recording("Distant city rain", "Other"))
        add(recording("Soft coffee-shop ambience", "Other"))
        listOf("Space-themed soundscape" to 11, "Gentle mechanical hum" to 12).forEach { (n, v) ->
            add(entry(n, "Other", "hum", v))
        }
        val names =
            listOf(
                "432 Hz ambient music",
                "440 Hz ambient music",
                "Lo-fi sleep music",
                "Soft piano",
                "Minimalist piano",
                "Gentle music box",
                "Soft synth pads",
                "Warm analog-style synth",
                "Space ambience",
                "Dreamy atmospheric music",
                "Soft strings",
                "Gentle bells",
                "Meditation drones",
                "Singing-bowl-style synthesis",
                "Generative lullabies",
                "Slow percussion-free lo-fi",
                "Gentle lo-fi",
                "Evolving cinematic ambient textures",
            )
        names.forEachIndexed { i, n -> add(entry(n, "Music", "music", i)) }
        add(
            Sound(
                "binaural",
                "Binaural tones",
                "Music",
                "binaural",
                description =
                    "200 Hz carrier; frequency difference adjustable 1–20 Hz. Stereo headphones required. Sleep-stage and healing benefits are not established.",
            )
        )
    }
    val byId = all.associateBy { it.id }

    fun slug(n: String) = n.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

    /**
     * Every music profile gets its own key, mode, tempo, density and texture. Measured before this
     * table existed: five pairs or triples of profiles produced byte-identical output (Space
     * ambience / Dreamy atmospheric / Evolving cinematic, Lo-fi / Warm analog, Music box / Bells),
     * and every profile shared key 0, major mode and the same delay settings.
     */
    private fun music(config: MusicConfig, variant: Int) =
        when (variant) {
            0 -> config.copy(key = 2, tempo = 44f, density = .35f, complexity = .5f, reverb = .5f, delay = .25f)
            1 -> config.copy(key = 9, tempo = 52f, density = .30f, complexity = .4f, reverb = .45f, delay = .20f)
            2 -> config.copy(key = 0, tempo = 42f, density = .45f, delay = .35f, reverb = .3f)
            3 -> config.copy(key = 5, tempo = 50f, density = .35f, reverb = .4f, delay = .25f)
            4 -> config.copy(key = 10, minor = true, tempo = 30f, density = .18f, reverb = .45f)
            5 -> config.copy(key = 7, tempo = 58f, density = .40f, reverb = .3f)
            6 -> config.copy(key = 4, tempo = 40f, density = .30f, reverb = .6f, delay = .3f, melody = false)
            7 -> config.copy(key = 8, tempo = 36f, density = .50f, delay = .3f)
            8 ->
                config.copy(
                    key = 11,
                    minor = true,
                    tempo = 34f,
                    density = .30f,
                    reverb = .7f,
                    delay = .4f,
                    melody = false,
                )
            9 -> config.copy(key = 3, tempo = 62f, density = .30f, reverb = .6f)
            10 -> config.copy(key = 6, tempo = 48f, density = .40f, reverb = .5f)
            11 -> config.copy(key = 1, tempo = 66f, density = .25f, reverb = .35f)
            12 ->
                config.copy(
                    key = 0,
                    minor = true,
                    tempo = 28f,
                    density = .15f,
                    reverb = .55f,
                    melody = false,
                )
            13 ->
                config.copy(key = 9, tempo = 26f, density = .20f, complexity = .3f, reverb = .5f)
            14 ->
                config.copy(
                    key = 2,
                    tempo = 54f,
                    density = .65f,
                    complexity = .6f,
                    randomness = .7f,
                )
            15 -> config.copy(key = 7, tempo = 32f, density = .30f, delay = .35f, reverb = .4f)
            16 -> config.copy(key = 5, tempo = 56f, density = .60f, percussion = true, reverb = .3f)
            else ->
                config.copy(
                    key = 10,
                    tempo = 38f,
                    density = .55f,
                    complexity = .65f,
                    reverb = .75f,
                    delay = .45f,
                )
        }

    private fun musicConfig(s: Sound, seed: Long): MusicConfig =
        music(
            MusicConfig(
                tuning = if (s.variant == 0) 432f else 440f,
                seed = seed,
                texture =
                    when (s.variant) {
                        2,
                        7,
                        15,
                        16 -> 2
                        3,
                        4,
                        14 -> 1
                        5,
                        11,
                        13 -> 3
                        10,
                        17 -> 4
                        else -> 0
                    },
            ),
            s.variant,
        )

    fun layer(id: String, gain: Float = .35f, unique: String = java.util.UUID.randomUUID().toString()): Layer {
        val s = byId.getValue(id)
        val seed = unique.hashCode().toLong()
        return Layer(
            unique,
            id,
            s.name,
            gain,
            width = if (s.kind == "binaural") 1f else .7f,
            intensity = s.intensity,
            brightness = s.brightness,
            eventRate = s.eventRate,
            music = if (s.music) musicConfig(s, seed) else MusicConfig(seed = seed),
        )
    }
}

object Presets {
    private fun Mix.at(master: Float) = copy(master = master)

    private fun p(name: String, vararg specs: Pair<String, Float>): Mix =
        Mix(
            Library.slug(name),
            name,
            specs.mapIndexed { i, (id, g) ->
                Library.layer(id, g, "${Library.slug(name)}-$i").let {
                    if (id == "432-hz-ambient-music" || id == "440-hz-ambient-music")
                        it.copy(music = it.music.copy(seed = 42))
                    else it
                }
            },
        )

    /**
     * A themed night: the preset's layers are everything its phases can ask for, and its plan says
     * what plays when.
     *
     * A phase's number is the share of that layer's own gain it plays at, so the slider still means
     * what it says and a phase changes the mix's balance instead of its level. The gains are the
     * opening phase's balance, which is what `presetsShareOneOutputLevel` measures; the later phases
     * are scaled to nearly the same total power, so the mixer's compensation only has to undo the
     * couple of decibels a phase change takes away (measured by `ThemedNightRunTest`).
     */
    private fun theme(
        name: String,
        layers: List<Pair<String, Float>>,
        phases: List<Pair<Float, List<Pair<String, Float>>>>,
    ): Mix {
        val slug = Library.slug(name)
        fun id(soundId: String) = "$slug@$soundId"
        return Mix(
            id = slug,
            name = name,
            layers = layers.map { (soundId, gain) -> Library.layer(soundId, gain, id(soundId)) },
            endless =
                EndlessConfig(
                    enabled = true,
                    phases =
                        phases.map { (start, targets) ->
                            NightPhase(
                                start,
                                targets.map { (soundId, level) -> NightPhaseLayer(id(soundId), level) },
                            )
                        },
                ),
        )
    }

    /**
     * Every preset is trimmed to the same measured loudness — −24 LUFS integrated, a minute of audio
     * averaged over four seed draws — so switching presets no longer jumps, and every advertised
     * layer sits within 12 LU of the loudest layer it is mixed with, which is also the widest gain
     * ratio the presets use. The layer gains set balance; `master` is the per-preset level trim, and
     * the one preset that cannot reach the target through gains alone (ocean-waves would exceed 1.0)
     * carries the remainder there. Measured by `CatalogueQualityTest`.
     */
    val all =
        listOf(
            p("Quiet Skies", "432-hz-ambient-music" to .56f, "light-drizzle" to .85f).at(.49f),
            p("Cozy Cabin", "fireplace" to .80f, "blizzard" to .45f, "gentle-breeze" to .45f)
                .at(.49f),
            p("Rainy Lo-fi", "lo-fi-sleep-music" to .68f, "moderate-rain" to .68f, "brown" to .38f)
                .at(.47f),
            p("Deep Sleep Noise", "brown" to .60f, "pink" to .25f).at(.77f),
            p("Ocean Night", "ocean-waves" to 1f, "gentle-breeze" to .44f).at(.46f),
            p(
                    "Storm Watch",
                    "moderate-rain" to .87f,
                    "rolling-thunder" to .48f,
                    "strong-wind" to .39f,
                )
                .at(.43f),
            p("Winter Storm", "hail" to .44f, "blizzard" to .62f, "fireplace" to .70f).at(.47f),
            p(
                    "Forest Cabin",
                    "wind-through-pine-trees" to .50f,
                    "fireplace" to .67f,
                    "crickets" to .42f,
                )
                .at(.52f),
            p("Space Drift", "440-hz-ambient-music" to .79f, "soft-synth-pads" to .68f).at(.48f),
            p("Airplane Sleep", "airplane-cabin" to .94f, "brown" to .28f).at(.49f),
            p("Mountain Stream", "rivers" to .80f, "wind-through-pine-trees" to .60f).at(.53f),
            // The rebuilt rain bed took 9 dB off the piano in the octaves the piano plays in: measured
            // against v2.9 through the same staging, the piano sat 1-3 dB above the rain from 160 to
            // 315 Hz and sat 6-8 dB under it once the bed had moved down, so a preset named for the
            // piano's notes had them behind a noise floor at the frequency they live at. Six decibels
            // move between the two layers and their summed power is unchanged to 0.4 dB, so the
            // preset keeps its level, and the piano now sits within 3 dB of the rain from 160 to
            // 315 Hz, which `PresetBalanceTest` holds. The master carries half a decibel less so the
            // preset stays inside the catalogue's 1 LU loudness band: the rebalance measured -23.6
            // LUFS against a quietest preset at -24.5, which is half of nothing left.
            p("Piano Rain", "soft-piano" to .90f, "rain-on-window" to .50f).at(.47f),
            p("Night Library", "quiet-library" to .59f, "moderate-rain" to .79f).at(.50f),
            p("Midnight Fire", "fireplace" to .79f, "minimalist-piano" to .53f).at(.51f),
            // Bundled recordings and the binaural tone that no earlier preset reached.
            p("Summer Night", "crickets" to .80f, "frogs" to .66f, "nighttime-forest" to .55f)
                .at(.43f),
            // The rain bed is a pinker, peakier signal than it was at the same loudness, so this
            // preset's master carries half a decibel less: measured by `NightRunTest`, which renders
            // eight hours of it and fails if the limiter ever engages.
            p("City Rain", "distant-city-rain" to .71f, "moderate-rain" to .54f, "distant-train" to .42f)
                .at(.45f),
            p("Coffee Shop", "soft-coffee-shop-ambience" to .73f, "quiet-library" to .51f, "distant-city-rain" to .37f)
                .at(.48f),
            p("Dawn Birds", "forest-birds" to .90f, "wind-in-leaves" to .68f).at(.42f),
            p("Binaural Drift", "binaural" to .69f, "432-hz-ambient-music" to .79f).at(.46f),
            p("Piano Only", "soft-piano" to .90f).at(.54f),
            // Themed nights, before the nine-layer default so a fresh install still opens on it. Each
            // one says what the night does. The level is held by the mixer, so a theme changes the
            // content of the night and not how loud it is — `ThemedNightRunTest` measures that.
            theme(
                    "Storm That Passes",
                    listOf(
                        "heavy-rain" to .52f,
                        "thunderstorm" to .45f,
                        "howling-wind" to .38f,
                        "moderate-rain" to .48f,
                        "rain-on-metal-roof" to .45f,
                        "rolling-thunder" to .38f,
                        "strong-wind" to .34f,
                        "light-drizzle" to .50f,
                        "rain-over-distant-ocean" to .62f,
                        "quiet-room" to .32f,
                    ),
                    listOf(
                        0f to
                            listOf(
                                "heavy-rain" to 1f,
                                "thunderstorm" to 1f,
                                "howling-wind" to 1f,
                            ),
                        120f to
                            listOf(
                                "moderate-rain" to .55f,
                                "rain-on-metal-roof" to .9f,
                                "rolling-thunder" to .55f,
                                "strong-wind" to .75f,
                            ),
                        240f to
                            listOf(
                                "light-drizzle" to 1f,
                                "moderate-rain" to .4f,
                                "rain-over-distant-ocean" to .6f,
                                "strong-wind" to .3f,
                            ),
                        420f to
                            listOf(
                                "rain-over-distant-ocean" to 1f,
                                "light-drizzle" to .35f,
                                "quiet-room" to .25f,
                            ),
                    ),
                )
                .at(.34f),
            theme(
                    "Rain That Calms",
                    listOf(
                        "moderate-rain" to .58f,
                        "rain-on-window" to .52f,
                        "rain-on-leaves" to .44f,
                        "light-drizzle" to .50f,
                        "quiet-room" to .50f,
                        "rain-over-distant-ocean" to .48f,
                    ),
                    listOf(
                        0f to
                            listOf(
                                "moderate-rain" to 1f,
                                "rain-on-window" to .6f,
                                "rain-on-leaves" to .5f,
                            ),
                        // The second phase is a window-led drizzle over a distant wash rather than
                        // the opening's moderate rain at another balance: with every rain name now
                        // built on the same tilted bed, two phases of the same three names sat
                        // 0.4 dB apart by band profile, which `ThemedNightTest` refuses.
                        90f to
                            listOf(
                                "rain-on-window" to 1f,
                                "rain-on-leaves" to .5f,
                                "rain-over-distant-ocean" to .6f,
                                "light-drizzle" to .4f,
                            ),
                        210f to
                            listOf(
                                "light-drizzle" to 1f,
                                "rain-on-window" to .3f,
                                "rain-on-leaves" to .6f,
                                "rain-over-distant-ocean" to .5f,
                            ),
                        360f to
                            listOf(
                                "quiet-room" to 1f,
                                "light-drizzle" to .4f,
                                "rain-over-distant-ocean" to .6f,
                            ),
                    ),
                )
                .at(.39f),
            theme(
                    "Forest Dusk",
                    listOf(
                        "forest-birds" to .55f,
                        "gentle-breeze" to .35f,
                        "wind-through-pine-trees" to .42f,
                        "crickets" to .50f,
                        "frogs" to .46f,
                        "nighttime-forest" to .52f,
                        "quiet-room" to .40f,
                    ),
                    listOf(
                        0f to
                            listOf(
                                "forest-birds" to 1f,
                                "gentle-breeze" to 1f,
                                "wind-through-pine-trees" to .7f,
                            ),
                        75f to
                            listOf(
                                "crickets" to 1f,
                                "wind-through-pine-trees" to .9f,
                                "gentle-breeze" to .5f,
                                "forest-birds" to .2f,
                            ),
                        150f to
                            listOf(
                                "frogs" to 1f,
                                "crickets" to .6f,
                                "nighttime-forest" to .8f,
                                "wind-through-pine-trees" to .4f,
                            ),
                        300f to
                            listOf(
                                "nighttime-forest" to 1f,
                                "frogs" to .4f,
                                "quiet-room" to .4f,
                                "gentle-breeze" to .4f,
                            ),
                    ),
                )
                .at(.42f),
            theme(
                    "Fire That Burns Down",
                    listOf(
                        "bonfire" to .55f,
                        "crackling-wood" to .50f,
                        "fireplace" to .46f,
                        "embers" to .56f,
                        "wood-stove" to .42f,
                        "soft-piano" to .36f,
                    ),
                    listOf(
                        0f to
                            listOf(
                                "bonfire" to 1f,
                                "crackling-wood" to 1f,
                                "fireplace" to .5f,
                            ),
                        90f to
                            listOf(
                                "crackling-wood" to 1f,
                                "fireplace" to 1f,
                                "bonfire" to .3f,
                                "embers" to .3f,
                            ),
                        180f to
                            listOf(
                                "fireplace" to 1f,
                                "embers" to .8f,
                                "wood-stove" to .7f,
                                "soft-piano" to .4f,
                            ),
                        360f to
                            listOf(
                                "embers" to 1f,
                                "wood-stove" to .6f,
                                "soft-piano" to .5f,
                            ),
                    ),
                )
                .at(.41f),
            p(
                "Nine-Layer Dream",
                "lo-fi-sleep-music" to .45f,
                "brown" to .30f,
                "moderate-rain" to .50f,
                "blizzard" to .34f,
                "hail" to .30f,
                "rolling-thunder" to .45f,
                "wind-through-pine-trees" to .40f,
                "fireplace" to .45f,
                "440-hz-ambient-music" to .30f,
            ).at(.40f),
        )
}
