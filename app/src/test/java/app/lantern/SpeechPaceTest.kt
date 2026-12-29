package app.lantern

import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechPaceTest {
    private val frame = SpeechFrames.FRAME
    private fun pulses(hz: Int, frames: Int = 62, level: Float = 0.5f) =
        FloatArray(frame * frames) { i ->
            val time = i.toDouble() / SpeechFrames.RATE
            val pulse = sin(PI * hz * time)
            (level * sin(2 * PI * 176 * time) * pulse * pulse * pulse * pulse).toFloat()
        }

    @Test fun cadenceFollowsTheEnvelopeAcrossVolumesAndQuietMargins() {
        for ((hz, expected) in listOf(4 to SpeechPace.SLOW, 5 to SpeechPace.NORMAL,
            8 to SpeechPace.FAST, 10 to SpeechPace.RAPID)) {
            for (level in listOf(0.015f, 0.75f)) {
                val signal = FloatArray(3200) + pulses(hz, level = level) + FloatArray(4000)
                val original = signal.copyOf()
                assertEquals(expected, SpeechPace.detect(signal, signal.size))
                assertArrayEquals(original, signal, 0f)
            }
        }
    }

    @Test fun uncertainAudioAndUnusedBufferSpaceCannotTriggerExpansion() {
        val fast = pulses(10)
        for (signal in listOf(FloatArray(0), FloatArray(16000), FloatArray(16000) { 0.5f },
            pulses(10, frames = 9), pulses(1), pulses(20))) {
            assertEquals(SpeechPace.NORMAL, SpeechPace.detect(signal + fast, signal.size))
        }
        assertEquals(1f, SpeechPace.SLOW.whisperFactor, 0f)
        assertEquals(1f, SpeechPace.NORMAL.whisperFactor, 0f)
    }

    @Test fun rapidSpeechNeedsLessSilenceAndLessLanguageCarryover() {
        val frames = SpeechFrames { if (it.any { sample -> sample != 0f }) 1f else 0f }
        val heard = mutableListOf<SpeechPace>()
        fun feed(pcm: FloatArray) = frames.accept(pcm) { _, _, pace -> heard.add(pace) }
        feed(pulses(10) + FloatArray(5 * frame))
        assertTrue(heard.isEmpty())
        feed(FloatArray(frame))
        assertEquals(listOf(SpeechPace.RAPID), heard)
        feed(pulses(5) + FloatArray(6 * frame))
        assertEquals(1, heard.size)
        feed(FloatArray(frame))
        assertEquals(listOf(SpeechPace.RAPID, SpeechPace.NORMAL), heard)
        assertTrue(SpeechPace.NORMAL.shortReply(10_000))
        assertFalse(SpeechPace.FAST.shortReply(10_000))
        assertFalse(SpeechPace.NORMAL.shortReply(12_800))
        assertFalse(SpeechPace.RAPID.shortReply(7200))
        assertTrue(SpeechPace.RAPID.shortReply(7199))
    }

    @Test fun earlierCutPreservesTheNormalDecoderPaddingAtTheShortPhraseBoundary() {
        for (voiced in 33..38) {
            val frames = SpeechFrames { if (it.any { sample -> sample != 0f }) 1f else 0f }
            val heard = mutableListOf<Int>()
            val wait = SpeechPace.RAPID.pauseFrames(voiced)
            frames.accept(pulses(10, voiced) + FloatArray(frame * wait)) { phrase, _, pace ->
                assertEquals(SpeechPace.RAPID, pace)
                heard.add(phrase.size / frame)
            }
            val normalEnd = voiced + SpeechPace.NORMAL.pauseFrames(voiced) - 3
            assertEquals(listOf(normalEnd), heard)
        }
    }

    @Test fun slowHesitationStaysTogetherAndResetDiscardsAPendingPause() {
        val frames = SpeechFrames { if (it.any { sample -> sample != 0f }) 1f else 0f }
        val heard = mutableListOf<SpeechPace>()
        fun feed(pcm: FloatArray) = frames.accept(pcm) { phrase, _, pace ->
            assertTrue(phrase.size <= SpeechFrames.MAX_SAMPLES)
            heard.add(pace)
        }
        feed(pulses(4, 32) + FloatArray(frame * 11))
        assertTrue(heard.isEmpty())
        feed(pulses(4, 32) + FloatArray(frame * 14))
        assertEquals(listOf(SpeechPace.SLOW), heard)
        feed(pulses(4, 32) + FloatArray(frame * 6))
        frames.reset()
        feed(pulses(10) + FloatArray(frame * 6))
        assertEquals(listOf(SpeechPace.SLOW, SpeechPace.RAPID), heard)
    }
}
