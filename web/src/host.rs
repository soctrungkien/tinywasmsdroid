//! The bridge to the optional local helper on the computer (helper/tinywasm-helper.py).
//! Network sockets and WebView pages are done by the helper; this side speaks a
//! small line protocol to it through synchronous JavaScript calls.
use super::js_now;

#[link(wasm_import_module = "env")]
extern "C" {
    /// Send a request line to the helper. Returns the response length, or -1 if the helper is away.
    fn js_host(req: *const u8, req_len: usize) -> i32;
    fn js_host_read(out: *mut u8, len: usize);
    /// Put a WebView file chooser's temporary file where the helper's browser can read it.
    fn js_upload(path: *const u8, path_len: usize, data: *const u8, data_len: usize) -> i32;
}

const B64: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

fn b64e(data: &[u8]) -> String {
    if data.is_empty() { return "-".into(); }
    let mut out = String::with_capacity((data.len() + 2) / 3 * 4);
    for c in data.chunks(3) {
        let n = (c[0] as u32) << 16 | (c.get(1).copied().unwrap_or(0) as u32) << 8 | c.get(2).copied().unwrap_or(0) as u32;
        out.push(B64[((n >> 18) & 63) as usize] as char);
        out.push(B64[((n >> 12) & 63) as usize] as char);
        out.push(if c.len() > 1 { B64[((n >> 6) & 63) as usize] as char } else { '=' });
        out.push(if c.len() > 2 { B64[(n & 63) as usize] as char } else { '=' });
    }
    out
}

fn b64d(s: &str) -> Vec<u8> {
    if s.is_empty() || s == "-" { return Vec::new(); }
    let mut out = Vec::with_capacity(s.len() / 4 * 3 + 2);
    let mut acc = 0u32;
    let mut bits = 0u32;
    for &c in s.as_bytes() {
        let v = match c {
            b'A'..=b'Z' => c - b'A',
            b'a'..=b'z' => c - b'a' + 26,
            b'0'..=b'9' => c - b'0' + 52,
            b'+' => 62,
            b'/' => 63,
            b'=' => break,
            _ => continue,
        } as u32;
        acc = acc << 6 | v;
        bits += 6;
        if bits >= 8 {
            bits -= 8;
            out.push((acc >> bits) as u8);
            acc &= (1 << bits) - 1;
        }
    }
    out
}

/// One request to the helper. None: the helper is not reachable at all.
/// The outer Result is the transport; the inner one is the helper's answer (OK text or ERR errno).
fn call(req: &str) -> Option<Result<String, i32>> {
    let n = unsafe { js_host(req.as_ptr(), req.len()) };
    if n < 0 { return None; }
    let mut buf = vec![0u8; n as usize];
    if n > 0 { unsafe { js_host_read(buf.as_mut_ptr(), n as usize); } }
    let text = String::from_utf8_lossy(&buf);
    let s = text.trim_end_matches(|c| c == '\r' || c == '\n');
    if s == "OK" { return Some(Ok(String::new())); }
    if let Some(rest) = s.strip_prefix("OK ") { return Some(Ok(rest.to_string())); }
    if let Some(rest) = s.strip_prefix("ERR ") { return Some(Err(rest.trim().parse().unwrap_or(5))); }
    Some(Err(5))
}

pub struct H {
    /// The local helper was there when this app started.
    helper: bool,
    /// The helper said apps may use the network.
    net: bool,
    /// The helper found Chrome, Chromium or Edge for WebView pages.
    web: bool,
    lang: String,
    lang_sent: bool,
    rang: bool,
    quiet_at: u64,
    count: [u64; 4],
}

impl H {
    pub fn new(helper: bool, net: bool, web: bool, lang: String) -> H {
        // A new app (or a reloaded page) starts with no WebView pages open: close any
        // engine the previous runtime left behind so its pages and Chrome profile are fresh.
        if helper && web { let _ = call("web quit"); }
        H { helper, net, web, lang, lang_sent: false, rang: false, quiet_at: 0, count: [0; 4] }
    }
    pub fn host_now_ns(&self) -> u64 { (unsafe { js_now() } * 1e6) as u64 + 1_000_000_000 }
    fn touch(&mut self) { self.quiet_at = self.host_now_ns(); }

