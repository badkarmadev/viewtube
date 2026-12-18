package app.viewtube

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.util.Rational
import android.view.OrientationEventListener
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.webkit.ScriptHandler
import androidx.webkit.ServiceWorkerClientCompat
import androidx.webkit.ServiceWorkerControllerCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import app.viewtube.adblock.AdBlockEngine
import app.viewtube.filters.FilterUpdateFlow
import app.viewtube.media.MediaControls
import app.viewtube.ryd.ReturnYouTubeDislike
import app.viewtube.vot.GmXhr
import app.viewtube.vot.VotUpdater
import app.viewtube.sponsorblock.SponsorBlock
import java.io.ByteArrayInputStream
import org.json.JSONObject

class MainActivity : ComponentActivity() {

    private lateinit var root: PlaybackContainer
    private lateinit var web: WebView
    @Volatile private lateinit var engine: AdBlockEngine
    private var engineScript: ScriptHandler? = null
    private lateinit var updateFlow: FilterUpdateFlow
    private lateinit var appUpdate: AppUpdateFlow
    private lateinit var networkBanner: NetworkBanner
    private lateinit var splash: SplashOverlay
    private lateinit var pageTheme: PageTheme
    private lateinit var media: MediaControls
    private val dislikes = ReturnYouTubeDislike { id, likes, dislikes ->
        web.evaluateJavascript("window.__vtVotes&&window.__vtVotes(${JSONObject.quote(id)},$likes,$dislikes)", null)
    }
    private var shortsPlaying = false
    private lateinit var gmXhr: GmXhr
    private lateinit var votUpdater: VotUpdater
    private var votRunning = ""
    private val sponsorBlock = SponsorBlock { id, segments ->
        web.evaluateJavascript("window.__vtSegments&&window.__vtSegments(${JSONObject.quote(id)},$segments)", null)
    }
    /** The last top-level page load failed (offline): reloaded once the connection is back. */
    private var mainFrameFailed = false

    /** Host of the top-level page; `$domain=` of network rules is checked against it. */
    @Volatile private var pageHost = "m.youtube.com"
    private var documentStartInstalled = false

    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null

    /** Physical orientation from the accelerometer (the activity may be locked to landscape). */
    private lateinit var orientationListener: OrientationEventListener
    private var physical = 0
    /** Set once the device was held in landscape while in fullscreen: turning back to portrait then exits. */
    private var sawLandscapeInFullscreen = false

