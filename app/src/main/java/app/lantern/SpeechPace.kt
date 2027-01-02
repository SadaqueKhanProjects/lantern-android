package app.lantern

import kotlin.math.sqrt

/** Acoustic cadence of one phrase. No player metadata, previous voice or session setting. */
internal enum class SpeechPace(val whisperFactor: Float, private val replyMs: Int) {
    SLOW(1f, 900), NORMAL(1f, 700), FAST(1.5f, 600), RAPID(2f, 450);

    fun shortReply(samples: Int) = samples < replyMs * (SpeechFrames.RATE / 1000)

    // Give shorter phrases more time for a hesitation. Compute the wait from
    // the last voiced frame so the decoder padding stays stable near a boundary.
    fun pauseFrames(voiceEnd: Int): Int = when (this) {
        SLOW -> (59 - voiceEnd).coerceIn(10, 13)
        NORMAL -> (44 - voiceEnd).coerceIn(7, 10)
        FAST, RAPID -> (44 - voiceEnd).coerceIn(6, 8)
    }

    companion object {
        private const val WINDOW = SpeechFrames.RATE / 100 // 10 ms
        private const val MIN_WINDOWS = 40

        /** Count distinct rises in the speech envelope, a proxy for syllable rate. */
        fun detect(pcm: FloatArray, size: Int): SpeechPace {
            val windows = size / WINDOW
            if (windows < MIN_WINDOWS) return NORMAL
            val power = FloatArray(windows)
            val edge = FloatArray(windows + 2)
            var previous = pcm[0]
            for (i in power.indices) {
                var level = 0f
                var change = 0f
                for (j in i * WINDOW until (i + 1) * WINDOW) {
                    val sample = pcm[j]
                    val delta = sample - previous
                    level += sample * sample
                    change += delta * delta
                    previous = sample
                }
                power[i] = level
                edge[i + 1] = change
            }
            // Ignore quiet margins. First differences reduce the influence of bass
            // and steady vowels. Normalise within this phrase so volume doesn't set pace.
            val floor = power.max() * 0.0008f
            val first = power.indexOfFirst { it > floor }
            val last = power.indexOfLast { it > floor }
            val span = last - first + 1
            val peak = edge.max()
            if (span < MIN_WINDOWS || peak <= 0f) return NORMAL
            var extreme = 0f
            var rising = false
            var peaks = 0
            for (i in first..last) {
                // Smooth across three windows and compress the dynamic range.
                val energy = (edge[i] + 2f * edge[i + 1] + edge[i + 2]) / (4f * peak)
                val value = sqrt(sqrt(energy))
                if (rising) {
                    extreme = maxOf(extreme, value)
                    if (extreme - value > 0.1f) {
                        rising = false
                        extreme = value
                    }
                } else {
                    extreme = minOf(extreme, value)
                    if (value - extreme > 0.1f) {
                        peaks++
                        rising = true
                        extreme = value
                    }
                }
            }
            if (peaks < 3) return NORMAL
            // Include the two smoothing margins. Isolated clicks and very uneven
            // noise are poor evidence for changing the decoder input.
            val rate = 100f * peaks / (span + 2)
            return when {
                rate > 14f -> NORMAL
                rate >= 8.5f -> RAPID
                rate >= 7.5f -> FAST
                rate in 2f..5f -> SLOW
                else -> NORMAL
            }
        }
    }
}
