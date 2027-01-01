//! The device inside a web page. JavaScript supplies time, random numbers and
//! bytes of files; everything else happens in here, on one thread, in one
//! linear memory.
mod fs;
mod host;
mod pages;
use host::H;
use tinydroid_core::gfx::geom::IRect;
use tinydroid_core::machine::*;
use tinydroid_core::vm::*;

#[link(wasm_import_module = "env")]
extern "C" {
    fn js_now() -> f64;
    fn js_wall() -> f64;
    fn js_log(prio: i32, p: *const u8, n: usize);
    fn js_random(p: *mut u8, n: usize);
    fn js_event(p: *const u8, n: usize);
    fn js_audio(p: *const i16, n: usize);
    /// w x h pixels for the canvas at x, y; `last` of what changed together
    fn js_show(p: *const u8, x: i32, y: i32, w: i32, h: i32, last: i32);
    /// Synchronous read from a source: packs from 0, apps of the user from 100, the store from 1000.
    fn js_read(src: u32, off: f64, p: *mut u8, n: usize) -> i32;
    fn js_size(src: u32) -> f64;
    fn js_store_new() -> i32;
    fn js_store_write(id: u32, off: f64, p: *const u8, n: usize) -> i32;
    fn js_store_free(id: u32);
    /// Directory of the last checkpoint: its length, or its bytes if there is somewhere to put them.
    fn js_meta(p: *mut u8) -> i32;
    fn js_commit(p: *const u8, n: usize);
    /// These store files are in use, all others can go.
    fn js_keep(p: *const u32, n: usize);
}
fn log(p: i32, s: &str) { unsafe { js_log(p, s.as_ptr(), s.len()) } }

