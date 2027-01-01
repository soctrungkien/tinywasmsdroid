// The device runs in here, away from the page's thread. One instance of the
// WebAssembly module is one running app. Starting another app throws the
// instance away, with all its memory, and starts from nothing.
'use strict';
// The browser-JS host is optional: upstream's own web test serves only
// index.html/device.js/gamepad.js/packs.json, so a missing webhost.js must
// not stop the device from starting.
try { importScripts('webhost.js'); }
catch (e) { self.WebHost = { call: () => 'ERR 101', emit() { }, pushSaid() { }, upload() { return -1; } }; }
const APK = 100, STORE = 1000;   // sources below 100 are packs, then the user's APKs, then the store
const src = {}, sync = new FileReaderSync(), dec = new TextDecoder(), enc = new TextEncoder();
let heard = false, cfg, module, ex = null, mem, canvas, ctx2d = null, gpu = null, frame = null, gpuDirty = false, gw = 0, gh = 0, W, H, timer = 0, running = false, next = null, frames = 0, busy = 0, saved = 0, now_ = '';
// Optional local helper (helper/tinywasm-helper.py): network, WebView engine and file uploads.
let helperBase = 'http://127.0.0.1:8765', hostUp = false, hostNet = false, hostWeb = false, hostBrowser = '', hostBlocked = false;
let hostReply = new Uint8Array(0), hostSaidEmptyAt = 0, hostProbeTimer = 0, hostWas = '';
const chan = new MessageChannel();
chan.port1.onmessage = () => loop();
const post = (m, t) => postMessage(m, t || []);
// WASM i32 pointers become negative in JS above 2 GiB; treat them as unsigned
// and stay inside linear memory so a large app can never stop the device.
const bytes = (p, n) => {
  const o = p >>> 0, cap = mem ? mem.buffer.byteLength : 0;
  if (o + n > cap) return new Uint8Array(Math.max(0, Math.min(n, cap - o)));
  return new Uint8Array(mem.buffer, o, n);
};
const str = (p, n) => dec.decode(bytes(p, n).slice());
const put = s => { const b = enc.encode(s), p = ex.alloc(b.length || 1); bytes(p, b.length).set(b); return [p, b.length]; };

// ---- one device in this browser ----
// The claim is a lock that belongs to this worker and goes with it, however that ends. A second tab says so and waits: it goes on as soon as the first one is closed.
const only = () => new Promise(go => {
  const t = setTimeout(() => post({ taken: 1 }), 500);
  navigator.locks.request('tinydroid', () => { clearTimeout(t); go(); return new Promise(() => { }); })
    // somebody else has taken it away
    .catch(() => { if (running) save(); post({ taken: 1 }); close(); });
});

// ---- the user's storage: pieces of one file on disk, or of memory if the browser gives no disk ----
const EXT = 65536, ram = [], enough = 512;
let disk = null, metas = [], seq = 0, ids = STORE, extents = 0, free = [], limbo = [], meta = null, root = null;
function each(s, off, n, f) { for (let at = 0; at < n;) { const o = (off + at) % EXT, k = Math.min(n - at, EXT - o); f(s.ext[Math.floor((off + at) / EXT)], o, k, at); at += k; } }
const crc = b => { let h = 0x811c9dc5; for (let i = 0; i < b.length; i++) h = Math.imul(h ^ b[i], 0x01000193); return h >>> 0; };
async function openDisk() {
  try {
    root = await navigator.storage.getDirectory();
    const open = async n => (await root.getFileHandle(n, { create: true })).createSyncAccessHandle();
    disk = await open('tinydroid.disk'); metas = [await open('tinydroid.meta0'), await open('tinydroid.meta1')];
    // the newer of the two directories that is complete
    for (const h of metas) {
      const n = h.getSize(); if (n < 16) continue;
      const b = new Uint8Array(n); h.read(b, { at: 0 });
      const [s, j, f, c] = new Uint32Array(b.buffer, 0, 4);
      if (16 + j + f !== n || crc(b.subarray(16)) !== c || s <= seq) continue;
      const t = JSON.parse(dec.decode(b.subarray(16, 16 + j)));
      if (t.v !== 1) continue;
      seq = s; ids = t.ids; extents = t.extents; free = t.free; meta = b.slice(16 + j);
      for (const k in src) if (+k >= STORE) delete src[k];
      for (const [k, size, ext] of t.files) src[k] = { size, ext };
    }
  } catch (e) { for (const h of [disk, ...metas]) h?.close(); disk = null; metas = []; meta = null; }
}
function commit(b) {
  meta = b;
  free.push(...limbo); limbo = [];
  if (!disk) return;
  const files = Object.keys(src).filter(k => +k >= STORE).map(k => [+k, src[k].size, src[k].ext]);
  const j = enc.encode(JSON.stringify({ v: 1, ids, extents, free, files })), o = new Uint8Array(16 + j.length + b.length);
  o.set(j, 16); o.set(b, 16 + j.length);
  new Uint32Array(o.buffer, 0, 4).set([++seq, j.length, b.length, crc(o.subarray(16))]);
  try { disk.flush(); const h = metas[seq % 2]; h.truncate(0); h.write(o, { at: 0 }); h.flush(); } catch (e) { post({ event: 'full' }); }
}

