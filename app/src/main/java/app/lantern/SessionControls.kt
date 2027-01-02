package app.lantern

import java.util.UUID

/** Notification actions can arrive after Stop, a restart, or another hourly prompt. */
internal class SessionControls {
    val id = UUID.randomUUID().toString()
    var promptId: String? = null
        private set

    fun owns(candidate: String?) = candidate == id

    fun ask() {
        promptId = UUID.randomUUID().toString()
    }

    fun consumePrompt(candidate: String?): Boolean {
        if (candidate == null || candidate != promptId) return false
        promptId = null
        return true
    }
}
