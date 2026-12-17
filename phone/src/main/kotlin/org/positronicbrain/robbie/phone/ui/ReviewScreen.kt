@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package org.positronicbrain.robbie.phone.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.positronicbrain.robbie.core.PendingCommand
import org.positronicbrain.robbie.core.ReviewClaim
import org.positronicbrain.robbie.core.decidedClaimId

/**
 * The review queue (§3.4, Epic K03) — the phone's half of "models propose, a person accepts".
 *
 * The server will take an acceptance only from a person (ADR 0023), so without this screen a
 * claim proposed from a transcript on the phone waited for someone to open the web app. Two
 * groups, the urgent one first, as on the web:
 *
 *   Held, in doubt — already accepted, and a premise beneath it moved (ADR 0012).
 *   Proposed       — a suggestion nothing relies on yet.
 *
 * A decision is queued like every other one this app makes, so a review done without signal is
 * kept and sent in order. A claim with a decision still on this phone shows that instead of the
 * buttons, so it cannot be decided twice.
 */
@Composable
fun ReviewScreen(
    claims: List<ReviewClaim>?,
    loading: Boolean,
    queuedCommands: List<PendingCommand>,
    error: String?,
    message: String?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onAccept: (ReviewClaim) -> Unit,
    onWithdraw: (ReviewClaim) -> Unit,
    onDismissMessage: () -> Unit,
) {
    LaunchedEffect(Unit) { onRefresh() }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            onDismissMessage()
        }
    }

    val waiting = queuedClaimDecisions(queuedCommands)
    val inDoubt = claims.orEmpty().filter { it.inDoubt }
    val proposed = claims.orEmpty().filter { !it.inDoubt }
    var confirmWithdraw by remember { mutableStateOf<ReviewClaim?>(null) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(title = { Text("Review") }, navigationIcon = { BackButton(onBack) })
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = loading,
            onRefresh = onRefresh,
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 32.dp),
            ) {
                item {
                    Text(
                        "Agents propose; you decide. Nothing here is believed until you accept " +
                            "it, and nothing stops being believed until you say so.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }

                error?.let {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }

                if (claims != null && claims.isEmpty()) {
                    item {
                        EmptyState(
                            title = "Nothing waiting on you",
                            detail = "When an agent proposes a claim, or a correction casts " +
                                "doubt on something already accepted, it appears here.",
                        )
                    }
                }

                if (inDoubt.isNotEmpty()) {
                    item { SectionLabel("Held, but in doubt — ${inDoubt.size}") }
                    items(inDoubt, key = { it.id }) { claim ->
                        ClaimCard(
                            claim = claim,
                            queued = waiting[claim.id],
                            onAccept = { onAccept(claim) },
                            onWithdraw = { confirmWithdraw = claim },
                        )
                    }
                }

                if (proposed.isNotEmpty()) {
                    item { SectionLabel("Proposed — ${proposed.size}") }
                    items(proposed, key = { it.id }) { claim ->
                        ClaimCard(
                            claim = claim,
                            queued = waiting[claim.id],
                            onAccept = { onAccept(claim) },
                            onWithdraw = { confirmWithdraw = claim },
                        )
                    }
                }
            }
        }
    }

    // Withdrawing flags whatever rested on the claim, which a stray tap should not do.
    confirmWithdraw?.let { claim ->
        AlertDialog(
            onDismissRequest = { confirmWithdraw = null },
            title = { Text("Withdraw this claim?") },
            text = {
                Text(
                    "It is kept and marked withdrawn. Claims that rested on it are flagged for " +
                        "you to re-read, not withdrawn with it.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmWithdraw = null
                    onWithdraw(claim)
                }) { Text("Withdraw") }
            },
            dismissButton = {
                TextButton(onClick = { confirmWithdraw = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun ClaimCard(
    claim: ReviewClaim,
    queued: String?,
    onAccept: () -> Unit,
    onWithdraw: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (claim.inDoubt) {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
        ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(claim.statement, style = MaterialTheme.typography.bodyLarge)
            Text(
                describe(claim),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            claim.needsReviewReason?.takeIf { claim.inDoubt }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (queued != null) {
                Text(
                    "$queued — on this phone, waiting to send",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                return@Column
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAccept) {
                    Text(
                        when {
                            claim.inDoubt -> "Still holds"
                            claim.supportCount > 0 -> "Accept"
                            else -> "Accept on my word"
                        },
                    )
                }
                OutlinedButton(onClick = onWithdraw) { Text("Withdraw") }
            }
            // §11.3: with no source, accepting records it on the person's authority. Said
            // before they tap, not after.
            if (!claim.inDoubt && claim.supportCount == 0) {
                Text(
                    "No evidence is attached, so accepting records it on your word rather than " +
                        "on a source.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun describe(claim: ReviewClaim): String = buildList {
    claim.claimType?.let { add(it) }
    add(
        when (claim.supportCount) {
            0 -> "no evidence"
            1 -> "1 source"
            else -> "${claim.supportCount} sources"
        },
    )
    when (claim.sourceType) {
        "model" -> add(claim.modelId?.let { "proposed by $it" } ?: "proposed by a model")
        "user", "device" -> add("proposed by you")
        else -> claim.sourceType?.let { add("from $it") }
    }
    add(relativeLabel(claim.needsReviewSince ?: claim.createdAt))
}.joinToString(" · ")

/** Claim id → what this phone is still holding for it, from the command queue. */
private fun queuedClaimDecisions(commands: List<PendingCommand>): Map<String, String> =
    commands
        .filter { it.state == PendingCommand.STATE_PENDING }
        .mapNotNull { command ->
            val label = when (command.commandType) {
                "claim.accept" -> "Accepted"
                "claim.retract" -> "Withdrawn"
                else -> return@mapNotNull null
            }
            val id = command.decidedClaimId() ?: return@mapNotNull null
            id to label
        }
        .toMap()
