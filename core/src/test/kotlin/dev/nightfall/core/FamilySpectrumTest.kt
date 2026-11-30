// SPDX-License-Identifier: MIT
package dev.nightfall.core

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every family the rain work did not measure, measured with its instruments.
 *
 * `RainSpectrumTest` holds rain to a published target: a one-third-octave spectrum that peaks in the
 * low kilohertz. The other synthesized families have no recording behind them, so what their numbers
 * are compared against is a physical description of the source, written down in
 * `handoffs/family-harshness/measurements.md` beside the figures:
 *
 * * Air moving over ground, foliage or a building is turbulence. Above its corner its pressure
 *   spectrum follows the inertial subrange, which is −5/3 in frequency, about −5 dB per octave; a
 *   whistle in it is a narrow resonance, not energy in the top octave.
 * * White water — a stream, a fall, surf — is broadband with a broad maximum in the low kilohertz
 *   and a fall above it. A still lake or water lapping a hull is duller still.
 * * A storm's rain is rain, heard through more air, so it takes rain's shape and is a little duller.
 * * A fire is a dull bed with broadband pops on it. The pop is a transient by design; the bed and the
 *   air over the flame are not.
 * * Hail and ice crack: those two winter names carry a crack tone at 6–8 kHz on purpose, which is why
 *   they are allowed a top-octave share and a crest the others are not.
 *
 * The thresholds are those measurements plus margin. Everything is read from [CatalogueMetrics], so
 * the table printed here and the numbers in a report cannot diverge.
 */
class FamilySpectrumTest {
    private fun ids(kind: String) = Library.all.filter { it.kind == kind }.map { it.id }

    private val wind = ids("wind")
    private val winter = ids("winter")
    private val thunder = ids("thunder")
    private val fire = ids("fire")
    private val water = ids("water")

    /** The two winter names whose crack is a high tone on purpose; the rest are beds. */
    private val winterCracks = setOf("hail", "ice-storm")

    /** Thunder events are minutes apart, so a short probe would measure a quiet stretch of bed. */
    private fun secondsFor(kind: String) = if (kind == "thunder") 90.0 else 20.0

    private fun signal(id: String) =
        CatalogueMetrics.solo(id, secondsFor(Library.byId.getValue(id).kind), .35f)

    private fun slope(id: String) = CatalogueMetrics.slopeDbPerOctave(signal(id))

    private fun share(id: String) = CatalogueMetrics.highBandShare(signal(id))

    private fun loudest(id: String) = CatalogueMetrics.loudestBandHz(signal(id))

    /** Every band already falls over the whole family: nothing in these five is flat to Nyquist. */
    @Test
    fun noFamilyIsFlatToNyquist() {
        // Measured after the rebuild: the 16 kHz band sits 6.7–31.4 dB below each source's loudest
        // band, the closest being fire pit. Before it, seven of ten water names and gentle snowfall
        // had their loudest band *at* 16 kHz, i.e. 0.0 dB.
        val top = (wind + winter + thunder + fire + water).associateWith { CatalogueMetrics.reportProfile(signal(it)).last() }
        println("top-octave level against the loudest band: " + top.mapValues { "%.1f".format(it.value) })
        for ((id, db) in top)
            assertTrue(
                "$id's 16 kHz band is only %.1f dB under its loudest band".format(db),
                db <= -5.0,
            )
    }

    @Test
    fun everyFamilyFallsWithFrequency() {
        // Measured after: wind −1.68 to −3.08 dB/oct, winter −1.11 to −2.69, thunder −1.40 to −2.21,
        // fire −1.11 to −3.51, water −1.01 to −2.07. Before: water rose at up to +2.38, gentle
        // snowfall at +2.11, the storm rain bed sat at −0.02 and fire pit at −0.24, which is flat.
        val limits =
            mapOf("wind" to -1.0, "winter" to -1.0, "thunder" to -1.2, "fire" to -0.9, "water" to -0.9)
        for ((kind, limit) in limits) {
            val measured = ids(kind).associateWith { slope(it) }
            println("$kind slope dB/oct: " + measured.mapValues { "%.2f".format(it.value) })
            for ((id, value) in measured)
                assertTrue("$id rises at %.2f dB/oct".format(value), value <= limit)
        }
    }

    @Test
    fun theTopOctaveIsAMinorityInEveryFamily() {
        // Measured after: wind ≤ 8.2 %, winter ≤ 21.6 %, thunder ≤ 12.4 %, fire ≤ 16.4 %, water
        // ≤ 18.0 %. Before: water reached 71.1 %, gentle snowfall 55.1 %, thunderstorm 31.5 %, fire pit
        // 29.7 %. Winter keeps the highest allowance because hail and ice storm ring at 6–8 kHz.
        val limits = mapOf("wind" to .12, "winter" to .25, "thunder" to .15, "fire" to .19, "water" to .20)
        for ((kind, limit) in limits) {
            val measured = ids(kind).associateWith { share(it) }
            println("$kind above 5 kHz: " + measured.mapValues { "%.1f%%".format(it.value * 100) })
            for ((id, value) in measured)
                assertTrue(
                    "$id puts %.1f%% of its energy above 5 kHz".format(value * 100),
                    value <= limit,
                )
        }
    }

