package app.lantern

/** Only English uses these turns and repaired inputs. The study line keeps the original Mandarin. */
internal class MandarinDialogue(
    romanize: (String) -> String,
    private val translate: (String) -> String
) {
    private val boundary = Regex(
        """(?<=[。？！!?])(?![。？！!?])|(?<!干吗)(?<=吗)(?![啡。？！!?])""" +
            """|(?:(?<=对吧)|(?<=没问题吧))(?![。？！!?])|(?<=[啊呀])(?=你们|我们|可是|但是|不过)"""
    )
    private val request = Regex("""(?:是|对|好)吧[?？ ，,]*(?:给|帮|让|替)我""")
    private val confirmation = Regex("""(没错|是的|不是的|对的)(?=[他她我你这那A-Za-z])(.+)""")
    private val question = Regex(
        """(?:吗|对吧|是吧|没问题吧|了没有|对不对|是不是|好不好)$""" +
            """|^(?:请问|那)?(?:你们?|您|他|她|我们)?(?:有没有|是不是|能不能|会不会|可不可以)"""
    )
    private val trim = " ，,。？！.!?～~"
    private fun clean(text: String) = text.trim { it in trim }
    private fun asks(text: String) = question.containsMatchIn(clean(text)) || text.endsWith("?") || text.endsWith("？")

    fun turns(source: String): List<String> {
        if (request.containsMatchIn(source)) return listOf(source)
        val parts = source.split(boundary, limit = MAX_DIALOGUE_TURNS + 1).map { it.trim(' ', '，', ',') }
            .filter { clean(it).isNotEmpty() }
        if (parts.size == 2 && asks(parts.first()) && !negative.matches(clean(parts.first()))) {
            confirmation.matchEntire(parts.last())?.let {
                return listOf(parts.first(), it.groupValues[1], it.groupValues[2])
            }
        }
        return if (parts.size in 2..MAX_DIALOGUE_TURNS) parts else listOf(source)
    }

    fun gloss(source: String, parts: List<String>, previous: String): String {
        // Keep short asides with their speaker unless we have a question/reply pair.
        if (parts.size > 1 && !asks(parts.first()) && parts.drop(1).any { clean(it).length <= 4 }) {
            return translate(source)
        }
        val outputs = parts.mapIndexed { i, text ->
            val prior = if (i == 0) previous else parts[i - 1]
            reply(text, prior) ?: names.gloss(text) ?: reassurance(text) ?: model(text, prior)
        }
        // Do not silently lose a reply if the sentence model rejected one of the turns.
        return if (outputs.size > 1 && outputs.any { it.isBlank() }) translate(source) else outputs.joinToString(" ")
    }

    private fun model(text: String, prior: String): String {
        val adjusted = input(text, prior)
        val first = translate(adjusted)
        if (adjusted == text) return first
        return TranslationChecks.choose(adjusted, first, fromEnglish = false) { translate(text) }
    }

    private val names = MandarinNames(romanize, translate)
    // 想开点 is advice to take things in stride. A longer phrase starting with
    // 想开 can instead be about wanting to start a business or drive a car.
    private val comfort = Regex("""想开(?:一)?点(?:吧|儿吧?)?[。！!]?([，,].+)?""")

    private fun reassurance(text: String): String? {
        val rest = comfort.matchEntire(text)?.groupValues?.get(1) ?: return null
        val advice = "Try not to take it to heart."
        if (rest.isEmpty()) return advice
        val reason = translate(rest.drop(1).trim())
        return if (reason.isBlank()) null else "$advice $reason"
    }

    private val hesitation = Regex("^[啊嗯呃哦][ ，,～~]*")
    private val negative = Regex("(?:你|您)(?:今天|明天|现在)?不(来|去|走|吃|喝)了?吗")
    private val ability = Regex("^(?:那|请问)?(?:你们?|您|他|她)会(?!议|计|员)")
    private val actions = mapOf("来" to "coming", "去" to "going", "走" to "leaving", "吃" to "eating", "喝" to "drinking")

    private fun reply(text: String, prior: String): String? {
        if (!asks(prior) || asks(text)) return null
        val prompt = clean(prior)
        val answer = clean(text).replaceFirst(hesitation, "")
        // After a negative question a bare English yes or no can reverse the meaning.
        negative.matchEntire(prompt)?.let {
            val verb = it.groupValues[1]
            val action = actions.getValue(verb)
            return when {
                Regex("(?:(?:对|是的|没错)[，, ]*)?我?不" + verb + "了?").matches(answer) ->
                    "No, I'm not $action."
                Regex("(?:(?:不是|不)[，, ]+)?我?" + verb).matches(answer) -> "Yes, I am $action."
                else -> null
            }
        }
        val completed = prompt.any { it in "有过了没" }
        return when (answer) {
            "对", "对对", "对的", "没错", "是的" -> "That's right."
            "不是的" -> "No, that's not right."
            "还没", "还没有" -> if (completed) "Not yet." else null
            "没", "没有" -> if (completed) "No." else null
            "我有", "有" -> if (prompt.startsWith("你有")) "Yes, I do." else null
            "会", "不会" -> if (!ability.containsMatchIn(prompt)) null else if (answer == "会") "Yes." else "No."
            "不知道" -> if ("知道" in prompt) "I don't know." else null
            "听到了", "没听到" -> if ("听到" in prompt && "我说" in prompt && prompt.startsWith("你")) {
                if (answer == "听到了") "I heard you." else "I didn't hear you."
            } else null
            else -> null
        }
    }

    private val location = Regex("([你他她])(?:现在|刚才|刚刚|已经)?(在|去|回)了?哪[里儿]?了?[呢啊]?")
    private val response = Regex("(?:在|去|回)(?!哪|不|答|忆|来吧)[^我你他她请吧呢等别让叫？！!?，,]{1,10}")
    private val reaction = Regex("我们?(?:当时|那时候|刚才|本来)")
    private val feeling = Regex("^(?:为之|觉得|感到|以为|非常|特别|很|真的很)")
    private val intention = Regex("我们?(?:一直)?都?(?:非常[地的]?)?(?:想要|希望|打算|准备)")
    private val predicate = Regex("^(?:自己|能够|能有|有一个|有更多|把|成为|学会)")
    private val money = Regex("钱|开销|花费|工资|收入|预算|买.+(?:衣服|东西|用品)")
    private val leaving = Regex("要走了|离开|淘汰|辞职")

    /** Insert a missing subject only for a compatible short reply. Never prefix an unrelated turn. */
    internal fun input(text: String, prior: String): String {
        if (!asks(text)) {
            location.matchEntire(clean(prior))?.let {
                val (subject, verb) = it.destructured
                if (!text.endsWith("！") && !text.endsWith("!") && response.matches(clean(text)) &&
                    (text.startsWith(verb) || verb == "去" && text.startsWith("回"))) {
                    return (if (subject == "你") "我" else subject) + text
                }
            }
            val lead = prior.trimEnd(' ', ',', '，', '～')
            if (reaction.matches(lead) && feeling.containsMatchIn(text) ||
                intention.matches(lead) && predicate.containsMatchIn(text)) return lead + text
        }
        val adjusted = when {
            // The generic model reads 主办 as sponsorship even in a lawyer's title.
            "主办律师" in text -> text.replace("主办律师", "首席律师")
            money.containsMatchIn(prior) && "足够花" !in text ->
                text.replace(Regex("够花(?=[的了吗]?[。？！!?]?$)"), "够用")
            leaving.containsMatchIn(prior) ->
                text.replace(Regex("不走[，,]?走的(?=就是|是)"), "不离开，离开的")
            else -> text
        }
        return if (asks(adjusted)) adjusted.trimEnd('.', '。', '?', '？') + "？" else adjusted
    }
}
