package org.positronicbrain.robbie.wear

/** `m:ss`, or `h:mm:ss` past an hour. */
fun formatElapsed(ms: Long): String {
    val total = (ms.coerceAtLeast(0) / 1000)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** What the small status line says about recordings not yet on the phone. */
fun pendingLine(pending: Int): String = when (pending) {
    0 -> "All sent to phone"
    1 -> "1 waiting for phone"
    else -> "$pending waiting for phone"
}

/** Copy shown by the tile for a given recorder state; pure so it can be unit-tested. */
data class TileText(val headline: String, val buttonLabel: String, val status: String)

/** While recording the queue is not shown: the one thing to say is how to stop. */
fun tileText(recording: Boolean, pending: Int): TileText = if (recording) {
    TileText(headline = "Robbie", buttonLabel = "Stop", status = "Recording… tap to stop")
} else {
    TileText(
        headline = "Robbie",
        buttonLabel = "Record",
        status = if (pending == 0) "Tap to record" else pendingLine(pending),
    )
}

/**
 * [status] as the tile draws it. The break is chosen here, not left to text wrapping, so that
 * every line stays inside the round screen.
 */
fun tileStatusLines(status: String, large: Boolean): String = when {
    "… " in status -> status.replaceFirst("… ", "…\n")
    large -> status.replaceFirst(" for ", "\nfor ")
    else -> status
}