    @Test
    fun windAndWeatherBedsPeakBelowTheKilohertz() {
        // Measured after: wind 32–160 Hz, the winter beds 100–200 Hz. The two cracking names are
        // excluded because their loudest band is the crack: hail at 6.3 kHz, ice storm at 8.0 kHz.
        val beds = wind + winter.filter { it !in winterCracks }
        val measured = beds.associateWith { loudest(it) }
        println("wind and winter loudest band: $measured")
        for ((id, hz) in measured)
            assertTrue("$id peaks at ${hz.toInt()} Hz".format(), hz <= 1000.0)
    }

    @Test
    fun aStormsRainBedIsRainAndNotWhiteNoise() {
        // The wet storm names carry `low * .65` plus the air band; the bed was `w * .17`, raw white.
        // Measured after: loudest band 400–630 Hz, 6.7–12.4 % above 5 kHz. Before: 31.5 % and two of
        // them loudest in the 16 kHz band.
        val measured = thunder.associateWith { loudest(it) to share(it) }
        println("thunder loudest band and top share: " + measured.mapValues { "%.0f Hz, %.1f%%".format(it.value.first, it.value.second * 100) })
        for ((id, pair) in measured) {
            assertTrue("$id peaks at ${pair.first.toInt()} Hz", pair.first <= 2000.0)
            assertTrue("$id puts %.1f%% above 5 kHz".format(pair.second * 100), pair.second <= .15)
        }
    }

    @Test
    fun waterKeepsItsEnergyInTheLowKilohertz() {
        // Measured after: 630 Hz–2 kHz, 7.7–18.0 % above 5 kHz. Before: seven of ten peaked at
        // 16 kHz and 49–71 % sat above 5 kHz, which is what "sounds like hiss" means here.
        val measured = water.associateWith { loudest(it) }
        println("water loudest band: $measured")
        for ((id, hz) in measured) assertTrue("$id peaks at ${hz.toInt()} Hz", hz <= 2500.0)
    }

    @Test
    fun aFiresPopsStayTransientWhileItsBedFalls() {
        // Crest factor is the one figure where a fire is allowed to look like a transient source: the
        // pop is a sine burst by design. Measured after: 14.5–17.2 dB, and the bed under it falls at
        // −1.11 dB/oct or faster.
        val measured = fire.associateWith { CatalogueMetrics.crestFactorDb(signal(it)) }
        println("fire crest dB: " + measured.mapValues { "%.1f".format(it.value) })
        for ((id, crest) in measured)
            assertTrue("$id crest %.1f dB".format(crest), crest >= 13.0 && crest <= 22.0)
    }

    /**
     * The table the report takes its numbers from: centroid, top-octave share, slope, the
     * mid-to-low-mid ratio, crest, mean attack, the loudest third octave, and the ten-band profile.
     */
    @Test
    fun printFamilySpectra() {
        println(
            "%-32s %-8s %3s %7s %7s %6s %6s %6s %6s %7s | %s"
                .format(
                    "source",
                    "family",
                    "var",
                    "Hz",
                    ">5k",
                    "dB/oct",
                    "2-4k/lo",
                    "crest",
                    "atk ms",
                    "loudest",
                    CatalogueMetrics.reportBands.joinToString(" ") { "%5.0f".format(it) },
                )
        )
        for (family in listOf("wind", "winter", "thunder", "fire", "water")) {
            for (sound in Library.all.filter { it.kind == family }) {
                val s = signal(sound.id)
                println(
                    "%-32s %-8s %3d %7.0f %6.1f%% %6.2f %6.2f %6.1f %6.1f %7.0f | %s"
                        .format(
                            sound.id,
                            family,
                            sound.variant,
                            CatalogueMetrics.spectralCentroid(s),
                            CatalogueMetrics.highBandShare(s) * 100,
                            CatalogueMetrics.slopeDbPerOctave(s),
                            CatalogueMetrics.bandRatio(s, 2000.0, 4000.0, 200.0, 800.0),
                            CatalogueMetrics.crestFactorDb(s),
                            CatalogueMetrics.meanAttackMs(s),
                            CatalogueMetrics.loudestBandHz(s),
                            CatalogueMetrics.reportProfile(s)
                                .joinToString(" ") { "%5.1f".format(it) },
                        )
                )
            }
        }
    }
}
