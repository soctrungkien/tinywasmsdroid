//! POSIX timers: libc makes a thread for each one, which waits for the timer's signal and then calls the application. Others, and `alarm`, send a signal themselves.
use super::proc::*;
use crate::vm::*;

fn r32(p: u64) -> u32 { unsafe { (p as usize as *const u32).read_unaligned() } }
fn r64(p: u64) -> u64 { unsafe { (p as usize as *const u64).read_unaligned() } }
fn w32(p: u64, v: u32) { if p != 0 { unsafe { (p as usize as *mut u32).write_unaligned(v) } } }
fn w64(p: u64, v: u64) { if p != 0 { unsafe { (p as usize as *mut u64).write_unaligned(v) } } }
/// The signal that libc keeps for this
const SIGNAL: u32 = 32;
/// `who`: the process that has made it (child.rs); `tid`: the thread that it is for, 0: any; `alarm`: the one of setitimer
struct Timer { who: u32, tid: u32, sig: u32, value: u64, at: u64, every: u64, alarm: bool }
impl Timer {
    /// When it is due again
    fn again(&self, now: u64) -> u64 { if self.every == 0 { 0 } else { self.at + ((now - self.at) / self.every + 1) * self.every } }
}
/// `mail`: signals for threads that wait for them
#[derive(Default)]
pub struct Timers { list: Vec<Option<Timer>>, mail: Vec<(u32, u32)> }
impl Timers {
    fn add(&mut self, t: Timer) -> usize { let l = &mut self.list; let i = l.iter().position(|t| t.is_none()).unwrap_or_else(|| { l.push(None); l.len() - 1 }); l[i] = Some(t); i }
    /// A process has ended, or it is another program from now on, which keeps only the alarm
    pub fn leave(&mut self, who: u32, turned: bool) { for t in &mut self.list { if t.as_ref().is_some_and(|t| t.who == who && !(turned && t.alarm)) { *t = None; } } }
}

