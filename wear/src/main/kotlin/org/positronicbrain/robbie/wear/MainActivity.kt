package org.positronicbrain.robbie.wear

import android.Manifest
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
import androidx.wear.compose.material.Text
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as WearApp
        // Opening the app is the other trigger for a hand-over attempt.
        app.refreshPending()
        SendWorker.enqueue(this)

        setContent {
            MaterialTheme {
                val recording by RecorderService.recordingState.collectAsState()
                val pending by app.pendingCount.collectAsState()
                RecorderScreen(
                    recording = recording.recording,
                    startedAtElapsed = recording.startedAtElapsed,
                    pending = pending,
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
        Text(text = formatElapsed(elapsedMs), style = MaterialTheme.typography.title1)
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
                backgroundColor = if (recording) Color(0xFFB3261E) else MaterialTheme.colors.primary,
            ),
        ) {
            Text(if (recording) "Stop" else "Record")
        }
        Text(
            text = pendingLine(pending),
            style = MaterialTheme.typography.caption2,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
