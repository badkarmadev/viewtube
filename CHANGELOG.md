# Changelog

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