/// Is it for us? Waiting for signals is, if libc's own one is among them.
pub fn known(nr: u64, set: u64) -> bool { nr != 137 || set != 0 && r64(set) >> (SIGNAL - 1) & 1 != 0 }
fn wake(vm: &mut Vm, tid: u32) { for t in vm.threads.iter_mut().flatten() { if t.id == tid && t.wait == Wait::Sleep { t.wake_at = 0; } } }
/// A signal from one thread to another
pub fn tell(vm: &mut Vm, tid: u32, sig: u32) -> bool { if sig != SIGNAL { return false; } vm.proc().timers.mail.push((tid, sig)); wake(vm, tid); true }
pub fn syscall(vm: &mut Vm, c: &mut Ctx, nr: u64, a: &[u64; 6]) -> NRes {
    let now = vm.host.now();
    let time = super::proc::span;
    let put = |p: u64, v: u64| { w64(p, v / 1_000_000_000); w64(p + 8, v % 1_000_000_000); };
    let t = &mut vm.proc().timers;
    let bad = -22i64 as u64;
    if nr == 107 {
        // clock, struct sigevent { value, signal, how, thread }, number
        let (value, sig, how, tid) = if a[1] == 0 { (0, 14, 0, 0) } else { (r64(a[1]), r32(a[1] + 8), r32(a[1] + 12), r32(a[1] + 16)) };
        // (who wants no signal looks at the timer himself)
        let i = t.add(Timer { who: vm.proc().who.pid, tid: if how == 4 { tid } else { 0 }, sig: if how == 1 { 0 } else { sig }, value, at: 0, every: 0, alarm: false });
        w32(a[2], i as u32);
        return Ok(0);
    }
    if nr == 137 {
        if let Some(i) = t.mail.iter().position(|m| m.0 == c.tid) {
            let (_, sig) = t.mail.remove(i);
            for k in 0..16 { w64(a[1] + k * 8, 0); }
            w32(a[1], sig); w32(a[1] + 8, -6i32 as u32);
            return Ok(sig as u64);
        }
        let mut next = u64::MAX;
        for (i, x) in t.list.iter_mut().enumerate() {
            let Some(x) = x else { continue };
            if x.tid != c.tid || x.at == 0 || x.sig != SIGNAL { continue; }
            if now < x.at { next = next.min(x.at); continue; }
            x.at = x.again(now);
            for k in 0..16 { w64(a[1] + k * 8, 0); }
            w32(a[1], x.sig); w32(a[1] + 8, -2i32 as u32); w32(a[1] + 16, i as u32); w64(a[1] + 24, x.value);
            return Ok(x.sig as u64);
        }
        let until = match c.pend { Pend::Until(t) => t, _ => if a[2] == 0 { u64::MAX } else { now + time(a[2]) } };
        if now >= until { return Ok(-11i64 as u64); }
        c.pend = Pend::Until(until);
        vm.t().wake_at = until.min(next);
        return Err(Trap::Block(Wait::Sleep));
    }
    let Some(slot) = t.list.get_mut(a[0] as u32 as usize) else { return Ok(bad) };
    let Some(x) = slot else { return Ok(bad) };
    let left = if x.at == 0 { 0 } else { x.at.saturating_sub(now).max(1) };
    match nr {
        108 => { put(a[1], x.every); put(a[1] + 16, left); }
        109 => {}
        110 => {
            if a[3] != 0 { put(a[3], x.every); put(a[3] + 16, left); }
            let v = time(a[2] + 16);
            x.every = time(a[2]);
            x.at = if v == 0 { 0 } else if a[1] & 1 != 0 { v } else { now + v };
            let tid = x.tid;
            wake(vm, tid);
        }
        _ => *slot = None,
    }
    Ok(0)
}
/// getitimer (`new` is 0) and setitimer. Only the clock on the wall rings; how much a program has computed nobody asks for
pub fn alarm(vm: &mut Vm, which: u64, new: u64, old: u64) -> NRes {
    if which > 2 { return Ok(-22i64 as u64); }
    let (now, who) = (vm.host.now(), vm.proc().who.pid);
    let t = &mut vm.proc().timers;
    let i = t.list.iter().position(|t| t.as_ref().is_some_and(|t| t.alarm && t.who == who)).filter(|_| which == 0);
    if old != 0 {
        let x = i.and_then(|i| t.list[i].as_ref()).filter(|x| x.at != 0);
        for (p, v) in [(old, x.map_or(0, |x| x.every)), (old + 16, x.map_or(0, |x| x.at.saturating_sub(now).max(1000)))] { w64(p, v / 1_000_000_000); w64(p + 8, v % 1_000_000_000 / 1000); }
    }
    if new != 0 && which == 0 {
        let time = |p: u64| r64(p).saturating_mul(1_000_000_000).saturating_add(r64(p + 8).saturating_mul(1000));
        if let Some(i) = i { t.list[i] = None; }
        let first = time(new + 16);
        if first != 0 { t.add(Timer { who, tid: 0, sig: 14, value: 0, at: now.saturating_add(first), every: time(new), alarm: true }); }
    }
    Ok(0)
}
/// Whoever is to send a signal does it when it is time. When the next one is due, in ns from now
pub fn ring(vm: &mut Vm) -> u64 {
    let l = &mut vm.proc().timers.list;
    if l.is_empty() { return u64::MAX; }
    let now = vm.host.now();
    let (mut next, mut due) = (u64::MAX, vec![]);
    for x in l.iter_mut().flatten().filter(|x| x.at != 0 && x.sig != 0 && x.sig != SIGNAL) {
        if x.at <= now { due.push((x.who, x.tid, x.sig)); x.at = x.again(now); }
        if x.at != 0 { next = next.min(x.at - now); }
    }
    if !due.is_empty() { next = 0; }
    for (who, tid, sig) in due {
        let me = vm.proc().who;
        if who == me.pid && me.turned == 0 { let t = if tid != 0 { tid } else { super::signal::any(vm, vm.main_tid, sig) }; super::signal::send(vm, 0, t, sig); }
        // (one that waits for its turn, or that is another program by now)
        else if !super::child::tell(vm, who, sig) { crate::adb::exec::kill(vm, if who == me.pid { me.turned } else { who } as i32, sig as i32); }
    }
    next
}
