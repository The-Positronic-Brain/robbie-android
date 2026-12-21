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

fun tileText(recording: Boolean, pending: Int): TileText = if (recording) {
    TileText(headline = "Recording…", buttonLabel = "Stop", status = pendingLine(pending))
} else {
    TileText(headline = "Robbie", buttonLabel = "Record", status = pendingLine(pending))
}
