// SPDX-License-Identifier: MIT
package dev.nightfall.core

import kotlin.math.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The three synthesis paths nothing had measured: the eleven noise colours, the thirteen hums, the
 * eighteen music profiles and the binaural pair.
 *
 * Each is held to something a person can check rather than to taste. Noise colours have a published
 * specification — white flat, pink falling 3 dB per octave, brown 6, blue rising 3, violet 6 — so a
 * colour is measured against its own name. Hums are motors in rooms: their energy belongs in the low
 * bands with a couple of partials over it, no flat top end, and two names must not be one machine. Music
 * is held to the four symptoms of ear-less synthesis — aliasing, a flat or rising top, a hard-edged
 * crest, and a mix that is really one tone — because that family has no specification to be checked
 * against.
 *
 * Every figure is read from [CatalogueMetrics] on a 20 s solo at layer gain 0.35 through `Levels`, the
 * same render the rain and family tables in the handoffs use, so a number here is comparable to theirs.
 * The thresholds are those measurements plus margin and are quoted beside each assertion.
 */
class SynthAuditTest {
    private fun ids(kind: String) = Library.all.filter { it.kind == kind }.map { it.id }

    private val noise = ids("noise")
    private val hums = ids("hum")
    private val music = ids("music")

    private fun signal(id: String, seconds: Double = 20.0) = CatalogueMetrics.solo(id, seconds, .35f)

    private fun report(name: String, body: String) {
        println(body)
        java.io.File("../artifacts").apply { mkdirs() }
        java.io.File("../artifacts/synth-audit-$name.txt").writeText(body)
    }

    /**
     * The named slope of each standard colour, dB per octave of energy per hertz. Red is brown's other
     * name and purple is violet's, which the library says in both descriptions, so those two pairs are
     * allowed to be identical signals; the creative presets below make no slope claim.
     */
    private val namedSlopes =
        mapOf(
            "white" to 0.0,
            "pink" to -3.0,
            "brown" to -6.0,
            "red" to -6.0,
            "blue" to 3.0,
            "violet" to 6.0,
            "purple" to 6.0,
        )

    @Test
    fun everyNoiseColourHoldsItsNamedSlope() {
        // Measured over 500 Hz-16 kHz: white -0.20, pink -3.21, brown and red -5.99, blue +2.57,
        // violet and purple +5.58 dB/octave per hertz. Every deviation from a name is under 0.45, and
        // the tolerance is 0.7 - the largest a one-third-octave fit over eleven bands can disagree
        // with itself across a re-render, doubled.
        val out = StringBuilder()
        out.append("%-9s %3s %8s %8s %8s %7s %7s %6s\n".format("colour", "var", "named", "per Hz", "per band", ">5k", "crest", "dc"))
        for (id in noise) {
            val s = signal(id)
            val perHz = CatalogueMetrics.densitySlopeDbPerOctave(s)
            val perBand = CatalogueMetrics.slopeDbPerOctave(s)
            out.append(
                String.format(
                    "%-9s %3d %8s %8.2f %8.2f %6.1f%% %7.1f %+.5f\n",
                    id,
                    Library.byId.getValue(id).variant,
                    namedSlopes[id]?.let { "%.1f".format(it) } ?: "-",
                    perHz,
                    perBand,
                    CatalogueMetrics.highBandShare(s) * 100,
                    CatalogueMetrics.crestFactorDb(s),
                    M.dcOffset(s),
                )
            )
            val named = namedSlopes[id] ?: continue
            assertEquals("$id slope per hertz", named, perHz, .7)
        }
        report("noise", out.toString())
    }

