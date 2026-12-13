// ViewTube: closes the "Open in the YouTube app" dialogs that m.youtube.com puts over Shorts.
// They are built from yt-enforcement-message-view-model inside a modal <dialog>; hiding them with
// CSS is not enough because a modal dialog makes the rest of the page inert. Only dialogs that
// offer their own close (icon-only) button are touched — i.e. ones the user may dismiss anyway.
(() => {
  if (window.__vtUpsell || location.hostname !== 'm.youtube.com') return;
  window.__vtUpsell = true;

  const closeButtonOf = (dialog) => {
    const candidates = dialog.querySelectorAll('button, [role="button"]');
    for (const b of candidates) {
      if (b.textContent.trim() === '' && b.querySelector('svg, yt-icon, c3-icon, .yt-icon-shape')) return b;
    }
    return null;
  };

  const check = () => {
    for (const vm of document.querySelectorAll('yt-enforcement-message-view-model')) {
      const dialog = vm.closest('dialog, tp-yt-paper-dialog, ytm-dialog, .dialog-container');
      if (!dialog) continue;
      const btn = closeButtonOf(dialog);
      if (btn) {
        btn.click();
        if (dialog.tagName === 'DIALOG' && dialog.open) setTimeout(() => { try { dialog.open && dialog.close(); } catch (e) {} }, 300);
      }
    }
  };

  let queued = false;
  const schedule = () => {
    if (queued) return;
    queued = true;
    setTimeout(() => { queued = false; check(); }, 150);
  };
  // Observe the Document node itself: at document-start <html> may not exist yet.
  new MutationObserver(schedule).observe(document, { childList: true, subtree: true });
})();
