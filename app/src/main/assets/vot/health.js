// ViewTube: tells the app whether Voice Over Translation came up (VotUpdater drops a downloaded
// version that doesn't). Reported once: ok when VOT's bar appears on a video page; not ok when it
// hasn't 25 s into a video page with a playing player, or when VOT's start threw (__vtVotError).
(() => {
  let sent = false;
  const send = (ok) => {
    if (sent) return;
    sent = true;
    try { window.ViewTubeNative && window.ViewTubeNative.postMessage(JSON.stringify({ type: 'vot', ok, v: '__VOT_VERSION__' })); } catch (e) {}
  };
  if (__vtVotError) { send(false); return; }
  let waited = 0;
  const t = setInterval(() => {
    if (sent) { clearInterval(t); return; }
    const h = document.querySelector('vot-shadow-host');
    if (h && h.shadowRoot && h.shadowRoot.querySelector('.vot-translate-button')) { send(true); return; }
    const v = document.querySelector('#movie_player video');
    if (location.pathname === '/watch' && v && v.currentTime > 0 && (waited += 1) >= 25) send(false);
  }, 1000);
})();
