package app.lantern

import android.content.Context
import java.io.Closeable

/** Only the inference worker touches these resources. Capture can stay open during a pause. */
internal class CaptionDecoder(
    private val app: Context,
    private val isCurrent: (Long) -> Boolean,
    private val onLine: (Long, Caption) -> Unit
) : Closeable {
    private var speech: Speech? = null
    private var study: Study? = null
    private var expected = 0L

    fun accept(frame: AudioBacklog.Frame) {
        if (!isCurrent(frame.index)) return
        // Open on the first audible block, including after a long pause. Never
        // keep a reference to that block for the rest of the session.
        val recognizer = speech ?: Speech(app.assets).also { speech = it }
        val translator = study ?: Study(app).also { study = it }
        if (frame.index != expected) {
            recognizer.reset()
            translator.reset()
        }
        expected = frame.index + 1
        recognizer.accept(frame.samples) { source, english, language ->
            if (isCurrent(frame.index)) {
                val line = translator.render(source, english, language)
                if (isCurrent(frame.index)) onLine(frame.index, line)
            }
        }
    }

    fun unload() {
        val recognizer = speech ?: return
        val translator = study
        speech = null
        study = null
        expected = 0L
        try {
            translator?.close()
        } finally {
            recognizer.close()
        }
    }

    override fun close() = unload()
}
