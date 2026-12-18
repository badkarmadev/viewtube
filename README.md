<p align="center">
  <img src="docs/icon.svg" width="112" alt="ViewTube icon">
</p>

<h1 align="center">ViewTube</h1>

<p align="center">
  YouTube for Android without ads: the real m.youtube.com in a full-screen WebView,<br>
  cleaned up with AdGuard Scriptlets and filters plus uBlock Origin rules, the way ad blockers do it in a browser.<br>
  Picture-in-picture, background play with the screen off, SponsorBlock, dislikes, voice-over translation and auto-advancing Shorts on top.
</p>

<p align="center">
  <a href="https://github.com/badkarmadev/viewtube/releases/latest"><img src="docs/get-it-on-github.svg" height="64" alt="Get it on GitHub"></a>
</p>

<p align="center">
  <img alt="Latest release" src="https://img.shields.io/github/v/release/badkarmadev/viewtube?label=release">
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3ddc84?logo=android&logoColor=white">
  <img alt="APK size" src="https://img.shields.io/badge/APK-~350%20KB-informational">
  <img alt="Licence: GPL-3.0" src="https://img.shields.io/badge/licence-GPL--3.0-blue">
</p>

<p align="center">
  <img src="docs/screenshots/watch.png" width="24%" alt="Watch page: SponsorBlock segments on the timeline, the PiP button, the dislike count">
  <img src="docs/screenshots/shorts.png" width="24%" alt="Shorts: a dislike button and the auto-advance toggle">
  <img src="docs/screenshots/pip.png" width="24%" alt="Picture-in-picture over the home screen">
  <img src="docs/screenshots/media.png" width="24%" alt="Media controls in the notification shade">
</p>

<p align="center"><a href="README.ru.md">Подробное описание на русском</a></p>

## Why

YouTube ReVanced stopped working for me, and the alternatives were either API clients (NewPipe, LibreTube) that
break whenever YouTube changes its private API, or ad-blocking browsers that don't play in the background.
ViewTube takes a third way: it keeps the **real mobile site** — your account, subscriptions, comments,
recommendations, Shorts, all of it — and changes only what the page receives and runs, with the same
filter lists and scriptlets that AdGuard and uBlock Origin use. When YouTube changes something, the fix
usually arrives as a filter update, not as an app update.

## Features

<p align="center">
  <img src="docs/screenshots/watch.png" width="32%" alt="Watch page">
  <img src="docs/screenshots/skip.png" width="32%" alt="A skipped sponsor segment">
  <img src="docs/screenshots/shorts.png" width="32%" alt="Shorts">
</p>

**No ads** — pre-rolls, mid-rolls, ads in Shorts, the feed and search, promoted cards, "Get Premium" and
"Open the app" pop-ups. Ad data is cut out of the player responses before the player sees it; ad and
tracking hosts are blocked at the network level, Service Worker included.

**Background play and picture-in-picture** — leave the app while a video plays and it goes on in a PiP window
(or tap the PiP button ② in the player). Lock the phone and it keeps playing. Controls in the notification shade
and on the lock screen: thumbnail, title, channel, previous / play-pause / next and a seek bar; headset and
Bluetooth buttons work too. The screen stays on while a video plays and dims as usual when it's paused.

