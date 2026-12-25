//! `java.util.WeakHashMap` against the JVM. No fixture's output depends on when a collection runs.

use brolgac::{Limits, ProgramSettings};

use super::super::common::assert_fixture_parity_all_modes;
use super::assert_fixture_parity_with_settings;

#[test]
fn weak_hash_map_keeps_the_map_contract() {
    assert_fixture_parity_all_modes("WeakHashMapContract", &[]);
}

/// Under `gc-stress` every allocation collects, so a key an iterator should hold is cleared.
#[test]
fn weak_hash_map_entries_leave_when_their_keys_die() {
    assert_fixture_parity_all_modes("WeakHashMapCollected", &[]);
}

/// The values alone are several times the heap maximum.
#[test]
fn weak_hash_map_entries_of_dead_keys_free_their_values() {
    let settings = ProgramSettings {
        limits: Limits {
            max_heap: Some(16 << 20),
            stack_size: None,
        },
        ..Default::default()
    };
    assert_fixture_parity_with_settings("WeakHashMapBounded", settings);
}
