package app.viewtube.vot

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import app.viewtube.AppUpdateFlow
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Voice Over Translation without waiting for a ViewTube release.
 *
 * Once a day (some time after launch) the latest release of ilyhalight/voice-over-translation is
 * looked up on GitHub; if it is newer than the script in use, its `vot.user.js` asset is
 * downloaded, checked (a userscript of that version, for youtube.com, of a sane size) and saved.
 * It is used from the next launch: the page script is installed when the WebView is set up.
 *
 * The page reports whether VOT came up ([onHealth]: its bar appeared on a video page, or its
 * start threw). A downloaded version that fails is dropped and remembered as bad, and the
 * version bundled with the app is used again; ViewTube's own parts around VOT (header button,
 * bar position) step aside by themselves when VOT's markup changes.
 */
class VotUpdater(private val context: Context) {

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val prefs = context.getSharedPreferences("vot", Context.MODE_PRIVATE)
    private val dir = File(context.filesDir, "vot")
    private val file = File(dir, "vot.user.js")
    private var started = false

    /** The script to run and its version: a working downloaded one if newer, else the bundled one. */
    fun script(): Pair<String, String> {
        val bundled = context.assets.open(ASSET).bufferedReader().use { it.readText() }
        val bundledVersion = versionOf(bundled) ?: "0"
        val stored = prefs.getString(KEY_VERSION, null)
        if (stored != null && file.isFile && AppUpdateFlow.newer(stored, bundledVersion)) {
            try {
                val text = file.readText()
                if (versionOf(text) == stored) return text to stored
            } catch (e: Exception) {
                Log.w(TAG, "stored VOT unreadable: $e")
            }
        }
        return bundled to bundledVersion
    }

    /** True once, the first launch that runs a newly downloaded version (for a short notice). */
    fun takeJustUpdated(version: String): Boolean {
        if (prefs.getString(KEY_ANNOUNCED, null) == version || prefs.getString(KEY_VERSION, null) != version) return false
        prefs.edit().putString(KEY_ANNOUNCED, version).apply()
        return true
    }

    /** From the page: whether VOT [version] came up. */
    fun onHealth(ok: Boolean, version: String) {
        if (ok || version != prefs.getString(KEY_VERSION, null)) return
        Log.w(TAG, "VOT $version failed on this device, back to the bundled version")
        prefs.edit().putString(KEY_BAD, version).remove(KEY_VERSION).apply()
        io.execute { file.delete() }
    }

    /** One check, [delayMs] from now; at most once a day. */
    fun scheduleCheck(delayMs: Long, current: String) {
        if (started) return
        started = true
        if (prefs.getString(KEY_DAY, null) == today()) return
        main.postDelayed({ io.execute { check(current) } }, delayMs)
    }

    fun dispose() {
        main.removeCallbacksAndMessages(null)
        io.shutdownNow()
    }

    private fun check(current: String) {
        try {
            val release = JSONObject(get(API).decodeToString())
            prefs.edit().putString(KEY_DAY, today()).apply()
            val version = release.optString("tag_name").removePrefix("v")
            if (!AppUpdateFlow.newer(version, current) || version == prefs.getString(KEY_BAD, null)) {
                Log.i(TAG, "VOT is up to date ($current, latest $version)")
                return
            }
            val assets = release.optJSONArray("assets") ?: return
            val url = (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.optString("name") == "vot.user.js" }
                ?.optString("browser_download_url")
                ?.takeIf { it.startsWith("https://github.com/ilyhalight/voice-over-translation/releases/download/") }
                ?: return
            val text = get(url).decodeToString()
            check(text.length in MIN_SIZE..MAX_SIZE) { "unexpected size ${text.length}" }
            check(text.contains("// ==UserScript==") && text.contains("*://*.youtube.com/*")) { "not the VOT userscript" }
            check(versionOf(text) == version) { "version ${versionOf(text)} instead of $version" }
            dir.mkdirs()
            val tmp = File(dir, "vot.user.js.tmp")
            tmp.writeText(text)
            check(tmp.renameTo(file) || (file.delete() && tmp.renameTo(file))) { "can't save" }
            prefs.edit().putString(KEY_VERSION, version).apply()
            Log.i(TAG, "VOT $version downloaded, used from the next launch")
        } catch (e: Exception) {
            Log.w(TAG, "VOT update failed: $e")
        }
    }

    private fun get(url: String): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 60_000
            c.setRequestProperty("User-Agent", "ViewTube")
            c.setRequestProperty("Accept", if (url.contains("api.github.com")) "application/vnd.github+json" else "*/*")
            check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            return c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }

    private fun today() = java.time.LocalDate.now().toString()

    companion object {
        private const val TAG = "ViewTube/VOT"
        const val ASSET = "vot/vot.user.js"
        private const val API = "https://api.github.com/repos/ilyhalight/voice-over-translation/releases/latest"
        private const val KEY_DAY = "done_day"
        private const val KEY_VERSION = "version"
        private const val KEY_BAD = "bad_version"
        private const val KEY_ANNOUNCED = "announced"
        private const val MIN_SIZE = 200_000
        private const val MAX_SIZE = 8_000_000

        fun versionOf(script: String): String? =
            Regex("""//\s*@version\s+(\S+)""").find(script.take(4000))?.groupValues?.get(1)
    }
}
