package app.lantern

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KoreanDialogueTest {
    @Test fun preserveBoundariesWithoutSplittingDecimalsOrLongLists() {
        assertEquals(listOf("안녕하세요.", "지금 어디세요?", "집이에요!"),
            KoreanDialogue.turns("안녕하세요. 지금 어디세요?집이에요!"))
        assertEquals(listOf("지금 2.5도예요。", "밖이 추워요？"),
            KoreanDialogue.turns("지금 2.5도예요。 밖이 추워요？"))
        for (text in listOf("비가 와요, 우산 있어요?", "아. 네. 그래요. 감사합니다.", "그럼... 갈게요.")) {
            assertEquals(listOf(text), KoreanDialogue.turns(text))
        }
    }

    @Test fun socialPhrasesRequireTheEntireTurn() {
        assertEquals(BilingualPhrase("Thanks for the food!", "谢谢，我开动了。"),
            KoreanDialogue.lookup("잘 먹겠습니다!"))
        assertEquals(BilingualPhrase("Thanks for the meal.", "谢谢招待。"),
            KoreanDialogue.lookup("잘먹었습니다."))
        assertEquals("您慢走。", KoreanDialogue.lookup("안녕히 가세요.")?.chinese)
        assertEquals("再见。", KoreanDialogue.lookup("안녕히 계세요.")?.chinese)
        assertEquals("我先走了。", KoreanDialogue.lookup("저 먼저 갈게요.")?.chinese)
        for (source in listOf("잘 먹었습니다. 갑시다.", "제가 더 잘 먹겠습니다.", "배고파요?", "안녕히 가세요?")) {
            assertNull(KoreanDialogue.lookup(source))
        }
    }

    @Test fun preserveRoleAndDistinguishAskingSomeoneFromAddressingThem() {
        assertEquals(BilingualPhrase("Hello, Attorney Kim.", "金律师，您好。"),
            KoreanDialogue.lookup("김 변호사님, 안녕하세요?"))
        assertEquals(BilingualPhrase("I'll ask Attorney Kim.", "我去问问金律师。"),
            KoreanDialogue.lookup("김 변호사님께 여쭤볼게요."))
        assertEquals(BilingualPhrase("Thank you, Judge Choi.", "崔法官，谢谢您。"),
            KoreanDialogue.lookup("최 판사님，감사합니다."))
        for (source in listOf("김 선생님, 안녕하세요.", "김 변호사님께 여쭤볼까요?", "윤 교수님이 질문이 있습니다.")) {
            assertNull(KoreanDialogue.lookup(source))
        }
    }

    @Test fun aMealAndExplicitPayerResolveAnOtherwiseAmbiguousOffer() {
        val offer = "다음엔 제가 살게요."
        assertEquals(BilingualPhrase("It's on me next time.", "下次我请客。"),
            KoreanDialogue.lookup(offer, "잘 먹었어요!"))
        assertEquals("今天我请客。", KoreanDialogue.lookup("오늘은 내가 살게.", "잘 먹었어")?.chinese)
        assertNull(KoreanDialogue.lookup(offer))
        assertNull(KoreanDialogue.lookup(offer, "어디서 살 거예요?"))
        assertNull(KoreanDialogue.lookup("살게요.", "잘 먹었어요!"))
        assertNull(KoreanDialogue.lookup("제가 살게요?", "잘 먹었습니다."))
    }

    @Test fun locationNeedsAPrecedingQuestionAboutTheListener() {
        assertEquals("您现在在哪儿？", KoreanDialogue.lookup("지금 어디 계세요?")?.chinese)
        assertEquals(BilingualPhrase("I'm at home.", "我在家。"), KoreanDialogue.lookup("집이에요.", "어디세요?"))
        assertEquals("我在公司。", KoreanDialogue.lookup("회사예요", "지금 어디에 계세요.")?.chinese)
        for (previous in listOf("", "어디 가세요?", "김 교수님은 어디 계세요?", "네. 어디세요?")) {
            assertNull(KoreanDialogue.lookup("집이에요.", previous))
        }
    }

    @Test fun agreementWithANegativeQuestionKeepsTheNegative() {
        assertEquals(BilingualPhrase("That's right.", "对，不去。"), KoreanDialogue.lookup("네.", "안 가요?"))
        assertEquals(BilingualPhrase("Actually, I'm going.", "不，我去。"),
            KoreanDialogue.lookup("아니요, 가요.", "가지 않으세요？"))
        for (previous in listOf("안 가요.", "왜 안 가요?", "가요?", "안 가요? 가요?")) {
            assertNull(KoreanDialogue.lookup("네.", previous))
        }
        for (source in listOf("네?", "아니요？", "네, 내일 가요.", "네 명이에요.")) {
            assertNull(KoreanDialogue.lookup(source, "안 가요?"))
        }
    }

    @Test fun shortAnswersAndModelPunctuationRequireClearQuestionForms() {
        assertEquals("没有。", KoreanDialogue.lookup("없어요.", "증거가 있어요?")?.chinese)
        assertEquals("有。", KoreanDialogue.lookup("네.", "시간 있으세요?")?.chinese)
        assertEquals("我没事。", KoreanDialogue.lookup("괜찮아요.", "괜찮으세요?")?.chinese)
        assertNull(KoreanDialogue.lookup("괜찮아요.", "커피 드실래요?"))
        assertNull(KoreanDialogue.lookup("없어요.", "증거가 없어요?"))
        assertEquals("커피 드시겠어요?", KoreanDialogue.forTranslation("커피 드시겠어요."))
        assertEquals("같이 갈까요?", KoreanDialogue.forTranslation("같이 갈까요"))
        assertEquals("내일 만나요.", KoreanDialogue.forTranslation("내일 만나요."))
    }
}
