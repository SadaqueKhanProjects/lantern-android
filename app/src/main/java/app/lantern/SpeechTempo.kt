package app.lantern

import kotlin.math.abs
import kotlin.math.roundToInt

/** Pitch-preserving time expansion of a bounded 16 kHz mono phrase on the decoder thread. */
internal object SpeechTempo {
    private const val WINDOW = 480 // 30 ms
    private const val HOP = 320 // At least 10 ms of overlap.
    private const val SEARCH = 96 // Allow 6 ms of alignment error either side.

    // Pad only the phrase lengths that benefited in paired replays. Very short
    // replies and longer lines both lost words with the same extra silence.
    private const val LEAD = 4 * SpeechFrames.FRAME // 128 ms
    private const val MIN_PHRASE = SpeechFrames.RATE * 3 / 2 // 1.5 s
    private const val SHORT_LIMIT = SpeechFrames.RATE * 5 / 2 // 2.5 s including the lead

    fun forWhisper(input: FloatArray, pace: SpeechPace): FloatArray {
        if (pace.whisperFactor > 1f) return expand(input, pace.whisperFactor)
        if (input.size !in MIN_PHRASE..(SHORT_LIMIT - LEAD)) return input
        return input.copyInto(FloatArray(input.size + LEAD), destinationOffset = LEAD)
    }

    fun expand(input: FloatArray, factor: Float): FloatArray {
        if (factor !in 1f..2f || factor == 1f || input.size <= WINDOW) return input
        // Limit the amount of stretching on long utterances. Never trim the phrase.
        val length = minOf((input.size * factor).roundToInt(), SpeechFrames.MAX_SAMPLES)
        if (length <= input.size) return input
        val output = FloatArray(length)
        input.copyInto(output, endIndex = WINDOW)

        // Anchor both ends so the first consonant and final syllable are retained.
        // Position from absolute time to avoid accumulating alignment errors.
        val span = length - WINDOW
        val steps = (span + HOP - 1) / HOP
        var written = WINDOW
        for (i in 1..steps) {
            val dest = (span.toLong() * i / steps).toInt()
            val nominal = ((input.size - WINDOW).toLong() * i / steps).toInt()
            val overlap = written - dest
            val source = if (i == steps) nominal else align(input, nominal, output, dest, overlap)
            for (j in 0 until overlap) {
                val weight = (j + 1f) / (overlap + 1)
                val old = output[dest + j]
                output[dest + j] = old + weight * (input[source + j] - old)
            }
            input.copyInto(output, dest + overlap, source + overlap, source + WINDOW)
            written = dest + WINDOW
        }
        return output
    }

    // Compare waveform shape and energy. A small distance penalty limits drift on
    // unvoiced sounds. Search coarsely first, then resolve the best phase to one sample.
    private fun align(input: FloatArray, nominal: Int, output: FloatArray, dest: Int, overlap: Int): Int {
        val low = maxOf(0, nominal - SEARCH)
        val high = minOf(input.size - WINDOW, nominal + SEARCH)
        var energy = 0f
        for (j in 0 until overlap step 2) {
            val x = output[dest + j]
            energy += x * x
        }
        if (energy < 1e-8f) return nominal
        var best = nominal
        var highest = Float.NEGATIVE_INFINITY
        for (stride in 3 downTo 1 step 2) {
            val start = if (stride == 3) low else maxOf(low, best - 2)
            val end = if (stride == 3) high else minOf(high, best + 2)
            for (at in start..end step stride) {
                var total = energy
                var dot = 0f
                for (j in 0 until overlap step 2) {
                    val y = input[at + j]
                    total += y * y
                    dot += output[dest + j] * y
                }
                val score = 2f * dot / total - 0.05f * abs(at - nominal) / SEARCH
                if (score > highest) {
                    highest = score
                    best = at
                }
            }
        }
        return best
    }
}
