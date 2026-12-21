package org.positronicbrain.robbie.wear

import android.app.Activity
import android.os.Bundle

/**
 * Launcher entry "Robbie: record". Samsung's "Customize keys" lets the user map a Home-key
 * double press to any launcher app; mapping it here starts a recording at once, while the plain
 * "Robbie" entry only opens the screen. Has no UI: it forwards to [MainActivity] (which starts
 * the foreground service while visible) and finishes. Idempotent: if already recording,
 * MainActivity just shows the running timer.
 */
class QuickRecordActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(QuickActions.startIntent(this))
        finish()
    }
}
