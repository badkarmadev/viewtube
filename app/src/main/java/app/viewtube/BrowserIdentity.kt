package app.viewtube

import android.content.Context
import android.os.Build
import android.webkit.WebSettings
import androidx.webkit.ServiceWorkerControllerCompat
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * Makes the WebView present itself like Chrome for Android, which Google sign-in requires.
 * An embedded WebView is recognised by three signals, all removed here:
 *  1. `; wv` and the full model/build in the User-Agent (Chrome sends the reduced "Android 10; K" form);
 *  2. the "Android WebView" brand in `Sec-CH-UA` headers and `navigator.userAgentData`;
 *  3. the `X-Requested-With: <package name>` header.
 */
object BrowserIdentity {

    fun apply(context: Context, settings: WebSettings) {
        val full = WebViewCompat.getCurrentWebViewPackage(context)?.versionName
            ?.takeIf { Regex("""\d+(\.\d+){3}""").matches(it) }
            ?: Regex("""Chrome/([\d.]+)""").find(settings.userAgentString)?.groupValues?.get(1)
            ?: "158.0.0.0"
        val major = full.substringBefore('.')

        settings.userAgentString =
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/$major.0.0.0 Mobile Safari/537.36"

        if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
            fun brand(name: String, ver: String, fullVer: String) =
                UserAgentMetadata.BrandVersion.Builder()
                    .setBrand(name).setMajorVersion(ver).setFullVersion(fullVer).build()
            val metadata = UserAgentMetadata.Builder()
                .setBrandVersionList(
                    listOf(
                        brand("Google Chrome", major, full),
                        brand("Chromium", major, full),
                        brand("Not.A/Brand", "24", "24.0.0.0"),
                    ),
                )
                .setFullVersion(full)
                .setPlatform("Android")
                .setPlatformVersion(Build.VERSION.RELEASE)
                .setModel(Build.MODEL)
                .setMobile(true)
                .build()
            WebSettingsCompat.setUserAgentMetadata(settings, metadata)
        }

        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
            ServiceWorkerControllerCompat.getInstance().serviceWorkerWebSettings
                .setRequestedWithHeaderOriginAllowList(emptySet())
        }
    }
}
