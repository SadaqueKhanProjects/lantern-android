package app.lantern

/** Resolve a complete Korean turn in both languages before an English pivot
 * loses the social meaning. The caller owns the previous Korean turn. */
internal object KoreanDialogue {
    // Split only between Korean words at explicit sentence endings. A decimal
    // or pause inside a sentence must not create a new speaker or reply.
    private val boundary = Regex("(?<=[가-힣][?!。.！？])\\s*(?=[가-힣])")

    fun turns(source: String): List<String> {
        val parts = source.split(boundary, limit = MAX_DIALOGUE_TURNS + 1)
        return if (parts.size <= MAX_DIALOGUE_TURNS) parts else listOf(source)
    }

    private val negativeRequest = Regex("지\\s*마(?:세요|십시오)$")
    private val question = Regex("(?:(?:되|있|없)나요|시겠어요|실래요|까요|습니까)[.。]?$")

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

    fun lookup(source: String, previous: String = ""): BilingualPhrase? {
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

        val body = text.trimEnd('.', '。', '!', '！', '?', '？')
        conversationQuestion(body)?.let { return it }
        location.matchEntire(body)?.let {
            return if (it.groups[1] != null) BilingualPhrase("Where are you now?", "您现在在哪儿？")
                else BilingualPhrase("Where are you?", "您在哪儿？")
        }
        // A rising greeting is still a greeting. 네? is a request to repeat,
        // and 배고파요? is a question about someone else's appetite.
        if (('?' in text || '？' in text) && !greeting.matches(body)) return null
        correction.matchEntire(body)?.let {
            val (en, zh) = family.getValue(it.groupValues[1])
            return BilingualPhrase("It was my $en, not me.", "不是我，是我$zh。")
        }
        return conversation(body) ?: expression(body) ?: address(body) ?: reply(body, previous.filterNot { it.isWhitespace() })
    }

    // These constructions carry the question even when speech recognition
    // omits the question mark. Do not infer "you" just from a rising ending.
    private val incident = Regex("무슨일(?:이)?(있었|있)(?:어|어요|으세요|습니까)")
    private val towardsMe = Regex("(?:나|저)(?:한테|에게)왜(?:이래요?|이러세요|그러세요|그래요?)")
    private val meaning = Regex("(?:그게|이게)?무슨(?:말|뜻)(?:이야|이에요|입니까)")

    private fun conversationQuestion(body: String): BilingualPhrase? {
        incident.matchEntire(body)?.let {
            return if (it.groupValues[1] == "있었") BilingualPhrase("Did something happen?", "出什么事了吗？")
                else BilingualPhrase("Is something wrong?", "出什么事了？")
        }
        if (towardsMe.matches(body)) return BilingualPhrase("Why are you treating me like this?", "你为什么这样对我？")
        if (meaning.matches(body)) {
            return if (body.startsWith("이게")) BilingualPhrase("What does this mean?", "这是什么意思？")
                else BilingualPhrase("What does that mean?", "那是什么意思？")
        }
        return null
    }

    private val family = mapOf(
        "누나" to ("older sister" to "姐姐"), "언니" to ("older sister" to "姐姐"),
        "형" to ("older brother" to "哥哥"), "오빠" to ("older brother" to "哥哥"),
        "엄마" to ("mum" to "妈妈"), "아빠" to ("dad" to "爸爸")
    )
    private val familyMember = family.keys.joinToString("|")
    private val correction = Regex("(?:내가|제가)아니라(?:우리|제|내)($familyMember)(?:이|가)그랬어요?")
    private val listen = Regex("(?:내|제)(?:말|얘기|이야기)(?:을|를)?(?:좀)?들어(?:봐요?|보세요|줘요?|주세요)")
    private val playAlong = Regex("(?:내|제)?장단(?:을)?(?:좀)?맞춰(?:줘요?|주세요|봐요?)")
    private val dismissal = Regex("신경(?:을)?쓰지마(?:세요|십시오|요)?")
    private val leaving = Regex("(?:나|저)?먼저갈게요?")
    private val talk = Regex("우리(?:잠깐)?(?:얘기|이야기)(?:좀)?(?:하자|해요)")
    private val nonsense = Regex("말도안되는(?:소리|말)(?:를|을)?하지마(?:세요|요)?")