// ---- the user's APKs ----
const apks = new Map();         // guest path -> source
let napk = APK;
const PKG_EXT = /\.(apk|xapk|apks|apkm|apk\+|zip)$/i;
const guest = n => {
  const m = PKG_EXT.exec(n), ext = m ? m[0].toLowerCase() : '.apk';
  const stem = (m ? n.slice(0, m.index) : n).replace(/[^\w.-]+/g, '_').slice(0, 56) || 'app';
  return '/data/app/' + stem + ext;
};
// Read the package name out of an APK's binary AndroidManifest.xml, so that
// stored apps are named after their package instead of the file you picked.
function axmlPackage(b) {
  const v = new DataView(b.buffer, b.byteOffset, b.byteLength);
  if (b.length < 8 || v.getUint16(0, true) !== 0x0003) return null;
  let strs = [], p = 8, td = new TextDecoder();
  while (p + 8 <= b.length) {
    const type = v.getUint16(p, true), hsize = v.getUint16(p + 2, true), csize = v.getUint32(p + 4, true);
    if (csize < 8 || p + csize > b.length) break;
    if (type === 0x0001 && hsize >= 28) { // RES_STRING_POOL_TYPE
      const count = v.getUint32(p + 8, true), flags = v.getUint32(p + 16, true), sstart = v.getUint32(p + 20, true);
      const base = p + sstart, off0 = p + 28;
      strs = [];
      for (let i = 0; i < count && off0 + i * 4 + 4 <= p + csize; i++) {
        const o = base + v.getUint32(off0 + i * 4, true);
        if (o >= b.length) break;
        if (flags & 0x100) {
          let len = b[o] & 127, pos = o + 1;
          if (b[o] & 128) len = ((b[o] & 127) << 8) | b[o + 1], pos = o + 2;
          let end = pos;
          while (end < b.length && b[end] && end - pos < len) end++;
          strs.push(td.decode(b.subarray(pos, end)));
        } else {
          let len = v.getUint16(o, true), pos = o + 2;
          if (len & 0x8000) len = ((len & 0x7fff) << 16) | v.getUint16(o + 2, true), pos = o + 4;
          let s = '';
          for (let k = 0; k < len && pos + k * 2 + 2 <= b.length; k++) s += String.fromCharCode(v.getUint16(pos + k * 2, true));
          strs.push(s.replace(/\0.*$/, ''));
        }
      }
    } else if (type === 0x0102 && csize >= 36 && p + hsize + 20 <= b.length) { // RES_XML_START_ELEMENT_TYPE
      const name = v.getInt32(p + hsize + 4, true);
      if (name >= 0 && strs[name] === 'manifest') {
        const attrStart = v.getUint16(p + hsize + 8, true), attrCount = v.getUint16(p + hsize + 12, true);
        for (let a = 0; a < attrCount; a++) {
          const q = p + hsize + attrStart + a * 20;
          if (q + 20 > p + csize) break;
          const an = v.getInt32(q + 4, true), rv = v.getInt32(q + 8, true);
          if (an >= 0 && strs[an] === 'package' && rv >= 0 && strs[rv] && /^[a-z][\w]*(\.[a-z][\w]*)+$/i.test(strs[rv])) return strs[rv];
        }
      }
    }
    p += csize;
  }
  return null;
}
async function apkPackage(blob) {
  try {
    const buf = new Uint8Array(await blob.arrayBuffer()), v = new DataView(buf.buffer);
    let end = -1;
    for (let i = buf.length - 22; i >= Math.max(0, buf.length - 65557); i--) if (v.getUint32(i, true) === 0x06054b50) { end = i; break; }
    if (end < 0) return null;
    const n = v.getUint16(end + 10, true);
    let p = v.getUint32(end + 16, true);
    const td = new TextDecoder();
    for (let i = 0; i < n && p + 46 <= buf.length; i++) {
      if (v.getUint32(p, true) !== 0x02014b50) break;
      const method = v.getUint16(p + 10, true), size = v.getUint32(p + 20, true);
      const nl = v.getUint16(p + 28, true), ex = v.getUint16(p + 30, true), cm = v.getUint16(p + 32, true), off = v.getUint32(p + 42, true);
      const name = td.decode(buf.subarray(p + 46, p + 46 + nl));
      if (name === 'AndroidManifest.xml' && off + 30 <= buf.length) {
        const lnl = v.getUint16(off + 26, true), lex = v.getUint16(off + 28, true), at = off + 30 + lnl + lex;
        const data = buf.subarray(at, at + size);
        const xml = method === 0 ? data : method === 8
          ? new Uint8Array(await new Response(new Blob([data]).stream().pipeThrough(new DecompressionStream('deflate-raw'))).arrayBuffer()) : null;
        return xml ? axmlPackage(xml) : null;
      }
      p += 46 + nl + ex + cm;
    }
  } catch (e) { }
  return null;
}
const PKG_NAME = /^[a-z][\w]*(\.[a-z][\w]*)+$/i;
async function loadApks() {
  if (!root) return;
  try {
    const d = await root.getDirectoryHandle('apk', { create: true });
    for await (const [n, h] of d.entries()) {
      if (!PKG_EXT.test(n)) continue;
      const f = await h.getFile();
      let name = n;
      // Update old data: a stored file named after its APK becomes <package>.apk.
      if (!PKG_NAME.test(n.replace(/\.[^.]+$/, ''))) {
        const pkg = await apkPackage(f).catch(() => null);
        if (pkg) {
          name = pkg + '.apk';
          if (name !== n) {
            try {
              const h = await d.getFileHandle(n);
              if (h.move) await h.move(name);
              else {
                const nh = await d.getFileHandle(name, { create: true }), w = await nh.createWritable();
                await w.write(await f.arrayBuffer()); await w.close(); await d.removeEntry(n).catch(() => { });
              }
            } catch { }
          }
        }
      }
      apks.set('/data/app/' + name, napk); src[napk++] = { size: f.size, blob: f };
    }
  } catch { }
}
async function keepApk(path, file) {
  // copy it, so that it is still here next time (unless it was only an archive and went away)
  if (!root || !apks.has(path)) return;
  const n = path.slice(10);
  let d = null;
  try {
    d = await root.getDirectoryHandle('apk', { create: true });
    const h = await d.getFileHandle(n + '.part', { create: true }), a = await h.createSyncAccessHandle();
    try { for (let o = 0; o < file.size; o += 4 << 20) { if (!apks.has(path)) break; a.write(new Uint8Array(await file.slice(o, o + (4 << 20)).arrayBuffer()), { at: o }); } a.flush(); } finally { a.close(); }
    if (!apks.has(path)) { await d.removeEntry(n + '.part').catch(() => { }); return; }
    if (h.move) await h.move(n);
  } catch { if (d) d.removeEntry(n + '.part').catch(() => { }); }
}