    @Test
    fun theCreativeNoisePresetsAreNotOneSound() {
        // Measured band-profile distances between the four shaping presets: gray/green 5.9 dB,
        // gray/black 9.6, gray/velvet 6.8, green/black 13.4, green/velvet 7.1, black/velvet 14.2 - and,
        // for the same measure, two rain names a person does distinguish sit 1.1 dB apart.
        val creative = listOf("gray", "green", "black", "velvet")
        val profiles = creative.associateWith { CatalogueMetrics.bandProfile(signal(it)) }
        val out = StringBuilder()
        var closest = Double.MAX_VALUE
        var closestPair = ""
        for (i in creative.indices) for (j in i + 1 until creative.size) {
            val d = CatalogueMetrics.bandDistance(profiles[creative[i]]!!, profiles[creative[j]]!!)
            out.append(String.format("%-8s %-8s %.1f dB apart\n", creative[i], creative[j], d))
            if (d < closest) {
                closest = d
                closestPair = creative[i] + "/" + creative[j]
            }
        }
        // Velvet is a flat spectrum by construction - it is sparse clicks, and a click train is flat -
        // so its slope is white's. What separates it is the transient: measured crest 18.4 dB against
        // white's 8.7, and that is also what its description now says.
        val velvetCrest = CatalogueMetrics.crestFactorDb(signal("velvet"))
        val whiteCrest = CatalogueMetrics.crestFactorDb(signal("white"))
        out.append(String.format("velvet crest %.1f dB against white's %.1f dB\n", velvetCrest, whiteCrest))
        report("creative-presets", out.toString())
        assertTrue("$closestPair are only %.1f dB apart".format(closest), closest >= 4.0)
        assertTrue("velvet crest %.1f dB".format(velvetCrest), velvetCrest >= 15.0)
        assertTrue("white crest %.1f dB".format(whiteCrest), whiteCrest <= 12.0)
    }

    @Test
    fun theCreativeNoisePresetsSayWhatTheyAre() {
        // The four shaping presets carried one shared string that named none of them. A preset whose
        // description says nothing about it is a name a person cannot predict.
        val generic = "Creative configurable spectral preset; not a standardized noise color"
        val descriptions = listOf("gray", "green", "black", "velvet").associateWith { Library.byId.getValue(it).description }
        for ((id, text) in descriptions) {
            assertTrue("$id still says nothing: $text", text != generic)
            assertTrue("$id's description is a placeholder: $text", text.length > generic.length / 2)
        }
        assertEquals(
            "two shaping presets share one description",
            descriptions.size,
            descriptions.values.toSet().size,
        )
        report("noise-descriptions", descriptions.entries.joinToString("\n") { "${it.key}: ${it.value}" })
    }

    @Test
    fun humsKeepTheirEnergyLowAndTheirPartialsFew() {
        // Measured after the rebuild: loudest band 50-100 Hz, slope -2.10 to -2.90 dB/octave per band
        // (i.e. -5.1 to -5.9 per hertz), 0.36-5.29 % above 5 kHz, crest 10.8-13.4 dB. The partial list
        // is the motor: a fundamental, and on the names that carry one a second or third partial at
        // -5 to -9 dB. Before it, all thirteen were identical here: -2.52 dB/octave, 2.3-2.4 % above
        // 5 kHz, one sine and nothing else.
        val out = StringBuilder()
        out.append("%-25s %3s %7s %7s %7s %6s %6s %7s  partials (Hz @ dB over peak)\n".format("hum", "var", "centroid", ">5k", "dB/oct", "crest", "loud", "top oct"))
        for (id in hums) {
            val s = signal(id)
            val profile = CatalogueMetrics.reportProfile(s)
            val partials = CatalogueMetrics.spectralPeakLevels(s, aboveHz = 20.0, minProminenceDb = 10.0, limit = 4)
            out.append(
                String.format(
                    "%-25s %3d %7.0f %6.2f%% %7.2f %6.1f %6.0f %7.1f  %s\n",
                    id,
                    Library.byId.getValue(id).variant,
                    CatalogueMetrics.spectralCentroid(s),
                    CatalogueMetrics.highBandShare(s) * 100,
                    CatalogueMetrics.slopeDbPerOctave(s),
                    CatalogueMetrics.crestFactorDb(s),
                    CatalogueMetrics.loudestBandHz(s),
                    profile.last(),
                    partials.joinToString(" ") { "%.0f@%.1f/%.0f".format(it.first, it.second, it.third) },
                )
            )
        }
        report("hums", out.toString())
        for (id in hums) {
            val s = signal(id)
            assertTrue("$id peaks at ${CatalogueMetrics.loudestBandHz(s).toInt()} Hz", CatalogueMetrics.loudestBandHz(s) <= 200.0)
            assertTrue("$id falls at only %.2f dB/octave".format(CatalogueMetrics.slopeDbPerOctave(s)), CatalogueMetrics.slopeDbPerOctave(s) <= -1.5)
            assertTrue("$id puts %.2f%% above 5 kHz, which is a sizzle".format(CatalogueMetrics.highBandShare(s) * 100), CatalogueMetrics.highBandShare(s) <= .08)
            assertTrue("$id's top octave is only %.1f dB down".format(CatalogueMetrics.reportProfile(s).last()), CatalogueMetrics.reportProfile(s).last() <= -8.0)
            val crest = CatalogueMetrics.crestFactorDb(s)
            assertTrue("$id crest %.1f dB".format(crest), crest in 9.0..15.0)
        }
    }

