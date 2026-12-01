// SPDX-License-Identifier: MIT
package dev.nightfall.core

import kotlin.math.*

/**
 * Catalogue-level analysis on top of [M]: identity between two renders, envelope percentiles, spectral
 * balance, and repetition at a fixed lag. [M] owns rendering and loudness; this adds the measurements
 * those tests do not need. Test-only.
 */
object CatalogueMetrics {
    private const val FFT = 16384
    private const val FLOOR_DB = 120.0
    private const val DB_STEP = .1

    /** 1/3-octave centres, 25 Hz to 16 kHz. */
    private val thirdOctave =
        doubleArrayOf(
            25.0, 31.5, 40.0, 50.0, 63.0, 80.0, 100.0, 125.0, 160.0, 200.0, 250.0, 315.0, 400.0,
            500.0, 630.0, 800.0, 1000.0, 1250.0, 1600.0, 2000.0, 2500.0, 3150.0, 4000.0, 5000.0,
            6300.0, 8000.0, 10000.0, 12500.0, 16000.0,
        )

    private val recordings = HashMap<String, SampleData>()

    private val loader: (String) -> SampleData? = { id ->
        recordings.getOrPut(id) { M.assetLoader().invoke(id) ?: error("missing recording $id") }
    }

    fun render(mix: Mix, seconds: Double, rate: Int = M.RATE): M.Signal =
        M.render(mix, seconds, loader).let {
            if (rate == M.RATE) it else throw IllegalArgumentException("only 48 kHz is supported here")
        }

    /** One layer of [id] alone, at a fixed gain so two entries are comparable. */
    fun solo(id: String, seconds: Double, gain: Float = .35f): M.Signal =
        render(Mix(layers = listOf(Library.layer(id, gain, "catalogue-probe"))), seconds)

    /**
     * Relative difference between two renders of the same seed, as the RMS of their difference over
     * the RMS of the first. Two entries running one algorithm against one seed give exactly 0.
     */
    fun relativeDifference(a: M.Signal, b: M.Signal): Double {
        var diff = 0.0
        var energy = 0.0
        for (i in a.left.indices) {
            diff += (a.left[i] - b.left[i]).toDouble().pow(2)
            diff += (a.right[i] - b.right[i]).toDouble().pow(2)
            energy += a.left[i].toDouble().pow(2) + a.right[i].toDouble().pow(2)
        }
        return sqrt(diff / max(energy, 1e-20))
    }

    private class Histogram {
        private val counts = IntArray((FLOOR_DB / DB_STEP).toInt() + 1)
        private var total = 0

        fun add(db: Double) {
            counts[(-db / DB_STEP).roundToInt().coerceIn(0, counts.size - 1)]++
            total++
        }

        /** Level at which [fraction] of frames are quieter; .99 is the loud-end p99. */
        fun percent(fraction: Double): Double {
            if (total == 0) return -FLOOR_DB
            val want = fraction * total
            var seen = 0.0
            for (i in counts.indices.reversed()) {
                if (counts[i] == 0) continue
                seen += counts[i]
                if (seen >= want) return -i * DB_STEP
            }
            return 0.0
        }
    }

    private fun envelope(signal: M.Signal, hopMs: Int = 100): Histogram {
        val hop = M.RATE * hopMs / 1000
        val hist = Histogram()
        val mono = signal.mono()
        var start = 0
        while (start + hop <= mono.size) {
            var sum = 0.0
            for (i in start until start + hop) sum += mono[i].toDouble() * mono[i]
            hist.add(if (sum <= 0.0) -FLOOR_DB else 10 * log10(sum / hop))
            start += hop
        }
        return hist
    }

    /** 99th-percentile level of the 100 ms envelope: how loud a source sits when it is doing something. */
    fun p99Db(signal: M.Signal): Double = envelope(signal).percent(.99)

    fun percentileDb(signal: M.Signal, fraction: Double): Double = envelope(signal).percent(fraction)

