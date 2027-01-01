//! Servers of the device for all of its processes: the app, and each program that it has started (host/src/prog.rs). On a phone they have the same ports and local sockets, so an app can talk to
//! a server that comes with it as a program, and one program to another. Here each side of the pipe between two of them has one of these. It says what is open on its side, opens what is open on
//! the other one, and hands on whoever comes there. A program may have programs of its own, so it goes on from one to the next.
use crate::vfs::{Door, FKind, Files, Queue};
use std::rc::Rc;

/// So much of a connection may be on its way before the other side has got rid of some of it
const ROOM: usize = 64 << 10;
/// The most in one piece. `Prog::tell` has to have room for it.
pub const PIECE: usize = 12 << 10;

/// A connection: what comes from the device and what goes there, each until it has ended. `room`: how much may still be sent, `owed`: how much has come that the other side does not know to be
/// gone. The number is odd for the side that has begun it.
struct Line { id: u32, from: Option<Queue>, to: Option<Queue>, room: usize, owed: usize }
#[derive(Default)]
pub struct Kin { /* what is open there, and so here, too */ doors: Vec<(String, Rc<Door>)>, /* what is open here, as the other side knows it */ said: String, lines: Vec<Line>, last: u32 }
fn alone(q: &Queue) -> bool { Rc::strong_count(q) == 1 }
fn piece(what: u8, id: u32, b: &[u8]) -> Vec<u8> { let mut v = vec![what]; v.extend((id ^ 1).to_le_bytes()); v.extend(b); v }
impl Kin {
    /// A piece from the other side
    pub fn hear(&mut self, f: &mut Files, b: &[u8]) {
        let Some((what, b)) = b.split_first() else { return };
        f.stirred = true;
        // all that is open there
        if *what == b'o' {
            let all = String::from_utf8_lossy(b);
            self.doors.retain(|d| all.lines().any(|n| n == d.0));
            for n in all.lines() { if !self.doors.iter().any(|d| d.0 == n) { if let Some(d) = f.stand(n) { self.doors.push((n.into(), d)); } } }
            return;
        }
        let Some((id, b)) = b.split_first_chunk() else { return };
        let id = u32::from_le_bytes(*id);
        // somebody there connects to this
        if *what == b'c' {
            // (who comes too late finds both directions at their end)
            let (from, to) = match f.call(&String::from_utf8_lossy(b)) { Some(FKind::Chan(from, to)) => (from, to), _ => (Some(Default::default()), Some(Default::default())) };
            self.lines.push(Line { id, from, to, room: ROOM, owed: 0 });
            return;
        }
        let Some(l) = self.lines.iter_mut().find(|l| l.id == id) else { return };
        match *what {
            // bytes; none: these were all
            b'd' if b.is_empty() => l.to = None,
            b'd' => { l.owed += b.len(); if let Some(q) = &l.to { q.borrow_mut().extend(b); } }
            // so many are gone
            b'g' => l.room += b.first_chunk().map_or(0, |n| u32::from_le_bytes(*n) as usize),
            // nobody there reads any more
            _ => l.from = None,
        }
    }
    /// The next piece for the other side. `last`: this process ends, and what it has sent arrives nevertheless.
    pub fn say(&mut self, f: &mut Files, last: bool) -> Option<Vec<u8>> {
        let mut open = String::new();
        for (n, d) in f.doors() { if open.len() + n.len() < PIECE && !self.doors.iter().any(|x| Rc::ptr_eq(&x.1, &d)) { if !open.is_empty() { open.push('\n'); } open += &n; } }
        if open != self.said { self.said = open; return Some([&b"o"[..], self.said.as_bytes()].concat()); }
        for (name, d) in &self.doors {
            let Some((FKind::Chan(from, to), ends)) = d.next() else { continue };
            self.last += 2;
            let id = self.last | 1;
            self.lines.push(Line { id, from, to, room: ROOM, owed: 0 });
            return Some(piece(b'c', id, if ends.starts_with("tcp ") { &ends } else { name }.as_bytes()));
        }
        for l in &mut self.lines {
            if let Some(q) = &l.from {
                let mut b = q.borrow_mut();
                let n = b.len().min(if last { PIECE } else { l.room.min(PIECE) });
                if n > 0 { let d: Vec<u8> = b.drain(..n).collect(); l.room -= n.min(l.room); f.stirred = true; return Some(piece(b'd', l.id, &d)); }
                let end = b.is_empty() && alone(q);
                drop(b);
                if end { l.from = None; return Some(piece(b'd', l.id, &[])); }
            }
            if let Some(q) = &l.to {
                if alone(q) { l.to = None; return Some(piece(b'x', l.id, &[])); }
                if l.owed > 0 && q.borrow().len() < ROOM / 2 { let n = std::mem::take(&mut l.owed) as u32; return Some(piece(b'g', l.id, &n.to_le_bytes())); }
            }
        }
        self.lines.retain(|l| l.from.is_some() || l.to.is_some());
        None
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    use crate::vfs::{OpenFile, SELF, SIX};
    /// Both hand on what they have, until neither has anything left.
    fn turn(a: &mut (Kin, Files), b: &mut (Kin, Files)) { loop { let (x, y) = (a.0.say(&mut a.1, false), b.0.say(&mut b.1, false)); if x.is_none() && y.is_none() { return; } if let Some(x) = x { assert!(x.len() <= PIECE + 5); b.0.hear(&mut b.1, &x); } if let Some(y) = y { a.0.hear(&mut a.1, &y); } } }
    fn net(f: &mut Files, h: i32) -> i32 { f.add(OpenFile { kind: FKind::Net(h), pos: 0, flags: 2 | 2048, path: String::new() }) }
    fn read(f: &mut Files, fd: i32) -> Option<Vec<u8>> { let mut b = vec![0; 1 << 20]; f.read(fd, &mut b, None, &mut |_| {}).unwrap().map(|n| b[..n].to_vec()) }
    #[test]
    fn one_device() {
        let (mut app, mut one, mut two): ((Kin, Files), (Kin, Files), (Kin, Files)) = Default::default();
        let other = std::cell::RefCell::new(Kin::default());
        // the app has two programs
        let swap = |app: &mut (Kin, Files)| std::mem::swap(&mut app.0, &mut *other.borrow_mut());
        let all = |app: &mut (Kin, Files), one: &mut (Kin, Files), two: &mut (Kin, Files)| for _ in 0..3 { turn(app, one); swap(app); turn(app, two); swap(app); };
        // the first one is a server at both addresses, and has a local socket
        let (a, b, l) = (net(&mut one.1, 1), net(&mut one.1, 2), one.1.unix(2 | 2048));
        assert_eq!((one.1.tcp_bind(a, (SELF, 9050)), one.1.tcp_bind(b, (SIX, 9050)), one.1.tcp_listen(a), one.1.tcp_listen(b), one.1.unix_bind(l, b"\0satu")), (Ok(()), Ok(()), Ok(Some(1)), Ok(Some(2)), Ok(())));
        all(&mut app, &mut one, &mut two);
        // so the port is taken everywhere, and nobody else gets it
        for f in [&mut app.1, &mut two.1] { let s = net(f, 3); assert_eq!((f.tcp_bind(s, (SELF, 9050)), f.tcp_bind(s, ([0; 4], 9050)), f.tcp_bind(s, (SELF, 9051)), f.doors().len()), (Err(98), Err(98), Ok(()), 3)); f.close(s).unwrap(); }
        // the app, and the other program by way of it
        for (who, ip) in [(0, SELF), (1, SIX)] {
            macro_rules! f { () => { if who == 0 { &mut app.1 } else { &mut two.1 } } }
            let c = net(f!(), 4);
            assert_eq!(f!().tcp_connect(c, &crate::vfs::seen(ip), 9050), Some(4));
            // more than is on its way at once
            let d: Vec<u8> = (0..300_000u32).map(|x| (x * 7 >> 3) as u8).collect();
            assert_eq!(f!().write(c, &d, None), Ok(d.len()));
            all(&mut app, &mut one, &mut two);
            assert_eq!(one.1.unix_accept([b, a][who], 2048), Ok(None));
            let s = one.1.unix_accept([a, b][who], 2048).unwrap().unwrap();
            assert_eq!((one.1.tcp_end(s, false), one.1.tcp_end(s, true)), (f!().tcp_end(c, true), f!().tcp_end(c, false)));
            let mut got = vec![];
            while got.len() < d.len() { got.extend(read(&mut one.1, s).unwrap()); all(&mut app, &mut one, &mut two); }
            assert!(got == d && read(&mut one.1, s).is_none());
            // one direction ends before the other
            f!().get(c).unwrap().borrow_mut().shut(1);
            all(&mut app, &mut one, &mut two);
            assert_eq!((read(&mut one.1, s), one.1.write(s, b"ya", None)), (Some(vec![]), Ok(2)));
            one.1.close(s).unwrap();
            all(&mut app, &mut one, &mut two);
            assert_eq!((read(f!(), c), read(f!(), c)), (Some(b"ya".to_vec()), Some(vec![])));
            f!().close(c).unwrap();
            all(&mut app, &mut one, &mut two);
        }
        assert!(app.0.lines.is_empty() && one.0.lines.is_empty() && two.0.lines.is_empty() && other.borrow().lines.is_empty());
        // the local socket; and whoever writes hears that nobody reads any more
        let c = two.1.unix(2 | 2048);
        two.1.unix_connect(c, b"\0satu").unwrap();
        all(&mut app, &mut one, &mut two);
        let s = one.1.unix_accept(l, 2048).unwrap().unwrap();
        one.1.close(s).unwrap();
        all(&mut app, &mut one, &mut two);
        assert_eq!((read(&mut two.1, c), two.1.write(c, b"x", None)), (Some(vec![]), Err(32)));
        // what a program has sent before its end arrives, and then its ports are free
        let c = net(&mut app.1, 5);
        assert_eq!(app.1.tcp_connect(c, &SELF, 9050), Some(5));
        all(&mut app, &mut one, &mut two);
        let s = one.1.unix_accept(a, 2048).unwrap().unwrap();
        assert_eq!(one.1.write(s, &[7; 200_000], None), Ok(200_000));
        while let Some(x) = one.0.say(&mut one.1, true) { app.0.hear(&mut app.1, &x); }
        app.0 = Kin::default();
        assert_eq!((read(&mut app.1, c).unwrap().len(), read(&mut app.1, c)), (200_000, Some(vec![])));
        let s = net(&mut app.1, 6);
        assert_eq!((app.1.tcp_bind(s, (SELF, 9050)), app.1.doors().len()), (Ok(()), 0));
    }
}
