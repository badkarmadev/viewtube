// ViewTube: Return YouTube Dislike.
//  - watch page: like and dislike counts next to YouTube's own buttons;
//  - Shorts: m.youtube.com has no dislike button there, so one is added under "like", with the
//    count; pressing it dislikes through YouTube's own API (the signed-in account), like the site.
// Counts come from the app (ReturnYouTubeDislike.kt) via window.__vtVotes(id, likes, dislikes).
(() => {
  if (window.__vtRyd || window.top !== window || !/(^|\.)youtube\.com$/.test(location.hostname)) return;
  window.__vtRyd = true;

  const post = (o) => { try { window.ViewTubeNative && window.ViewTubeNative.postMessage(JSON.stringify(o)); } catch (e) {} };
  const votes = {}; // id -> {likes, dislikes}
  const asked = new Set();
  const fmt = (n) => {
    try { return new Intl.NumberFormat('ru-RU', { notation: 'compact', maximumFractionDigits: 1 }).format(n); } catch (e) { return String(n); }
  };
  window.__vtVotes = (id, likes, dislikes) => { votes[id] = { likes, dislikes }; render(); };

  const currentId = () => {
    if (location.pathname === '/watch') return new URLSearchParams(location.search).get('v') || '';
    const m = location.pathname.match(/^\/shorts\/([A-Za-z0-9_-]{11})/);
    return m ? m[1] : '';
  };
  /** The counts shown include this page's own vote, made after they were fetched. */
  const myVote = {}; // id -> 'like' | 'dislike' | ''

  // ---- icons (DOM calls: YouTube enforces Trusted Types) -----------------------------------
  const DISLIKE_OUTLINE = 'M15 3H6c-.83 0-1.54.5-1.84 1.22l-3.02 7.05c-.09.23-.14.47-.14.73v2c0 1.1.9 2 2 2h6.31l-.95 ' +
    '4.57-.03.32c0 .41.17.79.44 1.06L9.83 23l6.59-6.59c.36-.36.58-.86.58-1.41V5c0-1.1-.9-2-2-2zm0 12l-4.34 4.34L12 14H3v-2l3-7h9v10zm4-12h4v12h-4z';
  const DISLIKE_FILLED = 'M15 3H6c-.83 0-1.54.5-1.84 1.22l-3.02 7.05c-.09.23-.14.47-.14.73v2c0 1.1.9 2 2 2h6.31l-.95 ' +
    '4.57-.03.32c0 .41.17.79.44 1.06L9.83 23l6.59-6.59c.36-.36.58-.86.58-1.41V5c0-1.1-.9-2-2-2zm4 0v12h4V3h-4z';
  const icon = (d) => {
    const NS = 'http://www.w3.org/2000/svg';
    const svg = document.createElementNS(NS, 'svg');
    svg.setAttribute('viewBox', '0 0 24 24');
    svg.setAttribute('width', '24');
    svg.setAttribute('height', '24');
    svg.setAttribute('fill', 'currentColor');
    const p = document.createElementNS(NS, 'path');
    p.setAttribute('d', d);
    svg.appendChild(p);
    return svg;
  };

  // ---- watch page: counts on the existing buttons --------------------------------------
  const countSpan = (button) => {
    let s = button.querySelector(':scope > .vt-ryd-count');
    if (!s) {
      s = document.createElement('span');
      s.className = 'vt-ryd-count';
      s.style.cssText = 'margin-left:6px;font:500 14px/1 Roboto,Arial,sans-serif;white-space:nowrap';
      button.appendChild(s);
      button.style.width = 'auto';
      button.style.paddingLeft = '12px';
      button.style.paddingRight = '14px';
    }
    return s;
  };
  const renderWatch = (id) => {
    const v = votes[id];
    if (!v) return;
    const bar = document.querySelector('ytm-slim-video-action-bar-renderer, .slim-video-action-bar-actions') || document;
    const likeBtn = bar.querySelector('like-button-view-model button');
    const dislikeBtn = bar.querySelector('dislike-button-view-model button');
    if (!likeBtn || !dislikeBtn || likeBtn.closest('reel-action-bar-view-model')) return;
    // Own vote, read from the buttons, on top of the fetched counts.
    const liked = likeBtn.getAttribute('aria-pressed') === 'true';
    const disliked = dislikeBtn.getAttribute('aria-pressed') === 'true';
    if (myVote[id] === undefined) myVote[id] = liked ? 'like' : disliked ? 'dislike' : '';
    const base = myVote[id];
    const likes = v.likes + (liked ? 1 : 0) - (base === 'like' ? 1 : 0);
    const dislikes = v.dislikes + (disliked ? 1 : 0) - (base === 'dislike' ? 1 : 0);
    // Only the dislike count: the bar hides buttons that do not fit, and the like count is
    // already in the line above ("N отметок «Нравится»").
    void likes;
    // The compact bar folds buttons that do not fit; dislike must stay (there is room for it).
    const host = dislikeBtn.closest('dislike-button-view-model');
    if (host && host.classList.contains('ytCompactifyVideoActionBarViewModelHidden')) {
      host.classList.remove('ytCompactifyVideoActionBarViewModelHidden');
    }
    const d = countSpan(dislikeBtn);
    if (d.textContent !== fmt(dislikes)) d.textContent = fmt(dislikes);
  };

  // ---- Shorts: our own dislike button under "like" -------------------------------------
  const shortsState = {}; // id -> pressed
  const renderShorts = (id) => {
    const bar = document.querySelector('reel-action-bar-view-model');
    const like = bar && bar.querySelector('like-button-view-model');
    if (!like) return;
    let box = bar.querySelector(':scope > .vt-ryd-short');
    const likeButton = like.querySelector('button');
    const likeLabel = like.querySelector('.ytSpecButtonShapeWithLabelLabel');
    if (!box) {
      box = document.createElement('div');
      box.className = 'vt-ryd-short ' + like.className.split(' ').filter((c) => /ActionButton/.test(c)).join(' ');
      const label = document.createElement('label');
      label.className = like.querySelector('label') ? like.querySelector('label').className : '';
      const b = document.createElement('button');
      b.type = 'button';
      b.className = likeButton ? likeButton.className : '';
      b.setAttribute('aria-label', 'Не нравится');
      const iconBox = document.createElement('div');
      iconBox.className = likeButton && likeButton.firstElementChild ? likeButton.firstElementChild.className : '';
      iconBox.style.cssText = 'display:flex;align-items:center;justify-content:center';
      b.appendChild(iconBox);
      const lab = document.createElement('div');
      lab.className = likeLabel ? likeLabel.className : '';
      const span = document.createElement('span');
      const likeSpan = likeLabel && likeLabel.querySelector('span');
      span.className = likeSpan ? likeSpan.className : '';
      span.setAttribute('role', 'text');
      lab.appendChild(span);
      label.append(b, lab);
      box.appendChild(label);
      let fired = 0;
      const press = (e) => {
        e.preventDefault();
        e.stopPropagation();
        if (Date.now() - fired < 600) return;
        fired = Date.now();
        toggleShortDislike(box.dataset.id);
      };
      for (const ev of ['touchstart', 'mousedown', 'pointerdown', 'pointerup', 'mouseup']) b.addEventListener(ev, (e) => e.stopPropagation());
      b.addEventListener('touchend', press);
      b.addEventListener('click', press);
      like.insertAdjacentElement('afterend', box);
    }
    const pressed = !!shortsState[id];
    const b = box.querySelector('button');
    if (box.dataset.id !== id || box.dataset.pressed !== String(pressed)) {
      box.dataset.id = id;
      box.dataset.pressed = String(pressed);
      b.setAttribute('aria-pressed', String(pressed));
      const iconBox = b.firstElementChild;
      iconBox.replaceChildren(icon(pressed ? DISLIKE_FILLED : DISLIKE_OUTLINE));
    }
    const v = votes[id];
    const text = v ? fmt(v.dislikes + (pressed ? 1 : 0)) : 'Не нравится';
    const span = box.querySelector('span');
    if (span.textContent !== text) span.textContent = text;
  };

  // ---- voting through YouTube's own API (InnerTube, the signed-in session) ---------------
  const sha1 = async (s) => {
    const buf = await crypto.subtle.digest('SHA-1', new TextEncoder().encode(s));
    return [...new Uint8Array(buf)].map((x) => x.toString(16).padStart(2, '0')).join('');
  };
  const cookie = (name) => (document.cookie.match(new RegExp('(?:^|; )' + name + '=([^;]*)')) || [])[1];
  const innertube = async (path, videoId) => {
    const cfg = window.ytcfg;
    const sapisid = cookie('SAPISID') || cookie('__Secure-3PAPISID');
    if (!cfg || !cfg.get('LOGGED_IN') || !sapisid) throw new Error('signed-out');
    const ts = Math.floor(Date.now() / 1000);
    const origin = location.origin;
    const headers = {
      'Content-Type': 'application/json',
      Authorization: 'SAPISIDHASH ' + ts + '_' + (await sha1(ts + ' ' + sapisid + ' ' + origin)),
      'X-Origin': origin,
      'X-Goog-AuthUser': String(cfg.get('SESSION_INDEX') || 0),
      'X-Youtube-Client-Name': String(cfg.get('INNERTUBE_CONTEXT_CLIENT_NAME') || ''),
      'X-Youtube-Client-Version': String(cfg.get('INNERTUBE_CONTEXT_CLIENT_VERSION') || ''),
    };
    const res = await fetch('/youtubei/v1/' + path + '?prettyPrint=false&key=' + encodeURIComponent(cfg.get('INNERTUBE_API_KEY')), {
      method: 'POST',
      credentials: 'include',
      headers,
      body: JSON.stringify({ context: cfg.get('INNERTUBE_CONTEXT'), target: { videoId } }),
    });
    if (!res.ok) throw new Error('HTTP ' + res.status);
  };
  const toggleShortDislike = async (id) => {
    if (!id) return;
    const next = !shortsState[id];
    shortsState[id] = next; // optimistic, reverted on failure
    render();
    try {
      await innertube(next ? 'like/dislike' : 'like/removelike', id);
    } catch (e) {
      shortsState[id] = !next;
      render();
      notice(String(e.message) === 'signed-out' ? 'Войдите в аккаунт, чтобы ставить отметки' : 'Не удалось поставить отметку');
    }
  };
  const notice = (text) => {
    const n = document.createElement('div');
    n.textContent = text;
    n.style.cssText = 'position:fixed;left:50%;bottom:96px;transform:translateX(-50%);z-index:2147483647;padding:10px 16px;' +
      'border-radius:8px;background:rgba(0,0,0,.85);color:#fff;font:500 14px/1.3 Roboto,Arial,sans-serif;max-width:80vw;text-align:center';
    document.body.appendChild(n);
    setTimeout(() => n.remove(), 3000);
  };

  // ---- loop --------------------------------------------------------------------------------
  const render = () => {
    const id = currentId();
    if (!id) return;
    if (!votes[id] && !asked.has(id)) { asked.add(id); post({ type: 'ryd', id }); }
    try {
      if (location.pathname === '/watch') renderWatch(id);
      else renderShorts(id);
    } catch (e) {}
  };
  setInterval(render, 500); // SPA navigation, swiping Shorts, the bar being re-rendered
})();
