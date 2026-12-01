// SPDX-License-Identifier: MIT
package dev.nightfall.core

import kotlin.math.log10
import kotlin.math.pow
import org.junit.Assert.*
import org.junit.Test

/**
 * What each mix's own name and layer list promise, measured on the render the app plays.
 *
 * Every preset is built from fixed layer ids, so one render is the same samples on every run: these
 * are not sampled expectations and need no seed draws. Each threshold is a value the CAM-139 report
 * measured with margin, and every exception is named beside the reason it is one.
 *
 * The level a layer contributes is its gain: `Levels` holds every source at one loudness at full
 * gain, so two layers at the same gain are equally loud and the share below is exact staging rather
 * than a draw. Band shares and crest are measured from the mix's own render.
 */
class PresetBalanceTest {
    private val loader = M.assetLoader()
    private val seconds = 20.0

    private val presets = Presets.all.filter { it.endless.phases.isEmpty() }
    private val themes = Presets.all.filter { it.endless.phases.isNotEmpty() }

    /** Name, layers, and the one phase's render for a themed night: every phase is measured. */
    private class Case(val name: String, val layers: List<Layer>, val signal: M.Signal)

    private fun cases(): List<Case> {
        val out = ArrayList<Case>()
        for (p in presets) out += Case(p.id, p.layers, M.render(p, seconds, loader))
        for (theme in themes) {
            for (phase in theme.endless.phases) {
                val one = theme.copy(endless = theme.endless.copy(phases = listOf(phase.copy(startMinutes = 0f))))
                val live = theme.layers.filter { l -> phase.layers.any { it.layerId == l.id } }
                out += Case("${theme.id}@${phase.startMinutes.toInt()}m", live, M.render(one, seconds, loader))
            }
        }
        return out
    }

    /** Share of a mix's summed power, exactly as the mixer stages it: every layer at its own gain. */
    private fun share(layers: List<Layer>, layer: Layer): Double {
        val total = layers.sumOf { it.gain.toDouble().pow(2) }
        return layer.gain.toDouble().pow(2) / total
    }

    private fun loudestShare(layers: List<Layer>) = layers.maxOf { it.gain.toDouble().pow(2) }

    private fun kind(layer: Layer) = Library.byId.getValue(layer.soundId).kind

    @Test
    fun noMixPeaksInTheTopOctaveUnlessItsNameSaysBright() {
        // A rain, water, fire, wind, snow, hum or noise bed now lives in the low kilohertz, and a mix
        // built from them must not turn that back into a top-octave peak. Dawn Birds is the documented
        // exception: a bird's song is 4-8 kHz, so its mix is measured with its peak in the 6.3 kHz
        // band and that is the name being honoured, not a defect.
        val bright = setOf("dawn-birds")
        val report = StringBuilder()
        var hottest = 0.0
        var flattest = -Double.MAX_VALUE
        for (case in cases()) {
            val loudest = CatalogueMetrics.loudestBandHz(case.signal)
            val top = CatalogueMetrics.reportProfile(case.signal).last()
            report.append("%-30s loudest %7.0f Hz, 16 kHz %6.1f dB\n".format(case.name, loudest, top))
            if (case.name in bright) {
                assertTrue("${case.name} no longer carries its birdsong above 4 kHz", loudest >= 4000.0)
                continue
            }
            hottest = maxOf(hottest, loudest)
            flattest = maxOf(flattest, top)
            assertTrue("${case.name} peaks at ${loudest.toInt()} Hz", loudest <= 6300.0)
            assertTrue("${case.name} sits only ${CatalogueMetrics.fmt(top)} dB down at 16 kHz", top <= -7.0)
        }
        println(report)
        println("highest loudest band %.0f Hz, flattest top octave %.1f dB".format(hottest, flattest))
    }

    @Test
    fun everyAdvertisedLayerContributesToItsMix() {
        // A preset's card names every layer it carries, so a layer a person can see but cannot hear is
        // a defect. Measured minimum before this guard: the quietest layer of the nine-layer mix at 6 %
        // of the summed power.
        val report = StringBuilder()
        var quietest = 1.0
        var quietestAt = ""
        for (case in cases()) {
            val smallest = case.layers.minBy { it.gain }
            val share = share(case.layers, smallest)
            if (share < quietest) {
                quietest = share
                quietestAt = "${case.name} ${smallest.soundId}"
            }
            report.append("%-30s quietest %.1f%% (%s)\n".format(case.name, share * 100, smallest.soundId))
            assertTrue(
                "${case.name}: ${smallest.soundId} is ${CatalogueMetrics.fmt(share * 100)}% of the mix",
                share >= .05,
            )
        }
        println(report)
        println("quietest advertised layer %.1f%%: %s".format(quietest * 100, quietestAt))
    }

    @Test
    fun aNineLayerMixKeepsItsNineLayers() {
        // The default mix's claim is its count: nine audible layers, not nine sliders of which two are
        // heard. Measured share of summed power, before the bed rebuilds and after.
        val dream = Presets.all.first { it.id == "nine-layer-dream" }
        assertEquals("the default mix lost a layer", 9, dream.layers.size)
        val shares = dream.layers.map { share(dream.layers, it) }
        val smallest = shares.min()
        val largest = shares.max()
        println(
            "nine-layer-dream shares %s; smallest %.1f%%, largest %.1f%%".format(
                dream.layers.map { "${it.soundId} ${CatalogueMetrics.fmt(share(dream.layers, it) * 100)}%" }.joinToString(", "),
                smallest * 100,
                largest * 100,
            )
        )
        assertTrue("its quietest layer is ${CatalogueMetrics.fmt(smallest * 100)}% of the mix", smallest >= .04)
        assertTrue("one layer is ${CatalogueMetrics.fmt(largest * 100)}% of the mix", largest <= .25)
    }

