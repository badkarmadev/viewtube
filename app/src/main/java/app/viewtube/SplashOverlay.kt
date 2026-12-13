package app.viewtube

import android.animation.ObjectAnimator
import android.content.Context
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar

/**
 * Loading screen over the WebView until the first page is up: theme background, the app logo in
 * the middle (same size and place as the Android 12+ system splash, so one turns into the other
 * seamlessly) and a thin loading bar near the bottom.
 */
class SplashOverlay(context: Context, parent: FrameLayout, dark: Boolean) {

    private val main = Handler(Looper.getMainLooper())
    private val dp = context.resources.displayMetrics.density
    private var done = false

    private val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 1000
        isIndeterminate = false
        val radius = 2 * dp
        val track = GradientDrawable().apply { cornerRadius = radius; setColor(if (dark) 0x33FFFFFF else 0x1F000000) }
        val fill = GradientDrawable().apply { cornerRadius = radius; setColor(context.getColor(R.color.logo_red)) }
        progressDrawable = LayerDrawable(arrayOf(track, ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL))).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
        }
    }

    private val view = FrameLayout(context).apply {
        background = ColorDrawable(if (dark) PageTheme.DARK_BG else PageTheme.LIGHT_BG)
        isClickable = true // nothing underneath reacts while loading
        // The system splash draws the icon (108dp canvas) at 288dp when it has no icon plate.
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_launcher_foreground)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, FrameLayout.LayoutParams((288 * dp).toInt(), (288 * dp).toInt(), Gravity.CENTER))
        addView(bar, FrameLayout.LayoutParams((160 * dp).toInt(), (4 * dp).toInt(), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = (72 * dp).toInt()
        })
    }

    init {
        parent.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        // Never stay up for good (slow network, a page that never finishes).
        main.postDelayed(::hide, MAX_SHOWN_MS)
    }

    /** Page load progress 0..100 from WebChromeClient. */
    fun progress(percent: Int) {
        if (done) return
        val target = percent.coerceIn(0, 100) * 10
        if (target <= bar.progress) return
        ObjectAnimator.ofInt(bar, "progress", bar.progress, target).setDuration(250).start()
    }

    /** Fades out; the parent keeps no trace of it. */
    fun hide() {
        if (done) return
        done = true
        main.removeCallbacksAndMessages(null)
        bar.progress = 1000
        view.animate().alpha(0f).setStartDelay(120).setDuration(220).setInterpolator(DecelerateInterpolator())
            .withEndAction { (view.parent as? FrameLayout)?.removeView(view) }
            .start()
    }

    val isShown get() = !done

    companion object {
        private const val MAX_SHOWN_MS = 15_000L
    }
}
