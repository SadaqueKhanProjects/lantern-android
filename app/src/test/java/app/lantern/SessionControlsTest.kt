package app.lantern

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionControlsTest {
    @Test fun oldStopAndOverlayResultsCannotControlARestart() {
        val old = SessionControls()
        val current = SessionControls()
        assertFalse(current.owns(null))
        assertFalse(current.owns(old.id))
        assertTrue(current.owns(current.id))
    }

    @Test fun onlyTheCurrentHourlyQuestionCanExtendTheSessionOnce() {
        val current = SessionControls()
        assertFalse(current.consumePrompt(null))
        current.ask()
        val first = current.promptId
        assertFalse(current.consumePrompt(current.id))
        assertTrue(current.consumePrompt(first))
        assertNull(current.promptId)
        assertFalse(current.consumePrompt(first))
        current.ask()
        val second = current.promptId
        assertFalse(current.consumePrompt(first))
        val restarted = SessionControls().apply { ask() }
        assertFalse(restarted.consumePrompt(second))
        assertTrue(current.consumePrompt(second))
        assertTrue(restarted.consumePrompt(restarted.promptId))
    }
}
