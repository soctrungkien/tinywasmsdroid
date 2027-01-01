/* TinyWasmDroid front-end.
   The Android-compatible runtime lives in device.js (a Web Worker) and
   tinydroid.wasm; this file is the screen, input bridge and workbench around it. */
'use strict';
  const T = k => window.TW ? window.TW.t(k) : k;

(() => {
  const $ = id => document.getElementById(id);
  const nf = new Intl.NumberFormat('en-US');
  const nf1 = new Intl.NumberFormat('en-US', { maximumFractionDigits: 1 });
  const APP_NAMES = {
    '/system/app/sketch.apk': 'Tiny Sketch',
    '/system/app/notes.apk': 'Pocket Notes',
  };
  const HOME = () => T('stHome');
  // Kept in step with ram_mb / budget_mb in web/src/lib.rs.
  const MEMORY_LIMIT_MB = 2048;

  const screenEl = $('screen');
  const hiddenInput = $('type');
  const noteEl = $('note');
  const phoneEl = $('phone');
  const toastEl = $('toast');
  const dropzone = $('dropzone');
  const apkInput = $('apk');
  const pickBtn = $('pick');
  const bootEl = $('boot');
  const bootBar = $('boot-bar');
  const bootFill = $('boot-fill');
  const bootPct = $('boot-pct');
  const bootReload = $('boot-reload');
  const statusDot = $('status-dot');
  const statusTitle = $('status-title');
  const statusChip = $('status-chip');
  const statusSub = $('status-sub');
  const memValue = $('mem-value');
  const memFill = $('mem-fill');
  const memTicks = $('mem-ticks');
  const meterEl = $('meter');
  const statClasses = $('stat-classes');
  const statThreads = $('stat-threads');
  const statFps = $('stat-fps');
  const statStorage = $('stat-storage');
  const storageStat = $('storage-stat');
  const kbBtn = $('kb');
  const fullBtn = $('full');
  const rotBtn = $('rot');
  const exportBtn = $('export-data');
  const importBtn = $('import-data');
  const importFile = $('import-file');
  const wipeDialog = $('wipe-dialog');
  const helperCard = $('helper-card');
  const helperTag = $('helper-tag');
  const helperSub = $('helper-sub');
  const helperHelp = $('helper-help');
  const helperNetVal = $('helper-net-val');
  const helperWebVal = $('helper-web-val');
  const helperNetItem = $('helper-net');
  const helperWebItem = $('helper-web');
  const helperRecheck = $('helper-recheck');

  const state = {
    ready: false,
    disk: false,
    starting: false,
    drawn: false,
    home: true,
    app: '',
    appPath: '',
    typing: false,
    half: false,
    SW: 720,
    SH: 1280,
    names: {},
    lines: [],
    pendingApk: '',
    wiped: false,
    helper: null,
    packing: false,
  };

  let worker = null;
  let workerReady = false;
  let last = '';
  let lastStats = null;
  let topScale = 0;
  let toastTimer = 0;
  let noteTimer = 0;
  let pointerDown = false;
  let lastPointer = { x: 0, y: 0 };
  let tapped = { x: 0, y: 0 };
  let firstRunDone = false;

  const label = path => {
    if (!path) return HOME();
    const p = String(path).split(' ')[0].replace(/\/+$/, '');
    if (APP_NAMES[p]) return APP_NAMES[p];
    const f = p.replace(/.*\//, '').replace(/\.(apk|xapk|apks|apkm|apk\+|zip)$/i, '').replace(/[_-]+/g, ' ').trim();
    return f ? f.replace(/(^|\s)[a-z]/g, c => c.toUpperCase()) : 'App';
  };
  const mb = bytes => bytes / 1048576;
  const fmtLoaded = bytes => nf1.format(bytes / 1e6);
  const fmtBytes = bytes => {
    if (bytes >= 1048576) return nf1.format(bytes / 1048576) + ' MB';
    if (bytes >= 1024) return nf1.format(bytes / 1024) + ' KB';
    return Math.round(bytes) + ' B';
  };
  const esc = s => String(s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const send = (msg, transfer) => { if (worker) worker.postMessage(msg, transfer || []); };

  // ---- boot overlay --------------------------------------------------------
  function showBoot(title, sub, opts) {
    opts = opts || {};
    bootEl.classList.remove('is-hidden');
    bootEl.classList.toggle('is-error', !!opts.error);
    $('boot-title').textContent = title;
    if (sub !== undefined) $('boot-sub').textContent = sub;
    bootReload.hidden = !opts.action;
    if (opts.action) {
      bootReload.textContent = opts.action;
      bootReload.onclick = opts.onaction || null;
    }
    if (opts.bar === false) {
      bootBar.style.visibility = 'hidden';
      bootPct.textContent = '';
    } else {
      bootBar.style.visibility = 'visible';
    }
    if (opts.progress === undefined || opts.progress === null) {
      bootBar.classList.add('is-indeterminate');
      bootFill.style.width = '';
      bootPct.textContent = opts.bar === false ? '' : 'please wait';
    } else {
      bootBar.classList.remove('is-indeterminate');
      const p = Math.max(0, Math.min(100, opts.progress));
      bootFill.style.width = p + '%';
      bootPct.textContent = Math.round(p) + '%';
    }
  }
  function hideBoot() { bootEl.classList.add('is-hidden'); }

  // ---- small UI helpers ----------------------------------------------------
  function toast(message, tone, ms) {
    toastEl.textContent = message;
    toastEl.dataset.tone = tone || '';
    toastEl.classList.add('is-show');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => toastEl.classList.remove('is-show'), ms || 4800);
  }
  function note(html, ms) {
    noteEl.innerHTML = html;
    noteEl.hidden = false;
    clearTimeout(noteTimer);
    noteTimer = setTimeout(() => { noteEl.hidden = true; }, ms || 8000);
  }
  noteEl.addEventListener('click', () => { noteEl.hidden = true; });

  // Logcat and runtime messages go to the browser console (F12), not onto the page.
  const LOGCAT_PRIO = ['', '', 'V', 'D', 'I', 'W', 'E', 'F'];
  function addLog(s, prio) {
    const line = String(s);
    state.lines.push(line);
    if (state.lines.length > 700) state.lines.splice(0, state.lines.length - 600);
    if (prio === undefined) { console.info('[TinyWasmDroid] ' + line); return; }
    const text = '[logcat] ' + (LOGCAT_PRIO[prio] || 'I') + ' ' + line;
    if (prio >= 6) console.error(text);
    else if (prio === 5) console.warn(text);
    else console.log(text);
  }

  function setDot(kind) {
    statusDot.className = 'status-dot' + (kind === 'booting' ? ' is-booting' : kind === 'live' ? ' is-live' : kind === 'error' ? ' is-error' : '');
  }
  function setChip(text, tone) {
    statusChip.textContent = text;
    if (tone) statusChip.dataset.tone = tone; else delete statusChip.dataset.tone;
  }
  function setStatus(title, sub, chip, chipTone, dot) {
    statusTitle.textContent = title;
    if (sub !== undefined) statusSub.textContent = sub;
    if (chip !== undefined) setChip(chip, chipTone);
    if (dot !== undefined) setDot(dot);
  }

  function actionsLocked() { return !state.ready || state.starting || !state.drawn; }
  function syncActions() {
    const locked = actionsLocked();
    pickBtn.disabled = locked;
    dropzone.classList.toggle('is-locked', locked);
    if (locked) dropzone.classList.remove('is-dragging');
    for (const b of document.querySelectorAll('.demo-card')) b.disabled = locked;
  }
  function markCurrentApp() {
    for (const b of document.querySelectorAll('.demo-card')) {
      b.classList.toggle('is-current', !!state.appPath && b.dataset.path === state.appPath);
    }
  }

  // ---- memory meter and stats ---------------------------------------------
  function renderMeter(usedMb) {
    const t = usedMb > 1024 ? MEMORY_LIMIT_MB : usedMb > 512 ? 1024 : usedMb > 300 ? 600 : usedMb > 95 ? 300 : 100;
    if (t !== topScale) {
      topScale = t;
      const marks = [0.25, 0.5, 0.75, 1].map(f => Math.round(t * f));
      memTicks.innerHTML = marks.map(v => `<span style="left:${(v / t * 100).toFixed(2)}%">${v}</span>`).join('');
    }
    memValue.textContent = String(Math.round(usedMb));
    memFill.style.width = Math.max(0, Math.min(100, usedMb / topScale * 100)) + '%';
    const over = usedMb > MEMORY_LIMIT_MB;
    meterEl.classList.toggle('is-over', over);
    meterEl.setAttribute('aria-label', T('noteMemory') + ' ' + Math.round(usedMb) + ' MB');
  }
  function updateStats(s) {
    lastStats = s;
    renderMeter(mb(s.used));
    statClasses.textContent = nf.format(s.classes);
    statThreads.textContent = nf.format(s.threads);
    statFps.textContent = nf.format(s.fps);
    statStorage.textContent = fmtBytes(s.stored);
    storageStat.title = s.disk
      ? fmtBytes(s.stored) + ' ' + T('noteStorageTitle')
      : T('noteStorageNone');
  }

  // ---- typing and screen input --------------------------------------------
  function setTypingState(typing) {
    if (!typing) flushIme();
    state.typing = typing;
    state.half = false;
    hiddenInput.value = last = '';
    kbBtn.classList.toggle('is-on', typing);
    const active = document.activeElement;
    if (typing) {
      if (active !== hiddenInput && (active === screenEl || active === document.body || active === null)) {
        hiddenInput.focus({ preventScroll: true });
      }
    } else if (active === hiddenInput) {
      hiddenInput.blur();
      screenEl.focus({ preventScroll: true });
    } else if (active === document.body || active === null) {
      screenEl.focus({ preventScroll: true });
    }
  }

  function placeCaret(v) {
    let [l, t, r, b] = v.split(' ').map(Number);
    if (![l, t, r, b].every(Number.isFinite)) return;
    if (b - t > state.SH / 7) [l, t, b] = [tapped.x, tapped.y - 20, tapped.y + 20];
    const q = screenEl.getBoundingClientRect();
    const s = hiddenInput.style;
    s.left = q.left + l / state.SW * q.width + 'px';
    s.top = q.top + t / state.SH * q.height + 'px';
    s.bottom = 'auto';
    s.height = Math.max(8, (b - t) / state.SH * q.height) + 'px';
  }

  const pos = e => {
    const r = screenEl.getBoundingClientRect();
    return {
      x: (e.clientX - r.left) / r.width * state.SW,
      y: (e.clientY - r.top) / r.height * state.SH,
    };
  };

  function pressKey(code, meta) {
    const m = meta || 0;
    send({ t: 'key', a: 0, code, meta: m });
    send({ t: 'key', a: 1, code, meta: m });
  }

  window.addEventListener('pointerdown', unlockAudio, { capture: true, passive: true });
  window.addEventListener('keydown', unlockAudio, { capture: true });

  screenEl.addEventListener('mousedown', e => { if (state.typing) e.preventDefault(); });
  screenEl.addEventListener('pointerdown', e => {
    if (!e.isPrimary || e.button) return;
    unlockAudio();
    if (state.half) {
      hiddenInput.blur();
      hiddenInput.focus({ preventScroll: true });
    }
    pointerDown = true;
    tapped = pos(e);
    lastPointer = tapped;
    try { screenEl.setPointerCapture(e.pointerId); } catch { /* not fatal */ }
    send({ t: 'touch', a: 0, ...tapped });
  });
  screenEl.addEventListener('pointermove', e => {
    if (!pointerDown || !e.isPrimary) return;
    lastPointer = pos(e);
    send({ t: 'touch', a: 2, ...lastPointer });
  });
  screenEl.addEventListener('pointerup', e => {
    if (!pointerDown || !e.isPrimary) return;
    pointerDown = false;
    lastPointer = pos(e);
    send({ t: 'touch', a: 1, ...lastPointer });
  });
  screenEl.addEventListener('pointercancel', () => {
    if (!pointerDown) return;
    pointerDown = false;
    send({ t: 'touch', a: 3, ...lastPointer });
  });
  screenEl.addEventListener('lostpointercapture', () => {
    if (!pointerDown) return;
    pointerDown = false;
    send({ t: 'touch', a: 3, ...lastPointer });
  });
  screenEl.addEventListener('contextmenu', e => {
    e.preventDefault();
    if (state.ready) pressKey(4);
  });
  screenEl.addEventListener('wheel', e => {
    e.preventDefault();
    if (state.typing) return;
    // Chrome counts a wheel in pixels, Firefox in lines: one notch is 100 there
    // and 3 here, so lines and pages are made pixels first.
    const k = [1, 33, 400][e.deltaMode] || 1;
    const far = d => -Math.max(-120, Math.min(120, d * k)) * 1.4;
    send({
      t: 'wheel', ...pos(e),
      dx: far(e.deltaX), dy: far(e.deltaY),
      notch: +((Math.abs(e.deltaY) + Math.abs(e.deltaX)) * k >= 50),
    });
  }, { passive: false });

  // ---- keyboard and text input --------------------------------------------
  const K = {
    Backspace: 67, Enter: 66, Tab: 61, Escape: 4, ArrowUp: 19, ArrowDown: 20,
    ArrowLeft: 21, ArrowRight: 22, Delete: 112, Home: 122, End: 123,
    PageUp: 92, PageDown: 93,
  };
  // Without a text field focused, letters are keys of a keyboard as well, as
  // games want them: by what stands on the key, and by its place otherwise.
  const G = { Space: 62, ShiftLeft: 59, ShiftRight: 60, ControlLeft: 113 };
  const keyCodeFor = e => {
    if (K[e.key] || state.typing || e.target === hiddenInput) return K[e.key];
    const l = e.key > '~' && /^Key[A-Z]$/.test(e.code) ? e.code[3] : e.key.toUpperCase();
    return /^[A-Z]$/.test(l) ? l.charCodeAt(0) - 65 + 29 : /^Digit\d$/.test(e.code) ? +e.code[5] + 7 : G[e.code];
  };
  // A key is down as long as somebody holds it, although it repeats, and comes
  // up as what it went down as.
  const held = new Map();
  const which = e => e.code || e.key;
  const releaseHeld = () => {
    for (const k of held.values()) send({ t: 'key', a: 1, code: k, meta: 0 });
    held.clear();
  };
  const onKeyUp = e => {
    const k = held.get(which(e));
    if (k) {
      e.preventDefault();
      held.delete(which(e));
      send({ t: 'key', a: 1, code: k, meta: +e.shiftKey });
    }
    if (e.key === 'Meta') releaseHeld();
  };
  const onKeyDown = e => {
    if (!state.ready) return;
    if (e.key === 'F9' && e.ctrlKey && e.shiftKey) {
      e.preventDefault();
      if (!e.repeat) pressKey(139, 0x3001);
      return;
    }
    if (e.metaKey || e.altKey || e.isComposing || (e.ctrlKey && e.code !== 'ControlLeft')) return;
    // UniKey and other IMEs send keyCode 229 while composing: never preventDefault
    // or swallow those keys, otherwise the IME cannot build Vietnamese syllables.
    if (e.target === hiddenInput && (e.keyCode === 229 || e.isComposing)) return;
    const k = held.get(which(e)) || keyCodeFor(e);
    if (k) {
      if (e.target === hiddenInput && (e.key === 'Backspace' || e.key === 'Enter') && e.keyCode === 229) return;
      e.preventDefault();
      held.set(which(e), k);
      send({ t: 'key', a: 0, code: k, meta: +e.shiftKey });
      hiddenInput.value = last = '';
    } else if (e.key.length === 1 && e.target !== hiddenInput) {
      e.preventDefault();
      send({ t: 'text', s: e.key });
    }
  };
  for (const x of [screenEl, hiddenInput]) {
    x.addEventListener('keydown', onKeyDown);
    x.addEventListener('keyup', onKeyUp);
    x.addEventListener('blur', releaseHeld);
  }

  // Input methods (including UniKey) work on a word in the hidden field, placed at the caret.
  // UniKey often replaces the field in several quick steps, so edits are coalesced briefly
  // before being sent; this stops characters from jumping or duplicating in the Android field.
  let imeTimer = 0;
  function flushIme() {
    if (imeTimer) { clearTimeout(imeTimer); imeTimer = 0; }
    if (state.half || hiddenInput.readOnly) return;
    const v = hiddenInput.value;
    if (v === last) return;
    let i = 0;
    while (i < v.length && i < last.length && v[i] === last[i]) i++;
    for (let k = last.length; k > i; k--) pressKey(67);
    if (v.length > i) send({ t: 'text', s: v.slice(i) });
    last = v;
  }
  hiddenInput.addEventListener('compositionstart', () => {
    flushIme();
    state.half = true;
    send({ t: 'compose', s: '' });
  });
  hiddenInput.addEventListener('compositionupdate', e => {
    if (state.half) send({ t: 'compose', s: e.data });
  });
  hiddenInput.addEventListener('compositionend', e => {
    if (!state.half) return;
    state.half = false;
    send({ t: e.data ? 'text' : 'compose', s: e.data });
    hiddenInput.value = last = '';
  });
  hiddenInput.addEventListener('input', e => {
    if (state.half || e.isComposing) return;
    if (imeTimer) clearTimeout(imeTimer);
    imeTimer = setTimeout(flushIme, 30);
  });
  hiddenInput.addEventListener('blur', flushIme);

  kbBtn.addEventListener('click', () => {
    if (!state.ready) return;
    unlockAudio();
    hiddenInput.value = last = '';
    hiddenInput.focus({ preventScroll: true });
  });

  // ---- navigation, fullscreen, audio --------------------------------------
  const padInput = gamepad(screenEl, (a, code) => { if (state.ready) send({ t: 'key', a, code, meta: 0 }); });
  for (const b of document.querySelectorAll('[data-key]')) {
    b.addEventListener('click', () => {
      if (!state.ready) return;
      unlockAudio();
      pressKey(+b.dataset.key);
      screenEl.focus({ preventScroll: true });
    });
  }

  function syncFullButton() {
    const on = document.fullscreenElement === phoneEl;
    fullBtn.classList.toggle('is-on', on);
    fullBtn.title = on ? 'Exit fullscreen' : 'Fullscreen';
    fullBtn.setAttribute('aria-label', on ? 'Exit fullscreen' : 'Enter fullscreen');
  }
  fullBtn.addEventListener('click', () => {
    if (document.fullscreenElement === phoneEl) {
      if (document.exitFullscreen) document.exitFullscreen().catch(() => {});
      return;
    }
    if (phoneEl.requestFullscreen) {
      phoneEl.requestFullscreen().catch(() => toast('Fullscreen is not allowed in this browser here.', 'error', 3600));
    } else {
      toast('This browser does not offer fullscreen here.', 'error', 3600);
    }
  });
  document.addEventListener('fullscreenchange', syncFullButton);

  let ac = null;
  let heard = 0;
  let audioBroken = false;
  function unlockAudio() {
    if (audioBroken || !workerReady) return;
    try {
      if (!ac) {
        const AC = window.AudioContext || window.webkitAudioContext;
        if (!AC) { audioBroken = true; return; }
        ac = new AC({ sampleRate: 48000 });
        send({ t: 'sound' });
      }
      if (ac.state === 'suspended') {
        const p = ac.resume();
        if (p && p.catch) p.catch(() => {});
      }
    } catch { audioBroken = true; }
  }
  function hear(d) { // 48 kHz, left and right in turn; pieces follow each other without a gap
    if (!ac || ac.state !== 'running' || !d || !d.length) return;
    const n = d.length / 2;
    if (!n) return;
    const b = ac.createBuffer(2, n, 48000);
    const l = b.getChannelData(0), r = b.getChannelData(1), t = ac.currentTime;
    for (let i = 0; i < n; i++) { l[i] = d[2 * i] / 32768; r[i] = d[2 * i + 1] / 32768; }
    if (heard < t + .01) heard = t + .06; else if (heard > t + .4) return;
    const s = ac.createBufferSource();
    s.buffer = b;
    s.connect(ac.destination);
    s.start(heard);
    heard += n / 48000;
  }

  // ---- optional host helper status (browser JS is always the fallback) ----
  function renderHelper(h) {
    if (!h) return;
    state.helper = h;
    let host = '127.0.0.1:8765';
    try { host = new URL(h.base).host || host; } catch { /* keep default */ }
    const up = !!h.up, origin = location.origin;
    helperCard.dataset.state = h.blocked ? 'blocked' : up ? (h.net ? 'on' : 'off') : 'down';
    helperTag.textContent = h.blocked ? T('hBlocked') : up ? T('hConnected') : T('hBrowser');
    helperNetItem.classList.toggle('is-on', up && h.net);
    helperWebItem.classList.toggle('is-on', up && h.web);
    helperNetVal.textContent = up ? (h.net ? T('hNetOn') : T('hNetOff')) : T('hNetBrowser');
    helperWebVal.textContent = up ? (h.web ? T('hWebReady') : T('hWebMissing')) : T('hWebBrowser');
    if (h.blocked) {
      helperSub.textContent = T('hBlockedSub');
      helperHelp.innerHTML =
        '<p>' + T('hBlockedHelp') + '</p>' +
        '<p class="helper-cmd"><code>run-helper.cmd --allow-origin ' + esc(origin) + '</code></p>' +
        '<p class="helper-cmd"><code>./run-helper.sh --allow-origin ' + esc(origin) + '</code></p>';
    } else if (up) {
      const bits = [];
      if (!h.net) bits.push(T('hOfflineMode'));
      if (!h.web) bits.push(T('hNoChrome'));
      helperSub.textContent = T('hUpSub') + ' ' + host + '. ' + T('hUpSub2');
      helperHelp.innerHTML =
        (bits.length ? '<p>' + bits.join(' ') + '</p>' : '') +
        '<p>' + T('hReloadHint') + '</p>' +
        '<p class="helper-cmd"><code>curl http://' + esc(host) + '/health</code></p>';
    } else {
      helperSub.textContent = T('hDownSub');
      helperHelp.innerHTML =
        '<p>' + T('hDownHint') + '</p>' +
        '<p class="helper-cmd"><code>python3 tinywasm-helper.py</code></p>' +
        '<p>' + T('hOneCmd') + '</p>' +
        '<p class="helper-cmd"><code>curl http://' + esc(host) + '/health</code></p>';
    }
  }
  helperRecheck.addEventListener('click', () => {
    if (!workerReady) return;
    helperTag.textContent = T('checking');
    send({ t: 'helper-check' });
  });

  // ---- APK install and demo apps ------------------------------------------
  const ARCHIVE_EXT = /\.(xapk|apks|apkm|apk\+|zip)$/i;
  const isBaseApk = n => /^base\.apk$/i.test(n);
  const isSplitApk = n => /^split[_-]/i.test(n) || /^config\./i.test(n) || /^base-/i.test(n) || /[-_.]config\./i.test(n) || /[-_.]split[_-]/i.test(n);

  const CRC_TABLE = (() => {
    const t = new Uint32Array(256);
    for (let n = 0; n < 256; n++) {
      let c = n;
      for (let k = 0; k < 8; k++) c = c & 1 ? 0xEDB88320 ^ (c >>> 1) : c >>> 1;
      t[n] = c >>> 0;
    }
    return t;
  })();
  function crc32(u8, prev) {
    let c = ~prev;
    for (let i = 0; i < u8.length; i++) c = CRC_TABLE[(c ^ u8[i]) & 255] ^ (c >>> 8);
    return ~c >>> 0;
  }
  // Pack loose split APKs into a stored (uncompressed) .zip that the runtime's
  // bundle installer reads. Files are streamed for their checksum and kept as
  // Blob parts, so even large APKs are never held whole in memory.
  async function makeStoreZip(zipName, entries) {
    const enc = new TextEncoder(), parts = [], central = [];
    const now = new Date();
    const dosTime = (now.getHours() << 11 | now.getMinutes() << 5 | (now.getSeconds() >> 1)) & 0xffff;
    const dosDate = ((Math.max(1980, now.getFullYear()) - 1980) << 9 | (now.getMonth() + 1) << 5 | now.getDate()) & 0xffff;
    let offset = 0;
    for (const [name, file] of entries) {
      const nb = enc.encode(name), size = file.size;
      if (size > 0xfffffffe) throw new Error(file.name + ' is larger than 4 GB');
      let c = 0;
      for (let o = 0; o < size; o += 4 << 20) c = crc32(new Uint8Array(await file.slice(o, o + (4 << 20)).arrayBuffer()), c);
      if (offset + 30 + nb.length + size > 0xfffffffe) throw new Error('the split bundle would be larger than 4 GB');
      const lh = new DataView(new ArrayBuffer(30));
      lh.setUint32(0, 0x04034b50, true); lh.setUint16(4, 20, true); lh.setUint16(6, 0x0800, true);
      lh.setUint16(8, 0, true); lh.setUint16(10, dosTime, true); lh.setUint16(12, dosDate, true);
      lh.setUint32(14, c, true); lh.setUint32(18, size, true); lh.setUint32(22, size, true);
      lh.setUint16(26, nb.length, true); lh.setUint16(28, 0, true);
      parts.push(new Uint8Array(lh.buffer), nb, file);
      const ch = new DataView(new ArrayBuffer(46));
      ch.setUint32(0, 0x02014b50, true); ch.setUint16(4, 20, true); ch.setUint16(6, 20, true); ch.setUint16(8, 0x0800, true);
      ch.setUint16(10, 0, true); ch.setUint16(12, dosTime, true); ch.setUint16(14, dosDate, true);
      ch.setUint32(16, c, true); ch.setUint32(20, size, true); ch.setUint32(24, size, true);
      ch.setUint16(28, nb.length, true); ch.setUint16(30, 0, true); ch.setUint16(32, 0, true);
      ch.setUint16(34, 0, true); ch.setUint16(36, 0, true); ch.setUint32(38, 0, true); ch.setUint32(42, offset, true);
      central.push(new Uint8Array(ch.buffer), nb);
      offset += 30 + nb.length + size;
    }
    let cdSize = 0;
    for (const p of central) cdSize += p.length;
    const end = new DataView(new ArrayBuffer(22));
    end.setUint32(0, 0x06054b50, true); end.setUint16(4, 0, true); end.setUint16(6, 0, true);
    end.setUint16(8, entries.length, true); end.setUint16(10, entries.length, true);
    end.setUint32(12, cdSize, true); end.setUint32(16, offset, true); end.setUint16(20, 0, true);
    const blob = new Blob([...parts, ...central, new Uint8Array(end.buffer)], { type: 'application/zip' });
    return new File([blob], zipName, { type: 'application/zip' });
  }

  // Sort chosen files into things to install: archives go as they are, loose
  // split APK sets are packed into one bundle, other APKs install on their own.
  function planInstall(input) {
    const out = [], skipped = [], taken = new Set(), groups = new Map();
    const unique = name => {
      if (!taken.has(name.toLowerCase())) { taken.add(name.toLowerCase()); return name; }
      const dot = name.lastIndexOf('.');
      const stem = dot > 0 ? name.slice(0, dot) : name, ext = dot > 0 ? name.slice(dot) : '';
      let i = 2, n;
      do { n = stem + '-' + i++ + ext; } while (taken.has(n.toLowerCase()));
      taken.add(n.toLowerCase());
      return n;
    };
    for (const it of input) {
      const file = it.file;
      if (!file) continue;
      const rel = String(it.rel || file.name || '').replace(/\\/g, '/').replace(/^\/+/, '');
      const slash = rel.lastIndexOf('/');
      const dir = slash >= 0 ? rel.slice(0, slash + 1) : '';
      const name = slash >= 0 ? rel.slice(slash + 1) : rel;
      if (!name || name.startsWith('.')) continue;
      if (ARCHIVE_EXT.test(name)) out.push({ kind: 'archive', file, name: unique(name) });
      else if (/\.apk$/i.test(name)) { if (!groups.has(dir)) groups.set(dir, []); groups.get(dir).push({ file, name }); }
      else skipped.push(name);
    }
    for (const [dir, apks] of groups) {
      const splits = apks.filter(a => isSplitApk(a.name) && !isBaseApk(a.name));
      const bases = apks.filter(a => isBaseApk(a.name));
      if (apks.length > 1 && (splits.length || bases.length)) {
        // A base.apk beside other APKs is a split install: every part in that folder belongs to the bundle.
        const group = bases.length ? [...bases, ...apks.filter(a => !isBaseApk(a.name))] : [...splits];
        const chosen = new Set(group), rest = apks.filter(a => !chosen.has(a));
        const dirs = dir.split('/').filter(Boolean);
        const label = (dirs.length ? dirs[dirs.length - 1] : 'bundle').replace(/[^\w.-]+/g, '_').slice(0, 48) || 'bundle';
        out.push({ kind: 'bundle', files: group, zipName: unique(label + '.zip') });
        for (const a of rest) out.push({ kind: 'apk', file: a.file, name: unique(a.name) });
      } else {
        for (const a of apks) out.push({ kind: 'apk', file: a.file, name: unique(a.name) });
      }
    }
    return { out, skipped };
  }

  async function addPackages(input) {
    if (actionsLocked()) {
      toast(T('toastLocked'), '', 3200);
      return;
    }
    if (state.packing) {
      toast(T('toastPacking'), '', 3000);
      return;
    }
    const { out, skipped } = planInstall(input);
    if (!out.length) {
      toast(T('toastChoose'), 'error', 5200);
      note('Choose <b>.apk</b> files or a bundle in <b>.xapk</b>, <b>.apks</b>, <b>.apkm</b>, <b>.apk+</b> or <b>.zip</b> format. For an app split into parts, select <b>base.apk</b> and every split file together.', 8000);
      return;
    }
    if (skipped.length) addLog('ui: skipped unsupported files: ' + skipped.join(', '));
    state.packing = true;
    try {
      const files = [];
      for (const o of out) {
        if (o.kind === 'bundle') {
          toast(T('toastPack') + ' ' + o.files.length + ' ' + T('toastSplit') + ' ' + o.zipName + '…', '', 8000);
          files.push(await makeStoreZip(o.zipName, o.files.map(f => ['splits/' + f.name, f.file])));
        } else {
          const f = o.file;
          files.push(o.name && o.name !== f.name ? new File([f], o.name, { type: f.type }) : f);
        }
      }
      const names = out.map(o => o.kind === 'bundle' ? o.zipName : o.name);
      state.pendingApk = names.length === 1 ? names[0] : names.length + ' packages';
      toast(names.length === 1
        ? T('toastInstalling') + ' ' + names[0] + ' ' + T('toastStoring')
        : T('toastInstalling') + ' ' + names.length + ' ' + T('toastPackages'), '', 7000);
      send({ t: 'add', files });
    } catch (err) {
      state.packing = false;
      state.pendingApk = '';
      toast(T('toastPrepareFail') + ' ' + String(err && err.message || err), 'error', 6000);
    }
  }
  pickBtn.addEventListener('click', () => { if (!pickBtn.disabled) apkInput.click(); });
  apkInput.addEventListener('change', e => {
    const files = Array.from(e.target.files || []);
    e.target.value = '';
    addPackages(files.map(f => ({ file: f, rel: f.webkitRelativePath || f.name })));
  });

  function openApp(path) {
    if (actionsLocked()) {
      toast('The device is still starting. Try again in a moment.', '', 3000);
      return;
    }
    if (!path) return;
    send({ t: 'open', what: path });
  }
  for (const card of document.querySelectorAll('.demo-card')) {
    card.addEventListener('click', () => openApp(card.dataset.path));
  }

  const hasFiles = e => !!(e.dataTransfer && Array.from(e.dataTransfer.types || []).includes('Files'));
  let dragDepth = 0;
  const clearDrag = () => {
    dragDepth = 0;
    document.body.classList.remove('is-dragging');
    dropzone.classList.remove('is-dragging');
  };
  window.addEventListener('dragenter', e => {
    if (!hasFiles(e)) return;
    e.preventDefault();
    dragDepth++;
    document.body.classList.add('is-dragging');
    if (!actionsLocked()) dropzone.classList.add('is-dragging');
  });
  window.addEventListener('dragover', e => {
    if (!hasFiles(e)) return;
    e.preventDefault();
    e.dataTransfer.dropEffect = actionsLocked() ? 'none' : 'copy';
  });
  window.addEventListener('dragleave', e => {
    if (!hasFiles(e)) return;
    dragDepth = Math.max(0, dragDepth - 1);
    if (!dragDepth) clearDrag();
  });
  // Walk dropped files and folders (webkitGetAsEntry) into { file, rel } items.
  function readEntry(entry, dir, out) {
    return new Promise(resolve => {
      if (!entry) { resolve(); return; }
      if (entry.isFile) {
        entry.file(f => { out.push({ file: f, rel: dir + (entry.name || f.name) }); resolve(); }, () => resolve());
      } else if (entry.isDirectory) {
        const reader = entry.createReader(), all = [];
        const more = () => reader.readEntries(async es => {
          if (!es.length) { for (const e of all) await readEntry(e, dir + entry.name + '/', out); resolve(); return; }
          for (const e of es) all.push(e);
          more();
        }, () => resolve());
        more();
      } else resolve();
    });
  }
  window.addEventListener('drop', e => {
    if (!hasFiles(e)) return;
    e.preventDefault();
    clearDrag();
    const dt = e.dataTransfer;
    const entries = [];
    for (const it of Array.from(dt.items || [])) {
      if (it.kind !== 'file' || !it.webkitGetAsEntry) continue;
      const en = it.webkitGetAsEntry();
      if (en) entries.push(en);
    }
    if (entries.length) {
      (async () => {
        const out = [];
        for (const en of entries) await readEntry(en, '', out);
        if (out.length) await addPackages(out);
      })().catch(err => toast(T('toastDropFail') + ' ' + String(err && err.message || err), 'error', 5000));
      return;
    }
    const files = Array.from(dt.files || []);
    if (files.length) addPackages(files.map(f => ({ file: f, rel: f.name })));
  });

  // ---- erase data, dialog ---------------------------------------------------
  $('wipe-open').addEventListener('click', () => {
    if (typeof wipeDialog.showModal === 'function') wipeDialog.showModal();
    else if (window.confirm(T('wipeTitle'))) send({ t: 'wipe' });
  });
  $('wipe-confirm').addEventListener('click', () => {
    if (state.wiped) return;
    state.wiped = true;
    wipeDialog.close('erase');
    toast(T('toastErasing'), '', 8000);
    send({ t: 'wipe' });
  });
  wipeDialog.addEventListener('click', e => { if (e.target === wipeDialog) wipeDialog.close('cancel'); });

  // ---- export / import TinyWasmDroid data as tinywasmdroid-<time>.zip -------
  function dataStamp() {
    const d = new Date(), p = n => String(n).padStart(2, '0');
    return `${d.getFullYear()}${p(d.getMonth() + 1)}${p(d.getDate())}-${p(d.getHours())}${p(d.getMinutes())}${p(d.getSeconds())}`;
  }
  async function readZip(buf) {
    const u = new Uint8Array(buf), v = new DataView(buf);
    let end = -1;
    for (let i = u.length - 22; i >= Math.max(0, u.length - 65557); i--) if (v.getUint32(i, true) === 0x06054b50) { end = i; break; }
    if (end < 0) throw new Error('not a zip file');
    const n = v.getUint16(end + 10, true);
    let p = v.getUint32(end + 16, true), out = [];
    const td = new TextDecoder();
    for (let i = 0; i < n; i++) {
      if (v.getUint32(p, true) !== 0x02014b50) throw new Error('bad central directory');
      const method = v.getUint16(p + 10, true), size = v.getUint32(p + 24, true);
      const nl = v.getUint16(p + 28, true), ex = v.getUint16(p + 30, true), cm = v.getUint16(p + 32, true);
      const off = v.getUint32(p + 42, true);
      const name = td.decode(u.subarray(p + 46, p + 46 + nl));
      const lnl = v.getUint16(off + 26, true), lex = v.getUint16(off + 28, true);
      const data = u.subarray(off + 30 + lnl + lex, off + 30 + lnl + lex + size);
      let raw;
      if (method === 0) raw = data.slice().buffer;
      else if (method === 8 && typeof DecompressionStream !== 'undefined') {
        const ds = new DecompressionStream('deflate-raw');
        raw = await new Response(new Blob([data]).stream().pipeThrough(ds)).arrayBuffer();
      } else throw new Error('unsupported zip entry: ' + name);
      out.push({ name, buf: raw });
      p += 46 + nl + ex + cm;
    }
    return out;
  }
  const budgetSel = $('budget-sel');
  const params0 = new URLSearchParams(location.search);
  const budget0 = +params0.get('budget');
  if (budget0 && budgetSel) budgetSel.value = String(budget0);
  if (budgetSel) budgetSel.addEventListener('change', () => {
    const u = new URL(location.href);
    u.searchParams.set('budget', budgetSel.value);
    location.assign(u.href);
  });
  exportBtn.addEventListener('click', () => {
    if (!state.ready) return;
    toast(T('exportStart'), '', 5000);
    send({ t: 'export' });
  });
  importBtn.addEventListener('click', () => { if (state.ready) importFile.click(); });
  importFile.addEventListener('change', async e => {
    const f = e.target.files && e.target.files[0];
    e.target.value = '';
    if (!f) return;
    try {
      toast(T('importStart'), '', 8000);
      const files = await readZip(await f.arrayBuffer());
      send({ t: 'import', files }, files.map(x => x.buf));
    } catch (err) { toast(T('importFail') + ' ' + String(err && err.message || err), 'error', 6000); }
  });
  const doRotate = () => {
    if (!state.ready) return;
    unlockAudio();
    send({ t: 'turn' });
    screenEl.focus({ preventScroll: true });
  };
  // ---- Ctrl+V: save pasted files/text out to browser storage / a file ----
  document.addEventListener('paste', async e => {
    const dt = e.clipboardData;
    if (!dt) return;
    const files = Array.from(dt.files || []);
    if (files.length) {
      e.preventDefault();
      await addPackages(files.map(f => ({ file: f, rel: f.name })));
      return;
    }
    const text = dt.getData('text/plain');
    if (!text) return;
    send({ t: 'clip', text }); // share the computer's clipboard into Android
    const intoAndroid = state.typing && document.activeElement === hiddenInput;
    if (!intoAndroid) e.preventDefault();
    try {
      const name = 'tinywasmdroid-paste-' + dataStamp() + '.txt';
      let saved = false;
      if (navigator.storage && navigator.storage.getDirectory) {
        const root = await navigator.storage.getDirectory();
        const d = await root.getDirectoryHandle('pastes', { create: true });
        const h = await d.getFileHandle(name, { create: true }), w = await h.createWritable();
        await w.write(text); await w.close(); saved = true;
      }
      const a = document.createElement('a');
      a.href = URL.createObjectURL(new Blob([text], { type: 'text/plain;charset=utf-8' }));
      a.download = name; document.body.appendChild(a); a.click(); a.remove();
      setTimeout(() => URL.revokeObjectURL(a.href), 60000);
      toast((saved ? T('pasteSaved') : T('pasteDownloaded')) + ' ' + name, 'success', 5000);
    } catch (err) { toast(T('pasteFail') + ' ' + String(err && err.message || err), 'error', 6000); }
  });

  rotBtn.addEventListener('click', doRotate);

  // ---- worker events -------------------------------------------------------
  function onReady(d) {
    state.ready = true;
    state.disk = !!d.disk;
    window.ready = 1;
    if (!d.disk) addLog('ui: browser storage unavailable; data will live in memory for this tab only');
    if (d.helper) renderHelper(d.helper);
  }
  function onStarting(what) {
    const app = what || '';
    const path = app.split(' ')[0];
    state.starting = true;
    state.drawn = false;
    state.home = !app;
    state.app = app;
    state.appPath = path;
    pointerDown = false;
    setTypingState(false);
    padInput.reset();
    padInput.start();
    markCurrentApp();
    syncActions();
    const name = state.home ? 'the home screen' : label(path);
    setStatus(
      state.home ? T('stStartingHome') : T('stStartingApp') + ' ' + label(path),
      state.home ? T('stBootHomeSub') : T('stBootAppSub'),
      T('stStartChip'), 'busy', 'booting'
    );
    showBoot(
      state.home ? T('stBootHome') : T('stBootApp') + ' ' + label(path),
      state.home ? T('stBootHomeSub') : T('stBootAppSub'),
      { progress: null }
    );
  }
  function onDrawn() {
    const first = !state.drawn;
    state.drawn = true;
    state.starting = false;
    hideBoot();
    if (!first) return;
    const name = state.home ? HOME() : label(state.appPath);
    setStatus(
      state.home ? T('stHome') : name + ' ' + T('stRunning'),
      state.home ? T('stHomeSub') : T('stRunSub'),
      state.home ? T('stHomeChip') : T('stRunChip'), undefined, 'live'
    );
    last = '';
    syncActions();
    markCurrentApp();
    document.body.dataset.ready = '1';
    firstRunDone = true;
    const active = document.activeElement;
    if (active === document.body || active === null || active === screenEl || (active && active.classList.contains('demo-card'))) {
      if (state.home || active !== screenEl) screenEl.focus({ preventScroll: true });
    }
  }
  function onAdded(paths) {
    const list = (Array.isArray(paths) ? paths : [paths]).filter(Boolean);
    state.pendingApk = '';
    state.packing = false;
    if (!list.length) return;
    if (list.length === 1 && !ARCHIVE_EXT.test(list[0])) {
      toast(T('toastInstalled') + ' ' + label(list[0]) + T('toastOnHome'), 'success', 5600);
    } else if (list.length === 1) {
      toast(T('toastPkgInstalled'), 'success', 5600);
    } else {
      toast(T('toastInstalled') + ' ' + list.length + ' ' + T('toastInstalledMany'), 'success', 6000);
    }
  }
  function onTaken() {
    state.ready = false;
    state.starting = false;
    state.drawn = false;
    syncActions();
    setStatus(T('stTaken'), T('stTakenSub'), T('stTakenChip'), 'busy', 'booting');
    showBoot(T('stTaken'), T('stTakenSub'), { bar: false });
  }
  function onBooted(d) {
    if (!d.booted) return;
    state.starting = false;
    state.drawn = false;
    syncActions();
    addLog('ui: boot failed with code ' + d.booted);
    setStatus(T('stBootFailed'), 'Runtime boot code ' + d.booted + '.', T('stErrorChip'), 'error', 'error');
    showBoot(T('noteBootFail'), 'Runtime error code ' + d.booted + '. ' + T('stBootFailedSub'), {
      error: true, bar: false, action: T('stReload'), onaction: () => location.reload(),
    });
  }
  function onTurned(size) {
    if (!Array.isArray(size) || size.length !== 2) return;
    state.SW = size[0];
    state.SH = size[1];
    phoneEl.classList.toggle('landscape', state.SW > state.SH);
  }
  function onLoad(d) {
    const isSystem = +d.what === 0;
    const key = Object.keys(state.names).find(k => state.names[k] === d.what);
    const name = isSystem ? 'the system' : (key ? label(key) : 'the app');
    const progress = d.of ? d.load / d.of * 100 : 0;
    showBoot('Loading ' + name, fmtLoaded(d.load) + ' of ' + fmtLoaded(d.of) + ' MB', { progress });
  }
  function onDead(msg) {
    const text = String(msg || '').trim();
    addLog('ui: device stopped' + (text ? ': ' + text.split('\n')[0] : ''));
    state.starting = false;
    state.drawn = false;
    pointerDown = false;
    syncActions();
    setStatus(T('stStopped'), T('stStoppedSub'), T('stRestartChip'), 'error', 'error');
    showBoot(T('stStopped'), (text ? text.split('\n')[0].slice(0, 150) : 'The runtime hit an unexpected error.') + ' ' + T('stStoppedSub'), {
      error: true, bar: false, action: T('stReload'), onaction: () => location.reload(),
    });
    setTimeout(() => { if (state.ready) send({ t: 'open', what: '' }); }, 3500);
  }
  function onDeviceEvent(e) {
    const sp = e.indexOf(' ');
    const k = sp < 0 ? e : e.slice(0, sp);
    const v = sp < 0 ? '' : e.slice(sp + 1);
    if (k === 'typing') { setTypingState(v === '1'); return; }
    if (k === 'caret') { placeCaret(v); return; }
    if (k === 'drawn') { onDrawn(); return; }
    if (k === 'keyboard') {
      if (v === '1') {
        hiddenInput.value = last = '';
        hiddenInput.focus({ preventScroll: true });
      } else if (!state.typing && document.activeElement === hiddenInput) {
        screenEl.focus({ preventScroll: true });
      }
      return;
    }
    if (k === 'pick') {
      if (actionsLocked()) toast(T('toastLocked'), '', 2800);
      else apkInput.click();
      return;
    }
    if (k === 'url') {
      if (/^https?:\/\//i.test(v)) {
        note(T('noteUrl') + ' <a href="' + esc(v) + '" target="_blank" rel="noopener noreferrer">' + esc(v.slice(0, 110)) + '</a>', 11000);
      }
      return;
    }
    if (k === 'crash') {
      note(T('noteCrash') + ' ' + esc(v.split('\n')[0].slice(0, 160)), 9000);
      return;
    }
    if (k === 'full') {
      note(T('toastFull'), 9000);
      return;
    }
    if (k === 'import-fail') {
      toast(T('importFail') + ' ' + v, 'error', 6000);
      return;
    }
    if (k === 'dead') {
      const rest = e.slice(5);
      onDead(rest);
      return;
    }
  }
  let clipboardBusy = false;
  async function hostClipboard(b64) {
    if (clipboardBusy || b64 === '-' || !b64) return;
    clipboardBusy = true;
    let text = '';
    if (b64 && b64 !== '-') {
      try { const bin = atob(b64); text = new TextDecoder().decode(Uint8Array.from(bin, c => c.charCodeAt(0))); } catch { return; }
    }
    try {
      if (navigator.clipboard && navigator.clipboard.writeText) await navigator.clipboard.writeText(text);
      else {
        const ta = document.createElement('textarea'); ta.value = text;
        ta.style.position = 'fixed'; ta.style.opacity = '0';
        document.body.appendChild(ta); ta.select(); document.execCommand('copy'); ta.remove();
      }
      toast('', '', 1);
    } catch (e) { addLog('ui: clipboard write blocked: ' + String(e && e.message || e)); }
    finally { clipboardBusy = false; }
  }
  function onWorkerMessage(d) {
    if (d.tw_web) { webIframe(d); return; }
    if (d.clip) { hostClipboard(d.clip); return; }
    if (d.pcm) { hear(d.pcm); return; }
    if (typeof d.log === 'string') { addLog(d.log, d.prio); return; }
    if (d.export) {
      try {
        const name = 'tinywasmdroid-' + dataStamp() + '.zip';
        const entries = (d.export || []).map(f => [f.name, new File([f.buf], f.name)]);
        makeStoreZip(name, entries).then(zip => {
          const a = document.createElement('a');
          a.href = URL.createObjectURL(zip); a.download = name;
          document.body.appendChild(a); a.click(); a.remove();
          setTimeout(() => URL.revokeObjectURL(a.href), 60000);
          toast(T('exportDone'), 'success', 5000);
        }).catch(err => toast(T('exportFail') + ' ' + String(err && err.message || err), 'error', 6000));
      } catch (err) { toast(T('exportFail') + ' ' + String(err && err.message || err), 'error', 6000); }
      return;
    }
    if (d.imported) { toast(T('importDone'), 'success', 3000); setTimeout(() => location.reload(), 500); return; }
    if (d.stats) { updateStats(d.stats); return; }
    if (d.load) { onLoad(d); return; }
    if ('starting' in d) { onStarting(d.starting); return; }
    if (d.taken) { onTaken(); return; }
    if ('booted' in d) { onBooted(d); return; }
    if (d.ready) { onReady(d); return; }
    if (d.helper) { renderHelper(d.helper); return; }
    if (d.turned) { onTurned(d.turned); return; }
    if (d.added) { onAdded(d.added); return; }
    if (d.wiped) { location.reload(); return; }
    if (d.event) { onDeviceEvent(d.event); return; }
  }

  function fatal(title, detail) {
    addLog('ui: ' + title + (detail ? ' — ' + detail : ''));
    state.ready = false;
    state.starting = false;
    state.drawn = false;
    syncActions();
    setStatus(T('stBootFailed'), detail || '', T('stErrorChip'), 'error', 'error');
    showBoot(title, detail || T('stBootFailedSub'), {
      error: true, bar: false, action: T('stReload'), onaction: () => location.reload(),
    });
  }

  // The service worker takes over the page before the runtime downloads its
  // files, so the WebAssembly module and packs it fetches are kept for offline
  // use. A missing or slow worker never holds the device up for long.
  function waitForServiceWorker(timeoutMs) {
    if (!('serviceWorker' in navigator) || !/^https?:$/.test(location.protocol)) return Promise.resolve();
    return new Promise(resolve => {
      let done = false;
      const finish = () => { if (done) return; done = true; clearTimeout(timer); resolve(); };
      const timer = setTimeout(finish, timeoutMs);
      if (navigator.serviceWorker.controller) { finish(); return; }
      navigator.serviceWorker.addEventListener('controllerchange', finish, { once: true });
      navigator.serviceWorker.register('sw.js').catch(finish);
    });
  }

  async function initRuntime() {
    if (typeof Worker === 'undefined' || typeof HTMLCanvasElement === 'undefined' ||
        !('transferControlToOffscreen' in HTMLCanvasElement.prototype)) {
      fatal(T('stNoSupport'), T('stNoSupportSub'));
      return;
    }
    let off;
    try { off = screenEl.transferControlToOffscreen(); }
    catch (err) { fatal(T('stCanvas'), String(err && err.message || err)); return; }

    await waitForServiceWorker(2500);
    worker = new Worker('device.js');
    worker.onmessage = e => onWorkerMessage(e.data || {});
    worker.onerror = e => {
      addLog('worker error: ' + (e.message || 'failed to load device.js'));
      fatal(T('stWorker'), e.message || 'device.js failed to load.');
    };

    let packs;
    try {
      const r = await fetch('packs.json', { cache: 'no-cache' });
      if (!r.ok) throw new Error('packs.json: HTTP ' + r.status);
      packs = await r.json();
    } catch (err) {
      fatal(T('stPacks'), String(err && err.message || err));
      return;
    }
    state.names = packs.apps || {};
    workerReady = true;
    if (!packs.packs || !Array.isArray(packs.packs)) {
      fatal(T('stPacksList'), 'packs.json does not list any packs.');
      return;
    }
    const url = f => new URL(f, location.href).href;
    const params = new URLSearchParams(location.search);
    const lv = /level=(\d)/.exec(location.search);
    const tr = /trace=(\d+)/.exec(location.search);
    // ?helper=PORT (or ?helper=http://host:port) points at a helper on another port; ?helper=0 turns it off.
    let helper;
    if (params.has('helper')) {
      const hp = (params.get('helper') || '').trim();
      if (!hp || hp === '0' || hp === 'off') helper = '';
      else if (/^https?:\/\//i.test(hp)) helper = hp;
      else if (/^\d+$/.test(hp)) helper = 'http://127.0.0.1:' + hp;
      else helper = '';
    }
    send({
      t: 'init',
      canvas: off,
      dpi: 320,
      wasm: url('tinydroid.wasm'),
      packs: packs.packs.map(x => ({ url: url(x.file), size: x.size })),
      apps: packs.apps || {},
      forget: params.has('forget'),
      level: lv ? +lv[1] : 2,
      trace: tr ? +tr[1] : 0,
      budget: /budget=(\d+)/.test(location.search) ? +/budget=(\d+)/.exec(location.search)[1] : 2048,
      theme: 'light',
      helper,
    }, [off]);
  }


  // ---- browser WebView (fallback when the local helper is not running) ----
  const webLayer = $('webview-layer');
  const webFrames = new Map();
  let webOpen = false, webScale = 1, webLang = 'en-US';
  const BRIDGE_SCRIPT = `
(function(){
  var id = 1, waiting = {}, bindings = {}, scripts = [], choose = false;
  function send(method, params, cb) {
    var mid = id++;
    if (cb) waiting[mid] = cb;
    parent.postMessage({tw_iframe:true, msg:JSON.stringify({id:mid,method:method,params:params||{}})}, '*');
  }
  function event(method, params) {
    parent.postMessage({tw_iframe:true, msg:JSON.stringify({method:method,params:params||{}})}, '*');
  }
  function inject(src) {
    try {
      window.eval(src);
    } catch (e) { }
  }
  function installBridge() {
    for (var k in bindings) {
      try { if (!window[k]) window[k] = (function(name){ return function(p){ parent.postMessage({tw_iframe:true, binding:name, payload:String(p)}, '*'); }; })(k); } catch(e) {}
    }
    for (var i = 0; i < scripts.length; i++) inject(scripts[i]);
    if (choose) installChooser();
  }
  function installChooser() {
    document.addEventListener('click', function(e) {
      var f = e.target && e.target.matches && e.target.matches('input[type=file]');
      if (!f) return;
      event('Page.fileChooserOpened', {backendNodeId: 1, mode:'single', acceptedTypes:[]});
    }, true);
  }
  window.addEventListener('message', function(e) {
    var d = e.data; if (!d || !d.tw_cmd) return;
    var c = d.cmd || {}, m = c.method, p = c.params || {}, r = {id: c.id};
    try {
      switch (m) {
        case 'Page.enable': case 'Runtime.enable': case 'Emulation.setTouchEmulationEnabled':
        case 'Emulation.setEmitTouchEventsForMouse': case 'Emulation.setScrollbarsHidden':
        case 'Emulation.setDefaultBackgroundColorOverride': case 'Emulation.setDeviceMetricsOverride':
        case 'Emulation.setUserAgentOverride': case 'Page.setFontFamilies': case 'Page.setFontSizes':
        case 'Page.setWebLifecycleState': case 'Page.setInterceptFileChooserDialog':
          if (m === 'Page.setInterceptFileChooserDialog') { choose = !!p.enabled; if (choose) installChooser(); }
          r.result = {}; break;
        case 'Runtime.addBinding':
          bindings[p.name] = true;
          try { window[p.name] = function(v){ parent.postMessage({tw_iframe:true, binding:p.name, payload:String(v)}, '*'); }; } catch(err) {}
          r.result = {}; break;
        case 'Page.addScriptToEvaluateOnNewDocument':
          scripts.push(p.source || ''); inject(p.source || ''); r.result = {}; break;
        case 'Page.getFrameTree': r.result = {frameTree:{frame:{id:'1',url:location.href}}}; break;
        case 'Page.getNavigationHistory': r.result = {currentIndex:0, entries:[{id:1,url:location.href}]}; break;
        case 'Page.navigate':
          if (/^(data:|about:blank)/i.test(p.url||'')) {
            document.open(); document.write(''); document.close();
          } else if (p.url) { location.href = p.url; }
          r.result = {frameId:'1'}; break;
        case 'Page.setDocumentContent':
          document.open(); document.write('<base href="' + (d.base || 'about:blank') + '">' + (p.html || '')); document.close();
          installBridge();
          event('Page.frameNavigated', {frame:{id:'1',url:location.href}});
          event('Page.loadEventFired', {timestamp:Date.now()/1000});
          r.result = {}; break;
        case 'Runtime.evaluate':
          r.result = {result:{type:'string', value:String(window.eval(p.expression))}}; break;
        case 'Page.startScreencast': case 'Page.stopScreencast': case 'Page.screencastFrameAck':
        case 'Page.stopLoading': case 'Page.reload': case 'Page.setScrollbarsHidden':
        case 'Input.dispatchTouchEvent': case 'Input.dispatchMouseEvent':
        case 'Input.dispatchKeyEvent': case 'Input.insertText': case 'Input.imeSetComposition':
          r.result = {}; break;
        case 'DOM.setFileInputFiles': {
          var inp = document.querySelector('input[type=file]');
          if (inp) {
            var dt = new DataTransfer();
            (p.files||[]).forEach(function(path){
              var b = d.uploads && d.uploads[path];
              if (b) dt.items.add(new File([Uint8Array.from(atob(b), function(c){return c.charCodeAt(0);})], path.split('/').pop()));
            });
            inp.files = dt.files;
            inp.dispatchEvent(new Event('change', {bubbles:true}));
          }
          r.result = {}; break;
        }
        default: r.result = {};
      }
    } catch (err) { r.error = {message:String(err && err.message || err)}; }
    if (c.id !== undefined) parent.postMessage({tw_iframe:true, msg:JSON.stringify(r)}, '*');
  });
  window.addEventListener('load', function(){ installBridge(); event('Page.loadEventFired', {timestamp:Date.now()/1000}); });
  window.addEventListener('DOMContentLoaded', function(){ installBridge(); event('Page.domContentEventFired', {timestamp:Date.now()/1000}); });
  installBridge();
})();
`;
  function webReply(n, msg) { send({ t: 'web-in', n, msg }); }
  function webFrame(n) {
    let f = webFrames.get(n);
    if (f) return f;
    const iframe = document.createElement('iframe');
    iframe.setAttribute('sandbox', 'allow-scripts allow-same-origin allow-forms allow-downloads');
    iframe.srcdoc = '<!doctype html><meta charset=utf-8><title>Web page</title>';
    iframe.addEventListener('load', () => { try { iframe.contentWindow.eval(BRIDGE_SCRIPT); } catch { } });
    webLayer.appendChild(iframe);
    f = { n, iframe, active: false };
    webFrames.set(n, f);
    return f;
  }
  function webShow(n) {
    for (const f of webFrames.values()) { f.active = f.n === n; f.iframe.hidden = f.n !== n; }
    webLayer.hidden = n === 0;
  }
  function webCommand(f, cmd, base, uploads) {
    try {
      f.iframe.contentWindow.postMessage({ tw_cmd: true, cmd, base, uploads }, '*');
    } catch { }
  }
  window.addEventListener('message', e => {
    const d = e.data;
    if (!d || !d.tw_iframe) return;
    if (d.binding) { webReply(d.n || 1, { method: 'Runtime.bindingCalled', params: { name: d.binding, payload: d.payload } }); return; }
    let m;
    try { m = JSON.parse(d.msg); } catch { return; }
    let n = 1;
    for (const f of webFrames.values()) if (f.iframe.contentWindow === e.source) { n = f.n; break; }
    webReply(n, m);
  });
  function webIframe(d) {
    if (d.op === 'quit') { webFrames.forEach(f => f.iframe.remove()); webFrames.clear(); webShow(0); return; }
    if (d.op === 'open') { webOpen = true; webScale = d.scale || 1; webLang = d.lang || 'en-US'; webLayer.hidden = false; return; }
    if (d.op === 'page') { webFrame(d.n); webShow(d.n); return; }
    if (d.op === 'shut') { const f = webFrames.get(d.n); if (f) { f.iframe.remove(); webFrames.delete(d.n); } webShow(0); return; }
    if (d.op === 'send') {
      let cmd;
      try { cmd = JSON.parse(d.msg); } catch { return; }
      const f = webFrame(d.n);
      const base = (cmd.method === 'Page.setDocumentContent' || cmd.method === 'Page.navigate') ? 'https://view.test/' : '';
      webCommand(f, cmd, base, Object.fromEntries(webUploads));
      return;
    }
    if (d.op === 'upload') {
      // uploads arrive from the worker via js_upload; keep them for DOM.setFileInputFiles
      webUploads.set(d.path, d.data);
    }
  }
  const webUploads = new Map();

  // ---- page lifecycle ------------------------------------------------------
  document.addEventListener('visibilitychange', () => {
    if (document.hidden && state.ready) send({ t: 'save' });
  });
  window.addEventListener('pagehide', () => { if (state.ready) send({ t: 'save' }); });

  window.TinyWasmDroid = {
    send,
    openApp,
    label,
    get state() { return { ready: state.ready, drawn: state.drawn, starting: state.starting, home: state.home, app: state.app, appPath: state.appPath, SW: state.SW, SH: state.SH, disk: state.disk, lines: state.lines.length, memLimit: MEMORY_LIMIT_MB }; },
    get stats() { return lastStats; },
  };

  document.addEventListener('tw-lang', () => { if (state.ready && state.drawn) { setStatus(state.home ? T('stHome') : label(state.appPath) + ' ' + T('stRunning'), state.home ? T('stHomeSub') : T('stRunSub'), state.home ? T('stHomeChip') : T('stRunChip'), undefined, 'live'); } if (state.helper) renderHelper(state.helper); syncActions(); });
  syncActions();
  renderMeter(0);
  initRuntime().catch(err => fatal(T('stFatal'), String(err && err.message || err)));
})();
