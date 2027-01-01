//! What the statistics may say about a crash (host/src/tally.rs, docs/privacy.md): what kind of thing it was, and where in the code. Both are taken here, where the runtime knows them, and never
//! cut out of a message: that may hold a name, a link or a path.
use crate::heap::Ref;
use crate::vm::*;

/// Kind and place
pub type What = (String, String);
#[derive(Default)]
pub struct Fall {
    /// What has ended the app. The first one counts: what follows comes of it.
    pub last: Option<What>,
    /// Native code or a function of ours has fallen. Java gets an InternalError with these words for it, and this is what it was
    told: Option<(String, What)>,
}
/// So many places are enough to find it: the first one, and who has called that
pub const UPPER: usize = 3;

/// The app closes itself.
pub fn closed(vm: &mut Vm, code: i32, at: String) { vm.ext.fw.fall.last.get_or_insert((format!("exit {code}"), at)); }
/// Java is about to be told of this in these words. Without a place it is that of the call.
pub fn told(vm: &mut Vm, words: &str, kind: &str, at: String) { vm.ext.fw.fall.told = Some((words.into(), (kind.into(), at))); }
/// And it was a panic of ours.
pub fn ours(vm: &mut Vm, at: String) { if let Some(t) = &mut vm.ext.fw.fall.told { t.1 = ("panic".into(), at); } }
/// Nobody has caught this exception: what it comes from says what it was.
pub fn thrown(vm: &mut Vm, mut e: Ref) {
    if e == 0 || vm.ext.fw.fall.last.is_some() { return; }
    for _ in 0..100 { let c = vm.heap.r32(e, vm.k.thr_cause); if c == 0 || c == e { break; } e = c; }
    let (k, words) = (vm.heap.class_of(e), vm.heap.r32(e, vm.k.thr_msg));
    let told = vm.ext.fw.fall.told.take().filter(|t| words != 0 && vm.cls(k).desc() == b"Ljava/lang/InternalError;" && vm.str_get(words) == t.0);
    let (kind, at) = told.map_or_else(|| (vm.cls(k).name(), String::new()), |t| t.1);
    let at = if at.is_empty() { frames(vm, e) } else { at };
    vm.ext.fw.fall.last = Some((kind, at));
}
/// The app does not answer: where its main thread is. (On another processor that changes while one looks.)
pub fn stuck(vm: &Vm) -> What {
    let at = vm.threads.get(vm.main_tid as usize).and_then(|t| t.as_ref()).filter(|t| !t.out && t.on == 0).map_or(String::new(), |t| upper(vm.frames(t).iter().map(|f| vm.frame_line(f.0, f.1))));
    ("stuck".into(), at)
}
fn upper(l: impl Iterator<Item = String>) -> String { l.take(UPPER).map(|l| l.trim_end_matches(" (native)").to_string()).collect::<Vec<_>>().join(" ") }
/// Class.method:line of the upper frames. What the runtime has noted is there until somebody asks for the elements, and from then on there are only those. An app may write some of its own,
/// with any words in them: so one counts only if there is such a method.
fn frames(vm: &Vm, e: Ref) -> String {
    let (noted, all) = (vm.heap.r32(e, vm.k.thr_bt), vm.heap.r32(e, vm.k.thr_st));
    if noted != 0 { return upper(vm.backtrace_lines(noted).into_iter()); }
    upper((0..if all == 0 { 0 } else { vm.heap.len(all) }).filter_map(|i| {
        let x = vm.heap.r32(all, 8 + i * 4);
        if x == 0 { return None; }
        let text = |f| match vm.get_field(x, f) as Ref { 0 => String::new(), s => vm.str_get(s) };
        let (class, method, line) = (text("declaringClass"), text("methodName"), vm.get_field(x, "lineNumber") as i32);
        let desc = format!("L{};", class.replace('.', "/"));
        let there = (1..vm.classes.len()).filter(|c| vm.cls(*c).desc() == desc.as_bytes()).any(|c| vm.in_order(c).iter().any(|m| vm.mname(*m) == method.as_bytes()));
        there.then(|| if line > 0 { format!("{class}.{method}:{line}") } else { format!("{class}.{method}") })
    }))
}
