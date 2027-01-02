package app.lantern

import org.junit.Assert.*
import org.junit.Test

class CaptionsTest {
    @Test fun identicalUtterancesStillEvictTheFirstOccurrence() {
        val line = Caption("zh", "好", "Okay.", emptyList())
        val flow = kotlinx.coroutines.flow.MutableStateFlow(UiState(active = true))
        flow.value = flow.value.append(line)
        repeat(3) { flow.value = flow.value.append(line.copy()) }
        assertEquals(3, flow.value.lines.size)
        assertFalse(flow.value.lines.any { it === line })
    }

    @Test fun retainOnlyThreeSettledLinesDuringPlayback() {
        val line = Caption("en", "早", "Morning", listOf(Word("早", "zǎo", "morning")))
        val state = (1..7).fold(UiState(active = true)) { s, n -> s.append(line.copy(english = n.toString())) }
        assertEquals(listOf("5", "6", "7"), state.lines.map { it.english })
        assertSame(state, state.append(line.copy(chinese = "")))
        assertTrue(UiState().append(line).lines.isEmpty())
    }
}
