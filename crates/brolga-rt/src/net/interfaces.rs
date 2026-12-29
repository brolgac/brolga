//! The machine's network interfaces, as `getifaddrs` lists them.
//!
//! [`jrt_interfaces_list`] keeps one record for each link, IPv4 address and IPv6 address, in the
//! system's order: its kind, the length of its name, the name, its flags, then for a link its
//! number, its MTU and its hardware address with that one's length, for an IPv4 address its 4
//! bytes, prefix length and broadcast address, and for an IPv6 address its 16 bytes and prefix
//! length. Numbers are big-endian.
//!
//! On Linux the IPv6 addresses come in the order of `/proc/net/if_inet6`, which is another one than
//! that of `getifaddrs`. An interface can have several, and which one comes first decides the
//! address that a program or `isReachable` takes.

use std::{
    cell::Cell,
    ffi::{CStr, CString},
    ptr,
};

use super::{entries::payload, names::fill};
use crate::{gc::JrtObjectHeader, platform};

/// No interface with an address has the name.
const NO_INTERFACE: i32 = -1;
/// The interface has no address of the kind asked for.
const NO_SCOPE: i32 = -2;

const LINK: u8 = 0;
const IPV4: u8 = 1;
const IPV6: u8 = 2;

/// The flags of a record, which the library reads.
const RUNNING: u8 = 1;
const LOOPBACK: u8 = 2;
const POINT_TO_POINT: u8 = 4;
const BROADCAST: u8 = 8;
const MULTICAST: u8 = 16;

/// The bytes of a hardware address that the library gives.
const HARDWARE: usize = 6;

thread_local! {
    static LIST: Cell<Vec<u8>> = const { Cell::new(Vec::new()) };
}

/// Calls `visit` with each entry of `getifaddrs`: its name, itself and its address's family, or
/// `None` for an entry without an address.
fn each(mut visit: impl FnMut(&CStr, &libc::ifaddrs, Option<i32>)) -> Result<(), i32> {
    let mut list = ptr::null_mut();
    // SAFETY: The pointer is to a live local.
    if unsafe { libc::getifaddrs(&mut list) } != 0 {
        return Err(crate::net::sys::errno());
    }
    let mut next = list;
    // SAFETY: The list is `getifaddrs`' until it is freed, and each entry's name ends in a zero.
    unsafe {
        while let Some(entry) = next.as_ref() {
            next = entry.ifa_next;
            let family = entry
                .ifa_addr
                .as_ref()
                .map(|address| i32::from(address.sa_family));
            visit(CStr::from_ptr(entry.ifa_name), entry, family);
        }
        libc::freeifaddrs(list);
    }
    Ok(())
}

/// The scope id an address gets from the interface `name`, which is the interface's number. A
/// link-local (`kind` 1) or site-local (`kind` 2) address needs an address of that kind on the
/// interface, any other (`kind` 0) any IPv6 address.
///
/// # Safety
///
/// `name` must be a live `byte[]`.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn jrt_interface_scope(name: *mut JrtObjectHeader, kind: i32) -> i32 {
    // SAFETY: The caller's.
    let (at, length) = unsafe { payload(name) };
    // SAFETY: The payload has the array's length.
    let bytes = unsafe { std::slice::from_raw_parts(at.as_ptr(), length) };
    let Ok(name) = CString::new(bytes) else {
        return NO_INTERFACE;
    };
    let mut known = false;
    let mut matches = false;
    let listed = each(|entry_name, entry, family| {
        if entry_name != name.as_c_str() {
            return;
        }
        known |= matches!(family, Some(libc::AF_INET | libc::AF_INET6));
        if family == Some(libc::AF_INET6) {
            // SAFETY: An address of the family `AF_INET6` is a `sockaddr_in6`.
            let address = unsafe { &*entry.ifa_addr.cast::<libc::sockaddr_in6>() };
            let [first, second, ..] = address.sin6_addr.s6_addr;
            let local = if kind == 1 { 0x80 } else { 0xc0 };
            matches |= kind == 0 || first == 0xfe && second & 0xc0 == local;
        }
    });
    if listed.is_err() || !known {
        return NO_INTERFACE;
    }
    if !matches {
        return NO_SCOPE;
    }
    // SAFETY: The name ends in a zero.
    let index = unsafe { libc::if_nametoindex(name.as_ptr()) };
    i32::try_from(index).expect("a small number")
}

/// The number of bits set in a netmask, as the length of the prefix it keeps.
fn prefix(mask: &[u8]) -> u8 {
    let bits: u32 = mask.iter().map(|byte| byte.count_ones()).sum();
    u8::try_from(bits).expect("an address has at most 128 bits")
}

