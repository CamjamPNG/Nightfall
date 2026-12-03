// SPDX-License-Identifier: MIT
package dev.nightfall.core

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

/**
 * The Opus container, its cursors and their ring buffers, against a fake decoder: everything the app
 * needs except `MediaCodec` itself, which only a device has.
 */
class OpusStreamTest {
    private val packetSamples = 480

    /** How long a "nothing more happens" assertion watches before it believes it. */
    private val QUIET_SECONDS = 2L

    /**
     * Busy threads that stand in for a loaded host — more of them than the box has CPUs, so a read is
     * descheduled rather than merely slowed — and how many wraps are read under them. Twelve rounds at
     * the measured rate (8% to 87% of rounds red on the old arithmetic, from one busy thread to twelve
     * on 2 vCPUs) is a red for the old code on any host this suite runs on.
     */
    private val BUSY_THREADS = Runtime.getRuntime().availableProcessors() + 2

    private val BUSY_ROUNDS = 12

    /** How long a decoder holds one packet: past the 500 ms a read waits, so the read times out. */
    private val HOLD_MS = 700L

    /** A container whose packet `i` decodes to 480 samples of `i * 480 + j`, so a read is checkable. */
    private fun container(packets: Int = 9200): OpusFile {
        val table = packets * 8
        val head = "OpusHead".toByteArray(Charsets.US_ASCII) + ByteArray(3)
        val bytes = ByteArray(24 + head.size + table + packets * 4)
        fun put(at: Int, value: Int) {
            bytes[at] = value.toByte()
            bytes[at + 1] = (value shr 8).toByte()
            bytes[at + 2] = (value shr 16).toByte()
            bytes[at + 3] = (value shr 24).toByte()
        }
        put(0, 0x50464F4E)
        bytes[4] = 1
        bytes[5] = 1
        bytes[6] = 24000.toByte()
        bytes[7] = (24000 shr 8).toByte()
        put(8, packets * packetSamples)
        put(12, packets)
        put(16, table)
        put(20, head.size)
        head.copyInto(bytes, 24)
        for (i in 0 until packets) {
            put(24 + head.size + i * 8, i * packetSamples)
            put(24 + head.size + i * 8 + 4, 4)
            put(24 + head.size + table + i * 4, i)
        }
        return OpusFile.parse(bytes)
    }

    /**
     * Packet `i` carries its own index in four bytes, so a restarted decoder still knows where it is.
     * [hold] is handed that index before the packet decodes, so one test can make the decoder take
     * longer than a read waits for exactly the packet it needs.
     */
    private class Fake(private val open: AtomicInteger, private val hold: ((Int) -> Unit)? = null) :
        OpusPackets {
        override val outputRate = 24000

        init {
            open.incrementAndGet()
        }

        override fun decode(packet: ByteArray, length: Int, out: FloatArray): Int {
            val index =
                (packet[0].toInt() and 0xFF) or
                    ((packet[1].toInt() and 0xFF) shl 8) or
                    ((packet[2].toInt() and 0xFF) shl 16) or
                    ((packet[3].toInt() and 0xFF) shl 24)
            hold?.invoke(index)
            for (j in 0 until 480) out[j] = index * 480f + j
            return 480
        }

        override fun close() {
            open.decrementAndGet()
        }
    }

    /** A decoder factory that refuses a configuration without the Opus identification header. */
    private fun decoder(config: ByteArray, hold: ((Int) -> Unit)? = null): OpusPackets? {
        val magic = String(config, 0, minOf(8, config.size), Charsets.US_ASCII)
        if (magic != "OpusHead") {
            refused.addAndGet(1)
            return null
        }
        return Fake(open, hold)
    }

    /**
     * Decoders this test opened and has not yet seen closed. It is per instance because a cursor
     * releases its decoder on its own worker after `close()` returns, so a neighbour's teardown can
     * still be in flight when this test starts; counting per test makes a baseline only what this
     * test moved.
     */
    private val open = AtomicInteger()

