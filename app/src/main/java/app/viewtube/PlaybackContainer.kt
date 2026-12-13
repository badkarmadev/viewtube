package app.viewtube

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.widget.FrameLayout

/**
 * Root of the activity. Chromium pauses a video as soon as the window showing it turns invisible
 * (screen locked, app in the background). While [keepVisible] says so, the views inside - the
 * WebView and, in fullscreen, the video view WebView hands out - are told the window is still
 * visible, so playback goes on with the system media controls.
 */
@SuppressLint("ViewConstructor")
class PlaybackContainer(context: Context, private val keepVisible: () -> Boolean) : FrameLayout(context) {

    /** Whether the children were last told the window is visible. */
    var childrenVisible = true
        private set

    override fun dispatchWindowVisibilityChanged(visibility: Int) {
        val v = if (visibility != View.VISIBLE && keepVisible()) View.VISIBLE else visibility
        childrenVisible = v == View.VISIBLE
        super.dispatchWindowVisibilityChanged(v)
    }

    /** Tells the children the window is visible again (playback resumed from the notification). */
    fun forceVisible() {
        if (!childrenVisible) super.dispatchWindowVisibilityChanged(View.VISIBLE).also { childrenVisible = true }
    }
}
