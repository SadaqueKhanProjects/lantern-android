package app.lantern

import app.lantern.Dialogue.Cue

/** Courtroom speech has specialised meanings. Only resolve whole, recognisable turns. */
internal object CourtDialogue {
    // ASR often omits the comma. Require a clause opener or a known closing
    // formula in that case. "Your honor is at stake" is not an address.
    private val opening = Regex(
        """your honou?r(?:,\s*|\s+(?=(?:i|we|my|the|may|could|can|please|objection|this|that|there|he|she|you|what|why|how)\b))(.+)""",
        RegexOption.IGNORE_CASE
    )
    private val formula = "yes|no|thank you|i object|objection|no further questions|" +
        "(?:the )?(?:defen[cs]e|prosecution) rests|(?:not )?guilty"
    private val closing = Regex(
        """(?:(.+?),\s*|($formula) )your honou?r([.?!]*)""",
        RegexOption.IGNORE_CASE
    )

    fun clause(turn: String): String? {
        if (!turn.contains("your hono", ignoreCase = true)) return null
        opening.matchEntire(turn)?.let { return it.groupValues[1] }
        val (_, prefix, short, end) = closing.matchEntire(turn)?.groupValues ?: return null
        return prefix.ifEmpty { short } + end
    }

    // In a criminal hearing the State or the People can be the prosecutor.
    // Do not infer this from a capital letter or the word "case" alone.
    private val party = Regex(
        """^the (state|people) (?=(?:has|have|hasn't|haven't|did|didn't|will|won't|is|are|requests?|moves?)\b)""",
        RegexOption.IGNORE_CASE
    )
    private val evidence = Regex(
        """\b(?:evidence|discovery|exhibits?|witness(?:es)?|footage|recording|video|testimony|charges?)\b""",
        RegexOption.IGNORE_CASE
    )
    private val sentencing = Regex(
        """\b(?:asking for|requesting|requests?) (?:a sentence of |bail|[\w-]+ (?:months?|years?) in (?:jail|prison))\b""",
        RegexOption.IGNORE_CASE
    )

    fun forTranslation(text: String, addressed: Boolean): String {
        val match = party.find(text) ?: return text
        if (!(addressed && evidence.containsMatchIn(text)) && !sentencing.containsMatchIn(text)) return text
        val role = if (match.groupValues[1].equals("people", ignoreCase = true)) "The prosecutors" else "The prosecution"
        return role + " " + text.substring(match.range.last + 1)
    }

    private val objection = Regex("(?:i object|objection)(?:,? (?:hearsay|relevance|speculation|leading))?")
    private val pleaQuestion = Regex("how (?:do you|does (?:the defendant|your client)) plead")
    private val plea = Regex(
        "(i|we|he|she|my client|the defendant) (?:plead(?:s|ed)?|pled|(?:am|is|are) pleading) (not guilty|guilty|no contest)"
    )
    private val approach = Regex("(?:may|can|could) (i|we) approach( the bench)?")
    private val rest = Regex("(?:the )?(prosecution|defen[cs]e) rests")
    private val stand = Regex("(he|she|i|the defendant|the witness) took the (?:witness )?stand")

    fun cue(text: String) = when {
        objection.matches(text) -> Cue.OBJECTION
        pleaQuestion.matches(text) -> Cue.PLEA
        else -> Cue.NONE
    }

    fun reading(text: String, previous: Cue, question: Boolean, addressed: Boolean): String? {
        if (pleaQuestion.matches(text)) {
            val who = when {
                "your client" in text -> "你的当事人"
                "defendant" in text -> "被告"
                else -> "你"
            }
            return "${who}是否认罪？"
        }
        approach.matchEntire(text)?.let {
            if (addressed || it.groups[2] != null) return "${subject(it.groupValues[1])}可以到法官席前说话吗？"
        }
        if (text == "was the evidence admissible" || text == "is the evidence admissible") {
            val time = if (text.startsWith("was")) "当时" else ""
            return "这份证据${time}可以被采纳吗？"
        }
        // An incredulous echo is not a plea, verdict or ruling.
        if (question) return null
        if (previous == Cue.OBJECTION) when (text) {
            "sustained" -> return "反对有效。"
            "overruled" -> return "反对无效。"
        }
        if (previous == Cue.PLEA || addressed) when (text) {
            "guilty", "not guilty", "no contest" -> return response(text)
        }
        if (objection.matches(text)) return when (text.substringAfterLast(' ')) {
            "hearsay" -> "反对，这是传闻证据。"
            "relevance" -> "反对，这与本案无关。"
            "speculation" -> "反对，这是猜测。"
            "leading" -> "反对，这是诱导性提问。"
            else -> "反对。"
        }
        plea.matchEntire(text)?.let { return subject(it.groupValues[1]) + response(it.groupValues[2]) }
        rest.matchEntire(text)?.let {
            val party = if (it.groupValues[1] == "prosecution") "控方" else "辩方"
            return "${party}举证完毕。"
        }
        stand.matchEntire(text)?.let { return subject(it.groupValues[1]) + "出庭作证了。" }
        return when (text) {
            "your honor", "your honour" -> "法官大人。"
            "no further questions", "i have no further questions", "we have no further questions" -> "没有其他问题了。"
            "all rise" -> "全体起立。"
            "all rise court is now in session", "all rise, court is now in session" -> "全体起立，现在开庭。"
            "court is now in session", "the court is now in session" -> "现在开庭。"
            "court is adjourned", "the court is adjourned" -> "休庭。"
            "the witness is under oath" -> "证人已宣誓如实作证。"
            "we're going to trial", "we are going to trial", "we're going to go to trial" -> "我们要上庭了。"
            else -> null
        }
    }

    private fun response(plea: String) = when (plea) {
        "guilty" -> "认罪。"
        "not guilty" -> "不认罪。"
        else -> "对指控不作抗辩。"
    }

    private fun subject(person: String) = when (person) {
        "i" -> "我"
        "we" -> "我们"
        "he" -> "他"
        "she" -> "她"
        "my client" -> "我的当事人"
        "the defendant" -> "被告"
        else -> "证人"
    }
}
