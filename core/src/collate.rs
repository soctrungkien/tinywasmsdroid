// Parts follow ICU (Unicode License), see NOTICE
//! In which order a language has its words, for databases (COLLATE LOCALIZED, UNICODE). The tables are ICU's; they lie in its data files and are read in place: one for all
//! letters (ucadata.icu), and one for what a language does in another way (coll/sv.res).
//!
//! Each letter stands for weights of three kinds, which are compared one kind after the other: which letter it is, its accent, its case.
use crate::natives::bundle::{Chain, Data};
use crate::uchar::{self, w16, w32, Table};
use std::cmp::Ordering;
use std::collections::VecDeque;

/// One table: what each letter leads to (a word that is a weight or says where there are more), weights, such words, and trees with what follows or precedes a letter.
/// `moved`: scripts that come before others here, as a byte for each first byte of a weight, and where the limits for those that are not moved as a whole begin
/// `how`: ICU's options for the language; `kinds`: where the weights of spaces, punctuation and scripts begin
#[derive(Clone, Copy)]
struct Part { d: &'static [u8], how: u32, letters: Option<(Table, usize)>, weights: usize, words: usize, trees: usize, moved: Option<(usize, usize, usize)>, kinds: usize }
/// Options: letters that count as nothing (how far, two bits further), capitals come first, or are looked at together with what is no accent, and the last accent counts first
const QUIET: u32 = 0xc;
const CAPITALS: u32 = 0x100;
const CASES: u32 = 0x200;
const BACK: u32 = 0x800;
/// "Look into the table for all"
const ELSEWHERE: u32 = 0xc0;
/// An accent and a case like those of most
const COMMON: u64 = 0x0500_0500;
impl Part {
    fn open(d: &'static [u8]) -> Option<Part> {
        crate::mem::at(d, 0, 24);
        if d.get(12..17)? != b"UCol\x05" { return None; }
        let p = w16(d, 0);
        let ix = |i: usize| if i < w32(d, p) { w32(d, p + i * 4) } else { 0 };
        let t = p + ix(7);
        let letters = (ix(8) >= ix(7) + 8).then(|| Table::wide(d, t));
        let (codes, table) = (p + ix(5), p + ix(6));
        // (the numbers of the scripts come first, and a limit is larger than any of them)
        let n = (ix(6) - ix(5)) / 4;
        let limits = (0..n).position(|i| w32(d, codes + i * 4) >> 16 != 0).unwrap_or(n);
        Some(Part { d, how: ix(1) as u32 & 0xffff, letters, weights: p + ix(9), words: p + ix(11), trees: p + ix(13), kinds: p + ix(16), moved: (ix(7) >= ix(6) + 256).then_some((table, codes + limits * 4, n - limits)) })
    }
    fn letter(&self, c: u32) -> u32 { self.letters.map_or(ELSEWHERE, |(t, v)| w32(self.d, v + t.place(c) * 4) as u32) }
    fn word(&self, i: usize) -> u32 { w32(self.d, self.words + i * 4) as u32 }
    fn weight(&self, i: usize) -> u64 { let p = self.weights + i * 8; w32(self.d, p) as u64 | (w32(self.d, p + 4) as u64) << 32 }
    fn unit(&self, i: usize) -> usize { w16(self.d, self.trees + i * 2) }
    fn two(&self, i: usize) -> u32 { (self.unit(i) << 16 | self.unit(i + 1)) as u32 }
    /// Where the weights of a kind end. 0: spaces, 1: punctuation, 2: symbols, 3: signs of money
    fn end(&self, kind: usize) -> u32 {
        let u = |i: usize| w16(self.d, self.kinds + i * 2);
        let n = 1 + u(0);
        (u(n + 17 + u(n + kind)) as u32) << 16
    }
    /// One step in a tree (ICU's UCharsTrie). A place in it: a unit, and how many more have to be as they stand there
    fn step(&self, (mut p, left): (usize, usize), c: usize) -> Option<(usize, usize)> {
        let u = |i: usize| self.unit(i);
        if left > 0 { return (u(p) == c).then_some((p + 1, left - 1)); }
        let mut node = u(p);
        p += 1;
        if node >= 0x40 {
            if node & 0x8000 != 0 { return None; }
            if node >= 0x4040 { p += if node < 0x7fc0 { 1 } else { 2 }; }
            node &= 0x3f;
        }
        if node >= 0x30 { return (u(p) == c).then_some((p + 1, node - 0x30)); }
        let mut n = node;
        if n == 0 { n = u(p); p += 1; }
        n += 1;
        while n > 5 {
            let (k, d) = (u(p), u(p + 1));
            p += 2;
            let more = match d { 0..=0xfbff => 0, 0xffff => 2, _ => 1 };
            if c < k { n >>= 1; p += more + match more { 0 => d, 1 => (d - 0xfc00) << 16 | u(p), _ => u(p) << 16 | u(p + 1) }; } else { n -= n >> 1; p += more; }
        }
        for _ in 1..n {
            let (k, v) = (u(p), u(p + 1));
            p += 1;
            let more = match v & 0x7fff { 0..=0x3fff => 0, 0x7fff => 2, _ => 1 };
            if k == c {
                // (the end of a branch, or how far on it goes)
                if v & 0x8000 != 0 { return Some((p, 0)); }
                p += 1 + more;
                return Some((p + match more { 0 => v, 1 => (v - 0x4000) << 16 | u(p - 1), _ => u(p - 2) << 16 | u(p - 1) }, 0));
            }
            p += 1 + more;
        }
        (u(p) == c).then_some((p + 1, 0))
    }
    fn value(&self, p: usize) -> Option<u32> {
        let n = self.unit(p);
        Some(match n {
            0..=0x3f => return None,
            0x8000.. => match n & 0x7fff { n @ 0..=0x3fff => n as u32, 0x7fff => self.two(p + 1), n => ((n - 0x4000) << 16 | self.unit(p + 1)) as u32 },
            0x40..=0x403f => (n >> 6) as u32 - 1,
            0x4040..=0x7fbf => (((n & 0x7fc0) - 0x4040) << 10 | self.unit(p + 1)) as u32,
            _ => self.two(p + 1),
        })
    }
    /// The same for a letter, and what the tree says there
    fn go(&self, mut at: (usize, usize), c: u32) -> Option<((usize, usize), Option<u32>)> {
        for x in char::from_u32(c)?.encode_utf16(&mut [0; 2]) { at = self.step(at, *x as usize)?; }
        Some((at, if at.1 == 0 { self.value(at.0) } else { None }))
    }
    /// The longest beginning of `l` that a tree has: what it says there, where that is, and how many letters it has
    fn follow(&self, tree: usize, l: impl Iterator<Item = u32>) -> (Option<u32>, (usize, usize), usize) {
        let (mut at, mut best) = ((tree, 0), (None, (tree, 0), 0));
        for (i, c) in l.enumerate() {
            let Some((to, v)) = self.go(at, c) else { break };
            at = to;
            if v.is_some() { best = (v, at, i + 1); }
        }
        best
    }
}
/// A word that is one weight
fn plain(w: u32) -> Option<u64> { match w & 0xff { 0xc1 => Some(((w & 0xffff_ff00) as u64) << 32 | COMMON), 0xc2 => Some((w & 0xffff_ff00) as u64), 0xc0.. => None, _ => Some(((w & 0xffff_0000) as u64) << 32 | (w as u64 & 0xff00) << 16 | (w as u64 & 0xff) << 8) } }
/// Letters that follow each other as their numbers do have one weight for the first of them, and how far apart they are.
fn apart(c: u32, w: u64) -> u32 {
    let (p, low) = ((w >> 32) as u32, w as u32);
    let mut n = (c - (low >> 8)) * (low & 0x7f) + (p >> 8 & 255) - 2;
    let mut r = (n % 254 + 2) << 8;
    n /= 254;
    let (first, many) = if low & 0x80 != 0 { (4, 251) } else { (2, 254) };
    n += (p >> 16 & 255) - first;
    r |= (n % many + first) << 16;
    r | (p & 0xff00_0000) + (n / many << 24)
}
/// The weight of what is no letter yet
fn unknown(c: u32) -> u32 { let c = c + 1; 2 + c % 18 * 14 | (2 + c / 18 % 254) << 8 | (4 + c / 4572 % 251) << 16 | 0xfe << 24 }

/// The order of one language
pub struct Order { own: Option<Part>, all: Part, how: u32, /* what has a smaller weight counts as nothing */ quiet: u32 }
impl Order {
    /// `lang`: such as sv_SE; one that has nothing of its own has the order that is there for all.
    pub fn of(d: Data, lang: &str) -> Option<Order> {
        let c = Chain::open(d, "coll/", lang, "root");
        let kind = c.text("collations/default").unwrap_or("standard".into());
        let all = Part::open(d.item("coll/ucadata.icu")?)?;
        let own = c.find(&format!("collations/{kind}/%%CollationBin")).and_then(|n| Part::open(n.b.bytes(n.r)?));
        let how = own.unwrap_or(all).how;
        Some(Order { own, all, how, quiet: if how & QUIET != 0 { all.end(how as usize >> 4 & 7) } else { 0 } })
    }
    /// `whole`: words that differ only in accents or capitals are not the same, and come in the order of these.
    pub fn cmp(&self, a: &str, b: &str, whole: bool) -> Ordering {
        if a == b { return Ordering::Equal; }
        let by = |f: &dyn Fn(u64) -> u32| { let l = |s| Walk::new(self, s).map(f).filter(|w| *w != 0); l(a).cmp(l(b)) };
        let r = by(&|w| (w >> 32) as u32);
        if !whole || r.is_ne() { return r; }
        let accent = |w: u64| (w >> 16) as u32 & 0xffff;
        let back = |s| { let mut l: Vec<u32> = Walk::new(self, s).map(accent).filter(|w| *w != 0).collect(); l.reverse(); l };
        let r = if self.how & BACK != 0 { back(a).cmp(&back(b)) } else { by(&accent) };
        r.then_with(|| by(&|w| {
            let t = w as u32 & if self.how & CASES != 0 { 0xff3f } else { 0x3f3f };
            if self.how & (CASES | CAPITALS) != CASES | CAPITALS || t <= 0x100 { t } else if w as u32 >> 16 != 0 { t ^ 0xc000 } else { t + 0x4000 }
        }))
    }
    /// Some languages have their own script before the others.
    fn moved(&self, w: u64) -> u64 {
        let (p, Some((o, (table, limits, n)))) = ((w >> 32) as u32, self.own.and_then(|o| Some((o, o.moved?)))) else { return w };
        let at = table + (p >> 24) as usize;
        crate::mem::at(o.d, at, 1);
        let b = o.d[at] as u32;
        let p = if b != 0 || p <= 1 { b << 24 | p & 0xff_ffff } else { (0..n).map(|i| w32(o.d, limits + i * 4) as u32).find(|l| p | 0xffff < *l).map_or(p, |l| p.wrapping_add(l << 24)) };
        (p as u64) << 32 | w & 0xffff_ffff
    }
}
/// The weights of a text, one after the other. `t`: its next letters, taken apart, of which `i` are done; `quiet`: the last letter counted as nothing
struct Walk<'a> { o: &'a Order, s: std::str::Chars<'a>, t: Vec<u32>, i: usize, out: VecDeque<u64>, quiet: bool }
impl<'a> Walk<'a> {
    fn new(o: &'a Order, s: &'a str) -> Walk<'a> { Walk { o, s: s.chars(), t: vec![], i: 0, out: VecDeque::new(), quiet: false } }
    fn add(&mut self, c: u32) {
        if let Some((a, b)) = uchar::split(c) { self.add(a); if b != 0 { self.add(b); } return; }
        // marks on one letter have an order
        let (n, mut at) = (uchar::order(c), self.t.len());
        if n != 0 { while at > self.i && uchar::order(self.t[at - 1]) > n { at -= 1; } }
        self.t.insert(at, c);
    }
    fn weigh(&mut self, c: u32) {
        let o = self.o;
        let mut p = o.own.unwrap_or(o.all);
        let mut w = p.letter(c);
        if w == ELSEWHERE { p = o.all; w = p.letter(c); }
        loop {
            if let Some(x) = plain(w) { self.out.push_back(x); break; }
            let (k, n) = (w as usize >> 13, w as usize >> 8 & 31);
            match w & 15 {
                4 => self.out.extend([((w & 0xff00_0000) as u64) << 32 | 0x0500_0000 | (w as u64 & 0xff_0000) >> 8, (w as u64 & 0xff00) << 16 | 0x0500]),
                5 => self.out.extend((k..k + n).filter_map(|i| plain(p.word(i)))),
                6 => self.out.extend((k..k + n).map(|i| p.weight(i))),
                // what stands before it matters, or what follows
                8 => { w = p.follow(k + 2, self.t[..self.i - 1].iter().rev().copied()).0.unwrap_or_else(|| p.two(k)); continue; }
                9 => {
                    let (mut said, mut at, many) = p.follow(k + 2, self.t[self.i..].iter().copied());
                    self.i += many;
                    // a mark belongs to its letter also behind another one, as the circumflex of ộ does behind the dot
                    let (mut j, mut high) = (self.i, 0);
                    while w & 0x400 != 0 && j < self.t.len() {
                        let n = uchar::order(self.t[j]);
                        if n == 0 { break; }
                        match if n > high { p.go(at, self.t[j]) } else { None } { Some((to, v @ Some(_))) => { (said, at) = (v, to); self.t.remove(j); } _ => { high = n; j += 1; } }
                    }
                    w = said.unwrap_or_else(|| p.two(k));
                    continue;
                }
                10 => { w = p.word(k); continue; }
                11 => { w = p.word(0); continue; }
                14 => self.out.push_back((apart(c, p.weight(k)) as u64) << 32 | COMMON),
                _ => self.out.push_back((unknown(c) as u64) << 32 | COMMON),
            }
            break;
        }
    }
}
impl Iterator for Walk<'_> {
    type Item = u64;
    fn next(&mut self) -> Option<u64> {
        loop {
            if let Some(w) = self.out.pop_front() {
                // (so do the marks behind it)
                let p = (w >> 32) as u32;
                if p != 0 { self.quiet = p > 0x200_0000 && p < self.o.quiet; }
                if self.quiet { continue; }
                return Some(self.o.moved(w));
            }
            if self.i > 64 { self.t.drain(..self.i - 4); self.i = 4; }
            while self.t.len() < self.i + 8 { let Some(c) = self.s.next() else { break }; self.add(c as u32); }
            let c = *self.t.get(self.i)?;
            self.i += 1;
            self.weigh(c);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    /// Needs a system image: TINYDROID_SYS=<image>
    fn data() -> Option<Data> {
        let p = std::env::var("TINYDROID_SYS").ok()?;
        let of = |n: &str| -> Option<&'static [u8]> { Some(Box::leak(std::fs::read(format!("{p}/apex/com.android.i18n/etc/icu/{n}66l.dat")).ok()?.into_boxed_slice())) };
        let first = of("icudt").unwrap();
        uchar::open(first);
        Some(Data::of(first, of("world")))
    }
    #[test]
    fn words_have_the_order_of_their_language() {
        let Some(d) = data() else { return };
        let sorted = |lang: &str, l: &str| { let o = Order::of(d, lang).unwrap(); let mut v: Vec<&str> = l.split(' ').collect(); v.sort_by(|a, b| o.cmp(a, b, true)); v.join(" ") };
        let all = "_a -a (c) $ 1 10 2 a e E é É Z α ά β а е ё ж я א ب ก กา เก แก ข 가 한 あ ア 一 中";
        let mut l: Vec<&str> = all.split(' ').collect();
        l.reverse();
        assert_eq!(sorted("en_US", &l.join(" ")), all);
        assert_eq!(sorted("", "zebra Öl Zoo öl apfel st ol Äpfel ss ß Apfel äpfel"), "apfel Apfel äpfel Äpfel ol öl Öl ss ß st zebra Zoo");
        assert_eq!(sorted("fr", "côté côte coté cote"), "cote coté côte côté");
        let o = Order::of(d, "en").unwrap();
        assert_eq!((o.cmp("Müller", "muller", false), o.cmp("Mu\u{308}ller", "Müller", true), o.cmp("ab", "abc", false), o.cmp("", "a", true)), (Ordering::Equal, Ordering::Equal, Ordering::Less, Ordering::Less));
        // a text that is longer than what is looked at once
        let long = "żółw ".repeat(40);
        assert_eq!((o.cmp(&(long.clone() + "a"), &(long.clone() + "B"), false), o.cmp(&long.to_uppercase(), &long, false)), (Ordering::Less, Ordering::Equal));
        if !d.whole() { return; }
        assert_eq!(sorted("sv_SE", "ö ä å z a"), "a z å ä ö");
        assert_eq!(sorted("cs", "ci ch h i c č d"), "c ci č d h ch i");
        assert_eq!(sorted("tr_TR", "i ı h j ş s t"), "h ı i j s ş t");
        assert_eq!(sorted("ru", "a я 1 б z"), "1 б я a z");
        assert_eq!(sorted("zh_CN", "中 阿 王 李 b"), "阿 李 王 中 b");
        assert_eq!(sorted("hu", "cukor csiga cz ccsa d"), "cukor cz ccsa csiga d");
        assert_eq!(sorted("vi", "ộ o ơ ô ọ p ồ"), "o ọ ô ồ ộ ơ p");
        // capitals first, the last accent first, no punctuation
        assert_eq!(sorted("da", "aa a A å z Å B b"), "A a B b z Å å aa");
        assert_eq!(sorted("fr_CA", "côté côte coté cote"), "cote côte coté côté");
        assert_eq!(sorted("th", "กข ก.ก กา เก ก-ค แก"), "ก.ก กข ก-ค กา เก แก");
    }
    /// Everything that tests/order.py has asked the real ICU. Needs its file, too: TINYDROID_ORDER=<file> TINYDROID_SYS=<image>
    #[test]
    fn as_icu_says() {
        let (Ok(f), Some(d)) = (std::env::var("TINYDROID_ORDER"), data()) else { return };
        let f = std::fs::read_to_string(f).unwrap();
        let mut all = std::collections::BTreeMap::<&str, (Order, u32, u32)>::new();
        for l in f.lines() {
            let v: Vec<&str> = l.split('\t').collect();
            let (o, asked, wrong) = all.entry(v[0]).or_insert_with(|| (Order::of(d, v[0]).unwrap(), 0, 0));
            *asked += 1;
            let we = [false, true].map(|whole| (o.cmp(v[1], v[2], whole) as i32).to_string());
            if we != [v[3], v[4]] { *wrong += 1; if *wrong < 4 { println!("{l}, but we say {we:?}"); } }
        }
        println!("{} questions, {} other answers", f.lines().count(), all.values().map(|x| x.2).sum::<u32>());
        // (newer versions have Latin letters before the others in Japanese, and some Arabic ones elsewhere)
        for (l, (_, asked, wrong)) in all { assert!(l == "ja" || wrong * 30 <= asked, "{l}: {wrong} of {asked}"); }
    }
}
