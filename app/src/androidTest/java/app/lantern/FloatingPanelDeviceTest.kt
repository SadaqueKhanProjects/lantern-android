package app.lantern

import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inspector.WindowInspector
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Exercise real overlay views with synthetic captions. No service, microphone or capture grant. */
class FloatingPanelDeviceTest {
    private val runner = InstrumentationRegistry.getInstrumentation()

    private fun View.descendants(): Sequence<View> = sequence {
        yield(this@descendants)
        if (this@descendants is ViewGroup) {
            for (i in 0 until childCount) yieldAll(getChildAt(i).descendants())
        }
    }

    private fun find(label: String) = WindowInspector.getGlobalWindowViews().asSequence()
        .flatMap { it.descendants() }.filterIsInstance<TextView>()
        .firstOrNull { it.isShown && (it.text.toString() == label || it.contentDescription == label) }

    @Test fun checkInsRestoreMinimisedAndLockedControls() {
        val app = runner.targetContext
        assumeTrue(Settings.canDrawOverlays(app))
        lateinit var panel: FloatingPanel
        var state = UiState(active = true, floating = true)
        runner.runOnMainSync {
            panel = FloatingPanel(app, {}, { state = UiState() }, { state = state.copy(checkIn = null) })
        }
        try {
            runner.runOnMainSync { panel.show(state) }
            runner.waitForIdleSync()
            runner.runOnMainSync {
                assertTrue(checkNotNull(find("Minimise captions")).performClick())
                assertTrue(find("Expand captions") != null)
                state = state.copy(checkIn = CheckInPrompt.SILENCE)
                panel.show(state)
                assertTrue(find("No audio for 5 minutes") != null)
                val keep = checkNotNull(find("Keep listening"))
                state = state.append(Caption("zh", "好", "Okay.", emptyList()))
                panel.show(state)
                assertSame(keep, find("Keep listening"))
                assertTrue(keep.performClick())
                panel.show(state)
                assertTrue(find("Okay.") != null)
                assertTrue(checkNotNull(find("Panel options")).performClick())
                assertTrue(checkNotNull(find("Lock")).performClick())
            }
            runner.waitForIdleSync()
            runner.runOnMainSync {
                assertTrue(find("Unlock captions") != null)
                state = state.copy(checkIn = CheckInPrompt.HOURLY)
                panel.show(state)
                assertTrue(find("Still watching?") != null)
                assertTrue(find("Unlock captions") == null)
                val stop = checkNotNull(find("Stop listening"))
                val params = stop.rootView.layoutParams as WindowManager.LayoutParams
                assertEquals(0, params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
                assertTrue(stop.performClick())
                panel.show(state)
                assertFalse(stop.isAttachedToWindow)
            }
        } finally {
            runner.runOnMainSync { panel.close() }
        }
    }

    @Test fun holdDefinitionThroughTwoArrivalsThenReleaseAndStop() {
        val app = runner.targetContext
        assumeTrue(Settings.canDrawOverlays(app))
        val line = Caption("zh", "明天见", "See you tomorrow.", listOf(Word("明天见", "míng tiān jiàn", "farewell")))
        val next = Caption("zh", "好", "Okay.", listOf(Word("好", "hǎo", "okay")))
        lateinit var panel: FloatingPanel
        var stopped = false
        var state = UiState(active = true, floating = true).append(line)
        runner.runOnMainSync { panel = FloatingPanel(app, {}, { stopped = true }, {}) }
        try {
            runner.runOnMainSync { panel.show(state) }
            runner.waitForIdleSync()
            runner.runOnMainSync {
                val stop = checkNotNull(find("Stop listening"))
                val term = checkNotNull(find("明天见"))
                assertTrue((term.parent as View).performClick())
                repeat(2) {
                    state = state.append(next.copy())
                    panel.show(state)
                    assertSame(term, find("明天见"))
                    assertSame(stop, find("Stop listening"))
                    assertTrue(find("Back to live") != null)
                }
                state = state.append(next.copy())
                panel.show(state)
                assertFalse(term.isAttachedToWindow)
                assertTrue(find("好") != null)
                assertTrue(find("Back to live") == null)
                assertSame(stop, find("Stop listening"))
                assertTrue(stop.performClick())
                assertTrue(stopped)
            }
        } finally {
            runner.runOnMainSync { panel.close() }
        }
    }
}