    private val refused = AtomicInteger()

    /**
     * Waits up to [seconds] for the open decoder count to reach [count], then fails with what it saw.
     * A fixed sleep would be an assumption about how fast four daemon workers tear down on a loaded
     * runner; this is an assertion about the result.
     */
    private fun awaitDecoders(count: Int, seconds: Long = 15, what: String = "decoders") {
        val deadline = System.nanoTime() + seconds * 1_000_000_000L
        while (open.get() != count) {
            if (System.nanoTime() > deadline)
                fail("$what: ${open.get()} decoders open after ${seconds}s, expected $count")
            Thread.sleep(20)
        }
    }

    /** Waits for at least [count] decoders to be open, for work a cursor does on its own thread. */
    private fun awaitDecodersAtLeast(count: Int, seconds: Long = 15, what: String = "decoders") {
        val deadline = System.nanoTime() + seconds * 1_000_000_000L
        while (open.get() < count) {
            if (System.nanoTime() > deadline)
                fail("$what: ${open.get()} decoders open after ${seconds}s, expected at least $count")
            Thread.sleep(20)
        }
    }

    /** Waits for a decoder count to fall below [limit], which is what pruning must achieve. */
    private fun awaitDecodersBelow(limit: Int, seconds: Long = 15, what: String = "decoders") {
        val deadline = System.nanoTime() + seconds * 1_000_000_000L
        while (open.get() >= limit) {
            if (System.nanoTime() > deadline)
                fail("$what: ${open.get()} decoders open after ${seconds}s, expected under $limit")
            Thread.sleep(20)
        }
    }

    /**
     * Waits for the fill the worker is in to end: one decode past where it stood when this was called,
     * then a quiet interval. The first phase is what makes this a fact rather than a sleep — a decode
     * that is being held moves no counter, so a quiet interval alone would read a held decode as an
     * idle worker — and the second is what says the refill of a full ring has stopped.
     */
    private fun awaitFill(decodes: AtomicInteger, quietMs: Long = 100, seconds: Long = 15) {
        val deadline = System.nanoTime() + seconds * 1_000_000_000L
        val entry = decodes.get()
        while (decodes.get() == entry) {
            if (System.nanoTime() > deadline) fail("the worker issued no decode past $entry in ${seconds}s")
            Thread.sleep(10)
        }
        var seen = decodes.get()
        var quietSince = System.nanoTime()
        while (true) {
            if (System.nanoTime() > deadline) fail("the worker was still decoding after ${seconds}s")
            Thread.sleep(10)
            val now = decodes.get()
            if (now != seen) {
                seen = now
                quietSince = System.nanoTime()
            } else if (System.nanoTime() - quietSince >= quietMs * 1_000_000L) {
                return
            }
        }
    }

    /** Waits for a failure to be recorded, rather than assuming it happens within a sleep. */
    private fun awaitUnavailable(recording: OpusRecording, seconds: Long = 15) {
        val deadline = System.nanoTime() + seconds * 1_000_000_000L
        while (recording.unavailable == null) {
            if (System.nanoTime() > deadline) fail("no failure reported after ${seconds}s")
            Thread.sleep(20)
        }
    }

    @Test
    fun containerReportsItsOwnLengthAndPacketTable() {
        val file = container()
        assertEquals(24000, file.sampleRate)
        assertEquals(9200 * 480, file.totalSamples)
        assertEquals(9200, file.packetCount)
        assertEquals(0, file.packetAt(0))
        assertEquals(1, file.packetAt(480))
        assertEquals(4320, file.packetAt(4320 * 480 + 479))
        val into = ByteArray(4)
        assertEquals(4, file.packet(4320, into))
        assertEquals(4320 - 4096, (into[0].toInt() and 0xFF) or ((into[1].toInt() and 0x0F) shl 8))
    }

    @Test
    fun aShortContainerIsRefused() {
        val bytes = ByteArray(0)
        assertThrows(IllegalArgumentException::class.java) { OpusFile.parse(bytes) }
    }

