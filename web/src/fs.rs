//! Files of the web version. The system image is one compressed pack that is
//! read in 32 KiB blocks; mapped files are filled in as they are looked at.
use super::*;
use tinydroid_core::vfs::*;
use std::collections::{BTreeMap, HashMap};

const BLOCK: usize = 32 << 10;
struct Pack { files: Vec<(u64, u32)>, table: Vec<(u32, u32)>, data: u64, last: Vec<(u32, Vec<u8>, u32)>, clock: u32 }
static mut PACK: Option<Pack> = None;
#[allow(static_mut_refs)]
fn pack() -> &'static mut Pack { unsafe { PACK.as_mut().unwrap() } }
fn read(src: u32, off: u64, b: &mut [u8]) -> usize { let k = unsafe { js_read(src, off as f64, b.as_mut_ptr(), b.len()) }; k.max(0) as usize }
impl Pack {
    /// Bytes of file `f` at `off`.
    fn get(&mut self, f: u32, off: u64, out: &mut [u8]) -> usize {
        let (size, first) = self.files[f as usize];
        if off >= size { return 0; }
        let n = out.len().min((size - off) as usize);
        let mut at = 0;
        while at < n {
            let o = off as usize + at;
            let c = first + (o / BLOCK) as u32;
            let k = (n - at).min(BLOCK - o % BLOCK);
            self.clock += 1;
            let i = match self.last.iter().position(|x| x.0 == c) { Some(i) => i, None => {
                // the upper bits say which pack the block is in
                let (a, l) = self.table[c as usize];
                let mut z = vec![0u8; (l & 0xfffff) as usize];
                read(l >> 20, a as u64 + if l >> 20 == 0 { self.data } else { 0 }, &mut z);
                let want = (size as usize - (c - first) as usize * BLOCK).min(BLOCK);
                let v = if z.len() == want { z } else { miniz_oxide::inflate::decompress_to_vec_with_limit(&z, BLOCK).unwrap_or_default() };
                if self.last.len() < 12 { self.last.push((c, v, 0)); self.last.len() - 1 } else { let i = (0..12).min_by_key(|i| self.last[*i].2).unwrap(); self.last[i] = (c, v, 0); i }
            } };
            self.last[i].2 = self.clock;
            out[at..at + k].copy_from_slice(&self.last[i].1[o % BLOCK..o % BLOCK + k]);
            at += k;
        }
        n
    }
}
fn fill_pack(f: u32, off: u64, p: *mut u8, n: usize) { pack().get(f, off, unsafe { std::slice::from_raw_parts_mut(p, n) }); }
fn fill_src(s: u32, off: u64, p: *mut u8, n: usize) { read(s, off, unsafe { std::slice::from_raw_parts_mut(p, n) }); }
/// Address space for a file; pages that are never written cost nothing.
fn region(n: usize) -> *mut u8 { unsafe { pages::take(n, false, true) } }

