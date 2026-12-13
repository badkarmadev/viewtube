// ViewTube: SponsorBlock segments (fetched by the app, see SponsorBlock.kt) are skipped here.
// window.__vtSegments(videoId, [{s, e, cat, uuid}]) delivers them; when playback enters a segment
// the player jumps to its end and a small notice with "Back" (undo) appears over the player.
(() => {
  if (window.__vtSB || window.top !== window || !/(^|\.)youtube\.com$/.test(location.hostname)) return;
  window.__vtSB = true;

  const NAMES = {
    sponsor: 'реклама спонсора',
    selfpromo: 'самореклама',
    interaction: 'призыв подписаться',
  };
  /** Skipped automatically; every category is drawn on the progress bar. */
  const SKIP = new Set(['sponsor', 'selfpromo', 'interaction']);
  const player = () => document.getElementById('movie_player');
  const video = () => document.querySelector('#player-container-id video, #movie_player video');
  const segments = {}; // video id -> segments
  let doneFor = '';
  let done = new Set(); // segments skipped (or undone) in this pass

  window.__vtSegments = (id, list) => { segments[id] = Array.isArray(list) ? list : []; drawBars(); };

  const seek = (p, v, t) => { if (p && p.seekTo) p.seekTo(t, true); else v.currentTime = t; };

  const tick = () => {
    const p = player();
    const v = video();
    if (!p || !v || !p.getVideoData || p.classList.contains('ad-showing')) return;
    let id = '';
    try { id = (p.getVideoData() || {}).video_id || ''; } catch (e) {}
    if (!id) return;
    if (id !== doneFor) { doneFor = id; done = new Set(); hideNotice(); }
    const list = segments[id];
    if (!list || !list.length) return;
    const t = v.currentTime;
    for (const sg of list) {
      if (sg.act !== 'skip' || !SKIP.has(sg.cat)) continue;
      if (t < sg.s - 1) { done.delete(sg.uuid); continue; } // went back before it: skip again
      if (t >= sg.s && t < sg.e - 0.3 && !done.has(sg.uuid)) {
        done.add(sg.uuid);
        seek(p, v, sg.e);
        showNotice(sg);
      }
    }
  };
  document.addEventListener('timeupdate', tick, true);
  document.addEventListener('seeked', tick, true);

  // ---- segments on the progress bar, in the SponsorBlock extension's default colours -------
  const COLORS = {
    sponsor: '#00d400',
    selfpromo: '#ffff00',
    interaction: '#cc00ff',
    poi_highlight: '#ff1684',
    intro: '#00ffff',
    outro: '#0202ed',
    preview: '#008fd6',
    hook: '#395699',
    filler: '#7300ff',
    music_offtopic: '#ff9900',
  };
  const drawBars = () => {
    const p = player();
    let id = '';
    let dur = 0;
    try { id = (p && p.getVideoData && p.getVideoData() || {}).video_id || ''; dur = p.getDuration(); } catch (e) {}
    const list = (id && segments[id]) || [];
    const key = id + '|' + Math.round(dur) + '|' + list.length;
    // Every progress bar of the player: under the video, and the one in fullscreen.
    for (const bar of document.querySelectorAll('#player-container-id yt-progress-bar')) {
      const line = bar.querySelector('yt-chaptered-progress-bar-line, yt-progress-bar-line');
      const box = line && line.parentElement;
      if (!box) continue;
      let layer = box.querySelector(':scope > .vt-sb-layer');
      if (!list.length || !(dur > 0) || p.classList.contains('ad-showing')) { if (layer) layer.remove(); continue; }
      if (!layer) {
        layer = document.createElement('div');
        layer.className = 'vt-sb-layer';
        if (getComputedStyle(box).position === 'static') box.style.position = 'relative';
        // Right after the line: above it, below the playhead dot that follows.
        line.insertAdjacentElement('afterend', layer);
      }
      // Follow the line's position and thickness (it grows while the controls are shown).
      const geo = 'position:absolute;pointer-events:none;left:' + line.offsetLeft + 'px;top:' + line.offsetTop +
        'px;width:' + line.offsetWidth + 'px;height:' + line.offsetHeight + 'px';
      if (layer.dataset.geo !== geo) { layer.dataset.geo = geo; layer.style.cssText = geo; }
      if (layer.dataset.key === key) continue;
      layer.dataset.key = key;
      layer.replaceChildren(...list.filter((sg) => COLORS[sg.cat]).map((sg) => {
        const d = document.createElement('div');
        const left = Math.max(0, Math.min(100, (sg.s / dur) * 100));
        const point = sg.act === 'poi' || sg.e - sg.s < 0.5;
        const width = point ? 0 : Math.max(0, Math.min(100 - left, ((sg.e - sg.s) / dur) * 100));
        d.style.cssText = 'position:absolute;top:0;height:100%;left:' + left + '%;' +
          (point ? 'width:3px;margin-left:-1px;' : 'width:' + width + '%;') + 'background:' + COLORS[sg.cat];
        return d;
      }));
    }
  };
  setInterval(drawBars, 500); // the player re-creates its bar (fullscreen, SPA navigation)

  // ---- notice over the player (built with DOM calls: YouTube enforces Trusted Types) --------
  let notice = null;
  let hideTimer = 0;
  const hideNotice = () => { clearTimeout(hideTimer); if (notice) { notice.remove(); notice = null; } };
  const showNotice = (sg) => {
    hideNotice();
    const host = document.getElementById('player-container-id') || document.body;
    const box = document.createElement('div');
    box.style.cssText = 'position:absolute;left:12px;bottom:44px;z-index:2147483646;display:flex;align-items:center;' +
      'gap:12px;padding:8px 12px;border-radius:8px;background:rgba(0,0,0,.8);color:#fff;font:500 13px/1.3 Roboto,Arial,sans-serif;' +
      'pointer-events:auto;max-width:calc(100% - 24px)';
    const text = document.createElement('span');
    text.textContent = 'Пропущено: ' + (NAMES[sg.cat] || sg.cat);
    const back = document.createElement('button');
    back.type = 'button';
    back.textContent = 'Вернуть';
    back.style.cssText = 'border:0;background:none;color:#3ea6ff;font:inherit;font-weight:700;padding:4px;cursor:pointer';
    let fired = 0;
    const undo = (e) => {
      e.preventDefault();
      e.stopPropagation();
      if (Date.now() - fired < 600) return;
      fired = Date.now();
      const p = player();
      const v = video();
      if (v) seek(p, v, sg.s); // stays in "done": not skipped again on this pass
      hideNotice();
    };
    for (const ev of ['touchstart', 'mousedown', 'pointerdown', 'pointerup', 'mouseup']) {
      back.addEventListener(ev, (e) => e.stopPropagation());
    }
    back.addEventListener('touchend', undo);
    back.addEventListener('click', undo);
    box.append(text, back);
    if (getComputedStyle(host).position === 'static') host.style.position = 'relative';
    host.appendChild(box);
    notice = box;
    hideTimer = setTimeout(hideNotice, 5000);
  };
})();
