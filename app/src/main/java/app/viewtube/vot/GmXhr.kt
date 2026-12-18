package app.viewtube.vot

import android.util.Base64
import app.viewtube.BuildConfig
import android.util.Log
import android.webkit.CookieManager
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * GM_xmlhttpRequest for Voice Over Translation (assets/vot/gm.js): the page can't reach the
 * Yandex translation API or its proxy itself (CORS), so the request is made here and the reply is
 * posted back to the page.
 *
 * Only HTTPS hosts VOT declares with @connect for YouTube are allowed, so the channel can't be
 * used to reach anything else. Cookies are added only for youtube.com, which the page can already
 * reach with them.
 *
 */
class GmXhr(private val userAgent: String) {

    private val io = Executors.newFixedThreadPool(4)
    private val running = ConcurrentHashMap<String, HttpURLConnection>()

    /** @param reply any thread: the JSON reply for the page. */
    fun onMessage(msg: JSONObject, reply: (String) -> Unit) {
        val id = msg.optString("id").takeIf { ID.matches(it) } ?: return
        when (msg.optString("type")) {
            "gmxhr-abort" -> running.remove(id)?.let { c -> io.execute { c.disconnect() } }
            "gmxhr" -> io.execute { reply(run(id, msg).toString()) }
        }
    }

    fun release() = io.shutdownNow()

    private fun run(id: String, msg: JSONObject): JSONObject {
        val out = JSONObject().put("type", "gmxhr").put("id", id)
        val url = try { URL(msg.optString("url")) } catch (e: Exception) { return out.put("error", "bad url") }
        if (url.protocol != "https" || !allowed(url.host)) {
            Log.w(TAG, "blocked ${url.host}")
            return out.put("error", "host not allowed")
        }
        val method = msg.optString("method", "GET").takeIf { it in METHODS } ?: return out.put("error", "bad method")
        val c = url.openConnection() as HttpURLConnection
        running[id] = c
        try {
            c.requestMethod = method
            c.connectTimeout = 20_000
            c.readTimeout = 60_000
            c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", userAgent)
            msg.optJSONObject("headers")?.let { h ->
                for (k in h.keys()) if (k.lowercase() !in BANNED_HEADERS) c.setRequestProperty(k, h.optString(k))
            }
            if (!msg.optBoolean("anonymous") && (url.host == "youtube.com" || url.host.endsWith(".youtube.com"))) {
                CookieManager.getInstance().getCookie(url.toString())?.let { c.setRequestProperty("Cookie", it) }
            }
            val body = msg.optString("body").takeIf { it.isNotEmpty() && !msg.isNull("body") }
            if (body != null && method != "GET" && method != "HEAD") {
                val bytes = Base64.decode(body, Base64.NO_WRAP)
                c.doOutput = true
                c.setFixedLengthStreamingMode(bytes.size)
                c.outputStream.use { it.write(bytes) }
            }
            val status = c.responseCode
            val stream = if (status >= 400) c.errorStream else c.inputStream
            val data = stream?.use { read(it) } ?: ByteArray(0)
            val headers = StringBuilder()
            c.headerFields.forEach { (k, vs) -> if (k != null) vs.forEach { headers.append(k).append(": ").append(it).append("\r\n") } }
            return out.put("status", status)
                .put("statusText", c.responseMessage ?: "")
                .put("finalUrl", c.url.toString())
                .put("headers", headers.toString())
                .put("body", Base64.encodeToString(data, Base64.NO_WRAP))
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) Log.d(TAG, "$method ${url.host}: $e")
            return out.put("error", e.javaClass.simpleName)
        } finally {
            running.remove(id)
            c.disconnect()
        }
    }

    private fun read(input: java.io.InputStream): ByteArray {
        val buf = ByteArrayOutputStream()
        val chunk = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(chunk)
            if (n < 0) break
            buf.write(chunk, 0, n)
            check(buf.size() <= MAX_BYTES) { "response too large" }
        }
        return buf.toByteArray()
    }

    companion object {
        private const val TAG = "ViewTube/VOT"
        private const val MAX_BYTES = 64 * 1024 * 1024
        private val ID = Regex("g\\d{1,9}")
        private val METHODS = setOf("GET", "POST", "PUT", "HEAD", "DELETE", "OPTIONS", "PATCH")
        private val BANNED_HEADERS = setOf("host", "content-length", "cookie", "connection")

        /** VOT's @connect hosts that serve YouTube translation (subdomains included). */
        private val HOSTS = listOf(
            "yandex.ru", "yandex.net", "yandex.com", "yandex.kz", "yandex.by", "yandex.uz",
            "toil.cc", "vtrans.eu.cc", "vot-worker.eu.cc", "onrender.com", "workers.dev",
            "youtube.com", "googlevideo.com", "ytimg.com",
            "githubusercontent.com", "github.com", "fonts.googleapis.com", "fonts.gstatic.com",
            "cloudflare-dns.com", "nirel.cc",
        )

        fun allowed(host: String): Boolean {
            val h = host.lowercase()
            return HOSTS.any { h == it || h.endsWith(".$it") }
        }
    }
}