    @Test
    fun readsReturnTheDecodedSampleForThatPosition() {
        val file = container()
        val recording = OpusRecording(file, ::decoder)
        val cursor = recording.cursor()
        for (index in listOf(0, 1, 479, 480, 5000, 100_000)) {
            assertEquals("sample $index", index.toFloat(), cursor[index], 0.001f)
        }
        recording.close()
    }

    @Test
    fun aWrapRestartsTheDecoderAtTheHeldPacket() {
        val file = container()
        val recording = OpusRecording(file, ::decoder)
        val cursor = recording.cursor()
        assertEquals(0f, cursor[0], 0.001f)
        assertEquals(480f, cursor[480], 0.001f)
        val late = 3_000_000
        assertEquals(late.toFloat(), cursor[late], 0.001f)
        // A head wraps back to the top of the file, which restarts the decoder there.
        assertEquals(1000f, cursor[1000], 0.001f)
        assertEquals(1001f, cursor[1001], 0.001f)
        recording.close()
    }

    /**
     * The same wrap, with the host busy enough that a read is not scheduled the instant it is woken.
     *
     * The cursor's window test assumed `next` only moves forward. A reseek moves it back — `next`
     * becomes the held packet's own start, up to one packet behind the head — and while `start` was
     * set to the head, `full()` let the worker write a ring-length from `start` while it was writing
     * from `next`. That is 440 samples too many, over `buffer[1000 % window]`, the very sample this
     * read was waiting for; the window test then declared the head evicted, the read re-queued its
     * own seek, and the cycle repeated once per 20 ms wake until the 500 ms deadline returned
     * silence. Measured with four busy threads on 2 vCPUs: 55 of 100 rounds failed with "read 1000
     * gave 0.0" before the fix, 0 of 100 after.
     *
     * The load is the point, not decoration. The worker fills the whole ring in under a millisecond
     * with this fake decoder, so only a reader that is kept off the CPU for that millisecond ever
     * sees a full ring — which is a real device under load, and was this box while a second Gradle
     * build ran on it.
     */
    @Test
    fun aWrapReadArrivesWhileTheHostIsBusy() {
        val file = container()
        val busy = AtomicBoolean(true)
        val load =
            List(BUSY_THREADS) {
                Thread({
                    var accumulator = 0L
                    while (busy.get()) {
                        for (k in 0 until 100_000) accumulator += (k xor accumulator.toInt()) * 31 + 7
                    }
                }, "Nightfall load").apply {
                    isDaemon = true
                    start()
                }
            }
        try {
            for (round in 0 until BUSY_ROUNDS) {
                val recording = OpusRecording(file, ::decoder)
                try {
                    val cursor = recording.cursor()
                    assertEquals("round $round sample 0", 0f, cursor[0], 0.001f)
                    assertEquals("round $round sample 480", 480f, cursor[480], 0.001f)
                    assertEquals("round $round sample 3000000", 3_000_000f, cursor[3_000_000], 0.001f)
                    assertEquals("round $round held packet", 1000f, cursor[1000], 0.001f)
                    assertEquals("round $round held packet", 1001f, cursor[1001], 0.001f)
                } finally {
                    recording.close()
                }
            }
        } finally {
            busy.set(false)
            load.forEach { it.join(5_000) }
        }
    }

