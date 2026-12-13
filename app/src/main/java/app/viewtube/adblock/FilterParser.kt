package app.viewtube.adblock

/**
 * Parser for the subset of AdGuard filter syntax that makes sense inside a single-site WebView,
 * plus uBlock Origin `##+js(...)` scriptlet rules.
 *
 *  - `domains##selector`            element hiding            (`#@#` exception)
 *  - `domains#$#css { ... }`        CSS injection             (`#@$#` exception)
 *  - `domains#?#selector`           extended CSS, only when it is plain CSS that Chromium understands (e.g. :has)
 *  - `domains#%#//scriptlet(...)`   AdGuard scriptlet         (`#@%#` exception)
 *  - `domains#%#code`               trusted JavaScript rule   (`#@%#` exception)
 *  - `domains##+js(...)`            uBO scriptlet, resolved through the AdGuard alias table
 *  - `||host/path^$options`         network rules (`@@` exceptions, `$domain`, `$important`, `$third-party`,
 *                                   `$method`, `$document`, `$badfilter`)
 */
object FilterParser {

    data class Domains(val include: List<String>, val exclude: List<String>) {
        val isGeneric get() = include.isEmpty()

        companion object {
            val ANY = Domains(emptyList(), emptyList())

            fun parse(list: String, separator: Char = ','): Domains {
                if (list.isBlank()) return ANY
                val inc = ArrayList<String>()
                val exc = ArrayList<String>()
                for (raw in list.split(separator)) {
                    val d = raw.trim().lowercase()
                    if (d.isEmpty()) continue
                    if (d.startsWith('~')) exc += d.substring(1) else inc += d
                }
                return Domains(inc, exc)
            }
        }
    }

    sealed interface Rule

    data class CssRule(val domains: Domains, val css: String, val isRawCss: Boolean, val exception: Boolean) : Rule
    data class ScriptletRule(val domains: Domains, val name: String, val args: List<String>, val text: String, val exception: Boolean) : Rule
    data class JsRule(val domains: Domains, val code: String, val exception: Boolean) : Rule
    data class NetworkRule(
        val text: String,
        val regex: Regex,
        val exception: Boolean,
        val important: Boolean,
        val domains: Domains,
        val thirdParty: Boolean?,
        val method: String?,
        val documentOnly: Boolean,
        val badfilter: Boolean,
    ) : Rule

    class Result(val rules: List<Rule>, val skipped: List<String>)

    private val COSMETIC = Regex("""^([^#\s/|]*?)(#@?(?:%|\$|\?|\$\?)?#)(.+)$""")
    private val EXTENDED_PSEUDO = Regex(""":(-abp-|upward|xpath|contains|has-text|matches-|nth-ancestor|remove|style|if|if-not|min-text-length|matches-path|watch-attr|others)""")
    private val DOMAIN_LIST = Regex("""^[a-z0-9.*,~_\-]*$""", RegexOption.IGNORE_CASE)

