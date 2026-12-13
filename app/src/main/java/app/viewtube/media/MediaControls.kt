package app.viewtube.media

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import app.viewtube.MainActivity
import app.viewtube.R
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * System media controls for the video playing in the WebView: a [MediaSession] (lock screen,
 * notification shade, Bluetooth/headset buttons) and a MediaStyle notification, kept alive by
 * [MediaPlaybackService] while a video plays.
 *
 * @param onCommand play / pause / next / prev / seek (with position in ms) / stop, on the main thread.
 */
class MediaControls(private val context: Context, private val onCommand: (String, Long) -> Unit) {

    data class State(
        val id: String,
        val title: String,
        val author: String,
        val durationMs: Long,
        val positionMs: Long,
        val playing: Boolean,
    )

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val nm = context.getSystemService(NotificationManager::class.java)
    private val session = MediaSession(context, "ViewTube")
    private var state: State? = null
    private var artId: String? = null
    private var art: Bitmap? = null
    private var released = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            val cmd = intent.getStringExtra(EXTRA_CMD) ?: return
            if (cmd == "dismiss") { onCommand("pause", 0); clear(); return }
            onCommand(cmd, 0)
        }
    }

    init {
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.media_channel), NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            },
        )
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() = onCommand("play", 0)
            override fun onPause() = onCommand("pause", 0)
            override fun onStop() = onCommand("pause", 0)
            override fun onSkipToNext() = onCommand("next", 0)
            override fun onSkipToPrevious() = onCommand("prev", 0)
            override fun onSeekTo(pos: Long) = onCommand("seek", pos)
        })
        session.setSessionActivity(openApp())
        ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /** New state from the page; `null` when no video is open. */
    fun update(s: State?) {
        if (released) return
        if (s == null || s.id.isEmpty()) {
            if (state != null && state?.playing == true) Log.d(TAG, "video closed")
            clear()
            return
        }
        val before = state
        state = s
        if (s.id != artId) loadArt(s.id)
        if (before == null || before.id != s.id || before.title != s.title || before.durationMs != s.durationMs) {
            session.setMetadata(metadata(s))
        }
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP,
                )
                .setState(
                    if (s.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    s.positionMs, if (s.playing) 1f else 0f, SystemClock.elapsedRealtime(),
                )
                .build(),
        )
        // The notification appears with the first playback and then follows play / pause.
        if (!session.isActive && !s.playing) return
        session.isActive = true
        publish()
    }

    /** Removes the notification and deactivates the session (video closed or dismissed). */
    fun clear() {
        state = null
        if (session.isActive) session.isActive = false
        MediaPlaybackService.stop(context)
        nm.cancel(NOTIFICATION_ID)
    }

    fun release() {
        if (released) return
        clear()
        released = true
        try { context.unregisterReceiver(receiver) } catch (_: IllegalArgumentException) {}
        session.release()
        io.shutdownNow()
    }

    private fun publish() {
        val s = state ?: return
        val n = notification(s)
        if (s.playing) {
            // Foreground while playing: playback goes on with the app in the background.
            MediaPlaybackService.show(context, NOTIFICATION_ID, n)
        } else {
            // Paused: an ordinary notification the user can swipe away.
            MediaPlaybackService.detach(context)
            nm.notify(NOTIFICATION_ID, n)
        }
    }

    private fun metadata(s: State) = MediaMetadata.Builder()
        .putString(MediaMetadata.METADATA_KEY_TITLE, s.title)
        .putString(MediaMetadata.METADATA_KEY_ARTIST, s.author)
        .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, s.id)
        .putLong(MediaMetadata.METADATA_KEY_DURATION, s.durationMs)
        .apply { if (art != null && artId == s.id) putBitmap(MediaMetadata.METADATA_KEY_ART, art) }
        .build()

    private fun notification(s: State): Notification {
        val playPause = if (s.playing) {
            action(R.drawable.ic_pip_pause, R.string.pip_pause, "pause")
        } else {
            action(R.drawable.ic_pip_play, R.string.pip_play, "play")
        }
        return Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(s.title)
            .setContentText(s.author)
            .setLargeIcon(if (artId == s.id) art else null)
            .setContentIntent(openApp())
            .setDeleteIntent(broadcast("dismiss", 9))
            .setOngoing(s.playing)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .addAction(action(R.drawable.ic_media_prev, R.string.media_prev, "prev"))
            .addAction(playPause)
            .addAction(action(R.drawable.ic_media_next, R.string.media_next, "next"))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    private fun action(icon: Int, title: Int, cmd: String) =
        Notification.Action.Builder(Icon.createWithResource(context, icon), context.getString(title), broadcast(cmd, cmd.hashCode()))
            .build()

    private fun broadcast(cmd: String, code: Int) = PendingIntent.getBroadcast(
        context, code, Intent(ACTION).setPackage(context.packageName).putExtra(EXTRA_CMD, cmd),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun openApp() = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Video thumbnail from i.ytimg.com (the id is checked to be a YouTube video id). */
    private fun loadArt(id: String) {
        artId = id
        art = null
        if (!Regex("[A-Za-z0-9_-]{11}").matches(id)) return
        io.execute {
            val bmp = try {
                val c = URL("https://i.ytimg.com/vi/$id/hqdefault.jpg").openConnection() as HttpURLConnection
                c.connectTimeout = 10_000
                c.readTimeout = 15_000
                try { c.inputStream.use { BitmapFactory.decodeStream(it) } } finally { c.disconnect() }
            } catch (e: Exception) { null } ?: return@execute
            main.post {
                if (released || artId != id) return@post
                art = bmp
                state?.let { session.setMetadata(metadata(it)); if (session.isActive) publish() }
            }
        }
    }

    companion object {
        private const val TAG = "ViewTube/Media"
        private const val CHANNEL = "playback"
        private const val ACTION = "app.viewtube.MEDIA"
        private const val EXTRA_CMD = "cmd"
        const val NOTIFICATION_ID = 1
    }
}