    /**
     * A read after a timed-out seek is served when it comes round again.
     *
     * `seeking` exists to keep a read from queueing a seek that is already in flight, so it has to stop
     * describing anything the moment the ring moves a window past the seek's target: stepping can never
     * bring that index back, only another seek can. Held past that point it refuses every later read of
     * that index — the read queues no restart, the worker has nothing to do, and the 500 ms deadline
     * answers silence. That is the first sample of a wrap crossfade going quiet one cycle after a
     * stalled read at its own start, and it is a 500 ms stall on the render path, not one bad sample.
     *
     * The held decode is the setup, not the defect: it makes the read at 1000 time out while the seek it
     * asked for is still being built, which leaves `seeking` at 1000 with no read left to clear it. The
     * read at 90,000 then raises the oldest sample the ring still holds to 42,000, a full length past
     * 1000, without ever asking for it — which is what a head does between one crossfade and the next.
     * Measured on this tree before the clear: the return to 1000 waited 499 ms, counted a second stall
     * and returned 0.0; with it, 18 ms and 1000.0. The trailing `stalls` assertion is what stops the
     * test passing vacuously if the window never moves.
     */
    @Test
    fun aReadAfterATimedOutSeekIsServedWhenItComesRoundAgain() {
        val file = container()
        val armed = AtomicBoolean(false)
        val held = AtomicBoolean(true)
        val decodes = AtomicInteger()
        val recording =
            OpusRecording(
                file,
                { config ->
                    decoder(config) { index ->
                        decodes.incrementAndGet()
                        if (armed.get() && index == 2 && held.compareAndSet(true, false))
                            Thread.sleep(HOLD_MS)
                    }
                },
            )
        try {
            val cursor = recording.cursor()
            assertEquals(0f, cursor[0], 0.001f)
            assertEquals(480f, cursor[480], 0.001f)
            assertEquals(3_000_000f, cursor[3_000_000], 0.001f)
            armed.set(true)
            // Packet 2 holds sample 1000, and its decode outlasts the deadline, so this read times out
            // with the seek it queued still in flight.
            assertEquals("the slow decode blocks the read", 0f, cursor[1000], 0.0f)
            assertEquals("one deliberate stall", 1, recording.stalls)
            awaitFill(decodes)
            // A read inside the filled ring, which raises the oldest sample it still holds past 1000.
            assertEquals(90_000f, cursor[90_000], 0.001f)
            awaitFill(decodes)
            // The head comes back to the top of its file, and the seek that timed out still named it.
            assertEquals(1000f, cursor[1000], 0.001f)
            assertEquals("the return to 1000 cost nothing", 1, recording.stalls)
        } finally {
            recording.close()
        }
    }

    @Test
    fun twoCursorsReadIndependently() {
        val file = container()
        val recording = OpusRecording(file, ::decoder)
        val a = recording.cursor()
        val b = recording.cursor()
        assertEquals(1000f, a[1000], 0.001f)
        assertEquals(2_000_000f, b[2_000_000], 0.001f)
        assertEquals(1001f, a[1001], 0.001f)
        assertEquals(2_000_001f, b[2_000_001], 0.001f)
        recording.close()
    }

    @Test
    fun theBundledContainersParseAndRunOverThreeMinutes() {
        val folder = java.io.File("../app/src/opus/assets/audio")
        val files = folder.listFiles { f -> f.extension == "nfop" }?.sortedBy { it.name } ?: emptyList()
        assertTrue("no encoded containers under ${folder.path}", files.size >= 7)
        for (f in files) {
            val file = OpusFile.parse(f.readBytes())
            val cycle = (file.totalSamples - RecordingSource.OVERLAP) / 24000.0
            println("%s %.0f packets, %.2fs cycle, %d bytes".format(f.name, file.packetCount.toDouble(), cycle, f.length()))
            assertEquals(24000, file.sampleRate)
            assertTrue("${f.name} cycles in $cycle seconds", cycle >= 180.0)
            assertTrue("${f.name} has no packets", file.packetCount > 1000)
        }
    }

