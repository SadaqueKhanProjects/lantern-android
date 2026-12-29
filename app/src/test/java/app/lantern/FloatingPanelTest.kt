package app.lantern

import org.junit.Assert.assertEquals
import org.junit.Test

class FloatingPanelTest {
    private val line = Caption("zh", "明天见", "See you tomorrow.", emptyList())
    private val live = UiState(active = true, floating = true).append(line)

    @Test fun keepTheSelectedDefinitionUntilItsExactOccurrenceLeavesTheRing() {
        val second = live.append(line.copy())
        val third = second.append(line.copy())
        val fourth = third.append(line.copy())
        assertEquals(PanelChange.KEEP, live.panelChange(second, line, false, false))
        assertEquals(PanelChange.KEEP, second.panelChange(third, line, false, false))
        assertEquals(PanelChange.BODY, third.panelChange(fourth, line, false, false))
    }

    @Test fun liveUpdatesLeaveDragAndStopControlsAttached() {
        val next = live.append(line.copy())
        assertEquals(PanelChange.BODY, live.panelChange(next, null, false, false))
        val warning = live.copy(status = "Catching up with playback…")
        assertEquals(PanelChange.BODY, live.panelChange(warning, line, false, false))
        assertEquals(PanelChange.BODY, warning.panelChange(live, line, false, false))
        assertEquals(PanelChange.KEEP, live.panelChange(next, null, true, false))
        assertEquals(PanelChange.FULL, live.panelChange(next, null, false, true))
    }

    @Test fun theHourlyPromptOverridesMinimisationAndRemainsTouchableAcrossArrivals() {
        val prompt = live.copy(checkIn = CheckInPrompt.HOURLY)
        val next = prompt.append(line.copy())
        assertEquals(PanelChange.FULL, live.panelChange(prompt, null, true, false))
        assertEquals(PanelChange.KEEP, prompt.panelChange(next, null, false, false))
        assertEquals(PanelChange.FULL, next.panelChange(next.copy(checkIn = null), null, false, false))
    }
}
