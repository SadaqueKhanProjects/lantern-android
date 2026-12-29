package app.lantern

import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Exercise the actual panel and buttons with invented dialogue and inert audio callbacks.
 * Run in the isolated debug app on an unlocked Android device or emulator.
 */
class CaptionScreenTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private val lines = listOf(
        Caption("ko", "等一下", "Wait a moment.", listOf(Word("等一下", "děng yíxià", "wait"))),
        Caption("zh", "好", "Okay.", listOf(Word("好", "hǎo", "okay"))),
        Caption("en", "快迟到了", "Almost late.", listOf(
            Word("快", "kuài", "about to"), Word("迟到", "chídào", "be late"), Word("了", "le", "change")
        ))
    )

    @Composable
    private fun TestPane(size: Pair<Int, Int>, content: @Composable () -> Unit) {
        // Fit the entire test pane inside the real display even on a narrow emulator.
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val (w, h) = size
            val scale = minOf(maxWidth / w.dp, maxHeight / h.dp)
            val density = Density(LocalDensity.current.density * scale, 1f)
            CompositionLocalProvider(LocalDensity provides density) {
                Box(Modifier.size(w.dp, h.dp)) { content() }
            }
        }
    }

    @Test fun tapWordAndReviewWithoutStartingAudio() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val size = mutableStateOf(360 to 320)
            scenario.onActivity { host ->
                host.setContent {
                    var ui by remember { mutableStateOf(UiState(active = true, lines = lines)) }
                    TestPane(size.value) {
                        LanternScreen(
                            state = ui, onStart = { _, _ -> }, onStop = { ui = UiState() },
                            onFloat = { ui = ui.copy(floating = !ui.floating) }, onContinue = {}
                        )
                    }
                }
            }
            node("Almost late.")
            click("快")
            node("about to")
            click("Previous caption")
            node("Okay.")
            click("Back to live")
            node("Almost late.")
            scenario.onActivity { size.value = 752 to 360 }
            node("Dictionary")
            click("Float captions")
            node("Close floating captions")
            scenario.onActivity { size.value = 600 to 175 }
            click("Stop listening")
            node("Start listening")
        }
    }

    @Test fun playerSpeedSurvivesResizeAndAppliesOnlyToOneDeviceAudioSession() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val starts = mutableListOf<Pair<Boolean, Int>>()
            val size = mutableStateOf(360 to 420)
            scenario.onActivity { host ->
                host.setContent {
                    var ui by remember { mutableStateOf(UiState()) }
                    TestPane(size.value) {
                        LanternScreen(
                            state = ui,
                            onStart = { mic, speed ->
                                starts.add(mic to speed)
                                ui = UiState(active = true, mic = mic)
                            },
                            onStop = { ui = UiState() }, onFloat = {}, onContinue = {}
                        )
                    }
                }
            }
            val standard = "Player speed ${PlaybackSpeed.label(100)}"
            val faster = PlaybackSpeed.rates.first { it > 100 }
            val label = PlaybackSpeed.label(faster)
            val tallHeading = "What are you listening to?"
            node(tallHeading)
            click(standard)
            click(label)
            node("Player speed $label")
            scenario.onActivity { size.value = 680 to 175 }
            // Both layouts have Start and speed controls. Wait for the tall pane to be replaced.
            node("Player speed $label", absent = tallHeading)
            click("Start listening")
            click("Stop listening")
            node(standard)
            scenario.onActivity { size.value = 360 to 420 }
            node(tallHeading)
            click(standard)
            click(label)
            node("Player speed $label")
            click("Microphone")
            node("Uses the microphone")
            click("Start listening")
            node("Stop listening")
            scenario.onActivity { assertEquals(listOf(false to faster, true to 100), starts) }
        }
    }

    private fun click(label: String) {
        var target = node(label)
        while (!target.isClickable) target = checkNotNull(target.parent) { "No button for $label" }
        assertTrue(target.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun node(label: String, absent: String? = null): AccessibilityNodeInfo {
        val pkg = runner.targetContext.packageName
        val until = SystemClock.uptimeMillis() + 5000
        while (SystemClock.uptimeMillis() < until) {
            runner.waitForIdleSync()
            val root = runner.uiAutomation.rootInActiveWindow
            if (root?.packageName?.toString() == pkg && (absent == null || find(root, absent) == null)) {
                find(root, label)?.let { return it }
            }
            SystemClock.sleep(50)
        }
        error("Missing Lantern control or text: $label")
    }

    private fun find(node: AccessibilityNodeInfo, label: String): AccessibilityNodeInfo? {
        if (node.contentDescription?.toString() == label ||
            node.text?.toString()?.contains(label) == true) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            find(child, label)?.let { return it }
        }
        return null
    }
}
