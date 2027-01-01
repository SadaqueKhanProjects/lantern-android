package app.lantern

/** Whole English turns only. An unresolved turn goes to the offline sentence model. */
internal class Dialogue(rows: List<String>) {
    private val phrases = rows.associate { it.substringBefore('\t') to it.substringAfter('\t') }
    private val space = Regex("\\s+")
    private val boundary = Regex("""(?<=[!?])\s+(?=["“']?[a-zA-Z0-9])|(?<=\.)\s+(?=["“']?[A-Z0-9])""")
    private val abbreviated = Regex(
        """(?:\b(?:[a-z]|mr|mrs|ms|dr|prof|sr|jr|st|mt|capt|lt|sgt|rev|gen|vs|no|inc|co|etc)|\.)\.$""",
        RegexOption.IGNORE_CASE
    )
    private val cake = Regex("(?:it's|it is|that's|that is|this is) (?:just )?a piece of cake|(?:a )?piece of cake")
    private val help = Regex(
        "(?:can|could|would|will) you (please )?(?:give|lend) (me|us) a hand" +
            "(?: (here|with this|with that))?(,? please)?"
    )
    private val reschedule = Regex(
        "(?:can|could) we (?:move|reschedule) (it|the meeting|the call) to (tomorrow|this) (morning|afternoon|evening)"
    )
    private val food = Regex("""\b(?:dessert|slice|icing|cake|eat|eating|bake|baked|bakery|chocolate|frosting|plate|pudding|menu)\b""")
    private val difficulty = Regex("""\b(?:hard|difficult|easy)\b""")
    private val shopping = Regex("""\b(?:price|buy|shop|store|sell|cost)\b""")
    private val performance = Regex("""\b(?:stage|audition|opening night|performance|performing)\b""")
    private val permission = Regex("(?:do|would) you mind if (?:i|we) [^.!?]+")
    private val ride = Regex("(?:do you |you )?(?:want|need) a (?:ride|lift)(?: (?:home|to [^.!?]+))?")
    private val offer = Regex(
        "(?:would you like|do you want|can i get you|want|need|do you need) " +
            "(?:(?:any|some|a|another|more) )?(?:tea|coffee|water|help|hand|drink|anything|something to eat)" +
            "(?: else| to drink| with that)?"
    )
    private val invitation = Regex("""^(?:do you (?:want to|wanna)|wanna|shall we|let's|how about|are you (?:coming|in|up for))\b""")
    private val setback = Regex(
        "(?:we|i|you) (?:just )?(?:missed the last (?:train|bus)|lost (?:the|our|my) keys|got fired)|" +
            "(?:the|our) (?:train|flight) (?:has been|was|is) cancel(?:l)?ed|the car broke down"
    )
    private val prefix = mapOf(
        "hey" to "嘿", "well" to "嗯", "okay" to "好", "sorry" to "对不起", "i'm sorry" to "对不起",
        "tom" to "汤姆", "harry" to "哈利", "alex" to "亚历克斯", "john" to "约翰", "lucy" to "露西",
        "mike" to "迈克", "mum" to "妈", "mom" to "妈", "dad" to "爸"
    )
    private val missedDate = Regex("(he|she|they|you) stood (me|us|him|her|them) up again")
    private val people = mapOf("he" to "他", "she" to "她", "they" to "他们", "you" to "你",
        "me" to "我", "us" to "我们", "him" to "他", "her" to "她", "them" to "他们")
    private val fragment = Regex("""([a-z]+)\s*(?:\.{3}|…+)""")
    private val trailingOff = mapOf(
        "i" to "我", "you" to "你", "he" to "他", "she" to "她", "we" to "我们",
        "they" to "他们", "it" to "它", "um" to "嗯", "uh" to "呃", "oh" to "哦",
        "okay" to "好", "ok" to "好", "yeah" to "嗯"
    )

    // The previous line contributes one short-lived cue. No dialogue is stored here.
    internal enum class Cue {
        FOOD, DIFFICULTY, SHOPPING, PERFORMANCE, GREETING, OFFER, RIDE, PERMISSION,
        INVITATION, SETBACK, IMPROBABLE, OBJECTION, PLEA, NONE
    }
    private var last = Cue.NONE
    private var lastAt = 0L

    fun reset() {
        last = Cue.NONE
    }

    /** Keep terminal punctuation on each turn and leave initials, titles and decimals together. */
    fun turns(source: String): List<String> = buildList {
        var start = 0
        for (gap in boundary.findAll(source)) {
            val sentence = source.substring(start, gap.range.first)
            if (abbreviated.containsMatchIn(sentence)) continue
            add(sentence)
            start = gap.range.last + 1
        }
        add(source.substring(start))
    }

    private fun cue(phrase: String): Cue = when {
        phrase in greetings -> Cue.GREETING
        permission.matches(phrase) -> Cue.PERMISSION
        ride.matches(phrase) -> Cue.RIDE
        offer.matches(phrase) || phrase == "more coffee" || phrase == "more tea" -> Cue.OFFER
        invitation.containsMatchIn(phrase) -> Cue.INVITATION
        setback.matches(phrase) -> Cue.SETBACK
        phrase == "i can fly" || phrase == "money grows on trees" -> Cue.IMPROBABLE
        food.containsMatchIn(phrase) || phrase in identifyingFood -> Cue.FOOD
        difficulty.containsMatchIn(phrase) -> Cue.DIFFICULTY
        performance.containsMatchIn(phrase) -> Cue.PERFORMANCE
        phrase !in disbelief && shopping.containsMatchIn(phrase) -> Cue.SHOPPING
        else -> CourtDialogue.cue(phrase)
    }