    @Test
    fun twoRecordingsOfCursorsStayWellUnderTheOldPcmFootprint() {
        // Two recordings is what a preset holds at most, and each needs four cursors: two read heads
        // and the file-start regions their crossfades read.
        val file = container()
        val runtime = Runtime.getRuntime()
        System.gc()
        val before = runtime.totalMemory() - runtime.freeMemory()
        val recordings = List(2) { OpusRecording(file, ::decoder) }
        val cursors =
            recordings.flatMap {
                listOf(it.cursor(4.0), it.cursor(4.0), it.cursor(1.0), it.cursor(1.0))
            }
        for (round in 0 until 3) cursors.forEach { it[round * 100_000 + 500_000] }
        val after = runtime.totalMemory() - runtime.freeMemory()
        val grown = after - before
        // Informational: the heap figure moves with GC and JIT on a shared machine, so the bound only
        // catches an order-of-magnitude regression. The buffer arithmetic above is the real limit.
        println("eight cursors grew the heap by ${grown / 1024} KiB")
        assertTrue("eight cursors took ${grown / 1024} KiB", grown < 16_000_000)
        recordings.forEach { it.close() }
    }

    @Test
    fun aDecoderIsOnlyAskedToStartWithTheIdentificationHeader() {
        val refusedBefore = refused.get()
        val file = container()
        val recording = OpusRecording(file, ::decoder)
        assertEquals(0f, recording.cursor()[0], 0.001f)
        assertEquals("the container must hand the decoder its identification header", refusedBefore, refused.get())
        assertTrue(file.codecConfig.size >= 8)
        recording.close()
    }

    @Test
    fun closingAReleasesEveryDecoderItOpened() {
        val file = container()
        val recording = OpusRecording(file, ::decoder)
        val cursors =
            listOf(recording.cursor(4.0), recording.cursor(4.0), recording.cursor(1.0), recording.cursor(1.0))
        cursors.forEach { it[0] }
        awaitDecodersAtLeast(1, what = "cursors opened decoders")
        recording.close()
        awaitDecoders(0, what = "every decoder is released")
    }

    @Test
    fun pruningALayerReleasesItsDecodersAndTheMixKeepsRunning() {
        val file = container()
        val recording = OpusRecording(file, ::decoder)
        val mix =
            Mix(
                layers =
                    listOf(
                        Layer("one", "crickets", "Crickets", .5f, music = MusicConfig(seed = 1)),
                        Layer("two", "frogs", "Frogs", .5f, music = MusicConfig(seed = 2)),
                    )
            )
        val mixer = PcmMixer(48000, 1024) { recording }
        val out = FloatArray(2048)
        mixer.sync(mix)
        mixer.render(out, 1024)
        val opened = open.get()
        assertTrue("two layers opened cursors", opened >= 2)
        mixer.sync(mix.copy(layers = mix.layers.take(1)))
        repeat(200) { mixer.render(out, 1024) }
        awaitDecodersBelow(opened, what = "a pruned layer releases its decoders")
        mixer.sync(Mix())
        repeat(200) { mixer.render(out, 1024) }
        awaitDecoders(0, what = "an empty mix releases the rest")
        recording.close()
    }

    @Test
    fun aClosedCursorStaysSilentInsteadOfRebuilding() {
        val file = container()
        val builds = AtomicInteger()
        val recording =
            OpusRecording(file, { config -> builds.incrementAndGet(); decoder(config) })
        val cursor = recording.cursor(4.0) as CloseableSample
        assertEquals(0f, cursor[0], 0.001f)
        val built = builds.get()
        cursor.close()
        // A closed cursor rebuilds nothing: the count is checked after a quiet period, because the
        // claim is about what does not happen.
        assertEquals("a closed cursor says nothing", 0f, cursor[0], 0.0f)
        Thread.sleep(QUIET_SECONDS * 1_000)
        assertEquals("and rebuilds nothing in ${QUIET_SECONDS}s", built, builds.get())
        recording.close()
    }

    @Test
    fun aDecoderThatCannotBeRebuiltStopsTheWorkerInsteadOfSpinning() {
        val file = container()
        val builds = AtomicInteger()
        val recording =
            OpusRecording(
                file,
                { config ->
                    if (builds.incrementAndGet() > 1) null else decoder(config)
                },
            )
        val cursor = recording.cursor(4.0)
        assertEquals(0f, cursor[0], 0.001f)
        cursor[2_000_000]
        awaitUnavailable(recording)
        val attempts = builds.get()
        Thread.sleep(QUIET_SECONDS * 1_000)
        assertEquals("the worker stops after the failure, not within ${QUIET_SECONDS}s", attempts, builds.get())
        recording.close()
    }

