package app.lantern

/** Use monotonic time so a clock adjustment cannot extend a recording. */
internal class CheckIn(start: Long) {
    private var deadline = start + HOUR
    enum class State { LISTEN, ASK, STOP }

    fun state(now: Long) = when {
        now >= deadline + GRACE -> State.STOP
        now >= deadline -> State.ASK
        else -> State.LISTEN
    }

    fun keepListening(now: Long) {
        if (state(now) == State.ASK) deadline = now + HOUR
    }

    companion object {
        const val HOUR = 3_600_000L
        const val GRACE = 60_000L
    }
}