/// The number of the link `name`, its MTU and its hardware address, empty when it has none.
#[cfg(target_os = "linux")]
fn link(name: &CStr, entry: &libc::ifaddrs) -> (u32, i32, Vec<u8>) {
    // As `SIOCGIFHWADDR` gives it: a shorter address is padded with zeros.
    let mut hardware = vec![0; HARDWARE];
    // SAFETY: The address of a link's entry is null or a `sockaddr_ll`.
    if let Some(address) = unsafe { entry.ifa_addr.cast::<libc::sockaddr_ll>().as_ref() } {
        let length = usize::from(address.sll_halen).min(HARDWARE);
        hardware[..length].copy_from_slice(&address.sll_addr[..length]);
    }
    // SAFETY: The name ends in a zero.
    let index = unsafe { libc::if_nametoindex(name.as_ptr()) };
    (index, mtu(name), hardware)
}

/// The MTU, which `netdevice(7)` gives through a socket of any family, and -1 for an interface
/// that has gone.
#[cfg(target_os = "linux")]
fn mtu(name: &CStr) -> i32 {
    let Ok(socket) = std::os::unix::net::UnixDatagram::unbound() else {
        return -1;
    };
    // SAFETY: An all-zero `ifreq` is a valid one.
    let mut request: libc::ifreq = unsafe { std::mem::zeroed() };
    // The last byte stays zero.
    let room = request.ifr_name.len() - 1;
    for (to, from) in request.ifr_name[..room].iter_mut().zip(name.to_bytes()) {
        *to = from.cast_signed() as libc::c_char;
    }
    let fd = std::os::fd::AsRawFd::as_raw_fd(&socket);
    // SAFETY: `SIOCGIFMTU` reads the name of a live `ifreq` and writes its MTU.
    if unsafe { libc::ioctl(fd, libc::SIOCGIFMTU, &raw mut request) } != 0 {
        return -1;
    }
    // SAFETY: The call set this member.
    unsafe { request.ifr_ifru.ifru_mtu }
}

/// As on Linux. macOS gives all three in the link's own entry (`getifaddrs(3)`).
#[cfg(target_os = "macos")]
fn link(_: &CStr, entry: &libc::ifaddrs) -> (u32, i32, Vec<u8>) {
    let address = entry.ifa_addr.cast::<libc::sockaddr_dl>();
    // SAFETY: An address of the family `AF_LINK` is a `sockaddr_dl`, whose data holds the name
    // and then the hardware address, and may be longer than the declared array.
    let (index, hardware) = unsafe {
        let data = (&raw const (*address).sdl_data).cast::<u8>();
        let at = data.add(usize::from((*address).sdl_nlen));
        let length = usize::from((*address).sdl_alen).min(HARDWARE);
        (
            u32::from((*address).sdl_index),
            std::slice::from_raw_parts(at, length).to_vec(),
        )
    };
    // SAFETY: The data of an `AF_LINK` entry is null or an `if_data`.
    let data = unsafe { entry.ifa_data.cast::<libc::if_data>().as_ref() };
    let mtu = data.map_or(-1, |data| data.ifi_mtu.cast_signed());
    let hardware = if hardware.len() == HARDWARE {
        hardware
    } else {
        Vec::new()
    };
    (index, mtu, hardware)
}

#[cfg(target_os = "linux")]
const LINK_FAMILY: i32 = libc::AF_PACKET;
#[cfg(target_os = "macos")]
const LINK_FAMILY: i32 = libc::AF_LINK;

fn flags(system: u32) -> u8 {
    let has = |flag: i32| system & flag.cast_unsigned() != 0;
    let mut flags = 0;
    for (set, flag) in [
        (has(libc::IFF_UP) && has(libc::IFF_RUNNING), RUNNING),
        (has(libc::IFF_LOOPBACK), LOOPBACK),
        (has(libc::IFF_POINTOPOINT), POINT_TO_POINT),
        (has(libc::IFF_BROADCAST), BROADCAST),
        (has(libc::IFF_MULTICAST), MULTICAST),
    ] {
        if set {
            flags |= flag;
        }
    }
    flags
}

