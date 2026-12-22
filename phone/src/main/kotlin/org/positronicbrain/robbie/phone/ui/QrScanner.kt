package org.positronicbrain.robbie.phone.ui

import android.util.Size
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors
import org.positronicbrain.robbie.core.PairingQr
import org.positronicbrain.robbie.core.PairingScan
import org.positronicbrain.robbie.core.parsePairingQr

/**
 * The camera, looking for the web app's pairing code and nothing else. Frames are read on the
 * phone and dropped; nothing is saved or sent.
 */
@Composable
fun QrScanner(onFound: (PairingQr) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val owner = context as ComponentActivity
    val preview = remember { PreviewView(context) }
    var hint by remember { mutableStateOf<String?>(null) }
    val found by rememberUpdatedState(onFound)

    DisposableEffect(Unit) {
        val main = ContextCompat.getMainExecutor(context)
        val analysis = Executors.newSingleThreadExecutor()
        var provider: ProcessCameraProvider? = null
        var done = false
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (done) return@addListener
            try {
                val camera = future.get()
                provider = camera
                val view = Preview.Builder().build().apply { surfaceProvider = preview.surfaceProvider }
                val frames = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setResolutionStrategy(
                                ResolutionStrategy(
                                    Size(1280, 720),
                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                                ),
                            )
                            .build(),
                    )
                    .build()
                frames.setAnalyzer(analysis) { image ->
                    val text = image.use(::readFrame) ?: return@setAnalyzer
                    main.execute {
                        if (done) return@execute
                        when (val scan = parsePairingQr(text)) {
                            is PairingScan.Valid -> {
                                done = true
                                found(scan.qr)
                            }
                            PairingScan.NewerVersion ->
                                hint = "This code needs a newer version of this app. Update it, or type the code instead."
                            PairingScan.NotRobbie ->
                                hint = "That is not a Robbie pairing code. Open \"Pair a device\" on your computer."
                        }
                    }
                }
                val lens = if (camera.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                    CameraSelector.DEFAULT_BACK_CAMERA
                } else {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                }
                camera.unbindAll()
                camera.bindToLifecycle(owner, lens, view, frames)
            } catch (_: Exception) {
                hint = "The camera could not be opened. Go back and type the code instead."
            }
        }, main)
        onDispose {
            done = true
            provider?.unbindAll()
            analysis.shutdown()
        }
    }

    BackHandler(onBack = onClose)

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { preview }, modifier = Modifier.fillMaxSize())
        Box(
            Modifier
                .align(Alignment.Center)
                .size(260.dp)
                .border(3.dp, Color.White, RoundedCornerShape(16.dp)),
        )
        Column(
            modifier = Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                hint ?: "Point the camera at the QR code on your computer screen.",
                style = MaterialTheme.typography.bodyLarge,
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                    .padding(12.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
            Button(onClick = onClose, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text("Type the code instead")
            }
        }
    }
}

private fun readFrame(image: ImageProxy): String? {
    val plane = image.planes[0]
    val buffer = plane.buffer
    // The last row may come without its padding.
    val luma = ByteArray(plane.rowStride * image.height)
    buffer.get(luma, 0, minOf(buffer.remaining(), luma.size))
    return decodeQr(luma, plane.rowStride, image.width, image.height)
}
