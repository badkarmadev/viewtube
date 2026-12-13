// ViewTube: Shorts go on to the next one by themselves when they end (instead of looping).
// A toggle ("Авто") sits in the Shorts action bar under the other buttons; the choice is kept.
(() => {
  if (window.__vtShortsAuto || window.top !== window || !/(^|\.)youtube\.com$/.test(location.hostname)) return;
  window.__vtShortsAuto = true;

  const KEY = 'vtShortsAuto';
  const enabled = () => { try { return localStorage.getItem(KEY) !== '0'; } catch (e) { return true; } }; // on by default
  const setEnabled = (on) => { try { localStorage.setItem(KEY, on ? '1' : '0'); } catch (e) {} };
  const onShorts = () => location.pathname.startsWith('/shorts/');

  // Next Short: the page itself moves on with the down arrow key.
  const next = () => document.dispatchEvent(new KeyboardEvent('keydown', {
    key: 'ArrowDown', code: 'ArrowDown', keyCode: 40, which: 40, bubbles: true,
  }));

  // A Short loops: "ended" never fires; the time jumping from the end back to the start does.
  let lastT = 0;
  let lastPath = '';
  document.addEventListener('timeupdate', (e) => {
    const v = e.target;
    if (!onShorts() || !(v instanceof HTMLVideoElement)) return;
    if (location.pathname !== lastPath) { lastPath = location.pathname; lastT = 0; }
    const t = v.currentTime;
    const d = v.duration;
    const wrapped = isFinite(d) && d > 1 && lastT > d - 1 && t < 0.7;
    lastT = t;
    if (wrapped && enabled() && !v.paused) next();
  }, true);
  document.addEventListener('ended', (e) => {
    if (onShorts() && e.target instanceof HTMLVideoElement && enabled()) next();
  }, true);

  // ---- toggle in the action bar (DOM calls: YouTube enforces Trusted Types) ----------------
  const ICON = 'M18 6.41 16.59 5 12 9.58 7.41 5 6 6.41l6 6zm0 6.59-1.41-1.41L12 16.17l-4.59-4.58L6 13l6 6z';
  const makeIcon = () => {
    const NS = 'http://www.w3.org/2000/svg';
    const svg = document.createElementNS(NS, 'svg');
    svg.setAttribute('viewBox', '0 0 24 24');
    svg.setAttribute('width', '24');
    svg.setAttribute('height', '24');
    svg.setAttribute('fill', 'currentColor');
    const p = document.createElementNS(NS, 'path');
    p.setAttribute('d', ICON);
    svg.appendChild(p);
    return svg;
  };
  const addToggle = () => {
    if (!onShorts()) return;
    const bar = document.querySelector('reel-action-bar-view-model');
    const like = bar && bar.querySelector('like-button-view-model');
    if (!like) return;
    let box = bar.querySelector(':scope > .vt-shorts-auto');
    if (!box) {
      const likeButton = like.querySelector('button');
      const likeLabel = like.querySelector('.ytSpecButtonShapeWithLabelLabel');
      const likeSpan = likeLabel && likeLabel.querySelector('span');
      box = document.createElement('div');
      box.className = 'vt-shorts-auto ' + like.className.split(' ').filter((c) => /ActionButton/.test(c)).join(' ');
      const label = document.createElement('label');
      label.className = like.querySelector('label') ? like.querySelector('label').className : '';
      const b = document.createElement('button');
      b.type = 'button';
      b.className = likeButton ? likeButton.className : '';
      b.setAttribute('aria-label', 'Автопереключение Shorts');
      const iconBox = document.createElement('div');
      iconBox.className = likeButton && likeButton.firstElementChild ? likeButton.firstElementChild.className : '';
      iconBox.style.cssText = 'display:flex;align-items:center;justify-content:center';
      iconBox.appendChild(makeIcon());
      b.appendChild(iconBox);
      const lab = document.createElement('div');
      lab.className = likeLabel ? likeLabel.className : '';
      const span = document.createElement('span');
      span.className = likeSpan ? likeSpan.className : '';
      span.setAttribute('role', 'text');
      lab.appendChild(span);
      label.append(b, lab);
      box.appendChild(label);
      let fired = 0;
      const toggle = (e) => {
        e.preventDefault();
        e.stopPropagation();
        if (Date.now() - fired < 600) return;
        fired = Date.now();
        setEnabled(!enabled());
        render(box);
      };
      for (const ev of ['touchstart', 'mousedown', 'pointerdown', 'pointerup', 'mouseup']) b.addEventListener(ev, (e) => e.stopPropagation());
      b.addEventListener('touchend', toggle);
      b.addEventListener('click', toggle);
      bar.appendChild(box);
    }
    render(box);
  };
  const render = (box) => {
    const on = enabled();
    const b = box.querySelector('button');
    if (b.getAttribute('aria-pressed') === String(on)) return;
    b.setAttribute('aria-pressed', String(on));
    // On: YouTube-red plate; off: dimmed.
    b.style.background = on ? '#ff0033' : '';
    b.style.color = '#fff';
    b.style.opacity = on ? '1' : '.6';
    box.querySelector('span').textContent = 'Авто';
    b.setAttribute('aria-label', on ? 'Автопереключение Shorts: вкл.' : 'Автопереключение Shorts: выкл.');
  };
  setInterval(addToggle, 700);
})();
