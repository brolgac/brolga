//! Debug-only enforcement of `RuntimeFnSpec::throws`.
//!
//! Every `MayThrow::Yes` runtime entry pushes its symbol name onto a thread-local stack via
//! `enter_runtime_entry!(fn_ident)`, and every call back into Java code swaps that stack aside
//! via [`pause_runtime_entry`]. When `throw_builtin_with_msg` raises a non-VM-limit exception,
//! [`debug_assert_declared_throw`] checks that at least one `MayThrow::Yes` entry is active (which
//! also catches any `MayThrow::No` entry that throws directly from Java) and that every active
//! entry since the last pause declares that exception class in `runtime_fn_specs()`.
//!
//! In release builds (`not(debug_assertions)`), `enter_runtime_entry!` expands to `()`,
//! `PauseGuard` is a zero-sized type with no `Drop`, and the helpers are empty `#[inline(always)]`
//! functions, leaving release codegen untouched.

/// Enters a `MayThrow::Yes` runtime entry identified by its own function identifier.
///
/// Taking `$f:ident` (rather than a string literal) forces `$f` to resolve to a real function at
/// compile time and derives its name with `stringify!($f)`. A unit test in `lib.rs` checks that
/// every `MayThrow::Yes` function opens with `enter_runtime_entry!(<own_name>)`.
macro_rules! enter_runtime_entry {
    ($f:ident) => {{
        #[cfg(debug_assertions)]
        let _guard = {
            let _ = $f as *const u8;
            $crate::throw_guard::enter(stringify!($f))
        };
        #[cfg(debug_assertions)]
        {
            _guard
        }
    }};
}
pub(crate) use enter_runtime_entry;

#[cfg(debug_assertions)]
mod inner {
    use std::{cell::Cell, slice};

    use crate::{gc::ClassMeta, runtime_fn_specs};

    const MAX_ACTIVE_DEPTH: usize = 16;

    /// Fixed-capacity stack of active runtime entries since the most recent Java callback pause.
    /// Kept `Copy` with no Rust heap allocation and no thread-local destructor so it stays safe
    /// under `rust_heap::refusing`, Miri, and test thread exit without touching process-wide state.
    #[derive(Clone, Copy)]
    struct ActiveEntries {
        names: [&'static str; MAX_ACTIVE_DEPTH],
        len: usize,
    }

    impl ActiveEntries {
        const EMPTY: Self = Self {
            names: [""; MAX_ACTIVE_DEPTH],
            len: 0,
        };
    }

    thread_local! {
        static ACTIVE: Cell<ActiveEntries> = const { Cell::new(ActiveEntries::EMPTY) };
    }

    pub(crate) struct RuntimeEntryGuard {
        pushed: bool,
    }

    impl Drop for RuntimeEntryGuard {
        fn drop(&mut self) {
            if self.pushed {
                ACTIVE.with(|cell| {
                    let mut st = cell.get();
                    debug_assert!(st.len > 0, "runtime entry stack underflow");
                    st.len -= 1;
                    cell.set(st);
                });
            }
        }
    }

    pub(crate) struct PauseGuard {
        saved: ActiveEntries,
    }

    impl Drop for PauseGuard {
        fn drop(&mut self) {
            ACTIVE.with(|cell| cell.set(self.saved));
        }
    }

    #[inline]
    pub(crate) fn enter(name: &'static str) -> RuntimeEntryGuard {
        let pushed = ACTIVE.with(|cell| {
            let mut st = cell.get();
            // Deduplicate direct recursion, so recursion through one entry cannot overflow the
            // fixed segment.
            if st.len > 0 && st.names[st.len - 1] == name {
                return false;
            }
            assert!(
                st.len < MAX_ACTIVE_DEPTH,
                "runtime entry stack exceeded {MAX_ACTIVE_DEPTH} while entering `{name}`"
            );
            st.names[st.len] = name;
            st.len += 1;
            cell.set(st);
            true
        });
        RuntimeEntryGuard { pushed }
    }

