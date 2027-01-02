package app.lantern

enum class CheckInPrompt(val title: String) {
    HOURLY("Still watching?"),
    SILENCE("No audio for 5 minutes")
}

/** Elapsed time only. The reader reports sound, the service owns prompts and continuation. */
internal class CheckIn(start: Long) {
    private var hourly = start + HOUR
    private var silent = start + SILENCE
    private val due get() = minOf(hourly, silent)

    data class Next(val prompt: CheckInPrompt?, val delayMs: Long) {
        val expired get() = delayMs <= 0
    }

    // A late block (including autoplay) must never dismiss a due question or extend
    // the grace period, even if the service's main thread hasn't shown it yet.
    @Synchronized fun sound(now: Long) {
        if (now < due) silent = maxOf(silent, now + SILENCE)
    }

    @Synchronized fun next(now: Long): Next {
        if (now < due) return Next(null, due - now)
        val prompt = if (silent < hourly) CheckInPrompt.SILENCE else CheckInPrompt.HOURLY
        return Next(prompt, due + GRACE - now)
    }

    @Synchronized fun keepListening(now: Long) {
        if (now < due || now >= due + GRACE) return
        hourly = now + HOUR
        silent = now + SILENCE
    }

    companion object {
        const val HOUR = 3_600_000L
        const val SILENCE = 300_000L
        const val GRACE = 60_000L
    }
}