    /** Playback state reported by media-bridge.js; drives Picture-in-Picture. */
    private var mediaPlaying = false
    /** A video is open on /watch (playing or paused) and was not closed from the PiP window. */
    private var mediaVideoOpen = false
    private var mediaAspect = Rational(16, 9)
    private val pipSupported by lazy { packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) }
    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (BuildConfig.DEBUG) Log.d(TAG, "PiP play/pause")
            web.evaluateJavascript("window.__vtToggle&&window.__vtToggle()", null)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        pageTheme = PageTheme(this)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        pageTheme.applyToWindow(this, pageTheme.isDark())

        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        engine = AdBlockEngine.load(this)

        // Playback goes on in the background while a video is open, playing or paused (so that
        // Play in the notification works with the screen locked).
        root = PlaybackContainer(this) { mediaVideoOpen }
        web = WebView(this)
        root.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        // Edge-to-edge window; the page is kept clear of the system bars (WebView ignores its own
        // padding, so it goes on the container). Fullscreen video uses the whole screen.
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            if (fullscreenView != null || isInPipMode()) v.setPadding(0, 0, 0, 0)
            else v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }

        setupWebView()
        // Full window (over the system bars too), so the logo sits exactly where the system splash had it.
        splash = SplashOverlay(this, window.decorView as FrameLayout, pageTheme.isDark())
        networkBanner = NetworkBanner(this, root) { if (mainFrameFailed) retryLoad.run() }
        networkBanner.start()
        media = MediaControls(this, ::mediaCommand)
        updateFlow = FilterUpdateFlow(
            this,
            canShowDialog = {
                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && fullscreenView == null && !isInPipMode()
            },
            onApplied = ::onFiltersUpdated,
        )
        appUpdate = AppUpdateFlow(this) {
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && fullscreenView == null && !isInPipMode() &&
                !updateFlow.isShowingDialog
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    fullscreenView != null -> web.webChromeClient?.onHideCustomView()
                    web.canGoBack() -> web.goBack()
                    else -> { isEnabled = false; onBackPressedDispatcher.onBackPressed() }
                }
            }
        })

        orientationListener = object : OrientationEventListener(this) {
            override fun onOrientationChanged(degrees: Int) {
                if (degrees == ORIENTATION_UNKNOWN) return
                val now = when {
                    degrees <= 25 || degrees >= 335 -> PORTRAIT
                    degrees in 65..115 || degrees in 245..295 -> LANDSCAPE
                    else -> return // diagonal: keep the last stable value
                }
                if (now != physical) { physical = now; onPhysicalOrientation(now) }
            }
        }
        ContextCompat.registerReceiver(this, pipReceiver, IntentFilter(ACTION_PIP_TOGGLE), ContextCompat.RECEIVER_NOT_EXPORTED)
        updatePipParams()

        requestNotificationPermission()
        updateFlow.handleIntent(intent)

        if (savedInstanceState != null) web.restoreState(savedInstanceState)
        if (web.url == null) web.loadUrl(startUrl(intent))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (BuildConfig.DEBUG) debugIntent(intent)
        if (updateFlow.handleIntent(intent)) return
        intent.data?.let { web.loadUrl(startUrl(intent)) }
    }

    /** adb hooks for testing rotation without touching system settings (debug builds only). */
    private fun debugIntent(intent: Intent) {
        when (intent.getStringExtra("vt_orientation")) {
            "landscape" -> requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            "portrait" -> requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            "free" -> requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        when (intent.getStringExtra("vt_physical")) {
            "landscape" -> onPhysicalOrientation(LANDSCAPE)
            "portrait" -> onPhysicalOrientation(PORTRAIT)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
        if (orientationListener.canDetectOrientation()) orientationListener.enable()
        updateFlow.onResumed()
        appUpdate.onResumed()
    }

    override fun onPause() {
        orientationListener.disable()
        // In Picture-in-Picture the activity is paused but the video must keep playing. With
        // auto-enter (Android 12+) onPause comes before the mode switch, so a playing video also
        // counts; if PiP does not happen after all, onStop pauses the WebView.
        if (BuildConfig.DEBUG) Log.d(TAG, "onPause pip=${isInPipMode()} playing=$mediaPlaying")
        if (!isInPipMode() && !(pipSupported && mediaPlaying)) web.onPause()
        super.onPause()
    }

    override fun onStop() {
        if (BuildConfig.DEBUG) Log.d(TAG, "onStop pip=${isInPipMode()} playing=$mediaPlaying")
        // A playing video goes on in the background (screen off, another app on top) with the
        // media controls in the notification; anything else is paused.
        if (!isInPipMode() && !mediaPlaying) web.onPause()
        super.onStop()
    }

    override fun onDestroy() {
        unregisterReceiver(pipReceiver)
        media.release()
        sponsorBlock.release()
        dislikes.release()
        if (::gmXhr.isInitialized) gmXhr.release()
        if (::votUpdater.isInitialized) votUpdater.dispose()
        networkBanner.stop()
        updateFlow.dispose()
        appUpdate.dispose()
        web.destroy()
        super.onDestroy()
    }

    // ---- rotation <-> fullscreen ------------------------------------------------------------

    private fun autoRotateEnabled() =
        Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1

    /**
     * Entering fullscreen on rotation is done by the page (media-bridge.js) when the activity turns
     * to landscape. Leaving it needs the sensor: in fullscreen the activity is locked to landscape,
     * so turning the phone back to portrait only shows up here.
     */
    private fun onPhysicalOrientation(orientation: Int) {
        if (fullscreenView == null || isInPipMode() || !autoRotateEnabled()) return
        if (orientation == LANDSCAPE) sawLandscapeInFullscreen = true
        else if (sawLandscapeInFullscreen) exitVideoFullscreen()
    }

    private fun exitVideoFullscreen() {
        web.evaluateJavascript("document.fullscreenElement&&document.exitFullscreen()", null)
        root.postDelayed({ if (fullscreenView != null) web.webChromeClient?.onHideCustomView() }, 600)
    }

    // ---- Picture-in-Picture -----------------------------------------------------------------

    private fun isInPipMode() = isInPictureInPictureMode

    private fun onPageMessage(json: String) {
        val msg = try { JSONObject(json) } catch (_: Exception) { return }
        when (msg.optString("type")) {
            "media" -> {
                mediaPlaying = msg.optBoolean("playing")
                mediaVideoOpen = msg.optString("id").isNotEmpty()
                shortsPlaying = msg.optBoolean("shorts")
                updateKeepScreenOn()
                if (mediaVideoOpen) sponsorBlock.onVideo(msg.optString("id"))
                val w = msg.optInt("w", 16).coerceAtLeast(1)
                val h = msg.optInt("h", 9).coerceAtLeast(1)
                // Android accepts aspect ratios between 1:2.39 and 2.39:1.
                val ratio = (w.toDouble() / h).coerceIn(1 / 2.39, 2.39)
                mediaAspect = Rational((ratio * 1000).toInt(), 1000)
                updatePipParams()
                media.update(
                    MediaControls.State(
                        id = msg.optString("id"),
                        title = msg.optString("title"),
                        author = msg.optString("author"),
                        durationMs = msg.optLong("dur"),
                        positionMs = msg.optLong("pos", -1).takeIf { it >= 0 } ?: lastPositionMs(),
                        playing = mediaPlaying,
                    ),
                )
                if (msg.has("pos")) lastPosition = msg.optLong("pos") to android.os.SystemClock.elapsedRealtime()
                lastPlaying = mediaPlaying
            }
            "theme" -> pageTheme.onPage(this, msg.optBoolean("dark"), msg.optString("mode"))
            "ryd" -> dislikes.request(msg.optString("id"))
            "vot" -> votUpdater.onHealth(msg.optBoolean("ok"), msg.optString("v"))
            // Voice Over Translation's progress (assets/vot/header.js), short texts only.
            "toast" -> msg.optString("text").take(120).takeIf { it.isNotBlank() }?.let {
                Toast.makeText(this, it, Toast.LENGTH_SHORT).show()
            }
            "pip" -> if (pipSupported && !isInPipMode()) {
                try { enterPictureInPictureMode(pipParams()) } catch (e: IllegalStateException) { Log.w(TAG, "PiP", e) }
            }
            "fullscreenDenied" -> Log.w(TAG, "rotate-to-fullscreen refused: ${msg.optString("reason")}")
        }
    }

    private val notificationPermission =
        registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
            if (BuildConfig.DEBUG) Log.d(TAG, "notifications granted=$granted")
        }

    /** Android 13+: filter-update notifications need the user's consent; asked once on first start. */
    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        val prefs = getSharedPreferences("app", MODE_PRIVATE)
        if (prefs.getBoolean("asked_notifications", false)) return
        prefs.edit().putBoolean("asked_notifications", true).apply()
        notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    /**
     * The screen stays on while a video plays (also fullscreen and PiP); paused or stopped, the
     * phone dims and locks as usual. A window flag, so it holds whichever view shows the video.
     */
    private fun updateKeepScreenOn() {
        val flag = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (mediaPlaying || shortsPlaying) window.addFlags(flag) else window.clearFlags(flag)
    }

    /** Reloads the page that failed to load for lack of network. */
    private val retryLoad = Runnable {
        if (mainFrameFailed && !isDestroyed) web.reload()
    }

    /** Last reported position and when it was reported; extrapolated while playing. */
    private var lastPosition = 0L to 0L
    private var lastPlaying = false
    private fun lastPositionMs(): Long {
        val (pos, at) = lastPosition
        return if (lastPlaying) pos + (android.os.SystemClock.elapsedRealtime() - at) else pos
    }

    /** Commands from the notification / lock screen / headset buttons. */
    private fun mediaCommand(cmd: String, positionMs: Long) {
        if (BuildConfig.DEBUG) Log.d(TAG, "media command $cmd $positionMs")
        if (cmd == "play") {
            web.onResume() // may have been paused when the PiP window was closed
            mediaVideoOpen = true
            root.forceVisible()
        }
        web.evaluateJavascript("window.__vtCmd&&window.__vtCmd('$cmd',$positionMs)", null)
    }

    // ---- filter updates ---------------------------------------------------------------------

    /** New lists were stored: rebuild the engine and swap it in. */
    private fun onFiltersUpdated() {
        Thread {
            val fresh = try { AdBlockEngine.load(this) } catch (e: Exception) { Log.e(TAG, "rebuild", e); null }
            runOnUiThread {
                if (fresh == null || isDestroyed) return@runOnUiThread
                engine = fresh // network rules apply at once
                installEngineScript()
                if (mediaPlaying) {
                    Toast.makeText(this, R.string.filters_updated_later, Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this, R.string.filters_updated, Toast.LENGTH_SHORT).show()
                    web.reload() // page rules apply from document start
                }
            }
        }.start()
    }

    /**
     * Voice Over Translation (assets/vot, MIT, github.com/ilyhalight/voice-over-translation) with
     * the userscript-manager API it needs (assets/vot/gm.js), top frame only, run once the DOM is
     * there, as a userscript manager would.
     */
    private fun votScript(): String {
        fun asset(path: String) = assets.open(path).bufferedReader().use { it.readText() }
        val (vot, votVersion) = votUpdater.script()
        votRunning = votVersion
        if (votUpdater.takeJustUpdated(votVersion)) {
            Toast.makeText(this, getString(R.string.vot_updated, votVersion), Toast.LENGTH_LONG).show()
        }
        fun withVersion(s: String) = s.replace("__APP_VERSION__", BuildConfig.VERSION_NAME).replace("__VOT_VERSION__", votVersion)
        // Hands VOT's settings store to vot/layout.js (button position by orientation). If a new
        // VOT release renames it, the bar simply stays where VOT puts it.
        val store = "var [settings, setSettings] = createStore(createDefaultSettings());"
        val patched = vot.replace(store, "$store __vtVotStore = { settings, setSettings };")
        return "(function(){if(window.top!==window||window.__vtVot)return;window.__vtVot=1;\nlet __vtVotStore, __vtVotError = false;\n" +
            withVersion(asset("vot/gm.js")) +
            "\nconst __vtRun=()=>{try{\n" + patched + "\n}catch(e){__vtVotError=true;console.error('VOT',e)}\n" +
            asset("vot/layout.js") + "\n" + asset("vot/header.js") + "\n" + withVersion(asset("vot/health.js")) + "\n};\n" +
            "if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',__vtRun,{once:true});else __vtRun();\n})();"
    }

    private fun installEngineScript() {
        if (!documentStartInstalled) return
        engineScript?.remove()
        engineScript = WebViewCompat.addDocumentStartJavaScript(web, engine.documentStartScript, ALLOWED_ORIGINS)
    }

    private fun pipParams(): PictureInPictureParams {
        val icon = if (mediaPlaying) R.drawable.ic_pip_pause else R.drawable.ic_pip_play
        val title = getString(if (mediaPlaying) R.string.pip_pause else R.string.pip_play)
        val pending = PendingIntent.getBroadcast(
            this, 1, Intent(ACTION_PIP_TOGGLE).setPackage(packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(mediaAspect)
            .setActions(listOf(RemoteAction(Icon.createWithResource(this, icon), title, title, pending)))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Android 12+: the system opens PiP by itself when the user leaves during playback.
            builder.setAutoEnterEnabled(mediaPlaying).setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    private fun updatePipParams() {
        if (!pipSupported) return
        try { setPictureInPictureParams(pipParams()) } catch (e: IllegalStateException) { Log.w(TAG, "PiP params", e) }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 8-11 have no auto-enter: open PiP on Home / Recents while a video plays.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && pipSupported && mediaPlaying) {
            try { enterPictureInPictureMode(pipParams()) } catch (e: IllegalStateException) { Log.w(TAG, "PiP", e) }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (BuildConfig.DEBUG) Log.d(TAG, "PiP=$isInPictureInPictureMode state=${lifecycle.currentState}")
        web.evaluateJavascript("window.__vtPip&&window.__vtPip($isInPictureInPictureMode)", null)
        ViewCompat.requestApplyInsets(root)
        networkBanner.suppressed = isInPictureInPictureMode || fullscreenView != null
        if (!isInPictureInPictureMode && lifecycle.currentState == Lifecycle.State.CREATED) {
            // The PiP window was closed (not expanded back): stop playback.
            web.evaluateJavascript("window.__vtPause&&window.__vtPause()") { web.onPause() }
        }
    }

    // ---------------------------------------------------------------------------------------

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            allowFileAccess = false
            allowContentAccess = false
        }
        // Google refuses sign-in in anything that identifies itself as an embedded WebView.
        BrowserIdentity.apply(this, web.settings)
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, true)
        }
        web.setBackgroundColor(Color.TRANSPARENT) // window background follows the light/dark theme

        // Scriptlets must run before any page script: WebView's document-start injection does
        // exactly that, in every frame of the allowed origins.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            documentStartInstalled = true
            installEngineScript()
            // Lets media-bridge.js show its PiP button in the player.
            if (pipSupported) WebViewCompat.addDocumentStartJavaScript(web, "window.__vtPipOk=true;", ALLOWED_ORIGINS)
            votUpdater = VotUpdater(this)
            WebViewCompat.addDocumentStartJavaScript(web, votScript(), ALLOWED_ORIGINS)
        } else {
            Log.w(TAG, "DOCUMENT_START_SCRIPT not supported, falling back to onPageStarted injection")
        }

        // Playback state from media-bridge.js (rotation, Picture-in-Picture).
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            gmXhr = GmXhr(web.settings.userAgentString)
            WebViewCompat.addWebMessageListener(web, "ViewTubeNative", ALLOWED_ORIGINS) { _, message, _, isMainFrame, replyProxy ->
                if (!isMainFrame) return@addWebMessageListener
                val data = message.data ?: return@addWebMessageListener
                if (data.startsWith("{\"type\":\"gmxhr")) {
                    // Voice Over Translation's cross-origin requests (assets/vot/gm.js).
                    val msg = try { JSONObject(data) } catch (_: Exception) { return@addWebMessageListener }
                    gmXhr.onMessage(msg) { reply -> runOnUiThread { if (!isDestroyed) replyProxy.postMessage(reply) } }
                } else {
                    onPageMessage(data)
                }
            }
        }

        // YouTube's service worker fetches go around WebViewClient.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE)) {
            ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(object : ServiceWorkerClientCompat() {
                override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? =
                    intercept(request)
            })
        }

        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                intercept(request)

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                val scheme = uri.scheme ?: return true
                if (scheme == "intent" || scheme == "vnd.youtube" || scheme == "youtube") {
                    // "Open in app" links: stay here, open the same video in our WebView instead.
                    youtubeUrlFromAppLink(uri)?.let { view.loadUrl(it) }
                    return true
                }
                if (scheme != "http" && scheme != "https") return openExternal(uri)
                val host = uri.host.orEmpty()
                if (isInAppHost(host)) return false
                if (host.endsWith("youtube.com") && uri.path == "/redirect") {
                    uri.getQueryParameter("q")?.let { return openExternal(Uri.parse(it)) }
                }
                return openExternal(uri)
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                mainFrameFailed = false
                sponsorBlock.reset()
                pageHost = Uri.parse(url).host.orEmpty().lowercase()
                if (!documentStartInstalled && isYouTubeHost(pageHost)) {
                    view.evaluateJavascript(engine.documentStartScript, null)
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (!mainFrameFailed) splash.hide()
                // Look for filter updates once the first page is up, without competing with it.
                if (isYouTubeHost(Uri.parse(url).host.orEmpty())) {
                    updateFlow.scheduleCheck(UPDATE_CHECK_DELAY_MS)
                    appUpdate.scheduleCheck(APP_UPDATE_CHECK_DELAY_MS)
                    if (votRunning.isNotEmpty()) votUpdater.scheduleCheck(VOT_UPDATE_CHECK_DELAY_MS, votRunning)
                }
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                if (!request.isForMainFrame || error.errorCode !in NETWORK_ERRORS) return
                mainFrameFailed = true
                splash.hide() // show what went wrong instead of a loading screen
                networkBanner.reportPageFailure()
                // Keep trying while the page is down; the connection callback also reloads.
                root.removeCallbacks(retryLoad)
                root.postDelayed(retryLoad, 5_000)
            }

            override fun onPageCommitVisible(view: WebView, url: String) {
                if (mainFrameFailed) return // the error page itself
                networkBanner.reportPageOk()
            }


            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                pageHost = Uri.parse(url).host.orEmpty().lowercase()
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            // A <video> without a poster gets WebView's own grey "play" picture while it loads or
            // switches quality. Transparent instead: the page's thumbnail (media-bridge.js) shows.
            override fun getDefaultVideoPoster(): android.graphics.Bitmap =
                android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)

            override fun onProgressChanged(view: WebView, newProgress: Int) {
                if (::splash.isInitialized) splash.progress(newProgress)
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (fullscreenView != null) { callback.onCustomViewHidden(); return }
                fullscreenView = view
                fullscreenCallback = callback
                root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                web.visibility = View.GONE
                setVideoFullscreen(true)
                networkBanner.suppressed = true
                // Already held in landscape (e.g. entered by rotating): portrait will exit right away.
                sawLandscapeInFullscreen = physical == LANDSCAPE ||
                    resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }

            override fun onHideCustomView() {
                val view = fullscreenView ?: return
                root.removeView(view)
                fullscreenView = null
                sawLandscapeInFullscreen = false
                web.visibility = View.VISIBLE
                setVideoFullscreen(false)
                networkBanner.suppressed = isInPipMode()
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                fullscreenCallback?.onCustomViewHidden()
                fullscreenCallback = null
            }
        }
    }

    private fun intercept(request: WebResourceRequest): WebResourceResponse? {
        val url = request.url.toString()
        if (!url.startsWith("http")) return null
        if (!engine.network.shouldBlock(url, pageHost, request.method ?: "GET", request.isForMainFrame)) return null
        if (BuildConfig.DEBUG) Log.d(TAG, "blocked $url")
        return WebResourceResponse(
            "text/plain", "utf-8", 204, "No Content",
            mapOf("Access-Control-Allow-Origin" to "*"),
            ByteArrayInputStream(ByteArray(0)),
        )
    }

    private fun setVideoFullscreen(on: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (on) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun openExternal(uri: Uri): Boolean {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: ActivityNotFoundException) {
        }
        return true
    }

    private fun startUrl(intent: Intent?): String {
        val data = intent?.data ?: return HOME
        return when (data.scheme) {
            "http", "https" -> if (isInAppHost(data.host.orEmpty())) toMobile(data) else HOME
            else -> youtubeUrlFromAppLink(data) ?: HOME
        }
    }

    companion object {
        private const val TAG = "ViewTube"
        private const val ACTION_PIP_TOGGLE = "app.viewtube.PIP_TOGGLE"
        private const val PORTRAIT = 1
        private const val LANDSCAPE = 2
        private const val HOME = "https://m.youtube.com/"
        /** WebViewClient error codes that mean "could not reach the server". */
        private val NETWORK_ERRORS = setOf(
            WebViewClient.ERROR_HOST_LOOKUP, WebViewClient.ERROR_CONNECT, WebViewClient.ERROR_TIMEOUT,
            WebViewClient.ERROR_IO, WebViewClient.ERROR_PROXY_AUTHENTICATION,
        )
        private val UPDATE_CHECK_DELAY_MS = if (BuildConfig.DEBUG) 8_000L else 30_000L
        /** After the filter check, so the two dialogs do not land at once. */
        private val APP_UPDATE_CHECK_DELAY_MS = if (BuildConfig.DEBUG) 12_000L else 45_000L
        private val VOT_UPDATE_CHECK_DELAY_MS = if (BuildConfig.DEBUG) 20_000L else 90_000L

        private val ALLOWED_ORIGINS = setOf(
            "https://m.youtube.com",
            "https://www.youtube.com",
            "https://music.youtube.com",
            "https://youtube.com",
            "https://www.youtube-nocookie.com",
            "https://consent.youtube.com",
        )

        fun isYouTubeHost(host: String) =
            host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtu.be" ||
                host.endsWith("youtube-nocookie.com")

        /** Pages that stay inside the app: YouTube itself plus Google sign-in / consent. */
        fun isInAppHost(host: String) = isYouTubeHost(host) ||
            host == "accounts.google.com" || host.endsWith(".accounts.google.com") ||
            host == "consent.google.com" || host.startsWith("accounts.google.") ||
            host == "myaccount.google.com"

        /** youtu.be/ID and www.youtube.com links are opened in the mobile site. */
        fun toMobile(uri: Uri): String {
            val host = uri.host.orEmpty()
            if (host == "youtu.be") {
                val id = uri.lastPathSegment ?: return HOME
                val t = uri.getQueryParameter("t")
                return "https://m.youtube.com/watch?v=$id" + (t?.let { "&t=$it" } ?: "")
            }
            if (host == "youtube.com" || host == "www.youtube.com") {
                return uri.buildUpon().scheme("https").authority("m.youtube.com").build().toString()
            }
            return uri.toString()
        }

        /** `intent://...#Intent;...;S.browser_fallback_url=...;end`, `vnd.youtube:ID`, `youtube://...` */
        fun youtubeUrlFromAppLink(uri: Uri): String? {
            val s = uri.toString()
            if (uri.scheme == "intent") {
                Regex("""S\.browser_fallback_url=([^;]+)""").find(s)?.let {
                    val fallback = Uri.parse(Uri.decode(it.groupValues[1]))
                    if (isYouTubeHost(fallback.host.orEmpty())) return toMobile(fallback)
                }
                val rest = s.removePrefix("intent://").substringBefore("#Intent")
                return "https://m.youtube.com/" + rest.substringAfter('/', "")
            }
            if (uri.scheme == "vnd.youtube") {
                val id = uri.schemeSpecificPart?.trimStart('/')?.substringBefore('?') ?: return null
                return "https://m.youtube.com/watch?v=$id"
            }
            if (uri.scheme == "youtube") return "https://m.youtube.com/" + s.substringAfter("://").substringAfter('/', "")
            return null
        }
    }
}