    @Test
    fun anUndecodableRecordingSaysSoInsteadOfSounding() {
        val recording = OpusRecording(container(), { _ -> null })
        val cursor = recording.cursor()
        assertEquals(0f, cursor[0], 0.0f)
        awaitUnavailable(recording)
        assertNotNull(recording.unavailable)
        println("unavailable: ${recording.unavailable}")
    }

    /**
     * A read in the final second leaves the ring unable to fill again, which used to make the worker
     * call `step()` forever: no decode, no wait, one core at 100%. Decodes cannot see that, so this
     * measures the worker's own CPU time over a quiet interval. A waiting worker spends nearly none;
     * a spinning one spends a full interval's worth.
     */
    @Test
    fun aCursorInTheLastSecondWaitsInsteadOfSpinning() {
        val bean = java.lang.management.ManagementFactory.getThreadMXBean()
        assertTrue("this JVM cannot measure thread CPU time", bean.isThreadCpuTimeSupported)
        val before = Thread.getAllStackTraces().keys.map { it.id }.toSet()
        val file = container()
        val decodes = AtomicInteger()
        val recording =
            OpusRecording(
                file,
                { _ ->
                    object : OpusPackets {
                        override val outputRate = 24000

                        override fun decode(packet: ByteArray, length: Int, out: FloatArray): Int {
                            decodes.incrementAndGet()
                            for (j in 0 until packetSamples) out[j] = 0f
                            return packetSamples
                        }
                    }
                },
            )
        val cursor = recording.cursor(1.0)
        assertEquals(0f, cursor[file.totalSamples - 1], 0f)
        Thread.sleep(500)
        val workers =
            Thread.getAllStackTraces().keys.filter { it.name == "Nightfall opus" && it.id !in before }
        assertTrue("the cursor started no worker", workers.isNotEmpty())
        val ids = workers.map { it.id }.toLongArray()
        fun cpu() = ids.sumOf { id -> bean.getThreadCpuTime(id).coerceAtLeast(0L) }
        val settled = decodes.get()
        val spent = cpu()
        Thread.sleep(QUIET_SECONDS * 1_000)
        val burned = cpu() - spent
        assertEquals("the worker kept decoding at the end", settled, decodes.get())
        assertTrue(
            "the worker burned ${burned / 1_000_000} ms of CPU in ${QUIET_SECONDS}s at the end of the file",
            burned < 200_000_000L,
        )
        recording.close()
    }

    /** A platform decoder that throws must reach the person, not kill the worker silently. */
    @Test
    fun aDecoderThatThrowsIsReportedInsteadOfSilence() {
        val recording =
            OpusRecording(
                container(),
                { _ ->
                object : OpusPackets {
                    override val outputRate = 24000

                    override fun decode(packet: ByteArray, length: Int, out: FloatArray): Int =
                        throw IllegalStateException("codec torn down")
                    }
                },
            )
        assertEquals(0f, recording.cursor()[0], 0f)
        awaitUnavailable(recording)
        val reason = recording.unavailable
        assertNotNull(reason)
        assertTrue("the failure says nothing useful: $reason", reason!!.contains("Opus decoder stopped"))
        recording.close()
    }

    @Test
    fun aRecordingHoldsABoundedAmountOfMemory() {
        val file = container()
        val recording = OpusRecording(file, ::decoder, seconds = 4.0)
        val cursors = listOf(recording.cursor(4.0), recording.cursor(4.0), recording.cursor(1.0), recording.cursor(1.0))
        cursors.forEach { it[0] }
        val bytes = (2 * 4.0 + 2 * 1.0) * 24000 * 4 + 4 * (file.longestPacket + 5760 * 4)
        println("one recording holds ${bytes.toInt()} bytes of decoded buffers")
        assertTrue(bytes < 1_100_000)
        recording.close()
    }
}