// ---- the local helper ----
function helperInfo() { return { base: helperBase, up: hostUp, net: hostUp ? hostNet : true, web: hostUp ? hostWeb : true, browser: hostBrowser, blocked: hostBlocked, mode: hostUp ? 'helper' : 'browser' }; }
function reportHelper() {
  const j = JSON.stringify(helperInfo());
  if (j === hostWas) return;
  hostWas = j;
  post({ helper: JSON.parse(j) });
}
async function checkHelper() {
  if (!helperBase) { hostUp = hostNet = hostWeb = false; hostBrowser = ''; hostBlocked = false; reportHelper(); return; }
  let ctrl = null, timer = 0;
  try {
    ctrl = new AbortController();
    timer = setTimeout(() => ctrl.abort(), 1500);
    const r = await fetch(helperBase + '/health', { cache: 'no-store', signal: ctrl.signal });
    clearTimeout(timer);
    if (r.ok) {
      const j = await r.json();
      hostUp = !!(j && j.ok);
      hostNet = hostUp && !!j.net;
      hostWeb = hostUp && !!j.web;
      hostBrowser = hostUp ? String(j.browser || '') : '';
      hostBlocked = false;
    } else {
      hostUp = hostNet = hostWeb = false; hostBrowser = ''; hostBlocked = r.status === 403;
    }
  } catch (e) {
    if (timer) clearTimeout(timer);
    hostUp = hostNet = hostWeb = false; hostBrowser = ''; hostBlocked = false;
  }
  if (!hostUp) hostSaidEmptyAt = 0;
  reportHelper();
}
function scheduleHelperProbe() {
  clearTimeout(hostProbeTimer);
  hostProbeTimer = setTimeout(async () => { await checkHelper(); scheduleHelperProbe(); }, hostUp ? 10000 : 5000);
}
function hostGone(blocked) {
  hostUp = hostNet = hostWeb = false; hostBlocked = !!blocked; hostSaidEmptyAt = 0;
  reportHelper();
}
function setHostReply(t) { hostReply = enc.encode(t); }

