package app.lantern

/**
 * With a full sentence the model should keep the speaker, tense and object.
 * Disambiguate only idioms with a clear grammatical frame, in a temporary
 * copy. See engine/rendering.py in the pinned Lantern desktop revision.
 */
internal object EnglishModelInput {
    private fun pattern(value: String) = Regex(value, RegexOption.IGNORE_CASE)
    private val decision = pattern(
        """\b(if i were you,? i'd|i(?:'ll| will| should| might) need to|we should probably) sleep on it(?=[.!?,]|$)"""
    )
    private val joy = pattern(
        """(?:\b(am|is|are|was|were|be|been|felt)|('s|'m|'re)) (?:over the moon|on cloud nine)(?= (?:when|about|that|because|after)\b)"""
    )
    private val secret = pattern("""\b(spill|spills|spilled|spilt|spilling) the beans(?= about\b)""")
    private val expensive = pattern("""\b(cost|costs) an arm and a leg\b""")
    private val help = pattern("""\b(?:give|lend) (me|us|them|him|her) a hand with\b""")
    private val bedtime = pattern("""\b(to|should|let's|gonna|better) hit the (?:sack|hay)(?=[.!?,]|$)""")

    fun prepare(source: String): String {
        val text = source.replace('’', '\'')
        val choice = decision.replace(text) { it.groupValues[1] + " consider it carefully" }
        val happy = joy.replace(choice) { it.groupValues[1] + it.groupValues[2] + " extremely happy" }
        val revealed = secret.replace(happy) {
            val verb = when (it.groupValues[1].lowercase()) {
                "spill" -> "reveal"
                "spills" -> "reveals"
                "spilling" -> "revealing"
                else -> "revealed"
            }
            "$verb the secret"
        }
        val cost = expensive.replace(revealed) { it.groupValues[1] + " a fortune" }
        val request = help.replace(cost) { "help " + it.groupValues[1] + " with" }
        val rewritten = bedtime.replace(request) { it.groupValues[1] + " go to bed" }
        // Even a typographic apostrophe can affect the bridge model's sense
        // of a time or quantity. Preserve its input on every unmatched turn.
        return if (rewritten == text) source else rewritten
    }
}
