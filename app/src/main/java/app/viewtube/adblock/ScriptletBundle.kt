package app.viewtube.adblock

import org.json.JSONObject

/**
 * The AdGuard Scriptlets "corelibs" bundle (`@adguard/scriptlets/dist/scriptlets.corelibs.json`):
 * the same compiled scriptlets AdGuard's own native apps inject. Each entry is a self-contained
 * `function name(source, args) { ... }` plus every alias it answers to (including uBO names such as
 * `ubo-set.js`, `ubo-json-prune`, `ubo-aeld`, ...).
 */
class ScriptletBundle(json: String) {

    val version: String
    private val byAlias = HashMap<String, Entry>()

    class Entry(val name: String, val code: String)

    init {
        val root = JSONObject(json)
        version = root.optString("version")
        val list = root.getJSONArray("scriptlets")
        for (i in 0 until list.length()) {
            val o = list.getJSONObject(i)
            val names = o.getJSONArray("names")
            val entry = Entry(names.getString(0), o.getString("scriptlet"))
            for (j in 0 until names.length()) byAlias[names.getString(j)] = entry
        }
    }

    /** Resolves an AdGuard name or an uBO name (`set`, `ubo-set`, `ubo-set.js`, `set.js`). */
    fun find(name: String): Entry? {
        byAlias[name]?.let { return it }
        byAlias["$name.js"]?.let { return it }
        if (name.startsWith("ubo-")) {
            val bare = name.removePrefix("ubo-")
            return byAlias[bare] ?: byAlias["$bare.js"]
        }
        return null
    }
}