// ---- what the runtime asks for ----
function grab(url) { const x = new XMLHttpRequest(); x.open('GET', url, false); x.responseType = 'arraybuffer'; x.send(); return x.response; }
function read(id, off, p, n) {
  let s = src[id];
  if (!s && id < APK && cfg.packs[id]) { const b = grab(cfg.packs[id].url); s = src[id] = { size: b.byteLength, buf: new Uint8Array(b) }; }   // rare: not fetched yet
  if (!s) return -1;
  n = Math.min(n, s.size - off);
  if (n <= 0) return 0;
  if (s.ext) each(s, off, n, (e, o, k, at) => { if (disk) disk.read(bytes(p + at, k), { at: e * EXT + o }); else bytes(p + at, k).set(ram[e].subarray(o, o + k)); });
  else if (s.buf) bytes(p, n).set(s.buf.subarray(off, off + n));
  else bytes(p, n).set(new Uint8Array(sync.readAsArrayBuffer(s.blob.slice(off, off + n))));
  return n;
}
// ---- WebGPU presentation (falls back to the 2D canvas when no adapter is available) ----
const GPU_VS = `
struct Out { @builtin(position) pos: vec4f, @location(0) uv: vec2f };
@vertex fn vs(@builtin(vertex_index) i: u32) -> Out {
  var p = array<vec2f, 3>(vec2f(-1.0, -1.0), vec2f(3.0, -1.0), vec2f(-1.0, 3.0));
  var o: Out;
  o.pos = vec4f(p[i], 0.0, 1.0);
  o.uv = vec2f((p[i].x + 1.0) * 0.5, (1.0 - p[i].y) * 0.5);
  return o;
}
@group(0) @binding(0) var tex: texture_2d<f32>;
@group(0) @binding(1) var samp: sampler;
@fragment fn fs(in: Out) -> @location(0) vec4f { return textureSample(tex, samp, in.uv); }
`;
async function initGpu(c) {
  try {
    if (!navigator.gpu) return null;
    const adapter = await navigator.gpu.requestAdapter();
    if (!adapter) return null;
    const device = await adapter.requestDevice();
    if (!device) return null;
    device.addEventListener('uncapturederror', e => console.warn('[TinyWasmDroid] WebGPU:', e.error && e.error.message || e));
    const format = navigator.gpu.getPreferredCanvasFormat();
    // Prepare everything before claiming the canvas: getContext('webgpu') is
    // permanent, so a failure before this point must leave the 2D fallback open.
    const module = device.createShaderModule({ code: GPU_VS });
    const pipe = device.createRenderPipeline({
      layout: 'auto',
      vertex: { module, entryPoint: 'vs' },
      fragment: { module, entryPoint: 'fs', targets: [{ format }] },
      primitive: { topology: 'triangle-list' },
    });
    let info = '';
    try {
      const ai = adapter.info || (adapter.requestAdapterInfo ? await adapter.requestAdapterInfo() : null);
      if (ai) info = [ai.vendor, ai.architecture, ai.device || ai.description].filter(Boolean).join(' ').trim();
    } catch (e) { }
    const context = c.getContext('webgpu');
    if (!context) return null;
    context.configure({ device, format, alphaMode: 'opaque' });
    return { device, context, format, pipe, info, tex: null, view: null, bind: null, sampler: device.createSampler({ magFilter: 'nearest', minFilter: 'nearest' }) };
  } catch (e) { return null; }
}
function gpuResize(w, h) {
  if (!gpu) return;
  gw = w; gh = h; frame = new Uint8Array(w * h * 4); gpuDirty = false;
  if (gpu.tex) gpu.tex.destroy();
  const usage = (typeof GPUTextureUsage !== 'undefined' ? (GPUTextureUsage.TEXTURE_BINDING | GPUTextureUsage.COPY_DST) : 6);
  gpu.tex = gpu.device.createTexture({ size: [w, h], format: 'rgba8unorm', usage });
  gpu.view = gpu.tex.createView();
  gpu.bind = gpu.device.createBindGroup({ layout: gpu.pipe.getBindGroupLayout(0), entries: [{ binding: 0, resource: gpu.view }, { binding: 1, resource: gpu.sampler }] });
}
function gpuShow(p, x, y, w, h) {
  const src = bytes(p, w * h * 4);
  for (let r = 0; r < h; r++) frame.set(src.subarray(r * w * 4, (r + 1) * w * 4), ((y + r) * gw + x) * 4);
  gpuDirty = true;
}
function flushGpu() {
  if (!gpu || !gpuDirty) return;
  gpuDirty = false;
  try {
    const q = gpu.device.queue;
    q.writeTexture({ texture: gpu.tex }, frame, { offset: 0, bytesPerRow: gw * 4, rowsPerImage: gh }, { width: gw, height: gh, depthOrArrayLayers: 1 }, { x: 0, y: 0, z: 0 });
    const enc = gpu.device.createCommandEncoder();
    const pass = enc.beginRenderPass({ colorAttachments: [{ view: gpu.context.getCurrentTexture().createView(), clearValue: { r: 0, g: 0, b: 0, a: 1 }, loadOp: 'clear', storeOp: 'store' }] });
    pass.setPipeline(gpu.pipe); pass.setBindGroup(0, gpu.bind); pass.draw(3); pass.end();
    q.submit([enc.finish()]);
    frames++;
  } catch (e) { console.warn('[TinyWasmDroid] WebGPU frame failed:', e); }
}
let turned = null;
const shape = (w, h) => { turned = null; if (!canvas || canvas.width === w) return; canvas.width = w; canvas.height = h; if (gpu) gpuResize(w, h); post({ turned: [w, h] }); };
const env = {
  js_now: () => performance.now(),
  js_wall: () => Date.now(),
  js_random: (p, n) => { for (let i = 0; i < n; i += 65536) crypto.getRandomValues(bytes(p + i, Math.min(65536, n - i))); },
  js_log: (prio, p, n) => post({ log: str(p, n), prio }),
  js_event: (p, n) => {
    const e = str(p, n);
    if (e === 'home') next = ''; else if (e.startsWith('open ')) next = e.slice(5);
    else if (e.startsWith('removed ')) { const f = e.slice(8); delete src[apks.get(f)]; apks.delete(f); root?.getDirectoryHandle('apk').then(d => d.removeEntry(f.slice(10))).catch(() => { }); }
    // the device was turned: the canvas follows with the next picture
    if (e.startsWith('turned ')) { turned = e.slice(7).split(' ').map(Number); return; }
    if (e.startsWith('clip ')) { post({ clip: e.slice(5) }); return; }
    post({ event: e, at: performance.now() });
  },
  js_audio: (p, n) => { const d = new Int16Array(mem.buffer, p, n).slice(); post({ pcm: d }, [d.buffer]); },
  js_show: (p, x, y, w, h, last) => {
    if (turned) shape(...turned);
    if (gpu) { gpuShow(p, x, y, w, h); if (last) frames += last; }
    else if (ctx2d) { ctx2d.putImageData(new ImageData(new Uint8ClampedArray(mem.buffer, p, w * h * 4), w, h), x, y); frames += last; }
  },
  js_read: read,
  js_size: id => src[id] ? src[id].size : 0,
  js_store_new: () => { src[ids] = { size: 0, ext: [] }; return ids++; },
  js_store_write: (id, off, p, n) => {
    const s = src[id];
    while (s.ext.length * EXT < off + n) s.ext.push(free.pop() ?? extents++);
    try { each(s, off, n, (e, o, k, at) => { if (disk) disk.write(bytes(p + at, k), { at: e * EXT + o }); else (ram[e] ||= new Uint8Array(EXT)).set(bytes(p + at, k), o); }); } catch { return -1; }
    s.size = Math.max(s.size, off + n);
    return n;
  },
  js_store_free: id => { if (src[id]) limbo.push(...src[id].ext); delete src[id]; },
  js_meta: p => { if (meta && p) bytes(p, meta.length).set(meta); return meta ? meta.length : 0; },
  js_commit: (p, n) => commit(bytes(p, n).slice()),
  js_keep: (p, n) => { const k = new Set(new Uint32Array(mem.buffer, p, n)); for (const i in src) if (+i >= STORE && !k.has(+i)) env.js_store_free(+i); },
  js_host: (p, n) => {
    const req = str(p, n);
    // The emulator asks for WebView messages on every tick; remember an empty answer for a moment.
    if (req === 'web said' && hostSaidEmptyAt && performance.now() - hostSaidEmptyAt < 12) { setHostReply('OK 0 -\n'); return hostReply.length; }
    let t;
    if (hostUp) {
      try {
        const x = new XMLHttpRequest();
        x.open('POST', helperBase + '/host', false);
        try { x.timeout = 60000; } catch (e) { }
        x.setRequestHeader('Content-Type', 'text/plain;charset=UTF-8');
        x.send(req);
        if (x.status === 403) { hostGone(true); return -1; }
        if (x.status !== 200) { setHostReply('ERR 5\n'); return hostReply.length; }
        t = x.responseText || '';
      } catch (e) { hostGone(false); t = self.WebHost.call(req); }
    } else {
      t = self.WebHost.call(req);
    }
    if (req === 'web said') hostSaidEmptyAt = t.trim() === 'OK 0 -' ? performance.now() : 0;
    setHostReply(t.endsWith('\n') ? t : t + '\n');
    return hostReply.length;
  },
  js_host_read: (p, n) => { const k = Math.min(n, hostReply.length); if (k > 0) bytes(p, k).set(hostReply.subarray(0, k)); },
  js_upload: (p, n, d, m) => {
    const path = str(p, n), body = m ? bytes(d, m).slice() : new Uint8Array(0);
    if (hostUp) {
      try {
        const x = new XMLHttpRequest();
        x.open('POST', helperBase + '/upload?path=' + encodeURIComponent(path), false);
        try { x.timeout = 60000; } catch (e) { }
        x.send(body);
        if (x.status === 403) { hostGone(true); return -1; }
        return x.status === 200 && (x.responseText || '').trim() === 'OK' ? 0 : 1;
      } catch (e) { hostGone(false); }
    }
    self.WebHost.upload(path, body);
    return 0;
  },
};

