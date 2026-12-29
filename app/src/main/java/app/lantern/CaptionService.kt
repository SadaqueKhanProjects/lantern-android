package app.lantern

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow

/** Process-local only. All mutations, including those from the notification, run on main. */
internal object Live {
    val ui = MutableStateFlow(UiState())
    var service: CaptionService? = null
}

class CaptionService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var reader: AudioReader? = null
    private var capture: MediaProjection? = null
    private var timer: CheckIn? = null
    private var panel: FloatingPanel? = null
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private val state get() = Live.ui.value
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) end()
        }
    }

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        Live.service = this
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screen, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(screen, filter)
        notifications.createNotificationChannel(NotificationChannel(
            "listening", "Listening", NotificationManager.IMPORTANCE_LOW))
        notifications.createNotificationChannel(NotificationChannel(
            "check", "Still watching?", NotificationManager.IMPORTANCE_HIGH))
    }

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            MIC, PLAYBACK -> if (!state.active) {
                val mic = intent.action == MIC
                Live.ui.value = UiState(active = true, mic = mic, status = "Starting…")
                try {
                    check(checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                    val type = if (mic) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                        else ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                    startForeground(1, notification(false), type)
                    if (!mic) {
                        val grant = checkNotNull(intent.getParcelableExtra<Intent>("grant"))
                        val manager = getSystemService(MediaProjectionManager::class.java)
                        val token = checkNotNull(manager.getMediaProjection(Activity.RESULT_OK, grant))
                        capture = token
                        token.registerCallback(object : MediaProjection.Callback() {
                            override fun onStop() { if (capture === token) end() }
                        }, main)
                    }
                    val speed = if (mic) 100 else PlaybackSpeed.validated(intent.getIntExtra(PLAYER_SPEED, 100))
                    listen(speed)
                } catch (_: Exception) {
                    end("Couldn’t start audio. Check Lantern permissions and try again.")
                }
            }
            CONTINUE -> if (state.active) keepListening() else stopSelf()
            else -> end()
        }
        return START_NOT_STICKY
    }

    private fun listen(speed: Int) {
        // A finished native operation may outlive its session. Drop late callbacks
        // instead of leaking the previous video's words into a fresh session.
        lateinit var current: AudioReader
        fun deliver(action: () -> Unit) {
            main.post { if (reader === current) action() }
        }
        current = AudioReader(applicationContext, capture,
            { status -> deliver { update(state.copy(status = status)) } },
            { line -> deliver { update(state.append(line)) } },
            { error -> deliver { end(error) } },
            playbackSpeed = speed)
        reader = current
        timer = CheckIn(SystemClock.elapsedRealtime())
        current.start()
        tick.run()
    }

    private fun update(next: UiState) {
        Live.ui.value = next
        if (!next.floating) return
        try {
            check(Settings.canDrawOverlays(this))
            if (panel == null) panel = FloatingPanel(this, ::open, { end() }, ::keepListening)
            panel?.show(next)
        } catch (_: RuntimeException) {
            closePanel()
            val message = "Couldn’t show captions. Try split screen."
            if (!notifications.areNotificationsEnabled()) end(message)
            else Live.ui.value = next.copy(floating = false, error = message)
        }
    }

    fun float(enabled: Boolean): Boolean {
        if (!state.active) return false
        if (!enabled) closePanel()
        update(state.copy(floating = enabled, error = null))
        return state.floating
    }

    private fun closePanel() {
        runCatching { panel?.close() }
        panel = null
    }

    private fun open() {
        float(false)
        startActivity(Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
    }

    fun notice(text: String) {
        if (state.active) update(state.copy(error = text))
    }

    private val tick = object : Runnable {
        @SuppressLint("MissingPermission")
        override fun run() {
            when (timer?.state(SystemClock.elapsedRealtime()) ?: return) {
                CheckIn.State.STOP -> return end()
                CheckIn.State.ASK -> if (!state.checkIn) {
                    update(state.copy(checkIn = true))
                    if (notifications.areNotificationsEnabled()) notifications.notify(2, notification(true))
                }
                CheckIn.State.LISTEN -> Unit
            }
            main.postDelayed(this, 1000L)
        }
    }

    fun keepListening() {
        val now = SystemClock.elapsedRealtime()
        val check = timer ?: return
        if (check.state(now) == CheckIn.State.STOP) return end()
        check.keepListening(now)
        notifications.cancel(2)
        update(state.copy(checkIn = false))
    }

    private fun notification(prompt: Boolean): Notification {
        fun control(command: String): PendingIntent = PendingIntent.getService(
            this, 0, Intent(this, CaptionService::class.java).setAction(command), PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val source = if (state.mic) "microphone" else "device audio"
        return Notification.Builder(this, if (prompt) "check" else "listening")
            .setSmallIcon(R.drawable.lantern)
            .setContentTitle(if (prompt) "Still watching?" else "Lantern · $source")
            .setContentText(if (prompt) "Listening will stop in one minute." else "Tap to return to captions")
            .setContentIntent(open)
            .setOngoing(true)
            .apply {
                if (prompt) addAction(Notification.Action.Builder(null, "Keep listening", control(CONTINUE)).build())
                if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            }
            .addAction(Notification.Action.Builder(null, "Stop", control(STOP)).build())
            .build()
    }

    fun end(error: String? = null) {
        release(error)
        stopSelf()
    }

    private fun release(error: String?) {
        main.removeCallbacks(tick)
        timer = null
        reader?.close()
        reader = null
        val token = capture
        capture = null
        runCatching { token?.stop() }
        closePanel()
        notifications.cancel(2)
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (state.active) Live.ui.value = UiState(mic = state.mic, error = error)
    }

    override fun onTaskRemoved(rootIntent: Intent?) = end()

    override fun onDestroy() {
        release(null)
        unregisterReceiver(screen)
        if (Live.service === this) Live.service = null
        super.onDestroy()
    }

    companion object {
        const val MIC = "lantern.mic"
        const val PLAYBACK = "lantern.playback"
        internal const val PLAYER_SPEED = "lantern.playerSpeed"
        private const val STOP = "lantern.stop"
        private const val CONTINUE = "lantern.continue"
    }
}
