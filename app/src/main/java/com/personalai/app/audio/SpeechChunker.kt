package com.personalai.app.audio

import kotlin.math.sqrt

/** One piece of a recording, [startSample] until [endSample], ready to transcribe. */
class SpeechChunk(val startSample: Long, val endSample: Long, val samples: ShortArray, val isSilent: Boolean) {
    fun toFloats(): FloatArray = FloatArray(samples.size) { samples[it] / 32768f }
}

/**
 * Cuts a recording into pieces short enough for Whisper's 30-second window. Cuts land in the
 * quietest moment of the last part of each window so words aren't sliced in half. Working in
 * pieces also lets the language change mid-recording, and lets progress be saved as it goes.
 */
object SpeechChunker {
    private const val MAX_CHUNK = 28 * SAMPLE_RATE
    private const val MIN_CHUNK = 14 * SAMPLE_RATE
    private const val WINDOW = SAMPLE_RATE / 5

    /** Average loudness below which nobody is speaking. Kept low so quiet speech isn't dropped. */
    private const val SILENCE_RMS = 60.0

    /** The chunk starting at [from], or null when the recording is finished. */
    fun next(source: PcmSource, from: Long): SpeechChunk? {
        if (from >= source.totalSamples) return null
        val samples = source.read(from, MAX_CHUNK)
        val reachesEnd = from + samples.size >= source.totalSamples
        val length = if (reachesEnd) samples.size else quietestCut(samples)
        val chunk = samples.copyOf(length)
        return SpeechChunk(from, from + length, chunk, isSilent(chunk))
    }

    private fun quietestCut(samples: ShortArray): Int {
        var best = samples.size
        var bestRms = Double.MAX_VALUE
        var start = MIN_CHUNK
        while (start + WINDOW <= samples.size) {
            val rms = rms(samples, start, WINDOW)
            // On a tie prefer the later cut: fewer, longer chunks give Whisper more context.
            if (rms <= bestRms) {
                bestRms = rms
                best = start + WINDOW / 2
            }
            start += WINDOW / 2
        }
        return best
    }

    /** Whisper invents phrases such as "Thank you" when given silence, so silent chunks are skipped. */
    private fun isSilent(samples: ShortArray): Boolean {
        var start = 0
        while (start < samples.size) {
            if (rms(samples, start, minOf(WINDOW, samples.size - start)) >= SILENCE_RMS) return false
            start += WINDOW
        }
        return true
    }
}

fun rms(samples: ShortArray, start: Int, count: Int): Double {
    if (count <= 0) return 0.0
    var sum = 0.0
    for (i in start until start + count) sum += samples[i].toDouble() * samples[i]
    return sqrt(sum / count)
}
