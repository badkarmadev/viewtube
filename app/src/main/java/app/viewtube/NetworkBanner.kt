package app.viewtube

import android.content.Context
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView

/**
 * A strip at the bottom of the window, like the YouTube app's: red "No connection" while offline,
 * green "Back online" for a moment once the connection returns.
 *
 * @param onRestored called on the main thread when the connection comes back after a loss.
 */
class NetworkBanner(
    private val context: Context,
    parent: FrameLayout,
    private val onRestored: () -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val view = TextView(context).apply {
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        gravity = Gravity.CENTER
        val pad = (6 * resources.displayMetrics.density).toInt()
        setPadding(pad * 2, pad, pad * 2, pad)
        visibility = View.GONE
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }

    private var online = true
    /** The system reports a network, but the page could not reach YouTube (DNS, VPN, captive portal). */
    private var pageFailed = false
    private var wasOffline = false
    private val hide = Runnable { slide(false) }

    /** Set while the video is fullscreen or in PiP: the strip stays out of the picture. */
    var suppressed = false
        set(value) { field = value; render() }

    init {
        parent.addView(view, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM,
        ))
    }

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            update(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
        }
        override fun onLost(network: Network) { update(false) }
        override fun onUnavailable() { update(false) }
    }

    fun start() {
        online = currentlyOnline()
        if (!online) { wasOffline = true; render() }
        cm.registerDefaultNetworkCallback(callback)
    }

    fun stop() {
        try { cm.unregisterNetworkCallback(callback) } catch (_: IllegalArgumentException) {}
        main.removeCallbacksAndMessages(null)
    }

    /** Top-level page load failed with a network error: show the strip until a page loads. */
    fun reportPageFailure() {
        if (pageFailed) return
        pageFailed = true
        wasOffline = true
        render()
    }

    /** A page loaded: clears [reportPageFailure]. */
    fun reportPageOk() {
        if (!pageFailed) return
        pageFailed = false
        render()
        if (online) wasOffline = false
    }

    private fun currentlyOnline(): Boolean {
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun update(nowOnline: Boolean) { main.post {
        // A network switch (Wi-Fi -> mobile) reports a loss of the old one first: re-check.
        val state = if (!nowOnline) currentlyOnline() else true
        if (state == online) return@post
        online = state
        if (!online) wasOffline = true
        render()
        if (online && wasOffline) { wasOffline = false; onRestored() }
    } }

    private fun render() {
        main.removeCallbacks(hide)
        if (online && !pageFailed) {
            if (view.visibility != View.VISIBLE) return
            view.setBackgroundColor(GREEN)
            view.setText(R.string.network_restored)
            main.postDelayed(hide, 2500)
        } else {
            view.setBackgroundColor(RED)
            view.setText(R.string.network_lost)
            if (suppressed) view.visibility = View.GONE else slide(true)
        }
    }

    private fun slide(show: Boolean) {
        view.animate().cancel()
        if (show) {
            if (view.visibility == View.VISIBLE) return
            view.visibility = View.VISIBLE
            view.post {
                view.translationY = view.height.toFloat()
                view.animate().translationY(0f).setDuration(200).start()
            }
        } else if (view.visibility == View.VISIBLE) {
            view.animate().translationY(view.height.toFloat()).setDuration(200)
                .withEndAction { view.visibility = View.GONE }.start()
        }
    }

    companion object {
        private val RED = Color.parseColor("#D32F2F")
        private val GREEN = Color.parseColor("#2E7D32")
    }
}
