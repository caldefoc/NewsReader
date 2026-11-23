package com.newsreader.ui

import android.app.Activity
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import kotlin.math.max

/**
 * Draws the activity behind the system bars and gives the document back the space it still needs.
 *
 * From API 35 the window is edge-to-edge whether or not the app asks for it, so every screen has to
 * consume the insets itself instead of relying on the platform to inset the content. The app bar
 * keeps the status-bar/cutout height as top padding so its primary colour fills that strip, while
 * the root reserves the navigation-bar or IME height at the bottom so lists, the reader and the FAB
 * stay reachable. IME height wins when the keyboard is open; it covers the navigation bar anyway.
 *
 * @param rootId the activity's outermost view, whose side and bottom padding carry the insets.
 * @param appBarId the toolbar container that should sit below the status bar and display cutout.
 */
internal fun Activity.applyEdgeToEdge(rootId: Int, appBarId: Int) {
    WindowCompat.setDecorFitsSystemWindows(window, false)

    val root = findViewById<View>(rootId)
    val appBar = findViewById<View>(appBarId)

    // Keep any padding the layout declares; the listener adds the system insets on top of it.
    val rootLeft = root.paddingLeft
    val rootTop = root.paddingTop
    val rootRight = root.paddingRight
    val rootBottom = root.paddingBottom
    val appBarTop = appBar.paddingTop

    ViewCompat.setOnApplyWindowInsetsListener(root) { view, windowInsets ->
        val bars = windowInsets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        val ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime())
        view.updatePadding(
            left = rootLeft + bars.left,
            top = rootTop,
            right = rootRight + bars.right,
            bottom = rootBottom + max(bars.bottom, ime.bottom)
        )
        appBar.updatePadding(top = appBarTop + bars.top)
        windowInsets
    }
    ViewCompat.requestApplyInsets(root)
}
