package com.antinomylabs.emptiness

import android.content.res.Configuration
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.LinearLayout
import androidx.drawerlayout.widget.DrawerLayout

/**
 * Where the sidebar is. On a phone it comes over the conversation from the side. On a tablet, or a phone that unfolds,
 * it is beside the conversation, and the button at the top shows and hides it.
 */
class Side(private val root: DrawerLayout, private val row: LinearLayout, private val panel: View) {
    var isBeside = false
        private set

    private val width = panel.resources.getDimensionPixelSize(R.dimen.sidebar)

    /** For the window as it is now. Its size changes when the phone is turned or unfolded, or shares the screen. */
    fun fit(window: Configuration) {
        val beside = window.screenWidthDp >= WIDE_DP && window.smallestScreenWidthDp >= TABLET_DP
        if (beside == isBeside && panel.parent != null) return
        isBeside = beside
        // While it is open, nothing else can be read aloud, and the way back leads to it.
        if (panel.parent === root) root.closeDrawer(panel, false)
        (panel.parent as ViewGroup?)?.removeView(panel)
        panel.visibility = View.VISIBLE
        if (beside) {
            row.addView(panel, 0, LinearLayout.LayoutParams(width, MATCH_PARENT))
            panel.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES // it was not while it was closed
        } else {
            root.addView(panel, DrawerLayout.LayoutParams(width, MATCH_PARENT, Gravity.START))
        }
    }

    val isOpen get() = if (isBeside) panel.visibility == View.VISIBLE else root.isDrawerOpen(Gravity.START)

    /** Beside the conversation it is hidden by the same button, which on a phone opens it. */
    fun openOrHide() = when {
        !isBeside -> root.openDrawer(Gravity.START)
        isOpen -> panel.visibility = View.GONE
        else -> panel.visibility = View.VISIBLE
    }

    private companion object {
        /** The conversation keeps 410dp, more than a phone gives it. */
        const val WIDE_DP = 720
        const val TABLET_DP = 600
    }
}
