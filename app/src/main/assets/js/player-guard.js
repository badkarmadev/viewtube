// ViewTube player guard — last line of defence.
// Filters remove ads from the player responses before the player sees them; when YouTube still
// manages to play one (server-side inserted ads, new response shapes), this mutes it, runs it at
// 16x and presses "Skip" as soon as the button exists. It never seeks, so content is never skipped.
(() => {
  if (window.__vtPlayerGuard) return;
  window.__vtPlayerGuard = true;

  const SKIP = [
    '.ytp-ad-skip-button',
    '.ytp-ad-skip-button-modern',
    '.ytp-skip-ad-button',
    '.ytp-ad-skip-button-slot button',
    'button.ytp-ad-skip-button-container',
  ].join(',');

  let player = null;
  let inAd = false;
  let saved = null;

  const isAd = (p) => p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting');

  const onChange = () => {
    if (!player) return;
    const video = player.querySelector('video');
    const ad = isAd(player);
    if (ad && video) {
      if (!inAd) saved = { muted: video.muted, rate: video.playbackRate };
      try { video.muted = true; } catch (e) {}
      try { video.playbackRate = 16; } catch (e) {}
      player.querySelectorAll(SKIP).forEach((b) => { try { b.click(); } catch (e) {} });
    } else if (inAd && video && saved) {
      try { video.playbackRate = saved.rate || 1; } catch (e) {}
      try { video.muted = saved.muted; } catch (e) {}
      saved = null;
    }
    inAd = ad;
  };

  const observer = new MutationObserver(onChange);

  const attach = () => {
    const p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
    if (p && p !== player) {
      observer.disconnect();
      player = p;
      inAd = false;
      observer.observe(p, { attributes: true, attributeFilter: ['class'], childList: true, subtree: true });
      onChange();
    }
  };

  // The player element is created lazily and replaced on some navigations.
  setInterval(attach, 1000);
  setInterval(() => { if (inAd) onChange(); }, 250);
  document.addEventListener('DOMContentLoaded', attach);
})();