    @Test
    fun twoHumsAreTwoMachines() {
        // The defect this test exists for. All thirteen hums once differed only in the pitch of one
        // sine: closest pair box fan / space-themed at 0.908 relative difference, i.e. 91 % of the
        // signal shared, and every one of them measuring an identical -2.52 dB/octave profile.
        // Measured now: closest pair air conditioner / air purifier 0.813, and the same metric puts
        // two rain names a person does distinguish (moderate/heavy) at 0.375 and white/pink at 1.086.
        val signals = hums.associateWith { signal(it) }
        var closest = Double.MAX_VALUE
        var closestPair = ""
        var thinnest = Double.MAX_VALUE
        var thinnestPair = ""
        val names = hums
        for (i in names.indices) for (j in i + 1 until names.size) {
            val a = signals.getValue(names[i])
            val b = signals.getValue(names[j])
            val difference = CatalogueMetrics.relativeDifference(a, b)
            if (difference < closest) {
                closest = difference
                closestPair = names[i] + " / " + names[j]
            }
            val distance = CatalogueMetrics.bandDistance(CatalogueMetrics.bandProfile(a), CatalogueMetrics.bandProfile(b))
            if (distance < thinnest) {
                thinnest = distance
                thinnestPair = names[i] + " / " + names[j]
            }
        }
        val out = StringBuilder()
        out.append(String.format("closest pair %s: relative difference %.3f\n", closestPair, closest))
        out.append(String.format("thinnest band distance %s: %.1f dB\n\n", thinnestPair, thinnest))
        out.append("%-25s".format("band distance"))
        for (name in names) out.append("%6s".format(name.take(5)))
        out.append("\n")
        for (a in names) {
            out.append("%-25s".format(a))
            for (b in names)
                out.append(
                    String.format("%6.1f", CatalogueMetrics.bandDistance(CatalogueMetrics.bandProfile(signals.getValue(a)), CatalogueMetrics.bandProfile(signals.getValue(b)))),
                )
            out.append("\n")
        }
        report("hum-separation", out.toString())
        assertTrue("$closestPair share too much signal (%.3f)".format(closest), closest <= .85)
        assertTrue("$thinnestPair are only %.1f dB apart in band profile".format(thinnest), thinnest >= 1.0)
    }

    @Test
    fun musicHasNoAliasingATopEndOrAHardEdge() {
        // Measured across the eighteen profiles: crest 9.1-14.3 dB (a sawtooth or square reads as 3-4),
        // nothing above 5 kHz in any profile, and the only narrow peaks above 3 kHz sit 32-48 dB under
        // each render's own peak - a partial of a note, not a fold. A partial that passes Nyquist would
        // land high and strong; none does, and the oscillator itself is accurate to 7.5e-8 (-143 dB).
        val out = StringBuilder()
        out.append("%-36s %3s %7s %6s %7s %6s %8s  peaks above 3 kHz (Hz @ dB over peak)\n".format("profile", "var", "centroid", ">5k", "dB/oct", "crest", "loudest"))
        for (id in music) {
            val s = signal(id)
            val peaks = CatalogueMetrics.spectralPeakLevels(s, aboveHz = 3000.0, minProminenceDb = 12.0, limit = 4)
            out.append(
                String.format(
                    "%-36s %3d %7.0f %5.2f%% %7.2f %6.1f %8.0f  %s\n",
                    id,
                    Library.byId.getValue(id).variant,
                    CatalogueMetrics.spectralCentroid(s),
                    CatalogueMetrics.highBandShare(s) * 100,
                    CatalogueMetrics.slopeDbPerOctave(s),
                    CatalogueMetrics.crestFactorDb(s),
                    CatalogueMetrics.loudestBandHz(s),
                    peaks.joinToString(" ") { "%.0f@%.0f".format(it.first, it.third) },
                )
            )
            val crest = CatalogueMetrics.crestFactorDb(s)
            assertTrue("$id crest %.1f dB is a hard-edged waveform".format(crest), crest in 6.0..16.0)
            assertTrue("$id puts %.2f%% above 5 kHz".format(CatalogueMetrics.highBandShare(s) * 100), CatalogueMetrics.highBandShare(s) <= .02)
            for ((hz, _, underPeak) in peaks)
                assertTrue("$id has a %.0f Hz peak only %.0f dB under its own peak".format(hz, underPeak), underPeak <= -25.0)
        }
        report("music", out.toString())
    }

