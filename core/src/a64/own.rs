//! What libc has once for a process, and each realm (realm.rs) needs for itself: the variables, and the keys under which a thread keeps something (pthread_key_create). There are 128
//! of these. A browser alone needs most of them, and again for each of its pages. So in a realm the linker looks into a library of ours before it looks into libc: that has a table of
//! keys and a list of variables, and each realm has a copy of it. What a thread keeps there lies beside what the libraries of the system keep for it.
use super::cpu::*;
use super::elfw::{self, Sym};
use super::hle::{g_alloc, g_alloc_zeroed, g_free, hlt, id, Table};
use super::proc::*;
use crate::vm::*;

pub const FILE: &str = "/system/lib64/librealm.so";
/// Twice what a phone has. The code counts on this number.
const N: u64 = 256;
/// Where a thread has the address of its table, seen from its own thread register: on a phone ART's thread is there
const PLACE: u64 = 56;
/// The table of a thread begins with this: how often it is still gone through at the end, how far it has got, and whether somebody had something to do this time.
/// Then as in that of the realm two words for each key. There: a number that is odd as long as the key is taken and that no other one ever has, and who looks after its value
/// when a thread ends; here: this number when the value was set, and the value.
const HEAD: u64 = 16;
const CODE: [u32; 66] = [
    // pthread_getspecific: tbz w0, #31, 1f; mrs x2, tpidr_el0; ldr x2, [x2, #PLACE]; cbz x2, 1f; ubfiz x1, x0, #4, #8; adr x3, map; add x2, x2, x1;
    // ldr x4, [x3, x1]; ldp x5, x0, [x2, #HEAD]; cmp x4, x5; b.ne 1f; ret; 1: mov x0, #0; ret
    0x36f8_0180, 0xd53b_d042, 0xf940_1c42, 0xb400_0122, 0xd37c_1c01, 0x1000_0003, 0x8b01_0042, 0xf861_6864, 0xa941_0045, 0xeb05_009f, 0x5400_0041, 0xd65f_03c0, 0xd280_0000, 0xd65f_03c0,
    // pthread_setspecific: tbz w0, #31, 2f; ubfiz x2, x0, #4, #8; adr x3, map; ldr x4, [x3, x2]; tbz w4, #0, 2f; mrs x5, tpidr_el0; ldr x5, [x5, #PLACE]; cbz x5, 3f;
    // add x5, x5, x2; stp x4, x1, [x5, #HEAD]; mov w0, #0; ret; 2: mov w0, #EINVAL; ret
    0x36f8_0180, 0xd37c_1c02, 0x1000_0003, 0xf862_6864, 0x3600_0104, 0xd53b_d045, 0xf940_1ca5, 0xb400_00e5, 0x8b02_00a5, 0xa901_04a4, 0x5280_0000, 0xd65f_03c0, 0x5280_02c0, 0xd65f_03c0,
    // 3: stp x29, x30, [sp, #-32]!; mov x29, sp; stp x0, x1, [sp, #16]; bl 6f; blr x2; ldp x0, x1, [sp, #16]; ldp x29, x30, [sp], #32; b pthread_setspecific
    0xa9be_7bfd, 0x9100_03fd, 0xa901_07e0, 0x9400_0017, 0xd63f_0040, 0xa941_07e0, 0xa8c2_7bfd, 0x17ff_ffeb,
    // pthread_key_create, pthread_key_delete: adr x2, map; <key> or <no key>
    0x1000_0002, 0, 0xd65f_03c0, 0x1000_0002, 0, 0xd65f_03c0,
    // clean: stp x29, x30, [sp, #-32]!; mov x29, sp; str x19, [sp, #16]; mov x19, x0; 4: mov x0, x19; bl 7f; cbz x1, 5f; blr x1; b 4b;
    // 5: ldr x19, [sp, #16]; ldp x29, x30, [sp], #32; ret
    0xa9be_7bfd, 0x9100_03fd, 0xf900_0bf3, 0xaa00_03f3, 0xaa13_03e0, 0x9400_0008, 0xb400_0061, 0xd63f_0020, 0x17ff_fffc, 0xf940_0bf3, 0xa8c2_7bfd, 0xd65f_03c0,
    // (one of ours goes back to whoever has called it) 6: <first value>; 7: <next value>
    0, 0,
    // getenv, setenv, putenv, unsetenv, clearenv
    0, 0xd65f_03c0, 0, 0xd65f_03c0, 0, 0xd65f_03c0, 0, 0xd65f_03c0, 0, 0xd65f_03c0,
];
const VARS: [&str; 5] = ["getenv", "setenv", "putenv", "unsetenv", "clearenv"];

