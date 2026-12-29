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
        assertEquals(BilingualPhrase("Dinner is on me.", "晚饭我请客。"), KoreanOffers.lookup("저녁은 제가 살게요."))
        assertEquals(BilingualPhrase("I'll buy lunch today.", "今天午饭我来买。"), KoreanOffers.lookup("오늘 내가 점심을 살게!"))
        assertEquals(BilingualPhrase("I'll buy coffee.", "咖啡我来买。"), KoreanOffers.lookup("제가 커피를 살게요."))
        assertEquals(BilingualPhrase("Coffee is on me.", "咖啡我请客。"), KoreanOffers.lookup("커피는제가사겠습니다"))
        for (text in listOf("서울에서 살게요.", "제가 저녁을 안 살게요.", "누가 커피를 살게요?",
            "내가 커피를 살게요?", "언니가 저녁을 살게요.", "저녁은 제가 살게요. 먼저 가세요.")) {
            assertNull(KoreanOffers.lookup(text))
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
