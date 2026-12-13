package app.viewtube

import android.app.Activity
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * New versions of the app itself: some time after launch, once a day, asks GitHub for the latest
 * release of the repository. If its tag (`v1.2.0`) is newer than this build, shows a dialog and a
 * notification; "Скачать" opens the release page in the default browser.
 *
 * @param canShowDialog whether a dialog may appear now (not in PiP or fullscreen video, no other
 *   dialog open); if not, it is retried a little later.
 */
class AppUpdateFlow(
    private val activity: Activity,
    private val canShowDialog: () -> Boolean,
) {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val prefs = activity.getSharedPreferences("app_updates", Context.MODE_PRIVATE)
    private val nm = activity.getSystemService(NotificationManager::class.java)
    private var started = false
    private var pending: Release? = null
    private var dialog: AlertDialog? = null

    data class Release(val version: String, val url: String)

    init {
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, activity.getString(R.string.app_update_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    /** One check, [delayMs] from now; at most once a day. */
    fun scheduleCheck(delayMs: Long) {
        if (started) return
        started = true
        if (prefs.getString(KEY_DONE_DAY, null) == today()) {
            Log.i(TAG, "already checked today")
            return
        }
        main.postDelayed({ io.execute(::check) }, delayMs)
    }

    fun onResumed() {
        if (pending != null && dialog == null) main.post(::show)
    }

    fun dispose() {
        main.removeCallbacksAndMessages(null)
        dialog?.dismiss()
        io.shutdownNow()
    }

    private fun check(attempt: Int = 0) {
        val release = try {
            latest()
        } catch (e: Exception) {
            Log.w(TAG, "release check failed: $e")
            if (attempt < MAX_RETRIES) main.postDelayed({ io.execute { check(attempt + 1) } }, RETRY_DELAY_MS)
            return
        }
        main.post {
            markDoneToday()
            if (release == null || !newer(release.version, BuildConfig.VERSION_NAME)) {
                Log.i(TAG, "app is up to date (${BuildConfig.VERSION_NAME}, latest ${release?.version})")
                nm.cancel(NOTIFICATION_ID)
                return@post
            }
            Log.i(TAG, "new version ${release.version}")
            pending = release
            notifyUpdate(release)
            show()
        }
    }

    /** The latest published release (drafts and pre-releases are not "latest" on GitHub). */
    private fun latest(): Release? {
        val c = URL(API).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "ViewTube")
            if (c.responseCode == 404) return null // no release yet
            check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val tag = o.optString("tag_name")
            val url = o.optString("html_url").takeIf { it.startsWith("https://github.com/") } ?: RELEASES
            return Release(tag.removePrefix("v"), url)
        } finally {
            c.disconnect()
        }
    }

    private fun show() {
        val r = pending ?: return
        if (activity.isFinishing || activity.isDestroyed || dialog != null) return
        if (!canShowDialog()) {
            main.postDelayed(::show, 5_000) // another dialog, PiP or fullscreen video: later
            return
        }
        dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.app_update_title)
            .setMessage(activity.getString(R.string.app_update_text, r.version, BuildConfig.VERSION_NAME))
            .setPositiveButton(R.string.app_update_download) { _, _ ->
                pending = null
                nm.cancel(NOTIFICATION_ID)
                open(r.url)
            }
            .setNegativeButton(R.string.app_update_later) { _, _ -> pending = null }
            .setOnDismissListener { dialog = null }
            .create()
        dialog?.setCanceledOnTouchOutside(false)
        dialog?.show()
    }

    private fun notifyUpdate(r: Release) {
        val view = PendingIntent.getActivity(
            activity, 20, browserIntent(r.url),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(activity, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(activity.getString(R.string.app_update_title))
            .setContentText(activity.getString(R.string.app_update_short, r.version))
            .setContentIntent(view)
            .addAction(Notification.Action.Builder(null, activity.getString(R.string.app_update_download), view).build())
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        try { nm.notify(NOTIFICATION_ID, n) } catch (e: SecurityException) { Log.w(TAG, "notify: $e") }
    }

    /** The release page in the user's browser (never in our WebView). */
    private fun open(url: String) {
        try { activity.startActivity(browserIntent(url)) } catch (e: ActivityNotFoundException) { Log.w(TAG, "no browser: $e") }
    }

    private fun browserIntent(url: String) = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        .addCategory(Intent.CATEGORY_BROWSABLE)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun today() = java.time.LocalDate.now().toString()
    private fun markDoneToday() = prefs.edit().putString(KEY_DONE_DAY, today()).apply()

    companion object {
        private const val TAG = "ViewTube/Update"
        const val REPO = "badkarmadev/viewtube"
        const val RELEASES = "https://github.com/$REPO/releases/latest"
        private const val API = "https://api.github.com/repos/$REPO/releases/latest"
        private const val CHANNEL = "app_updates"
        private const val NOTIFICATION_ID = 3
        private const val KEY_DONE_DAY = "done_day"
        private const val MAX_RETRIES = 2
        private const val RETRY_DELAY_MS = 60_000L

        /** "1.2.0" > "1.1.9"; anything that is not dotted numbers is never newer. */
        fun newer(a: String, b: String): Boolean {
            val x = a.split('.').map { it.toIntOrNull() ?: return false }
            val y = b.split('.').map { it.toIntOrNull() ?: return false }
            for (i in 0 until maxOf(x.size, y.size)) {
                val p = x.getOrElse(i) { 0 }
                val q = y.getOrElse(i) { 0 }
                if (p != q) return p > q
            }
            return false
        }
    }
}
