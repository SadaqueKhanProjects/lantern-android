package app.lantern

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioActivityTest {
    private val check = CheckIn(0)
    private val audio = AudioActivity(0, check)
    private val silence = ShortArray(1280)

    @Test fun blockedPlaybackNeverStartsInference() {
        repeat(4500) { assertFalse(audio.accept(it * 80L, silence)) }
        assertTrue(audio.quiet)
        assertTrue(check.next(360_000).expired)
    }

    @Test fun aStalledDriverCountsAsQuietEvenWithoutAnySamples() {
        assertTrue(audio.accept(500, shortArrayOf(-25)))
        assertFalse(audio.accept(10_499, null))
        assertFalse(audio.quiet)
        assertFalse(audio.accept(10_500, null))
        assertTrue(audio.quiet)
        assertFalse(audio.releaseModels(60_499))
        assertTrue(audio.releaseModels(60_500))
        assertEquals(CheckInPrompt.SILENCE, check.next(300_500).prompt)
    }

    @Test fun preserveTheEndOfSpeechAndTheFirstBlockAfterAPause() {
        assertTrue(audio.accept(0, shortArrayOf(25)))
        assertTrue(audio.accept(9_999, silence))
        assertFalse(audio.accept(10_000, shortArrayOf(24, -24)))
        assertTrue(audio.quiet)
        assertTrue(audio.releaseModels(60_000))
        assertTrue(audio.accept(90_000, shortArrayOf(Short.MIN_VALUE)))
        assertFalse(audio.releaseModels(90_000))
        assertFalse(audio.quiet)
        assertEquals(CheckIn.Next(null, 90_000), check.next(300_000))
    }

    @Test fun nonSpeechAudioDoesNotRequireASuccessfulCaption() {
        val sound = shortArrayOf(0, 150, -150)
        repeat(45_000) {
            val now = it * 80L
            assertTrue(audio.accept(now, sound))
            assertFalse(audio.releaseModels(now))
        }
        assertEquals(CheckInPrompt.HOURLY, check.next(CheckIn.HOUR).prompt)
    }
}