**SponsorBlock** — sponsor reads, self-promotion and "like and subscribe" segments from the community
[SponsorBlock](https://sponsor.ajay.app) database are skipped automatically, with an "Undo" button. All segment
categories are marked on the progress bar ① in the extension's colours (intro, outro, highlight, filler…).

**Dislikes** — the dislike count from [Return YouTube Dislike](https://returnyoutubedislike.com) on the watch page ③.
m.youtube.com has no dislike button on Shorts at all, so ViewTube adds one, with the count; pressing it
dislikes through YouTube itself, from your account.

**Voice-over translation** — [Voice Over Translation](https://github.com/ilyhalight/voice-over-translation)
is built in, at the left of the player's top bar: the microphone turns a Russian (or other) voice-over from
Yandex's video translation on and off in one tap (blue for standard voices, Yandex orange-red for live ones),
and the translate button next to it opens the voice picker (standard / live voices), subtitles and VOT's own
settings. The original is turned down while the translation plays. VOT itself updates from its GitHub releases;
a version that doesn't start is rolled back to the bundled one.

**Auto-advancing Shorts** — when a Short ends, the next one starts instead of the same one again. The "Авто"
toggle sits at the bottom of the Shorts buttons (red = on).

**And** —
sign in with Google (the WebView introduces itself as Chrome) ·
turn the phone to landscape for full screen, back to portrait to leave it ·
in full screen, spread two fingers to fill the screen without black bars, pinch to go back ·
the video's own thumbnail while it loads or switches quality, instead of WebView's grey placeholder ·
sound on autoplay ·
light or dark theme following your YouTube setting, header included ·
a splash screen with a real loading bar ·
a red / green bar when the connection drops and comes back ·
youtube.com and youtu.be links open in the app ·
filter updates checked once a day in the app, app updates checked against GitHub releases.

<p align="center">
  <img src="docs/screenshots/pip.png" width="24%" alt="Picture-in-picture">
  <img src="docs/screenshots/media.png" width="24%" alt="Media controls">
  <img src="docs/screenshots/splash.png" width="24%" alt="Splash screen">
</p>

The interface is the YouTube site itself, in your account's language; the app's own texts are in Russian.

## Install

Download `ViewTube-<version>.apk` from the [latest release](https://github.com/badkarmadev/viewtube/releases/latest)
and open it on your phone (allow installing from your browser or file manager when Android asks).
Android 8.0 or newer with an up-to-date Android System WebView (Chrome's engine).

The app checks GitHub for a new release once a day and offers it in a dialog and a notification;
"Скачать" opens the release page in your browser. Install the new APK over the old one: your sign-in stays.

## How it works

```
 m.youtube.com ──► WebView ──► shouldInterceptRequest ── network rules (block / allow)
                      │
                      ├─ document-start script, in every frame, before the page's own scripts:
                      │    AdGuard scriptlets  (json-prune, set-constant, trusted-replace-fetch-response…)
                      │    + ViewTube's page scripts  (media bridge, SponsorBlock, dislikes, Shorts, theme)
                      ├─ one <style> with the cosmetic rules
                      └─ postMessage ◄──► MainActivity: media session, PiP, keep-screen-on, theme,
                                          SponsorBlock / Return YouTube Dislike requests
```

1. **Rules.** At start the app reads three lists from `assets/filters` (or their updated copies in the app's
   files): YouTube rules picked out of AdGuard Base, Cookie Notices and Mobile App Banners; YouTube rules out of
   uBlock filters and Quick fixes; and `custom.txt`, ViewTube's own. uBO's `!#if` preprocessor is evaluated as
   uBO on mobile Chromium would, `!#include` is expanded, and uBO scriptlets are translated into their AdGuard
   equivalents (argument differences included).
2. **Scriptlets and JS rules** (`#%#//scriptlet(...)`, `#%#code`, `##+js(...)`) are compiled with the
   `@adguard/scriptlets` corelibs bundle into one program and installed with
   `WebViewCompat.addDocumentStartJavaScript`. It runs before any script of the page, so scriptlets can wrap
   `JSON.parse`, `fetch` and `XMLHttpRequest` and strip `adPlacements`, `playerAds` and `adSlots` from the first
   response and from every SPA navigation. Domain conditions are checked inside the page; exceptions apply.
3. **Cosmetic rules** become one stylesheet. **Network rules** (`||host^$domain=…,third-party,important`, `@@`,
   `$badfilter`) are matched in `shouldInterceptRequest` for the page and for its Service Worker; a blocked
   request gets an empty 204. Rules a WebView can't carry out (`$replace`, `$redirect`, HTML filtering…) are
   skipped and logged.
4. **The page scripts** in `assets/js` talk to the app through `addWebMessageListener`: the media bridge
   reports what plays (for the notification, PiP and keep-screen-on) and takes commands from the
   notification; SponsorBlock and dislike data is fetched by the app and handed to the page.
5. **Background play.** Chromium pauses video when its window becomes invisible, and the YouTube player pauses
   non-Premium videos when the page is hidden or shrinks to a PiP-sized window. ViewTube's root container
   keeps telling the WebView (and the full-screen video view) that the window is visible while a video is
   open; the page is told `visibilityState = visible` and the screen's size instead of the window's;
   a `mediaPlayback` foreground service keeps the process alive.

### Where things are

| Path | What it does |
|---|---|
| [`MainActivity.kt`](app/src/main/java/app/viewtube/MainActivity.kt) | The WebView and its clients, full screen and rotation, PiP, page messages, the splash, links |
| [`adblock/`](app/src/main/java/app/viewtube/adblock) | `FilterParser` (AdGuard and uBO syntax, uBO→AdGuard scriptlets), `NetworkMatcher`, `ScriptletBundle`, `AdBlockEngine` (puts it together) |
| [`filters/`](app/src/main/java/app/viewtube/filters) | Daily rule updates: `FilterUpdater` (download, YouTube rules, npm tarball check), `FilterUpdateFlow` (dialog, notification), `FilterStore`, `YouTubeRules` |
| [`media/`](app/src/main/java/app/viewtube/media) | `MediaControls` (MediaSession, MediaStyle notification), `MediaPlaybackService` (foreground service) |
| [`PlaybackContainer.kt`](app/src/main/java/app/viewtube/PlaybackContainer.kt) | Keeps the WebView "visible" while a video is open, so playback survives the screen going off |
| [`sponsorblock/SponsorBlock.kt`](app/src/main/java/app/viewtube/sponsorblock/SponsorBlock.kt) | Segments by SHA-256 prefix of the video id, cached |
| [`vot/GmXhr.kt`](app/src/main/java/app/viewtube/vot/GmXhr.kt), [`assets/vot`](app/src/main/assets/vot) | Voice Over Translation (the userscript as released), the userscript-manager API it needs (`gm.js`), and its cross-origin requests made by the app for an allow-list of hosts |
| [`ryd/ReturnYouTubeDislike.kt`](app/src/main/java/app/viewtube/ryd/ReturnYouTubeDislike.kt) | Like / dislike counts, cached |
| [`BrowserIdentity.kt`](app/src/main/java/app/viewtube/BrowserIdentity.kt) | User agent and client hints of Chrome for Android, so Google sign-in works |
| [`PageTheme.kt`](app/src/main/java/app/viewtube/PageTheme.kt), [`SplashOverlay.kt`](app/src/main/java/app/viewtube/SplashOverlay.kt) | Theme from the page; the loading screen |
| [`NetworkBanner.kt`](app/src/main/java/app/viewtube/NetworkBanner.kt), [`AppUpdateFlow.kt`](app/src/main/java/app/viewtube/AppUpdateFlow.kt) | The connection bar; new releases on GitHub |
| [`assets/scriptlets`](app/src/main/assets/scriptlets) | `scriptlets.corelibs.json` from `@adguard/scriptlets` (3.0.1, 114 scriptlets) |
| [`assets/filters`](app/src/main/assets/filters) | `adguard-youtube.txt`, `ubo-youtube.txt` (generated), `custom.txt` (hand-written, never updated) |
| [`assets/js`](app/src/main/assets/js) | Page scripts: `media-bridge`, `sponsorblock`, `dislikes`, `shorts-auto`, `theme`, `fullscreen-zoom`, `player-guard` (mutes and skips an ad that slips through), `autoplay-sound`, `app-upsell` |
| [`tools/update-filters.mjs`](tools/update-filters.mjs) | Refreshes the bundled lists and scriptlets (Node.js 18+, npm) |

## Privacy

There is no ViewTube server and no analytics. Besides YouTube and Google, the app talks to:
the filter list hosts and the npm registry (rule updates, once a day), `api.github.com` (new releases, once a day),
`sponsor.ajay.app` (asked by the first 4 characters of the SHA-256 of the video id, so it doesn't learn
which video you watch) and `returnyoutubedislikeapi.com` (asked by video id). ViewTube sends no segments,
votes or view counts to SponsorBlock or Return YouTube Dislike.
Only when you press "Перевести видео", Voice Over Translation sends the video's address to Yandex's video
translation, through its authors' proxy (`vot-worker.eu.cc`). Its error reports to the authors are off by default.

## Build from source

JDK 17+ and the Android SDK (platform 36). Gradle comes with the wrapper.

```powershell
.\gradlew assembleDebug     # app\build\outputs\apk\debug\app-debug.apk, WebView debugging on
.\gradlew assembleRelease   # app\build\outputs\apk\release\app-release.apk, minified
node tools\update-filters.mjs   # refresh the bundled rules and scriptlets
```

A release build is signed with `release.keystore` if `keystore.properties` (`storeFile`, `storePassword`,
`keyAlias`, `keyPassword`) is in the project root, with the debug key otherwise. Both files are git-ignored —
back them up, as every update must be signed with the same key. In a debug build, open the page in
`chrome://inspect`, or `adb forward tcp:9222 localabstract:webview_devtools_remote_<pid>`.

## Credits and licence

ViewTube is released under the [GPL-3.0](LICENSE), because it bundles GPL-3.0 code and data:

| Part | Source | Licence |
|---|---|---|
| Scriptlets (`scriptlets.corelibs.json`) | [AdguardTeam/Scriptlets](https://github.com/AdguardTeam/Scriptlets) | GPL-3.0 |
| AdGuard rules | [AdguardTeam/AdguardFilters](https://github.com/AdguardTeam/AdguardFilters) | GPL-3.0 |
| uBlock Origin rules | [uBlockOrigin/uAssets](https://github.com/uBlockOrigin/uAssets) | GPL-3.0 |
| Skip segments | [SponsorBlock](https://sponsor.ajay.app) database, fetched at run time | CC BY-NC-SA 4.0 |
| Voice-over translation (`assets/vot/vot.user.js`) | [ilyhalight/voice-over-translation](https://github.com/ilyhalight/voice-over-translation) 1.12.10 | MIT |
| Like / dislike counts | [Return YouTube Dislike](https://returnyoutubedislike.com) API, fetched at run time | the API's terms of use |
| AndroidX Core, Activity, WebKit | [Android Jetpack](https://developer.android.com/jetpack) | Apache 2.0 |

ViewTube is not affiliated with YouTube or Google. YouTube is a trademark of Google LLC.
The videos in the screenshots belong to their authors.
