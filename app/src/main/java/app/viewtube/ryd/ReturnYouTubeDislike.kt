package app.viewtube.ryd

import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Like / dislike counts from Return YouTube Dislike (https://returnyoutubedislike.com): YouTube
 * hides dislike counts, RYD keeps the last public ones and estimates new ones from its users.
 * Fetched here (the page's CSP would get in the way) and handed to dislikes.js.
 *
 * @param deliver main thread: video id, likes, dislikes.
 */
class ReturnYouTubeDislike(private val deliver: (String, Long, Long) -> Unit) {

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newFixedThreadPool(2)
    private val cache = object : LinkedHashMap<String, Pair<Long, Long>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, Long>>) = size > 200
    }
    private val inFlight = HashSet<String>()

    /** The page asks for the counts of a video (watch page or the visible Short). */
    fun request(id: String) {
        if (!VIDEO_ID.matches(id)) return
        synchronized(cache) {
            cache[id]?.let { (l, d) -> deliver(id, l, d); return }
            if (!inFlight.add(id)) return
        }
        io.execute {
            val votes = try { fetch(id) } catch (e: Exception) { Log.w(TAG, "votes for $id: $e"); null }
            synchronized(cache) {
                inFlight.remove(id)
                if (votes != null) cache[id] = votes
            }
            if (votes != null) main.post { deliver(id, votes.first, votes.second) }
        }
    }

    fun release() = io.shutdownNow()

    private fun fetch(id: String): Pair<Long, Long> {
        val c = URL("$API/votes?videoId=$id").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            c.setRequestProperty("User-Agent", "ViewTube")
            check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            return o.optLong("likes") to o.optLong("dislikes")
        } finally {
            c.disconnect()
        }
    }

    companion object {
        private const val TAG = "ViewTube/RYD"
        private const val API = "https://returnyoutubedislikeapi.com"
        private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
    }
}