    // ---- network ----
    pub fn host_net_resolve(&mut self, h: &str) -> Result<Vec<Vec<u8>>, i32> {
        if h == "localhost" { return Ok(vec![tinydroid_core::vfs::SELF.to_vec()]); }
        if !self.helper || !self.net { return Err(2); }
        let req = format!("resolve {}", b64e(h.as_bytes()));
        match call(&req) {
            Some(Ok(body)) => {
                self.touch();
                let v: Vec<Vec<u8>> = body.split_whitespace().filter(|t| *t != "-").map(b64d).filter(|x| !x.is_empty()).collect();
                if v.is_empty() { Err(2) } else { Ok(v) }
            }
            Some(Err(e)) => Err(e),
            None => Err(2),
        }
    }
    pub fn host_net_servers(&mut self) -> String {
        if !self.helper || !self.net { return String::new(); }
        match call("servers") { Some(Ok(body)) => body, _ => String::new() }
    }
    pub fn host_net_socket(&mut self, _family: i32, ty: i32) -> Result<i32, i32> {
        if !self.helper { return Err(13); }
        match call(&format!("socket {ty}")) {
            Some(Ok(body)) => body.trim().parse::<i32>().map_err(|_| 5),
            Some(Err(e)) => Err(e),
            None => Err(13),
        }
    }
    pub fn host_net_connect(&mut self, h: i32, ip: &[u8], port: u16) -> Result<(), i32> {
        if !self.helper { return Err(101); }
        match call(&format!("connect {h} {} {port}", b64e(ip))) {
            Some(Ok(_)) => { self.touch(); Ok(()) }
            Some(Err(e)) => Err(e),
            None => Err(101),
        }
    }
    pub fn host_net_send(&mut self, h: i32, b: &[u8], to: Option<(&[u8], u16)>) -> Result<usize, i32> {
        if !self.helper { return Err(32); }
        let mut req = format!("send {h} {}", b64e(b));
        if let Some((ip, port)) = to { req.push_str(&format!(" {} {port}", b64e(ip))); }
        match call(&req) {
            Some(Ok(body)) => {
                let mut t = body.split_whitespace();
                let n = t.next().and_then(|x| x.parse::<usize>().ok()).ok_or(5)?;
                let rang = t.next().and_then(|x| x.parse::<u8>().ok()).unwrap_or(0) != 0;
                self.rang |= rang;
                self.count[2] += n as u64;
                self.count[3] += (n as u64 + 1399) / 1400;
                self.touch();
                Ok(n)
            }
            Some(Err(e)) => Err(e),
            None => Err(32),
        }
    }
    pub fn host_net_recv(&mut self, h: i32, b: &mut [u8], peek: bool) -> Result<(usize, Option<(Vec<u8>, u16)>), i32> {
        if !self.helper { return Err(107); }
        let req = format!("recv {h} {} {}", b.len(), if peek { 1 } else { 0 });
        match call(&req) {
            Some(Ok(body)) => {
                let mut t = body.split_whitespace();
                let n = t.next().and_then(|x| x.parse::<usize>().ok()).ok_or(5)?;
                let data = t.next().map(b64d).unwrap_or_default();
                let ftok = t.next().unwrap_or("-");
                let port = t.next().and_then(|x| x.parse::<u16>().ok()).unwrap_or(0);
                let k = n.min(b.len()).min(data.len());
                b[..k].copy_from_slice(&data[..k]);
                let from = if ftok == "-" || ftok.is_empty() {
                    None
                } else {
                    let ip = b64d(ftok);
                    if ip.is_empty() { None } else { Some((ip, port)) }
                };
                self.touch();
                if !peek {
                    self.count[0] += k as u64;
                    self.count[1] += (k as u64 + 1399) / 1400;
                }
                Ok((k, from))
            }
            Some(Err(e)) => Err(e),
            None => Err(107),
        }
    }
    pub fn host_net_avail(&mut self, h: i32) -> usize {
        if !self.helper { return 0; }
        match call(&format!("avail {h}")) {
            Some(Ok(body)) => body.trim().parse::<usize>().unwrap_or(0),
            _ => 0,
        }
    }
    pub fn host_net_udp(&mut self, h: i32) -> bool {
        if !self.helper { return false; }
        matches!(call(&format!("udp {h}")), Some(Ok(body)) if body.trim() == "1")
    }
    pub fn host_net_bind(&mut self, h: i32, ip: &[u8], port: u16) -> Result<(), i32> {
        if !self.helper { return Ok(()); }
        match call(&format!("bind {h} {} {port}", b64e(ip))) {
            Some(Ok(_)) => Ok(()),
            Some(Err(e)) => Err(e),
            None => Ok(()),
        }
    }
    pub fn host_net_share(&mut self, h: i32) {
        if self.helper { let _ = call(&format!("share {h}")); }
    }
    pub fn host_net_name(&mut self, h: i32, peer: bool) -> Option<(Vec<u8>, u16)> {
        if !self.helper { return None; }
        match call(&format!("name {h} {}", if peer { 1 } else { 0 })) {
            Some(Ok(body)) => {
                let mut t = body.split_whitespace();
                let tok = t.next()?;
                if tok == "-" || tok.is_empty() { return None; }
                let port = t.next().and_then(|x| x.parse::<u16>().ok()).unwrap_or(0);
                let ip = b64d(tok);
                if ip.is_empty() { None } else { Some((ip, port)) }
            }
            _ => None,
        }
    }
    pub fn host_net_shut(&mut self, h: i32, how: i32) {
        if self.helper { let _ = call(&format!("shut {h} {how}")); }
    }
    pub fn host_net_poll(&mut self, h: i32) -> u16 {
        if !self.helper { return 0; }
        match call(&format!("poll {h}")) {
            Some(Ok(body)) => body.trim().parse::<u16>().unwrap_or(0),
            _ => 0,
        }
    }
    pub fn host_net_error(&mut self, h: i32) -> i32 {
        if !self.helper { return 111; }
        match call(&format!("error {h}")) {
            Some(Ok(body)) => body.trim().parse::<i32>().unwrap_or(111),
            Some(Err(e)) => e,
            None => 111,
        }
    }
    pub fn host_net_close(&mut self, h: i32) {
        if self.helper { let _ = call(&format!("close {h}")); }
    }
    pub fn host_net_quiet(&self) -> u64 {
        if self.quiet_at == 0 { u64::MAX } else { self.host_now_ns().saturating_sub(self.quiet_at) }
    }
    pub fn host_net_count(&self) -> [u64; 4] { self.count }
    pub fn host_net_rang_take(&mut self) -> bool { let r = self.rang; self.rang = false; r }

