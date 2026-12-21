@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package org.positronicbrain.robbie.phone.ui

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
import androidx.compose.material3.CircularProgressIndicator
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
 * Now: an address and a twenty-character code. The phone generates its own key pair, keeps the
 * private half in the hardware keystore, and sends only the public half. Nothing secret is ever
 * typed, the code stops working the moment it is used, and this device can be revoked on its
 * own without touching the person's other sessions.
 */
@Composable
fun PairScreen(
    loading: Boolean,
    error: String?,
    defaultName: String,
    onPair: (baseUrl: String, code: String, name: String) -> Unit,
) {
    var server by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var name by remember { mutableStateOf(defaultName) }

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

        OutlinedTextField(
            value = server,
            onValueChange = { server = it },
            label = { Text("Server address") },
            placeholder = { Text("http://192.168.1.20:8080") },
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

        if (error != null) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        Button(
            onClick = { onPair(server, code, name) },
            enabled = !loading && server.isNotBlank() && code.isNotBlank(),
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.height(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            } else {
                Text("Pair this phone")
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Where the code comes from", style = MaterialTheme.typography.titleSmall)
                Text(
                    "On the machine running your Brain Server:",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "pnpm dev:pair",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = FontFamily.Monospace,
                    ),
                )
                Text(
                    "It works once and expires in ten minutes. This phone's key stays in its " +
                        "hardware keystore and never leaves it — only the public half is sent.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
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