pub fn library() -> Vec<u8> {
    let mut code = CODE;
    for (i, n) in [(37, "<key>"), (40, "<no key>"), (54, "<first value>"), (55, "<next value>")] { code[i] = hlt(id(n).unwrap()); }
    let mut syms = vec![("pthread_getspecific", 0, 14), ("pthread_setspecific", 14, 22), ("pthread_key_create", 36, 3), ("pthread_key_delete", 39, 3), ("clean", 42, 12)];
    for (i, n) in VARS.iter().enumerate() { let at = 56 + i * 2; code[at] = hlt(id(&format!("<{n}>")).unwrap()); syms.push((n, at as u32, 2)); }
    let mut syms: Vec<Sym> = syms.into_iter().map(|(n, at, len)| Sym { name: n.into(), off: at * 4, size: len * 4, func: true }).collect();
    syms.push(Sym { name: "map".into(), off: 0, size: N as u32 * 16, func: false });
    syms.push(Sym { name: "environ".into(), off: N as u32 * 16, size: 8, func: false });
    elfw::ahead(Some("librealm.so"), &["libc.so"], &syms, &code.iter().flat_map(|x| x.to_le_bytes()).collect::<Vec<_>>(), &vec![0; N as usize * 16 + 8], None, Some(&[5, 16, 36, 39]))
}
/// A new realm has this library at `base`.
pub fn begin(vm: &mut Vm, realm: u16, base: u64) -> Result<(), Trap> {
    let at = |n| super::jni::lookup(base, n);
    let (Some(map), Some(clean), Some(vars)) = (at("map"), at("clean"), at("environ")) else { return Err(Trap::New("Ljava/lang/UnsatisfiedLinkError;", "no keys".into())) };
    for i in 0..N { w64(map + i * 16, (realm as u64) << 32); }
    vm.realms.all[realm as usize].keys = map;
    // (the variables begin as those of the app)
    let l = environ(vm);
    vm.realms.all[realm as usize].vars = vars;
    for (k, v) in l.iter().filter_map(|s| s.split_once('=')) { set_environ(vm, k, Some(v)); }
    if vm.realms.key != 0 { return Ok(()); }
    // libc has the table of each thread under one of its own keys, so that it calls `clean` when the thread ends
    let (p, new) = (g_alloc(4, 16), sym(vm, "pthread_key_create")?);
    let no = ask(vm, new, &[p, clean])?;
    if no == 0 { vm.realms.key = r32(p); }
    g_free(p);
    if no == 0 { Ok(()) } else { Err(Trap::New("Ljava/lang/UnsatisfiedLinkError;", "no key is free".into())) }
}
pub fn functions(r: &mut dyn Table) {
    // (where to put it, who looks after the values)
    r.f("<key>", |_, c| {
        let (to, map) = (c.cpu.x[0], c.cpu.x[2]);
        let Some(i) = (0..N).find(|i| r64(map + i * 16) & 1 == 0) else { return Ok(11) };
        let p = map + i * 16;
        w64(p + 8, c.cpu.x[1]);
        w64(p, r64(p) + 1);
        w32(to, 1 << 31 | i as u32);
        Ok(0)
    });
    r.f("<no key>", |_, c| {
        let (k, p) = (c.cpu.x[0] as u32, c.cpu.x[2] + (c.cpu.x[0] & N - 1) * 16);
        if k >> 31 == 0 || r64(p) & 1 == 0 { return Ok(22); }
        w64(p, r64(p) + 1);
        Ok(0)
    });
    // a thread gets its table: x0 and x1 are what libc is to know about it, x2 the function for that
    r.f("<first value>", |vm, c| {
        let t = g_alloc_zeroed(HEAD + N * 16);
        w32(t, 4);
        w64(c.cpu.tpidr + PLACE, t);
        (c.cpu.x[1], c.cpu.x[2]) = (t, sym(vm, "pthread_setspecific")?);
        Ok(vm.realms.key as u64)
    });
    // a thread ends: the next one of its values that somebody looks after, and who does; x1 is 0 behind the last one
    r.f("<next value>", |vm, c| {
        let t = c.cpu.x[0];
        loop {
            for i in r32(t + 4) as u64..N {
                let (p, seq) = (t + HEAD + i * 16, r64(t + HEAD + i * 16));
                let map = vm.realms.all.get((seq >> 32) as usize).map_or(0, |r| r.keys);
                if seq & 1 == 0 || map == 0 || r64(map + i * 16) != seq { continue; }
                let (v, f) = (r64(p + 8), r64(map + i * 16 + 8));
                if v == 0 || f == 0 { continue; }
                w64(p + 8, 0);
                w32(t + 4, i as u32 + 1);
                w32(t + 8, 1);
                c.cpu.x[1] = f;
                return Ok(v);
            }
            // (whoever does so may set others)
            w32(t, r32(t) - 1);
            if r32(t) == 0 || r32(t + 8) == 0 { break; }
            w32(t + 4, 0);
            w32(t + 8, 0);
        }
        w64(c.cpu.tpidr + PLACE, 0);
        g_free(t);
        c.cpu.x[1] = 0;
        Ok(0)
    });
    fn is(s: &str, k: &str) -> bool { s.strip_prefix(k).is_some_and(|r| r.starts_with('=')) }
    fn sound(k: &str) -> bool { !k.is_empty() && !k.contains('=') }
    const NO: NRes = Ok(u64::MAX);
    r.f("<getenv>", |vm, c| {
        let (k, mut e) = (unsafe { cstr(c.cpu.x[0]) }, variables(vm).map_or(0, r64));
        while e != 0 && r64(e) != 0 { if is(&unsafe { cstr(r64(e)) }, &k) { return Ok(r64(e) + k.len() as u64 + 1); } e += 8; }
        Ok(0)
    });
    r.f("<setenv>", |vm, c| {
        let (k, v) = unsafe { (cstr(c.cpu.x[0]), cstr(c.cpu.x[1])) };
        if !sound(&k) { return NO; }
        if c.cpu.x[2] as i32 != 0 || !environ(vm).iter().any(|s| is(s, &k)) { set_environ(vm, &k, Some(&v)); }
        Ok(0)
    });
    r.f("<putenv>", |vm, c| match unsafe { cstr(c.cpu.x[0]) }.split_once('=') { Some((k, v)) if !k.is_empty() => { set_environ(vm, k, Some(v)); Ok(0) } _ => NO });
    r.f("<unsetenv>", |vm, c| { let k = unsafe { cstr(c.cpu.x[0]) }; if !sound(&k) { return NO; } set_environ(vm, &k, None); Ok(0) });
    r.f("<clearenv>", |vm, _| { if let Some(at) = variables(vm) { w64(at, 0); } Ok(0) });
}
