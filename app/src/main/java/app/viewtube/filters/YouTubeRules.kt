package app.viewtube.filters

/**
 * Picks the rules that apply to YouTube out of a full filter list (the same selection as
 * tools/update-filters.mjs), and evaluates uBO's `!#if` preprocessor for this app's environment.
 */
object YouTubeRules {

    private val YT = Regex("""^(?:[a-z0-9-]+\.)*(?:youtube\.com|youtube-nocookie\.com|youtubekids\.com|googlevideo\.com|ytimg\.com)$""")
    private val COSMETIC = Regex("""^([^\s#$]*?)(#@?(?:%|\$|\?|\$\?)?#)(.+)$""")
    private val UNSUPPORTED_NET = Regex("""[$,](replace|removeparam|redirect|redirect-rule|urlskip|csp|permissions|stealth|cookie|app)=""")

    private fun isYt(d: String) = YT.matches(d.removeSuffix(".*").let { if (d.endsWith(".*")) "$it.com" else it })

    private fun ytDomainList(list: String) =
        list.split(',').map { it.trim() }.any { it.isNotEmpty() && !it.startsWith('~') && isYt(it) }

    /** Lines of [text] that target YouTube, in order, without duplicates. */
    fun pick(text: String): List<String> {
        val out = LinkedHashSet<String>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith('!') || line.startsWith('[')) continue
            val m = COSMETIC.find(line)
            if (m != null) {
                if (m.groupValues[1].isNotEmpty() && ytDomainList(m.groupValues[1])) out += line
                continue
            }
            val body = line.removePrefix("@@")
            val host = Regex("""^\|\|([^/^*$|]+)""").find(body)?.groupValues?.get(1)
            val dom = Regex("""[$,]domain=([^,]+)""").find(body)?.groupValues?.get(1)
            val domYt = dom?.split('|')?.any { !it.startsWith('~') && isYt(it) }
            if (domYt == false && !dom.split('|').all { it.startsWith('~') }) continue
            if ((host != null && isYt(host)) || domYt == true) {
                if (UNSUPPORTED_NET.containsMatchIn(line)) continue
                out += line
            }
        }
        return out.toList()
    }

    /** uBO preprocessor tokens for an Android WebView (mobile Chromium, full uBO, no HTML filtering). */
    private val ENV = mapOf(
        "env_mobile" to true, "env_chromium" to true, "ext_ublock" to true, "cap_user_stylesheet" to true,
        "env_firefox" to false, "env_safari" to false, "env_edge" to false, "env_mv3" to false,
        "ext_ubol" to false, "ext_devbuild" to false, "cap_html_filtering" to false, "adguard" to false,
    )

    private fun evalCondition(expr: String): Boolean =
        expr.split("||").any { or -> or.split("&&").all { term -> evalTerm(term.trim()) } }

    private fun evalTerm(t: String): Boolean {
        val s = t.removePrefix("(").removeSuffix(")").trim()
        if (s.startsWith('!')) return !evalTerm(s.substring(1))
        return ENV[s] ?: false
    }

    /**
     * Applies `!#if / !#else / !#endif` and replaces `!#include file` (in active blocks) with the
     * text from [include], which gets the included file name.
     */
    fun preprocess(text: String, include: (String) -> String?): String {
        val sb = StringBuilder()
        val stack = ArrayList<Boolean>() // whether each open block is active
        fun active() = stack.all { it }
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("!#if ") -> stack += evalCondition(line.removePrefix("!#if ").trim())
                line == "!#else" -> if (stack.isNotEmpty()) stack[stack.size - 1] = !stack.last()
                line == "!#endif" -> if (stack.isNotEmpty()) stack.removeAt(stack.size - 1)
                !active() -> Unit
                line.startsWith("!#include ") -> include(line.removePrefix("!#include ").trim())?.let {
                    sb.append(preprocess(it) { null }).append('\n')
                }
                else -> sb.append(raw).append('\n')
            }
        }
        return sb.toString()
    }

    /** Rule lines only (comments and blank lines dropped): what two versions of a list are compared on. */
    fun ruleSet(text: String): Set<String> =
        text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith('!') }.toSet()
}