pub fn upload(path: &str, data: &[u8]) { host::upload(path, data); }
/// Linear memory minus what was never touched: parts of mapped files that
/// nobody has read, the card table of address space without a heap, and
/// stacks and buffers as far as nobody has written to them.
fn used() -> u64 { let (all, have) = tinydroid_core::mem::usage(); (core::arch::wasm32::memory_size(0) as u64 * 65536).saturating_sub((all - have) as u64 + tinydroid_core::heap::CARDS as u64 + pages::untouched() as u64) }
impl Host for H {
    // the page shows what is on the canvas when the device has had its turn, so nobody sees half a picture
    fn show(&mut self, all: &IRect, part: &IRect, px: &[u8], _stride: usize, more: bool) { unsafe { js_show(px.as_ptr(), part.l, part.t, part.w(), part.h(), (part.b == all.b && !more) as i32) } }
    fn turned(&mut self, w: i32, h: i32) { event(&format!("turned {w} {h}")) }
    fn listening(&self) -> bool { unsafe { SOUND } }
    fn audio(&mut self, pcm: &[i16]) { unsafe { js_audio(pcm.as_ptr(), pcm.len()) } }
    fn now(&self) -> u64 { self.host_now_ns() }
    fn wall_ms(&self) -> i64 { unsafe { js_wall() as i64 } }
    fn log(&mut self, p: i32, tag: &str, m: &str) { if p >= unsafe { LEVEL } { log(p, &format!("{tag}: {m}")); } }
    fn random(&mut self, b: &mut [u8]) { unsafe { js_random(b.as_mut_ptr(), b.len()) } }
    fn rss_kb(&self) -> (u64, u64) { let u = used() >> 10; (u, u) }
    fn web(&mut self, cmd: &str) -> bool { self.host_web_tell(cmd) }
    fn web_said(&mut self) -> Option<(u32, String)> { H::host_web_said(self) }
    fn web_kb(&self) -> u64 { self.host_web_memory() }
    fn resolve(&mut self, h: &str) -> Result<Vec<Vec<u8>>, i32> { self.host_net_resolve(h) }
    fn servers(&mut self) -> String { self.host_net_servers() }
    fn net_socket(&mut self, family: i32, ty: i32) -> Result<i32, i32> { self.host_net_socket(family, ty) }
    fn net_connect(&mut self, h: i32, ip: &[u8], port: u16) -> Result<(), i32> { self.host_net_connect(h, ip, port) }
    fn net_send(&mut self, h: i32, b: &[u8], to: Option<(&[u8], u16)>) -> Result<usize, i32> { self.host_net_send(h, b, to) }
    fn net_recv(&mut self, h: i32, b: &mut [u8], peek: bool) -> Result<(usize, Option<(Vec<u8>, u16)>), i32> { self.host_net_recv(h, b, peek) }
    fn net_avail(&mut self, h: i32) -> usize { self.host_net_avail(h) }
    fn net_udp(&mut self, h: i32) -> bool { self.host_net_udp(h) }
    fn net_bind(&mut self, h: i32, ip: &[u8], port: u16) -> Result<(), i32> { self.host_net_bind(h, ip, port) }
    fn net_share(&mut self, h: i32) { self.host_net_share(h) }
    fn net_name(&mut self, h: i32, peer: bool) -> Option<(Vec<u8>, u16)> { self.host_net_name(h, peer) }
    fn net_shut(&mut self, h: i32, how: i32) { self.host_net_shut(h, how) }
    fn net_poll(&mut self, h: i32) -> u16 { self.host_net_poll(h) }
    fn net_error(&mut self, h: i32) -> i32 { self.host_net_error(h) }
    fn net_close(&mut self, h: i32) { self.host_net_close(h) }
    fn net_quiet(&mut self) -> u64 { H::host_net_quiet(self) }
    fn net_count(&mut self) -> [u64; 4] { self.host_net_count() }
    fn net_belled(&mut self) -> bool { false }
    fn net_rang(&mut self) -> bool { self.host_net_rang_take() }
}
static mut LEVEL: i32 = 4;
static mut SOUND: bool = false;
static mut CONSOLE: Option<tinydroid_core::adb::Console> = None;
/// Start (or keep) the in-browser adb shell console.
#[no_mangle]
pub unsafe extern "C" fn shell_start() {
    let m = m();
    m.vm.ext.adb.get_or_insert_with(Default::default);
    if CONSOLE.is_none() { CONSOLE = Some(Default::default()); }
}
/// Keys for the in-browser adb shell console.
#[no_mangle]
pub unsafe extern "C" fn shell_feed(p: *mut u8, n: usize) {
    let s = text_arg(p, n);
    shell_start();
    if let Some(c) = CONSOLE.as_mut() { c.feed(s.as_bytes()); }
}
/// Somebody listens from now on.
#[no_mangle]
pub extern "C" fn sound() { unsafe { SOUND = true } }
static mut M: Option<Machine> = None;
fn m() -> &'static mut Machine { #[allow(static_mut_refs)] unsafe { M.as_mut().unwrap() } }
fn event(s: &str) { unsafe { js_event(s.as_ptr(), s.len()) } }

#[no_mangle]
pub extern "C" fn alloc(n: usize) -> *mut u8 { let mut v = Vec::<u8>::with_capacity(n); let p = v.as_mut_ptr(); std::mem::forget(v); p }
#[no_mangle]
pub unsafe extern "C" fn dealloc(p: *mut u8, n: usize) { drop(Vec::from_raw_parts(p, 0, n)) }
unsafe fn text_arg(p: *mut u8, n: usize) -> String { String::from_utf8_lossy(&Vec::from_raw_parts(p, n, n)).into_owned() }

