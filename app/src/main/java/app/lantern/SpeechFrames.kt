package app.lantern

import kotlin.math.abs

/** Variable-size PCM in, bounded speech phrases out. One owner on the decoding thread. */
internal class SpeechFrames(
    private val slow: Boolean = false,
    private val probability: (FloatArray) -> Float
) {
    companion object {
        const val RATE = 16_000
        const val FRAME = 512 // 32 ms at 16 kHz, required by the packaged Silero model.
        private const val LIMIT = 136
        const val MAX_SAMPLES = LIMIT * FRAME
        private const val FIRST_CUT = 94
        private const val LEAD_IN = 6
    }

    private val pending = FloatArray(FRAME)
    private var used = 0
    private val audio = FloatArray(MAX_SAMPLES)
    private val voiced = BooleanArray(LIMIT)
    private val power = FloatArray(LIMIT)
    private var count = 0
    private var quiet = 0
    private var peak = 0f
    private var idle = 0

    fun accept(samples: FloatArray, emit: (FloatArray, Boolean) -> Unit) {
        var offset = 0
        while (offset < samples.size) {
            val n = minOf(FRAME - used, samples.size - offset)
            samples.copyInto(pending, used, offset, offset + n)
            offset += n
            used += n
            if (used == FRAME) {
                used = 0
                frame(emit)
            }
        }
    }

    // An abrupt end can leave part of the last syllable in the input buffer.
    fun finish(emit: (FloatArray, Boolean) -> Unit) {
        if (used > 0) {
            pending.fill(0f, used)
            frame(emit)
        }
        cut(count, emit)
        reset()
    }

    fun reset() {
        pending.fill(0f)
        audio.fill(0f)
        count = 0
        quiet = 0
        idle = 0
        peak = 0f
        used = 0
    }

    private fun frame(emit: (FloatArray, Boolean) -> Unit) {
        pending.copyInto(audio, count * FRAME)
        // Measure pauses on raw playback. Apply limited gain only to the VAD input,
        // with slow decay to avoid amplifying room noise between syllables.
        var energy = 0f
        peak *= 0.94f
        for (sample in pending) {
            energy += sample * sample
            peak = maxOf(peak, abs(sample))
        }
        power[count] = energy
        if (peak in 0.002f..0.35f) {
            val scale = minOf(12f, 0.35f / peak)
            for (i in pending.indices) pending[i] *= scale
        }
        val speech = probability(pending) >= 0.45f
        voiced[count++] = speech
        quiet = if (speech) 0 else quiet + 1

        // Match Lantern desktop's hesitation, quiet-cut and sustained-speech limits.
        when {
            quiet == count -> {
                idle = minOf(idle + 1, FIRST_CUT)
                if (count > LEAD_IN) discard(1)
            }
            quiet >= pauseFrames() -> cut(count - 3, emit)
            count >= LIMIT -> {
                // A breath is preferable to a fixed cut through a word.
                val split = (FIRST_CUT until LIMIT).minBy { power[it - 1] + power[it] }
                cut(split, emit)
            }
            count >= FIRST_CUT + 2 && quiet == 3 && deepPause() -> cut(count - 1, emit)
        }
    }

    // At 0.75× a hesitation lasts about a third longer. Keep the hard limit
    // on decoder input and the normal playback thresholds unchanged.
    private fun pauseFrames(): Int = when {
        slow -> if (count < 59) 13 else 10
        count < 44 -> 10
        else -> 7
    }

    private fun deepPause(): Boolean {
        val split = count - 3
        var sum = 0f
        for (i in split - 16 until split) sum += power[i]
        return (split until count).all { power[it] < 0.01f * sum / 16 }
    }

    /** Use the same speech threshold for starting the decoder and emitting a phrase. */
    fun hasSpeech(): Boolean = hasSpeech(count)

    private fun hasSpeech(n: Int): Boolean = (0 until n).count { voiced[it] } >= 5

    private fun cut(n: Int, emit: (FloatArray, Boolean) -> Unit) {
        if (hasSpeech(n)) {
            val phrase = audio.copyOf(n * FRAME)
            val maximum = phrase.maxOf { abs(it) }
            if (maximum in 0.002f..0.35f) {
                val scale = minOf(12f, 0.35f / maximum)
                for (i in phrase.indices) phrase[i] *= scale
            }
            emit(phrase, idle < FIRST_CUT)
            idle = 0
        }
        discard(n)
    }

    private fun discard(n: Int) {
        audio.copyInto(audio, 0, n * FRAME, count * FRAME)
        power.copyInto(power, 0, n, count)
        voiced.copyInto(voiced, 0, n, count)
        count -= n
        quiet = minOf(quiet, count)
    }
}
