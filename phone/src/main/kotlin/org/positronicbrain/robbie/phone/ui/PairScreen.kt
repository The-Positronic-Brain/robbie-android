@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package org.positronicbrain.robbie.phone.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.security.NetworkSecurityPolicy
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import org.positronicbrain.robbie.core.PairingQr
import org.positronicbrain.robbie.core.insecureServerProblem
import org.positronicbrain.robbie.core.typedServerAddress
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Pairing this phone with a Brain Server (spec §7.5).
 *
 * What this replaces is worth naming, because the screen looks simpler and is doing far more.
 * The old one asked for a bearer token and an organization UUID, both copied from a terminal —
 * a *person's* session, pasted into a device, which §7.5 forbids in as many words. It also
 * asked someone to type a UUID on a phone keyboard.
 *
 * Now: scan the QR code the web app shows, or type an address and a twenty-character code. The phone generates its own key pair, keeps the
 * private half in the hardware keystore, and sends only the public half. Nothing secret is ever
 * typed, the code stops working the moment it is used, and this device can be revoked on its
 * own without touching the person's other sessions.
 */
@Composable
fun PairScreen(
    loading: Boolean,
    error: String?,
    defaultName: String,
    /** A code just read from the camera, waiting for the person to confirm. Held in memory only. */
    scanned: PairingQr?,
    onScanned: (PairingQr?) -> Unit,
    onPair: (baseUrl: String, code: String, name: String) -> Unit,
) {
    var server by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var name by remember { mutableStateOf(defaultName) }
    var scanning by rememberSaveable { mutableStateOf(false) }
    var cameraProblem by remember { mutableStateOf<CameraProblem?>(null) }
    var addressProblem by remember { mutableStateOf<String?>(null) }

    val context = LocalContext.current
    val cleartextAllowed = { host: String ->
        NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted(host)
    }
    val askForCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        scanning = granted
        cameraProblem = if (granted) null else CameraProblem.REFUSED
    }
    fun scan() {
        when {
            !context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) ->
                cameraProblem = CameraProblem.NONE
            context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED -> {
                cameraProblem = null
                scanning = true
            }
            else -> askForCamera.launch(Manifest.permission.CAMERA)
        }
    }

    if (scanning) {
        QrScanner(
            onFound = {
                scanning = false
                addressProblem = null
                onScanned(it)
            },
            onClose = { scanning = false },
        )
        return
    }

    scanned?.let { qr ->
        ConfirmServer(
            qr = qr,
            refusal = insecureServerProblem(qr.server, cleartextAllowed),
            onCancel = { onScanned(null) },
            onConnect = {
                onScanned(null)
                onPair(qr.server, qr.code, name)
            },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(24.dp))
        androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            BrandMark(Modifier.size(44.dp))
            Spacer(Modifier.width(12.dp))
            Text(
                "Robbie",
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Black,
                    fontSize = 40.sp,
                    letterSpacing = (-1).sp,
                ),
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.semantics { heading() },
            )
        }
        Text(
            "Pair this phone with your Brain Server. Then say something: notes, what they " +
                "support, the missions they belong to and who they name all live in one map.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        KindsStrip()

        Button(
            onClick = ::scan,
            enabled = !loading,
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(12.dp))
                Text("Connecting…", style = MaterialTheme.typography.titleMedium)
            } else {
                Text("Scan QR code", style = MaterialTheme.typography.titleMedium)
            }
        }
        Text(
            "On your computer, open Robbie, then the account menu, then \"Pair a device\". " +
                "Point this phone at the QR code it shows.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )

        cameraProblem?.let { problem ->
            Notice(
                when (problem) {
                    CameraProblem.REFUSED ->
                        "Without the camera the code cannot be scanned. It is only used to read " +
                            "that code. You can allow it in Settings, or type the address and code below."
                    CameraProblem.NONE -> "This phone has no camera. Type the address and code below."
                },
            )
            if (problem == CameraProblem.REFUSED) {
                TextButton(
                    onClick = {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null),
                            ),
                        )
                    },
                ) { Text("Open Settings") }
            }
        }
        (addressProblem ?: error)?.let { Notice(it) }

        Text(
            "Or type it",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(top = 8.dp).semantics { heading() },
        )

        OutlinedTextField(
            value = server,
            onValueChange = { server = it },
            label = { Text("Server address") },
            placeholder = { Text("https://robbie.example.org") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                autoCorrectEnabled = false,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = code,
            onValueChange = { code = it },
            label = { Text("Pairing code") },
            placeholder = { Text("A1B2C-D3E4F-G5H6J-K7L8M") },
            singleLine = true,
            // The code is grouped and unambiguous by construction — no I, L, O or U — so the
            // keyboard is set to shout it back in capitals and never to autocorrect it.
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                autoCorrectEnabled = false,
            ),
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                fontFamily = FontFamily.Monospace,
                letterSpacing = 1.sp,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Name this device") },
            singleLine = true,
            // Shown in the device list, where the point is telling one phone from another
            // when revoking. A model name is the answer people actually want there.
            supportingText = { Text("So you can tell it apart when revoking a device later.") },
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedButton(
            onClick = {
                val address = typedServerAddress(server)
                addressProblem = insecureServerProblem(address, cleartextAllowed)
                if (addressProblem == null) onPair(address, code, name)
            },
            enabled = !loading && server.isNotBlank() && code.isNotBlank(),
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) {
            Text("Pair this phone")
        }

        Text(
            "A code works once and expires after a few minutes. This phone's key stays in its " +
                "hardware keystore and never leaves it: only the public half is sent.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private enum class CameraProblem { REFUSED, NONE }

@Composable
private fun Notice(text: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(12.dp),
        )
    }
}

