package com.halo.app.ui.toolkit

import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

/**
 * Robolectric can leave a wrap-content dialog with a text field waiting for another
 * layout pass. Give the test window the fixture's bounds before querying semantics.
 * The real dialog still owns the field, its draft, dismissal and click callbacks.
 */
internal fun ComposeContentTestRule.layoutSearchDialog() {
    mainClock.advanceTimeUntil(timeoutMillis = 1_000L) {
        ShadowLooper.idleMainLooper()
        ShadowDialog.getLatestDialog()?.isShowing == true
    }
    val window = checkNotNull(ShadowDialog.getLatestDialog()?.window)
    window.setLayout(MATCH_PARENT, MATCH_PARENT)
}
