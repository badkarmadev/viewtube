package app.viewtube

import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Build
import androidx.core.view.WindowCompat

/**
 * The app follows the theme of the YouTube page, not only the phone's: YouTube's own setting
 * (Settings → General → Appearance) can be light or dark regardless of the system.
 *
 * theme.js reports the page's theme; it is remembered for the next start (window background,
 * status bar icons, our splash). On Android 12+ the app's night mode is also set to YouTube's
 * choice, so that the system splash at the next cold start has the right background as well;
 * "use device theme" leaves it to the system.
 */
class PageTheme(context: Context) {

    private val prefs = context.getSharedPreferences("app", Context.MODE_PRIVATE)

    /** Dark for the next screen we draw: YouTube's choice, or the system's when it follows the device. */
    fun isDark(context: Context = appContext): Boolean = when (prefs.getString(KEY_MODE, MODE_SYSTEM)) {
        MODE_DARK -> true
        MODE_LIGHT -> false
        else -> systemDark(context)
    }

    private val appContext = context.applicationContext

    fun onPage(activity: Activity, dark: Boolean, mode: String) {
        val m = if (mode == MODE_DARK || mode == MODE_LIGHT) mode else MODE_SYSTEM
        applyToWindow(activity, dark)
        if (prefs.getString(KEY_MODE, MODE_SYSTEM) != m) prefs.edit().putString(KEY_MODE, m).apply()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val ui = activity.getSystemService(UiModeManager::class.java)
            val want = when (m) {
                MODE_DARK -> UiModeManager.MODE_NIGHT_YES
                MODE_LIGHT -> UiModeManager.MODE_NIGHT_NO
                else -> UiModeManager.MODE_NIGHT_AUTO
            }
            // uiMode is in the activity's configChanges: this does not recreate it.
            if (prefs.getInt(KEY_APPLIED, -1) != want) {
                ui.setApplicationNightMode(want)
                prefs.edit().putInt(KEY_APPLIED, want).apply()
            }
        }
    }

    /** Window background (shows behind the status bar) and light / dark system bar icons. */
    fun applyToWindow(activity: Activity, dark: Boolean) {
        val window = activity.window
        window.setBackgroundDrawable(ColorDrawable(if (dark) DARK_BG else LIGHT_BG))
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }

    private fun systemDark(context: Context): Boolean {
        // The system's own setting: our app night mode (Android 12+) is not the device's.
        val ui = context.getSystemService(UiModeManager::class.java)
        return when (ui?.nightMode) {
            UiModeManager.MODE_NIGHT_YES -> true
            UiModeManager.MODE_NIGHT_NO -> false
            else -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }
    }

    companion object {
        const val DARK_BG = 0xFF0F0F0F.toInt()
        const val LIGHT_BG = 0xFFFFFFFF.toInt()
        private const val KEY_MODE = "page_theme"
        private const val KEY_APPLIED = "app_night_mode"
        private const val MODE_DARK = "dark"
        private const val MODE_LIGHT = "light"
        private const val MODE_SYSTEM = "system"
    }
}
