package org.positronicbrain.robbie.wear

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Colors
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    /** Set by the tile / complication / "Robbie: record" entry; consumed once by the screen. */
    private var autoStart by mutableStateOf(false)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleQuickAction(intent)
    }

    private fun handleQuickAction(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(QuickActions.EXTRA_STOP_RECORDING, false)) {
            intent.removeExtra(QuickActions.EXTRA_STOP_RECORDING)
            RecorderService.stop(this)
        }
        if (intent.getBooleanExtra(QuickActions.EXTRA_START_RECORDING, false)) {
            intent.removeExtra(QuickActions.EXTRA_START_RECORDING)
            autoStart = true
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as WearApp
        // Opening the app is the other trigger for a hand-over attempt.
        app.refreshPending()
        SendWorker.enqueue(this)

        // Not on re-creation: a rotation or process restore must not start a second recording.
        if (savedInstanceState == null) handleQuickAction(intent)

        setContent {
            MaterialTheme(colors = RobbieWearColors) {
                val recording by RecorderService.recordingState.collectAsState()
                val pending by app.pendingCount.collectAsState()
                RecorderScreen(
                    recording = recording.recording,
                    startedAtElapsed = recording.startedAtElapsed,
                    pending = pending,
                    autoStart = autoStart,
                    onAutoStartHandled = { autoStart = false },
                    onStart = { RecorderService.start(this) },
                    onStop = { RecorderService.stop(this) },
                )
            }
        }
    }
}

@Composable
private fun RecorderScreen(
    recording: Boolean,
    startedAtElapsed: Long,
    pending: Int,
    autoStart: Boolean,
    onAutoStartHandled: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    // Microphone first; the notification permission is asked alongside it so the recording
    // indicator is visible on Wear OS 4+ (the service runs either way).
    val permissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        if (granted[Manifest.permission.RECORD_AUDIO] == true) onStart()
    }

    // Quick action: start from the foreground (required for a microphone FGS on Android 14+).
    // If a recording is already running this only shows the timer, so a double tap is harmless.
    LaunchedEffect(autoStart) {
        if (autoStart) {
            onAutoStartHandled()
            if (!recording) {
                permissions.launch(
                    arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS),
                )
            }
        }
    }

    var elapsedMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(recording, startedAtElapsed) {
        while (recording) {
            elapsedMs = SystemClock.elapsedRealtime() - startedAtElapsed
            delay(500)
        }
        elapsedMs = 0
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = formatElapsed(elapsedMs),
            style = MaterialTheme.typography.title1,
            color = if (recording) RecordingRed else MaterialTheme.colors.onBackground,
        )
        Button(
            onClick = {
                if (recording) {
                    onStop()
                } else {
                    permissions.launch(
                        arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS),
                    )
                }
            },
            modifier = Modifier.size(ButtonDefaults.LargeButtonSize),
            colors = ButtonDefaults.buttonColors(
                backgroundColor = if (recording) RecordingRed else MaterialTheme.colors.primary,
                contentColor = if (recording) Color.White else MaterialTheme.colors.onPrimary,
            ),
        ) {
            Icon(
                painter = painterResource(if (recording) R.drawable.ic_stop else R.drawable.ic_lucide_mic),
                contentDescription = if (recording) "Stop" else "Record",
                modifier = Modifier.size(30.dp),
            )
        }
        Text(
            text = pendingLine(pending),
            style = MaterialTheme.typography.caption2,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** The shared palette (DESIGN.md): navy ground, cyan action, red only while recording. */
private val RecordingRed = Color(0xFFE5484D)

private val RobbieWearColors = Colors(
    primary = Color(0xFF16C7D9),
    primaryVariant = Color(0xFF0E8C99),
    secondary = Color(0xFFF4B942),
    background = Color(0xFF070E20),
    surface = Color(0xFF0B1638),
    error = Color(0xFFFF8A8D),
    onPrimary = Color(0xFF0B1638),
    onSecondary = Color(0xFF3A2900),
    onBackground = Color(0xFFE3E8F0),
    onSurface = Color(0xFFE3E8F0),
    onSurfaceVariant = Color(0xFFA9B4C7),
    onError = Color(0xFF3A0709),
)
