package app.lantern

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
        if (language != lastLanguage) reset()
        val previous = lastTurn
        // Only a completed translation may influence the next utterance.
        lastLanguage = ""
        lastTurn = ""
        if (source.isBlank()) {
            reset()
            return BilingualPhrase("", "")
        }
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
        val turns = dialogue.turns(english).takeIf { it.size <= 3 } ?: listOf(english)
        val direct = turns.map { turn ->
            val clause = CourtDialogue.clause(turn)
            if (clause == null) dialogue.lookup(turn) else {
                // Keep the title out of the general model, which reads it as
                // reputation. Preserve the whole clause and the spoken English.
                val body = dialogue.lookup(clause, addressed = true) ?: single(clause, addressed = true)
                if (body.isBlank()) null else "法官大人，$body"
            }
        }
        // Preserve the model's sentence context when no special reading applies.
        if (direct.all { it == null }) {
            if (turns.size == 1) return single(english)
            val first = fromEnglish(english)
            return TranslationChecks.choose(english, first, fromEnglish = true) {
                val split = turns.map { fromEnglish(it) }
                if (split.any { it.isBlank() }) "" else split.joinToString("")
            }
        }
        val parts = turns.mapIndexed { index, part ->
            direct[index] ?: fromEnglish(part)
        }
        return if (parts.any { it.isBlank() }) fromEnglish(english)
            else parts.joinToString("")
    }

    private fun korean(
        source: String, turns: List<String>, previous: String, supplied: String
    ): BilingualPhrase {
        // A bridge translation is not a new English speaker.
        dialogue.reset()
        if (supplied.isNotEmpty()) return BilingualPhrase(supplied, chinese(supplied))
        val direct = turns.mapIndexed { i, turn ->
            KoreanDialogue.lookup(turn, if (i == 0) previous else turns[i - 1])
        }
        val questions = turns.size > 1 && turns.all { it.endsWith('?') || it.endsWith('？') }
        if (!questions && direct.all { it == null }) return pivot(source)
        val parts = turns.mapIndexed { i, turn -> direct[i] ?: pivot(turn) }
        if (parts.any { it.chinese.isBlank() || it.english.isBlank() }) return pivot(source)
        return BilingualPhrase(parts.joinToString(" ") { it.english }, parts.joinToString("") { it.chinese })
    }

    private fun pivot(source: String): BilingualPhrase {
        val english = translate(KoreanDialogue.forTranslation(source), "ko", "en")
        dialogue.reset()
        return BilingualPhrase(english, if (english.isBlank()) "" else chinese(english))
    }
}
