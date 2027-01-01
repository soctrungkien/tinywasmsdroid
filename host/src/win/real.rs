//! What Windows says about the computer (crate::real).
use super::api::*;

#[link(name = "kernel32")]
extern "system" {
    fn FreeLibrary(m: H) -> i32;
    fn GetSystemFirmwareTable(kind: u32, id: u32, b: *mut u8, n: u32) -> u32;
}

/// Is this program kept apart from the rest of the computer?
pub fn apart() -> Option<String> {
    // Wine shows a program a Windows of its own, and nothing of what else runs on the computer. Only our tests start a device there (tests/one.sh)
    if super::wine() && !crate::real::tests() { return Some("Wine".into()); }
    // Windows has this number in a container, and nowhere else
    super::check::registry("SYSTEM\\CurrentControlSet\\Control", "ContainerType").filter(|t| t != "0").map(|t| format!("container, {t}"))
}
/// Does one of these stand on the case of the computer? (Somewhere in the table that its maker has written, RSMB. Wine leaves it out there, but it shows the files of Linux)
pub fn case(names: &[&str]) -> bool {
    if super::wine() { return std::fs::read_to_string(r"\\?\unix\sys\class\dmi\id\chassis_asset_tag").is_ok_and(|t| names.contains(&t.trim())); }
    let mut b = vec![0u8; 1 << 16];
    let n = (unsafe { GetSystemFirmwareTable(0x5253_4d42, 0, b.as_mut_ptr(), b.len() as u32) } as usize).min(b.len());
    names.iter().any(|x| b[..n].windows(x.len()).any(|w| w == x.as_bytes()))
}
/// What does the processor say?
pub fn guest() -> Option<String> {
    if !super::kind().3 { return crate::real::played(|l| { let r = std::arch::x86_64::__cpuid(l); [r.eax, r.ebx, r.ecx, r.edx] }, true); }
    // on ARM the processor that this program sees is one that Windows plays, on every computer. But Windows itself says what it runs on (SystemHypervisorDetailInformation), with the same numbers
    let (f, mut h) = (far("ntdll.dll", c"NtQuerySystemInformation"), [0u32; 28]);
    if f == 0 { return None; }
    let f: unsafe extern "system" fn(u32, *mut u32, u32, *mut u32) -> i32 = unsafe { std::mem::transmute(f) };
    (unsafe { f(0x9f, h.as_mut_ptr(), 112, std::ptr::null_mut()) } == 0 && h[4] != 0 && !crate::real::first(h[4], h[13])).then(|| "virtual machine".into())
}
/// The parts that are on the bus now. (The registry also has all that ever were there, maybe in another computer)
pub fn parts() -> Vec<[u16; 4]> {
    let mut v = vec![];
    unsafe {
        let m = LoadLibraryExW(wide("cfgmgr32.dll").as_ptr(), 0, 0x800);
        if m == 0 { return v; }
        let f = |n: &std::ffi::CStr| GetProcAddress(m, n.as_ptr() as *const u8);
        let (size, list) = (f(c"CM_Get_Device_ID_List_SizeW"), f(c"CM_Get_Device_ID_ListW"));
        if size != 0 && list != 0 {
            let size: unsafe extern "system" fn(*mut u32, *const u16, u32) -> u32 = std::mem::transmute(size);
            let list: unsafe extern "system" fn(*const u16, *mut u16, u32, u32) -> u32 = std::mem::transmute(list);
            let (mut n, bus) = (0, wide("PCI"));
            if size(&mut n, bus.as_ptr(), 0x101) == 0 {
                let mut b = vec![0u16; n as usize];
                if list(bus.as_ptr(), b.as_mut_ptr(), n, 0x101) == 0 { v = b.split(|c| *c == 0).filter_map(|s| crate::real::part(&String::from_utf16_lossy(s))).collect(); }
            }
        }
        FreeLibrary(m);
    }
    v
}
