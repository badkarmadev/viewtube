package app.viewtube.media

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log

/**
 * Foreground service of type mediaPlayback: keeps the process (and the WebView playing in it)
 * alive while the app is in the background. It only shows the notification it is handed.
 */
class MediaPlaybackService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = notification
        if (n == null) { stopSelf(); return START_NOT_STICKY }
        goForeground(n)
        return START_NOT_STICKY
    }

    private fun goForeground(n: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(notificationId, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(notificationId, n)
            }
        } catch (e: Exception) {
            Log.w(TAG, "startForeground: $e")
            stopSelf()
        }
    }

    companion object {
        private const val TAG = "ViewTube/Media"
        private var instance: MediaPlaybackService? = null
        private var notification: Notification? = null
        private var notificationId = MediaControls.NOTIFICATION_ID

        /** Shows [n] as the foreground notification, starting the service if needed. */
        fun show(context: Context, id: Int, n: Notification) {
            notification = n
            notificationId = id
            val running = instance
            if (running != null) { running.goForeground(n); return }
            try {
                context.startForegroundService(Intent(context, MediaPlaybackService::class.java))
            } catch (e: Exception) {
                // Android 12+ refuses to start it from the background without an exemption.
                Log.w(TAG, "cannot start playback service: $e")
            }
        }

        /** Leaves the foreground state but keeps the notification (paused playback). */
        fun detach(context: Context) {
            notification = null
            instance?.let {
                it.stopForeground(STOP_FOREGROUND_DETACH)
                it.stopSelf()
            }
        }

        fun stop(context: Context) {
            notification = null
            instance?.let {
                it.stopForeground(STOP_FOREGROUND_REMOVE)
                it.stopSelf()
            }
        }
    }
}
