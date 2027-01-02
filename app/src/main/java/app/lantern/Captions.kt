package app.lantern

data class Word(val han: String, val pinyin: String, val meaning: String)
data class Caption(val language: String, val chinese: String, val english: String, val words: List<Word>)

/** A screen-sized review window. Nothing is serialised or restored after process death. */
data class UiState(
    val active: Boolean = false,
    val status: String = "",
    val lines: List<Caption> = emptyList(),
    val mic: Boolean = false,
    val checkIn: CheckInPrompt? = null,
    val floating: Boolean = false,
    val error: String? = null,
    // A fourth identical sentence still evicts the first one, even in a StateFlow.
    val sequence: Long = 0
) {
    fun append(line: Caption): UiState {
        if (!active || line.chinese.isBlank()) return this
        return copy(lines = (lines + line).takeLast(3), status = "Listening", sequence = sequence + 1)
    }
}