    private fun conversation(body: String): BilingualPhrase? = when {
        listen.matches(body) -> BilingualPhrase("Please hear me out.", "请听我把话说完。")
        playAlong.matches(body) -> BilingualPhrase("Please play along.", "配合我一下吧。")
        dismissal.matches(body) -> BilingualPhrase("Don't worry about it.", "别放在心上。")
        leaving.matches(body) -> BilingualPhrase("I'll head out first.", "我先走了。")
        body == "내말은그게아니야" || body == "제말은그게아니에요" ->
            BilingualPhrase("That's not what I mean.", "我不是那个意思。")
        body == "먼저들어가세요" -> BilingualPhrase("Go on ahead.", "您先走吧。")
        talk.matches(body) -> BilingualPhrase("Let's talk for a moment.", "咱们聊聊吧。")
        nonsense.matches(body) -> BilingualPhrase("Don't talk nonsense.", "别胡说。")
        body == "말도안돼" || body == "말도안돼요" -> BilingualPhrase("That's ridiculous!", "这也太离谱了！")
        else -> null
    }

    private val greeting = Regex("(?:[가-힣]+님[,，]?)?안녕(?:하세요|하십니까)")
    private val location = Regex("(지금)?어디(?:세요|에?계세요)")

    private fun expression(body: String) = when (body) {
        "안녕하세요", "안녕하십니까" -> BilingualPhrase("Hello.", "您好。")
        "감사합니다", "고맙습니다" -> BilingualPhrase("Thank you.", "谢谢您。")
        "고마워", "고마워요" -> BilingualPhrase("Thanks.", "谢谢。")
        "미안해" -> BilingualPhrase("Sorry.", "对不起。")
        "미안해요", "죄송합니다" -> BilingualPhrase("I'm sorry.", "对不起。")
        "다녀왔어" -> BilingualPhrase("I'm back!", "我回来啦！")
        "다녀왔어요" -> BilingualPhrase("I'm back!", "我回来了！")
        "오랜만이다" -> BilingualPhrase("Long time no see!", "好久不见！")
        "실례합니다" -> BilingualPhrase("Excuse me.", "打扰一下。")
        "어서오세요" -> BilingualPhrase("Welcome!", "欢迎！")
        "맛있게드세요" -> BilingualPhrase("Enjoy your meal.", "请慢用。")
        "눈치좀챙겨", "눈치좀차려" -> BilingualPhrase("Read the room.", "有点眼力见儿吧。")
        "아무렇지도않은척하지마" -> BilingualPhrase("Don't pretend you're fine.", "别装作没事。")
        "배고파요" -> BilingualPhrase("I'm hungry.", "我饿了。")
        "잘먹겠습니다" -> BilingualPhrase("Thanks for the food!", "谢谢，我开动了。")
        "잘먹었어", "잘먹었어요", "잘먹었습니다" -> BilingualPhrase("Thanks for the meal.", "谢谢招待。")
        "안녕히가세요" -> BilingualPhrase("Take care on your way.", "您慢走。")
        "안녕히계세요" -> BilingualPhrase("Goodbye.", "再见。")
        "다녀오겠습니다" -> BilingualPhrase("I'm heading out. See you later.", "我出门了，回头见。")
        "수고하셨습니다", "수고하셨어요" -> BilingualPhrase("Thanks for your hard work.", "辛苦您了。")
        "연락드릴게요" -> BilingualPhrase("I'll be in touch.", "我会联系您的。")
        "먼저들어가보겠습니다" -> BilingualPhrase("I'll be leaving now.", "我先告辞了。")
        "모르겠어요" -> BilingualPhrase("I'm not sure.", "我不太清楚。")
        else -> null
    }

    // 님 marks respect, not gender. Require an explicit role and a surname
    // whose reading the dictionary supports. 선생님 alone is ambiguous.
    private val names = mapOf("김" to ("Kim" to "金"), "최" to ("Choi" to "崔"), "윤" to ("Yoon" to "尹"))
    private val roles = mapOf(
        "변호사" to ("Attorney" to "律师"), "교수" to ("Professor" to "教授"),
        "판사" to ("Judge" to "法官"), "형사" to ("Detective" to "警官")
    )
    private val honorific = Regex("([가-힣])([가-힣]+)님([,，]?[가-힣]+)")
    private val ask = Regex("께(?:한번)?(?:여쭤|물어)볼게요")

