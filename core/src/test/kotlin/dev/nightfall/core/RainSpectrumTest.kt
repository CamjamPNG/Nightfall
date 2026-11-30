// SPDX-License-Identifier: MIT
package dev.nightfall.core

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Rain's spectrum, and the transients on top of it.
 *
 * This is the only family whose target is measured rather than described. One-third-octave rainfall
 * noise peaks in the 2000 Hz band and is reported over 100 Hz–5 kHz: Schmid, Kingan, Panton, Willmott,
 * Yang, Decraene and Reynders, "On the measurement and prediction of rainfall noise", Applied
 * Acoustics 171 (2021) 107636, which measures that peak on an ISO reference glass pane and cites
 * Hopkins reporting the same band on 6 mm glass. A bed of flat white noise over a 460 Hz one-pole has
 * no such peak — its loudest third-octave is the top one — and that is what Camden heard as harsh.
 *
 * The thresholds below are the shape this catalogue ships, measured, plus margin. The figures are read
 * from [CatalogueMetrics] so the numbers in a report and the numbers here cannot diverge.
 */
class RainSpectrumTest {
    /** Every rain name in the catalogue. */
    private val rains =
        listOf(
            "light-drizzle",
            "moderate-rain",
            "heavy-rain",
            "rain-on-window",
            "rain-on-tent",
            "rain-on-leaves",
            "rain-on-metal-roof",
            "rain-on-car-roof",
            "rain-in-forest",
            "rain-over-distant-ocean",
        )

    private fun measured(id: String, seconds: Double = 20.0) = CatalogueMetrics.solo(id, seconds)

    @Test
    fun rainPutsItsEnergyInTheLowKilohertzNotTheTopOctave() {
        // Measured after the bed was rebuilt: 0.99–2.37 kHz. Before it: 7.6–9.2 kHz, with the 16 kHz
        // band the loudest on heavy rain. 4 kHz is the published peak's band plus an octave.
        val loudest = rains.associateWith { CatalogueMetrics.loudestBandHz(measured(it)) }
        println("rain loudest third-octave: $loudest")
        for (id in rains)
            assertTrue(
                "$id peaks at ${loudest.getValue(id).toInt()} Hz, not in the low kilohertz",
                loudest.getValue(id) <= 4000.0,
            )
    }

    @Test
    fun rainKeepsTheTopOctaveMinority() {
        // Measured after: 2.2–11.5% above 5 kHz (brightest is rain on metal, which should be bright).
        // Before: 49–61%, which is what "sizzle" is. 15% leaves the bright names room.
        val share = rains.associateWith { CatalogueMetrics.highBandShare(measured(it)) }
        println("rain energy above 5 kHz: " + share.mapValues { "%.1f%%".format(it.value * 100) })
        for (id in rains)
            assertTrue(
                "$id puts %.1f%% of its energy above 5 kHz".format(share.getValue(id) * 100),
                share.getValue(id) <= .15,
            )
    }

    @Test
    fun rainServesTheBandWaterLivesIn() {
        // Measured after: 0.18–1.65 (2–4 kHz over 200–800 Hz), and 500 Hz–4 kHz holding 38-61% of
        // the energy, the low end being rain-on-leaves, which is deliberately the dullest name. The
        // bands are the ones the report names, so a bed that drifts bright or dull fails here rather
        // than only in a listening test. Renders are deterministic, so a margin is room for the
        // threshold to be a real claim rather than room for run-to-run spread.
        val ratio =
            rains.associateWith {
                CatalogueMetrics.bandRatio(measured(it), 2000.0, 4000.0, 200.0, 800.0)
            }
        val mid = rains.associateWith { CatalogueMetrics.bandShare(measured(it), 500.0, 4000.0) }
        println("rain 2-4k/200-800: $ratio; 500 Hz-4 kHz share: $mid")
        for (id in rains) {
            assertTrue(
                "$id's 2-4 kHz energy is %.2f of its 200-800 Hz".format(ratio.getValue(id)),
                ratio.getValue(id) >= .1 && ratio.getValue(id) <= 3.0,
            )
            assertTrue(
                "$id puts %.0f%% of its energy in 500 Hz-4 kHz".format(mid.getValue(id) * 100),
                mid.getValue(id) >= .35,
            )
        }
    }

    @Test
    fun rainSitsInsideItsOwnFamily() {
        // The water family and a storm's rain bed are the neighbours: rain should not be the outlier
        // it was, brighter than every one of them. Measured after: rain's centroid is 0.99–2.37 kHz
        // against streams' 9.9 kHz and brown noise's 0.13 kHz.
        val family =
            (listOf("ocean-waves", "streams", "rivers", "waterfalls", "thunderstorm") + rains)
                .associateWith { CatalogueMetrics.spectralCentroid(measured(it)) }
        println("water family centroid: " + family.mapValues { "%.0f".format(it.value) })
        for (id in rains)
            assertTrue(
                "$id's centroid is %.0f Hz, brighter than every water name".format(
                    family.getValue(id)
                ),
                family.getValue(id) <= 4000.0,
            )
    }

    /**
     * The printed table the report takes its numbers from: centroid, top-octave share, the
     * 2-4 kHz/200-800 Hz ratio, crest factor, mean attack, and one-third-octave levels.
     */
    @Test
    fun printWaterFamilySpectra() {
        println(
            "%-24s %6s  %6s  %6s  %6s  %4s  | %s"
                .format(
                    "source",
                    "Hz",
                    ">5k",
                    "2-4k/200-800",
                    "crest",
                    "atk",
                    CatalogueMetrics.reportBands.joinToString(" ") { "%5.0f".format(it) },
                )
        )
        for (id in
            listOf(
                "ocean-waves",
                "streams",
                "rivers",
                "waterfalls",
                "thunderstorm",
                "light-drizzle",
                "moderate-rain",
                "heavy-rain",
                "rain-on-tent",
                "rain-on-metal-roof",
                "brown",
                "pink",
            )) {
            val signal = measured(id)
            println(
                "%-24s %6.0f  %5.1f%%  %6.2f  %6.1f  %4.1f  | %s"
                    .format(
                        id,
                        CatalogueMetrics.spectralCentroid(signal),
                        CatalogueMetrics.highBandShare(signal) * 100,
                        CatalogueMetrics.bandRatio(signal, 2000.0, 4000.0, 200.0, 800.0),
                        CatalogueMetrics.crestFactorDb(signal),
                        CatalogueMetrics.meanAttackMs(signal),
                        CatalogueMetrics.reportProfile(signal).joinToString(" ") { "%5.1f".format(it) },
                    )
            )
        }
        val nine = M.render(Presets.all.last(), 20.0, M.assetLoader())
        println(
            "%-24s %6.0f  %5.1f%%  %6.2f  %6.1f  %4.1f"
                .format(
                    "nine-layer-dream (preset)",
                    CatalogueMetrics.spectralCentroid(nine),
                    CatalogueMetrics.highBandShare(nine) * 100,
                    CatalogueMetrics.bandRatio(nine, 2000.0, 4000.0, 200.0, 800.0),
                    CatalogueMetrics.crestFactorDb(nine),
                    CatalogueMetrics.meanAttackMs(nine),
                )
        )
    }
}
