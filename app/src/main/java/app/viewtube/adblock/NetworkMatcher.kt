package app.viewtube.adblock

import app.viewtube.adblock.FilterParser.NetworkRule
import java.util.concurrent.ConcurrentHashMap

/**
 * Minimal AdGuard network-rule matcher. The rule set is small (YouTube only), so a linear scan with
 * a per-URL result cache is fast enough; shouldInterceptRequest runs on a background thread.
 */
class NetworkMatcher(all: List<NetworkRule>) {

    private val block: List<NetworkRule>
    private val allow: List<NetworkRule>
    private val cache = object : LinkedHashMap<String, Boolean>(512, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?) = size > 2000
    }
    private val lock = Any()

    val size: Int

    init {
        // $badfilter disables the rule that has the same text without that option.
        val disabled = all.filter { it.badfilter }.map { stripBadfilter(it.text) }.toSet()
        val active = all.filter { !it.badfilter && it.text !in disabled }
        block = active.filter { !it.exception }
        allow = active.filter { it.exception }
        size = active.size
    }

    /**
     * @param url        request URL
     * @param pageHost   host of the top-level document (the request initiator for `$domain=`)
     * @param method     HTTP method
     * @param isDocument main-frame navigation
     */
    fun shouldBlock(url: String, pageHost: String, method: String, isDocument: Boolean): Boolean {
        val key = "$method $pageHost $isDocument $url"
        synchronized(lock) { cache[key] }?.let { return it }
        val result = evaluate(url, pageHost, method, isDocument)
        synchronized(lock) { cache[key] = result }
        return result
    }

    private fun evaluate(url: String, pageHost: String, method: String, isDocument: Boolean): Boolean {
        val reqHost = hostOf(url)
        val thirdParty = registrable(reqHost) != registrable(pageHost)
        val hit = block.filter { matches(it, url, pageHost, method, isDocument, thirdParty) }
        if (hit.isEmpty()) return false
        val exceptions = allow.filter { matches(it, url, pageHost, method, isDocument, thirdParty) }
        if (exceptions.isEmpty()) return true
        // $important beats a plain exception, but not an important one.
        if (exceptions.any { it.important }) return false
        return hit.any { it.important }
    }

    private fun matches(r: NetworkRule, url: String, pageHost: String, method: String, isDocument: Boolean, thirdParty: Boolean): Boolean {
        if (r.documentOnly && !isDocument) return false
        if (!r.documentOnly && isDocument && !r.exception) return false // never block the page itself by accident
        if (r.method != null && !r.method.split('|').contains(method.uppercase())) return false
        if (r.thirdParty != null && r.thirdParty != thirdParty) return false
        if (!domainOk(r.domains, pageHost)) return false
        return r.regex.containsMatchIn(url)
    }

    private fun domainOk(d: FilterParser.Domains, host: String): Boolean {
        if (d.exclude.any { hostMatches(host, it) }) return false
        return d.include.isEmpty() || d.include.any { hostMatches(host, it) }
    }

    companion object {
        private val hostCache = ConcurrentHashMap<String, String>()

        fun hostMatches(host: String, pattern: String): Boolean {
            if (pattern.endsWith(".*")) {
                val base = pattern.dropLast(2)
                val i = host.lastIndexOf("$base.")
                return i >= 0 && (i == 0 || host[i - 1] == '.')
            }
            return host == pattern || host.endsWith(".$pattern")
        }

        fun hostOf(url: String): String {
            val start = url.indexOf("://").let { if (it < 0) return "" else it + 3 }
            var end = url.length
            for (i in start until url.length) {
                val c = url[i]
                if (c == '/' || c == '?' || c == '#' || c == ':') { end = i; break }
            }
            return url.substring(start, end).lowercase()
        }

        /** Approximation of eTLD+1, good enough for the hosts YouTube talks to. */
        fun registrable(host: String): String = hostCache.getOrPut(host) {
            val parts = host.split('.')
            if (parts.size <= 2) host
            else {
                val sld = parts[parts.size - 2]
                val keep = if (sld.length <= 3 && sld in setOf("co", "com", "net", "org", "ac", "gov", "edu")) 3 else 2
                parts.takeLast(keep).joinToString(".")
            }
        }

        private fun stripBadfilter(text: String): String {
            val dollar = text.lastIndexOf('$')
            if (dollar < 0) return text
            val opts = text.substring(dollar + 1).split(',').filter { it.trim() != "badfilter" }
            return if (opts.isEmpty()) text.substring(0, dollar) else text.substring(0, dollar + 1) + opts.joinToString(",")
        }
    }
}
