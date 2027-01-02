package app.lantern

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/** One capture thread offers 80 ms blocks. One decoder consumes them in order. */
internal class AudioBacklog {
    companion object {
        const val BLOCK_MS = 80
        const val BLOCK_SAMPLES = SpeechFrames.RATE * BLOCK_MS / 1000
        private const val CAPACITY = 4_800 / BLOCK_MS
        private const val RECOVERY_BLOCKS = 800 / BLOCK_MS
    }

    class Frame(val index: Long, val samples: FloatArray)

    private val frames = ArrayBlockingQueue<Frame>(CAPACITY)
    private var next = 0L
    @Volatile private var firstValid = 0L

    /** Return true when the decoder fell behind. Capture must never wait for inference. */
    fun offer(samples: FloatArray): Boolean {
        val frame = Frame(next++, samples)
        if (frames.offer(frame)) return false
        // Invalidate the running decode before freeing space. Keep the last 800 ms,
        // including the new block, so recovery has some speech leading into it.
        val cutoff = next - RECOVERY_BLOCKS
        firstValid = cutoff
        frames.removeIf { it.index < cutoff }
        check(frames.offer(frame))
        return true
    }

    fun poll(): Frame? = frames.poll(200, TimeUnit.MILLISECONDS)

    fun isCurrent(index: Long): Boolean = index >= firstValid

    /** Called once by the reader on entering silence. Invalidate pending results
     * and leave an index gap so resumed audio starts with fresh decoder context. */
    fun breakStream() {
        firstValid = ++next
        frames.clear()
    }

    fun clear() = frames.clear()
}

internal fun Short.pcmFloat() = this / 32768f
