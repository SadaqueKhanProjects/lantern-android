package app.lantern

/**
 * Foxlet exposes one result per input. A warning can justify trying different
 * boundaries or the original wording. Keep the first unless the retry resolves
 * a warning without introducing a new one, e.g. restoring a date but losing "not".
 */
internal object TranslationChecks {
    private val numbers = Regex("[0-9]+")
    private val negative = Regex("""\b(?:no|never|not|nothing|nobody|without|cannot)\b|n['’]t\b""", RegexOption.IGNORE_CASE)
    private val denial = Regex("不|没|勿|无|未|别[再去来做说送]|禁止|免得|拒绝")
    private val times = mapOf(
        "today" to Regex("今天|今日|今[早晚]"), "tomorrow" to Regex("明天|明日|明[早晚]"),
        "yesterday" to Regex("昨天|昨日|昨[早晚]")
    )
    private val broken = Regex("[�⁇가-힣]|<unk>|<2(?:en|zh)>")

    private fun issues(source: String, output: String, fromEnglish: Boolean) = buildSet<String> {
        val english = if (fromEnglish) source else output
        val chinese = if (fromEnglish) output else source
        if (broken.containsMatchIn(output) || (source.length >= 8 && source == output)) add("untranslated")
        val expected = numbers.findAll(source).map { it.value }.toSet()
        val actual = numbers.findAll(output).map { it.value }.toSet()
        addAll(expected - actual)
        addAll(actual - expected)
        if (source.any { it == '?' || it == '？' } && output.none { it == '?' || it == '？' }) add("question")
        // Only the source can require a negative. Absence of a known marker
        // is too weak a reason to change "don't" to "do" in a fluent answer.
        val sourceNegative = if (fromEnglish) negative else denial
        val outputNegative = if (fromEnglish) denial else negative
        if (sourceNegative.containsMatchIn(source) && !outputNegative.containsMatchIn(output)) add("polarity")
        if (!english.contains("after tomorrow", true) && !english.contains("before yesterday", true)) {
            for ((word, han) in times) {
                if (english.contains(word, true) != han.containsMatchIn(chinese)) add(word)
            }
        }
    }

    fun choose(source: String, first: String, fromEnglish: Boolean, alternative: () -> String): String {
        if (first.isBlank()) return alternative()
        val initial = issues(source, first, fromEnglish)
        if (initial.isEmpty()) return first
        val second = alternative()
        if (second.isBlank()) return first
        val remaining = issues(source, second, fromEnglish)
        return if (remaining.size < initial.size && initial.containsAll(remaining)) second else first
    }
}
