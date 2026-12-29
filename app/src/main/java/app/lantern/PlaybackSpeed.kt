package app.lantern

/** Percentage of normal playback, chosen for one device-audio session. */
internal object PlaybackSpeed {
    val rates = listOf(75, 100, 125, 150, 175, 200)

    fun validated(percent: Int) = if (percent in rates) percent else 100

    // Only expand at rates with a measured recognition gain. Intermediate rates
    // still adjust the short-reply rule without introducing resynthesis errors.
    fun whisperFactor(percent: Int) = when (percent) {
        150, 200 -> percent / 100f
        else -> 1f
    }

    // Compare the original reply length with the 900 ms threshold. A compressed
    // sentence should get fresh language detection even when it follows Korean.
    fun shortReply(samples: Int, percent: Int) =
        samples.toLong() * percent < 90L * SpeechFrames.RATE

    fun label(percent: Int): String =
        (percent / 100f).toString().removeSuffix(".0") + "×"
}
