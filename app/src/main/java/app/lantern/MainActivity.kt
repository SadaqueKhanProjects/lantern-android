package app.lantern

import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.RECORD_AUDIO
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import androidx.core.net.toUri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue

/** Consent always starts from a visible user gesture. Never save a projection token. */
class MainActivity : ComponentActivity() {
    private enum class Pending { MICROPHONE, DEVICE_AUDIO, SHARING }
    private var pending: Pending? = null
    private var pendingSpeed = 100
    private var overlayOwner: String? = null

    private val projection = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (pending != Pending.SHARING) return@registerForActivityResult
        if (it.resultCode == RESULT_OK && it.data != null) start(false, it.data)
        else message("Device audio sharing cancelled. Tap Start listening to try again.")
    }

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (pending != Pending.MICROPHONE && pending != Pending.DEVICE_AUDIO) return@registerForActivityResult
        if (Live.ui.value.active || Live.starting) {
            pending = null
        } else if (checkSelfPermission(RECORD_AUDIO) != PERMISSION_GRANTED) {
            message("Allow audio access under Settings → Apps → Lantern → Permissions to listen.")
        } else if (pending == Pending.MICROPHONE) {
            start(true, null)
        } else {
            pending = Pending.SHARING
            runCatching {
                projection.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
            }.onFailure { message("Device audio sharing is unavailable on this device.") }
        }
    }

    private val overlay = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val owner = overlayOwner ?: return@registerForActivityResult
        overlayOwner = null
        // This callback can run before onResume when returning from Settings.
        window.decorView.post {
            val service = Live.service ?: return@post
            if (isDestroyed || isFinishing || service.controls?.owns(owner) != true) return@post
            showPanel(service, canRequest = false)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pending = savedInstanceState?.getString("pendingAudio")?.let { name ->
            Pending.entries.firstOrNull { it.name == name }
        }
        pendingSpeed = savedInstanceState?.getInt(CaptionService.PLAYER_SPEED, 100) ?: 100
        overlayOwner = savedInstanceState?.getString("overlayOwner")
        val dark = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(dark, dark)
        // Keep the task switcher from saving the most recent caption.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            val state by Live.ui.collectAsState()
            val owner = Live.service?.controls
            val prompt = owner?.promptId
            LanternScreen(state, ::requestAudio,
                { Live.service?.takeIf { owner != null && it.controls === owner }?.end() },
                ::togglePanel, { Live.service?.keepListening(prompt) })
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pendingAudio", pending?.name)
        outState.putInt(CaptionService.PLAYER_SPEED, pendingSpeed)
        outState.putString("overlayOwner", overlayOwner)
        super.onSaveInstanceState(outState)
    }

    private fun requestAudio(mic: Boolean, speed: Int) {
        if (Live.ui.value.active || Live.starting || pending != null) return
        pending = if (mic) Pending.MICROPHONE else Pending.DEVICE_AUDIO
        // A fold can recreate this activity while Android is requesting consent.
        pendingSpeed = if (mic) 100 else speed
        try {
            permissions.launch(if (Build.VERSION.SDK_INT >= 33)
                arrayOf(RECORD_AUDIO, POST_NOTIFICATIONS) else arrayOf(RECORD_AUDIO))
        } catch (_: RuntimeException) {
            message("Couldn’t request audio access. Tap Start listening to try again.")
        }
    }

    private fun start(mic: Boolean, token: Intent?) {
        if (Live.ui.value.active || Live.starting) {
            pending = null
            return
        }
        val request = Intent(this, CaptionService::class.java).apply {
            action = if (mic) CaptionService.MIC else CaptionService.PLAYBACK
            if (!mic) {
                putExtra("grant", token)
                putExtra(CaptionService.PLAYER_SPEED, pendingSpeed)
            }
        }
        try {
            Live.starting = true
            checkNotNull(startForegroundService(request))
            pending = null
        } catch (_: RuntimeException) {
            Live.starting = false
            message("Open Lantern and try again to allow audio access.")
        }
    }

    private fun message(text: String) {
        if (!Live.ui.value.active) Live.ui.value = UiState(mic = pending == Pending.MICROPHONE, error = text)
        pending = null
    }

    private fun togglePanel() {
        val service = Live.service ?: return
        if (Live.ui.value.floating) service.float(false) else showPanel(service, canRequest = true)
    }

    private fun showPanel(service: CaptionService, canRequest: Boolean) {
        val owner = service.controls ?: return
        if (!service.hasStopNotification()) {
            service.notice("Allow notifications for floating captions and a Stop button outside Lantern. Split screen still works.")
        } else if (Settings.canDrawOverlays(this)) {
            if (service.float(true) && !isInMultiWindowMode) moveTaskToBack(true)
        } else if (!canRequest) {
            service.notice("Allow Lantern to appear on top or use split screen.")
        } else if (overlayOwner == null) {
            overlayOwner = owner.id
            try {
                overlay.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:$packageName".toUri()))
            } catch (_: RuntimeException) {
                overlayOwner = null
                service.notice("Floating captions unavailable. Try split screen.")
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (Live.ui.value.floating && !isInMultiWindowMode) Live.service?.float(false)
    }

    override fun onStop() {
        super.onStop()
        val service = Live.service ?: return
        if (!isChangingConfigurations && !Live.ui.value.floating && !service.hasStopNotification()) {
            service.end("Allow notifications to keep listening in the background.")
        } else if (isFinishing && !Live.ui.value.floating) {
            service.end()
        }
    }
}