    // ---- WebView engine (Chrome/Edge through the helper) ----
    pub fn host_web_tell(&mut self, cmd: &str) -> bool {
        if !self.helper { return false; }
        if cmd == "there" { return self.web; }
        if cmd == "own" { return false; }
        if cmd == "quit" { return matches!(call("web quit"), Some(Ok(_))); }
        if let Some(rest) = cmd.strip_prefix("open ") {
            if !self.web { return false; }
            let Some((scale, folder)) = rest.split_once(' ') else { return false; };
            if scale.is_empty() || folder.is_empty() { return false; }
            if !self.lang_sent {
                let req = format!("web lang {}", b64e(self.lang.as_bytes()));
                let _ = call(&req);
                self.lang_sent = true;
            }
            let req = format!("web open {} {}", scale, b64e(folder.as_bytes()));
            return matches!(call(&req), Some(Ok(body)) if body.trim() == "1");
        }
        if let Some(n) = cmd.strip_prefix("page ") {
            let n = n.trim();
            if n.is_empty() || !n.chars().all(|c| c.is_ascii_digit()) { return false; }
            return matches!(call(&format!("web page {n}")), Some(Ok(body)) if body.trim() == "1");
        }
        if let Some(rest) = cmd.strip_prefix("send ") {
            let Some((n, msg)) = rest.split_once(' ') else { return false; };
            if n.is_empty() || !n.chars().all(|c| c.is_ascii_digit()) { return false; }
            let req = format!("web send {} {}", n, b64e(msg.as_bytes()));
            return matches!(call(&req), Some(Ok(body)) if body.trim() == "1");
        }
        if let Some(n) = cmd.strip_prefix("shut ") {
            let n = n.trim();
            if n.is_empty() || !n.chars().all(|c| c.is_ascii_digit()) { return false; }
            return matches!(call(&format!("web shut {n}")), Some(Ok(body)) if body.trim() == "1");
        }
        false
    }
    pub fn host_web_said(&mut self) -> Option<(u32, String)> {
        if !self.helper { return None; }
        let Some(Ok(body)) = call("web said") else { return None; };
        let mut t = body.split_whitespace();
        let page = t.next()?.parse::<u32>().ok()?;
        let tok = t.next()?;
        if tok == "-" || tok.is_empty() { return None; }
        let data = b64d(tok);
        if data.is_empty() { return None; }
        Some((page, String::from_utf8_lossy(&data).into_owned()))
    }
    pub fn host_web_memory(&self) -> u64 {
        if !self.helper { return 0; }
        match call("web kb") {
            Some(Ok(body)) => body.trim().parse::<u64>().unwrap_or(0),
            _ => 0,
        }
    }
}

pub fn upload(path: &str, data: &[u8]) {
    unsafe { js_upload(path.as_ptr(), path.len(), data.as_ptr(), data.len()); }
}
