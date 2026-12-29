package app.lantern

import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** A synthetic clocked source replaces AudioRecord. Never requests capture or reads other apps. */
class PacedCaptionTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private fun now() = SystemClock.elapsedRealtime()

    private fun report(vararg fields: Any) {
        runner.sendStatus(2, Bundle().apply { putString("paced", fields.joinToString(",")) })
    }

    @Test fun frameCommitAfterSyntheticSpeech() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("paced") == "true")
        val loops = (args.getString("loops")?.toInt() ?: 1).also { require(it in 1..5) }
        val bytes = runner.context.assets.open("paced.pcm").use { it.readBytes() }
        val block = 1280 // 80 ms of mono 16 kHz audio
        require(bytes.isNotEmpty() && bytes.size % (2 * block) == 0)
        val count = bytes.size / (2 * block)
        val queue = AudioBacklog()
        var state by mutableStateOf(UiState(active = true))
        var start = 0L
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            activity.onActivity { host ->
                host.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                host.setContent {
                    val snapshot = state
                    LanternScreen(snapshot, { _, _ -> }, {}, {}, {})
                    val sequence = snapshot.sequence
                    DisposableEffect(sequence) {
                        val view = host.window.decorView
                        val committed = Runnable {
                            if (view.isShown && view.hasWindowFocus() && state.sequence == sequence) {
                                report("frame", sequence, now() - start)
                            }
                        }
                        if (sequence > 0) {
                            view.viewTreeObserver.registerFrameCommitCallback(committed)
                            view.postInvalidateOnAnimation()
                        }
                        onDispose { view.viewTreeObserver.unregisterFrameCommitCallback(committed) }
                    }
                }
            }
            runner.waitForIdleSync()
            start = now()
            val producer = thread(name = "Synthetic fixture") {
                val input = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                repeat(count * loops) { i ->
                    if (!input.hasRemaining()) input.rewind()
                    val samples = FloatArray(block) { input.short / 32768f }
                    val wait = start + (i + 1L) * 80 - now()
                    if (wait > 0) SystemClock.sleep(wait)
                    if (Thread.interrupted()) return@thread
                    if (queue.offer(samples)) report("overflow", i)
                }
            }
            try {
                Speech(runner.targetContext.assets).use { speech ->
                    Study(runner.targetContext).use { study ->
                        var expected = 0L
                        while (expected < count * loops) {
                            val frame = queue.poll()
                            if (frame == null) {
                                check(producer.isAlive) { "Synthetic source ended early" }
                                continue
                            }
                            if (frame.index != expected) {
                                report("gap", frame.index - expected)
                                speech.reset()
                                study.reset()
                            }
                            expected = frame.index + 1
                            val accepted = now() - start
                            speech.accept(frame.samples) { text, english, language ->
                                val recognized = now() - start
                                val line = study.render(text, english, language)
                                val ready = now() - start
                                runner.runOnMainSync {
                                    if (queue.isCurrent(frame.index)) {
                                        state = state.append(line)
                                        report("line", state.sequence, expected * 80, accepted, recognized, ready, language)
                                    }
                                }
                            }
                        }
                    }
                }
                runner.waitForIdleSync()
                assertTrue(state.sequence > 0)
            } finally {
                producer.interrupt()
                producer.join()
                runner.runOnMainSync { state = UiState() }
            }
        }
    }
}
