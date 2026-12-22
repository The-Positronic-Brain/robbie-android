package org.positronicbrain.robbie.wear

/**
 * Where the tile's three elements go on a round screen, in dp from the top (sizes of text in sp).
 * Pure so it can be unit-tested. tools/tile-assets.mjs mirrors it for the picker preview:
 * change both together.
 */
data class TileGeometry(
    /** The font scale the layout honours: the system's, capped so the text stays on the face. */
    val fontScale: Float,
    val largeText: Boolean,
    /** Side of the square holding the orbit ring; the disc is 82/112 of it. */
    val ring: Float,
    val ringTop: Float,
    val titleHeight: Float,
    val titleSp: Float,
    val statusTop: Float,
    val statusSp: Float,
) {
    val titleTop: Float get() = ringTop - titleHeight
    val disc: Float get() = ring * 82f / 112f
}

/** [systemFontScale] is 0 or less when the renderer does not report one. */
fun tileGeometry(screenDp: Int, systemFontScale: Float): TileGeometry {
    val system = if (systemFontScale > 0f) systemFontScale else 1f
    val scale = system.coerceIn(0.8f, MAX_FONT_SCALE)
    val large = scale > 1.1f
    val ring = (screenDp * if (large) 0.53f else 0.585f).coerceIn(110f, 134f)
    val ringTop = screenDp * (if (large) 0.45f else 0.465f) - ring / 2
    // sp values are multiplied by the system scale when drawn; this undoes what exceeds the cap.
    val cap = scale.coerceAtMost(system) / system
    return TileGeometry(
        fontScale = scale,
        largeText = large,
        ring = ring,
        ringTop = ringTop,
        titleHeight = TITLE_SP * 1.25f * scale,
        titleSp = TITLE_SP * cap,
        statusTop = ringTop + ring + if (large) 0f else 2f,
        statusSp = (if (screenDp < 210) 12f else 13f) * cap,
    )
}

private const val TITLE_SP = 14f
private const val MAX_FONT_SCALE = 1.3f