    fun lookup(english: String, now: Long = System.nanoTime(), addressed: Boolean = false): String? {
        val cleaned = english.trim().lowercase().replace('’', '\'').replace(space, " ")
        val phrase = cleaned.trimEnd('.', '?', '!', '…').trimEnd()
        val question = '?' in cleaned.takeLast(3)
        val previous = if (now - lastAt in 0L..10_000_000_000L) last else Cue.NONE
        lastAt = now
        last = cue(phrase)
        fragment.matchEntire(cleaned)?.let { match ->
            trailingOff[match.groupValues[1]]?.let { return "$it……" }
        }
        val zh = CourtDialogue.reading(phrase, previous, question, addressed)
            ?: reading(phrase, previous, question)
            ?: commaPair(phrase, previous, question) ?: return null
        return if (cleaned.endsWith("!") && zh.endsWith("。")) zh.dropLast(1) + "！" else zh
    }

    // Whisper may join two short replies with a comma. Keep the full text for the
    // model unless both halves can be resolved or the first is a known address.
    private fun commaPair(phrase: String, previous: Cue, question: Boolean): String? {
        val index = phrase.indexOf(", ")
        if (index < 0) return null
        val first = phrase.substring(0, index)
        val rest = phrase.substring(index + 2)
        val intro = prefix[first]
        val left = intro?.let { "$it，" } ?: reading(first, previous, false) ?: return null
        val right = reading(rest, if (intro != null) previous else cue(first), question) ?: return null
        last = cue(rest)
        return left + right
    }

    private fun reading(phrase: String, previous: Cue, question: Boolean): String? {
        if (!question) {
            missedDate.matchEntire(phrase)?.let {
                val (_, who, whom) = it.groupValues
                return "${people.getValue(who)}又放了${people.getValue(whom)}鸽子。"
            }
            if (cake.matches(phrase)) return when {
                previous == Cue.FOOD -> "这是一块蛋糕。"
                phrase == "a piece of cake" && previous != Cue.DIFFICULTY -> null
                else -> "这太简单了！"
            }
            if (previous == Cue.SHOPPING && phrase in disbelief) return null
            reply(phrase, previous)?.let { return it }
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
            val lead = if (request.groups[1] == null && request.groups[4] == null) "你能" else "能麻烦你"
            val action = when (request.groupValues[3]) {
                "here" -> "在这儿帮${who}一下"
                "with this" -> "帮${who}处理这件事"
                "with that" -> "帮${who}处理那件事"
                else -> "帮${who}一下"
            }
            return "$lead${action}吗？"
        }
        return phrases[phrase]?.takeIf { !question || it.endsWith("？") }
    }

    private fun reply(phrase: String, previous: Cue): String? = when (phrase) {
        "stop beating around the bush", "stop beating about the bush" -> "别再拐弯抹角了。"
        "that's music to my ears", "that is music to my ears", "music to my ears" -> "听到这话我太高兴了。"
        "that's not what i meant", "that isn't what i meant", "that is not what i meant" -> "我不是那个意思。"
        "stay out of this", "stay out of it" -> "这事你别插手。"
        "i can't take it anymore", "i cannot take it anymore", "i can't take this anymore" -> "我再也受不了了。"
        "i have your back" -> "我会支持你的。"
        "i didn't see that coming", "i did not see that coming" -> "我真没料到会这样。"
        "don't make a scene", "do not make a scene" -> "别在这儿闹了。"
        "no", "no, go ahead", "not at all", "no, not at all" -> when {
            previous == Cue.PERMISSION -> "不介意。"
            phrase == "no" && (previous == Cue.RIDE || previous == Cue.OFFER) -> "不用了，谢谢。"
            else -> null
        }
        "yes", "yeah", "yep", "please", "yes, please", "that would be great", "sure, thanks" -> when (previous) {
            Cue.RIDE -> "好啊，麻烦你了。"
            Cue.OFFER -> "好啊。"
            else -> null
        }
        "no, thanks" -> if (previous == Cue.RIDE || previous == Cue.OFFER) "不用了，谢谢。" else null
        "i'm good", "i'm fine", "i'm good, thanks", "i'm good, thank you", "i'm fine, thanks", "i'm fine, thank you" -> when (previous) {
            Cue.OFFER, Cue.RIDE -> "不用了，谢谢。"
            Cue.GREETING -> if (',' in phrase) "我很好，谢谢。" else "我很好。"
            else -> null
        }
        "i'm down", "i'm in" -> if (previous == Cue.INVITATION) "我也参加。" else null
        "oh great", "oh, great", "great", "just great", "fantastic", "brilliant", "great, just what i needed" ->
            if (previous == Cue.SETBACK) "这下可好了！" else null
        "[sarcastically] great", "(sarcastically) great" -> "这下可好了！"
        "yeah, right", "yeah right" -> if (previous == Cue.IMPROBABLE) "我才不信呢。" else null
        "break a leg" -> if (previous == Cue.PERFORMANCE) "祝你演出顺利！" else null
        else -> null
    }

    private companion object {
        val greetings = setOf(
            "how are you", "how are you doing", "how are you today", "are you okay", "are you all right",
            "you okay", "you all right", "hello, how are you", "hi, how are you"
        )
        val identifyingFood = setOf("what's that", "what is that", "what's this", "what is this")
        val disbelief = setOf("i don't buy it", "i'm not buying it")
    }
}

internal data class BilingualPhrase(val english: String, val chinese: String)