    #[inline]
    pub(crate) fn pause_runtime_entry() -> PauseGuard {
        let saved = ACTIVE.with(|cell| cell.replace(ActiveEntries::EMPTY));
        PauseGuard { saved }
    }

    /// One task's active runtime entries, kept while the task is suspended.
    #[derive(Clone, Copy)]
    pub(crate) struct TaskEntries(ActiveEntries);

    impl TaskEntries {
        pub(crate) const NONE: Self = Self(ActiveEntries::EMPTY);
    }

    /// Installs the incoming task's active entries and returns the outgoing task's.
    pub(crate) fn swap_task_entries(next: TaskEntries) -> TaskEntries {
        TaskEntries(ACTIVE.with(|cell| cell.replace(next.0)))
    }

    pub(crate) fn debug_assert_declared_throw(meta: *const ClassMeta, fallback_name: &str) {
        let exc_bytes = if meta.is_null() {
            fallback_name.as_bytes()
        } else {
            // SAFETY: Non-null builtin exception `meta` is a static `ClassMeta` record.
            unsafe { slice::from_raw_parts((*meta).name_ptr, (*meta).name_len) }
        };
        // Implicit VM resource limits are excluded by `RuntimeErrorPolicy`.
        if exc_bytes == b"java/lang/OutOfMemoryError"
            || exc_bytes == b"java/lang/StackOverflowError"
            || exc_bytes == b"java.lang.OutOfMemoryError"
            || exc_bytes == b"java.lang.StackOverflowError"
        {
            return;
        }
        let st = ACTIVE.with(Cell::get);
        assert!(
            st.len > 0,
            "brolgac: threw `{}` with no active MayThrow::Yes runtime entry \
             (a MayThrow::No or unguarded entry threw)",
            String::from_utf8_lossy(exc_bytes)
        );
        let specs = runtime_fn_specs();
        for &entry in &st.names[..st.len] {
            let spec = specs.iter().find(|s| s.name == entry).unwrap_or_else(|| {
                panic!("brolgac: active runtime entry `{entry}` missing from runtime_fn_specs")
            });
            let declared = if exc_bytes == b"java/lang/NullPointerException"
                || exc_bytes == b"java.lang.NullPointerException"
            {
                spec.throws.arg_npe
                    || spec.throws.receiver_npe
                    || spec
                        .throws
                        .exceptions
                        .iter()
                        .any(|e| e.as_bytes() == exc_bytes)
            } else {
                spec.throws.exceptions.iter().any(|e| {
                    e.as_bytes() == exc_bytes || dotted_matches_internal(exc_bytes, e.as_bytes())
                })
            };
            assert!(
                declared,
                "brolgac: runtime entry `{entry}` threw undeclared exception `{}`",
                String::from_utf8_lossy(exc_bytes)
            );
        }
    }

    fn dotted_matches_internal(dotted: &[u8], internal: &[u8]) -> bool {
        dotted.len() == internal.len()
            && dotted
                .iter()
                .zip(internal)
                .all(|(&a, &b)| a == b || (a == b'.' && b == b'/'))
    }
}

#[cfg(not(debug_assertions))]
mod inner {
    use crate::gc::ClassMeta;

    pub(crate) struct PauseGuard;

    #[inline(always)]
    pub(crate) fn pause_runtime_entry() -> PauseGuard {
        PauseGuard
    }

    #[derive(Clone, Copy)]
    pub(crate) struct TaskEntries;

    impl TaskEntries {
        pub(crate) const NONE: Self = Self;
    }

    #[inline(always)]
    pub(crate) fn swap_task_entries(_next: TaskEntries) -> TaskEntries {
        TaskEntries
    }

    #[inline(always)]
    pub(crate) fn debug_assert_declared_throw(_meta: *const ClassMeta, _fallback_name: &str) {}
}

#[cfg(debug_assertions)]
pub(crate) use inner::enter;
pub(crate) use inner::{
    TaskEntries, debug_assert_declared_throw, pause_runtime_entry, swap_task_entries,
};
