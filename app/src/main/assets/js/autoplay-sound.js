// ViewTube: start videos with sound.
// m.youtube.com autoplays muted when there was no tap on the page (a browser autoplay workaround);
// the app's WebView allows unmuted autoplay, so the player is unmuted once per new video on
// /watch and /shorts. Muting by hand is respected until the next video. Feed previews stay muted.
(() => {
  if (window.__vtSound) return;
  window.__vtSound = true;

  let lastId = null;

  const tick = () => {
    if (!/^\/(watch|shorts\/)/.test(location.pathname)) return;
    for (const p of document.querySelectorAll('#movie_player, .html5-video-player')) {
      if (typeof p.getVideoData !== 'function' || typeof p.unMute !== 'function') continue;
      if (p.classList.contains('ad-showing')) continue;
      const v = p.querySelector('video');
      if (!v || v.paused || v.readyState < 2) continue;
      const id = p.getVideoData()?.video_id;
      if (!id || id === lastId) continue;
      lastId = id;
      try {
        if (p.isMuted()) p.unMute();
        if (p.getVolume() === 0) p.setVolume(100);
        v.muted = false;
      } catch (e) {}
    }
  };

  setInterval(tick, 400);
})();
