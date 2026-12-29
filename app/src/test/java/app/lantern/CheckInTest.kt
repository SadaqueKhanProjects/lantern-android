package app.lantern

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckInTest {
    private val hour = CheckIn.HOUR
    private val silence = CheckIn.SILENCE
    private val minute = CheckIn.GRACE

    private fun playing(timer: CheckIn, start: Long, duration: Long) {
        for (elapsed in 0L until duration step minute) timer.sound(start + elapsed)
    }

    @Test fun aSilentOrStalledSourceGetsOneMinuteToRespond() {
        val timer = CheckIn(0)
        assertEquals(CheckIn.Next(null, silence), timer.next(0))
        assertEquals(CheckIn.Next(null, 1), timer.next(silence - 1))
        assertEquals(CheckIn.Next(CheckInPrompt.SILENCE, minute), timer.next(silence))
        timer.sound(silence + 1)
        assertEquals(CheckIn.Next(CheckInPrompt.SILENCE, 1), timer.next(silence + minute - 1))
        timer.keepListening(silence + minute)
        assertTrue(timer.next(silence + minute).expired)
        assertTrue(timer.next(5 * hour).expired)
    }

    @Test fun playbackResumingBeforeTheDeadlineDefersOnlyTheSilenceCheck() {
        val timer = CheckIn(0)
        timer.sound(silence - 1)
        assertEquals(CheckIn.Next(null, silence - 1), timer.next(silence))
        playing(timer, silence, hour - silence)
        assertEquals(CheckIn.Next(null, 1), timer.next(hour - 1))
        assertEquals(CheckIn.Next(CheckInPrompt.HOURLY, minute), timer.next(hour))
    }

    @Test fun continuedSilenceAfterAnExplicitResponseHasAFreshDeadline() {
        val timer = CheckIn(0)
        timer.keepListening(200)
        assertEquals(CheckInPrompt.SILENCE, timer.next(silence).prompt)
        val now = silence + minute - 1
        timer.keepListening(now)
        assertEquals(CheckIn.Next(null, silence), timer.next(now))
        assertEquals(CheckInPrompt.SILENCE, timer.next(now + silence).prompt)
    }

    @Test fun neitherAutoplayNorALateTimerCanBypassACheck() {
        val timer = CheckIn(0)
        timer.sound(silence)
        timer.sound(silence + minute)
        assertTrue(timer.next(silence + minute).expired)
        val movie = CheckIn(0)
        playing(movie, 0, hour)
        movie.sound(hour + 10)
        assertEquals(CheckIn.Next(CheckInPrompt.HOURLY, minute - 10), movie.next(hour + 10))
        movie.keepListening(hour + minute)
        assertTrue(movie.next(hour + minute).expired)
    }

    @Test fun aLongMovieNeedsAnExplicitResponseEveryHour() {
        var start = 86_400_000L
        val timer = CheckIn(start)
        repeat(12) {
            playing(timer, start, hour)
            val due = start + hour
            assertNull(timer.next(due - 1).prompt)
            assertEquals(CheckInPrompt.HOURLY, timer.next(due).prompt)
            assertFalse(timer.next(due + minute - 1).expired)
            start = due + 10_000
            timer.keepListening(start)
            assertNull(timer.next(start).prompt)
        }
        playing(timer, start, hour)
        assertTrue(timer.next(start + hour + minute).expired)
    }
}
