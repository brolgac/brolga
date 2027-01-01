//! Turns the distances in a program's read-only tables into addresses.
//!
//! The compiler's `packed_addresses.rs` says why an executable for Linux holds distances. They
//! lie in the part of the program that the system's loader protects before `main` starts, so the
//! protection is lifted for as long as this takes.

/// Adds to each marked word of `block` its own address. `map` starts with its length and has a
/// bit for each word of the block, from the lowest bit of its first entry on.
///
/// # Safety
/// `block` and `map` are the ones the compiler emitted. This is called once, before anything
/// reads the block and while the process has one thread.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn jrt_add_load_address(block: *mut usize, map: *const u64) {
    let protected = protected_pages();
    protect(protected, libc::PROT_READ | libc::PROT_WRITE);
    // SAFETY: the caller guarantees both, and the block is writable now.
    unsafe { add_own_addresses(block, map) };
    protect(protected, libc::PROT_READ);
}

/// # Safety
/// `map` starts with its length and marks words of `block` alone, which is writable.
unsafe fn add_own_addresses(block: *mut usize, map: *const u64) {
    // SAFETY: the caller guarantees the map and its length.
    let map = unsafe {
        let length = usize::try_from(*map).expect("the map fits in memory");
        std::slice::from_raw_parts(map.add(1), length)
    };
    for (index, &bits) in map.iter().enumerate() {
        let mut left = bits;
        while left != 0 {
            let word = index * 64 + left.trailing_zeros() as usize;
            // SAFETY: the caller guarantees that a marked word lies in the block.
            unsafe {
                let word = block.add(word);
                *word = (*word).wrapping_add(word.addr());
            }
            left &= left - 1;
        }
    }
}

/// The pages that the system's loader made read-only after it applied relocations, as their
/// start and length. The length is 0 in a program linked without that protection.
fn protected_pages() -> (usize, usize) {
    use std::ffi::{c_int, c_void};

    /// Reads the program's own headers, which come first, and ends the walk.
    unsafe extern "C" fn first(
        info: *mut libc::dl_phdr_info,
        _size: libc::size_t,
        found: *mut c_void,
    ) -> c_int {
        // SAFETY: the loader passes valid headers, and `found` is the pair below.
        unsafe {
            let info = &*info;
            let headers = std::slice::from_raw_parts(info.dlpi_phdr, info.dlpi_phnum.into());
            if let Some(header) = headers.iter().find(|h| h.p_type == libc::PT_GNU_RELRO) {
                let start = info.dlpi_addr + header.p_vaddr;
                *found.cast::<(u64, u64)>() = (start, start + header.p_memsz);
            }
        }
        1
    }

    let mut found = (0u64, 0u64);
    // SAFETY: `first` matches what the function calls, and `found` outlives the walk.
    let page = unsafe {
        libc::dl_iterate_phdr(Some(first), (&raw mut found).cast());
        libc::sysconf(libc::_SC_PAGESIZE)
    };
    let page = usize::try_from(page).expect("the system has a page size");
    // The loader leaves a last page unprotected that the part fills only in part.
    let [start, end] =
        [found.0, found.1].map(|at| usize::try_from(at).expect("an address fits") / page * page);
    (start, end - start)
}

fn protect((start, length): (usize, usize), access: std::ffi::c_int) {
    // SAFETY: the pages are the program's own data, which nothing reads at this point.
    let done =
        unsafe { libc::mprotect(std::ptr::with_exposed_provenance_mut(start), length, access) };
    assert!(
        length == 0 || done == 0,
        "the protection of the program's tables cannot be changed: {}",
        std::io::Error::last_os_error()
    );
}

#[cfg(test)]
mod tests {
    use super::add_own_addresses;

    #[test]
    fn each_marked_word_becomes_an_address_and_no_other_changes() {
        let target = 7u8;
        let mut block = [3usize; 130];
        let marked = [0, 1, 63, 64, 129];
        let mut map = [3u64, 0, 0, 0];
        for word in marked {
            let place = (&raw const block[word]).addr();
            block[word] = (&raw const target).addr().wrapping_sub(place);
            map[1 + word / 64] |= 1 << (word % 64);
        }
        // SAFETY: the map has three words, and its bits are words of the block.
        unsafe { add_own_addresses(block.as_mut_ptr(), map.as_ptr()) };
        for (word, &value) in block.iter().enumerate() {
            let expected = if marked.contains(&word) {
                (&raw const target).addr()
            } else {
                3
            };
            assert_eq!(value, expected, "word {word}");
        }
    }
}
