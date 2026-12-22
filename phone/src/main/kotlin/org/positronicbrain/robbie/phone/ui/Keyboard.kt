package org.positronicbrain.robbie.phone.ui

import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity

/**
 * The window every screen is drawn in: it ends where the keyboard begins.
 *
 * From Android 15 the app is drawn edge to edge and `adjustResize` no longer shrinks it, so
 * this is what keeps the line being typed in view. The inset is consumed here: nothing inside
 * adds it, or the navigation bar under it, a second time.
 */
@Composable
fun AboveKeyboard(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding()) { content() }
}

/** Too little height, counted in lines of text, to hold anything fixed above or below a field. */
fun cramped(screenHeightDp: Float, keyboardDp: Float, fontScale: Float): Boolean =
    (screenHeightDp - keyboardDp) / fontScale.coerceAtLeast(1f) < 420f

/** The height left between the top bar and the keyboard, never less than one field. */
fun fieldRoom(screenHeightDp: Float, keyboardDp: Float, statusBarDp: Float): Float =
    (screenHeightDp - keyboardDp - statusBarDp - TOP_BAR_DP).coerceAtLeast(MIN_FIELD_DP)

private const val TOP_BAR_DP = 64f
private const val MIN_FIELD_DP = 56f

/**
 * For a field of several lines, where there is little room: no taller than what can be seen,
 * so it scrolls inside itself and follows the cursor. A field taller than the space above the
 * keyboard lets the cursor run on underneath it.
 */
@Composable
fun Modifier.fitAboveKeyboard(): Modifier {
    val density = LocalDensity.current
    val keyboard = WindowInsets.ime.getBottom(density) / density.density
    val status = WindowInsets.statusBars.getTop(density) / density.density
    if (keyboard == 0f || !isCramped()) return this
    return heightIn(max = fieldRoom(LocalConfiguration.current.screenHeightDp.toFloat(), keyboard, status).dp)
}

@Composable
fun isCramped(): Boolean {
    val density = LocalDensity.current
    val keyboard = WindowInsets.ime.getBottom(density) / density.density
    return cramped(LocalConfiguration.current.screenHeightDp.toFloat(), keyboard, density.fontScale)
}
