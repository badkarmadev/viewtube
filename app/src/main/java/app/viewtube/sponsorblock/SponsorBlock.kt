package app.viewtube.sponsorblock

import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Segments to skip (sponsor reads, self-promotion, "like and subscribe") from the SponsorBlock
 * database (https://sponsor.ajay.app, data CC BY-NC-SA 4.0).
 *
 * Lookups use the privacy-preserving endpoint: only the first 4 hex characters of the SHA-256 of
 * the video id are sent, the server answers for all videos sharing that prefix and the match is
 * made here. The segments go to the page (sponsorblock.js), which does the skipping.
 *
 * @param deliver called on the main thread with the video id and a JSON array of
 *   `{s, e, cat, act, uuid}` (start/end in seconds, action skip / mute / poi).
 */
class SponsorBlock(private val deliver: (String, String) -> Unit) {

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val cache = object : LinkedHashMap<String, String>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>) = size > 50
    }
    private var current = ""

    /** The page reports the open video; segments are fetched once per video. */
    fun onVideo(id: String) {
        if (id == current || !VIDEO_ID.matches(id)) return
        current = id
        synchronized(cache) { cache[id] }?.let { deliver(id, it); return }
        io.execute {
            val json = try { fetch(id) } catch (e: Exception) { Log.w(TAG, "segments for $id: $e"); return@execute }
            synchronized(cache) { cache[id] = json }
            main.post { if (current == id) deliver(id, json) }
        }
    }

    /** A new document was loaded: it has none of the segments delivered before. */
    fun reset() { current = "" }

    fun release() = io.shutdownNow()

    private fun fetch(id: String): String {
        val hash = MessageDigest.getInstance("SHA-256").digest(id.toByteArray())
            .joinToString("") { "%02x".format(it) }
        val categories = URLEncoder.encode(JSONArray(CATEGORIES).toString(), "UTF-8")
        val actions = URLEncoder.encode(JSONArray(listOf("skip", "mute", "poi")).toString(), "UTF-8")
        val url = URL("$API/api/skipSegments/${hash.take(4)}?categories=$categories&actionTypes=$actions")
        val c = url.openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            c.setRequestProperty("User-Agent", "ViewTube")
            when (c.responseCode) {
                404 -> return "[]" // no segments for any video with this prefix
                200 -> Unit
                else -> error("HTTP ${c.responseCode}")
            }
            val body = c.inputStream.bufferedReader().use { it.readText() }
            val out = JSONArray()
            val videos = JSONArray(body)
            for (i in 0 until videos.length()) {
                val v = videos.getJSONObject(i)
                if (v.optString("videoID") != id) continue
                val segments = v.optJSONArray("segments") ?: continue
                for (j in 0 until segments.length()) {
                    val sg = segments.getJSONObject(j)
                    val action = sg.optString("actionType", "skip")
                    val range = sg.optJSONArray("segment") ?: continue
                    val start = range.optDouble(0)
                    val end = range.optDouble(1)
                    if (end < start) continue
                    out.put(
                        JSONObject().put("s", start).put("e", end).put("act", action)
                            .put("cat", sg.optString("category")).put("uuid", sg.optString("UUID")),
                    )
                }
            }
            return out.toString()
        } finally {
            c.disconnect()
        }
    }

    companion object {
        private const val TAG = "ViewTube/SponsorBlock"
        private const val API = "https://sponsor.ajay.app"
        private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
        /**
         * Shown on the progress bar; sponsor, selfpromo and interaction are also skipped
         * (sponsorblock.js). exclusive_access labels the whole video and is not a segment.
         */
        val CATEGORIES = listOf(
            "sponsor", "selfpromo", "interaction", "poi_highlight", "intro", "outro",
            "preview", "hook", "filler", "music_offtopic",
        )
    }
}