/// Start the runtime with an app ("path intent", or "" for the home screen).
/// `apps`: what the browser says about languages (the best one first, with commas), the one whose dates it has, the time zone and the hours of a day, and then the APKs of the user: "path source" per line. Returns 0 if it worked.
#[no_mangle]
pub unsafe extern "C" fn boot(w: i32, h: i32, dpi: i32, level: i32, open: *mut u8, on: usize, apps: *mut u8, an: usize, helper: i32, net: i32, web: i32, budget: i32, theme: *mut u8, tn: usize, lang: *mut u8, ln: usize) -> i32 {
    let (open, apps, theme, lang) = (text_arg(open, on), text_arg(apps, an), text_arg(theme, tn), text_arg(lang, ln));
    LEVEL = level;
    std::panic::set_hook(Box::new(|i| { log(7, &format!("panic: {i}")); event(&format!("panic {i}")); #[allow(static_mut_refs)] if let Some(x) = M.as_mut() { let s = x.vm.stack(); log(7, &s); } }));
    let mut f = match fs::WebFs::new() { Ok(f) => f, Err(e) => { log(7, &e); return 1; } };
    let mut jars = vec![];
    for n in ["tinydroid.dex", "classes.dex", "classes2.dex", "classes3.dex", "classes4.dex", "classes5.dex", "classes6.dex"] {
        if let Some(d) = f.map_system(&format!("/system/framework/{n}")) { jars.push((if n == "tinydroid.dex" { "/system/framework/tinydroid.jar" } else { "/system/framework/framework.jar" }.to_string(), d)); }
    }
    let mut apps = apps.lines();
    // A 2 GB device: what Android sees as total RAM (ram_mb) and how much the guest may use before the
    // runtime starts packing and trimming memory (budget_mb). The browser grows linear memory on demand.
    // The properties match Tinydroid's own game-mode values so apps do not treat the device as low-RAM.
    let mut c = Config {
        w, h, dpi, cache: "/data/cache".into(), ram_mb: 50, budget_mb: if budget > 0 { budget as u32 } else { 2048 }, net: net != 0,
        props: vec![
            ("ro.config.low_ram".into(), "false".into()),
            ("tinydroid.cores".into(), "8".into()),
            ("tinydroid.webtheme".into(), if theme.is_empty() { "web".into() } else { theme }),
            ("dalvik.vm.heapsize".into(), "512m".into()),
            ("dalvik.vm.heapgrowthlimit".into(), "256m".into()),
        ],
        ..Default::default()
    };
    let here: Vec<&str> = apps.next().unwrap_or("").split(' ').collect();
    if let [shown, counts, zone, hours] = here[..] {
        let set = f.map_system("/data/system/prefs").map_or(String::new(), |d| String::from_utf8_lossy(d).into_owned());
        c.here(tinydroid_core::machine::languages(&shown.split(',').map(|s| s.to_string()).collect::<Vec<_>>(), counts), zone.into(), match hours { "24" => Some(true), "12" => Some(false), _ => None }, &set);
    }
    for l in apps { if let Some((p, i)) = l.rsplit_once(' ') { f.bind(p, i.parse().unwrap_or(0)); } }
    let host = H::new(helper != 0, net != 0, web != 0, if lang.is_empty() { "en-US".into() } else { lang });
    let mut x = match Machine::new(Box::new(host), Box::new(f), &jars, &c) { Ok(x) => x, Err(e) => { log(7, &e); return 2; } };
    // Keep the logcat ring from the first moment, so `logcat -d` in the in-browser shell has boot messages too.
    x.vm.ext.adb = Some(Box::new(tinydroid_core::adb::Side::default()));
    if let Err(e) = x.open(&open) { log(7, &e); return 3; }
    CONSOLE = None;
    M = Some(x);
    0
}
/// Run for up to `ms`; returns the milliseconds until there is something to do.
#[no_mangle]
pub extern "C" fn step(ms: f64) -> f64 {
    // Dynamic RAM: report only what the device is actually using (with 1.5x
    // headroom), from 50 MB up to 2 GB, so a 100 MB app never claims 2 GB.
    let used = unsafe { core::arch::wasm32::memory_size(0) as u64 * 65536 };
    let want = ((used * 3 / 2) >> 20).clamp(50, 2048) as u32;
    let x = m();
    if want > x.vm.ext.fw.ram_mb { x.vm.ext.fw.ram_mb = want; }
    let mut d = x.step((ms * 1e6) as u64);
    unsafe {
        if let Some(c) = CONSOLE.as_mut() {
            let (cd, out, over) = c.run(m());
            if !out.is_empty() { event(&format!("shell {}", String::from_utf8_lossy(&out))); }
            if over { CONSOLE = None; event("shell-exit"); }
            else if cd < d { d = cd; }
        }
    }
    for e in m().events() { event(&match e { Event::Home => "home".into(), Event::Open(s) => format!("open {s}"), Event::Keyboard(b) => format!("keyboard {}", b as i32), Event::Drawn(s) => format!("drawn {s}"), Event::Idle(s) => format!("idle {s}"), Event::Crash(s) => format!("crash {s}"), Event::Other(s) => s }); }
    if let Some(c) = m().vm.exit_code { event(&format!("exit {c}")); return -1.; }
    if d == u64::MAX { 1e9 } else { d as f64 / 1e6 }
}
#[no_mangle]
pub extern "C" fn touch(a: i32, x: f32, y: f32) { m().touch(a, x, y) }
#[no_mangle]
pub extern "C" fn wheel(x: f32, y: f32, dx: f32, dy: f32, notch: i32) { m().wheel(x, y, dx, dy, notch != 0) }
/// Rotate the device the other way round (the same as Tinydroid's window rotation).
#[no_mangle]
pub extern "C" fn turn() { m().turn(""); }
/// Put clipboard text sent from the computer into the device's clipboard file.
#[no_mangle]
pub unsafe extern "C" fn clip_set(p: *mut u8, n: usize) {
    let s = text_arg(p, n);
    if let Some(x) = M.as_mut() {
        let fs = &mut x.vm.ext.files.fs;
        if let Ok(h) = fs.open("/data/system/clip", 0x241, 0o600) {
            let _ = fs.write(h, 0, s.as_bytes());
            fs.close(h);
        }
    }
}
/// Tell the device which theme the web page is using ("web" / "light" / "dark").
#[no_mangle]
pub unsafe extern "C" fn theme_set(p: *mut u8, n: usize) {
    let s = text_arg(p, n);
    if let Some(x) = M.as_mut() { tinydroid_core::fw::os::set_prop(&mut x.vm, "tinydroid.webtheme", &s); }
}
#[no_mangle]
pub extern "C" fn key(a: i32, code: i32, meta: i32) { m().key(a, code, meta) }
#[no_mangle]
pub unsafe extern "C" fn text(p: *mut u8, n: usize) { let s = text_arg(p, n); m().text(&s) }
/// What an input method is working on
#[no_mangle]
pub unsafe extern "C" fn compose(p: *mut u8, n: usize) { let s = text_arg(p, n); m().compose(&s) }
/// Write everything that would be lost to the store.
#[no_mangle]
pub extern "C" fn save() { m().vm.ext.files.fs.sync() }
#[no_mangle]
pub extern "C" fn gc() { m().vm.gc(true); }
/// What to write to the log besides messages, for debugging.
#[no_mangle]
pub extern "C" fn trace(flags: u32) { m().vm.trace = flags; }
static mut STATS: [f64; 8] = [0.; 8];
/// [memory in use, linear memory, mapped files, of which read, java heap, classes, instructions, threads]
#[no_mangle]
pub extern "C" fn stats() -> *const f64 {
    let (all, have) = tinydroid_core::mem::usage();
    unsafe { pages::scan(24 << 20); }
    let v = &m().vm;
    #[allow(static_mut_refs)]
    unsafe { STATS = [used() as f64, core::arch::wasm32::memory_size(0) as f64 * 65536., all as f64, have as f64, v.heap.used_bytes() as f64, v.nloaded as f64, v.insns as f64, v.threads.iter().flatten().count() as f64]; STATS.as_ptr() }
}
