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
import android.graphics.Typeface
import android.util.TypedValue
import android.widget.ImageView
import android.widget.TextView
import android.widget.ProgressBar

/**
 * Loading screen over the WebView until the first page is up, in the YouTube app's manner: it
 * starts as the Android 12+ system splash ends (theme background, the big logo in the middle, so
 * one turns into the other seamlessly), then the logo shrinks and moves left while the app name
 * slides out to its right, level with it; the version sits over the thin loading bar near the bottom.
 */
class SplashOverlay(context: Context, parent: FrameLayout, dark: Boolean) {

    private val main = Handler(Looper.getMainLooper())
    private val dp = context.resources.displayMetrics.density
    private var done = false
    private val fg = if (dark) 0xFFFFFFFF.toInt() else 0xFF0F0F0F.toInt()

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

    // The system splash draws the icon (108dp canvas) at 288dp when it has no icon plate; the logo
    // itself takes 58 x 53 of the 108 units, centred.
    private val logo = ImageView(context).apply {
        setImageResource(R.drawable.ic_launcher_foreground)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private val name = TextView(context).apply {
        text = context.getString(R.string.app_name)
        setTextColor(fg)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        letterSpacing = -0.02f
        includeFontPadding = false
        alpha = 0f
    }

    private val version = TextView(context).apply {
        text = BuildConfig.VERSION_NAME
        setTextColor(fg)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        includeFontPadding = false
        alpha = 0f
    }

    private val view = FrameLayout(context).apply {
        background = ColorDrawable(if (dark) PageTheme.DARK_BG else PageTheme.LIGHT_BG)
        isClickable = true // nothing underneath reacts while loading
        addView(logo, FrameLayout.LayoutParams((288 * dp).toInt(), (288 * dp).toInt(), Gravity.CENTER))
        addView(name, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        addView(version, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = (88 * dp).toInt() })
        addView(bar, FrameLayout.LayoutParams((160 * dp).toInt(), (4 * dp).toInt(), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = (72 * dp).toInt()
        })
    }

    /** Big logo → small logo on the left, the name to its right; the pair is centred. */
    private fun animateIn() {
        if (done) return
        val scale = 0.36f
        val logoW = 288 * dp * 58f / 108f * scale // the logo's visible width once small
        val gap = 10 * dp
        val groupW = logoW + gap + name.width
        val left = -groupW / 2 // relative to the centre
        val logoX = left + logoW / 2
        val nameX = left + logoW + gap + name.width / 2f
        val interp = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
        logo.animate().scaleX(scale).scaleY(scale).translationX(logoX).setDuration(520).setInterpolator(interp).start()
        name.translationX = nameX - 32 * dp
        name.animate().alpha(1f).translationX(nameX).setStartDelay(160).setDuration(460).setInterpolator(interp).start()
        version.animate().alpha(0.55f).setStartDelay(240).setDuration(460).start()
    }

    init {
        parent.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        // Never stay up for good (slow network, a page that never finishes).
        main.postDelayed(::hide, MAX_SHOWN_MS)
        // Once laid out (widths known) and shown for a moment as the system splash left it.
        view.post { main.postDelayed(::animateIn, 250) }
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