    @Test
    fun musicProfilesAreNotOneToneEachOther() {
        // Measured: with the band profile that separates composers from each other, the closest two
        // profiles are meditation drones / lo-fi sleep music at 0.773 relative difference. Nine of the
        // eighteen also carry 4-9 one-third-octave bands within 15 dB of their loudest, so a profile
        // is a chord and a melody rather than a drone.
        val signals = music.associateWith { signal(it) }
        var closest = Double.MAX_VALUE
        var closestPair = ""
        for (i in music.indices) for (j in i + 1 until music.size) {
            val d = CatalogueMetrics.relativeDifference(signals.getValue(music[i]), signals.getValue(music[j]))
            if (d < closest) {
                closest = d
                closestPair = music[i] + " / " + music[j]
            }
        }
        val breadth = music.associateWith { s -> CatalogueMetrics.bandProfile(signals.getValue(s)).count { it >= -15.0 } }
        report(
            "music-separation",
            String.format("closest pair %s at %.3f\n", closestPair, closest) +
                breadth.entries.joinToString("\n") { String.format("%-36s %d bands within 15 dB", it.key, it.value) },
        )
        assertTrue("$closestPair are near-duplicates (%.3f)".format(closest), closest >= .5)
    }

    @Test
    fun theOscillatorAddsNoPartialsOfItsOwn() {
        // Every music voice is Wave.sin(phase * k) for k up to 5.404 on fundamentals to 1661 Hz. A
        // table lookup with a coarse interpolation would place energy a naive oscillator never asked
        // for; measured against kotlin.math.sin it is accurate to 7.5e-8 at every multiple in use.
        for (harmonic in listOf(1.0, 2.0, 2.756, 5.404)) {
            var worst = 0.0
            var phase = 0.0
            var n = 0
            while (n < 48000) {
                val exact = sin(2 * PI * (phase * harmonic - floor(phase * harmonic)))
                worst = max(worst, abs(Wave.sin(phase * harmonic) - exact).toDouble())
                phase += 1661.0 / 48000.0
                n++
            }
            assertTrue("x%.3f of the highest note is %.2e off".format(harmonic, worst), worst < 1e-5)
        }
    }

    @Test
    fun theBinauralPairIsTwoPureTones() {
        // Measured: 200.00 Hz left against 210.50 Hz right at intensity .5, which is the 10.5 Hz
        // difference the description promises; no energy above 1 kHz within 100 dB of the pair, and a
        // crest of 6.3 dB, which is what two equal sines beating against each other measure.
        val s = signal("binaural")
        val left = M.fundamental(s.left, 150.0, 260.0)
        val right = M.fundamental(s.right, 150.0, 260.0)
        val separation = CatalogueMetrics.bandShare(s, 300.0, M.RATE / 2.0)
        val spikes = CatalogueMetrics.spectralPeakLevels(s, aboveHz = 400.0, minProminenceDb = 10.0, limit = 4)
        val crest = CatalogueMetrics.crestFactorDb(s)
        report(
            "binaural",
            String.format(
                "left %.2f Hz, right %.2f Hz, difference %.2f Hz, share above 300 Hz %.4f %%, crest %.1f dB, spikes %s\n",
                left, right, right - left, separation * 100, crest,
                spikes.joinToString(" ") { "%.0f@%.0f".format(it.first, it.third) },
            ),
        )
        assertEquals("left carrier", 200.0, left, .1)
        assertEquals("right carrier", 210.5, right, .1)
        assertTrue("the pair puts %.3f%% of its energy above 300 Hz".format(separation * 100), separation < .01)
        assertTrue("binaural crest %.1f dB".format(crest), crest in 4.0..8.0)
    }
}
