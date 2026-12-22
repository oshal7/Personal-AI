package com.personalai.app.audio

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

const val SAMPLE_RATE = 16_000
private const val BYTES_PER_SAMPLE = 2
private const val HEADER_BYTES = 44

/** Random access to 16 kHz mono 16-bit samples, so an hour-long recording never has to fit in memory. */
interface PcmSource {
    val totalSamples: Long
    fun read(offset: Long, count: Int): ShortArray
}

/**
 * Writes samples straight to disk as they're recorded. If the app dies mid-recording everything
 * written so far survives; only the header's length fields are stale, and [repairHeader] fixes those.
 */
class WavWriter(file: File) : Closeable {
    private val out = RandomAccessFile(file, "rw")

    var samplesWritten = 0L
        private set

    init {
        out.setLength(0)
        out.write(header(0))
    }

    fun write(samples: ShortArray, count: Int) {
        val bytes = ByteBuffer.allocate(count * BYTES_PER_SAMPLE).order(ByteOrder.LITTLE_ENDIAN)
        bytes.asShortBuffer().put(samples, 0, count)
        out.write(bytes.array())
        samplesWritten += count
    }

    override fun close() {
        out.use {
            it.seek(0)
            it.write(header(samplesWritten * BYTES_PER_SAMPLE))
        }
    }
}

class WavReader(file: File) : PcmSource, Closeable {
    private val input = RandomAccessFile(file, "r")

    // Derived from the file size, not the header, so an interrupted recording is still readable.
    override val totalSamples: Long = ((input.length() - HEADER_BYTES) / BYTES_PER_SAMPLE).coerceAtLeast(0)

    override fun read(offset: Long, count: Int): ShortArray {
        val available = (totalSamples - offset).coerceIn(0, count.toLong()).toInt()
        val bytes = ByteArray(available * BYTES_PER_SAMPLE)
        input.seek(HEADER_BYTES + offset * BYTES_PER_SAMPLE)
        input.readFully(bytes)
        return ShortArray(available).also { ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }
    }

    override fun close() = input.close()
}

/** Rewrites the header of a recording that was cut off. Returns its length in milliseconds. */
fun repairHeader(file: File): Long {
    if (file.length() <= HEADER_BYTES) return 0
    RandomAccessFile(file, "rw").use { it.write(header(file.length() - HEADER_BYTES)) }
    return samplesToMillis((file.length() - HEADER_BYTES) / BYTES_PER_SAMPLE)
}

fun samplesToMillis(samples: Long): Long = samples * 1000 / SAMPLE_RATE

private fun header(dataBytes: Long): ByteArray {
    val size = dataBytes.coerceAtMost(Int.MAX_VALUE - HEADER_BYTES.toLong()).toInt()
    return ByteBuffer.allocate(HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray())
        putInt(size + HEADER_BYTES - 8)
        put("WAVEfmt ".toByteArray())
        putInt(16) // fmt chunk size
        putShort(1) // PCM
        putShort(1) // mono
        putInt(SAMPLE_RATE)
        putInt(SAMPLE_RATE * BYTES_PER_SAMPLE)
        putShort(BYTES_PER_SAMPLE.toShort())
        putShort((BYTES_PER_SAMPLE * 8).toShort())
        put("data".toByteArray())
        putInt(size)
    }.array()
}

/** Short dictation kept in memory, since it's thrown away once transcribed. */
class MemoryRecording(private val maxSamples: Int = 10 * 60 * SAMPLE_RATE) : PcmSource {
    private var samples = ShortArray(30 * SAMPLE_RATE)
    private var size = 0

    val isFull: Boolean get() = size >= maxSamples
    override val totalSamples: Long get() = size.toLong()

    fun append(chunk: ShortArray, count: Int) {
        if (size + count > samples.size) samples = samples.copyOf(maxOf(samples.size * 2, size + count))
        chunk.copyInto(samples, size, 0, count)
        size += count
    }

    override fun read(offset: Long, count: Int): ShortArray {
        val start = offset.toInt().coerceAtMost(size)
        return samples.copyOfRange(start, minOf(size, start + count))
    }
}
