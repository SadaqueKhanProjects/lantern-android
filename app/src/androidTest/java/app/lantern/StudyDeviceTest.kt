package app.lantern

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Exercise all three bundled translators on ARM64 without opening the microphone or a projection. */
@RunWith(AndroidJUnit4::class)
class StudyDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun adjacentAnswersAndNamesKeepTheOriginalStudyLine() {
        Study(context).use { study ->
            study.render(Utterance("你会开车吗？", "zh", false))
            val reply = study.render(Utterance("不会。", "zh", true))
            verify(reply)
            assertEquals("No.", reply.english)
            assertEquals("不会。", reply.chinese)
            val introduction = study.render(Utterance("这位是任教授。", "zh", false))
            verify(introduction)
            assertEquals("This is Professor Ren.", introduction.english)
            assertEquals("rén", introduction.words.single { it.han == "任" }.pinyin)

            study.render(Utterance("Would you like some coffee?", "en", false))
            val fresh = study.render(Utterance("I'm good.", "en", false))
            assertTrue("不用了" !in fresh.chinese)
        }
    }

    @Test fun aKoreanModelTurnCanSitBetweenTwoDirectTranslations() {
        Study(context).use { study ->
            val line = study.render(Utterance("안녕하세요. 문이 열립니다. 감사합니다.", "ko", false))
            verify(line)
            assertTrue(line.chinese.startsWith("您好。") && line.chinese.endsWith("谢谢您。"))
            assertTrue('门' in line.chinese && line.english.contains("door", ignoreCase = true))
            assertTrue(line.english.startsWith("Hello. ") && line.english.endsWith(" Thank you."))
        }
    }

    @Test fun numberedLineAndFarewellKeepTheirContextInThePackagedDictionary() {
        Study(context).use { study ->
            val row = study.render("第一行是标题。", null, "zh")
            val answer = study.render("行，明天见。", null, "zh")
            assertTrue(row.words.any { it.han == "行" && it.pinyin == "háng" && "line" in it.meaning })
            assertTrue(answer.words.any { it.han == "行" && it.pinyin == "xíng" })
            assertTrue(answer.words.any { it.han == "明天见" && it.meaning == "see you tomorrow" })
        }
    }

    @Test fun koreanDialogueUsesTheStudyDictionaryAndRespectsSuppliedEnglish() {
        Study(context).use { study ->
            val source = "우리 형은 대전에 살아요."
            val caption = study.render(source, null, "ko")
            verify(caption)
            assertEquals("我哥哥住在大田。", caption.chinese)
            val supplied = "My brother lives in Daejeon."
            assertEquals(supplied, study.render(source, supplied, "ko").english)
        }
    }

    @Test fun allModelDirectionsRunWithLocalAssets() {
        Study(context).use { study ->
            val english = study.render("The train arrives at the station tomorrow.", null, "en")
            assertEquals("The train arrives at the station tomorrow.", english.english)
            verify(english)

            val mandarin = study.render("我喜歡喝咖啡。", null, "zh")
            assertEquals("我喜欢喝咖啡。", mandarin.chinese)
            assertEquals("kā fēi", mandarin.words.single { it.han == "咖啡" }.pinyin)
            verify(mandarin)

            val korean = study.render("저는 오늘 친구와 함께 영화를 봤어요.", null, "ko")
            verify(korean)

            // Switching back after loading both Korean and English model weights
            // must preserve the Mandarin source characters and word readings.
            val again = study.render("我们快迟到了。", null, "zh")
            assertEquals("我们快迟到了。", again.chinese)
            assertEquals("chí dào", again.words.single { it.han == "迟到" }.pinyin)
            verify(again)
        }
    }

    private fun verify(line: Caption) {
        assertTrue(line.english.any { it.lowercaseChar() in 'a'..'z' })
        assertTrue(line.chinese.any { it in '一'..'鿿' })
        assertEquals(line.chinese, line.words.joinToString("") { it.han })
        assertTrue(line.words.any { it.pinyin.isNotBlank() && it.meaning.isNotBlank() })
    }
}
