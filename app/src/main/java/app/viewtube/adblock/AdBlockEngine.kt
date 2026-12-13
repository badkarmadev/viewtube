package app.viewtube.adblock

import android.content.Context
import android.util.Log
import app.viewtube.BuildConfig
import app.viewtube.filters.FilterStore
import app.viewtube.adblock.FilterParser.CssRule
import app.viewtube.adblock.FilterParser.Domains
import app.viewtube.adblock.FilterParser.JsRule
import app.viewtube.adblock.FilterParser.NetworkRule
import app.viewtube.adblock.FilterParser.ScriptletRule
import org.json.JSONArray
import org.json.JSONObject

/**
 * Turns the filter lists into
 *  1. one JavaScript program injected at document start into every YouTube frame
 *     (scriptlets + trusted JS rules + element hiding CSS + the player guard), and
 *  2. a network matcher for [android.webkit.WebViewClient.shouldInterceptRequest].
 *
 * Domain conditions of cosmetic/scriptlet rules are evaluated in the page against `location.hostname`,
 * so the same program works for m.youtube.com, www.youtube.com, music.youtube.com and embeds.
 */
class AdBlockEngine private constructor(
    val documentStartScript: String,
    val network: NetworkMatcher,
    val stats: Stats,
) {
    data class Stats(
        val scriptlets: Int,
        val jsRules: Int,
        val cssRules: Int,
        val networkRules: Int,
        val skipped: Int,
        val scriptletsVersion: String,
    )

    companion object {
        private const val TAG = "ViewTube/AdBlock"
        /** Own page scripts, appended after the filter-list rules on YouTube hosts. */
        val JS_ASSETS = listOf("js/player-guard.js", "js/app-upsell.js", "js/autoplay-sound.js", "js/media-bridge.js", "js/sponsorblock.js",
            "js/dislikes.js", "js/shorts-auto.js", "js/theme.js", "js/fullscreen-zoom.js",
        )

        /**
         * Builds the engine from the stored lists (updated copies if the user accepted an update,
         * else the ones shipped in assets). If updated files fail to load, the shipped ones are used.
         */
        fun load(context: Context): AdBlockEngine {
            val store = FilterStore(context)
            return try {
                load(context, store::read)
            } catch (e: Exception) {
                Log.e(TAG, "updated filters failed to load, using built-in ones", e)
                load(context) { name -> context.assets.open(FilterStore.assetPath(name)).bufferedReader().use { it.readText() } }
            }
        }

        private fun load(context: Context, read: (String) -> String): AdBlockEngine {
            fun asset(path: String) = context.assets.open(path).bufferedReader().use { it.readText() }
            val bundle = ScriptletBundle(read(FilterStore.SCRIPTLETS))
            val rules = ArrayList<FilterParser.Rule>()
            var skipped = 0
            for (name in FilterStore.LISTS) {
                val result = FilterParser.parse(read(name))
                rules += result.rules
                skipped += result.skipped.size
                if (BuildConfig.DEBUG) result.skipped.forEach { Log.d(TAG, "unsupported in $name: ${it.take(160)}") }
            }
            val guard = JS_ASSETS.joinToString("\n") { "try{\n" + asset(it) + "\n}catch(e){}" }
            return build(rules, bundle, guard, skipped)
        }

        private fun build(
            rules: List<FilterParser.Rule>,
            bundle: ScriptletBundle,
            guard: String,
            skippedBefore: Int,
        ): AdBlockEngine {
            var skipped = skippedBefore

            // ---- exceptions (#@#, #@%#, #@$#): a domain-less one disables the rule, otherwise its
            //      domains are added to the rule's exclusions.
            val cssEx = HashMap<String, MutableList<Domains>>()
            val jsEx = HashMap<String, MutableList<Domains>>()
            val scrEx = HashMap<String, MutableList<Domains>>()
            for (r in rules) when (r) {
                is CssRule -> if (r.exception) cssEx.getOrPut(r.css) { ArrayList() } += r.domains
                is JsRule -> if (r.exception) jsEx.getOrPut(r.code) { ArrayList() } += r.domains
                is ScriptletRule -> if (r.exception) scrEx.getOrPut(scriptletKey(r.name, r.args)) { ArrayList() } += r.domains
                else -> Unit
            }

            fun applyEx(d: Domains, ex: List<Domains>?): Domains? {
                if (ex == null) return d
                if (ex.any { it.isGeneric }) return null
                return Domains(d.include, d.exclude + ex.flatMap { it.include })
            }

            val js = StringBuilder(256 * 1024)
            // Not strict: some trusted JS rules from the filter lists rely on sloppy-mode assignments.
            js.append("(function(){\n")
            js.append("if(window.__viewtube)return;try{Object.defineProperty(window,'__viewtube',{value:1});}catch(e){}\n")
            js.append(MATCH_FN)

            // ---- scriptlets: emit each needed function once, then the calls
            val calls = StringBuilder()
            val used = LinkedHashMap<String, String>()
            val seenCalls = HashSet<String>()
            var scriptletCount = 0
            for (r in rules) {
                if (r !is ScriptletRule || r.exception) continue
                val entry = bundle.find(r.name)
                if (entry == null) {
                    Log.d(TAG, "unknown scriptlet ${r.name}")
                    skipped++
                    continue
                }
                val domains = applyEx(r.domains, scrEx[scriptletKey(r.name, r.args)]) ?: continue
                if (!seenCalls.add(domainsKey(domains) + scriptletKey(entry.name, r.args))) continue
                used[entry.name] = entry.code
                val args = JSONArray(r.args).toString()
                val source = JSONObject()
                    .put("name", entry.name)
                    .put("args", JSONArray(r.args))
                    .put("engine", "corelibs")
                    .put("version", bundle.version)
                    .put("verbose", false)
                    .put("ruleText", r.text)
                calls.append("if(m(").append(domainsJs(domains)).append(")){try{var s=")
                    .append(source).append(";s.domainName=H;S[").append(JSONObject.quote(entry.name))
                    .append("](s,").append(args).append(");}catch(e){}}\n")
                scriptletCount++
            }
            js.append("var S={};\n")
            for ((name, code) in used) js.append("S[").append(JSONObject.quote(name)).append("]=").append(code).append(";\n")
            js.append(calls)

            // ---- trusted JS rules
            var jsCount = 0
            for (r in rules) {
                if (r !is JsRule || r.exception) continue
                val domains = applyEx(r.domains, jsEx[r.code]) ?: continue
                js.append("if(m(").append(domainsJs(domains)).append(")){try{(function(){\n")
                    .append(r.code).append("\n})();}catch(e){}}\n")
                jsCount++
            }

            // ---- element hiding / CSS injection, grouped by domain condition
            val cssGroups = LinkedHashMap<String, Pair<Domains, StringBuilder>>()
            var cssCount = 0
            for (r in rules) {
                if (r !is CssRule || r.exception) continue
                val domains = applyEx(r.domains, cssEx[r.css]) ?: continue
                val group = cssGroups.getOrPut(domainsKey(domains)) { domains to StringBuilder() }.second
                if (r.isRawCss) group.append(r.css).append('\n')
                else group.append(r.css).append("{display:none!important}\n")
                cssCount++
            }
            js.append("var C='';\n")
            for ((_, pair) in cssGroups) {
                js.append("if(m(").append(domainsJs(pair.first)).append("))C+=")
                    .append(JSONObject.quote(pair.second.toString())).append(";\n")
            }
            js.append(CSS_INJECT_FN)

            // ---- own scripts (player guard, app-upsell dialog), YouTube only
            js.append("if(/(^|\\.)youtube(-nocookie)?\\.com$/.test(H)){\n").append(guard).append("\n}\n")
            js.append("})();\n")

            val network = NetworkMatcher(rules.filterIsInstance<NetworkRule>())
            val stats = Stats(scriptletCount, jsCount, cssCount, network.size, skipped, bundle.version)
            Log.i(TAG, "engine ready: $stats, script ${js.length / 1024} KiB")
            return AdBlockEngine(js.toString(), network, stats)
        }

        private fun scriptletKey(name: String, args: List<String>) = name + "\u0000" + args.joinToString("\u0000")
        private fun domainsKey(d: Domains) = d.include.joinToString(",") + "|" + d.exclude.joinToString(",")
        private fun domainsJs(d: Domains) = JSONArray(d.include).toString() + "," + JSONArray(d.exclude).toString()

        /** `m(include, exclude)`: AdGuard domain semantics incl. subdomains and `example.*` wildcards. */
        private const val MATCH_FN = """var H=location.hostname.toLowerCase();
function d(h,p){if(p.slice(-2)==='.*'){var b=p.slice(0,-2);var i=h.lastIndexOf(b+'.');return i>-1&&(i===0||h[i-1]==='.');}return h===p||h.slice(-p.length-1)==='.'+p;}
function m(inc,exc){for(var i=0;i<exc.length;i++)if(d(H,exc[i]))return false;if(!inc.length)return true;for(var j=0;j<inc.length;j++)if(d(H,inc[j]))return true;return false;}
"""

        /** Inserts the collected CSS as early as possible and keeps it in place. */
        private const val CSS_INJECT_FN = """if(C){var st=document.createElement('style');st.id='viewtube-css';st.textContent=C;
var put=function(){var p=document.head||document.documentElement;if(p&&st.parentNode!==p){p.appendChild(st);}return !!p;};
if(!put()){new MutationObserver(function(_,o){if(put())o.disconnect();}).observe(document,{childList:true,subtree:true});}
document.addEventListener('DOMContentLoaded',put);}
"""
    }
}
