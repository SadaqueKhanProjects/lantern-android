package app.lantern

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptionTranslationTest {
    private val calls = mutableListOf<String>()
    private val pipeline = CaptionTranslation(Dialogue(emptyList()), { text, from, to ->
        calls.add("$from-$to $text")
        when (text) {
            "你有证据吗？" -> "Do you have evidence?"
            "문이 열립니다." -> "The door opens."
            "The door opens." -> "门开了。"
            else -> "model($text)"
        }
    }) { name ->
        mapOf("李" to "lǐ", "王" to "wáng", "明" to "míng", "张" to "zhāng").getValue(name)
    }

    private fun zh(source: String) = pipeline.render(source, null, "zh").also {
        assertEquals(source, it.chinese)
    }.english

    @Test fun idiomsInsideClausesKeepTheirObjectAndSpokenText() {
        val sentence = "She’s over the moon about the scholarship."
        val line = pipeline.render(sentence, null, "en")
        assertEquals(sentence, line.english)
        assertEquals(listOf("en-zh-Hans She's extremely happy about the scholarship."), calls)
        val examples = mapOf(
            "If I were you I'd sleep on it." to "If I were you I'd consider it carefully.",
            "He spilled the beans about the plan." to "He revealed the secret about the plan.",
            "It costs an arm and a leg here." to "It costs a fortune here.",
            "Please give them a hand with the boxes." to "Please help them with the boxes.",
            "We should hit the hay." to "We should go to bed."
        )
        for ((source, expected) in examples) assertEquals(expected, EnglishModelInput.prepare(source))
        for (literal in listOf("We can sleep on it.", "He spilled the beans on the floor.",
            "The ship is over the moon.", "She hit the sack with a stick.")) {
            assertEquals(literal, EnglishModelInput.prepare(literal))
        }
    }

    @Test fun neverNormaliseAnUnmatchedKoreanBridge() {
        val bridge = "We can’t meet before nine."
        val line = pipeline.render("아홉 시 전에 만날 수 없어요.", bridge, "ko")
        assertEquals(bridge, line.english)
        assertEquals(listOf("en-zh-Hans $bridge"), calls)
    }

    @Test fun unpunctuatedQuestionKeepsItsAnswerAndChineseIsUntouched() {
        assertEquals("Do you have evidence? No.", zh("你有证据吗没有"))
        assertEquals(listOf("zh-Hans-en 你有证据吗？"), calls)
        assertEquals("model(吗啡不能乱用。)", zh("吗啡不能乱用。"))
    }

    @Test fun preserveNegativeQuestionsAndRepeatedVerbs() {
        assertTrue(zh("你不来吗？是的我不来").endsWith("No, I'm not coming."))
        zh("你不去了吗？")
        assertEquals("Yes, I am going.", zh("不是，我去。"))
        zh("你不走吗？")
        assertEquals("model(是的，我不走了，明天再去。)", zh("是的，我不走了，明天再去。"))
    }

    @Test fun noAnswerIsInventedForFreshSpeakersOrGaps() {
        zh("你有证据吗？")
        assertEquals("No.", zh("没有。"))
        assertEquals("model(没有。)", zh("没有。"))
        zh("你有证据吗？")
        pipeline.reset()
        assertEquals("model(没有。)", zh("没有。"))
        zh("你有证据吗？")
        pipeline.render("Hello", null, "en")
        assertEquals("model(没有。)", zh("没有。"))
    }

    @Test fun aCompatibleFragmentCanBorrowASubjectButAnInstructionCannot() {
        zh("她去哪儿了？")
        assertEquals("model(她回家了。)", zh("回家了。"))
        zh("你在哪儿？")
        assertEquals("model(我在办公室。)", zh("在办公室。"))
        zh("你在哪儿？")
        assertEquals("model(在家等我。)", zh("在家等我。"))
        zh("我一直希望，")
        assertEquals("model(我一直希望有更多时间。)", zh("有更多时间。"))
        zh("我一直希望。")
        assertEquals("model(有更多时间。)", zh("有更多时间。"))
    }

    @Test fun preserveTitlesAndUseDictionaryReadingsInClearIntroductions() {
        assertEquals("My name is Wang Ming.", zh("我叫王明。"))
        assertEquals("This is Professor Ren.", zh("这位是任教授。"))
        assertEquals("Did Judge Zhang just arrive?", zh("张法官刚才到了吗？"))
        assertEquals("Attorney Li, model(请进。)", zh("李律师，请进。"))
        assertEquals("model(我曾教授英语。)", zh("我曾教授英语。"))
        assertEquals("model(他叫王律师。)", zh("他叫王律师。"))
    }

    @Test fun explainProfessionalRolesAndAdviceOnlyInClearContexts() {
        assertEquals("model(他是首席律师。)", zh("他是主办律师。"))
        assertEquals("model(谁主办这次活动？)", zh("谁主办这次活动？"))
        assertEquals("Try not to take it to heart. model(还有下次。)", zh("想开一点吧，还有下次。"))
        assertEquals("model(他想开店。)", zh("他想开店。"))
    }

    @Test fun aRetryMustNotTradeAwayANumberOrANegative() {
        assertEquals("Don't you like it?", TranslationChecks.choose("你不喜欢吗？", "Don't you like it?", false) {
            "Do you like it?"
        })
        val source = "Don't send 4 tomorrow"
        val first = "别送。"
        assertEquals(first, TranslationChecks.choose(source, first, true) { "明天送4个。" })
        assertEquals(first, TranslationChecks.choose(source, first, true) { "明天别送6个。" })
        assertEquals("明天别送4个。", TranslationChecks.choose(source, first, true) { "明天别送4个。" })
    }

    @Test fun koreanDirectPairsSurviveAMixedCaption() {
        val result = pipeline.render("안녕하세요. 문이 열립니다. 감사합니다.", null, "ko")
        assertEquals(BilingualPhrase("Hello. The door opens. Thank you.", "您好。门开了。谢谢您。"), result)
        assertEquals(listOf("ko-en 문이 열립니다.", "en-zh-Hans The door opens."), calls)
    }

    @Test fun keepTwoUnresolvedKoreanQuestionsSeparateAndRespectSuppliedEnglish() {
        pipeline.render("몇 시예요? 언제 끝나요?", null, "ko")
        assertEquals(2, calls.count { it.startsWith("ko-en ") })
        calls.clear()
        val line = pipeline.render("고맙습니다.", "I appreciate that.", "ko")
        assertEquals("I appreciate that.", line.english)
        assertEquals(listOf("en-zh-Hans I appreciate that."), calls)
    }

    @Test fun neverCarryAnEnglishOfferThroughAKoreanTurn() {
        pipeline.render("Would you like coffee?", null, "en")
        assertEquals("不用了，谢谢。", pipeline.render("I'm good.", null, "en").chinese)
        pipeline.render("Would you like coffee?", null, "en")
        pipeline.render("안녕하세요.", null, "ko")
        assertFalse(pipeline.render("I'm good.", null, "en").chinese == "不用了，谢谢。")
    }

    @Test fun retryLosingDetailsOnlyWhenAnotherBoundaryIsAvailable() {
        val lookups = mutableListOf<String>()
        val checked = CaptionTranslation(Dialogue(emptyList()), { text, _, _ ->
            lookups.add(text)
            when (text) {
                "Bring 2 books." -> "带两本书。"
                "Bring 3 bags." -> "带3个包。"
                else -> "带书。"
            }
        }) { error("Unexpected name") }
        assertEquals("带两本书。带3个包。", checked.render("Bring 2 books. Bring 3 bags.", null, "en").chinese)
        assertEquals(3, lookups.size)
        assertEquals("没有。", TranslationChecks.choose("No.", "没有。", true) { error("Unnecessary retry") })
        assertEquals("明天不去。", TranslationChecks.choose("I'm not going tomorrow.", "我去。", true) { "明天不去。" })
        assertEquals("去。", TranslationChecks.choose("I'm not going.", "去。", true) { "" })
    }

    @Test fun fourEnglishTurnsUseOneModelCallWithoutDroppingTheLastTurn() {
        val source = "All rise. Objection! Sustained. Court is adjourned."
        assertEquals("model($source)", pipeline.render(source, null, "en").chinese)
        assertEquals(listOf("en-zh-Hans $source"), calls)
    }

    @Test fun aMissingTurnFallsBackWithoutTranslatingTheRemainingFragments() {
        val whole = "All rise. Wait here. Call me."
        val model = CaptionTranslation(Dialogue(emptyList()), { text, _, _ ->
            when (text) {
                "Wait here." -> ""
                whole -> "全体起立。在这里等。给我打电话。"
                else -> error("Unexpected model input: $text")
            }
        }) { error("Unexpected name") }
        assertEquals("全体起立。在这里等。给我打电话。", model.render(whole, null, "en").chinese)
    }

    @Test fun successiveKoreanBridgesNeverTreatAnEnglishOfferAsPriorContext() {
        pipeline.render("커피 드실래요?", "Want some coffee?", "ko")
        val next = pipeline.render("저는 괜찮아요.", "I'm good.", "ko")
        assertEquals("model(I'm good.)", next.chinese)
    }

    @Test fun incompleteSplitFallsBackToTheWholePhrase() {
        val model = MandarinDialogue({ it }) { if (it == "不知道啊。") "" else "whole" }
        val line = "你有时间吗？不知道啊。"
        assertEquals("whole", model.gloss(line, model.turns(line), ""))
        assertEquals(1, model.turns("你说对吧？帮我一下。").size)
        assertEquals(1, model.turns("第一。第二。第三。第四。").size)
    }
}
