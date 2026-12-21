package org.positronicbrain.robbie.wear

import android.app.PendingIntent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.MonochromaticImageComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService

/**
 * Mic complication for any watch face that supports one. Tapping launches [MainActivity] with
 * the start extra (a complication tap is a background trigger; see [QuickActions]).
 * Static content, so no update period; it does not reflect the recording state.
 */
class RobbieComplicationService : SuspendingComplicationDataSourceService() {

    private fun tap(): PendingIntent = PendingIntent.getActivity(
        this, 1, QuickActions.startIntent(this), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun build(type: ComplicationType): ComplicationData? {
        val name = PlainComplicationText.Builder(getString(R.string.complication_label)).build()
        val image = MonochromaticImage.Builder(Icon.createWithResource(this, R.drawable.ic_mic)).build()
        return when (type) {
            ComplicationType.MONOCHROMATIC_IMAGE ->
                MonochromaticImageComplicationData.Builder(image, name).setTapAction(tap()).build()
            ComplicationType.SHORT_TEXT ->
                ShortTextComplicationData.Builder(PlainComplicationText.Builder("Rec").build(), name)
                    .setMonochromaticImage(image)
                    .setTapAction(tap())
                    .build()
            else -> null
        }
    }

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? =
        build(request.complicationType)

    override fun getPreviewData(type: ComplicationType): ComplicationData? = build(type)
}
