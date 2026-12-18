# Changelog

## 1.2.3

- Shorts: the translation buttons moved to the bottom of the action bar, right above "Авто".

## 1.2.2

- The picture-in-picture button is back on the right, next to the player's own buttons, on players
  whose top bar spans the whole width (title on the left); the translation buttons come first in that
  bar and no longer overlap it.

## 1.2.1

- Shorts get the same translation buttons, "Перевод" (voice, subtitles, settings) and "Озвучка"
  (on/off, coloured by state), at the top of the Shorts action bar.

## 1.2.0

- **Translation in the player's top bar**, left of the player's own buttons: a microphone turns the
  voice-over on and off in one tap (white off, yellow preparing, blue standard voices, Yandex orange-red live
  voices, red error), and a translate button opens a short column: voice (VOT's standard / live voices
  picker), subtitles, VOT's settings. VOT's own bar is hidden; it comes back by itself if a VOT release
  changes its markup. The column stays up while open and VOT's menu opens under the top row, scrolling if
  needed, so nothing hides behind the time or the progress bar.
- Toasts while a translation is requested, ready, failed or turned off.
- **VOT updates**: once a day the latest Voice Over Translation release is fetched from GitHub and used from
  the next launch; a version that fails to start is dropped and the bundled one is used again.
- Without the header button, VOT's bar sits at the middle of the left edge in portrait at 90% size, its
  default place in landscape; a position chosen in VOT's settings is kept.
- The loading screen animates like the YouTube app's: the big logo shrinks to the left and "ViewTube" slides
  out beside it; the version sits over the loading bar.

## 1.1.1

- The translation bar follows the orientation: in portrait it is a compact column at the right edge of the
  player, in landscape and full screen VOT's usual bar at the top.

## 1.1.0

- **Voice-over translation**: [Voice Over Translation](https://github.com/ilyhalight/voice-over-translation)
  1.12.10 is built in. Press "Перевести видео" at the top of the player for a voice-over from Yandex's video
  translation, with the original turned down and optional translated subtitles. The app makes its
  cross-origin requests, for an allow-list of hosts. Its error reports are off by default.
- In picture-in-picture the translation bar and subtitles are hidden; the translated audio keeps playing.

## 1.0.2

- Shorts: after turning the phone to landscape and back, the video no longer stays shifted up with a black
  band below it; the player is made to lay it out again.

## 1.0.1

- **Pinch to fill** in full screen, as in the YouTube app: spread two fingers and the video fills the screen
  without black bars; pinch to get the original size back.
- While a video loads or switches quality, its thumbnail is shown instead of WebView's grey "play" placeholder.

## 1.0.0 — first release

- **No ads** on m.youtube.com: AdGuard Scriptlets 3.0.1 and YouTube rules from AdGuard Base, Cookie Notices,
  Mobile App Banners, uBlock filters and Quick fixes, uBO scriptlets translated to AdGuard; network rules for
  the page and its Service Worker.
- **Rule updates** in the app, once a day: a dialog and a notification, "Обновить" or "Закрыть".
- **Background play** with the screen off, **picture-in-picture** on leaving the app or with a button in the player,
  **media controls** in the notification shade and on the lock screen.
- **SponsorBlock**: sponsor, self-promotion and interaction reminders skipped with "Undo"; every category marked
  on the progress bar in the extension's colours.
- **Return YouTube Dislike**: dislike counts on videos; a dislike button with the count on Shorts.
- **Auto-advancing Shorts** with an on-screen toggle.
- Google sign-in, full screen on rotation, sound on autoplay, the screen kept on while playing.
- Light or dark theme following the YouTube setting; a splash screen with a loading bar; a connection bar.
- **App updates**: the latest GitHub release is checked once a day and offered in a dialog and a notification.
