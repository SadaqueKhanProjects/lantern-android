package app.lantern

/** Complete phrases only. Leave names, negation and unfamiliar clauses intact for translation. */
internal class Dialogue(rows: List<String>) {
    private val phrases = rows.associate { it.substringBefore('\t') to it.substringAfter('\t') }
    private val space = Regex("\\s+")
    private val cake = Regex("(?:it's|it is|that's|that is|this is) (?:just )?a piece of cake")
    private val help = Regex("(?:can|could|would|will) you (please )?(?:give|lend) (me|us) a hand(,? please)?")
    private val food = Regex("\\b(?:dessert|slice|icing|cake|eat|bake|bakery|chocolate|frosting)\\b")
    private val offer = Regex("(?:(?:would you like|do you want|can i get you) .+|more coffee|more tea)")
    private val reschedule = Regex(
        "(?:can|could) we (?:move|reschedule) (it|the meeting|the call) to (tomorrow|this) (morning|afternoon|evening)"
    )

    // The previous line contributes one short-lived cue. No dialogue is stored here.
    private enum class Cue { FOOD, OFFER, GREETING, NONE }
    private var last = Cue.NONE
    private var lastAt = 0L

    fun reset() {
        last = Cue.NONE
    }

    fun lookup(english: String, now: Long = System.nanoTime()): String? {
        val cleaned = english.trim().lowercase().replace('’', '\'').replace(space, " ")
        val phrase = cleaned.trimEnd('.', '?', '!', '…').trimEnd()
        val question = '?' in cleaned.takeLast(3)
        val previous = if (now - lastAt in 0L..10_000_000_000L) last else Cue.NONE
        lastAt = now
        last = when {
            phrase == "how are you" || phrase == "are you okay" -> Cue.GREETING
            offer.matches(phrase) -> Cue.OFFER
            food.containsMatchIn(phrase) -> Cue.FOOD
            else -> Cue.NONE
        }
        if (!question && cake.matches(phrase)) return if (previous == Cue.FOOD) "这是一块蛋糕。" else "这太简单了！"
        if (!question && (phrase == "i'm good" || phrase == "i'm fine")) {
            if (previous == Cue.OFFER) return "不用了，谢谢。"
            if (previous == Cue.GREETING) return "我很好。"
        }
        reschedule.matchEntire(phrase)?.let { request ->
            val subject = when (request.groupValues[1]) {
                "the meeting" -> "会议"
                "the call" -> "通话"
                else -> ""
            }
            val day = if (request.groupValues[2] == "tomorrow") "明天" else "今天"
            val time = when (request.groupValues[3]) {
                "morning" -> "上午"
                "afternoon" -> "下午"
                else -> "晚上"
            }
            return "${subject}能改到${day}${time}吗？"
        }
        help.matchEntire(phrase)?.let { request ->
            val who = if (request.groupValues[2] == "me") "我" else "我们"
            val lead = if (request.groups[1] == null && request.groups[3] == null) "你能" else "能麻烦你"
            return "${lead}帮${who}一下吗？"
        }
        val zh = phrases[phrase] ?: return null
        if (question && !zh.endsWith("？")) return null
        return if (cleaned.endsWith("!") && zh.endsWith("。")) zh.dropLast(1) + "！" else zh
    }
}

internal data class BilingualPhrase(val english: String, val chinese: String)
