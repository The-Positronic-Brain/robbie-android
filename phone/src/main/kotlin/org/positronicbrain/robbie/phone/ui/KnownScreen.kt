@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package org.positronicbrain.robbie.phone.ui

import org.positronicbrain.robbie.core.voicesShown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.positronicbrain.robbie.core.Belief
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import org.positronicbrain.robbie.core.NodeShape
import org.positronicbrain.robbie.phone.R
import org.positronicbrain.robbie.core.PendingCommand
import org.positronicbrain.robbie.core.containsFolded
import org.positronicbrain.robbie.core.decidedClaimId

/**
 * What the brain believes (§3.4) — and the one place on the phone to take something back.
 *
 * A claim leaves the review queue the moment it is accepted, so until this screen a phone could
 * say yes and never no again: an accepted mistake, or a duplicate, stayed believed until someone
 * opened the web app. Here every accepted claim is listed, newest first, with a filter, and each
 * can be withdrawn with a reason. Withdrawing keeps the claim and marks it; what rested on it is
 * flagged for re-reading, not withdrawn along with it (ADR 0012).
 */
@Composable
fun KnownScreen(
    beliefs: List<Belief>?,
    truncated: Boolean,
    missesRecent: Boolean,
    loading: Boolean,
    queuedCommands: List<PendingCommand>,
    error: String?,
    message: String?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onWithdraw: (Belief, String) -> Unit,
    onOpenGraph: () -> Unit,
    onDismissMessage: () -> Unit,
    filter: String?,
    onChooseFilter: (String?) -> Unit,
) {
    LaunchedEffect(Unit) { onRefresh() }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            onDismissMessage()
        }
    }

    var words by remember { mutableStateOf("") }
    var withdrawing by remember { mutableStateOf<Belief?>(null) }
    val waiting = queuedWithdrawals(queuedCommands)
    val shown = beliefs.orEmpty().filter { containsFolded(voicesShown(it.statement), words) }

    val scroll = androidx.compose.material3.TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            RobbieTopBar("What I know", onBack, scroll) {
                // How the claims hang together lives one step from the list of them.
                androidx.compose.material3.IconButton(onClick = onOpenGraph) {
                    androidx.compose.material3.Icon(
                        painterResource(R.drawable.ic_lucide_share_2),
                        contentDescription = "Belief map",
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = loading && beliefs != null,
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
                        "Everything you have accepted and not taken back. Withdraw what is " +
                            "wrong, outdated or repeated; it is kept and marked, not erased.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }

                item { SpaceFilterChip(filter, onChooseFilter) }

                if (!beliefs.isNullOrEmpty()) {
                    item {
                        OutlinedTextField(
                            value = words,
                            onValueChange = { words = it },
                            placeholder = { Text("Filter what you know") },
                            singleLine = true,
                            shape = RoundedCornerShape(28.dp),
                            leadingIcon = {
                                androidx.compose.material3.Icon(
                                    painterResource(R.drawable.ic_lucide_search),
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                error?.let { item { ErrorBanner(it) } }

                if (beliefs == null && loading) {
                    item {
                        androidx.compose.foundation.layout.Box(
                            Modifier.fillMaxWidth().padding(48.dp),
                            contentAlignment = Alignment.Center,
                        ) { androidx.compose.material3.CircularProgressIndicator() }
                    }
                } else if (beliefs == null) {
                    item {
                        KindEmptyState(
                            NodeShape.ROUNDED_SQUARE, graphColors.claim, R.drawable.ic_lucide_book_open,
                            title = "Not loaded",
                            detail = "This phone could not reach the brain. Pull down to try again.",
                            action = "Try again", onAction = onRefresh,
                        )
                    }
                } else if (beliefs.isEmpty()) {
                    item {
                        KindEmptyState(
                            NodeShape.ROUNDED_SQUARE, graphColors.claim, R.drawable.ic_lucide_quote,
                            title = "Nothing accepted yet",
                            detail = "Claims you accept in Review appear here, and stay until " +
                                "you withdraw them.",
                        )
                    }
                } else if (shown.isEmpty()) {
                    item {
                        KindEmptyState(
                            NodeShape.ROUNDED_SQUARE, graphColors.claim, R.drawable.ic_lucide_search,
                            title = "Nothing matches",
                            detail = "No accepted claim contains \"${words.trim()}\".",
                        )
                    }
                }

                if (shown.isNotEmpty()) {
                    item {
                        ListHeading(
                            if (words.isBlank()) "Believed" else "Matching",
                            if (words.isBlank()) "${shown.size}" else "${shown.size} of ${beliefs.orEmpty().size}",
                        )
                    }
                    items(shown, key = { it.id }) { belief ->
                        BeliefCard(
                            belief = belief,
                            queued = belief.id in waiting,
                            onWithdraw = { withdrawing = belief },
                        )
                    }
                }

                if (truncated) {
                    item {
                        Text(
                            if (missesRecent) {
                                // An older Brain Server ignores the order this app asks for.
                                "Showing 500 of your accepted claims, but not the most recent: " +
                                    "this Brain Server is older than this app. Update it to " +
                                    "see the latest here."
                            } else {
                                "Showing the 500 most recent. Older accepted claims are not " +
                                    "listed here."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }

    withdrawing?.let { belief ->
        WithdrawDialog(
            belief = belief,
            onCancel = { withdrawing = null },
            onConfirm = { reason ->
                withdrawing = null
                onWithdraw(belief, reason)
            },
        )
    }
}

@Composable
private fun BeliefCard(belief: Belief, queued: Boolean, onWithdraw: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(14.dp)) {
            ClaimGlyph(
                if (queued) org.positronicbrain.robbie.core.ClaimStanding.WITHDRAWN else org.positronicbrain.robbie.core.ClaimStanding.HELD,
                Modifier.size(40.dp),
            )
            androidx.compose.foundation.layout.Spacer(Modifier.width(10.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(voicesShown(belief.statement), style = MaterialTheme.typography.bodyLarge)
                SpaceTag(belief.spaceId)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Memory Gold: a person accepted this, the one thing gold means.
                    Pill("Accepted by you", humanAuthorityColor)
                    Text(
                        describe(belief),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (queued) {
                    Text(
                        "Withdrawn — on this phone, waiting to send",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    OutlinedButton(onClick = onWithdraw, modifier = Modifier.heightIn(min = 48.dp)) { Text("Withdraw") }
                }
            }
        }
    }
}

/**
 * The server requires a reason, and it is what a later reader sees next to the withdrawn claim,
 * so it is asked for here rather than filled in. The common ones are one tap away.
 */
@Composable
internal fun WithdrawDialog(
    belief: Belief,
    onCancel: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val reasons = listOf("It was wrong", "It no longer holds", "It is a duplicate")
    var chosen by remember { mutableStateOf(reasons.first()) }
    var other by remember { mutableStateOf("") }
    val otherChosen = chosen == OTHER
    val reason = if (otherChosen) other.trim() else chosen

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Withdraw this claim?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("“${voicesShown(belief.statement)}”", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "It is kept and marked withdrawn. Claims that rested on it are flagged for " +
                        "you to re-read, not withdrawn with it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                (reasons + OTHER).forEach { option ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = chosen == option,
                                onClick = { chosen = option },
                                role = Role.RadioButton,
                            ),
                    ) {
                        RadioButton(selected = chosen == option, onClick = null)
                        Text(option, modifier = Modifier.padding(start = 8.dp))
                    }
                }
                if (otherChosen) {
                    OutlinedTextField(
                        value = other,
                        onValueChange = { other = it },
                        label = { Text("Reason") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(reason) }, enabled = reason.isNotEmpty()) {
                Text("Withdraw")
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

private const val OTHER = "Another reason"

private fun describe(belief: Belief): String = buildList {
    belief.claimType?.let { add(it) }
    belief.sensitivity?.takeIf { it != "internal" }?.let { add(it) }
    belief.acceptedAt?.let { relativeLabel(it).takeIf(String::isNotEmpty) }?.let { add(it) }
}.joinToString(" · ")

/** Claim ids with a withdrawal still on this phone, so it is not offered twice. */
private fun queuedWithdrawals(commands: List<PendingCommand>): Set<String> =
    commands
        .filter { it.state == PendingCommand.STATE_PENDING && it.commandType == "claim.retract" }
        .mapNotNull { it.decidedClaimId() }
        .toSet()
