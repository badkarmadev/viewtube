// ViewTube: the page's theme for the app and for our own CSS.
//  - `--vt-page-bg` / `--vt-page-fg` on <html>: the page's real background and text colours
//    (YouTube exposes no variables for them), used by the top bar fix in custom.txt;
//  - {type:'theme', dark, mode} to the app: window / status bar / splash follow the page; `mode`
//    is the account's choice in YouTube settings (PREF cookie f6): 'dark', 'light' or 'system'.
(() => {
  if (window.__vtTheme || window.top !== window || !/(^|\.)youtube\.com$/.test(location.hostname)) return;
  window.__vtTheme = true;

  const post = (o) => { try { window.ViewTubeNative && window.ViewTubeNative.postMessage(JSON.stringify(o)); } catch (e) {} };
  const mode = () => {
    const m = document.cookie.match(/(?:^|; )PREF=([^;]*)/);
    const f6 = m && (decodeURIComponent(m[1]).match(/(?:^|&)f6=([0-9a-fA-F]+)/) || [])[1];
    const bits = f6 ? parseInt(f6, 16) : 0;
    return bits & 0x400 ? 'dark' : bits & 0x80000 ? 'light' : 'system';
  };
  let last = '';
  const check = () => {
    const html = document.documentElement;
    if (!html || !document.body) return;
    const bg = getComputedStyle(html).backgroundColor;
    const rgb = (bg.match(/\d+(\.\d+)?/g) || []).map(Number);
    if (rgb.length < 3 || (rgb.length > 3 && rgb[3] === 0)) return; // not styled yet
    if (html.style.getPropertyValue('--vt-page-bg') !== bg) html.style.setProperty('--vt-page-bg', bg);
    const fg = getComputedStyle(html).color;
    if (html.style.getPropertyValue('--vt-page-fg') !== fg) html.style.setProperty('--vt-page-fg', fg);
    const dark = 0.299 * rgb[0] + 0.587 * rgb[1] + 0.114 * rgb[2] < 128;
    const key = dark + '|' + mode();
    if (key === last) return;
    last = key;
    post({ type: 'theme', dark, mode: mode() });
  };
  new MutationObserver(check).observe(document.documentElement, { attributes: true });
  document.addEventListener('DOMContentLoaded', check);
  setInterval(check, 1000);
})();
