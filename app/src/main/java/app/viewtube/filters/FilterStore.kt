package app.viewtube.filters

import android.content.Context
import java.io.File

/**
 * Filter lists and the scriptlet bundle: the copies shipped in assets, overridden by updated ones in
 * the app's private files once the user accepted an update.
 */
class FilterStore(private val context: Context) {

    private val dir = File(context.filesDir, "filters").apply { mkdirs() }

    fun read(name: String): String {
        val f = File(dir, name)
        if (f.isFile) return f.readText()
        return context.assets.open(assetPath(name)).bufferedReader().use { it.readText() }
    }

    /** Writes all files, each through a temp file + rename, so a crash never leaves a half-written list. */
    fun write(files: Map<String, String>) {
        for ((name, text) in files) {
            val tmp = File(dir, "$name.tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(File(dir, name))) {
                File(dir, name).delete()
                check(tmp.renameTo(File(dir, name))) { "cannot replace $name" }
            }
        }
    }

    companion object {
        const val ADGUARD = "adguard-youtube.txt"
        const val UBO = "ubo-youtube.txt"
        const val CUSTOM = "custom.txt"
        const val SCRIPTLETS = "scriptlets.corelibs.json"

        /** Order in which the engine reads the lists. custom.txt is never updated remotely. */
        val LISTS = listOf(ADGUARD, UBO, CUSTOM)

        fun assetPath(name: String) = if (name == SCRIPTLETS) "scriptlets/$name" else "filters/$name"
    }
}
