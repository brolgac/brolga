//! The zone table `brolga.internal.ZoneTable` reads: the tz database's zone rules in the
//! layout `scripts/zone_table.py` documents. Only that class calls these functions, so a
//! program that never looks up a zone region links no table.

use crate::gc::{ARRAY_PAYLOAD_OFFSET, JrtObjectHeader};

static TABLE: &[u8] = include_bytes!(concat!(env!("OUT_DIR"), "/tzdb.bin"));

// These functions hold no panic: the runtime is one codegen unit, so a panic location here would
// put this file's name in the merged string section every binary links.
const _: () = assert!(TABLE.len() <= i32::MAX as usize);

#[unsafe(no_mangle)]
pub extern "C" fn jrt_zone_table_size() -> i32 {
    TABLE.len() as i32
}

/// Copies the table into `out`.
///
/// # Safety
/// `out` must be a live `byte[]` of exactly the table's size, as `jrt_zone_table_size` gives it.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn jrt_zone_table_copy(out: *mut JrtObjectHeader) {
    // SAFETY: The caller sized `out` to hold the table, and the table cannot overlap the heap.
    unsafe {
        std::ptr::copy_nonoverlapping(
            TABLE.as_ptr(),
            (out as *mut u8).add(ARRAY_PAYLOAD_OFFSET),
            TABLE.len(),
        );
    }
}