/** Nothing has been sent yet: the address is read by the person first. */
@Composable
private fun ConfirmServer(qr: PairingQr, refusal: String?, onCancel: () -> Unit, onConnect: () -> Unit) {
    val address = qr.server.substringAfter("://")
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(if (refusal == null) "Connect to $address?" else "Cannot connect to $address") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(qr.server, fontFamily = FontFamily.Monospace)
                when {
                    refusal != null -> Text(refusal)
                    !qr.isHttps -> Text(
                        "Warning: this address does not use https. Others on the network can read " +
                            "what you send. Continue only on a network you trust.",
                        color = MaterialTheme.colorScheme.error,
                    )
                    else -> Text("Continue only if this is your own Robbie server.")
                }
            }
        },
        confirmButton = {
            if (refusal == null) TextButton(onClick = onConnect) { Text("Connect") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

/** The four kinds in a row, as a first look at the map's vocabulary. Decorative. */
@Composable
private fun KindsStrip() {
    val g = graphColors
    androidx.compose.foundation.layout.Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.clearAndSetSemantics { },
    ) {
        NodeGlyph(org.positronicbrain.robbie.core.NodeShape.HEXAGON, org.positronicbrain.robbie.core.Outline.SOLID, g.evidence, androidx.compose.ui.res.painterResource(org.positronicbrain.robbie.phone.R.drawable.ic_lucide_mic), Modifier.size(40.dp), filled = true)
        NodeGlyph(org.positronicbrain.robbie.core.NodeShape.ROUNDED_SQUARE, org.positronicbrain.robbie.core.Outline.SOLID, g.claim, androidx.compose.ui.res.painterResource(org.positronicbrain.robbie.phone.R.drawable.ic_lucide_quote), Modifier.size(40.dp), filled = true)
        NodeGlyph(org.positronicbrain.robbie.core.NodeShape.DIAMOND, org.positronicbrain.robbie.core.Outline.SOLID, g.mission, androidx.compose.ui.res.painterResource(org.positronicbrain.robbie.phone.R.drawable.ic_lucide_flag), Modifier.size(40.dp), filled = true)
        NodeGlyph(org.positronicbrain.robbie.core.NodeShape.CIRCLE, org.positronicbrain.robbie.core.Outline.SOLID, g.entity, androidx.compose.ui.res.painterResource(org.positronicbrain.robbie.phone.R.drawable.ic_lucide_user), Modifier.size(40.dp), filled = true)
    }
}
