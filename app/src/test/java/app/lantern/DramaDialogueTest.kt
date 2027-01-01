package app.lantern

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DramaDialogueTest {
    private val dialogue = Dialogue(emptyList())
    private val calls = mutableListOf<String>()
    private val pipeline = CaptionTranslation(dialogue, { text, _, _ ->
        calls.add(text)
        "model($text)"
    }) { "" }

    private fun caption(source: String) = pipeline.render(source, null, "en").also {
        assertEquals(source, it.english)
    }.chinese

    @Test fun keepTheClauseAndRecogniseAddressAtEitherEnd() {
        assertEquals("法官大人，model(we need 3 minutes)", caption("your honor we need 3 minutes"))
        assertEquals("法官大人，model(Is Ms. Lin here?)", caption("Is Ms. Lin here, Your Honour?"))
        assertEquals("法官大人，反对。", caption("I object your honor"))
        assertEquals("反对有效。", caption("Sustained."))
        assertEquals(listOf("we need 3 minutes", "Is Ms. Lin here?"), calls)
    }

    @Test fun shortAnswersNeedAnAdjacentCompatibleCue() {
        assertEquals("反对，这是传闻证据！反对无效。", caption("Objection, hearsay! Overruled."))
        assertNull(dialogue.lookup("Overruled."))
        dialogue.lookup("Objection", 0)
        assertNull(dialogue.lookup("Sustained", 10_000_000_001))
        caption("Objection.")
        pipeline.reset()
        assertNull(dialogue.lookup("Sustained."))
        caption("How do you plead?")
        pipeline.render("미안해요", null, "ko")
        assertEquals("model(Not guilty.)", caption("Not guilty."))
    }

    @Test fun pleasPreserveSpeakerAndPolarityAndNeverInventAVerdict() {
        assertEquals("被告是否认罪？不认罪。", caption("How does the defendant plead? Not guilty."))
        assertEquals("我的当事人对指控不作抗辩。", caption("My client pleads no contest."))
        assertEquals("她认罪。", caption("She pled guilty."))
        assertEquals("model(She didn't plead guilty.)", caption("She didn't plead guilty."))
        assertEquals("model(He pleaded guilty?)", caption("He pleaded guilty?"))
        assertEquals("model(The jury found her not guilty.)", caption("The jury found her not guilty."))
    }

    @Test fun preserveLiteralUsesAndUnresolvedQuestions() {
        for (text in listOf("Your honor is at stake.", "I respect your honor.", "May I approach?",
            "The defense rests on new evidence.", "The witness is not under oath.", "Do all rise together?")) {
            assertEquals("model($text)", caption(text))
        }
        for (text in listOf("Take the stand home.", "She will take the stand apart.",
            "The shark bit his head off.", "He was just pulling her leg out of the mud.",
            "Could you hear me outside?", "They stood me up against a wall.")) {
            assertEquals(text, EnglishModelInput.prepare(text))
            assertNull(dialogue.lookup(text))
        }
    }

    @Test fun disambiguateInTheModelCopyOnly() {
        assertEquals("model(He was only joking with them.)", caption("He was only pulling their leg."))
        assertEquals("model(She yelled at him yesterday.)", caption("She bit his head off yesterday."))
        assertEquals("model(Could you let her finish speaking?)", caption("Could you hear her out?"))
        assertEquals("model(I won't testify in court.)", caption("I won't take the stand."))
        assertEquals("他们又放了我们鸽子。", caption("They stood us up again."))
        assertEquals("别在这儿闹了！", caption("Don't make a scene!"))
    }

    @Test fun prosecutorReadingRequiresMoreThanCapitalLetters() {
        assertEquals("model(The prosecutors are requesting bail.)", caption("The People are requesting bail."))
        assertEquals("法官大人，model(The prosecution has no witnesses.)", caption("Your Honor, the state has no witnesses."))
        assertEquals("model(The state has no witnesses.)", caption("The state has no witnesses."))
        assertEquals("法官大人，model(the people are angry.)", caption("Your Honor, the people are angry."))
    }

    @Test fun keepOlderSiblingsWhenCorrectingTheSpeaker() {
        assertEquals(BilingualPhrase("It was my older brother, not me.", "不是我，是我哥哥。"),
            KoreanDialogue.lookup("제가 아니라 제 형이 그랬어요."))
        assertEquals("不是我，是我姐姐。", KoreanDialogue.lookup("내가 아니라 우리 언니가 그랬어")?.chinese)
        assertNull(KoreanDialogue.lookup("내가 아니라 우리 언니가 그랬어?"))
        assertNull(KoreanDialogue.lookup("내가 아니라 우리 언니가 그랬어도 몰라"))
    }

    @Test fun koreanQuestionsKeepTheTargetAndTimeEvenWithoutPunctuation() {
        assertEquals(BilingualPhrase("Why are you treating me like this?", "你为什么这样对我？"),
            KoreanDialogue.lookup("저한테 왜 이러세요"))
        assertEquals(BilingualPhrase("Did something happen?", "出什么事了吗？"), KoreanDialogue.lookup("무슨일이있었어요?"))
        assertEquals(BilingualPhrase("Is something wrong?", "出什么事了？"), KoreanDialogue.lookup("무슨 일 있어"))
        assertEquals(BilingualPhrase("What does this mean?", "这是什么意思？"), KoreanDialogue.lookup("이게 무슨 뜻이에요?"))
    }

    @Test fun koreanRequestsNeedTheWholeUtterance() {
        assertEquals(BilingualPhrase("Please play along.", "配合我一下吧。"), KoreanDialogue.lookup("장단 좀 맞춰 주세요"))
        assertEquals(BilingualPhrase("Please hear me out.", "请听我把话说完。"), KoreanDialogue.lookup("제 말 좀 들어주세요"))
        assertEquals(BilingualPhrase("Let's talk for a moment.", "咱们聊聊吧。"), KoreanDialogue.lookup("우리 얘기 좀 하자."))
        for (text in listOf("장단을 맞춰 주세요?", "제가 먼저 갈게요?", "신경 쓰지 마세요?", "그런 말도 안 돼요?",
            "무슨 소리야?", "내 말 좀 들어봐 줄래?", "북 장단 좀 맞춰 줘", "무슨 일 있었으면 말해 줘")) {
            assertNull(KoreanDialogue.lookup(text))
        }
    }
}
