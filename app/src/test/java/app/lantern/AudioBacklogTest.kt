package app.lantern

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioBacklogTest {
    private val queue = AudioBacklog()
    private fun send(n: Int) = queue.offer(floatArrayOf(n.toFloat()))

    @Test fun signedPcmPreservesPolarityAndFullScale() {
        assertEquals(-1f, Short.MIN_VALUE.pcmFloat(), 0f)
        assertEquals(0f, 0.toShort().pcmFloat(), 0f)
        assertEquals(32767f / 32768f, Short.MAX_VALUE.pcmFloat(), 0f)
    }

    @Test fun normalPlaybackDeliversEveryBlockInOrder() {
        repeat(60) { assertFalse(send(it)) }
        repeat(60) {
            val frame = checkNotNull(queue.poll())
            assertEquals(it.toLong(), frame.index)
            assertTrue(queue.isCurrent(frame.index))
            assertEquals(it.toFloat(), frame.samples.single(), 0f)
        }
    }

    @Test fun fallingBehindInvalidatesRunningAndPostedResultsAndRetainsRecentSpeech() {
        send(0)
        val posted = checkNotNull(queue.poll())
        send(1)
        val running = checkNotNull(queue.poll())
        repeat(60) { assertFalse(send(it + 2)) }
        assertTrue(queue.isCurrent(running.index))
        assertTrue(send(62))
        assertFalse(queue.isCurrent(posted.index))
        assertFalse(queue.isCurrent(running.index))
        // The decoder sees one gap, then contiguous frames ending with the triggering block.
        for (i in 53..62) {
            val frame = checkNotNull(queue.poll())
            assertEquals(i.toLong(), frame.index)
            assertEquals(i.toFloat(), frame.samples.single(), 0f)
            assertTrue(queue.isCurrent(frame.index))
        }
    }

    @Test fun silenceDiscardsQueuedAudioAndInvalidatesWorkAlreadyInFlight() {
        send(0)
        val inFlight = checkNotNull(queue.poll())
        send(1)
        queue.breakStream()
        assertFalse(queue.isCurrent(inFlight.index))
        send(2)
        val resumed = checkNotNull(queue.poll())
        assertTrue(resumed.index > inFlight.index + 1)
        assertTrue(queue.isCurrent(resumed.index))
        assertEquals(2f, resumed.samples.single(), 0f)
    }

    @Test fun repeatedOverloadAdvancesTheCutoffAgain() {
        repeat(112) { send(it) }
        assertFalse(queue.isCurrent(100))
        assertEquals(102L, queue.poll()?.index)
    }
}
