// ViewTube: how Voice Over Translation's bar looks in the app.
//  - Position. Until the user picks one (VOT's "Button position" setting, or dragging the bar, both
//    of which VOT saves as "buttonPos"), the bar sits at the middle of the player's left edge in
//    portrait, as VOT's compact column (the horizontal bar would cover the middle of the short
//    player), and at VOT's default place at the top in landscape and full screen. Only VOT's
//    in-memory setting is changed, so the settings menu shows it and nothing is saved. A saved
//    choice is left to VOT, in every orientation.
//  - Size: the bar and its menus are drawn at 90%; subtitles keep VOT's own size setting.
(() => {
  if (!__vtVotStore) return;

  // Earlier versions set the position themselves; a position dragged while trying them out
  // shouldn't pin the bar from now on.
  try {
    if (!localStorage.getItem('vtVotLayout')) {
      localStorage.removeItem('buttonPos');
      localStorage.setItem('vtVotLayout', '1');
    }
  } catch (e) {}

  const chosen = () => { try { return localStorage.getItem('buttonPos') !== null; } catch (e) { return true; } };
  const want = () => (window.innerWidth > window.innerHeight ? 'default' : 'leftCenter');
  const apply = () => {
    // With the header button (vot/header.js) VOT's bar is hidden and header.js keeps it horizontal.
    if (document.querySelector('.vt-vot-header')) return;
    if (chosen()) return;
    const s = __vtVotStore;
    const pos = want();
    if (s.settings.buttonPos !== pos) s.setSettings('buttonPos', pos);
  };

  // VOT loads its saved settings asynchronously after start, so keep applying for a while, and
  // again for a moment after each rotation (resize events can come before the new size is known).
  let until = Date.now() + 15000;
  let last = want();
  const onResize = () => {
    const now = want();
    if (now === last) return;
    last = now;
    until = Date.now() + 2000;
    apply();
  };
  window.addEventListener('resize', onResize);
  if (screen.orientation) screen.orientation.addEventListener('change', () => setTimeout(onResize, 300));

  // 90% size: the CSS "scale" property composes with the transform VOT positions the bar with;
  // the origin is the edge the bar is anchored to, so it shrinks in place.
  const CSS =
    '.vot-overlay{scale:.9;transform-origin:50% 50%}' +
    '.vot-overlay[data-position="default"]{transform-origin:50% 0}' +
    '.vot-overlay[data-position="left"],.vot-overlay[data-position="leftCenter"]{transform-origin:0 50%}' +
    '.vot-overlay[data-position="right"],.vot-overlay[data-position="rightCenter"]{transform-origin:100% 50%}' +
    // Centred columns are lifted a little so they clear the time and the progress bar below.
    '.vot-overlay__segmented-button[data-position="leftCenter"],.vot-overlay__segmented-button[data-position="rightCenter"]{translate:0 -20px}';
  const style = () => {
    const host = document.querySelector('vot-shadow-host');
    const root = host && host.shadowRoot;
    if (!root || root.querySelector(':scope > style.vt-vot-scale')) return;
    const st = document.createElement('style');
    st.className = 'vt-vot-scale';
    st.textContent = CSS;
    root.appendChild(st);
  };

  setInterval(() => {
    onResize();
    if (Date.now() < until) apply();
    style();
  }, 500);
  apply();
  style();
})();
