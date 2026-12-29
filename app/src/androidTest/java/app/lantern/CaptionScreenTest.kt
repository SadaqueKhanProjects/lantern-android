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
                            state = ui, onStart = {}, onStop = { ui = UiState() },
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

    @Test fun startUsesDeviceAudioByDefaultAndMicrophoneOnlyWhenSelected() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val starts = mutableListOf<Boolean>()
            val size = mutableStateOf(360 to 420)
            scenario.onActivity { host ->
                host.setContent {
                    var ui by remember { mutableStateOf(UiState()) }
                    TestPane(size.value) {
                        LanternScreen(
                            state = ui,
                            onStart = { mic ->
                                starts.add(mic)
                                ui = UiState(active = true, mic = mic)
                            },
                            onStop = { ui = UiState() }, onFloat = {}, onContinue = {}
                        )
                    }
                }
            }
            val tallHeading = "What are you listening to?"
            node(tallHeading, absent = "Player speed")
            scenario.onActivity { size.value = 680 to 175 }
            // Both layouts have Start. Wait for the tall pane to be replaced.
            node("Start listening", absent = tallHeading)
            node("Start listening", absent = "Player speed")
            click("Start listening")
            click("Stop listening")
            node("Start listening")
            scenario.onActivity { size.value = 360 to 420 }
            node(tallHeading)
            click("Microphone")
            node("Uses the microphone")
            click("Start listening")
            node("Stop listening")
            scenario.onActivity { assertEquals(listOf(false, true), starts) }
        }
    }

    @Test fun checkInsAllowContinuationStopAndSessionExpiry() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var ui by mutableStateOf(UiState(active = true, checkIn = CheckInPrompt.SILENCE))
            scenario.onActivity { host ->
                host.setContent {
                    LanternScreen(
                        state = ui, onStart = {}, onStop = { ui = UiState() }, onFloat = {},
                        onContinue = { ui = ui.copy(checkIn = null) }
                    )
                }
            }
            node("No audio for 5 minutes")
            node("minute")
            scenario.onActivity { ui = ui.append(lines[1]) }
            node("No audio for 5 minutes")
            click("Keep listening", exact = true)
            node("Okay.", absent = "Keep listening")

            scenario.onActivity { ui = ui.copy(checkIn = CheckInPrompt.HOURLY) }
            node("Still watching?")
            node("minute")
            click("Stop listening")
            node("Start listening", absent = "Still watching?")

            // Simulate the service expiring another session while the dialog is open.
            scenario.onActivity { ui = UiState(active = true, checkIn = CheckInPrompt.SILENCE) }
            node("No audio for 5 minutes")
            scenario.onActivity { ui = UiState() }
            node("Start listening", absent = "Keep listening")
        }
    }

    private fun click(label: String, exact: Boolean = false) {
        var target = node(label, exact = exact)
        while (!target.isClickable) target = checkNotNull(target.parent) { "No button for $label" }
        assertTrue(target.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun node(label: String, absent: String? = null, exact: Boolean = false): AccessibilityNodeInfo {
        val pkg = runner.targetContext.packageName
        val until = SystemClock.uptimeMillis() + 5000
        while (SystemClock.uptimeMillis() < until) {
            runner.waitForIdleSync()
            val root = runner.uiAutomation.rootInActiveWindow
            if (root?.packageName?.toString() == pkg && (absent == null || find(root, absent) == null)) {
                find(root, label, exact)?.let { return it }
            }
            SystemClock.sleep(50)
        }
        error("Missing Lantern control or text: $label")
    }

    private fun find(node: AccessibilityNodeInfo, label: String, exact: Boolean = false): AccessibilityNodeInfo? {
        fun matches(value: CharSequence?) = if (exact) value?.toString() == label else value?.contains(label) == true
        if (matches(node.contentDescription) || matches(node.text)) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            find(child, label, exact)?.let { return it }
        }
        return null
    }
}
