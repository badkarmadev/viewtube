// ViewTube: the userscript-manager API that Voice Over Translation needs, without a manager.
// Defined as locals of the wrapper the app puts around this file and vot.user.js, so only VOT
// sees them. Settings stay in the page's localStorage (VOT's own fallback when the manager has
// no storage). Cross-origin requests (Yandex translation API, its proxy, audio) go through the
// app: ViewTubeNative.postMessage({type:'gmxhr'}) → GmXhr.kt → a reply on the same channel.
const GM_info = {
  scriptHandler: 'ViewTube',
  version: '__APP_VERSION__',
  script: { name: '[VOT] - Voice Over Translation', version: '__VOT_VERSION__' },
};

// Error reports to the VOT authors are off unless the user turns them on in VOT's settings.
try { if (localStorage.getItem('sendErrorReports') === null) localStorage.setItem('sendErrorReports', 'false'); } catch (e) {}

const GM_addStyle = (css) => {
  const s = document.createElement('style');
  s.textContent = css;
  (document.head || document.documentElement).appendChild(s);
  return s;
};

const GM_notification = () => {};

const GM_xmlhttpRequest = (() => {
  const pending = new Map();
  let seq = 0;
  const native = () => window.ViewTubeNative;

  const listen = () => {
    const n = native();
    if (!n || n.__vtGm) return;
    n.__vtGm = true;
    n.addEventListener('message', (ev) => {
      let m;
      try { m = JSON.parse(ev.data); } catch (e) { return; }
      if (!m || m.type !== 'gmxhr') return;
      const p = pending.get(m.id);
      if (p) { pending.delete(m.id); p(m); }
    });
  };

  const toBase64 = (bytes) => {
    let s = '';
    for (let i = 0; i < bytes.length; i += 0x8000) s += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
    return btoa(s);
  };
  const fromBase64 = (b64) => {
    const s = atob(b64 || '');
    const out = new Uint8Array(s.length);
    for (let i = 0; i < s.length; i++) out[i] = s.charCodeAt(i);
    return out;
  };

  const bodyBytes = async (data) => {
    if (data == null) return null;
    if (typeof data === 'string') return new TextEncoder().encode(data);
    if (data instanceof ArrayBuffer) return new Uint8Array(data);
    if (ArrayBuffer.isView(data)) return new Uint8Array(data.buffer, data.byteOffset, data.byteLength);
    if (data instanceof Blob) return new Uint8Array(await data.arrayBuffer());
    if (data instanceof URLSearchParams) return new TextEncoder().encode(data.toString());
    return new TextEncoder().encode(String(data));
  };

  const headerObject = (h) => {
    const out = {};
    if (!h) return out;
    if (h instanceof Headers) h.forEach((v, k) => { out[k] = v; });
    else if (Array.isArray(h)) h.forEach(([k, v]) => { out[k] = String(v); });
    else Object.keys(h).forEach((k) => { if (h[k] != null) out[k] = String(h[k]); });
    return out;
  };

  return (d) => {
    listen();
    const id = 'g' + (++seq);
    let done = false;
    let timer = 0;
    const finish = (cb, arg) => {
      if (done) return;
      done = true;
      clearTimeout(timer);
      pending.delete(id);
      try { cb && cb(arg); } catch (e) { setTimeout(() => { throw e; }); }
      try { d.onloadend && d.onloadend(arg); } catch (e) {}
    };

    pending.set(id, (m) => {
      if (m.error) { finish(d.onerror, { error: m.error, status: 0, statusText: m.error, finalUrl: d.url }); return; }
      const bytes = fromBase64(m.body);
      const ct = (/^content-type:\s*(.*)$/im.exec(m.headers || '') || [])[1] || '';
      let response;
      let text;
      const rt = d.responseType || '';
      if (rt === 'arraybuffer') response = bytes.buffer;
      else if (rt === 'blob') response = new Blob([bytes], { type: ct.trim() });
      else {
        text = new TextDecoder().decode(bytes);
        if (rt === 'json') { try { response = JSON.parse(text); } catch (e) { response = null; } } else response = text;
      }
      const r = {
        readyState: 4,
        status: m.status,
        statusText: m.statusText || '',
        finalUrl: m.finalUrl || d.url,
        responseHeaders: m.headers || '',
        response,
      };
      if (text !== undefined) r.responseText = text;
      finish(d.onload, r);
    });

    if (d.timeout > 0) timer = setTimeout(() => {
      native() && native().postMessage(JSON.stringify({ type: 'gmxhr-abort', id }));
      finish(d.ontimeout, { status: 0, statusText: 'Timeout', finalUrl: d.url });
    }, d.timeout);

    (async () => {
      const bytes = await bodyBytes(d.data);
      if (done) return;
      if (!native()) { finish(d.onerror, { error: 'no app bridge', status: 0 }); return; }
      native().postMessage(JSON.stringify({
        type: 'gmxhr',
        id,
        method: (d.method || 'GET').toUpperCase(),
        url: String(d.url),
        headers: headerObject(d.headers),
        body: bytes ? toBase64(bytes) : null,
        anonymous: !!d.anonymous,
      }));
    })().catch((e) => finish(d.onerror, { error: String(e), status: 0 }));

    return {
      abort() {
        if (done) return;
        native() && native().postMessage(JSON.stringify({ type: 'gmxhr-abort', id }));
        finish(d.onabort, { status: 0, statusText: 'Aborted' });
      },
    };
  };
})();

const GM = {
  info: GM_info,
  xmlHttpRequest(d) {
    let handle;
    const p = new Promise((resolve, reject) => {
      handle = GM_xmlhttpRequest(Object.assign({}, d, {
        onload: (r) => { d.onload && d.onload(r); resolve(r); },
        onerror: (e) => { d.onerror && d.onerror(e); reject(e); },
        ontimeout: (e) => { d.ontimeout && d.ontimeout(e); reject(e); },
        onabort: (e) => { d.onabort && d.onabort(e); reject(e); },
      }));
    });
    p.abort = () => handle.abort();
    return p;
  },
  notification() { return Promise.resolve(); },
};
