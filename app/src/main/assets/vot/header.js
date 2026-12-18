// ViewTube: Voice Over Translation from the player's top bar.
// Two buttons sit at the left of the player's top controls (the PiP button is on the right):
// "translate" opens a small column under it (voice: VOT's standard / live voices picker,
// subtitles, VOT's menu), and the microphone next to it turns translation on and off. Each one
// presses the matching button of VOT's own bar, which is hidden while this works, so VOT keeps
// doing everything itself (state, voices, settings).
// On Shorts the same two buttons ("Перевод", "Озвучка") go to the bottom of the Shorts action bar
// (like, dislike, comments…), right above "Авто",, and the column opens to the left of "Перевод".
// Only VOT's public markup is used (class names and aria-labels of its bar). If a VOT release
// changes it, the header button is not added and VOT's own bar stays visible, as without this file.
(() => {
  const NS = 'http://www.w3.org/2000/svg';
  const ICONS = {
    translate: 'M12.87 15.07l-2.54-2.51.03-.03c1.74-1.94 2.98-4.17 3.71-6.53H17V4h-7V2H8v2H1v1.99h11.17C11.5 7.92 ' +
      '10.44 9.75 9 11.35 8.07 10.32 7.3 9.19 6.69 8h-2c.73 1.63 1.73 3.17 2.98 4.56l-5.09 5.02L4 19l5-5 3.11 3.11.76-2.04z' +
      'M18.5 10h-2L12 22h2l1.12-3h4.75L21 22h2l-4.5-12zm-2.62 7l1.62-4.33L19.12 17h-3.24z',
    voice: 'M12 14c1.66 0 3-1.34 3-3V5c0-1.66-1.34-3-3-3S9 3.34 9 5v6c0 1.66 1.34 3 3 3zm5.3-3c0 3-2.54 5.1-5.3 ' +
      '5.1S6.7 14 6.7 11H5c0 3.41 2.72 6.23 6 6.72V21h2v-3.28c3.28-.48 6-3.3 6-6.72h-1.7z',
    subtitles: 'M20 4H4c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V6c0-1.1-.9-2-2-2zM4 12h4v2H4v-2zm10 6H4v-2h10v2z' +
      'm6 0h-4v-2h4v2zm0-4H10v-2h10v2z',
    // record_voice_over
    voices: 'M9 13c2.21 0 4-1.79 4-4s-1.79-4-4-4-4 1.79-4 4 1.79 4 4 4zm0 2c-2.67 0-8 1.34-8 4v2h16v-2c0-2.66-5.33-4-8-4z' +
      'm6.08-7.95c.84 1.18.84 2.71 0 3.89l1.68 1.69c2.02-2.02 2.02-5.07 0-7.27l-1.68 1.69zM20.07 2l-1.63 1.63c2.77 3.02 ' +
      '2.77 7.56 0 10.74L20.07 16c3.9-3.89 3.91-9.95 0-14z',
    menu: 'M12 8c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2zm0 2c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm0 6c-1.1 ' +
      '0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2z',
  };
  const icon = (name) => {
    const svg = document.createElementNS(NS, 'svg');
    svg.setAttribute('viewBox', '0 0 24 24');
    svg.setAttribute('width', '24');
    svg.setAttribute('height', '24');
    svg.setAttribute('fill', 'currentColor');
    svg.setAttribute('aria-hidden', 'true');
    const p = document.createElementNS(NS, 'path');
    p.setAttribute('d', ICONS[name]);
    svg.appendChild(p);
    return svg;
  };

  // ---- VOT's bar -------------------------------------------------------------------------
  const votRoot = () => {
    const h = document.querySelector('vot-shadow-host');
    return h && h.shadowRoot;
  };
  const votBar = () => { const r = votRoot(); return r && r.querySelector('.vot-segmented-button'); };
  const votPart = (which) => {
    const bar = votBar();
    if (!bar) return null;
    if (which === 'translate') return bar.querySelector('.vot-translate-button');
    if (which === 'voices') return bar.querySelector('.vot-dropdown-arrow');
    const icons = [...bar.querySelectorAll('.vot-segment-only-icon')];
    if (which === 'subtitles') return icons.find((e) => /субтитр|subtitle/i.test(e.getAttribute('aria-label') || e.title || '')) || icons[0];
    if (which === 'menu') return icons.find((e) => /меню|menu/i.test(e.getAttribute('aria-label') || e.title || '')) || icons[icons.length - 1];
    return null;
  };
  // Touches in VOT's menu (scrolling it, its sliders) stay away from the player's own gestures.
  const guardMenu = () => {
    const r = votRoot();
    if (!r) return;
    for (const m of r.querySelectorAll('.vot-overlay__segmented-button-menu, .vot-voice-popover')) {
      if (m.__vtGuard) continue;
      m.__vtGuard = true;
      for (const ev of ['touchstart', 'touchmove', 'touchend', 'pointerdown', 'mousedown', 'click']) m.addEventListener(ev, (e) => e.stopPropagation());
    }
  };
  const supported = () => !!(votPart('translate') && votPart('subtitles') && votPart('menu'));

  // VOT's voice picker button (the arrow) exists only on its horizontal bar; the bar is hidden
  // anyway, so it is kept horizontal (in memory only) while the header button is in use.
  const keepRow = () => {
    const s = typeof __vtVotStore !== 'undefined' && __vtVotStore;
    if (s && s.settings.buttonPos !== 'default') s.setSettings('buttonPos', 'default');
  };
  const liveVoice = () => {
    const s = typeof __vtVotStore !== 'undefined' && __vtVotStore;
    return !!(s && s.settings.useLivelyVoice);
  };

  // Hides VOT's bar (its menu, a separate overlay, stays) while the header button is in place.
  // VOT hides its overlays after a while without activity on its bar, which is now never touched:
  // while its menu is open, the menu's overlay is kept on screen.
  const HIDE_CSS = '.vot-overlay__segmented-button{display:none!important}' +
    // (VOT's menu button says whether the menu is open: aria-expanded.)
    '.vot-overlay-root:has([aria-haspopup="dialog"][aria-expanded="true"]) .vot-overlay.vot-overlay__segmented-button-menu{' +
    'display:block!important;visibility:visible!important;opacity:1!important;pointer-events:auto!important}' +
    // The menu hangs under the player's top row, next to the header button, instead of where VOT
    // puts it for its bar (centred on the left edge in portrait, where its lower part went under the
    // time and the progress bar); taller than the player allows, it scrolls.
    // On Shorts it hangs at the top left, clear of the action bar on the right.
    '.vot-overlay.vot-overlay__segmented-button-menu{top:var(--vt-top)!important;bottom:auto!important;left:var(--vt-left)!important;' +
    'right:auto!important;transform:none!important;scale:1!important;max-width:var(--vt-width,none)!important;' +
    'max-height:calc(var(--vot-container-height,216px) - var(--vt-top) - var(--vt-bottom))!important;overflow-y:auto!important;' +
    'overscroll-behavior:contain;z-index:2147483647!important}' +
    '.vot-overlay__segmented-button-menu .vot-menu{max-height:none!important}' +
    // VOT's voice picker (standard / live voices), opened from the column, in the same place.
    '.vot-voice-popover{position:absolute!important;top:var(--vt-top)!important;left:var(--vt-left)!important;right:auto!important;' +
    'bottom:auto!important;transform:none!important;z-index:2147483647!important;visibility:visible!important;' +
    'opacity:1!important;pointer-events:auto!important;max-width:var(--vt-width,none)!important}';
  const PLACE_CSS = {
    watch: ':host{--vt-top:52px;--vt-left:56px;--vt-bottom:8px}',
    shorts: ':host{--vt-top:64px;--vt-left:8px;--vt-bottom:96px;--vt-width:calc(100% - 84px)}',
  };
  const hideBar = (on) => {
    const r = votRoot();
    if (!r) return;
    let st = r.querySelector(':scope > style.vt-vot-header');
    if (on && !st) {
      st = document.createElement('style');
      st.className = 'vt-vot-header';
      r.appendChild(st);
    } else if (!on && st) { st.remove(); return; }
    if (!on) return;
    const css = HIDE_CSS + PLACE_CSS[mode];
    if (st.textContent !== css) st.textContent = css;
  };

  // ---- header button and its column ------------------------------------------------------
  const BTN = 'width:48px;height:48px;padding:12px;margin:0;border:0;background:none;color:#fff;display:flex;' +
    'align-items:center;justify-content:center;cursor:pointer;flex:none;position:relative';
  let wrap = null; // everything of ours: the header group (watch) or the Shorts action bar
  let tray = null;
  let open = false;
  let mode = 'watch'; // or 'shorts'

  // The player toggles its controls on any tap and may swallow the click after a touch: buttons
  // act on the touch itself and keep their events to themselves (as the PiP button does).
  const onTap = (el, action) => {
    let last = 0;
    const fire = (e) => {
      e.preventDefault();
      e.stopPropagation();
      if (Date.now() - last < 600) return;
      last = Date.now();
      action();
    };
    for (const ev of ['touchstart', 'mousedown', 'pointerdown', 'pointerup', 'mouseup']) el.addEventListener(ev, (e) => e.stopPropagation());
    el.addEventListener('touchend', fire);
    el.addEventListener('click', fire);
  };

  const setOpen = (on) => {
    open = on;
    if (tray) tray.style.display = on ? 'flex' : 'none';
    const main = wrap && wrap.querySelector('.vt-vot-button');
    if (mode === 'shorts') {
      if (main) main.style.outline = on ? '2px solid rgba(255,255,255,.6)' : '';
      return;
    }
    // The top row is a layer of its own (z-index 2) and the bottom controls (time, progress bar)
    // come later at the same level: they would take the taps on the column's lower part. While the
    // column is open the top row is lifted above them.
    const top = wrap && wrap.parentElement;
    if (top) top.style.zIndex = on ? '20' : '';
    // The player hides its controls (visibility) a couple of seconds after the last touch it saw,
    // and it doesn't see touches on these buttons: the open column stays visible on its own.
    if (wrap) wrap.style.visibility = on ? 'visible' : '';
    if (main) main.style.background = on ? 'rgba(255,255,255,.15)' : 'none';
  };

  // Presses a VOT button the way its keyboard handler does (Enter): that path toggles translation
  // directly in any bar layout, where a touch on the vertical bar opens its voice picker instead.
  const press = (which) => {
    const el = votPart(which);
    if (el) el.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', bubbles: true, cancelable: true, composed: true }));
  };

  const item = (name, label, action) => {
    const b = document.createElement('button');
    b.type = 'button';
    b.className = 'vt-vot-item vt-vot-' + name;
    b.setAttribute('aria-label', label);
    b.title = label;
    b.style.cssText = BTN + ';border-radius:50%';
    b.appendChild(icon(name === 'translate' ? 'voice' : name));
    onTap(b, action);
    return b;
  };

  const makeTray = (pos) => {
    const t = document.createElement('div');
    t.className = 'vt-vot-tray';
    t.style.cssText = pos + ';z-index:1000;display:none;flex-direction:column;' +
      'background:rgba(0,0,0,.72);border-radius:24px;padding:2px 0';
    t.appendChild(item('voices', 'Голос перевода', () => { setOpen(false); press('voices'); }));
    t.appendChild(item('subtitles', 'Субтитры', () => press('subtitles')));
    t.appendChild(item('menu', 'Настройки перевода', () => { press('menu'); setOpen(false); }));
    for (const ev of ['touchstart', 'touchend', 'click', 'pointerdown']) t.addEventListener(ev, (e) => e.stopPropagation());
    return t;
  };

  // ---- Shorts: two buttons at the top of the action bar, built like its own (as "Авто") ----
  const shortsAction = (bar, like, cls, iconName, text, action) => {
    const likeButton = like.querySelector('button');
    const likeLabel = like.querySelector('.ytSpecButtonShapeWithLabelLabel');
    const likeSpan = likeLabel && likeLabel.querySelector('span');
    const box = document.createElement('div');
    box.className = 'vt-vot-short ' + like.className.split(' ').filter((c) => /ActionButton/.test(c)).join(' ');
    box.style.position = 'relative';
    const label = document.createElement('label');
    label.className = like.querySelector('label') ? like.querySelector('label').className : '';
    const b = document.createElement('button');
    b.type = 'button';
    b.className = cls + ' ' + (likeButton ? likeButton.className : '');
    b.setAttribute('aria-label', text);
    b.style.color = '#fff';
    const iconBox = document.createElement('div');
    iconBox.className = likeButton && likeButton.firstElementChild ? likeButton.firstElementChild.className : '';
    iconBox.style.cssText = 'display:flex;align-items:center;justify-content:center';
    iconBox.appendChild(icon(iconName));
    b.appendChild(iconBox);
    const lab = document.createElement('div');
    lab.className = likeLabel ? likeLabel.className : '';
    const span = document.createElement('span');
    span.className = likeSpan ? likeSpan.className : '';
    span.setAttribute('role', 'text');
    span.textContent = text;
    lab.appendChild(span);
    label.append(b, lab);
    box.appendChild(label);
    onTap(b, action);
    return box;
  };
  const buildShorts = (bar, like) => {
    wrap = document.createElement('div');
    wrap.className = 'vt-vot-header vt-vot-shorts';
    wrap.style.cssText = 'display:contents';
    const tr = shortsAction(bar, like, 'vt-vot-button', 'translate', 'Перевод', () => setOpen(!open));
    tray = makeTray('position:absolute;right:calc(100% + 8px);top:0');
    tr.appendChild(tray);
    const mic = shortsAction(bar, like, 'vt-vot-translate', 'voice', 'Озвучка', () => { setOpen(false); press('translate'); });
    wrap.append(tr, mic);
    bar.appendChild(wrap);
    setOpen(false);
  };

  const build = (top) => {
    wrap = document.createElement('div');
    wrap.className = 'vt-vot-header';
    // The player's top buttons are a block pinned to the right. The button goes inside that block
    // (taps there don't toggle the player's controls) but is drawn at the player's left edge;
    // place() keeps it there when the block's width changes.
    wrap.style.cssText = 'position:absolute;top:0;left:0;display:flex;align-items:flex-start';
    const main = document.createElement('button');
    main.type = 'button';
    main.className = 'vt-vot-button';
    main.setAttribute('aria-label', 'Закадровый перевод');
    main.title = 'Закадровый перевод';
    main.style.cssText = BTN + ';border-radius:50%';
    main.appendChild(icon('translate'));
    onTap(main, () => setOpen(!open));

    tray = makeTray('position:absolute;left:0;top:48px');

    // Translation on/off sits right next to it: one tap, no menu.
    const toggle = item('translate', 'Перевести видео', () => { setOpen(false); press('translate'); });
    wrap.appendChild(main);
    wrap.appendChild(toggle);
    wrap.appendChild(tray);
    top.insertBefore(wrap, top.firstChild);
    setOpen(false);
  };

  const place = (top) => {
    // Newer players stretch the top row across the player, title on the left: the buttons simply
    // come first in that row and the title moves over.
    if (top.querySelector(':scope > .player-controls-top-right')) {
      if (wrap.style.position !== 'relative') { wrap.style.position = 'relative'; wrap.style.left = ''; wrap.style.flex = 'none'; }
      return;
    }
    if (wrap.style.position !== 'absolute') { wrap.style.position = 'absolute'; wrap.style.flex = ''; }
    const layer = top.parentElement && top.parentElement.closest('.player-controls-content') || document.getElementById('movie_player');
    if (!layer) return;
    const left = Math.round(layer.getBoundingClientRect().left - top.getBoundingClientRect().left + 4);
    if (wrap.style.left !== left + 'px') wrap.style.left = left + 'px';
  };

  // Short Android toasts about the translation, since VOT's own bar (which shows its progress) is
  // hidden: started, VOT's progress text ("Перевод займёт около минуты"), ready, failed, off.
  const toast = (text) => {
    try { window.ViewTubeNative && window.ViewTubeNative.postMessage(JSON.stringify({ type: 'toast', text: String(text).slice(0, 120) })); } catch (e) {}
  };
  let lastStatus = null;
  let lastLabel = '';
  const announce = (status, label) => {
    if (lastStatus === null) { lastStatus = status; lastLabel = label; return; } // page load, not a change
    if (status !== lastStatus) {
      if (status === 'loading') toast('Закадровый перевод: запрашиваю перевод…');
      else if (status === 'success') toast('Закадровый перевод включён');
      else if (status === 'error') toast('Перевод не удался' + (label ? ': ' + label : ''));
      else if (lastStatus === 'success') toast('Закадровый перевод выключен');
    } else if (status === 'loading' && label && label !== lastLabel && !/^перевести/i.test(label)) {
      toast(label);
    }
    lastStatus = status;
    lastLabel = label;
  };
  // A new video starts with no translation; its first state isn't news either.
  let lastVideo = '';

  // State of VOT's translate button: none / loading / success / error.
  // Blue for standard voices, Yandex's orange-red for live ones (as VOT tells them apart).
  const COLORS = { loading: '#ffd54f', success: '#3ea6ff', live: '#fc3f1d', error: '#ff6b6b' };
  const syncState = () => {
    if (!wrap) return;
    const bar = votBar();
    const t = votPart('translate');
    const status = bar && (bar.dataset.loading === 'true' ? 'loading' : bar.dataset.status);
    const label0 = (t && t.textContent.trim()) || '';
    const color = (status === 'success' && /жив|live/i.test(label0) ? COLORS.live : COLORS[status]) || '';
    const tb = wrap.querySelector('.vt-vot-translate');
    tb.style.color = color || '#fff';
    if (mode === 'shorts') tb.style.background = color ? 'rgba(255,255,255,.2)' : '';
    const label = (t && t.textContent.trim()) || 'Перевести видео';
    const video = location.pathname + (new URLSearchParams(location.search).get('v') || '');
    if (video !== lastVideo) { lastVideo = video; lastStatus = null; }
    announce(status || 'none', label);
    tb.title = label;
    tb.setAttribute('aria-label', label);
    const sub = votPart('subtitles');
    const subOn = sub && (sub.getAttribute('aria-pressed') === 'true' || sub.dataset.active === 'true' || sub.classList.contains('vot-segment-active'));
    tray.querySelector('.vt-vot-subtitles').style.color = subOn ? '#3ea6ff' : '#fff';
    const vb = tray.querySelector('.vt-vot-voices');
    if (vb) {
      vb.style.color = liveVoice() ? COLORS.live : '#fff';
      vb.title = liveVoice() ? 'Голос перевода: живые голоса' : 'Голос перевода: обычные голоса';
      vb.setAttribute('aria-label', vb.title);
    }
  };

  const drop = () => {
    if (wrap && wrap.isConnected) wrap.remove();
    wrap = null; tray = null; open = false;
  };
  const tick = () => {
    if (!supported()) { drop(); hideBar(false); return; }
    if (location.pathname === '/watch') {
      const top = document.querySelector('#player-container-id .player-controls-top');
      if (!top) { drop(); hideBar(false); return; }
      if (mode !== 'watch' || (wrap && wrap.parentElement !== top)) drop();
      mode = 'watch';
      if (!wrap) build(top);
      place(top);
    } else if (location.pathname.startsWith('/shorts/')) {
      // The action bar of the Short on screen (each Short has its own).
      const bar = [...document.querySelectorAll('reel-action-bar-view-model')].find((b) => {
        const r = b.getBoundingClientRect();
        return r.height > 0 && r.top < innerHeight && r.bottom > 0;
      });
      const like = bar && bar.querySelector('like-button-view-model');
      if (!like) { drop(); hideBar(false); return; }
      if (mode !== 'shorts' || (wrap && wrap.parentElement !== bar)) drop();
      mode = 'shorts';
      if (!wrap) buildShorts(bar, like);
      // At the bottom of the bar, right above "Авто" (js/shorts-auto.js), which may come later.
      const auto = bar.querySelector(':scope > .vt-shorts-auto');
      if (auto ? wrap.nextElementSibling !== auto : wrap !== bar.lastElementChild) bar.insertBefore(wrap, auto);
    } else { drop(); hideBar(false); return; }
    hideBar(true);
    keepRow();
    guardMenu();
    syncState();
  };
  setInterval(tick, 500);

  // Closes the column when the player hides its controls or the user taps elsewhere.
  document.addEventListener('touchstart', (e) => {
    if (open && wrap && !wrap.contains(e.target)) setOpen(false);
  }, true);
})();
