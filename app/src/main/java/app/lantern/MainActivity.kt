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
    private var microphone = false
    private var pendingSpeed = 100

    private val projection = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK && it.data != null) start(false, it.data)
        else message("Device audio sharing cancelled. Tap Start listening to try again.")
    }

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (checkSelfPermission(RECORD_AUDIO) != PERMISSION_GRANTED) {
            message("Allow audio access under Settings → Apps → Lantern → Permissions to listen.")
        } else if (microphone) {
            start(true, null)
        } else {
            runCatching {
                projection.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
            }.onFailure { message("Device audio sharing is unavailable on this device.") }
        }
    }

    private val overlay = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        // This callback can run before onResume when returning from Settings.
        window.decorView.post {
            if (Settings.canDrawOverlays(this)) showPanel()
            else Live.service?.notice("Allow Lantern to appear on top or use split screen.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        microphone = savedInstanceState?.getBoolean("mic") ?: false
        pendingSpeed = savedInstanceState?.getInt(CaptionService.PLAYER_SPEED, 100) ?: 100
        val dark = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(dark, dark)
        // Keep the task switcher from saving the most recent caption.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            val state by Live.ui.collectAsState()
            LanternScreen(state, ::requestAudio, { Live.service?.end() }, ::togglePanel,
                { Live.service?.keepListening() })
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("mic", microphone)
        outState.putInt(CaptionService.PLAYER_SPEED, pendingSpeed)
        super.onSaveInstanceState(outState)
    }

    private fun requestAudio(mic: Boolean, speed: Int) {
        if (Live.ui.value.active) return
        microphone = mic
        // A fold can recreate this activity while Android is requesting consent.
        pendingSpeed = if (mic) 100 else speed
        permissions.launch(if (Build.VERSION.SDK_INT >= 33)
            arrayOf(RECORD_AUDIO, POST_NOTIFICATIONS) else arrayOf(RECORD_AUDIO))
    }

    private fun start(mic: Boolean, token: Intent?) {
        if (Live.ui.value.active) return
        val request = Intent(this, CaptionService::class.java).apply {
            action = if (mic) CaptionService.MIC else CaptionService.PLAYBACK
            if (!mic) {
                putExtra("grant", token)
                putExtra(CaptionService.PLAYER_SPEED, pendingSpeed)
            }
        }
        try {
            startForegroundService(request)
        } catch (_: RuntimeException) {
            message("Open Lantern and try again to allow audio access.")
        }
    }

    private fun message(text: String) {
        if (!Live.ui.value.active) Live.ui.value = UiState(mic = microphone, error = text)
    }

    private fun togglePanel() {
        if (Live.ui.value.floating) {
            Live.service?.float(false)
        } else if (!getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()) {
            Live.service?.notice("Allow notifications for floating captions and a Stop button outside Lantern. Split screen still works.")
        } else if (Settings.canDrawOverlays(this)) {
            showPanel()
        } else {
            try {
                overlay.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:$packageName".toUri()))
            } catch (_: RuntimeException) {
                Live.service?.notice("Floating captions unavailable. Try split screen.")
            }
        }
    }

    private fun showPanel() {
        if (Live.service?.float(true) == true && !isInMultiWindowMode) moveTaskToBack(true)
    }

    override fun onResume() {
        super.onResume()
        if (Live.ui.value.floating && !isInMultiWindowMode) Live.service?.float(false)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !Live.ui.value.floating &&
            !getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()) {
            Live.service?.end("Allow notifications to keep listening in the background.")
        }
        if (isFinishing && !Live.ui.value.floating) Live.service?.end()
    }
}