    fun parse(text: String): Result {
        val rules = ArrayList<Rule>()
        val skipped = ArrayList<String>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith('!') || line.startsWith('[') || line.startsWith("# ")) continue
            val rule = try {
                parseLine(line)
            } catch (_: Exception) {
                null
            }
            if (rule == null) skipped += line else rules += rule
        }
        return Result(rules, skipped)
    }

    private fun parseLine(line: String): Rule? {
        val m = COSMETIC.find(line)
        if (m != null && DOMAIN_LIST.matches(m.groupValues[1])) {
            val domains = Domains.parse(m.groupValues[1])
            val marker = m.groupValues[2]
            val body = m.groupValues[3]
            val exception = marker.startsWith("#@")
            return when (marker.replace("@", "")) {
                "##" -> when {
                    body.startsWith("+js(") -> parseUboScriptlet(domains, body, line, exception)
                    body.startsWith("^") -> null // HTML filtering: not possible from a WebView
                    EXTENDED_PSEUDO.containsMatchIn(body) -> null
                    else -> CssRule(domains, body, isRawCss = false, exception = exception)
                }
                "#?#" -> if (EXTENDED_PSEUDO.containsMatchIn(body)) null
                         else CssRule(domains, body, isRawCss = false, exception = exception)
                "#$#" -> if (EXTENDED_PSEUDO.containsMatchIn(body) || !body.trimEnd().endsWith("}")) null
                         else CssRule(domains, body, isRawCss = true, exception = exception)
                "#$?#" -> null
                "#%#" -> if (body.startsWith("//scriptlet(")) parseAdgScriptlet(domains, body, line, exception)
                         else JsRule(domains, body, exception)
                else -> null
            }
        }
        return parseNetwork(line)
    }

    // ---- scriptlets -------------------------------------------------------------------------

    private fun parseAdgScriptlet(domains: Domains, body: String, text: String, exception: Boolean): Rule? {
        val inner = body.removePrefix("//scriptlet(").removeSuffix(")")
        val args = splitQuotedArgs(inner) ?: return null
        if (args.isEmpty()) return null
        return ScriptletRule(domains, args[0], args.drop(1), text, exception)
    }

    /** `'a', "b", 'c\'d'` -> [a, b, c'd]. Backslashes other than an escaped quote are kept (regexes need them). */
    internal fun splitQuotedArgs(s: String): List<String>? {
        val out = ArrayList<String>()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == ' ' || c == ',' -> i++
                c == '\'' || c == '"' -> {
                    val sb = StringBuilder()
                    i++
                    var closed = false
                    while (i < s.length) {
                        val ch = s[i]
                        if (ch == '\\' && i + 1 < s.length && s[i + 1] == c) {
                            sb.append(c); i += 2; continue
                        }
                        if (ch == c) { closed = true; i++; break }
                        sb.append(ch); i++
                    }
                    if (!closed) return null
                    out += sb.toString()
                }
                else -> return null
            }
        }
        return out
    }

    /** `+js(name, arg1, arg2)` — uBO separates arguments with commas, `\,` is a literal comma. */
    private fun parseUboScriptlet(domains: Domains, body: String, text: String, exception: Boolean): Rule? {
        val inner = body.removePrefix("+js(").removeSuffix(")")
        val parts = ArrayList<String>()
        val sb = StringBuilder()
        var i = 0
        while (i < inner.length) {
            val c = inner[i]
            if (c == '\\' && i + 1 < inner.length && inner[i + 1] == ',') {
                sb.append(','); i += 2; continue
            }
            if (c == ',') { parts += sb.toString(); sb.clear(); i++; continue }
            sb.append(c); i++
        }
        parts += sb.toString()
        val all = parts.map { unquote(it.trim()) }
        if (all.isEmpty() || all[0].isEmpty()) return null
        val (name, args) = convertUbo(all[0].removeSuffix(".js").removePrefix("ubo-"), all.drop(1)) ?: return null
        return ScriptletRule(domains, name, args, text, exception)
    }

    /**
     * uBO scriptlet -> AdGuard scriptlet with the same effect. AdGuard lists uBO names as aliases,
     * but several take their arguments differently (uBO passes options as trailing `key, value`
     * pairs, e.g. `propsToMatch, /player?`), so only scriptlets whose arguments are known to map
     * are accepted; anything else (edit-object-on-setter, trusted-edit-inbound-object, rpnt, ...)
     * has no AdGuard counterpart and is skipped.
     */
    internal fun convertUbo(name: String, args: List<String>): Pair<String, List<String>>? {
        fun arg(i: Int) = args.getOrElse(i) { "" }
        /** Value of a trailing uBO `key, value` option. */
        fun option(key: String, from: Int): String? {
            for (i in from until args.size - 1) if (args[i] == key) return args[i + 1]
            return null
        }
        /** uBO replaces every occurrence of a plain-string pattern; AdGuard only the first. */
        fun globalPattern(p: String) =
            if (p.length > 1 && p.startsWith('/') && p.lastIndexOf('/') > 0) p
            else "/" + escapeRegex(p) + "/g"
        return when (name) {
            "set", "set-constant" -> "set-constant" to listOf(arg(0), arg(1))
            "json-prune" -> "json-prune" to listOf(arg(0), arg(1))
            "json-prune-fetch-response", "json-prune-xhr-response" ->
                name to listOf(arg(0), arg(1), option("propsToMatch", 2).orEmpty())
            "trusted-rpfr", "trusted-replace-fetch-response" ->
                "trusted-replace-fetch-response" to listOf(globalPattern(arg(0)), arg(1), option("propsToMatch", 2) ?: arg(2))
            "trusted-rpxr", "trusted-replace-xhr-response" ->
                "trusted-replace-xhr-response" to listOf(globalPattern(arg(0)), arg(1), option("propsToMatch", 2) ?: arg(2))
            "nano-stb", "nano-setTimeout-booster", "adjust-setTimeout" -> "adjust-setTimeout" to args.take(3)
            "nano-sib", "nano-setInterval-booster", "adjust-setInterval" -> "adjust-setInterval" to args.take(3)
            "aeld", "addEventListener-defuser", "prevent-addEventListener" -> "prevent-addEventListener" to args.take(2)
            "rmnt", "remove-node-text" -> "remove-node-text" to args.take(2)
            "acs", "abort-current-script" -> "abort-current-inline-script" to args.take(2)
            "aopr", "abort-on-property-read" -> "abort-on-property-read" to args.take(1)
            "aopw", "abort-on-property-write" -> "abort-on-property-write" to args.take(1)
            "trusted-click-element" -> "trusted-click-element" to args.take(3)
            else -> null
        }
    }

    private fun escapeRegex(s: String) = buildString {
        for (c in s) { if (c in "\\^$.|?*+()[]{}/") append('\\'); append(c) }
    }

    private fun unquote(s: String): String {
        if (s.length >= 2) {
            val q = s[0]
            if ((q == '\'' || q == '"' || q == '`') && s.last() == q) return s.substring(1, s.length - 1)
        }
        return s
    }

    // ---- network ----------------------------------------------------------------------------

    private fun parseNetwork(line: String): Rule? {
        var exception = false
        var pattern = line
        if (pattern.startsWith("@@")) { exception = true; pattern = pattern.substring(2) }

        var options = ""
        val isRegex = pattern.startsWith('/') && pattern.lastIndexOf('/') > 0 &&
            !pattern.substring(pattern.lastIndexOf('/')).contains('$')
        if (!isRegex) {
            val dollar = pattern.lastIndexOf('$')
            if (dollar >= 0) {
                options = pattern.substring(dollar + 1)
                pattern = pattern.substring(0, dollar)
            }
        }

        var important = false
        var domains = Domains.ANY
        var thirdParty: Boolean? = null
        var method: String? = null
        var documentOnly = false
        var badfilter = false
        if (options.isNotEmpty()) {
            for (opt in options.split(',')) {
                val o = opt.trim()
                when {
                    o == "important" -> important = true
                    o == "badfilter" -> badfilter = true
                    o.startsWith("domain=") -> domains = Domains.parse(o.removePrefix("domain="), '|')
                    o == "third-party" || o == "3p" -> thirdParty = true
                    o == "~third-party" || o == "1p" || o == "first-party" -> thirdParty = false
                    o.startsWith("method=") -> method = o.removePrefix("method=").uppercase()
                    o == "document" || o == "doc" -> documentOnly = true
                    // Resource types cannot be told apart reliably in shouldInterceptRequest: apply to all.
                    o.removePrefix("~") in RESOURCE_TYPES -> Unit
                    // Anything else changes the response (replace, redirect, csp, ...) or the page
                    // (generichide, elemhide, ...) — not something we can honour here.
                    else -> return null
                }
            }
        }
        if (pattern.isEmpty() || pattern == "*") return null
        val regex = if (isRegex) Regex(pattern.substring(1, pattern.length - 1), RegexOption.IGNORE_CASE)
                    else Regex(patternToRegex(pattern), RegexOption.IGNORE_CASE)
        return NetworkRule(line, regex, exception, important, domains, thirdParty, method, documentOnly, badfilter)
    }

    private val RESOURCE_TYPES = setOf(
        "script", "image", "stylesheet", "object", "xmlhttprequest", "xhr", "media", "font", "subdocument",
        "frame", "ping", "websocket", "other", "beacon", "popup", "all",
    )

    internal fun patternToRegex(p: String): String {
        val sb = StringBuilder()
        var s = p
        if (s.startsWith("||")) {
            sb.append("""^[a-z][a-z0-9+.\-]*://(?:[^/?#]*\.)?""")
            s = s.substring(2)
        } else if (s.startsWith("|")) {
            sb.append('^')
            s = s.substring(1)
        }
        val endAnchor = s.endsWith("|")
        if (endAnchor) s = s.dropLast(1)
        for (c in s) {
            when (c) {
                '*' -> sb.append(".*")
                '^' -> sb.append("""(?:[^\w\-.%]|$)""")
                else -> if (c.isLetterOrDigit()) sb.append(c) else sb.append('\\').append(c)
            }
        }
        if (endAnchor) sb.append('$')
        return sb.toString()
    }
}