    @Test
    fun fireMixesKeepCrackTransientsAndABodyUnderThem() {
        // A fire is a crack over a body: a pop is a transient, so crest is expected here and a mix that
        // lost its pops would read as smooth noise; the body is the sub-kilohertz bed they land on.
        val fire = cases().filter { kind(it.layers.maxBy { l -> l.gain }) == "fire" }
        assertTrue("no mix is led by a fire any more", fire.size >= 5)
        val report = StringBuilder()
        for (case in fire) {
            val crest = CatalogueMetrics.crestFactorDb(case.signal)
            val profile = CatalogueMetrics.reportProfile(case.signal)
            val body = maxOf(profile[0], profile[1], profile[2])
            report.append("%-30s crest %4.1f dB, 63-250 Hz %5.1f dB\n".format(case.name, crest, body))
            assertTrue("${case.name} crests at ${CatalogueMetrics.fmt(crest)} dB", crest >= 13.0)
            assertTrue("${case.name} has no body under the crack (${CatalogueMetrics.fmt(body)} dB)", body >= -12.0)
        }
        print(report)
    }

    @Test
    fun musicMixesKeepTheirMusic() {
        // A mix named for its music is not a mix with a music-shaped garnish: the music layer carries at
        // least a quarter of the mix and sits within 5 dB of the loudest layer it plays with.
        val named = setOf("rainy-lo-fi", "space-drift", "piano-rain", "midnight-fire", "piano-only", "binaural-drift")
        val report = StringBuilder()
        for (id in named) {
            val mix = presets.first { it.id == id }
            val music = mix.layers.filter { kind(it) == "music" }
            assertTrue("$id names music but carries none", music.isNotEmpty())
            val musicLevel = 10 * log10(music.maxOf { it.gain.toDouble().pow(2) })
            val loudest = 10 * log10(loudestShare(mix.layers))
            val share = music.sumOf { share(mix.layers, it) }
            report.append(
                "%-30s music %.1f%% of the mix, %.1f dB under the loudest layer\n"
                    .format(id, share * 100, musicLevel - loudest)
            )
            assertTrue("$id's music is ${CatalogueMetrics.fmt(share * 100)}% of the mix", share >= .25)
            assertTrue("$id's music sits ${CatalogueMetrics.fmt(musicLevel - loudest)} dB down", musicLevel - loudest >= -5.0)
        }
        print(report)
    }

    @Test
    fun aRainOrWaterMixKeepsItsEnergyOffTheTopOctave() {
        // The bed-level claim is held by `RainSpectrumTest` and `FamilySpectrumTest`; this is the mix
        // level consequence: a mix led by a rain or water layer puts a minority of its energy above
        // 5 kHz, which is what the rebuilt beds measure (3-17 %) and what the old, flat beds did not.
        val wet = cases().filter { case ->
            val lead = case.layers.maxBy { l -> l.gain }
            kind(lead) == "rain" || kind(lead) == "water" || kind(lead) == "thunder"
        }
        assertTrue("no mix is led by rain, water or a storm any more", wet.size >= 8)
        val report = StringBuilder()
        var worst = 0.0
        for (case in wet) {
            val above = CatalogueMetrics.highBandShare(case.signal, 5000.0)
            worst = maxOf(worst, above)
            report.append("%-30s %.1f%% above 5 kHz\n".format(case.name, above * 100))
            assertTrue("${case.name} puts ${CatalogueMetrics.fmt(above * 100)}% above 5 kHz", above <= .25)
        }
        print(report)
        println("most top-heavy wet mix %.1f%% above 5 kHz".format(worst * 100))
    }

    @Test
    fun pianoRainKeepsItsPianoAtTheRainsLevelInThePianosBand() {
        // The name puts the piano in front of the rain, and the notes live from about 160 to 315 Hz.
        // The rain bed's rebuild moved its energy down into that band: measured against v2.9 through
        // the same staging, the piano sat 1-3 dB above the rain there and 6-8 dB under it after the
        // rebuild, which is a note behind its own noise floor. The gains now put it back within 3 dB.
        val mix = Presets.all.first { it.id == "piano-rain" }
        val piano = mix.layers.first { it.soundId == "soft-piano" }
        val rain = mix.layers.first { it.soundId == "rain-on-window" }
        val report = StringBuilder()
        for (hz in listOf(160.0, 200.0, 250.0, 315.0)) {
            val d = bandDb(piano, hz) - bandDb(rain, hz)
            report.append("%.0f Hz: piano %+.1f dB against the rain\n".format(hz, d))
            assertTrue("at %.0f Hz the piano sits %.1f dB under the rain".format(hz, d), d >= -3.0)
        }
        print(report)
    }

    /** One layer's energy in a third-octave, in dB, as the mixer stages it: shape times gain. */
    private fun bandDb(layer: Layer, centre: Double): Double {
        val signal = M.render(Mix(layers = listOf(layer.copy(gain = 1f)), master = 1f), 20.0, loader)
        val profile = CatalogueMetrics.bandProfile(signal)
        val centres = doubleArrayOf(25.0, 31.5, 40.0, 50.0, 63.0, 80.0, 100.0, 125.0, 160.0, 200.0, 250.0, 315.0,
            400.0, 500.0, 630.0, 800.0, 1000.0, 1250.0, 1600.0, 2000.0, 2500.0, 3150.0, 4000.0, 5000.0, 6300.0,
            8000.0, 10000.0, 12500.0, 16000.0)
        val index = centres.indexOfFirst { it == centre }
        return profile[index] + 20 * log10(layer.gain.toDouble())
    }
}
