package app.lantern

import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTempoTest {
    @Test fun onlyVeryShortRepliesCanInheritThePreviousLanguage() {
        for (rate in PlaybackSpeed.rates) {
            val threshold = (90 * SpeechFrames.RATE + rate - 1) / rate
            assertTrue(PlaybackSpeed.shortReply(threshold - 1, rate))
            assertTrue(!PlaybackSpeed.shortReply(threshold, rate))
        }
        assertEquals(1f, PlaybackSpeed.whisperFactor(100), 0f)
        assertEquals(1f, PlaybackSpeed.whisperFactor(125), 0f)
        assertEquals(1.5f, PlaybackSpeed.whisperFactor(150), 0f)
        assertEquals(1f, PlaybackSpeed.whisperFactor(175), 0f)
        assertEquals(2f, PlaybackSpeed.whisperFactor(200), 0f)
    }

    @Test fun unsupportedRatesFallBackToRegularPlayback() {
        for (rate in listOf(-1, 0, 99, 201, Int.MAX_VALUE)) assertEquals(100, PlaybackSpeed.validated(rate))
        for (rate in PlaybackSpeed.rates) assertEquals(rate, PlaybackSpeed.validated(rate))
        assertEquals("1×", PlaybackSpeed.label(100))
        assertEquals("1.5×", PlaybackSpeed.label(150))
    }

    @Test fun longPhrasesStayBoundedAndKeepTheLastSyllable() {
        val full = FloatArray(SpeechFrames.MAX_SAMPLES)
        assertSame(full, SpeechTempo.expand(full, 2f))
        val long = full.copyOf(48_000)
        long[long.lastIndex] = 0.9f
        val output = SpeechTempo.expand(long, 2f)
        assertEquals(full.size, output.size)
        assertEquals(long.last(), output.last(), 0f)
    }

    @Test fun ordinaryPlaybackAndUnusableFactorsLeaveSamplesAlone() {
        val samples = FloatArray(4096) { it / 4096f }
        for (factor in listOf(1f, 0.5f, 2.5f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertSame(samples, SpeechTempo.expand(samples, factor))
        }
        val short = FloatArray(200)
        assertSame(short, SpeechTempo.expand(short, 1.5f))
    }

    @Test fun silenceStaysSilentWithoutPreviousPhraseState() {
        SpeechTempo.expand(FloatArray(2880) { 0.75f }, 1.5f)
        assertArrayEquals(FloatArray(5760), SpeechTempo.expand(FloatArray(2880), 2f), 0f)
    }

    @Test fun expansionRetainsEdgesAndDoesNotModifySource() {
        val samples = FloatArray(2567) { if (it % 13 == 0) 0.5f else -0.5f }
        val original = samples.copyOf()
        for (factor in listOf(1.1f, 1.25f, 1.5f, 1.75f, 2f)) {
            val expanded = SpeechTempo.expand(samples, factor)
            assertEquals((samples.size * factor).roundToInt(), expanded.size)
            assertTrue(expanded.all { it in -0.5f..0.5f })
            assertTrue(samples.take(100) == expanded.take(100))
            assertTrue(samples.takeLast(100) == expanded.takeLast(100))
        }
        assertArrayEquals(original, samples, 0f)
    }

    @Test fun extendingVoicedAudioPreservesPitch() {
        val tone = FloatArray(16_000) { sin(2 * PI * 200 * it / 16_000).toFloat() }
        for (factor in listOf(1.25f, 1.5f, 2f)) {
            val output = SpeechTempo.expand(tone, factor)
            val periods = (1 until output.size).count { output[it - 1] <= 0f && output[it] > 0f }
            assertEquals(200f, periods * 16_000f / output.size, 2f)
        }
    }
}
