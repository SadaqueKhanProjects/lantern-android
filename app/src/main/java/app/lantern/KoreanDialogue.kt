package app.lantern

/** Complete clauses only. Keep questions about a purchase or residence, negatives and
 * unknown subjects on the normal Korean → English → Mandarin route. */
internal object KoreanDialogue {
    private val negativeRequest = Regex("지\\s*마(?:세요|십시오)$")
    private val question = Regex("(?:되|있|없)나요[.。]?$")

    // Punctuation can change the pivot translation even when every syllable is
    // correct. Limit repairs to explicit endings. Verbs like 만나요 can be statements.
    fun forTranslation(source: String) = when {
        negativeRequest.containsMatchIn(source) -> "$source."
        question.containsMatchIn(source) -> source.trimEnd('.', '。') + "?"
        else -> source
    }

    // 깎다 also means peel, shave or cut. Only assume bargaining without an explicit
    // price for the narrower "this/that, just a little" construction.
    private val discount = Regex(
        "(?:(?:이거|그거|저거)?(?:가격|값)(?:을|은)?(?:조금만|좀만|조금|좀)?|(?:이거|그거|저거)(?:조금만|좀만))" +
            "깎아(?:주세요|주실래요|주실수있나요|주실수있어요)[.?!。？！]?"
    )
    // Keep the payment method and the conditional together. Even with the right
    // syllables, the model can lose the cash or discount concept.
    private val payment = Regex(
        "(현금으로|카드로)(?:내면|결제하면|지불하면)할인(?:이)?(?:되나요|됩니까)[.?!。？！]?"
    )

    fun lookup(source: String): BilingualPhrase? {
        val text = source.filterNot { it.isWhitespace() }
        if (discount.matches(text)) {
            val (en, zh) = when (text.first()) {
                '이' -> " on this" to "这个"
                '그', '저' -> " on that" to "那个"
                else -> "" to ""
            }
            return BilingualPhrase("Could you lower the price$en a little?", "${zh}能便宜一点吗？")
        }
        payment.matchEntire(text)?.let {
            val (en, zh) = if (it.groupValues[1] == "현금으로") "in cash" to "付现金" else "by card" to "刷卡"
            return BilingualPhrase("Is there a discount if I pay $en?", "${zh}能打折吗？")
        }
        buy.matchEntire(text)?.let { return purchase(it) }
        lives.matchEntire(text)?.let { return residence(it) }
        return null
    }

    // 살게요 may mean "I'll live" or "I'll buy". Require a first-person offer and a known object.
    private val items = mapOf(
        "아침" to ("breakfast" to "早饭"), "점심" to ("lunch" to "午饭"), "저녁" to ("dinner" to "晚饭"),
        "커피" to ("coffee" to "咖啡"), "간식" to ("snacks" to "零食"), "술한잔" to ("drinks" to "喝酒")
    )
    private val item = items.keys.joinToString("|")
    private val buy = Regex(
        "(오늘|이번엔|이번에는)?(?:(?:제가|내가)($item)(?:은|는|을|를)?|" +
            "($item)(은|는|을|를)?(?:제가|내가))(?:살게요?|사겠습니다)[.!。！]?"
    )

    private fun purchase(match: MatchResult): BilingualPhrase {
        val groups = match.groupValues
        val product = groups[2].ifEmpty { groups[3] }
        val (en, zh) = items.getValue(product)
        val (whenEn, whenZh) = when (groups[1]) {
            "오늘" -> " today" to "今天"
            "" -> "" to ""
            else -> " this time" to "这次"
        }
        // An ordinary purchase need not be a promise to treat the whole group.
        val treat = groups[4] == "은" || groups[4] == "는" || product == "술한잔"
        val english = when {
            !treat -> "I'll buy $en"
            product == "간식" -> "Snacks are on me"
            product == "술한잔" -> "Drinks are on me"
            else -> "${en.replaceFirstChar { it.uppercase() }} is on me"
        }
        val chinese = if (treat) "${zh}我请客" else "${zh}我来买"
        return BilingualPhrase("$english$whenEn.", "$whenZh$chinese。")
    }

    // Preserve the family relationship across the translation pivot, where it can become just "she".
    private val cities = mapOf(
        "서울" to ("Seoul" to "首尔"), "부산" to ("Busan" to "釜山"), "인천" to ("Incheon" to "仁川"),
        "대구" to ("Daegu" to "大邱"), "대전" to ("Daejeon" to "大田"), "제주" to ("Jeju" to "济州")
    )
    private val lives = Regex(
        "(?:저는|나는|제가|내가|(?:우리|제|내)?(누나|언니|형|오빠|엄마|아빠)(?:은|는|이|가))" +
            "(${cities.keys.joinToString("|")})에(?:서)?(혼자)?(?:살아요|삽니다)[.!。！]?"
    )

    private fun residence(match: MatchResult): BilingualPhrase {
        val (_, person, city, alone) = match.groupValues
        val (subject, who) = when (person) {
            "누나", "언니" -> "My older sister lives" to "我姐姐"
            "형", "오빠" -> "My older brother lives" to "我哥哥"
            "엄마" -> "My mum lives" to "我妈妈"
            "아빠" -> "My dad lives" to "我爸爸"
            else -> "I live" to "我"
        }
        val (en, zh) = cities.getValue(city)
        return if (alone.isEmpty()) BilingualPhrase("$subject in $en.", "${who}住在$zh。")
            else BilingualPhrase("$subject alone in $en.", "${who}一个人住在$zh。")
    }
}