// ---- running ----
function save() { try { ex.save(); } catch (e) { post({ event: 'dead ' + e }); } saved = performance.now(); }
function loop() {
  clearTimeout(timer); timer = 0;
  if (!running) return;
  const t = performance.now();
  let d;
  try { d = ex.step(8); } catch (e) { stop(); post({ event: 'dead ' + (e.stack || e) }); return; }
  if (gpu) flushGpu();
  busy += performance.now() - t;
  if (next !== null) { const n = next; next = null; save(); start(n); return; }
  if (d < 0) { save(); start(''); return; }
  if (d > 400 && t - saved > 6000) save();
  if (d < 1) chan.port2.postMessage(0); else timer = setTimeout(loop, Math.min(d, 1000));
}
function stop() { running = false; clearTimeout(timer); ex = null; mem = null; next = null; }
setInterval(() => {
  if (!running) return;
  const s = new Float64Array(mem.buffer, ex.stats(), 8);
  post({ stats: { used: s[0], linear: s[1], mapped: s[2], read: s[3], heap: s[4], classes: s[5], insns: s[6], threads: s[7], fps: frames, busy, disk: !!disk, stored: (extents - free.length - limbo.length) * EXT } });
  frames = 0; busy = 0;
}, 1000);
async function fetchPack(i, tell) {
  const s = src[i]; if (s) return s;
  const p = cfg.packs[i], r = await fetch(p.url), rd = r.body.getReader(), parts = []; let got = 0;
  if (!r.ok) throw new Error(p.url + ' ' + r.status);
  for (;;) { const { done, value } = await rd.read(); if (done) break; parts.push(value); got += value.length; if (tell) post({ load: got, of: p.size, what: i }); }
  const b = new Blob(parts);
  return src[i] ||= { size: b.size, blob: b };
}
// languages, time zone and clock of the browser
function here() { const o = Intl.DateTimeFormat(undefined, { hour: 'numeric' }).resolvedOptions(); return [navigator.languages.join(','), o.locale, o.timeZone, /h2[34]/.test(o.hourCycle) ? 24 : 12].join(' '); }
async function start(what) {
  stop();
  const path = what.split(' ')[0], k = cfg.apps[path];
  now_ = what;
  post({ starting: path });
  if (k && !src[k]) await fetchPack(k, true);
  // the start reads hundreds of small pieces: do that from memory, then let go of it
  const s0 = src[0];
  s0.buf ||= new Uint8Array(await s0.blob.arrayBuffer());
  const i = await WebAssembly.instantiate(module, { env });
  if (now_ !== what) return;
  ex = i.exports; mem = ex.memory;
  const t = performance.now();
  turned = [W, H];
  const lang = (navigator.languages && navigator.languages[0]) || navigator.language || 'en-US';
  const r = ex.boot(W, H, cfg.dpi, cfg.level || 5, ...put(what), ...put([here(), ...[...apks].map(a => a[0] + ' ' + a[1])].join('\n')),
    1, hostUp ? (hostNet ? 1 : 0) : 1, hostUp ? (hostWeb ? 1 : 0) : 1, cfg.budget || 2048, ...put(cfg.theme || 'web'), ...put(lang));
  post({ booted: r, ms: performance.now() - t, at: t, path });
  if (r) { stop(); return; }
  if (cfg.trace) ex.trace(cfg.trace);
  if (heard) ex.sound();
  running = true; saved = performance.now(); loop();
  setTimeout(() => { s0.buf = null; }, 4000);
}
const on = {
  async init(m) {
    cfg = m; const c = m.canvas; canvas = c; W = c.width; H = c.height;
    helperBase = String(m.helper === undefined ? 'http://127.0.0.1:8765' : m.helper).replace(/\/+$/, '');
    if (!navigator.locks) { post({ event: 'dead This page has to be opened over https, or from localhost on this computer.' }); return; }
    await only();
    gpu = await initGpu(c);
    if (gpu) gpuResize(W, H);
    else {
      ctx2d = c.getContext('2d', { alpha: false });
      if (!ctx2d) { post({ event: 'dead Could not open the display canvas.' }); return; }
    }
    post({ gpu: gpu ? { on: true, info: gpu.info } : { on: false } });
    if (!m.forget) { await openDisk(); await loadApks(); }
    const code = WebAssembly.compileStreaming(fetch(m.wasm)).catch(async () => WebAssembly.compile(await (await fetch(m.wasm)).arrayBuffer()));
    const health = checkHelper();
    await fetchPack(0, true);
    module = await code;
    await health;
    scheduleHelperProbe();
    post({ ready: 1, disk: !!disk, apks: [...apks.keys()], helper: helperInfo() });
    await start(m.open || '');
    fetchPack(1);
  },
  open(m) { if (running) save(); return start(m.what); },
  async add(m) {
    const files = m.files || (m.file ? [m.file] : []);
    const added = [];
    for (const f of files) {
      const arch = /\.(xapk|apks|apkm|apk\+|zip)$/i.test(f.name || '');
      const pkg = arch ? null : await apkPackage(f);
      const before = guest(f.name || 'app.apk');
      const p = pkg ? guest(pkg + '.apk') : before;
      // If an earlier version stored this APK under its file name, move that
      // entry (and its source) over to the package name instead of duplicating it.
      if (pkg && before !== p && apks.has(before)) {
        const id = apks.get(before);
        apks.delete(before); apks.set(p, id);
        if (root) {
          const d = await root.getDirectoryHandle('apk').catch(() => null);
          if (d) { await d.removeEntry(before.slice(10)).catch(() => { }); await d.removeEntry(before.slice(10) + '.part').catch(() => { }); }
        }
        added.push([p, null]);
        continue;
      }
      const old = apks.get(p);
      if (old !== undefined) delete src[old];
      apks.set(p, napk); src[napk++] = { size: f.size, blob: f };
      added.push([p, f]);
    }
    if (!added.length) return;
    if (running) save();
    post({ added: added.map(a => a[0]) });
    // An archive is unpacked while the home screen starts, then its app opens.
    const first = added.find(a => /\.(xapk|apks|apkm|apk\+|zip)$/i.test(a[0]));
    await start(first ? first[0] : '');
    for (const [p, f] of added) if (f) keepApk(p, f);
  },
  async wipe() { stop(); for (const h of [disk, ...metas]) h?.close(); for (const n of ['tinydroid.disk', 'tinydroid.meta0', 'tinydroid.meta1', 'apk']) await root?.removeEntry(n, { recursive: true }).catch(() => { }); post({ wiped: 1 }); },
  turn() { if (running && ex.turn) { ex.turn(); loop(); } },
  theme(m) { if (running && ex.theme_set) { ex.theme_set(...put(m.mode || 'web')); loop(); } },
  clip(m) { if (running && ex.clip_set) { ex.clip_set(...put(String(m.text || ''))); loop(); } },
  async export() {
    if (!root) return;
    const files = [];
    const add = async (name, h) => { try { const f = await h.getFile(); files.push({ name, buf: await f.arrayBuffer() }); } catch { } };
    for (const n of ['tinydroid.disk', 'tinydroid.meta0', 'tinydroid.meta1']) {
      try { await add(n, await root.getFileHandle(n)); } catch { }
    }
    try {
      const d = await root.getDirectoryHandle('apk');
      for await (const [n, h] of d.entries()) if (h.kind === 'file') await add('apk/' + n, h);
    } catch { }
    post({ export: files }, files.map(f => f.buf));
  },
  async import(m) {
    if (!root) return;
    try {
      for (const f of m.files || []) {
        const name = String(f.name || '');
        if (!/^(tinydroid\.(disk|meta0|meta1)|apk\/[\w.+-]+)$/.test(name)) continue;
        const slash = name.indexOf('/');
        const dir = slash < 0 ? root : await root.getDirectoryHandle('apk', { create: true });
        const h = await dir.getFileHandle(slash < 0 ? name : name.slice(slash + 1), { create: true });
        const w = await h.createWritable(); await w.write(f.buf); await w.close();
      }
      post({ imported: 1 });
    } catch (e) { post({ event: 'import-fail ' + String(e && e.message || e) }); }
  },
  touch(m) { if (running) { ex.touch(m.a, m.x, m.y); loop(); } },
  wheel(m) { if (running) { ex.wheel(m.x, m.y, m.dx, m.dy, m.notch); loop(); } },
  key(m) { if (running) { ex.key(m.a, m.code, m.meta || 0); loop(); } },
  text(m) { if (running) { ex.text(...put(m.s)); loop(); } },
  compose(m) { if (running) { ex.compose(...put(m.s)); loop(); } },
  save() { if (running) save(); },
  sound() { heard = true; if (running) ex.sound(); },
  shell(m) {
    if (!running || !ex) return;
    try {
      if (m.line !== undefined) ex.shell_feed(...put(String(m.line) + '\r'));
      else if (ex.shell_start) ex.shell_start();
    } catch (e) { post({ event: 'shell ' + String(e && e.message || e) + '\n' }); return; }
    loop();
  },
  'helper-check': async () => { await checkHelper(); scheduleHelperProbe(); },
  'web-in'(m) { self.WebHost.pushSaid(m.n | 0, m.msg); },
};
onmessage = e => {
  const d = e.data;
  if (d && d.t === 'web-out') { self.WebHost.emit(d); return; }
  Promise.resolve(on[d.t](d)).catch(x => post({ event: 'dead ' + (x.stack || x) }));
};
