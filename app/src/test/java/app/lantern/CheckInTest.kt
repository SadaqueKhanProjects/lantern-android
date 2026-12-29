package app.lantern

import org.junit.Assert.assertEquals
import org.junit.Test

class CheckInTest {
    @Test fun inactiveViewerIsStoppedEvenAfterALateTimer() {
        val timer = CheckIn(0)
        timer.keepListening(200)
        assertEquals(CheckIn.State.LISTEN, timer.state(CheckIn.HOUR - 1))
        assertEquals(CheckIn.State.ASK, timer.state(CheckIn.HOUR))
        assertEquals(CheckIn.State.ASK, timer.state(CheckIn.HOUR + CheckIn.GRACE - 1))
        timer.keepListening(CheckIn.HOUR + CheckIn.GRACE)
        assertEquals(CheckIn.State.STOP, timer.state(CheckIn.HOUR + CheckIn.GRACE))
        assertEquals(CheckIn.State.STOP, timer.state(5 * CheckIn.HOUR))
    }

    @Test fun explicitResponseStartsOneNewHour() {
        val timer = CheckIn(0)
        val now = CheckIn.HOUR + 10
        timer.keepListening(now)
        assertEquals(CheckIn.State.LISTEN, timer.state(now + CheckIn.HOUR - 1))
        assertEquals(CheckIn.State.ASK, timer.state(now + CheckIn.HOUR))
    }
}