/// Appends the record of one entry, or nothing for a family the library does not list.
fn record(into: &mut Vec<u8>, name: &CStr, entry: &libc::ifaddrs, family: i32) {
    let kind = match family {
        LINK_FAMILY => LINK,
        libc::AF_INET => IPV4,
        libc::AF_INET6 => IPV6,
        _ => return,
    };
    let text = name.to_bytes();
    into.push(kind);
    into.push(u8::try_from(text.len()).expect("an interface's name is short"));
    into.extend_from_slice(text);
    into.push(flags(entry.ifa_flags));
    match kind {
        LINK => {
            let (index, mtu, hardware) = link(name, entry);
            into.extend_from_slice(&index.to_be_bytes());
            into.extend_from_slice(&mtu.to_be_bytes());
            into.push(u8::try_from(hardware.len()).expect("six bytes"));
            into.extend_from_slice(&hardware);
        }
        IPV4 => {
            // SAFETY: An address of the family `AF_INET` is a `sockaddr_in`, as are its netmask
            // and broadcast address.
            unsafe {
                let address = &*entry.ifa_addr.cast::<libc::sockaddr_in>();
                into.extend_from_slice(&address.sin_addr.s_addr.to_ne_bytes());
                let mask = entry.ifa_netmask.cast::<libc::sockaddr_in>().as_ref();
                into.push(mask.map_or(0, |mask| prefix(&mask.sin_addr.s_addr.to_ne_bytes())));
                #[cfg(target_os = "linux")]
                let other = entry.ifa_ifu;
                #[cfg(target_os = "macos")]
                let other = entry.ifa_dstaddr;
                // The same field holds the peer of a point-to-point link.
                let broadcast = other
                    .cast::<libc::sockaddr_in>()
                    .as_ref()
                    .filter(|_| flags(entry.ifa_flags) & BROADCAST != 0)
                    .map_or(0, |broadcast| broadcast.sin_addr.s_addr);
                into.extend_from_slice(&broadcast.to_ne_bytes());
            }
        }
        _ => {
            // SAFETY: An address of the family `AF_INET6` is a `sockaddr_in6`, as is its netmask.
            unsafe {
                let address = &*entry.ifa_addr.cast::<libc::sockaddr_in6>();
                into.extend_from_slice(&address.sin6_addr.s6_addr);
                let mask = entry.ifa_netmask.cast::<libc::sockaddr_in6>().as_ref();
                into.push(mask.map_or(0, |mask| prefix(&mask.sin6_addr.s6_addr)));
            }
        }
    }
}

/// The IPv6 addresses with their interfaces' names, in the kernel's own order.
#[cfg(target_os = "linux")]
fn ipv6_order() -> Vec<([u8; 16], Vec<u8>)> {
    let mut order = Vec::new();
    // SAFETY: Both strings end in a zero.
    let file = unsafe { libc::fopen(c"/proc/net/if_inet6".as_ptr(), c"re".as_ptr()) };
    if file.is_null() {
        // A kernel without IPv6 has no such file, and a sandbox can hide it.
        return order;
    }
    let mut line = [0; 128];
    // SAFETY: The file is open until `fclose`, and the buffer has the length given.
    unsafe {
        while !libc::fgets(line.as_mut_ptr(), 128, file).is_null() {
            order.extend(ipv6_line(CStr::from_ptr(line.as_ptr()).to_bytes()));
        }
        libc::fclose(file);
    }
    order
}

/// `getifaddrs` has the only order there is.
#[cfg(not(target_os = "linux"))]
fn ipv6_order() -> Vec<([u8; 16], Vec<u8>)> {
    Vec::new()
}

/// A line of `/proc/net/if_inet6`: the address in 32 digits, four numbers and the interface.
#[cfg(target_os = "linux")]
fn ipv6_line(line: &[u8]) -> Option<([u8; 16], Vec<u8>)> {
    let mut fields = line
        .split(u8::is_ascii_whitespace)
        .filter(|field| !field.is_empty());
    let digits = std::str::from_utf8(fields.next()?).ok()?;
    let address = u128::from_str_radix(digits, 16).ok()?;
    Some((address.to_be_bytes(), fields.nth(4)?.to_vec()))
}

/// Reads the interfaces and keeps their records for [`jrt_interfaces_copy`]. Returns their
/// length, or a negated error number.
#[unsafe(no_mangle)]
pub extern "C" fn jrt_interfaces_list() -> i32 {
    let mut records = Vec::new();
    let mut six = Vec::new();
    let order = ipv6_order();
    let listed = each(|name, entry, family| match family {
        Some(libc::AF_INET6) => {
            // SAFETY: An address of this family is a `sockaddr_in6`.
            let address = unsafe { (*entry.ifa_addr.cast::<libc::sockaddr_in6>()).sin6_addr };
            let place = order
                .iter()
                .position(|(at, on)| *at == address.s6_addr && on == name.to_bytes());
            let mut own = Vec::new();
            record(&mut own, name, entry, libc::AF_INET6);
            // An address that came after the order was read goes last.
            six.push((place.unwrap_or(usize::MAX), own));
        }
        Some(family) => record(&mut records, name, entry, family),
        // On Linux a link without a hardware address, such as a VPN's, has no address here.
        None if cfg!(target_os = "linux") => record(&mut records, name, entry, LINK_FAMILY),
        None => {}
    });
    match listed {
        Ok(()) => {
            six.sort_by_key(|&(place, _)| place);
            for (_, own) in &six {
                records.extend_from_slice(own);
            }
            let length = i32::try_from(records.len()).expect("a short list");
            LIST.set(records);
            length
        }
        Err(error) => -platform::translate_errno(error),
    }
}

/// Copies what [`jrt_interfaces_list`] read into an array of its length.
///
/// # Safety
///
/// `into` must be a live `byte[]`.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn jrt_interfaces_copy(into: *mut JrtObjectHeader) {
    let records = LIST.take();
    // SAFETY: The caller's, and the library asks for an array of this length.
    unsafe { fill(into, &records) };
}
