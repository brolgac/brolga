//! Class path resources the compiler embedded in the binary.
//!
//! The table is one read-only blob: a `u64` entry count, then for each entry four `u64`s (name
//! offset, name length, data offset, data length), offsets counted from the blob's start, then
//! the names and data. Entries are sorted by name. The program's `main` registers the blob
//! before any Java code runs, and only when the program has resources.

use std::sync::atomic::{AtomicPtr, Ordering};

use crate::gc::{ARRAY_PAYLOAD_OFFSET, JrtArrayHeader, JrtObjectHeader};

static TABLE: AtomicPtr<u8> = AtomicPtr::new(std::ptr::null_mut());

/// Records the resource table. Called once from `main`.
///
/// # Safety
/// `table` must point to a blob laid out as the module documentation describes, which lives as
/// long as the program.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn jrt_register_resources(table: *const u8) {
    TABLE.store(table.cast_mut(), Ordering::Relaxed);
}

/// Resets the table between JIT runs, whose blobs are freed with their module.
pub(crate) fn reset() {
    TABLE.store(std::ptr::null_mut(), Ordering::Relaxed);
}

struct Entry {
    name: &'static [u8],
    data: &'static [u8],
}

/// The number of entries in the registered table, or 0 without one.
fn count() -> usize {
    let table = TABLE.load(Ordering::Relaxed) as *const u64;
    if table.is_null() {
        return 0;
    }
    // SAFETY: A registered table starts with its `u64` entry count.
    unsafe { table.read_unaligned() as usize }
}

/// Entry `index` of the registered table, read in place.
fn entry(index: usize) -> Entry {
    assert!(index < count(), "resource index {index} out of range");
    let table = TABLE.load(Ordering::Relaxed) as *const u8;
    // SAFETY: A registered table follows the documented layout and outlives the program, and
    // `index` is below its entry count.
    unsafe {
        let words = table as *const u64;
        let at = |k: usize| words.add(1 + 4 * index + k).read_unaligned() as usize;
        Entry {
            name: std::slice::from_raw_parts(table.add(at(0)), at(1)),
            data: std::slice::from_raw_parts(table.add(at(2)), at(3)),
        }
    }
}

fn java_index(index: i32) -> usize {
    usize::try_from(index).expect("Java passes an index find returned")
}

/// The index of the resource whose name is the bytes of `name`, or -1.
///
/// # Safety
/// `name` must be a live `byte[]`.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn jrt_resource_find(name: *const JrtObjectHeader) -> i32 {
    // SAFETY: The caller guarantees a live array, so the header and payload are readable.
    let wanted = unsafe {
        let len = (*(name as *const JrtArrayHeader)).length as usize;
        std::slice::from_raw_parts((name as *const u8).add(ARRAY_PAYLOAD_OFFSET), len)
    };
    let (mut low, mut high) = (0, count());
    while low < high {
        let mid = low + (high - low) / 2;
        match entry(mid).name.cmp(wanted) {
            std::cmp::Ordering::Less => low = mid + 1,
            std::cmp::Ordering::Greater => high = mid,
            std::cmp::Ordering::Equal => {
                return i32::try_from(mid).expect("resource count fits in i32");
            }
        }
    }
    -1
}

#[unsafe(no_mangle)]
pub extern "C" fn jrt_resource_size(index: i32) -> i32 {
    i32::try_from(entry(java_index(index)).data.len())
        .expect("the compiler embeds resources under 2 GiB")
}

/// Copies resource `index` into `out`, whose length is the resource's size.
///
/// # Safety
/// `out` must be a live `byte[]` of exactly the resource's size.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn jrt_resource_copy(index: i32, out: *mut JrtObjectHeader) {
    let data = entry(java_index(index)).data;
    // SAFETY: The caller sized `out` to hold the data, and the blob cannot overlap the heap.
    unsafe {
        assert_eq!(
            (*(out as *const JrtArrayHeader)).length as usize,
            data.len()
        );
        std::ptr::copy_nonoverlapping(
            data.as_ptr(),
            (out as *mut u8).add(ARRAY_PAYLOAD_OFFSET),
            data.len(),
        );
    }
}