    /** Share of 100 ms frames louder than the median by more than [aboveDb]: how often events land. */
    fun eventDensity(signal: M.Signal, aboveDb: Double = 8.0): Double {
        val hop = M.RATE / 10
        val mono = signal.mono()
        val levels = ArrayList<Double>(mono.size / hop + 1)
        var start = 0
        while (start + hop <= mono.size) {
            var sum = 0.0
            for (i in start until start + hop) sum += mono[i].toDouble() * mono[i]
            levels += if (sum <= 0.0) -FLOOR_DB else 10 * log10(sum / hop)
            start += hop
        }
        if (levels.isEmpty()) return 0.0
        val sorted = levels.sorted()
        val gate = sorted[sorted.size / 2] + aboveDb
        return levels.count { it > gate }.toDouble() / levels.size
    }

    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                var t = re[i]
                re[i] = re[j]
                re[j] = t
                t = im[i]
                im[i] = im[j]
                im[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val angle = -2.0 * PI / len
            val wRe = cos(angle)
            val wIm = sin(angle)
            var i = 0
            while (i < n) {
                var curRe = 1.0
                var curIm = 0.0
                for (k in 0 until len / 2) {
                    val a = i + k
                    val b = a + len / 2
                    val tRe = re[b] * curRe - im[b] * curIm
                    val tIm = re[b] * curIm + im[b] * curRe
                    re[b] = re[a] - tRe
                    im[b] = im[a] - tIm
                    re[a] += tRe
                    im[a] += tIm
                    val nextRe = curRe * wRe - curIm * wIm
                    curIm = curRe * wIm + curIm * wRe
                    curRe = nextRe
                }
                i += len
            }
            len = len shl 1
        }
    }

    /**
     * Hann-windowed mean power spectrum of the mono mix, up to Nyquist: the one analysis every
     * spectral figure below is taken from, so a centroid, a band share and a band profile cannot
     * disagree about what the signal contains.
     */
    private fun power(signal: M.Signal): DoubleArray {
        val mono = signal.mono()
        val window = DoubleArray(FFT) { .5 - .5 * cos(2.0 * PI * it / FFT) }
        val power = DoubleArray(FFT / 2 + 1)
        val re = DoubleArray(FFT)
        val im = DoubleArray(FFT)
        var windows = 0
        var start = 0
        while (start + FFT <= mono.size && windows < 16) {
            for (i in 0 until FFT) re[i] = mono[start + i] * window[i]
            im.fill(0.0)
            fft(re, im)
            for (k in power.indices) power[k] += re[k] * re[k] + im[k] * im[k]
            windows++
            start += FFT
        }
        return power
    }

    /** Energy between two frequencies, in the mean power spectrum's own units. */
    private fun powerBetween(power: DoubleArray, low: Double, high: Double): Double {
        val binHz = M.RATE.toDouble() / FFT
        var k = ceil(max(low, 0.0) / binHz).toInt()
        val last = floor(min(high, M.RATE / 2.0) / binHz).toInt().coerceAtMost(power.size - 1)
        var sum = 0.0
        while (k <= last) {
            sum += power[k]
            k++
        }
        return sum
    }

    /** Share of the total energy between two frequencies. */
    fun bandShare(signal: M.Signal, low: Double, high: Double): Double {
        val power = power(signal)
        val total = powerBetween(power, 1.0, M.RATE / 2.0)
        return if (total <= 0.0) 0.0 else powerBetween(power, low, high) / total
    }

    /** Share of the total energy above [above] Hz. White noise is 1 - f/Nyquist. */
    fun highBandShare(signal: M.Signal, above: Double = 5000.0) =
        bandShare(signal, above, M.RATE / 2.0)

    /** Centre of the loudest third-octave band, in Hz: where a texture's energy actually sits. */
    fun loudestBandHz(signal: M.Signal): Double {
        val profile = bandProfile(signal)
        return thirdOctave[profile.indices.maxBy { profile[it] }]
    }

    /** Energy in [numHz] over the energy in [denHz]: the mid-to-low-mid balance of a texture. */
    fun bandRatio(
        signal: M.Signal,
        numLow: Double,
        numHigh: Double,
        denLow: Double,
        denHigh: Double,
    ): Double {
        val power = power(signal)
        val below = powerBetween(power, denLow, denHigh)
        return if (below <= 0.0) Double.MAX_VALUE else powerBetween(power, numLow, numHigh) / below
    }

    /** Amplitude-weighted mean frequency, in Hz: the single number a bright bed raises. */
    fun spectralCentroid(signal: M.Signal): Double {
        val power = power(signal)
        val binHz = M.RATE.toDouble() / FFT
        var weighted = 0.0
        var total = 0.0
        for (k in 1 until power.size) {
            weighted += power[k] * k * binHz
            total += power[k]
        }
        return if (total <= 0.0) 0.0 else weighted / total
    }

    /** Peak over RMS of the mono mix, in dB: how much a texture leans on its transients. */
    fun crestFactorDb(signal: M.Signal): Double {
        val mono = signal.mono()
        var peak = 0.0
        var sum = 0.0
        for (v in mono) {
            peak = max(peak, abs(v.toDouble()))
            sum += v.toDouble() * v
        }
        val rms = sqrt(sum / mono.size.coerceAtLeast(1))
        return if (rms <= 0.0) 0.0 else 20 * log10(peak / rms)
    }

    /**
     * Mean attack time, in ms, of the transients an envelope shows.
     *
     * The envelope is summed over 1 ms hops. An event starts on a frame that crosses 6 dB above the
     * running 200 ms median having been below it on the previous frame; its attack runs from the
     * crossing to the highest frame in the next 15 ms. Dense textures fire many events and this
     * averages their slopes, which is the property a softened transient changes: an impulse crosses
     * in one hop, a lowpassed decay takes several. Returns 0 when nothing crosses.
     */
    fun meanAttackMs(signal: M.Signal, hopMs: Int = 1, aboveDb: Double = 6.0): Double {
        val hop = M.RATE * hopMs / 1000
        val mono = signal.mono()
        val envelope = ArrayList<Double>(mono.size / hop + 1)
        var start = 0
        while (start + hop <= mono.size) {
            var sum = 0.0
            for (i in start until start + hop) sum += mono[i].toDouble() * mono[i]
            envelope += 10 * log10(max(sum / hop, 1e-20))
            start += hop
        }
        if (envelope.size < 201) return 0.0
        val medianRun = 200
        val attacks = ArrayList<Double>()
        val search = 15
        for (i in medianRun until envelope.size - search) {
            val gate = (i - medianRun until i).map { envelope[it] }.sorted()[medianRun / 2] + aboveDb
            if (envelope[i] <= gate || envelope[i - 1] > gate) continue
            var peakAt = i
            for (j in i + 1..i + search) if (envelope[j] > envelope[peakAt]) peakAt = j
            var onset = peakAt
            while (onset > 0 && envelope[onset - 1] < envelope[onset]) onset--
            attacks += (peakAt - onset) * hopMs.toDouble()
        }
        return if (attacks.isEmpty()) 0.0 else attacks.average()
    }

    /** Energy per 1/3-octave band in dB relative to the loudest, Hann-windowed, up to 16 windows. */
    fun bandProfile(signal: M.Signal): DoubleArray {
        val power = power(signal)
        val binHz = M.RATE.toDouble() / FFT
        val raw =
            DoubleArray(thirdOctave.size) { b ->
                val centre = thirdOctave[b]
                var sum = 0.0
                var k = ceil(centre / 2.0.pow(1.0 / 6) / binHz).toInt()
                val last = floor(centre * 2.0.pow(1.0 / 6) / binHz).toInt().coerceAtMost(power.size - 1)
                while (k <= last) {
                    sum += power[k]
                    k++
                }
                sum
            }
        val peak = raw.max()
        return DoubleArray(raw.size) {
            if (raw[it] <= 0.0 || peak <= 0.0) -90.0 else 10 * log10(raw[it] / peak)
        }
    }

    /** The third-octave centres a report prints, chosen to span 60 Hz to 16 kHz in ten steps. */
    val reportBands =
        doubleArrayOf(63.0, 125.0, 250.0, 500.0, 1000.0, 1600.0, 2500.0, 4000.0, 6300.0, 10000.0, 16000.0)

    /** [bandProfile] read at [reportBands]: dB per third octave relative to the loudest band. */
    fun reportProfile(signal: M.Signal): DoubleArray {
        val profile = bandProfile(signal)
        return DoubleArray(reportBands.size) { b ->
            val index = thirdOctave.indexOfFirst { it == reportBands[b] }
            profile[index]
        }
    }

    /**
     * Least-squares slope of the one-third-octave band energies, in dB per octave, over the bands
     * between [low] and [high]. The rain work quoted its slope this way, so a family measured here is
     * comparable to the rain table: positive means the texture's energy rises with frequency (the
     * signature of a bed that is flat to Nyquist), negative means it falls.
     */
    fun slopeDbPerOctave(signal: M.Signal, low: Double = 500.0, high: Double = 16000.0): Double {
        val profile = bandProfile(signal)
        var n = 0
        var sx = 0.0
        var sy = 0.0
        var sxx = 0.0
        var sxy = 0.0
        for (i in thirdOctave.indices) {
            val f = thirdOctave[i]
            if (f < low || f > high || profile[i] <= -89.0) continue
            val x = log2(f)
            n++
            sx += x
            sy += profile[i]
            sxx += x * x
            sxy += x * profile[i]
        }
        val denom = n * sxx - sx * sx
        return if (n < 2 || abs(denom) < 1e-9) 0.0 else (n * sxy - sx * sy) / denom
    }

    /**
     * [slopeDbPerOctave] converted to a rate per octave of energy per *hertz* rather than per
     * one-third-octave band. A third-octave band is 26 % wider than the one below it, so its total
     * energy is wider by a factor 2^(1/3) whatever the signal is: white noise, flat per hertz, rises
     * 3.01 dB/octave as bands. Subtracting that puts a measured colour on the footing its name is
     * stated in — pink at -3 dB/octave, brown at -6 — so a deviation is the signal's, not the
     * instrument's.
     */
    fun densitySlopeDbPerOctave(signal: M.Signal, low: Double = 500.0, high: Double = 16000.0): Double =
        slopeDbPerOctave(signal, low, high) - 3.0103

    fun bandDistance(a: DoubleArray, b: DoubleArray): Double {
        var sum = 0.0
        for (i in a.indices) sum += abs(a[i] - b[i])
        return sum / a.size
    }

    /**
     * Correlation between the render and itself [lagSeconds] earlier, over [windowSeconds]. Streams a
     * ring buffer of one lag, so a four-minute lag costs 4 minutes of samples, not the whole render.
     */
    fun selfCorrelation(mix: Mix, lagSeconds: Double, windowSeconds: Double, rate: Int = M.RATE): Double {
        val lag = (lagSeconds * rate).toLong()
        val window = (windowSeconds * rate).toLong()
        require(lag > 0 && window > 0)
        val ring = FloatArray(lag.toInt())
        val buffer = FloatArray(1024 * 2)
        val mixer = PcmMixer(rate, 1024, loader)
        mixer.sync(mix)
        var position = 0L
        var sum = 0.0
        var sx = 0.0
        var sy = 0.0
        var remaining = lag + window
        while (remaining > 0) {
            val n = min(remaining, 1024L).toInt()
            mixer.render(buffer, n)
            for (i in 0 until n) {
                val v = (buffer[i * 2] + buffer[i * 2 + 1]) * .5f
                val index = (position % lag).toInt()
                if (position >= lag) {
                    val w = ring[index]
                    sum += v.toDouble() * w
                    sx += v.toDouble() * v
                    sy += w.toDouble() * w
                }
                ring[index] = v
                position++
            }
            remaining -= n
        }
        return if (sx <= 0.0 || sy <= 0.0) 0.0 else sum / sqrt(sx * sy)
    }

    /**
     * Largest envelope self-similarity in a lag window, as (lag seconds, correlation). A source whose
     * level breathes on a fixed cycle peaks here; a randomised one does not.
     */
    fun envelopeCorrelationMax(
        mix: Mix,
        seconds: Double,
        rate: Int = 12000,
        minLagSeconds: Double = 60.0,
        maxLagSeconds: Double = 400.0,
    ): Pair<Double, Double> {
        val hop = rate / 10
        val envelope = ArrayList<Double>()
        val mixer = PcmMixer(rate, 1024, loader)
        mixer.sync(mix)
        val buffer = FloatArray(1024 * 2)
        var energy = 0.0
        var counted = 0
        var remaining = (seconds * rate).toLong()
        while (remaining > 0) {
            val n = min(remaining, 1024L).toInt()
            mixer.render(buffer, n)
            for (i in 0 until n) {
                val v = (buffer[i * 2] + buffer[i * 2 + 1]) * .5f
                energy += v.toDouble() * v
                if (++counted == hop) {
                    envelope += 10 * log10(max(energy / hop, 1e-20))
                    energy = 0.0
                    counted = 0
                }
            }
            remaining -= n
        }
        val n = envelope.size
        if (n < 4) return 0.0 to 0.0
        val mean = envelope.average()
        val centred = DoubleArray(n) { envelope[it] - mean }
        var norm = 0.0
        for (v in centred) norm += v * v
        if (norm <= 0.0) return 0.0 to 0.0
        var bestLag = 0.0
        var best = 0.0
        var lag = (minLagSeconds * 10).toInt().coerceAtLeast(1)
        val limit = min((maxLagSeconds * 10).toInt(), n / 2)
        while (lag <= limit) {
            var sum = 0.0
            for (i in 0 until n - lag) sum += centred[i] * centred[i + lag]
            val r = sum / norm * (n.toDouble() / (n - lag))
            if (abs(r) > abs(best)) {
                best = r
                bestLag = lag / 10.0
            }
            lag++
        }
        return bestLag to best
    }

    /**
     * Narrow peaks that stand clear of their own neighbourhood, as (Hz, dB over the local mean),
     * loudest first. A stochastic bed has none; a tone, a ringing comb or a partial a naive
     * oscillator folded back below Nyquist has one, and that is the tell this is here to find.
     */
    fun spectralPeaks(
        signal: M.Signal,
        aboveHz: Double = 1000.0,
        minProminenceDb: Double = 6.0,
        limit: Int = 8,
    ): List<Pair<Double, Double>> {
        val power = power(signal)
        val binHz = M.RATE.toDouble() / FFT
        val half = 40
        val found = ArrayList<Triple<Double, Double, Int>>()
        for (k in power.indices) {
            val f = k * binHz
            if (f < aboveHz || power[k] <= 0.0) continue
            var isMax = true
            for (j in max(1, k - 3)..min(power.size - 1, k + 3)) if (power[j] > power[k]) { isMax = false; break }
            if (!isMax) continue
            var sum = 0.0
            var count = 0
            for (j in max(0, k - half)..min(power.size - 1, k + half)) {
                if (abs(j - k) <= 3) continue
                sum += power[j]
                count++
            }
            if (count == 0) continue
            val prominence = 10 * log10(power[k] / (sum / count))
            if (prominence >= minProminenceDb) found += Triple(f, prominence, k)
        }
        return found.sortedByDescending { it.second }.take(limit).map { it.first to it.second }
    }

    /**
     * The same peaks as (Hz, dB over the local mean, dB under the spectrum's loudest bin). The third
     * number is what decides whether a spike is audible or numerical noise: a shaft of energy in a
     * quiet bed is a real partial only if it is a meaningful level below the peak of the same render.
     */
    fun spectralPeakLevels(
        signal: M.Signal,
        aboveHz: Double = 1000.0,
        minProminenceDb: Double = 6.0,
        limit: Int = 8,
    ): List<Triple<Double, Double, Double>> {
        val peaks = spectralPeaks(signal, aboveHz, minProminenceDb, limit)
        val power = power(signal)
        val loudest = power.max()
        return peaks.map { (hz, prominence) ->
            val k = (hz * FFT / M.RATE).roundToInt().coerceIn(0, power.size - 1)
            Triple(hz, prominence, 10 * log10(power[k] / loudest))
        }
    }

    /** [bandProfile] read at arbitrary one-third-octave centres, dB relative to the loudest band. */
    fun profileAt(signal: M.Signal, centres: DoubleArray): DoubleArray {
        val profile = bandProfile(signal)
        return DoubleArray(centres.size) { c ->
            val nearest = thirdOctave.indices.minBy { abs(thirdOctave[it] - centres[c]) }
            profile[nearest]
        }
    }

    fun fmt(x: Double, digits: Int = 1) = String.format("%.${digits}f", x)
}
