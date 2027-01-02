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

    // A physical pull or bite can also be literal. Require the joking frame
    // or the complete phrasal verb, with no physical description following it.
    private val joke = pattern(
        """\b(just|only) pulling (my|your|his|her|our|their) leg(?=[.!?,]|$)"""
    )
    private val snap = pattern(
        """^((?:please )?(?:don't|do not|he|she|they|you|i|we) )(bite|bit|bites) (my|your|his|her|our|their) head off(?=[.!?]?$| (?:yesterday|again|for|when|because)\b)"""
    )
    private val listen = pattern("""\bhear (me|us|him|her|them) out(?=[.!?,]|$| before\b)""")
    private val testimony = pattern(
        """\b(i|you|he|she|they|we|will|would|can|cannot|must|won't|didn't|refused to|going to|have to|had to|is|was) (take|takes|taking) the (?:witness )?stand(?=[.!?,]|$| (?:at trial|tomorrow)\b)"""
    )
    private val objectForm = mapOf(
        "my" to "me", "your" to "you", "his" to "him", "her" to "her", "our" to "us", "their" to "them"
    )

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
        val sleep = bedtime.replace(request) { it.groupValues[1] + " go to bed" }
        val teasing = joke.replace(sleep) {
            it.groupValues[1] + " joking with " + objectForm.getValue(it.groupValues[2].lowercase())
        }
        val angry = snap.replace(teasing) {
            val verb = when (it.groupValues[2].lowercase()) {
                "bit" -> "yelled"
                "bites" -> "yells"
                else -> "yell"
            }
            it.groupValues[1] + "$verb at " + objectForm.getValue(it.groupValues[3].lowercase())
        }
        val heard = listen.replace(angry) { "let " + it.groupValues[1] + " finish speaking" }
        val rewritten = testimony.replace(heard) {
            it.groupValues[1] + " " + when (it.groupValues[2].lowercase()) {
                "taking" -> "testifying in court"
                "takes" -> "testifies in court"
                else -> "testify in court"
            }
        }
        // Even a typographic apostrophe can affect the bridge model's sense
        // of a time or quantity. Preserve its input on every unmatched turn.
        return if (rewritten == text) source else rewritten
    }
}
