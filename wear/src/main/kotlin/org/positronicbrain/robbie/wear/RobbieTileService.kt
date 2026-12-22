package org.positronicbrain.robbie.wear

import android.content.Context
import androidx.annotation.OptIn
import androidx.wear.protolayout.expression.ProtoLayoutExperimental
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture

/**
 * Tile with one big Record button (Stop while recording) inside an orbit carrying the three kinds
 * (see DESIGN.md), and one status line below it. The disc, ring and glyph are a raster image per
 * state, drawn by tools/tile-assets.mjs; [TileGeometry] places them.
 *
 * Clicks use a LaunchAction to [MainActivity] (see [QuickActions] for why not the service).
 * A tile cannot tick, so it shows "Recording…" rather than a live timer; the timer is on the
 * app screen the tap opens. Refreshed with [requestRefresh] when recording or the queue changes.
 */
class RobbieTileService : TileService() {

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val recording = RecorderService.recordingState.value.recording
        val pending = (application as WearApp).pendingCount.value
        val layout = buildLayout(this, requestParams, recording, pending)
        val tile = TileBuilders.Tile.Builder()
            .setResourcesVersion(RES_VERSION)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout))
            .build()
        return CallbackToFutureAdapter.getFuture { completer ->
            completer.set(tile)
            "robbie-tile"
        }
    }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest,
    ): ListenableFuture<ResourceBuilders.Resources> {
        val resources = ResourceBuilders.Resources.Builder()
            .setVersion(RES_VERSION)
            .addIdToImageMapping(ORBIT_IDLE, androidRes(R.drawable.tile_orbit_idle))
            .addIdToImageMapping(ORBIT_RECORDING, androidRes(R.drawable.tile_orbit_recording))
            .addIdToImageMapping(ICON_PHONE, androidRes(R.drawable.tile_phone))
            .build()
        return CallbackToFutureAdapter.getFuture { completer ->
            completer.set(resources)
            "robbie-tile-res"
        }
    }

    private fun androidRes(id: Int) = ResourceBuilders.ImageResource.Builder()
        .setAndroidResourceByResId(
            ResourceBuilders.AndroidImageResourceByResId.Builder().setResourceId(id).build(),
        ).build()

    companion object {
        private const val RES_VERSION = "2"
        private const val ORBIT_IDLE = "orbit_idle"
        private const val ORBIT_RECORDING = "orbit_recording"
        private const val ICON_PHONE = "phone"

        // DESIGN.md: Signal White, and a light slate that reads on black.
        private const val TITLE_COLOR = 0xFFF7FAFC.toInt()
        private const val STATUS_COLOR = 0xFFC3CEE3.toInt()

        /** Ask the system to re-render the tile; cheap, safe to call from anywhere. */
        fun requestRefresh(context: Context) {
            runCatching {
                getUpdater(context.applicationContext).requestUpdate(RobbieTileService::class.java)
            }
        }

        private fun gap(height: Float) = LayoutElementBuilders.Spacer.Builder().setHeight(dp(height)).build()

        private fun image(id: String, size: Float) = LayoutElementBuilders.Image.Builder()
            .setResourceId(id)
            .setWidth(dp(size))
            .setHeight(dp(size))
            .build()

        private fun label(value: String, size: Float, color: Int, weight: Int) =
            LayoutElementBuilders.Text.Builder()
                .setText(value)
                .setMaxLines(2)
                .setMultilineAlignment(LayoutElementBuilders.TEXT_ALIGN_CENTER)
                .setFontStyle(
                    LayoutElementBuilders.FontStyle.Builder()
                        .setSize(sp(size))
                        .setWeight(weight)
                        .setColor(argb(color))
                        .build(),
                )
                .build()

        // The medium weight is still marked experimental in ProtoLayout.
        @OptIn(ProtoLayoutExperimental::class)
        private fun buildLayout(
            context: Context,
            request: RequestBuilders.TileRequest,
            recording: Boolean,
            pending: Int,
        ): LayoutElementBuilders.LayoutElement {
            val text = tileText(recording, pending)
            val launch = ActionBuilders.LaunchAction.Builder()
                .setAndroidActivity(
                    ActionBuilders.AndroidActivity.Builder()
                        .setPackageName(context.packageName)
                        .setClassName(MainActivity::class.java.name)
                        .addKeyToExtraMapping(
                            if (recording) QuickActions.EXTRA_STOP_RECORDING else QuickActions.EXTRA_START_RECORDING,
                            ActionBuilders.AndroidBooleanExtra.Builder().setValue(true).build(),
                        )
                        .build(),
                ).build()
            val clickable = ModifiersBuilders.Clickable.Builder()
                .setId(if (recording) "stop" else "record")
                .setOnClick(launch)
                .build()
            val device = request.deviceConfiguration
            val geometry = tileGeometry(device.screenWidthDp, device.fontScale)

            // The whole orbit is the button, not only the disc inside it.
            val orbit = LayoutElementBuilders.Box.Builder()
                .setWidth(dp(geometry.ring))
                .setHeight(dp(geometry.ring))
                .setModifiers(
                    ModifiersBuilders.Modifiers.Builder()
                        .setClickable(clickable)
                        .setSemantics(
                            ModifiersBuilders.Semantics.Builder()
                                .setContentDescription(text.buttonLabel)
                                .build(),
                        )
                        .build(),
                )
                .addContent(image(if (recording) ORBIT_RECORDING else ORBIT_IDLE, geometry.ring))
                .build()

            val status = LayoutElementBuilders.Row.Builder()
                .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            if (!recording && pending > 0) {
                status.addContent(image(ICON_PHONE, 13f))
                status.addContent(LayoutElementBuilders.Spacer.Builder().setWidth(dp(3f)).build())
            }
            status.addContent(
                label(
                    tileStatusLines(text.status, geometry.largeText),
                    geometry.statusSp,
                    if (recording) TITLE_COLOR else STATUS_COLOR,
                    LayoutElementBuilders.FONT_WEIGHT_MEDIUM,
                ),
            )

            val column = LayoutElementBuilders.Column.Builder()
                .setWidth(expand())
                .addContent(gap(geometry.titleTop))
                .addContent(
                    LayoutElementBuilders.Box.Builder()
                        .setHeight(dp(geometry.titleHeight))
                        .addContent(
                            label(text.headline, geometry.titleSp, TITLE_COLOR, LayoutElementBuilders.FONT_WEIGHT_BOLD),
                        )
                        .build(),
                )
                .addContent(orbit)
                .addContent(gap(geometry.statusTop - geometry.ringTop - geometry.ring))
                .addContent(status.build())
                .build()

            return LayoutElementBuilders.Box.Builder()
                .setWidth(expand())
                .setHeight(expand())
                .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_TOP)
                .addContent(column)
                .build()
        }
    }
}
