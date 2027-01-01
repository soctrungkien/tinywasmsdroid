/* TinyWasmDroid (c) 2027 Hihi — MIT.
 * Browser-only fallback for the host bridge when the optional local helper is not running.
 * Speaks the same line protocol as helper/tinywasm-helper.py so web/src/host.rs is unchanged.
 * Network: HTTP/HTTPS via synchronous XHR in this worker (subject to browser CORS rules).
 * WebView: an iframe owned by the page, driven through postMessage (Chrome's own engine).
 */
(() => {
  const B64 = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';
  const te = new TextEncoder(), td = new TextDecoder();
  function b64e(bytes) {
    if (!bytes || !bytes.length) return '-';
    let out = '';
    for (let i = 0; i < bytes.length; i += 3) {
      const n = (bytes[i] << 16) | ((bytes[i + 1] || 0) << 8) | (bytes[i + 2] || 0);
      out += B64[(n >> 18) & 63] + B64[(n >> 12) & 63] + (i + 1 < bytes.length ? B64[(n >> 6) & 63] : '=') + (i + 2 < bytes.length ? B64[n & 63] : '=');
    }
    return out;
  }
  function b64d(s) {
    if (!s || s === '-') return new Uint8Array(0);
    const clean = s.replace(/[^A-Za-z0-9+/=]/g, '');
    let bits = 0, acc = 0; const out = [];
    for (let i = 0; i < clean.length; i++) {
      const c = clean[i];
      if (c === '=') break;
      const v = B64.indexOf(c); if (v < 0) continue;
      acc = (acc << 6) | v; bits += 6;
      if (bits >= 8) { bits -= 8; out.push((acc >> bits) & 255); acc &= (1 << bits) - 1; }
    }
    return new Uint8Array(out);
  }
  const ip4 = a => a && a.length === 4 ? Array.from(a).join('.') : null;
  const hostStr = b => {
    const s = td.decode(b).replace(/\0+$/, ''), ip = ip4(b);
    return ip || s;
  };
  const dest = ip => {
    const s = ip4(ip);
    if (s === '10.0.2.2') return location.hostname || '127.0.0.1';
    if (s === '127.0.0.1' || s === '0.0.0.0') return '127.0.0.1';
    return s || td.decode(ip).replace(/\0+$/, '');
  };
  const b64Url = u8 => btoa(String.fromCharCode(...u8));
  const fromB64Url = s => Uint8Array.from(atob(s), c => c.charCodeAt(0));

  // ---- sockets (HTTP/HTTPS over synchronous XHR) ----
  let nextId = 1;
  const socks = new Map();
  const sock = id => socks.get(id);
  function syncHttp(s, req) {
    const i = req.indexOf('\r\n\r\n');
    if (i < 0) return 0;
    const head = td.decode(req.subarray(0, i));
    const lines = head.split('\r\n');
    const [method, target] = (lines[0] || '').split(' ');
    if (!method || !target) { s.err = 22; return 0; }
    const headers = {};
    for (let k = 1; k < lines.length; k++) {
      const p = lines[k].indexOf(':');
      if (p < 0) continue;
      const key = lines[k].slice(0, p).trim().toLowerCase(), val = lines[k].slice(p + 1).trim();
      if (!['host', 'connection', 'content-length', 'transfer-encoding', 'accept-encoding'].includes(key)) headers[key] = val;
    }
    let body = req.slice(i + 4);
    const cl = /content-length:\s*(\d+)/i.exec(head);
    if (cl) body = body.slice(0, +cl[1]);
    const scheme = s.port === 443 || /^https:/i.test(target) ? 'https:' : 'http:';
    let url;
    if (/^https?:\/\//i.test(target)) url = target;
    else {
      const h = dest(s.ip && s.ip.length === 4 ? s.ip : b64d(s.host || ''));
      url = scheme + '//' + h + (s.port ? ':' + s.port : '') + (target.startsWith('/') ? target : '/' + target);
    }
    let x;
    try {
      x = new XMLHttpRequest();
      x.open(method.toUpperCase(), url, false);
      try { x.timeout = 30000; } catch { }
      for (const [k, v] of Object.entries(headers)) x.setRequestHeader(k, v);
      x.send(body.length ? body.buffer.slice(body.byteOffset, body.byteOffset + body.byteLength) : null);
    } catch (e) { s.err = 111; return 0; }
    let resp = te.encode('HTTP/1.1 ' + x.status + ' ' + (x.statusText || '') + '\r\n');
    const raw = x.getAllResponseHeaders() || '';
    let hasLen = false, hasClose = false;
    for (const line of raw.split(/\r?\n/)) {
      const p = line.indexOf(':'); if (p < 0) continue;
      const k = line.slice(0, p).trim().toLowerCase();
      if (['transfer-encoding', 'content-encoding', 'connection'].includes(k)) continue;
      if (k === 'content-length') hasLen = true;
      if (k === 'connection') hasClose = true;
      resp = te.encode(td.decode(resp) + line + '\r\n');
    }
    const data = new Uint8Array(x.responseType === 'arraybuffer' && x.response ? x.response : td.decode(x.responseText || ''));
    if (!hasLen) resp = te.encode(td.decode(resp) + 'Content-Length: ' + data.length + '\r\n');
    if (!hasClose) resp = te.encode(td.decode(resp) + 'Connection: close\r\n');
    const out = new Uint8Array(resp.length + 2 + data.length);
    out.set(resp); out[resp.length] = 13; out[resp.length + 1] = 10; out.set(data, resp.length + 2);
    s.buf = out; s.readAt = 0; s.err = 0;
    return req.length;
  }

  // ---- WebView iframe bridge ----
  const said = [], pages = new Map(), uploads = new Map();
  let lang = 'en-US', opened = false, kb = 0;
  function emit(event) { postMessage({ tw_web: true, ...event }); }
  function pushSaid(n, obj) { said.push([n, JSON.stringify(obj)]); if (said.length > 256) said.shift(); }
  function webOp(sub) {
    if (sub === 'there') return 'OK 1';
    if (sub === 'own') return 'OK 0';
    if (sub === 'quit') { pages.clear(); opened = false; emit({ op: 'quit' }); return 'OK'; }
    if (sub.startsWith('lang ')) { lang = td.decode(b64d(sub.slice(5))); return 'OK'; }
    if (sub === 'kb') return 'OK ' + kb;
    if (sub === 'said') {
      const m = said.shift();
      return m ? 'OK ' + m[0] + ' ' + b64e(te.encode(m[1])) : 'OK 0 -';
    }
    if (sub.startsWith('open ')) {
      const [scale, folder] = sub.slice(5).split(' ');
      opened = true; lang = lang || 'en-US';
      emit({ op: 'open', scale: +scale || 1, folder: td.decode(b64d(folder || '')), lang });
      return 'OK 1';
    }
    if (sub.startsWith('page ')) {
      const n = +sub.slice(5); pages.set(n, { n }); emit({ op: 'page', n }); return 'OK 1';
    }
    if (sub.startsWith('shut ')) {
      const n = +sub.slice(5); pages.delete(n); emit({ op: 'shut', n }); return 'OK 1';
    }
    if (sub.startsWith('send ')) {
      const sp = sub.indexOf(' ', 5); if (sp < 0) return 'ERR 22';
      const n = +sub.slice(5, sp);
      const msg = td.decode(b64d(sub.slice(sp + 1)));
      emit({ op: 'send', n, msg });
      return 'OK 1';
    }
    return 'ERR 22';
  }

  // Worker message from page: a CDP event or reply coming back from an iframe.
  self.addEventListener('message', e => {
    const d = e.data;
    if (!d || !d.tw_web_in) return;
    if (d.op === 'said') pushSaid(d.n | 0, d.msg);
    else if (d.op === 'kb') kb = d.n | 0;
    else if (d.op === 'upload') uploads.set(d.path, d.data);
  });

  function call(req) {
    const sp = req.indexOf(' ');
    const k = sp < 0 ? req : req.slice(0, sp);
    const arg = sp < 0 ? '' : req.slice(sp + 1);
    switch (k) {
      case 'resolve': {
        const h = td.decode(b64d(arg)).toLowerCase();
        if (h === 'localhost' || h === '10.0.2.2') return 'OK ' + b64e([127, 0, 0, 1]);
        const m = /^(\d+)\.(\d+)\.(\d+)\.(\d+)$/.exec(h);
        if (m) return 'OK ' + b64e(m.slice(1, 5).map(Number));
        return 'ERR 2';
      }
      case 'servers': return 'OK -';
      case 'socket': {
        const ty = +arg, id = nextId++;
        socks.set(id, { ty, udp: ty === 2, buf: new Uint8Array(0), readAt: 0, out: new Uint8Array(0), err: 0, ip: null, port: 0, host: null });
        return 'OK ' + id;
      }
      case 'connect': {
        const s = sock(+arg.split(' ')[0]); if (!s) return 'ERR 9';
        const t = arg.split(' '); s.ip = b64d(t[1]); s.port = +t[2] || 0; s.err = 0;
        return 'OK';
      }
      case 'send': {
        const t = arg.split(' '), s = sock(+t[0]); if (!s) return 'ERR 32';
        const b = b64d(t[1]);
        if (t.length > 3) { s.ip = b64d(t[2]); s.port = +t[3] || 0; }
        if (s.udp) { s.err = 111; return 'ERR 111'; }
        const o = new Uint8Array(s.out.length + b.length); o.set(s.out); o.set(b, s.out.length); s.out = o;
        const n = syncHttp(s, s.out);
        if (!n) return 'ERR ' + (s.err || 111);
        s.out = new Uint8Array(0);
        return 'OK ' + n + ' 0';
      }
      case 'recv': {
        const t = arg.split(' '), s = sock(+t[0]); if (!s) return 'ERR 107';
        const max = +t[1] || 0, peek = t[2] === '1';
        const left = s.buf.length - s.readAt;
        const k = Math.min(max, left);
        const data = s.buf.subarray(s.readAt, s.readAt + k);
        if (!peek) s.readAt += k;
        if (!peek && s.buf.length === s.readAt) s.buf = new Uint8Array(0), s.readAt = 0;
        return 'OK ' + k + ' ' + b64e(data) + ' - 0';
      }
      case 'avail': { const s = sock(+arg); return 'OK ' + (s ? s.buf.length - s.readAt : 0); }
      case 'udp': { const s = sock(+arg); return 'OK ' + (s && s.udp ? 1 : 0); }
      case 'bind': return 'OK';
      case 'share': return 'OK';
      case 'name': {
        const t = arg.split(' '), s = sock(+t[0]), peer = t[1] === '1';
        if (peer && s && s.ip && s.ip.length === 4) return 'OK ' + b64e(s.ip) + ' ' + (s.port || 0);
        if (!peer && s) return 'OK ' + b64e([10, 0, 2, 15]) + ' ' + (s.port || 40000);
        return 'OK - 0';
      }
      case 'shut': return 'OK';
      case 'poll': {
        const s = sock(+arg); if (!s) return 'OK 32';
        if (!s.ip) return 'OK 20'; // POLLOUT | POLLHUP on a fresh TCP socket
        return 'OK ' + ((s.buf.length - s.readAt ? 1 : 0) | (s.err ? 0x1d : 4));
      }
      case 'error': { const s = sock(+arg); return 'OK ' + (s ? s.err || (s.buf.length - s.readAt ? 0 : 111) : 111); }
      case 'close': { socks.delete(+arg); return 'OK'; }
      case 'web': return webOp(arg);
      default: return 'ERR 22';
    }
  }
  self.WebHost = { call, b64e, b64d, te, td, fromB64Url, b64Url, upload(path, bytes) { uploads.set(path, bytes); emit({ op: 'upload', path, data: b64Url(bytes) }); }, emit, pushSaid, get uploads() { return uploads; } };
})();