/// Big files are kept by the page, on disk if the browser lets it.
struct Far;
impl Store for Far {
    fn create(&mut self) -> Option<u32> { let k = unsafe { js_store_new() }; if k < 0 { None } else { Some(k as u32) } }
    fn read(&mut self, id: u32, off: u64, b: &mut [u8]) -> usize { read(id, off, b) }
    fn write(&mut self, id: u32, off: u64, b: &[u8]) -> bool { unsafe { js_store_write(id, off as f64, b.as_ptr(), b.len()) >= 0 } }
    fn free(&mut self, id: u32) { unsafe { js_store_free(id) } }
    fn map(&mut self, id: u32, len: usize) -> Option<*mut u8> { let p = region(len); if p.is_null() { return None; } tinydroid_core::mem::add(p as usize, len, id, fill_src); Some(p) }
}
#[derive(Clone, Copy)]
enum H { Pack(u32), Src(u32, u64), Mem(u32) }
/// Memory that writes through to a file: address, length, open file, offset, checksum of what the file has.
struct Shared { a: usize, n: usize, h: u32, off: u64, sum: u64 }
fn sum(d: &[u8]) -> u64 { let (a, b, c) = unsafe { d.align_to::<u64>() }; let f = |h: u64, v: u64| (h ^ v).wrapping_mul(0x100_0000_01b3).rotate_left(23); let h = b.iter().fold(0xcbf2_9ce4_8422_2325, |h, v| f(h, *v)); a.iter().chain(c).fold(h, |h, v| f(h, *v as u64)) }
pub struct WebFs { shared: Vec<Shared>, sys: BTreeMap<String, u32>, dirs: std::collections::BTreeSet<String>, links: HashMap<String, String>, mem: MemFs, open: Vec<Option<H>>, bound: HashMap<String, (u32, u64)>, maps: BTreeMap<usize, usize>, seen: HashMap<(bool, u32), usize>, sends: HashMap<u32, String> }
impl WebFs {
    pub fn new() -> Result<WebFs, String> {
        let mut h = [0u8; 16];
        if read(0, 0, &mut h) != 16 || &h[..4] != b"MPK1" { return Err("the system pack is damaged".into()); }
        let u = |b: &[u8], o: usize| u32::from_le_bytes(b[o..o + 4].try_into().unwrap());
        let (nf, nc, il) = (u(&h, 4), u(&h, 8), u(&h, 12));
        let mut z = vec![0u8; il as usize];
        read(0, 16, &mut z);
        let ix = miniz_oxide::inflate::decompress_to_vec(&z).map_err(|_| "pack index")?;
        let mut t = vec![0u8; nc as usize * 8];
        read(0, 16 + il as u64, &mut t);
        let mut f = WebFs { shared: vec![], sys: BTreeMap::new(), dirs: Default::default(), links: HashMap::new(), mem: MemFs::new(), open: vec![], bound: HashMap::new(), maps: BTreeMap::new(), seen: HashMap::new(), sends: HashMap::new() };
        f.mem.store = Some(Box::new(Far));
        let mut files = vec![];
        let mut o = 0;
        for _ in 0..nf {
            let n = u16::from_le_bytes([ix[o], ix[o + 1]]) as usize;
            let p = String::from_utf8_lossy(&ix[o + 2..o + 2 + n]).into_owned();
            o += 2 + n;
            let kind = ix[o];
            o += 1;
            let mut d = p.as_str();
            while let Some(i) = d.rfind('/') { d = &d[..i]; if d.is_empty() || !f.dirs.insert(d.into()) { break; } }
            if kind == 1 { let k = u16::from_le_bytes([ix[o], ix[o + 1]]) as usize; f.links.insert(p, String::from_utf8_lossy(&ix[o + 2..o + 2 + k]).into_owned()); o += 2 + k; }
            else { files.push((u(&ix, o) as u64, u(&ix, o + 4))); f.sys.insert(p, files.len() as u32 - 1); o += 8; }
        }
        unsafe { PACK = Some(Pack { files, table: t.chunks_exact(8).map(|c| (u(c, 0), u(c, 4))).collect(), data: 16 + il as u64 + t.len() as u64, last: vec![], clock: 0 }); }
        // what earlier runs left behind
        let mut meta = vec![0u8; unsafe { js_meta(std::ptr::null_mut()) } as usize];
        let ids = if meta.is_empty() { None } else { unsafe { js_meta(meta.as_mut_ptr()); } f.mem.restore(&meta) }.unwrap_or_default();
        unsafe { js_keep(ids.as_ptr(), ids.len()); }
        for d in ["/data", "/data/data", "/data/app", "/data/local", "/data/local/tmp", "/data/misc", "/data/user", "/data/user/0", "/data/user_de", "/data/user_de/0", "/data/system", "/data/cache", "/storage", "/storage/emulated", "/storage/emulated/0", "/mnt"] { let _ = f.mem.mkdir(d); }
        Ok(f)
    }
    pub fn bind(&mut self, p: &str, src: u32) { self.bound.insert(p.into(), (src, unsafe { js_size(src) } as u64)); }
    pub fn map_system(&mut self, p: &str) -> Option<&'static [u8]> { let h = self.open(p, 0, 0).ok()?; let n = self.fstat(h).ok()?.size as usize; let r = self.map(h, 0, n, false, true).ok()?; self.close(h); Some(unsafe { std::slice::from_raw_parts(r, n) }) }
    fn resolve(&self, p: &str) -> String {
        let mut p = norm(p);
        for _ in 0..4 { match self.links.get(&p) { Some(t) => p = if t.starts_with('/') { t.clone() } else { norm(&format!("{}/{t}", p.rsplit_once('/').map_or("", |x| x.0))) }, None => break } }
        if let Some(r) = p.strip_prefix("/sdcard") { p = format!("/storage/emulated/0{r}"); }
        p
    }
    fn ro(p: &str) -> bool { p == "/system" || p.starts_with("/system/") || p.starts_with("/apex") || p.starts_with("/vendor") || p.starts_with("/product") }
    fn add(&mut self, h: H) -> u32 { let i = self.open.iter().position(|x| x.is_none()).unwrap_or_else(|| { self.open.push(None); self.open.len() - 1 }); self.open[i] = Some(h); i as u32 }
    fn h(&self, h: u32) -> Result<H, i32> { self.open.get(h as usize).copied().flatten().ok_or(EBADF) }
}
fn file(size: u64, ino: u64) -> Stat { Stat { mode: S_REG | 0o644, size, mtime: 0, ino, nlink: 1 } }
impl Fs for WebFs {
    fn open(&mut self, path: &str, flags: i32, mode: u32) -> Result<u32, i32> {
        let p = self.resolve(path);
        if let Some((s, n)) = self.bound.get(&p) { let h = H::Src(*s, *n); return Ok(self.add(h)); }
        if Self::ro(&p) {
            if flags & 3 != 0 { return Err(30); }
            if let Some(i) = self.sys.get(&p) { let h = H::Pack(*i); return Ok(self.add(h)); }
            return Err(if self.dirs.contains(&p) { EISDIR } else { ENOENT });
        }
        self.mem.clock = unsafe { js_wall() } as i64;
        let k = self.mem.open(&p, flags, mode)?;
        let h = self.add(H::Mem(k));
        // Files that WebPage.copy writes for <input type=file> live under app_webview/send/:
        // when they are closed, hand them to the helper so its Chrome can read them.
        if p.contains("/app_webview/send/") && flags & 3 != 0 { self.sends.insert(h, p); }
        Ok(h)
    }
    fn close(&mut self, h: u32) {
        if let Ok(H::Mem(k)) = self.h(h) {
            if let Some(path) = self.sends.remove(&h) {
                if let Ok(st) = self.mem.fstat(k) {
                    let size = st.size as usize;
                    let mut data = vec![0u8; size];
                    let mut off = 0usize;
                    while off < data.len() {
                        match self.mem.read(k, off as u64, &mut data[off..]) {
                            Ok(0) => break,
                            Ok(n) => off += n,
                            Err(_) => break,
                        }
                    }
                    data.truncate(off);
                    crate::upload(&path, &data);
                }
            }
            self.mem.close(k);
        }
        if let Some(x) = self.open.get_mut(h as usize) { *x = None; }
    }
    fn read(&mut self, h: u32, off: u64, b: &mut [u8]) -> Result<usize, i32> { match self.h(h)? { H::Pack(i) => Ok(pack().get(i, off, b)), H::Src(s, n) => { let k = b.len().min(n.saturating_sub(off) as usize); Ok(read(s, off, &mut b[..k])) } H::Mem(k) => self.mem.read(k, off, b) } }
    fn write(&mut self, h: u32, off: u64, b: &[u8]) -> Result<usize, i32> { match self.h(h)? { H::Mem(k) => self.mem.write(k, off, b), _ => Err(EBADF) } }
    fn fstat(&mut self, h: u32) -> Result<Stat, i32> { match self.h(h)? { H::Pack(i) => Ok(file(pack().files[i as usize].0, 1 << 32 | i as u64)), H::Src(s, n) => Ok(file(n, 2 << 32 | s as u64)), H::Mem(k) => self.mem.fstat(k) } }
    fn stat(&mut self, path: &str, follow: bool) -> Result<Stat, i32> {
        let p = self.resolve(path);
        if let Some((s, n)) = self.bound.get(&p) { return Ok(file(*n, 2 << 32 | *s as u64)); }
        if Self::ro(&p) {
            if let Some(i) = self.sys.get(&p) { return Ok(file(pack().files[*i as usize].0, 1 << 32 | *i as u64)); }
            return if self.dirs.contains(&p) { Ok(Stat { mode: S_DIR | 0o755, size: 4096, mtime: 0, ino: 3, nlink: 2 }) } else { Err(ENOENT) };
        }
        self.mem.stat(&p, follow)
    }
    fn truncate(&mut self, h: u32, len: u64) -> Result<(), i32> { match self.h(h)? { H::Mem(k) => self.mem.truncate(k, len), _ => Err(EBADF) } }
    fn list(&mut self, path: &str) -> Result<Vec<String>, i32> {
        let p = self.resolve(path);
        if !Self::ro(&p) { let mut v = self.mem.list(&p)?; let pre = format!("{p}/"); v.extend(self.bound.keys().filter_map(|k| k.strip_prefix(&pre)).filter(|k| !k.contains('/')).map(|k| k.to_string())); return Ok(v); }
        if !self.dirs.contains(&p) { return Err(ENOENT); }
        let pre = format!("{p}/");
        let mut v: Vec<String> = self.sys.keys().chain(self.dirs.iter()).chain(self.links.keys()).filter(|k| k.starts_with(&pre) && !k[pre.len()..].contains('/')).map(|k| k[pre.len()..].to_string()).collect();
        v.sort();
        v.dedup();
        Ok(v)
    }
    fn mkdir(&mut self, path: &str) -> Result<(), i32> { let p = self.resolve(path); if Self::ro(&p) { return Err(30); } self.mem.mkdir(&p) }
    fn remove(&mut self, path: &str, dir: Option<bool>) -> Result<(), i32> { let p = self.resolve(path); if Self::ro(&p) { return Err(30); } if self.bound.remove(&p).is_some() { event(&format!("removed {p}")); return Ok(()); } self.mem.remove(&p, dir) }
    fn set_mtime(&mut self, path: &str, ms: i64) -> Result<(), i32> { let p = self.resolve(path); if Self::ro(&p) { return Err(30); } self.mem.set_mtime(&p, ms) }
    fn sync(&mut self) { self.msync(0, usize::MAX); if let Some(d) = self.mem.checkpoint() { unsafe { js_commit(d.as_ptr(), d.len()); } } }
    fn rename(&mut self, a: &str, b: &str) -> Result<(), i32> { let (a, b) = (self.resolve(a), self.resolve(b)); if Self::ro(&a) || Self::ro(&b) { return Err(30); } self.mem.rename(&a, &b) }
    fn map(&mut self, h: u32, off: u64, len: usize, write: bool, shared: bool) -> Result<*mut u8, i32> {
        let (src, fill): (u32, tinydroid_core::mem::Fill) = match self.h(h)? { H::Mem(k) => return self.mem.map(k, off, len, write, shared), H::Pack(i) => (i, fill_pack), H::Src(s, _) => (s, fill_src) };
        if write || off != 0 || len < 32768 {
            // small or odd: a plain copy
            let v = Box::leak(vec![0u8; len.max(1)].into_boxed_slice());
            self.read(h, off, v)?;
            return Ok(v.as_mut_ptr());
        }
        // the same file is mapped once, however often it is opened
        let key = (matches!(self.h(h)?, H::Pack(_)), src);
        if let Some(p) = self.seen.get(&key) { return Ok(*p as *mut u8); }
        let p = region(len);
        if p.is_null() { return Err(12); }
        tinydroid_core::mem::add(p as usize, len, src, fill);
        self.seen.insert(key, p as usize);
        Ok(p)
    }
    fn unmap(&mut self, _p: *mut u8, _len: usize) {}
    fn mmap(&mut self, a: u64, n: usize, prot: i32, flags: i32, h: Option<u32>, off: u64) -> Result<u64, i32> {
        let n = (n + 4095) & !4095;
        let p = if flags & 0x10 != 0 { a as usize } else {
            let p = unsafe { std::alloc::alloc_zeroed(std::alloc::Layout::from_size_align_unchecked(n, 4096)) } as usize;
            if p == 0 { return Err(12); }
            self.maps.insert(p, n);
            p
        };
        let d = unsafe { std::slice::from_raw_parts_mut(p as *mut u8, n) };
        if flags & 0x10 != 0 { d.fill(0); }
        if let Some(h) = h {
            self.read(h, off, d)?;
            if let (H::Mem(k), true) = (self.h(h)?, flags & 1 != 0 && prot & 2 != 0) {
                // the length of the file bounds what is written back
                let len = (self.mem.fstat(k)?.size.saturating_sub(off) as usize).min(n);
                let h = self.mem.dup(k)?;
                self.shared.push(Shared { a: p, n: len, h, off, sum: sum(&d[..len]) });
            }
        }
        Ok(p as u64)
    }
    fn msync(&mut self, a: u64, n: usize) {
        let (a, e) = (a as usize, (a as usize).saturating_add(n));
        for s in self.shared.iter_mut().filter(|s| s.a < e && s.a + s.n > a) {
            let d = unsafe { std::slice::from_raw_parts(s.a as *const u8, s.n) };
            let k = sum(d);
            if k != s.sum { s.sum = k; self.mem.clock = unsafe { js_wall() } as i64; let _ = self.mem.write(s.h, s.off, d); }
        }
    }
    fn munmap(&mut self, a: u64, n: usize) { self.msync(a, n); let gone: Vec<usize> = (0..self.shared.len()).rev().filter(|i| { let s = &self.shared[*i]; s.a >= a as usize && s.a < a as usize + n }).collect(); for i in gone { let s = self.shared.swap_remove(i); self.mem.close(s.h); } let n = (n + 4095) & !4095; if self.maps.get(&(a as usize)) == Some(&n) { self.maps.remove(&(a as usize)); unsafe { std::alloc::dealloc(a as usize as *mut u8, std::alloc::Layout::from_size_align_unchecked(n, 4096)); } } }
    fn mremap(&mut self, a: u64, o: usize, n: usize, f: i32) -> Result<u64, i32> {
        let (o, n) = ((o + 4095) & !4095, (n + 4095) & !4095);
        if n <= o { return Ok(a); }
        if f & 1 == 0 { return Err(12); }
        let p = self.mmap(0, n, 3, 0x22, None, 0)?;
        unsafe { std::ptr::copy_nonoverlapping(a as usize as *const u8, p as usize as *mut u8, o); }
        // a shared mapping moves with its file
        self.msync(a, o);
        if let Some(i) = self.shared.iter().position(|s| s.a == a as usize) {
            let (h, off) = (self.shared[i].h, self.shared[i].off);
            let len = (self.mem.fstat(h)?.size.saturating_sub(off) as usize).min(n);
            let d = unsafe { std::slice::from_raw_parts_mut(p as usize as *mut u8, n) };
            if len > o { self.mem.read(h, off + o as u64, &mut d[o..len])?; }
            self.shared[i] = Shared { a: p as usize, n: len, h, off, sum: sum(&d[..len]) };
        }
        self.munmap(a, o);
        Ok(p)
    }
    fn mapped(&mut self, a: u64, n: usize) -> bool { a >= 4096 && a + n as u64 <= core::arch::wasm32::memory_size(0) as u64 * 65536 }
    /// Fresh memory is zero already; looking at it does not make it resident.
    fn zero(&mut self, a: u64, n: usize) -> bool { unsafe { std::slice::from_raw_parts(a as usize as *const u64, n / 8) }.iter().all(|v| *v == 0) }
    fn space(&self) -> (u64, u64) { (1 << 30, 2 << 30) }
}
