package org.positronicbrain.robbie.wear

import android.content.Context
import android.content.Intent

/**
 * Quick-access entry points (tile, complication, "Robbie: record" launcher entry) all funnel
 * into [MainActivity] with one of these extras.
 *
 * Why an Activity and not a direct service call: from Android 14 a `microphone` foreground
 * service may only be started while the app is in a state that grants "while-in-use"
 * permission (a visible activity, for instance). A tile click or a complication tap runs in the
 * background, so starting [RecorderService] from there would throw
 * ForegroundServiceStartNotAllowedException. Both surfaces therefore launch an activity (the
 * documented pattern: LaunchAction for tiles, PendingIntent.getActivity for complications),
 * and the activity starts the service while it is in the foreground.
 */
object QuickActions {
    const val EXTRA_START_RECORDING = "start_recording"
    const val EXTRA_STOP_RECORDING = "stop_recording"

    fun startIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java)
            .putExtra(EXTRA_START_RECORDING, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
}
