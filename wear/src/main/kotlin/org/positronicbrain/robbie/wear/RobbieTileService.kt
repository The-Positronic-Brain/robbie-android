package org.positronicbrain.robbie.wear

import android.content.Context
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.material.Button
import androidx.wear.protolayout.material.ButtonColors
import androidx.wear.protolayout.material.Text
import androidx.wear.protolayout.material.Typography
import androidx.wear.protolayout.material.layouts.PrimaryLayout
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture

/**
 * Tile with a big Record button (Stop while recording) and the "N waiting for phone" line.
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
            .addIdToImageMapping(ICON_MIC, androidRes(R.drawable.ic_mic))
            .addIdToImageMapping(ICON_STOP, androidRes(R.drawable.ic_stop))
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
        private const val RES_VERSION = "1"
        private const val ICON_MIC = "mic"
        private const val ICON_STOP = "stop"

        /** Ask the system to re-render the tile; cheap, safe to call from anywhere. */
        fun requestRefresh(context: Context) {
            runCatching {
                getUpdater(context.applicationContext).requestUpdate(RobbieTileService::class.java)
            }
        }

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
            val button = Button.Builder(context, clickable)
                .setContentDescription(text.buttonLabel)
                .setIconContent(if (recording) ICON_STOP else ICON_MIC)
                .setSize(dp(72f))
                .setButtonColors(
                    // The shared palette (DESIGN.md): Synapse Cyan is the action, Recording red only
                    // while the microphone is live. Navy on cyan and white on red for contrast.
                    ButtonColors(
                        argb(if (recording) 0xFFE5484D.toInt() else 0xFF16C7D9.toInt()),
                        argb(if (recording) 0xFFFFFFFF.toInt() else 0xFF0B1638.toInt()),
                    ),
                )
                .build()
            return PrimaryLayout.Builder(request.deviceConfiguration)
                .setPrimaryLabelTextContent(
                    Text.Builder(context, text.headline).setTypography(Typography.TYPOGRAPHY_TITLE3).build(),
                )
                .setContent(button)
                .setSecondaryLabelTextContent(
                    Text.Builder(context, text.status).setTypography(Typography.TYPOGRAPHY_CAPTION2).build(),
                )
                .build()
        }
    }
}
