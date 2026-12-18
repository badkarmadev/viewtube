// ViewTube: where Voice Over Translation's bar sits. In portrait the player is short, and VOT's
// default horizontal bar covers its middle; on the right edge VOT lays it out as a compact
// vertical column. In landscape (and full screen) it goes back to VOT's default bar at the top.
// Set when the orientation changes and while VOT starts up (it loads its saved settings
// asynchronously); a position dragged by hand stays until the next rotation.
(() => {
  if (!__vtVotStore) return;
  const want = () => (window.innerWidth > window.innerHeight ? 'default' : 'rightCenter');
  const apply = () => {
    const s = __vtVotStore;
    const pos = want();
    if (s.settings.buttonPos !== pos) s.setSettings('buttonPos', pos);
  };
  let until = Date.now() + 15000;
  let last = want();
  const onResize = () => {
    const now = want();
    if (now === last) return;
    last = now;
    until = Date.now() + 2000; // the player re-lays out for a moment after a rotation
    apply();
  };
  window.addEventListener('resize', onResize);
  // Resize events can come before the new size is known; a cheap check catches that.
  setInterval(() => {
    onResize();
    if (Date.now() < until) apply();
  }, 500);
  if (screen.orientation) screen.orientation.addEventListener('change', () => setTimeout(onResize, 300));
  apply();
})();
