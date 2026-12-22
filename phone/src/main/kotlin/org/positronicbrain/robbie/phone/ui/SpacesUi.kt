@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package org.positronicbrain.robbie.phone.ui

import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.positronicbrain.robbie.core.Space
import org.positronicbrain.robbie.core.isPersonal
import org.positronicbrain.robbie.core.label
import org.positronicbrain.robbie.core.offersDestinationChoice
import org.positronicbrain.robbie.core.showsSpaces
import org.positronicbrain.robbie.core.writable
import org.positronicbrain.robbie.phone.R

/** The signed-in person's spaces, so a row can say where it lives without each screen passing it. */
val LocalSpaces = compositionLocalOf<List<Space>> { emptyList() }

/** One naming and one icon for a space, everywhere: a lock for private, people for shared. */
private fun spaceIcon(space: Space): Int =
    if (space.isPersonal) R.drawable.ic_lucide_lock else R.drawable.ic_lucide_users

internal fun audience(space: Space): String = if (space.isPersonal) "Only you" else "Shared"

/**
 * Where the next capture goes, always in sight. Nothing at all while there is only one place it
 * could go. With [locked] set it names a capture already under way, which cannot be redirected.
 */
@Composable
fun DestinationChip(
    destination: Space?,
    onChoose: (String) -> Unit,
    modifier: Modifier = Modifier,
    locked: Boolean = false,
) {
    val spaces = LocalSpaces.current
    if (!offersDestinationChoice(spaces)) return
    var open by remember { mutableStateOf(false) }
    val words = destination?.let { "${it.label} · ${audience(it)}" }
    SpaceChip(
        icon = destination?.let(::spaceIcon),
        label = destination?.let { "Save to ${it.label}" } ?: if (locked) "Choose where afterwards" else "Choose where to save",
        // On its own line, so that a long name never pushes "Shared" out of sight.
        detail = destination?.let(::audience),
        description = when {
            words == null && locked -> "Recording. It stays on this phone until you choose where to save it"
            words == null -> "Nowhere chosen yet. Tap to choose"
            locked -> "Recording into $words"
            else -> "Saving to $words. Tap to change"
        },
        enabled = !locked,
        onClick = { open = true },
        modifier = modifier,
    )
    if (open && !locked) {
        SpaceSheet(
            title = "Save to",
            options = spaces.writable(),
            selected = destination?.id,
            allLabel = null,
            onPick = { id -> id?.let(onChoose); open = false },
            onDismiss = { open = false },
        )
    }
}

/** How many people speak, said before, during or instead of looking for it afterwards. */
@Composable
fun VoicesChip(several: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        checked = several,
        onCheckedChange = onChange,
        shape = RoundedCornerShape(24.dp),
        color = if (several) scheme.primary else scheme.surface,
        contentColor = if (several) scheme.onPrimary else scheme.onSurface,
        border = BorderStroke(1.dp, if (several) scheme.primary else scheme.outline),
        modifier = modifier.heightIn(min = 48.dp).semantics {
            role = Role.Switch
            contentDescription = "Several people speaking"
        },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp).clearAndSetSemantics { },
        ) {
            Icon(
                painterResource(if (several) R.drawable.ic_lucide_users else R.drawable.ic_lucide_user),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(if (several) "Several voices" else "One voice", style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** For an item held back because nothing said where it should go. */
@Composable
fun ChooseSpaceButton(onChoose: (String) -> Unit) {
    val spaces = LocalSpaces.current
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Choose where") }
    if (open) {
        SpaceSheet(
            title = "Send this to",
            options = spaces.writable(),
            selected = null,
            allLabel = null,
            onPick = { id -> id?.let(onChoose); open = false },
            onDismiss = { open = false },
        )
    }
}

/** "All" or one space, for looking. It never changes where a capture goes. */
@Composable
fun SpaceFilterChip(
    filter: String?,
    onChoose: (String?) -> Unit,
    modifier: Modifier = Modifier,
    /** Drawn as the other filter chips are, for a row that has some. */
    amongChips: Boolean = false,
) {
    val spaces = LocalSpaces.current
    if (!showsSpaces(spaces)) return
    var open by remember { mutableStateOf(false) }
    val chosen = spaces.firstOrNull { it.id == filter }
    val words = chosen?.label ?: ALL_SPACES
    val description = "Showing $words. Tap to change"
    if (amongChips) {
        FilterChip(
            selected = chosen != null,
            onClick = { open = true },
            label = {
                Text(words, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.clearAndSetSemantics { })
            },
            leadingIcon = chosen?.let {
                { Icon(painterResource(spaceIcon(it)), contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
            },
            modifier = modifier.semantics { contentDescription = description },
        )
    } else {
        SpaceChip(
            icon = chosen?.let(::spaceIcon),
            label = words,
            description = description,
            enabled = true,
            onClick = { open = true },
            modifier = modifier,
        )
    }
    if (open) {
        SpaceSheet(
            title = "Show",
            options = spaces,
            selected = chosen?.id,
            allLabel = ALL_SPACES,
            onPick = { onChoose(it); open = false },
            onDismiss = { open = false },
        )
    }
}

/** The small label on a row; absent while there is only one space. */
@Composable
fun SpaceTag(spaceId: String?, modifier: Modifier = Modifier) {
    val spaces = LocalSpaces.current
    if (!showsSpaces(spaces)) return
    val space = spaces.firstOrNull { it.id == spaceId } ?: return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.clearAndSetSemantics {
            contentDescription = "In ${space.label}, ${audience(space)}"
        },
    ) {
        Icon(
            painterResource(spaceIcon(space)),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            space.label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private const val ALL_SPACES = "All organizations"

@Composable
private fun SpaceChip(
    icon: Int?,
    label: String,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
    detail: String? = null,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier.heightIn(min = 48.dp).semantics {
            contentDescription = description
            role = Role.Button
        },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp).clearAndSetSemantics { },
        ) {
            if (icon != null) {
                Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
            }
            Column(Modifier.weight(1f, fill = false).padding(vertical = 6.dp)) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = if (detail == null) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                detail?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SpaceSheet(
    title: String,
    options: List<Space>,
    selected: String?,
    allLabel: String?,
    onPick: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 8.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { heading() },
            )
            if (allLabel != null) SheetRow(null, allLabel, null, selected == null) { onPick(null) }
            options.forEach { space ->
                SheetRow(spaceIcon(space), space.label, audience(space), selected == space.id) { onPick(space.id) }
            }
            Text(
                "Organizations are created and managed in the web app.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun SheetRow(icon: Int?, name: String, detail: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        if (icon != null) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(22.dp))
        } else {
            Spacer(Modifier.width(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            detail?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (selected) {
            Icon(
                painterResource(R.drawable.ic_lucide_check),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
