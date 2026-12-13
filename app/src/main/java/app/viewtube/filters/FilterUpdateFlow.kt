package app.viewtube.filters

import android.app.Activity
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import app.viewtube.R
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Checks for filter/scriptlet updates in the background some time after launch and offers them in
 * a dialog: "Update" applies and rebuilds the engine, "Close" skips this particular update (it is
 * not offered again; a newer one is).
 *
 * @param canShowDialog whether the activity is in a state to show a dialog now (not in PiP or
 *   fullscreen video); if not, the dialog waits for [onResumed].
 * @param onApplied runs on the main thread after the new files were written.
 */
class FilterUpdateFlow(
    private val activity: Activity,
    private val canShowDialog: () -> Boolean,
    private val onApplied: () -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val store = FilterStore(activity)
    private val updater = FilterUpdater(store)
    private val prefs = activity.getSharedPreferences("filter_updates", Context.MODE_PRIVATE)

    private val nm = activity.getSystemService(NotificationManager::class.java)
    private var pending: FilterUpdater.Update? = null
    private var dialog: AlertDialog? = null
    private var started = false
    @Volatile private var checking = false
    private var failures = 0
    /** "Update" was pressed in the notification before the update was known in this process. */
    private var applyWhenFound = false

    init {
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, activity.getString(R.string.filters_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    /**
     * Intents from the update notification: open the dialog, or apply right away. Returns whether
     * the intent was one of them.
     */
    fun handleIntent(intent: Intent?): Boolean {
        when (intent?.getStringExtra(EXTRA)) {
            OPEN -> { main.post(::show); if (pending == null) recheck() }
            APPLY -> {
                val u = pending
                if (u != null) { dialog?.dismiss(); apply(u) } else { applyWhenFound = true; recheck() }
            }
            else -> return false
        }
        return true
    }

    private fun recheck() {
        started = true
        if (!checking) io.execute(::check)
    }

    /** Schedules one check, [delayMs] from now. Call once the page has started loading. */
    fun scheduleCheck(delayMs: Long) {
        if (started) return
        started = true
        // Once a day: a check that found nothing (or an update that was applied or skipped)
        // settles the day. An update that was offered but left unanswered is offered again.
        if (prefs.getString(KEY_DONE_DAY, null) == today()) {
            Log.i(TAG, "already checked today")
            return
        }
        main.postDelayed({ io.execute(::check) }, delayMs)
    }

    private fun today() = java.time.LocalDate.now().toString()

    private fun markDoneToday() = prefs.edit().putString(KEY_DONE_DAY, today()).apply()

    /** The update dialog is on screen. */
    val isShowingDialog get() = dialog != null

    fun onResumed() {
        if (pending != null && dialog == null) main.post(::show)
    }

    fun dispose() {
        main.removeCallbacksAndMessages(null)
        dialog?.dismiss()
        io.shutdownNow()
    }

    private fun check() {
        checking = true
        val update = try {
            updater.check()
        } catch (e: Exception) {
            Log.w(TAG, "update check failed: $e")
            null
        } finally {
            checking = false
        }
        if (update == null && !applyWhenFound && failures++ < MAX_RETRIES) {
            // Network hiccup (DNS, VPN reconnecting): try again a bit later.
            main.postDelayed({ if (!checking) io.execute(::check) }, RETRY_DELAY_MS)
            return
        }
        if (update == null || update.isEmpty) {
            if (update != null) Log.i(TAG, "filters are up to date")
            main.post {
                if (update != null) markDoneToday()
                nm.cancel(NOTIFICATION_ID)
                if (applyWhenFound) {
                    applyWhenFound = false
                    Toast.makeText(activity, if (update == null) R.string.filters_update_failed else R.string.filters_up_to_date, Toast.LENGTH_LONG).show()
                }
            }
            return
        }
        val signature = signature(update)
        main.post {
            if (applyWhenFound) { applyWhenFound = false; apply(update); return@post }
            if (signature == prefs.getString(KEY_SKIPPED, null)) {
                Log.i(TAG, "update was skipped before")
                markDoneToday()
                return@post
            }
            pending = update
            notifyUpdate(update)
            show()
        }
    }

    /** Notification in the shade, so the update is not missed if the app is in the background. */
    private fun notifyUpdate(u: FilterUpdater.Update) {
        val n = Notification.Builder(activity, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(activity.getString(R.string.filters_update_title))
            .setContentText(summary(u))
            .setStyle(Notification.BigTextStyle().bigText(describe(u).substringAfter('\n').trim()))
            .setContentIntent(intent(OPEN, 10))
            .addAction(Notification.Action.Builder(null, activity.getString(R.string.filters_update_apply), intent(APPLY, 11)).build())
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        try { nm.notify(NOTIFICATION_ID, n) } catch (e: SecurityException) { Log.w(TAG, "notify: $e") }
    }

    private fun summary(u: FilterUpdater.Update) =
        (u.lists.map { it.title } + listOfNotNull(u.scriptletsTo?.let { "AdGuard Scriptlets $it" })).joinToString(", ")

    private fun intent(what: String, code: Int) = PendingIntent.getActivity(
        activity, code,
        Intent(activity, activity.javaClass).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(EXTRA, what),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun show() {
        val update = pending ?: return
        if (activity.isFinishing || activity.isDestroyed || dialog != null) return
        if (!canShowDialog()) return // retried from onResumed()

        dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.filters_update_title)
            .setMessage(describe(update))
            .setPositiveButton(R.string.filters_update_apply) { _, _ -> apply(update) }
            .setNegativeButton(R.string.filters_update_skip) { _, _ ->
                prefs.edit().putString(KEY_SKIPPED, signature(update)).apply()
                markDoneToday()
                nm.cancel(NOTIFICATION_ID)
                pending = null
            }
            .setOnDismissListener { dialog = null }
            .create()
        dialog?.setCanceledOnTouchOutside(false) // an explicit choice; Back still closes it for now
        dialog?.show()
    }

    private fun describe(u: FilterUpdater.Update) = buildString {
        append(activity.getString(R.string.filters_update_intro)).append("\n")
        for (l in u.lists) {
            append("\n• ").append(l.title).append(": ")
            append(activity.getString(R.string.filters_update_rules, l.added, l.removed))
        }
        if (u.scriptletsTo != null) {
            append("\n• AdGuard Scriptlets: ").append(u.scriptletsFrom).append(" → ").append(u.scriptletsTo)
        }
    }

    private fun apply(update: FilterUpdater.Update) {
        pending = null
        nm.cancel(NOTIFICATION_ID)
        io.execute {
            val ok = try { updater.apply(update); true } catch (e: Exception) { Log.e(TAG, "apply failed", e); false }
            main.post {
                if (ok) {
                    prefs.edit().remove(KEY_SKIPPED).apply()
                    markDoneToday()
                    onApplied()
                } else {
                    Toast.makeText(activity, R.string.filters_update_failed, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun signature(u: FilterUpdater.Update): String {
        val md = MessageDigest.getInstance("SHA-256")
        u.lists.forEach { md.update(it.file.toByteArray()); md.update(it.text.toByteArray()) }
        md.update((u.scriptletsTo ?: "").toByteArray())
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val TAG = "ViewTube/Filters"
        private const val KEY_SKIPPED = "skipped_signature"
        private const val KEY_DONE_DAY = "done_day"
        private const val CHANNEL = "filter_updates"
        private const val MAX_RETRIES = 2
        private const val RETRY_DELAY_MS = 60_000L
        private const val NOTIFICATION_ID = 2
        private const val EXTRA = "vt_filters"
        private const val OPEN = "open"
        private const val APPLY = "apply"
    }
}
