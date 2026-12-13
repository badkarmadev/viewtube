// ViewTube: pinch to fill the screen in fullscreen, like the YouTube app.
// Spread two fingers: the video grows with them and, once released, fills the whole screen
// without black bars (cropping the edges). Pinch them together: back to the original size.
// The choice stays for the next videos until fullscreen is closed.
(() => {
  if (window.__vtZoom || window.top !== window || !/(^|\.)youtube\.com$/.test(location.hostname)) return;
  window.__vtZoom = true;

  const THRESHOLD = 0.08; // how far (as a share of the start distance) a pinch must go to count
  let filled = false;
  let gesture = null; // {d0, from, max, v}

  const video = () => document.querySelector('#movie_player video, .html5-main-video');
  const inFullscreen = () => !!document.fullscreenElement;
  const distance = (t) => Math.hypot(t[0].clientX - t[1].clientX, t[0].clientY - t[1].clientY);

  /** Scale that makes the video cover the screen (1 when it already does). */
  const fillScale = (v) => {
    const w = v.offsetWidth;
    const h = v.offsetHeight;
    if (!w || !h) return 1;
    return Math.max(1, window.innerWidth / w, window.innerHeight / h);
  };

  // The player rewrites the <video>'s style attribute all the time, so the scale lives in a
  // stylesheet rule (with !important) driven by a variable on <html>.
  const css = document.createElement('style');
  css.textContent =
    'html.vt-zoom #movie_player video, html.vt-zoom .html5-main-video{transform:scale(var(--vt-zoom,1))!important;' +
    'transform-origin:50% 50%!important}' +
    'html.vt-zoom-anim #movie_player video, html.vt-zoom-anim .html5-main-video{transition:transform .22s cubic-bezier(.2,.8,.2,1)!important}';
  const addCss = () => { if (!css.isConnected) (document.head || document.documentElement).appendChild(css); };

  const apply = (v, scale, animate) => {
    addCss();
    const html = document.documentElement;
    html.classList.toggle('vt-zoom-anim', !!animate);
    if (scale > 1.001) {
      html.style.setProperty('--vt-zoom', scale.toFixed(4));
      html.classList.add('vt-zoom');
    } else if (animate && html.classList.contains('vt-zoom')) {
      html.style.setProperty('--vt-zoom', '1'); // animate back, then drop the rule
      clearTimeout(apply._t);
      apply._t = setTimeout(() => { if (!filled && !gesture) html.classList.remove('vt-zoom'); }, 260);
    } else {
      html.style.setProperty('--vt-zoom', '1');
      html.classList.remove('vt-zoom');
    }
  };

  const toast = (text) => {
    const host = document.fullscreenElement || document.body;
    let n = host.querySelector(':scope > .vt-zoom-toast');
    if (!n) {
      n = document.createElement('div');
      n.className = 'vt-zoom-toast';
      n.style.cssText = 'position:absolute;left:50%;top:18%;transform:translateX(-50%);z-index:2147483647;' +
        'padding:8px 16px;border-radius:18px;background:rgba(0,0,0,.65);color:#fff;pointer-events:none;' +
        'font:500 14px/1.3 Roboto,Arial,sans-serif;white-space:nowrap;transition:opacity .25s';
      host.appendChild(n);
    }
    n.textContent = text;
    n.style.opacity = '1';
    clearTimeout(n._t);
    n._t = setTimeout(() => { n.style.opacity = '0'; }, 1200);
  };

  const set = (on, animate, announce) => {
    const v = video();
    filled = on;
    if (v) apply(v, on ? fillScale(v) : 1, animate);
    if (announce) toast(on ? 'Растянуто на весь экран' : 'Исходный размер');
  };

  window.addEventListener('touchstart', (e) => {
    if (e.touches.length !== 2 || !inFullscreen()) return;
    const v = video();
    if (!v) return;
    const max = fillScale(v);
    if (max <= 1.01) return; // the video already fills the screen
    gesture = { d0: distance(e.touches), from: filled ? max : 1, max, v, ratio: 1 };
    e.stopPropagation();
  }, { capture: true, passive: true });

  window.addEventListener('touchmove', (e) => {
    if (!gesture || e.touches.length !== 2) return;
    // Live feedback: the video follows the fingers between its two sizes.
    const ratio = distance(e.touches) / gesture.d0;
    gesture.ratio = ratio;
    const s = Math.min(gesture.max, Math.max(1, gesture.from * ratio));
    apply(gesture.v, s, false);
    e.preventDefault(); // no page zoom, no player gestures
    e.stopPropagation();
  }, { capture: true, passive: false });

  const end = (e) => {
    if (!gesture) return;
    if (e.touches.length === 2) return;
    const g = gesture;
    gesture = null;
    const ratio = g.ratio; // as of the last move: fingers often lift one after the other
    const wasFilled = filled;
    if (ratio > 1 + THRESHOLD) set(true, true, !wasFilled);
    else if (ratio < 1 - THRESHOLD) set(false, true, wasFilled);
    else set(wasFilled, true, false); // too small a move: spring back
    e.stopPropagation();
  };
  window.addEventListener('touchend', end, { capture: true, passive: true });
  window.addEventListener('touchcancel', end, { capture: true, passive: true });

  // Leaving fullscreen restores the normal size; a new video or a resize keeps the choice.
  document.addEventListener('fullscreenchange', () => {
    if (!inFullscreen()) set(false, false, false);
  });
  const keep = () => {
    const v = video();
    if (!v || gesture) return;
    const want = filled && inFullscreen() ? fillScale(v) : 1;
    const has = document.documentElement.classList.contains('vt-zoom')
      ? parseFloat(document.documentElement.style.getPropertyValue('--vt-zoom')) || 1 : 1;
    if (Math.abs(has - want) > 0.002) apply(v, want, false);
  };
  window.addEventListener('resize', () => setTimeout(keep, 300));
  document.addEventListener('loadedmetadata', keep, true);
  setInterval(keep, 1000); // the player rewrites the video's size and style on its own
})();
