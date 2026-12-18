// ViewTube: link between the YouTube player and the app.
//  - rotating to landscape on /watch puts the player into real fullscreen (like the YouTube app);
//  - reports playback state to the app (ViewTubeNative, from WebViewCompat.addWebMessageListener),
//    which decides whether minimising the app opens Picture-in-Picture;
//  - window.__vtPip(on) lays the player out over the whole window for the PiP window,
//    window.__vtToggle() / __vtPause() serve the PiP play/pause button;
//  - window.__vtCmd(cmd, arg) runs commands from the notification / lock-screen media controls;
//  - adds a Picture-in-Picture button to the player's top controls.
(() => {
  if (window.__vtMedia || window.top !== window || !/(^|\.)youtube\.com$/.test(location.hostname)) return;
  window.__vtMedia = true;

  const onWatch = () => location.pathname === '/watch';
  const player = () => document.getElementById('movie_player');
  const video = () => document.querySelector('#player-container-id video, #movie_player video');
  const post = (o) => { try { window.ViewTubeNative && window.ViewTubeNative.postMessage(JSON.stringify(o)); } catch (e) {} };

  // ---- rotate to fullscreen ------------------------------------------------------------
  // Chromium lets requestFullscreen() through while an orientation change is being handled,
  // so the request is made synchronously from the change event.
  const isLandscape = () => (screen.orientation
    ? screen.orientation.type.startsWith('landscape')
    : Math.abs(window.orientation || 0) === 90);

  let requesting = false;
  const onOrientation = () => {
    if (requesting || !isLandscape() || document.fullscreenElement || !onWatch()) return;
    // No playback check: while the activity rotates the player re-lays out and <video> briefly
    // reads as paused at 0. Any /watch page with a player goes fullscreen, like the YouTube app.
    const c = document.getElementById('player-container-id');
    if (!c || !c.requestFullscreen) return;
    requesting = true;
    c.requestFullscreen({ navigationUI: 'hide' })
      .catch((e) => post({ type: 'fullscreenDenied', reason: String(e) }))
      .finally(() => { requesting = false; });
  };
  // Only the ScreenOrientation "change" event carries the permission; the legacy
  // window "orientationchange" fires earlier and gets "Permissions check failed".
  if (screen.orientation) screen.orientation.addEventListener('change', onOrientation);
  else window.addEventListener('orientationchange', onOrientation);

  // ---- Shorts after a rotation ------------------------------------------------------------
  // Back from landscape, the Shorts player keeps the <video> sized for landscape: it ends up
  // shifted up with a black band below. One more "resize" once the window has settled makes the
  // player lay it out again. For a few seconds after a rotation a check also catches a stale
  // layout the events missed (only then: a landscape Short is letterboxed on purpose).
  let rotatedAt = 0;
  const onShorts = () => location.pathname.startsWith('/shorts/');
  const relayout = () => window.dispatchEvent(new Event('resize'));
  const afterRotation = () => {
    rotatedAt = Date.now();
    if (!onShorts()) return;
    for (const ms of [300, 800, 1500]) setTimeout(relayout, ms);
  };
  if (screen.orientation) screen.orientation.addEventListener('change', afterRotation);
  window.addEventListener('orientationchange', afterRotation);
  setInterval(() => {
    if (!onShorts() || document.fullscreenElement || Date.now() - rotatedAt > 5000) return;
    const v = document.querySelector('.html5-video-container video, video.video-stream');
    const box = v && v.parentElement;
    if (!v || !box || !v.offsetHeight) return;
    const r = v.getBoundingClientRect();
    const c = box.getBoundingClientRect();
    // Right after a rotation a gap above or below the video means a stale layout.
    if (c.height > 100 && (r.top < c.top - 2 || r.bottom < c.bottom - 2)) relayout();
  }, 1000);

  // ---- playback state ------------------------------------------------------------------
  // -> {type:'media', playing, w, h, ad, id, title, author, dur, pos}: drives PiP and the system
  // media controls. Sent when anything but the position changes, and on seeks.
  let last = '';
  const report = (force) => {
    const v = video();
    const p = player();
    const watch = onWatch();
    let data = null;
    try { data = watch && p && p.getVideoData ? p.getVideoData() : null; } catch (e) {}
    const meta = navigator.mediaSession && navigator.mediaSession.metadata;
    const ad = !!(p && p.classList.contains('ad-showing'));
    const s = {
      type: 'media',
      playing: !!v && watch && !v.paused && !v.ended && v.readyState > 2,
      w: (v && v.videoWidth) || 16,
      h: (v && v.videoHeight) || 9,
      ad,
      // A Short playing (not a watch-page video): only keeps the screen on.
      shorts: location.pathname.startsWith('/shorts/') && !!document.querySelector('video') &&
        !document.querySelector('video').paused,
      id: (watch && data && data.video_id) || '',
      title: (data && data.title) || (meta && meta.title) || document.title.replace(/ - YouTube$/, ''),
      author: (data && data.author) || (meta && meta.artist) || '',
      dur: Math.round(((p && p.getDuration && !ad ? p.getDuration() : 0) || (v && isFinite(v.duration) ? v.duration : 0)) * 1000),
    };
    const key = JSON.stringify(s);
    if (key !== last || force === true) {
      last = key;
      s.pos = Math.round(((v && v.currentTime) || 0) * 1000);
      post(s);
    }
  };
  for (const ev of ['play', 'playing', 'pause', 'ended', 'emptied', 'loadedmetadata', 'durationchange', 'resize']) {
    document.addEventListener(ev, report, true);
  }
  document.addEventListener('seeked', () => report(true), true);
  setInterval(report, 1000); // SPA navigation away from /watch does not always fire a media event

  // ---- poster ------------------------------------------------------------------------------
  // While the video loads or switches quality the <video> shows its poster. The player sets none,
  // so it is the video's thumbnail here: maxresdefault, or hqdefault when there is no such size
  // (YouTube then answers with a 120x90 placeholder).
  const posters = {}; // id -> url
  const setPoster = () => {
    const v = video();
    const p = player();
    let id = '';
    try { id = (onWatch() && p && p.getVideoData && p.getVideoData().video_id) || ''; } catch (e) {}
    if (!v || !id) return;
    const url = posters[id];
    if (url) {
      if (v.getAttribute('poster') !== url) v.setAttribute('poster', url);
      return;
    }
    if (url === '') return; // being probed
    posters[id] = '';
    const img = new Image();
    img.onload = () => {
      posters[id] = img.naturalWidth > 120 ? img.src : 'https://i.ytimg.com/vi/' + id + '/hqdefault.jpg';
      setPoster();
    };
    img.onerror = () => { posters[id] = 'https://i.ytimg.com/vi/' + id + '/hqdefault.jpg'; setPoster(); };
    img.src = 'https://i.ytimg.com/vi/' + id + '/maxresdefault.jpg';
  };
  document.addEventListener('loadstart', setPoster, true);
  setInterval(setPoster, 1000);

  // ---- commands from the system media controls -------------------------------------------
  // YouTube registers Media Session handlers (next / previous track ...) that WebView never
  // surfaces; they are recorded here so the notification buttons can use them.
  const handlers = {};
  try {
    const ms = navigator.mediaSession;
    if (ms && ms.setActionHandler) {
      const orig = ms.setActionHandler.bind(ms);
      ms.setActionHandler = (action, handler) => {
        handlers[action] = handler;
        try { orig(action, handler); } catch (e) {}
      };
    }
  } catch (e) {}

  window.__vtCmd = (cmd, arg) => {
    const p = player();
    const v = video();
    if (!v) return;
    switch (cmd) {
      case 'play': p && p.playVideo ? p.playVideo() : v.play(); break;
      case 'pause': p && p.pauseVideo ? p.pauseVideo() : v.pause(); break;
      case 'seek': p && p.seekTo ? p.seekTo(arg / 1000, true) : (v.currentTime = arg / 1000); break;
      case 'next':
        if (handlers.nexttrack) handlers.nexttrack({ action: 'nexttrack' });
        else if (p && p.nextVideo) p.nextVideo();
        break;
      case 'prev':
        if (v.currentTime > 5 || (!handlers.previoustrack && !(p && p.previousVideo))) {
          p && p.seekTo ? p.seekTo(0, true) : (v.currentTime = 0);
        } else if (handlers.previoustrack) handlers.previoustrack({ action: 'previoustrack' });
        else p.previousVideo();
        break;
    }
    setTimeout(() => report(true), 300);
  };

  // ---- PiP button in the player's top controls -----------------------------------------
  // window.__vtPipOk is set by the app (document start) when the device supports PiP.
  // Built with DOM calls: YouTube enforces Trusted Types, so innerHTML would throw.
  const pipIcon = () => {
    const NS = 'http://www.w3.org/2000/svg';
    const svg = document.createElementNS(NS, 'svg');
    svg.setAttribute('viewBox', '0 0 24 24');
    svg.setAttribute('width', '24');
    svg.setAttribute('height', '24');
    svg.setAttribute('fill', 'currentColor');
    svg.setAttribute('aria-hidden', 'true');
    const path = document.createElementNS(NS, 'path');
    path.setAttribute('d', 'M19 11h-8v6h8v-6zm4 8V4.98C23 3.88 22.1 3 21 3H3c-1.1 0-2 .88-2 1.98V19c0 1.1.9 2 2 2h18c1.1 0 ' +
      '2-.9 2-2zm-2 .02H3V4.97h18v14.05z');
    svg.appendChild(path);
    return svg;
  };
  const addPipButton = () => {
    if (!window.__vtPipOk || !onWatch()) return;
    const top = document.querySelector('#player-container-id .player-controls-top');
    if (!top) return;
    // Newer players stretch the top row across the player (title on the left, their buttons in a
    // right-hand group): the button joins that group. Older ones pin the whole row to the right.
    const right = top.querySelector(':scope > .player-controls-top-right');
    const home = right || top;
    const old = top.querySelector('.vt-pip-button');
    if (old) {
      if (old.parentElement !== home) home.insertBefore(old, home.firstChild);
      return;
    }
    const b = document.createElement('button');
    b.className = 'vt-pip-button';
    b.type = 'button';
    b.setAttribute('aria-label', 'Картинка в картинке');
    b.title = 'Картинка в картинке';
    b.style.cssText = 'width:48px;height:48px;padding:12px;margin:0;border:0;background:none;color:inherit;' +
      'display:flex;align-items:center;justify-content:center;cursor:pointer;flex:none';
    b.appendChild(pipIcon());
    // The player toggles its controls on any tap and may swallow the click that follows a touch:
    // the button acts on the touch itself and keeps its events to itself.
    let lastFire = 0;
    const fire = (e) => {
      e.preventDefault();
      e.stopPropagation();
      if (Date.now() - lastFire < 600) return;
      lastFire = Date.now();
      post({ type: 'pip' });
    };
    const stop = (e) => e.stopPropagation();
    for (const ev of ['touchstart', 'mousedown', 'pointerdown', 'pointerup', 'mouseup']) b.addEventListener(ev, stop);
    b.addEventListener('touchend', fire);
    b.addEventListener('click', fire);
    home.insertBefore(b, home.firstChild);
  };
  setInterval(addPipButton, 700);

  // ---- Picture-in-Picture ---------------------------------------------------------------
  // The player treats a window whose outer area shrinks far below the screen area as
  // picture-in-picture and pauses anything not "backgroundable" (a Premium flag). The app window
  // only shrinks for our own PiP, so the page is told the window always fills the screen.
  try {
    Object.defineProperty(window, 'outerWidth', { configurable: true, get: () => screen.width });
    Object.defineProperty(window, 'outerHeight', { configurable: true, get: () => screen.height });
  } catch (e) {}
  // Background playback (screen off, another app in front, controls in the notification): the
  // player stops anything not "backgroundable" once the page turns hidden. When the app does not
  // want playback to go on it suspends the whole WebView instead, so the page may always look
  // visible.
  try {
    const visible = { hidden: false, webkitHidden: false, visibilityState: 'visible', webkitVisibilityState: 'visible' };
    for (const k of Object.keys(visible)) {
      Object.defineProperty(document, k, { configurable: true, get: () => visible[k] });
    }
    document.hasFocus = () => true;
  } catch (e) {}
  for (const ev of ['visibilitychange', 'webkitvisibilitychange']) {
    window.addEventListener(ev, (e) => e.stopImmediatePropagation(), true);
  }
  // Same flag, set from the web PiP API events, in case WebView ever fires them for app PiP.
  for (const ev of ['enterpictureinpicture', 'leavepictureinpicture']) {
    window.addEventListener(ev, (e) => e.stopImmediatePropagation(), true);
  }

  const PIP_CSS = [
    'html.vt-pip,html.vt-pip body{overflow:hidden!important;background:#000!important}',
    // Voice Over Translation's buttons and subtitles (the translated audio keeps playing).
    'html.vt-pip vot-shadow-host{display:none!important}',
    'html.vt-pip #player-container-id{position:fixed!important;inset:0!important;top:0!important;width:100vw!important;' +
      'height:100vh!important;max-height:none!important;z-index:2147483647!important;background:#000!important;' +
      'transform:none!important;margin:0!important;padding:0!important}',
    'html.vt-pip #player-container-id #player,html.vt-pip #movie_player{position:absolute!important;inset:0!important;' +
      'width:100%!important;height:100%!important;padding:0!important;margin:0!important}',
    'html.vt-pip #movie_player .html5-video-container{position:absolute!important;inset:0!important;' +
      'width:100%!important;height:100%!important}',
    'html.vt-pip #movie_player video{position:absolute!important;inset:0!important;left:0!important;top:0!important;' +
      'width:100%!important;height:100%!important;object-fit:contain!important}',
    'html.vt-pip .ytp-chrome-top,html.vt-pip .ytp-chrome-bottom,html.vt-pip .player-controls-background,' +
      'html.vt-pip .player-controls-content,html.vt-pip .player-controls-top,html.vt-pip .player-controls-bottom,' +
      'html.vt-pip ytm-custom-control,html.vt-pip .ytp-unmute,html.vt-pip .ytp-caption-window-container,html.vt-pip .ytp-player-content{display:none!important}',
  ].join('\n');

  window.__vtPip = (on) => {
    if (on && !document.getElementById('vt-pip-css')) {
      const st = document.createElement('style');
      st.id = 'vt-pip-css';
      st.textContent = PIP_CSS;
      (document.head || document.documentElement).appendChild(st);
    }
    document.documentElement.classList.toggle('vt-pip', !!on);
  };

  window.__vtToggle = () => {
    const v = video();
    if (!v) return;
    const p = player();
    if (v.paused) { p && p.playVideo ? p.playVideo() : v.play(); }
    else { p && p.pauseVideo ? p.pauseVideo() : v.pause(); }
  };

  window.__vtPause = () => {
    const v = video();
    if (v && !v.paused) { const p = player(); p && p.pauseVideo ? p.pauseVideo() : v.pause(); }
  };
})();
