package app.lantern

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Process
import java.util.concurrent.locks.LockSupport
import android.os.SystemClock
import java.io.Closeable
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * Capture and inference have different deadlines. Keep the reader off the native
 * decoder thread and bound the backlog even during cold start or heavy workloads.
 * Every callback runs off the UI thread and can arrive after the session ends.
 */
internal class AudioReader(
    private val app: Context,
    private val projection: MediaProjection?,
    private val onStatus: (String) -> Unit,
    private val onLine: (Caption) -> Unit,
    private val onError: (String) -> Unit,
    private val playbackSpeed: Int
) : Closeable {
    private class Frame(val index: Long, val samples: FloatArray)
    private val queue = ArrayBlockingQueue<Frame>(60) // 4.8 seconds at 80 ms/frame
    @Volatile private var stopped = false

    fun start() {
        // Serialize native ownership across rapid stop/start, too.
        inference.execute {
            if (stopped) return@execute
            try {
                Speech(app.assets, playbackSpeed).use { speech ->
                    Study(app).use { study -> decode(speech, study) }
                }
            } catch (_: Exception) {
                if (!stopped) onError("Couldn’t process speech. Close other apps and try again.")
            }
        }
        thread(name = "Lantern audio") {
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                val input = recorder()
                try {
                    if (!stopped) read(input)
                } finally {
                    input.release()
                }
            } catch (_: Exception) {
                if (!stopped) onError("Audio isn’t available. Check permissions and start listening again.")
            }
        }
    }

    // The activity requests RECORD_AUDIO and the service checks it again at start.
    @SuppressLint("MissingPermission")
    private fun recorder(): AudioRecord {
        val rate = SpeechFrames.RATE
        val channel = AudioFormat.CHANNEL_IN_MONO
        val pcm = AudioFormat.ENCODING_PCM_16BIT
        val format = AudioFormat.Builder().setSampleRate(rate).setChannelMask(channel).setEncoding(pcm).build()
        val builder = AudioRecord.Builder().setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(rate * 2, AudioRecord.getMinBufferSize(rate, channel, pcm)))
        if (projection == null) {
            builder.setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
        } else {
            val filter = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .excludeUid(Process.myUid()).build()
            builder.setAudioPlaybackCaptureConfig(filter)
        }
        return builder.build()
    }

    private fun read(input: AudioRecord) {
        val chunk = ShortArray(SpeechFrames.RATE * 80 / 1000)
        var index = 0L
        var filled = 0
        var lastSignal = SystemClock.elapsedRealtime()
        var quiet = false
        input.startRecording()
        check(input.recordingState == AudioRecord.RECORDSTATE_RECORDING)
        onStatus("Listening for dialogue…")
        try {
            while (!stopped) {
                val n = input.read(chunk, filled, chunk.size - filled, AudioRecord.READ_NON_BLOCKING)
                if (stopped) return
                // Never leave a stalled audio driver holding the mic after Stop.
                if (n == 0) {
                    LockSupport.parkNanos(20_000_000L)
                    continue
                }
                check(n > 0)
                filled += n
                if (filled < chunk.size) continue
                filled = 0
                val now = SystemClock.elapsedRealtime()
                if (chunk.any { abs(it.toInt()) > 24 }) lastSignal = now
                if (quiet != (now - lastSignal >= 10_000L)) {
                    quiet = !quiet
                    onStatus(when {
                        !quiet -> "Listening"
                        projection != null -> "No sound yet. Check playback. Some players prevent audio sharing."
                        else -> "No sound yet. Check your microphone and speaker volume."
                    })
                }
                val frame = Frame(index++, FloatArray(chunk.size) { chunk[it] / 32768f })
                if (!queue.offer(frame)) {
                    queue.clear()
                    queue.offer(frame)
                    onStatus("Catching up with playback…")
                }
            }
        } finally {
            input.stop()
            chunk.fill(0)
        }
    }

    private fun decode(speech: Speech, study: Study) {
        var expected = 0L
        while (!stopped) {
            val frame = queue.poll(200, TimeUnit.MILLISECONDS) ?: continue
            if (frame.index != expected) {
                speech.reset()
                study.reset()
            }
            expected = frame.index + 1
            speech.accept(frame.samples) { source, english, language ->
                if (!stopped) onLine(study.render(source, english, language))
            }
        }
    }

    override fun close() {
        stopped = true
        queue.clear()
    }

    private companion object {
        val inference = Executors.newSingleThreadExecutor()
    }
}
