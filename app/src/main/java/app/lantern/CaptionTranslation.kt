package app.lantern

// Bound work within one utterance independently of the three captions in the UI.
internal const val MAX_DIALOGUE_TURNS = 3
internal data class BilingualPhrase(val english: String, val chinese: String)

/**
 * One instance per decoder. Keep the last source turn in RAM, never the generated
 * English as a prompt for a different language. No audio or UI access here.
 */
internal class CaptionTranslation(
    private val dialogue: Dialogue,
    private val translate: (text: String, source: String, target: String) -> String,
    romanize: (String) -> String
) {
    private val mandarin = MandarinDialogue(romanize) { translate(it, "zh-Hans", "en") }
    private var lastLanguage = ""
    private var lastTurn = ""

    fun reset() {
        dialogue.reset()
        lastLanguage = ""
        lastTurn = ""
    }

    fun render(source: String, suppliedEnglish: String?, language: String): BilingualPhrase {
        if (source.isBlank()) {
            reset()
            return BilingualPhrase("", "")
        }
        if (language != lastLanguage) reset()
        val previous = lastTurn
        // Only a completed translation may influence the next utterance.
        lastLanguage = ""
        lastTurn = ""
        val result = when (language) {
            "zh" -> {
                val turns = mandarin.turns(source)
                val english = mandarin.gloss(source, turns, previous)
                lastTurn = turns.last().takeIf { it.length <= 64 }.orEmpty()
                BilingualPhrase(english, source)
            }
            "ko" -> {
                val turns = KoreanDialogue.turns(source)
                val line = korean(source, turns, previous, suppliedEnglish?.trim().orEmpty())
                lastTurn = turns.last().takeIf { it.length <= 128 }.orEmpty()
                line
            }
            "en" -> BilingualPhrase(source, chinese(source))
            else -> error("Unsupported caption language")
        }
        if (result.chinese.isBlank() || result.english.isBlank()) reset() else lastLanguage = language
        return result
    }

    private fun fromEnglish(text: String, addressed: Boolean = false): String {
        val clause = CourtDialogue.forTranslation(text, addressed)
        return translate(EnglishModelInput.prepare(clause), "en", "zh-Hans")
    }

    // Short recognised lines often lack punctuation. Retry only when a
    // warning (such as missing negation) could be resolved by a full stop.
    private fun single(text: String, addressed: Boolean = false): String {
        val first = fromEnglish(text, addressed)
        if (text.last() in ".?!…。！？") return first
        return TranslationChecks.choose(text, first, fromEnglish = true) { fromEnglish("$text.", addressed) }
    }

    private fun chinese(english: String): String {
        val turns = dialogue.turns(english)
        val direct = turns.map { turn ->
            // Keep the title out of the general model, which reads it as reputation.
            val clause = CourtDialogue.clause(turn)
            if (clause == null) dialogue.lookup(turn) else {
                val body = dialogue.lookup(clause, addressed = true) ?: single(clause, addressed = true)
                if (body.isBlank()) null else "法官大人，$body"
            }
        }
        if (turns.size == 1) return direct.single() ?: single(english)

        // Never emit a partial translation. Split an unresolved sentence only
        // when the whole-sentence result warrants a retry.
        fun split(): String = buildString {
            for ((index, turn) in turns.withIndex()) {
                val part = direct[index] ?: fromEnglish(turn)
                if (part.isBlank()) return ""
                append(part)
            }
        }
        if (direct.any { it != null }) return split().ifBlank { fromEnglish(english) }
        return TranslationChecks.choose(english, fromEnglish(english), fromEnglish = true, alternative = ::split)
    }

    private fun korean(
        source: String, turns: List<String>, previous: String, supplied: String
    ): BilingualPhrase {
        if (supplied.isNotEmpty()) return bridge(supplied)
        val direct = turns.mapIndexed { i, turn ->
            KoreanDialogue.lookup(turn, if (i == 0) previous else turns[i - 1])
        }
        val questions = turns.size > 1 && turns.all { it.endsWith('?') || it.endsWith('？') }
        if (!questions && direct.all { it == null }) return pivot(source)
        val parts = turns.mapIndexed { i, turn -> direct[i] ?: pivot(turn) }
        if (parts.any { it.chinese.isBlank() || it.english.isBlank() }) return pivot(source)
        return BilingualPhrase(parts.joinToString(" ") { it.english }, parts.joinToString("") { it.chinese })
    }

    private fun pivot(source: String) = bridge(translate(KoreanDialogue.forTranslation(source), "ko", "en"))

    private fun bridge(english: String): BilingualPhrase {
        // Neither supplied nor generated English should inherit an earlier English cue.
        dialogue.reset()
        return BilingualPhrase(english, if (english.isBlank()) "" else chinese(english))
    }
}
