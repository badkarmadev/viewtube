package app.viewtube.filters

import android.util.Base64
import android.util.Log
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * Checks the upstream filter lists and the AdGuard Scriptlets release for changes that concern
 * YouTube. Runs on a background thread; [check] never touches the stored files, [apply] does.
 */
class FilterUpdater(private val store: FilterStore) {

    class ListChange(val title: String, val file: String, val text: String, val added: Int, val removed: Int)

    class Update(
        val lists: List<ListChange>,
        val scriptletsFrom: String?,
        val scriptletsTo: String?,
        val scriptletsJson: String?,
    ) {
        val isEmpty get() = lists.isEmpty() && scriptletsJson == null
    }

    private class Source(val title: String, val file: String, val urls: List<String>, val ubo: Boolean)

    private val sources = listOf(
        Source(
            "AdGuard", FilterStore.ADGUARD,
            listOf(
                "https://filters.adtidy.org/extension/chromium/filters/2.txt", // Base
                "https://filters.adtidy.org/extension/chromium/filters/18.txt", // Cookie Notices
                "https://filters.adtidy.org/extension/chromium/filters/20.txt", // Mobile App Banners
            ),
            ubo = false,
        ),
        Source(
            "uBlock Origin", FilterStore.UBO,
            listOf(
                "https://ublockorigin.github.io/uAssets/filters/filters.txt",
                "https://ublockorigin.github.io/uAssets/filters/quick-fixes.txt",
            ),
            ubo = true,
        ),
    )

    fun check(): Update {
        val lists = ArrayList<ListChange>()
        for (src in sources) {
            val fresh = build(src)
            val old = YouTubeRules.ruleSet(store.read(src.file))
            val new = YouTubeRules.ruleSet(fresh)
            // A list that suddenly lost almost everything is a broken download, not an update.
            if (new.size < old.size / 2) { Log.w(TAG, "${src.title}: only ${new.size} rules, ignored"); continue }
            val added = (new - old).size
            val removed = (old - new).size
            if (added + removed > 0) lists += ListChange(src.title, src.file, fresh, added, removed)
        }

        val currentVersion = JSONObject(store.read(FilterStore.SCRIPTLETS)).optString("version")
        val meta = JSONObject(httpText(NPM_LATEST))
        val latest = meta.getString("version")
        var scriptlets: String? = null
        if (latest != currentVersion && isNewer(latest, currentVersion)) {
            scriptlets = downloadScriptlets(meta.getJSONObject("dist"))
        }
        return Update(lists, currentVersion, latest.takeIf { scriptlets != null }, scriptlets)
    }

    fun apply(update: Update) {
        val files = LinkedHashMap<String, String>()
        update.lists.forEach { files[it.file] = it.text }
        update.scriptletsJson?.let { files[FilterStore.SCRIPTLETS] = it }
        store.write(files)
    }

    // ---- lists ------------------------------------------------------------------------------

    private fun build(src: Source): String {
        val sb = StringBuilder()
        sb.append("! Title: ViewTube — YouTube rules extracted from ${src.title} filters\n")
        sb.append("! Updated by the app from:\n")
        for (url in src.urls) {
            var text = httpText(url)
            if (src.ubo) {
                val base = url.substringBeforeLast('/') + '/'
                text = YouTubeRules.preprocess(text) { name ->
                    // Only plain file names next to the list: no traversal, no other hosts.
                    if (Regex("""[\w.-]+\.txt""").matches(name)) runCatching { httpText(base + name) }.getOrNull() else null
                }
            }
            val picked = YouTubeRules.pick(text)
            sb.append("\n! ---- ").append(url).append(" — ").append(picked.size).append(" rules\n")
            picked.forEach { sb.append(it).append('\n') }
        }
        return sb.toString()
    }

    // ---- scriptlets -------------------------------------------------------------------------

    /** npm tarball, verified against the registry's sha512 integrity, then the corelibs bundle out of it. */
    private fun downloadScriptlets(dist: JSONObject): String {
        val tgz = httpBytes(dist.getString("tarball"), MAX_TARBALL)
        val integrity = dist.getString("integrity")
        require(integrity.startsWith("sha512-")) { "unexpected integrity $integrity" }
        val expected = Base64.decode(integrity.removePrefix("sha512-"), Base64.DEFAULT)
        val actual = MessageDigest.getInstance("SHA-512").digest(tgz)
        require(MessageDigest.isEqual(expected, actual)) { "scriptlets tarball integrity mismatch" }

        val json = untar(GZIPInputStream(ByteArrayInputStream(tgz)), "package/dist/scriptlets.corelibs.json")
            ?: error("corelibs bundle missing in tarball")
        val root = JSONObject(json) // must parse and look like the bundle the engine expects
        require(root.getJSONArray("scriptlets").length() > 50) { "scriptlets bundle looks incomplete" }
        return json
    }

    /** Minimal ustar reader: returns the content of [wanted] as text. */
    private fun untar(input: InputStream, wanted: String): String? {
        val header = ByteArray(512)
        while (true) {
            if (!readFully(input, header)) return null
            if (header.all { it.toInt() == 0 }) return null
            val name = cString(header, 0, 100)
            val prefix = cString(header, 345, 155)
            val path = if (prefix.isNotEmpty()) "$prefix/$name" else name
            val size = cString(header, 124, 12).trim().ifEmpty { "0" }.toLong(8)
            val type = header[156].toInt().toChar()
            val padded = (size + 511) / 512 * 512
            if (path == wanted && (type == '0' || type == '\u0000')) {
                val data = ByteArray(size.toInt())
                if (!readFully(input, data)) return null
                return String(data, Charsets.UTF_8)
            }
            skipFully(input, padded)
        }
    }

    private fun cString(b: ByteArray, off: Int, len: Int): String {
        var end = off
        while (end < off + len && b[end].toInt() != 0) end++
        return String(b, off, end - off, Charsets.US_ASCII)
    }

    private fun readFully(input: InputStream, buf: ByteArray): Boolean {
        var n = 0
        while (n < buf.size) { val r = input.read(buf, n, buf.size - n); if (r < 0) return false; n += r }
        return true
    }

    private fun skipFully(input: InputStream, count: Long) {
        var left = count
        val tmp = ByteArray(8192)
        while (left > 0) { val r = input.read(tmp, 0, minOf(tmp.size.toLong(), left).toInt()); if (r < 0) return; left -= r }
    }

    // ---- http -------------------------------------------------------------------------------

    private fun httpText(url: String) = String(httpBytes(url, MAX_LIST), Charsets.UTF_8)

    private fun httpBytes(url: String, max: Int): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "ViewTube-FilterUpdater")
            check(c.responseCode == 200) { "$url: HTTP ${c.responseCode}" }
            c.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val r = input.read(buf)
                    if (r < 0) break
                    out.write(buf, 0, r)
                    check(out.size() <= max) { "$url: response too large" }
                }
                return out.toByteArray()
            }
        } finally {
            c.disconnect()
        }
    }

    companion object {
        private const val TAG = "ViewTube/Filters"
        private const val NPM_LATEST = "https://registry.npmjs.org/@adguard/scriptlets/latest"
        private const val MAX_LIST = 32 * 1024 * 1024
        private const val MAX_TARBALL = 16 * 1024 * 1024

        fun isNewer(a: String, b: String): Boolean {
            val x = a.split('.', '-').map { it.toIntOrNull() ?: 0 }
            val y = b.split('.', '-').map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(x.size, y.size)) {
                val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
                if (d != 0) return d > 0
            }
            return false
        }
    }
}
