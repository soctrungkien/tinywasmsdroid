//! Big blocks straight from fresh pages. A page that nobody has written costs
//! nothing, so zeroed memory must not be cleared by hand, and the stack of a
//! thread is only as big as what the thread has used of it.
use std::alloc::*;

pub const BIG: usize = 256 << 10;
const P: usize = 65536;
struct Block { at: usize, len: usize, zero: usize, file: bool }
static mut BLOCKS: Vec<Block> = Vec::new();
static mut FREE: Vec<(usize, usize)> = Vec::new();
static mut NEXT: usize = 0;
pub struct Pages;
#[global_allocator]
static A: Pages = Pages;

/// `n` bytes on a page boundary, zero if asked for; null if there is no more memory.
#[allow(static_mut_refs)]
pub unsafe fn take(n: usize, zeroed: bool, file: bool) -> *mut u8 {
    let n = (n + P - 1) & !(P - 1);
    // the smallest hole that fits
    let hole = FREE.iter().enumerate().filter(|x| x.1 .1 >= n).min_by_key(|x| x.1 .1).map(|x| x.0);
    let (at, fresh) = match hole {
        Some(i) => { let (a, l) = FREE[i]; if l == n { FREE.swap_remove(i); } else { FREE[i] = (a + n, l - n); } (a, false) }
        None => { let p = core::arch::wasm32::memory_grow(0, n / P); if p == usize::MAX { return std::ptr::null_mut(); } (p * P, true) }
    };
    if zeroed && !fresh { std::ptr::write_bytes(at as *mut u8, 0, n); }
    BLOCKS.push(Block { at, len: n, zero: if fresh { n } else { 0 }, file });
    at as *mut u8
}
#[allow(static_mut_refs)]
unsafe fn give(p: usize) {
    let i = match BLOCKS.iter().rposition(|b| b.at == p) { Some(i) => i, None => return };
    let b = BLOCKS.swap_remove(i);
    let (mut a, mut n) = (b.at, b.len);
    // join the holes on both sides
    while let Some(i) = FREE.iter().position(|f| f.0 + f.1 == a || a + n == f.0) { let f = FREE.swap_remove(i); a = a.min(f.0); n += f.1; }
    FREE.push((a, n));
}
unsafe impl GlobalAlloc for Pages {
    unsafe fn alloc(&self, l: Layout) -> *mut u8 { if l.size() < BIG { System.alloc(l) } else { take(l.size(), false, false) } }
    unsafe fn alloc_zeroed(&self, l: Layout) -> *mut u8 { if l.size() < BIG { System.alloc_zeroed(l) } else { take(l.size(), true, false) } }
    unsafe fn dealloc(&self, p: *mut u8, l: Layout) { if l.size() < BIG { System.dealloc(p, l) } else { give(p as usize) } }
    unsafe fn realloc(&self, p: *mut u8, l: Layout, n: usize) -> *mut u8 {
        if l.size() < BIG && n < BIG { return System.realloc(p, l, n); }
        if l.size() >= BIG && n >= BIG && (n + P - 1) / P == (l.size() + P - 1) / P { return p; }
        let q = self.alloc(Layout::from_size_align_unchecked(n, l.align()));
        if !q.is_null() { std::ptr::copy_nonoverlapping(p, q, l.size().min(n)); self.dealloc(p, l); }
        q
    }
}
/// Look at up to `n` bytes of the big blocks and note what is still untouched.
#[allow(static_mut_refs)]
pub unsafe fn scan(n: usize) {
    let mut left = n;
    for _ in 0..BLOCKS.len() {
        if left == 0 { break; }
        if NEXT >= BLOCKS.len() { NEXT = 0; }
        let b = &mut BLOCKS[NEXT];
        NEXT += 1;
        if b.file { continue; }
        b.zero = (b.at..b.at + b.len).step_by(4096).filter(|p| std::slice::from_raw_parts(*p as *const u64, 512).iter().all(|v| *v == 0)).count() * 4096;
        left = left.saturating_sub(b.len);
    }
}
/// Bytes of big blocks that hold nothing.
#[allow(static_mut_refs)]
pub fn untouched() -> usize { unsafe { BLOCKS.iter().filter(|b| !b.file).map(|b| b.zero).sum() } }
