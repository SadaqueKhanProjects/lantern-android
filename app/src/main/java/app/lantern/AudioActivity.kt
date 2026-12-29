package app.lantern

/** Reader-owned. Detect an audio signal, including music, independently of caption success. */
internal class AudioActivity(start: Long, private val checkIn: CheckIn) {
    @Volatile private var lastSound = start
    var quiet = false
        private set
    private var started = false

    // A stalled recorder returns no block. Advance the same clock as digital silence.
    // Pass through normal pauses so the speech detector can finish the last word.
    fun accept(now: Long, block: ShortArray?): Boolean {
        if (block != null && block.any { it > 24 || it < -24 }) {
            started = true
            lastSound = now
            checkIn.sound(now)
        }
        quiet = now - lastSound >= QUIET
        return block != null && started && !quiet
    }

    // Checked on the decoder thread after the queue drains.
    fun releaseModels(now: Long) = now - lastSound >= RELEASE

    companion object {
        const val QUIET = 10_000L
        const val RELEASE = 60_000L
    }
}
