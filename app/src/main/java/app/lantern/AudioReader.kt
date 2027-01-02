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
import android.os.SystemClock
import java.io.Closeable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.LockSupport
import kotlin.concurrent.thread

/**
 * Capture and inference have different deadlines. Keep the reader off the native
 * decoder thread and bound the backlog even during cold start or heavy workloads.
 * Every callback runs off the UI thread and can arrive after the session ends.
 */
internal class AudioReader(
    private val app: Context,
    private val projection: MediaProjection?,
    checkIn: CheckIn,
    private val onStatus: (String) -> Unit,
    private val onLine: (Long, Caption) -> Unit,
    private val onError: (String) -> Unit
) : Closeable {
    private val queue = AudioBacklog()
    private val activity = AudioActivity(SystemClock.elapsedRealtime(), checkIn)
    @Volatile private var stopped = false

    fun start() {
        // Serialize native ownership across rapid stop/start, too.
        inference.execute {
            if (stopped) return@execute
            try {
                CaptionDecoder(app, ::isCurrent, onLine).use { decoder ->
                    while (!stopped) {
                        val frame = queue.poll()
                        if (frame != null) decoder.accept(frame)
                        else if (activity.releaseModels(SystemClock.elapsedRealtime())) decoder.unload()
                    }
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
        val chunk = ShortArray(AudioBacklog.BLOCK_SAMPLES)
        var filled = 0
        input.startRecording()
        check(input.recordingState == AudioRecord.RECORDSTATE_RECORDING)
        onStatus("Listening for dialogue…")
        try {
            while (!stopped) {
                val n = input.read(chunk, filled, chunk.size - filled, AudioRecord.READ_NON_BLOCKING)
                if (stopped) return
                check(n >= 0)
                filled += n
                val full = filled == chunk.size
                if (n > 0 && !full) continue
                if (full) filled = 0
                val wasQuiet = activity.quiet
                val forward = activity.accept(SystemClock.elapsedRealtime(), if (full) chunk else null)
                if (activity.quiet != wasQuiet) {
                    if (activity.quiet) {
                        queue.breakStream()
                        chunk.fill(0)
                        filled = 0
                    }
                    onStatus(when {
                        !activity.quiet -> "Listening"
                        projection != null -> "No sound yet. Check playback. Some players prevent audio sharing."
                        else -> "No sound yet. Check your microphone and speaker volume."
                    })
                }
                // During silence poll once per block. Nonblocking reads also let
                // Stop release a stalled recorder without waiting for more input.
                if (n == 0) {
                    val waitMs = if (activity.quiet) AudioBacklog.BLOCK_MS else 20
                    LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(waitMs.toLong()))
                }
                if (!forward) continue
                if (queue.offer(FloatArray(chunk.size) { chunk[it].pcmFloat() })) {
                    onStatus("Catching up with playback…")
                }
            }
        } finally {
            input.stop()
            chunk.fill(0)
        }
    }

    fun isCurrent(index: Long) = !stopped && queue.isCurrent(index)

    override fun close() {
        stopped = true
        queue.clear()
    }

    private companion object {
        val inference = Executors.newSingleThreadExecutor()
    }
}
