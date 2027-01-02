package app.lantern

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechFramesTest {
    private val size = SpeechFrames.FRAME
    private fun audio(n: Int, sample: Float = 0.6f) = FloatArray(n * size) { sample }
    private val calls = mutableListOf<Pair<FloatArray, Boolean>>()
    private val frames = SpeechFrames { if (it.first() > 0f) 1f else 0f }
    private val emit: (FloatArray, Boolean, SpeechPace) -> Unit = { pcm, adjacent, _ ->
        calls.add(pcm to adjacent)
    }

    @Test fun decoderCanStartDuringTheFirstPhraseButNotForSilenceOrClicks() {
        frames.accept(audio(100, 0f) + audio(4), emit)
        assertFalse(frames.hasSpeech())
        frames.accept(audio(12, 0f), emit)
        assertFalse(frames.hasSpeech())
        frames.accept(audio(5), emit)
        assertTrue(frames.hasSpeech())
        assertTrue(calls.isEmpty())
        frames.reset()
        assertFalse(frames.hasSpeech())
    }

    @Test fun nonSpeechAndBriefClicksProduceNoLines() {
        frames.accept(audio(200, 0f) + audio(4) + audio(40, 0f), emit)
        frames.finish(emit)
        assertTrue(calls.isEmpty())
    }

    @Test fun gainIsBoundedAndNeverAppliedTwiceToDecoderAudio() {
        for ((sample, expected) in listOf(0.001f to 0.001f, 0.01f to 0.12f, 0.1f to 0.35f, 0.8f to 0.8f)) {
            val detector = SpeechFrames { input ->
                assertEquals(expected, input.first(), 0.00001f)
                1f
            }
            detector.accept(audio(5, sample), emit)
            detector.finish(emit)
            assertEquals(expected, calls.last().first.first(), 0.00001f)
        }
        assertEquals(4, calls.size)
    }

    @Test fun interruptedAudioCannotLeakIntoNextPhrase() {
        frames.accept(FloatArray(size * 10 + 50) { 0.9f }, emit)
        frames.reset()
        frames.accept(audio(8), emit)
        frames.finish(emit)
        frames.finish(emit)
        assertEquals(1, calls.size)
        assertTrue(calls.single().first.all { it == 0.6f })
    }

    @Test fun stopCanCompleteOnlyPartOfAFrame() {
        val input = FloatArray(4 * size + 128) { 0.7f }
        for (i in input.indices step 71) {
            frames.accept(input.copyOfRange(i, minOf(i + 71, input.size)), emit)
        }
        frames.finish(emit)
        val decoded = calls.single().first
        assertEquals(size * 5, decoded.size)
        assertEquals(input.size, decoded.count { it == 0.7f })
        assertEquals(size - 128, decoded.count { it == 0f })
    }

    @Test fun leadInIsBoundedAndSilenceExpiresLanguageHints() {
        frames.accept(audio(8) + audio(120, 0f) + audio(8) + audio(10, 0f), emit)
        assertEquals(2, calls.size)
        assertTrue(calls.first().second)
        val afterPause = calls.last()
        assertFalse(afterPause.second)
        assertEquals(6 * size, afterPause.first.indexOfFirst { it != 0f })
    }

    @Test fun shortHesitationWaitsButADeepPauseAfterThreeSecondsSplits() {
        frames.accept(audio(15) + audio(6, 0f) + audio(78), emit)
        assertTrue(calls.isEmpty())
        frames.accept(audio(3, 0f), emit)
        assertEquals(101 * size, calls.single().first.size)
    }

    @Test fun backgroundSoundDoesNotTriggerEarlyCut() {
        frames.accept(audio(100) + audio(3, -0.6f), emit)
        assertTrue(calls.isEmpty())
        frames.accept(audio(4, -0.6f), emit)
        assertEquals(104 * size, calls.single().first.size)
    }

    @Test fun uninterruptedSpeechCutsAtTheSoftestPairAndPreservesTheRest() {
        frames.accept(audio(110) + audio(2, 0.1f) + audio(24), emit)
        assertEquals(111 * size, calls.single().first.size)
        frames.finish(emit)
        assertEquals(136 * size, calls.sumOf { it.first.size })
    }

    @Test fun languageFollowsTextAndRejectsNonSpeechLabels() {
        assertEquals("en", speechLanguage("The day after tomorrow"))
        assertEquals("ko", speechLanguage("내일 커피 어때요?"))
        assertEquals("zh", speechLanguage("明天去上海"))
        assertNull(speechLanguage("[MUSIC]"))
        assertNull(speechLanguage("(gunfire)"))
        assertNull(speechLanguage("..."))
    }

    @Test fun englishUsesBilingualSpeechButCanFallBackToWhisper() {
        val repeated = "At the station. At the station. At the station."
        assertEquals("At the station.", chooseTranscript("en", repeated) { "At the station." })
        assertEquals("Wait!", chooseTranscript("en", "Wait!") { "" })
        assertEquals("Wait!", chooseTranscript("en", "Wait!") { "喂" })
    }

    @Test fun mandarinKeepsMixedNamesAndKoreanDoesNotRunTheBilingualDecoder() {
        assertEquals("请问 Max", chooseTranscript("zh", "请问") { "请问 Max" })
        assertEquals("请问", chooseTranscript("zh", "请问") { " " })
        assertEquals("안녕하세요", chooseTranscript("ko", "안녕하세요") { error("wrong decoder") })
    }
}
