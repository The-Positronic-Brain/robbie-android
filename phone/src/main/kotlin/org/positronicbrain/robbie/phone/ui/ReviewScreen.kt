@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package org.positronicbrain.robbie.phone.ui

import org.positronicbrain.robbie.core.unnamedNotice
import org.positronicbrain.robbie.core.voicesShown
import org.positronicbrain.robbie.core.refusedAccept
import org.positronicbrain.robbie.core.NEWER_PROPOSAL_WAITING
import org.positronicbrain.robbie.core.PROPOSAL_REPLACED
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.DisposableEffect
import android.os.Looper
import android.os.Handler
import android.net.Network
import android.net.ConnectivityManager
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
import org.positronicbrain.robbie.core.ClaimStanding
import org.positronicbrain.robbie.core.NodeShape
import org.positronicbrain.robbie.core.Outline
import org.positronicbrain.robbie.core.PendingCommand
import org.positronicbrain.robbie.phone.R
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.input.nestedscroll.nestedScroll
import org.positronicbrain.robbie.core.ReviewClaim
import org.positronicbrain.robbie.core.decidedClaimId
import org.positronicbrain.robbie.core.replacedClaimId
import org.positronicbrain.robbie.core.sourceCorrectedNotice
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.semantics.semantics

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
    onAccept: (ReviewClaim, replaceOld: Boolean) -> Unit,
    onWithdraw: (ReviewClaim) -> Unit,
    onNameVoices: (evidenceId: String) -> Unit,
    onDismissMessage: () -> Unit,
) {
    LaunchedEffect(Unit) { onRefresh() }
    WhenNetworkReturns(onRefresh)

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

    val scroll = androidx.compose.material3.TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { RobbieTopBar("Review", onBack, scroll) },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = loading && claims != null,
            onRefresh = onRefresh,
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 32.dp),
            ) {
                item(key = "intro") {
                    Text(
                        "Agents propose; you decide. Nothing here is believed until you accept " +
                            "it, and nothing stops being believed until you say so.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }

                error?.let { words ->
                    // A newer proposal may only be known once the queue has been read again.
                    val replaced = words == PROPOSAL_REPLACED && queuedCommands.any {
                        it.refusedReason == words && refusedAccept(it, claims).reason == NEWER_PROPOSAL_WAITING
                    }
                    item(key = "error") { ErrorBanner(if (replaced) NEWER_PROPOSAL_WAITING else words) }
                }

                if (claims == null && loading) {
                    item(key = "loading") {
                        androidx.compose.foundation.layout.Box(
                            Modifier.fillMaxWidth().padding(48.dp),
                            contentAlignment = androidx.compose.ui.Alignment.Center,
                        ) { androidx.compose.material3.CircularProgressIndicator() }
                    }
                } else if (claims == null) {
                    item(key = "unloaded") {
                        KindEmptyState(
                            NodeShape.ROUNDED_SQUARE, graphColors.claim, R.drawable.ic_lucide_quote,
                            title = "The review queue is not loaded",
                            detail = "This phone could not reach the brain. Pull down to try again.",
                            action = "Try again", onAction = onRefresh,
                        )
                    }
                }

                if (claims != null && claims.isEmpty()) {
                    item(key = "empty") {
                        KindEmptyState(
                            NodeShape.ROUNDED_SQUARE, graphColors.evidence, R.drawable.ic_lucide_check,
                            title = "Nothing waiting on you",
                            detail = "When an agent proposes a claim, or a correction casts " +
                                "doubt on something already accepted, it appears here.",
                            outline = Outline.SOLID,
                        )
                    }
                }

                if (inDoubt.isNotEmpty()) {
                    item(key = "h-doubt") { ListHeading("Held, but in doubt", "${inDoubt.size}", graphColors.doubt) }
                    items(inDoubt, key = { it.id }) { claim ->
                        ClaimCard(
                            claim = claim,
                            queued = waiting[claim.id],
                            onAccept = { replaceOld -> onAccept(claim, replaceOld) },
                            onWithdraw = { confirmWithdraw = claim },
                            onNameVoices = onNameVoices,
                        )
                    }
                }

                if (proposed.isNotEmpty()) {
                    item(key = "h-proposed") { ListHeading("Proposed", "${proposed.size}", graphColors.claim) }
                    items(proposed, key = { it.id }) { claim ->
                        ClaimCard(
                            claim = claim,
                            queued = waiting[claim.id],
                            onAccept = { replaceOld -> onAccept(claim, replaceOld) },
                            onWithdraw = { confirmWithdraw = claim },
                            onNameVoices = onNameVoices,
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

/** What was left open while the phone was out of reach is old by the time it is back. */
@Composable
internal fun WhenNetworkReturns(onReturn: () -> Unit) {
    val context = LocalContext.current
    val latest by rememberUpdatedState(onReturn)
    DisposableEffect(context) {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val main = Handler(Looper.getMainLooper())
        // A moment for the route to the server to settle.
        val reload = Runnable { latest() }
        var lost = connectivity?.activeNetwork == null
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) {
                lost = true
            }

            override fun onAvailable(network: Network) {
                if (!lost) return
                lost = false
                main.removeCallbacks(reload)
                main.postDelayed(reload, 2_000)
            }
        }
        connectivity?.registerDefaultNetworkCallback(callback, main)
        onDispose {
            main.removeCallbacks(reload)
            connectivity?.unregisterNetworkCallback(callback)
        }
    }
}

@Composable
private fun ClaimCard(
    claim: ReviewClaim,
    queued: String?,
    onAccept: (replaceOld: Boolean) -> Unit,
    onWithdraw: () -> Unit,
    onNameVoices: (String) -> Unit,
) {
    val g = graphColors
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(
            if (claim.inDoubt) 1.5.dp else 1.dp,
            if (claim.inDoubt) g.doubt else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val old = claim.correctionOf
            if (old != null) Comparison(voicesShown(old.statement), voicesShown(claim.statement))
            Row {
                if (old == null) {
                    ClaimGlyph(
                        if (claim.inDoubt) ClaimStanding.IN_DOUBT else ClaimStanding.PROPOSED,
                        Modifier.size(40.dp),
                    )
                    androidx.compose.foundation.layout.Spacer(Modifier.width(10.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (old == null) Text(voicesShown(claim.statement), style = MaterialTheme.typography.bodyLarge)
                    SpaceTag(claim.spaceId)
                    Text(
                        describe(claim),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    claim.needsReviewReason?.takeIf { claim.inDoubt }?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = g.doubt,
                        )
                    }
                    sourceCorrectedNotice(claim.sourceCorrected, claim.inDoubt)?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = g.doubt)
                    }
                    unnamedNotice(claim.statement)?.takeUnless { claim.inDoubt }?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        claim.evidenceId?.let { note ->
                            TextButton(
                                onClick = { onNameVoices(note) },
                                // Flush with the words above it.
                                contentPadding = PaddingValues(vertical = 8.dp),
                            ) { Text("Name voices") }
                        }
                    }
                    claim.replaces.forEach {
                        Text(
                            "Replaces: ${voicesShown(it.statement)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (queued != null) {
                Text(
                    "$queued — on this phone, waiting to send",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                return@Column
            }

            if (old != null) {
                // Two choices drawn alike: replacing is never what happens by not choosing.
                OutlinedButton(
                    onClick = { onAccept(true) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("Replace the old one") }
                OutlinedButton(
                    onClick = { onAccept(false) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("Keep both") }
                Text(
                    "Keeping both marks the older one for a second look." +
                        if (claim.supportCount == 0) " Accepting records it on your word." else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onWithdraw, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Withdraw the new wording")
                }
                return@Column
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onAccept(false) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(
                        when {
                            claim.inDoubt -> "Still holds"
                            claim.supportCount > 0 -> "Accept"
                            else -> "Accept on my word"
                        },
                    )
                }
                OutlinedButton(onClick = onWithdraw, modifier = Modifier.heightIn(min = 48.dp)) { Text("Withdraw") }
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

/** The accepted claim and the new wording of it, side by side where there is room for both. */
@Composable
private fun Comparison(accepted: String, proposed: String) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 480.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Wording("Accepted now", accepted, ClaimStanding.HELD, Modifier.weight(1f))
                Wording("Proposed new wording", proposed, ClaimStanding.PROPOSED, Modifier.weight(1f))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Wording("Accepted now", accepted, ClaimStanding.HELD, Modifier.fillMaxWidth())
                Wording("Proposed new wording", proposed, ClaimStanding.PROPOSED, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun Wording(label: String, statement: String, standing: ClaimStanding, modifier: Modifier) {
    Row(modifier.semantics(mergeDescendants = true) { }) {
        ClaimGlyph(standing, Modifier.size(32.dp))
        androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(statement, style = MaterialTheme.typography.bodyLarge)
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
        .flatMap { command ->
            val label = when (command.commandType) {
                "claim.accept" -> "Accepted"
                "claim.retract" -> "Withdrawn"
                else -> return@flatMap emptyList()
            }
            listOfNotNull(
                command.decidedClaimId()?.let { it to label },
                command.replacedClaimId()?.let { it to "Being replaced" },
            )
        }
        .toMap()
