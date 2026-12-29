package app.lantern

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/** One capture thread offers 80 ms blocks. One decoder consumes them in order. */
internal class AudioBacklog {
    class Frame(val index: Long, val samples: FloatArray)

    private val frames = ArrayBlockingQueue<Frame>(60) // Up to 4.8 s, including cold start.
    private var next = 0L
    @Volatile private var firstValid = 0L

    /** Return true when the decoder fell behind. Capture must never wait for inference. */
    fun offer(samples: FloatArray): Boolean {
        val frame = Frame(next++, samples)
        if (frames.offer(frame)) return false
        // Invalidate the running decode before freeing space. Keep the last 800 ms,
        // including the new block, so recovery has some speech leading into it.
        val cutoff = frame.index - 9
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
