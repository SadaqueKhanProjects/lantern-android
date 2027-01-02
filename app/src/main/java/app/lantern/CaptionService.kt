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
    var starting = false
}

class CaptionService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var reader: AudioReader? = null
    private var capture: MediaProjection? = null
    private var timer: CheckIn? = null
    internal var controls: SessionControls? = null
        private set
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
            MIC, PLAYBACK -> {
                Live.starting = false
                if (state.active) return START_NOT_STICKY
                val mic = intent.action == MIC
                controls = SessionControls()
                Live.ui.value = UiState(active = true, mic = mic, status = "Starting…")
                try {
                    check(checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                    val type = if (mic) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                        else ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                    startForeground(1, notification(), type)
                    if (!mic) {
                        val grant = checkNotNull(intent.getParcelableExtra<Intent>("grant"))
                        val manager = getSystemService(MediaProjectionManager::class.java)
                        val token = checkNotNull(manager.getMediaProjection(Activity.RESULT_OK, grant))
                        capture = token
                        token.registerCallback(object : MediaProjection.Callback() {
                            override fun onStop() { if (capture === token) end() }
                        }, main)
                    }
                    listen()
                } catch (_: Exception) {
                    end("Couldn’t start audio. Check Lantern permissions and try again.")
                }
            }
            STOP, CONTINUE -> {
                val current = controls
                when {
                    current == null -> stopSelfResult(startId)
                    intent.action == CONTINUE -> keepListening(intent.identifier)
                    current.owns(intent.identifier) -> end()
                }
            }
            else -> if (controls == null) stopSelfResult(startId)
        }
        return START_NOT_STICKY
    }

    private fun listen() {
        // A finished native operation may outlive its session. Drop late callbacks
        // instead of leaking the previous video's words into a fresh session.
        lateinit var current: AudioReader
        fun deliver(action: () -> Unit) {
            main.post { if (reader === current) action() }
        }
        val check = CheckIn(SystemClock.elapsedRealtime())
        current = AudioReader(applicationContext, capture, check,
            { status -> deliver { update(state.copy(status = status)) } },
            { index, line -> deliver { if (current.isCurrent(index)) update(state.append(line)) } },
            { error -> deliver { end(error) } })
        reader = current
        timer = check
        current.start()
        tick.run()
    }

    private fun update(next: UiState) {
        Live.ui.value = next
        if (!next.floating) return
        try {
            check(Settings.canDrawOverlays(this))
            if (panel == null) {
                val owner = checkNotNull(controls)
                panel = FloatingPanel(this, { if (controls === owner) open() },
                    { if (controls === owner) end() }, { keepListening(owner.promptId) })
            }
            panel?.show(next)
        } catch (_: RuntimeException) {
            closePanel()
            val message = "Couldn’t show captions. Try split screen."
            if (!hasStopNotification()) end(message)
            else Live.ui.value = next.copy(floating = false, error = message)
        }
    }

    internal fun hasStopNotification() = notifications.areNotificationsEnabled() &&
        (notifications.getNotificationChannel("listening")?.importance ?: 0) > NotificationManager.IMPORTANCE_NONE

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
            val started = SystemClock.uptimeMillis()
            val next = timer?.next(SystemClock.elapsedRealtime()) ?: return
            if (next.expired) return end()
            if (next.prompt != null && state.checkIn == null) {
                controls?.ask() ?: return
                update(state.copy(checkIn = next.prompt))
                if (controls == null) return
                if (notifications.areNotificationsEnabled()) notifications.notify(2, notification(next.prompt))
            }
            // Sound may push the silence deadline later, never earlier. Recheck at
            // the earliest possible transition rather than waking once per second.
            main.postAtTime(this, started + next.delayMs)
        }
    }

    internal fun keepListening(promptId: String?) {
        val now = SystemClock.elapsedRealtime()
        val check = timer ?: return
        if (check.next(now).expired) return end()
        if (controls?.consumePrompt(promptId) != true) return
        check.keepListening(now)
        notifications.cancel(2)
        update(state.copy(checkIn = null))
        main.removeCallbacks(tick)
        tick.run()
    }

    private fun notification(prompt: CheckInPrompt? = null): Notification {
        val current = checkNotNull(controls)
        // Intent extras alone do not distinguish PendingIntents.
        fun control(command: String, id: String): PendingIntent = PendingIntent.getService(
            this, 0, Intent(this, CaptionService::class.java).setAction(command).setIdentifier(id),
            PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val source = if (state.mic) "microphone" else "device audio"
        return Notification.Builder(this, if (prompt != null) "check" else "listening")
            .setSmallIcon(R.drawable.lantern)
            .setContentTitle(prompt?.title ?: "Lantern · $source")
            .setContentText(if (prompt != null) "Listening will stop in one minute." else "Tap to return to captions")
            .setContentIntent(open)
            .setOngoing(true)
            .apply {
                if (prompt != null) addAction(Notification.Action.Builder(null, "Keep listening",
                    control(CONTINUE, checkNotNull(current.promptId))).build())
                if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            }
            .addAction(Notification.Action.Builder(null, "Stop", control(STOP, current.id)).build())
            .build()
    }

    fun end(error: String? = null) {
        release(error)
        stopSelf()
    }

    private fun release(error: String?) {
        main.removeCallbacks(tick)
        controls = null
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
        private const val STOP = "lantern.stop"
        private const val CONTINUE = "lantern.continue"
    }
}
