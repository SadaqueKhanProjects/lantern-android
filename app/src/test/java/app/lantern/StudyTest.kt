package app.lantern

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyTest {
    private val root = listOf(File("generated/assets/study"), File("../generated/assets/study"))
        .first { it.isDirectory }
    private val dictionary by lazy { Lexicon(File(root, "words.lex").readBytes()) }
    private val dialogue = Dialogue(File(root, "dialogue.tsv").readLines())
    private fun terms(text: String): List<Word> = dictionary.words(text, "") { error("Missing $it") }

    @Test fun wholeSentenceMatchesRespectQuestionAndNegation() {
        assertEquals("我快迟到了。", dialogue.lookup("I'm running late."))
        assertEquals("我不会迟到。", dialogue.lookup("I’m not running late."))
        assertEquals("你能帮我一下吗？", dialogue.lookup("Can you give me a hand?"))
        assertNull(dialogue.lookup("I'm running late because the bus broke down."))
        assertNull(dialogue.lookup("I'm running late?"))
    }

    @Test fun onlySchedulingRequestsMoveToATime() {
        assertEquals("能改到明天上午吗？", dialogue.lookup("Can we move it to tomorrow morning?"))
        assertEquals("会议能改到今天下午吗？", dialogue.lookup("Could we reschedule the meeting to this afternoon?"))
        assertNull(dialogue.lookup("Can we move it to the other room?"))
        assertNull(dialogue.lookup("Can we move it to tomorrow morning instead of cancelling?"))
        assertNull(dialogue.lookup("Can't we move it to tomorrow morning?"))
    }

    @Test fun koreanMealOffersPreserveThePayerWithoutInventingOne() {
        assertEquals(BilingualPhrase("Dinner is on me.", "晚饭我请客。"), KoreanDialogue.lookup("저녁은 제가 살게요."))
        assertEquals(BilingualPhrase("I'll buy lunch today.", "今天午饭我来买。"), KoreanDialogue.lookup("오늘 내가 점심을 살게!"))
        assertEquals(BilingualPhrase("I'll buy coffee.", "咖啡我来买。"), KoreanDialogue.lookup("제가 커피를 살게요."))
        assertEquals(BilingualPhrase("Coffee is on me.", "咖啡我请客。"), KoreanDialogue.lookup("커피는제가사겠습니다"))
        for (text in listOf("서울에서 살게요.", "제가 저녁을 안 살게요.", "누가 커피를 살게요?",
            "내가 커피를 살게요?", "언니가 저녁을 살게요.", "저녁은 제가 살게요. 먼저 가세요.")) {
            assertNull(KoreanDialogue.lookup(text))
        }
    }

    @Test fun purchasePreservesTimeAndObject() {
        assertEquals(BilingualPhrase("Snacks are on me this time.", "这次零食我请客。"),
            KoreanDialogue.lookup("이번에는 간식은 제가 살게요."))
        assertEquals(BilingualPhrase("Drinks are on me this time.", "这次喝酒我请客。"),
            KoreanDialogue.lookup("이번에는 내가 술 한 잔 살게."))
    }

    @Test fun requestsForDiscountsDoNotApplyToHairOrFood() {
        assertEquals("那个能便宜一点吗？", KoreanDialogue.lookup("저거 좀만 깎아 주실래요?")?.chinese)
        assertEquals("Could you lower the price a little?", KoreanDialogue.lookup("가격을 깎아 주세요")?.english)
        for (text in listOf("머리를 좀 깎아 주세요", "이거 사과 좀 깎아 주세요", "이거 깎아 주세요",
            "이거 좀 깎아 주세요", "저거 조금만 깎아 주지 마세요.", "가격을 깎아 주세요. 부탁합니다.")) {
            assertNull(KoreanDialogue.lookup(text))
        }
    }

    @Test fun residenceKeepsSubjectAndLivingAlone() {
        assertEquals(BilingualPhrase("My older sister lives alone in Incheon.", "我姐姐一个人住在仁川。"),
            KoreanDialogue.lookup("제 누나는 인천에서 혼자 살아요."))
        assertEquals("I live in Daegu.", KoreanDialogue.lookup("나는 대구에 삽니다")?.english)
        for (text in listOf("형은 서울에 살아요?", "엄마는 부산에 안 살아요.", "우리는 제주에 살아요.",
            "언니는 부산에 살았어요.", "제가 대구에서 살게요.")) assertNull(KoreanDialogue.lookup(text))
    }

    @Test fun paymentQuestionsKeepTheConditionWithoutPromisingADiscount() {
        assertEquals(BilingualPhrase("Is there a discount if I pay by card?", "刷卡能打折吗？"),
            KoreanDialogue.lookup("카드로 결제하면 할인이 됩니까?"))
        assertEquals("付现金能打折吗？", KoreanDialogue.lookup("현금으로 지불하면 할인 되나요")?.chinese)
        for (text in listOf("카드로 내면 할인돼요.", "현금으로 내면 할인 안 되나요?",
            "카드로 결제하면 적립이 되나요?", "현금으로 내면 할인이 되나요? 아니요.")) {
            assertNull(KoreanDialogue.lookup(text))
        }
    }

    @Test fun politeProhibitionGetsOnlyAMissingFullStop() {
        assertEquals("가지 마세요.", KoreanDialogue.forTranslation("가지 마세요"))
        assertEquals("포기하지마십시오.", KoreanDialogue.forTranslation("포기하지마십시오"))
        for (text in listOf("가지 마세요!", "가지 마세요?", "가지 마세요. 부탁해요", "안녕하세요")) {
            assertEquals(text, KoreanDialogue.forTranslation(text))
        }
    }

    @Test fun questionMarkRequiresAnInterrogativeEnding() {
        assertEquals("예약할 수 있나요?", KoreanDialogue.forTranslation("예약할 수 있나요."))
        assertEquals("주차가 되나요?", KoreanDialogue.forTranslation("주차가 되나요"))
        for (text in listOf("내일 만나요", "왜 없나요?", "예약이 되나요, 아니면 안 되죠?")) {
            assertEquals(text, KoreanDialogue.forTranslation(text))
        }
    }

    @Test fun briefContextCanChangeAnIdiomaticReading() {
        val cake = "It's a piece of cake."
        assertEquals("这太简单了！", dialogue.lookup(cake))
        dialogue.lookup("What did you have for dessert?")
        assertEquals("这是一块蛋糕。", dialogue.lookup(cake))
        dialogue.lookup("What did you have for dessert?", 0L)
        assertEquals("这太简单了！", dialogue.lookup(cake, 11_000_000_000L))
        dialogue.lookup("Would you like some tea?")
        assertEquals("不用了，谢谢。", dialogue.lookup("I'm good."))
        dialogue.lookup("How are you?")
        assertEquals("我很好。", dialogue.lookup("I'm good."))
        dialogue.lookup("What did you have for dessert?")
        dialogue.reset()
        assertEquals("这太简单了！", dialogue.lookup(cake))
    }

    @Test fun allDesktopUtterancesStayAligned() {
        val phrases = File(root, "dialogue.tsv").readLines()
        assertTrue(phrases.size >= 300)
        for (row in phrases) {
            val english = row.substringBefore('\t')
            val chinese = row.substringAfter('\t')
            assertEquals(chinese, dialogue.lookup(english))
            val words = terms(chinese)
            assertEquals(chinese, words.joinToString("") { it.han })
            assertTrue(words.filter { it.han.first() in '㐀'..'鿿' }.all { it.pinyin.isNotBlank() && it.meaning.isNotBlank() })
        }
    }

    @Test fun pinyinAndGlossFollowWholeWords() {
        val terms = terms("我们快迟到了。")
        assertEquals(listOf("我们", "快", "迟到", "了", "。"), terms.map { it.han })
        assertEquals("wǒ men", terms[0].pinyin)
        assertEquals("about to / soon", terms[1].meaning)
        assertEquals("chí dào", terms[2].pinyin)
        assertEquals("le", terms[3].pinyin)
        assertEquals("fast / quick", terms("他说得很快。").first { it.han == "快" }.meaning)
        assertEquals("yín háng", terms("我在银行工作").first { it.han == "银行" }.pinyin)
        assertEquals("huán", terms("他还钱了").first { it.han == "还" }.pinyin)
        assertEquals("hái", terms("我还没去").first { it.han == "还" }.pinyin)
        assertEquals("yīn yuè", terms("音乐").single().pinyin)
    }

    @Test fun numberedRowsAndAgreementUseDifferentReadings() {
        for (text in listOf("第一行是标题。", "请读第十二行。", "你说的是第几行？")) {
            assertEquals(Word("行", "háng", "row / line"), terms(text).single { it.han == "行" })
        }
        val answer = terms("行，明天见。")
        assertEquals(Word("行", "xíng", "okay / possible"), answer.first())
        assertEquals(Word("明天见", "míng tiān jiàn", "see you tomorrow"), answer.single { it.han == "明天见" })
    }

    @Test fun shortGrammarExplanationsMatchRoleInSentence() {
        fun find(sentence: String, word: String) = terms(sentence).first { it.han == word }.meaning
        assertEquals("decision", find("这是你的决定。", "决定"))
        assertEquals("to decide", find("你决定吧。", "决定"))
        assertTrue(find("这太简单了！", "了").contains("emphasises"))
        assertTrue(find("你能帮我一下吗？", "一下").contains("softens"))
        assertEquals("no need to", find("不用了，谢谢。", "不用"))
        assertEquals("hurry up", find("没事儿，快点儿！", "快点儿"))
    }

    @Test fun codesAndNumbersStayIntact() {
        val text = "G12，Wi-Fi 和 1.25！8:30"
        val terms = terms(text)
        assertEquals(text, terms.joinToString("") { it.han })
        assertTrue(terms.map { it.han }.containsAll(listOf("G12", "Wi-Fi", "1.25", "8:30")))
    }
}