    private fun address(body: String): BilingualPhrase? {
        val (_, surname, title, ending) = honorific.matchEntire(body)?.groupValues ?: return null
        val (name, hanzi) = names[surname] ?: return null
        val (role, profession) = roles[title] ?: return null
        val en = "$role $name"
        val zh = hanzi + profession
        if (ask.matches(ending)) return BilingualPhrase("I'll ask $en.", "我去问问$zh。")
        return when (ending.trimStart(',', '，')) {
            "안녕하세요", "안녕하십니까" -> BilingualPhrase("Hello, $en.", "$zh，您好。")
            "감사합니다" -> BilingualPhrase("Thank you, $en.", "$zh，谢谢您。")
            "잠시만요", "잠깐만요" -> BilingualPhrase("$en, one moment, please.", "$zh，请稍等。")
            "먼저들어가보겠습니다" -> BilingualPhrase("$en, I'll be leaving now.", "$zh，我先告辞了。")
            "질문이있습니다" -> BilingualPhrase("$en, I have a question.", "$zh，我有个问题。")
            else -> null
        }
    }

    private val finishedMeal = Regex("잘먹(?:었습니다|었어|었어요)[.!。！]*")
    private val offer = Regex("(다음에는?|다음엔|이번에는?|이번엔|오늘은)?(?:내가|제가)살게요?")
    private val places = mapOf(
        "집" to ("home" to "家"), "회사" to ("work" to "公司"), "학교" to ("school" to "学校"),
        "사무실" to ("the office" to "办公室"), "공항" to ("the airport" to "机场")
    )
    private val placeReply = Regex("(.+?)(?:이에요|예요|이요|요|입니다)")
    private val wellbeing = setOf("괜찮아요", "괜찮으세요", "괜찮으십니까")
    private val notGoing = Regex("안가(?:요|세요|시나요)|가지않(?:아요|으세요|으시나요)")
    private val hasItem = Regex("(?:증거|시간|질문|우산|약속|돈)(?:이|가)?있(?:어요|으세요|습니까)")

    private fun reply(body: String, previous: String): BilingualPhrase? {
        // 살게요 can also mean "I'll live". A completed meal and an explicit
        // first-person payer together support the offer to pick up the bill.
        if (finishedMeal.matches(previous) && offer.matches(body)) {
            return when {
                body.startsWith("다음") -> BilingualPhrase("It's on me next time.", "下次我请客。")
                body.startsWith("오늘") -> BilingualPhrase("It's on me today.", "今天我请客。")
                else -> BilingualPhrase("It's on me this time.", "这次我请客。")
            }
        }
        if (location.matches(previous.trimEnd('?', '？', '.', '。'))) {
            val place = placeReply.matchEntire(body)?.groupValues?.get(1) ?: return null
            val (en, zh) = places[place] ?: return null
            return BilingualPhrase("I'm at $en.", "我在$zh。")
        }
        if (!previous.endsWith('?') && !previous.endsWith('？')) return null
        val question = previous.dropLast(1)
        // 네 confirms a negative premise. A bare 아니요 disputes it without
        // necessarily committing the speaker to a different course of action.
        return when {
            notGoing.matches(question) -> when (body) {
                "네", "예" -> BilingualPhrase("That's right.", "对，不去。")
                "아니요", "아뇨" -> BilingualPhrase("No, that's not right.", "不是的。")
                "네안가요", "네,안가요", "네，안가요" -> BilingualPhrase("That's right, I'm not going.", "对，我不去。")
                "아니요가요", "아니요,가요", "아니요，가요" -> BilingualPhrase("Actually, I'm going.", "不，我去。")
                else -> null
            }
            hasItem.matches(question) -> when (body) {
                "없어요", "없습니다", "아니요", "아뇨" -> BilingualPhrase("No.", "没有。")
                "있어요", "있습니다", "네", "예" -> BilingualPhrase("Yes.", "有。")
                else -> null
            }
            question in wellbeing && body == "괜찮아요" ->
                BilingualPhrase("I'm fine.", "我没事。")
            else -> null
        }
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
        "(?:저는|나는|제가|내가|(?:우리|제|내)?($familyMember)(?:은|는|이|가))" +
            "(${cities.keys.joinToString("|")})에(?:서)?(혼자)?(?:살아요|삽니다)[.!。！]?"
    )

    private fun residence(match: MatchResult): BilingualPhrase {
        val (_, person, city, alone) = match.groupValues
        val (subject, who) = family[person]?.let { (en, zh) -> "My $en lives" to "我$zh" } ?: ("I live" to "我")
        val (en, zh) = cities.getValue(city)
        return if (alone.isEmpty()) BilingualPhrase("$subject in $en.", "${who}住在$zh。")
            else BilingualPhrase("$subject alone in $en.", "${who}一个人住在$zh。")
    }
}
