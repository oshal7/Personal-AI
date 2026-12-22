package com.personalai.app.audio

import java.io.File
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AudioTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun tone(seconds: Double, amplitude: Int = 5_000) =
        ShortArray((seconds * SAMPLE_RATE).toInt()) { (amplitude * sin(2 * PI * 220 * it / SAMPLE_RATE)).toInt().toShort() }

    private fun silence(seconds: Double) = ShortArray((seconds * SAMPLE_RATE).toInt())

    private fun source(samples: ShortArray) = MemoryRecording().apply { append(samples, samples.size) }

    private fun chunks(source: PcmSource) = generateSequence(SpeechChunker.next(source, 0)) { SpeechChunker.next(source, it.endSample) }.toList()

    @Test
    fun `samples survive a round trip through a wav file`() {
        val file = File(folder.root, "a.wav")
        val samples = shortArrayOf(0, 1, -1, Short.MAX_VALUE, Short.MIN_VALUE)
        WavWriter(file).use { it.write(samples, samples.size) }

        WavReader(file).use {
            assertEquals(5L, it.totalSamples)
            assertArrayEquals(samples, it.read(0, 100))
            assertArrayEquals(shortArrayOf(-1, Short.MAX_VALUE), it.read(2, 2))
        }
        assertEquals(44L + 10, file.length())
    }

    @Test
    fun `a recording cut off before its header was finished is readable after repair`() {
        val file = File(folder.root, "a.wav")
        val interrupted = WavWriter(file) // never closed, as when the app is killed
        interrupted.write(tone(2.0), 2 * SAMPLE_RATE)

        assertEquals(2_000L, repairHeader(file))
        val dataLength = file.readBytes().copyOfRange(40, 44).foldRight(0) { byte, acc -> (acc shl 8) or (byte.toInt() and 0xff) }
        assertEquals(2 * SAMPLE_RATE * 2, dataLength)
    }

    @Test
    fun `chunks cover the whole recording without gaps or overlap and fit Whisper's window`() {
        val recording = source(tone(95.0))
        val chunks = chunks(recording)

        assertEquals(0L, chunks.first().startSample)
        chunks.zipWithNext { a, b -> assertEquals(a.endSample, b.startSample) }
        assertEquals(recording.totalSamples, chunks.last().endSample)
        assertTrue(chunks.all { it.samples.size <= 30 * SAMPLE_RATE })
    }

    @Test
    fun `a cut lands in the pause rather than mid-word`() {
        val chunk = SpeechChunker.next(source(tone(20.0) + silence(1.0) + tone(20.0)), 0)!!
        val cutSeconds = chunk.endSample.toDouble() / SAMPLE_RATE
        assertTrue("cut at $cutSeconds", cutSeconds in 20.0..21.0)
    }

    @Test
    fun `silence is flagged but quiet speech is not`() {
        assertTrue(SpeechChunker.next(source(silence(5.0)), 0)!!.isSilent)
        assertFalse(SpeechChunker.next(source(silence(4.0) + tone(0.5, amplitude = 200)), 0)!!.isSilent)
    }

    @Test
    fun `nothing is left after the end`() {
        assertNull(SpeechChunker.next(source(tone(1.0)), SAMPLE_RATE.toLong()))
    }
}
