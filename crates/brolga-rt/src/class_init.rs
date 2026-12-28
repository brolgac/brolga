//! Class initialization at first use (JLS 12.4.2), for the one thread that runs Java code.
//!
//! The compiler emits a [`ClassInitRecord`] for each class initialized at first use. A guard in
//! compiled code reads the record's state and calls [`jrt_init_class`] unless it is
//! [`CLASS_INIT_DONE`]. The program's `main` registers every record's `error` slot as a GC root,
//! and the Java helpers that build the errors, before any Java code runs.
//!
//! In a program with tasks, the scheduler names the task that owns a class in progress
//! (`Scheduler::init_begin`). Another task that finds it in progress waits until the owner
//! ends it, then tests the state again. Every way an initialization ends calls [`ended`] once,
//! after the record holds its final state and error, so no waiter is left behind.

use std::{
    ptr, slice,
    sync::atomic::{AtomicPtr, Ordering},
};

use crate::{
    gc::{ClassMeta, JrtObjectHeader, get_pending_exception, set_pending_exception, with_gc_roots},
    sched::InitStart,
};

pub const CLASS_INIT_UNINITIALIZED: u8 = 0;
pub const CLASS_INIT_DONE: u8 = 1;
pub const CLASS_INIT_IN_PROGRESS: u8 = 2;
pub const CLASS_INIT_ERRONEOUS: u8 = 3;

/// A `ClassInitRecord::flags` bit: the class's `<clinit>` runs before its predecessors are
/// initialized. It is set for a class whose `<clinit>` runs no code a program can observe, so
/// that a use of the class from a predecessor's initializer finds it complete.
pub const CLASS_INIT_CLINIT_FIRST: u8 = 1;

/// The initialization state of one class, emitted by the compiler as writable data.
#[repr(C)]
pub struct ClassInitRecord {
    /// The `ExceptionInInitializerError` that later uses report as the cause of their
    /// `NoClassDefFoundError`, once initialization has failed. A registered GC root, so it is
    /// the first field: the record's address is the root's address.
    pub error: *mut JrtObjectHeader,
    /// One of the `CLASS_INIT_*` states.
    pub state: u8,
    /// A combination of the `CLASS_INIT_*` flag bits.
    pub flags: u8,
    /// The class, for its name.
    pub meta: *const ClassMeta,
    /// The class's `<clinit>`, or null when it has none.
    pub clinit: Option<unsafe extern "C" fn()>,
    /// The records of the classes initialized first, in JLS 12.4.2 order.
    pub predecessors: *const *mut ClassInitRecord,
    pub predecessor_count: usize,
}

type Unary = unsafe extern "C" fn(*mut JrtObjectHeader) -> *mut JrtObjectHeader;
type Binary =
    unsafe extern "C" fn(*mut JrtObjectHeader, *mut JrtObjectHeader) -> *mut JrtObjectHeader;

/// Java helpers that build the errors a failed initialization throws, in
/// `brolga.internal.ClassInitErrors`. Each may leave an exception pending.
struct ClassInitHelpers {
    /// `thrown(Throwable)`: the failure itself when it is an `Error`, otherwise a new
    /// `ExceptionInInitializerError` with it as the cause.
    thrown: Unary,
    /// `recorded(Throwable)`: the `ExceptionInInitializerError` that describes the failure.
    recorded: Unary,
    /// `noClassDef(String, ExceptionInInitializerError)`: the error a later use throws.
    no_class_def: Binary,
}

static THROWN: AtomicPtr<()> = AtomicPtr::new(ptr::null_mut());
static RECORDED: AtomicPtr<()> = AtomicPtr::new(ptr::null_mut());
static NO_CLASS_DEF: AtomicPtr<()> = AtomicPtr::new(ptr::null_mut());

/// Records the helpers. Called once from `main`, when the program has records.
///
/// # Safety
/// The arguments must be the compiled helpers `ClassInitHelpers` describes, in its order, and
/// live as long as the program.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn jrt_set_class_init_helpers(
    thrown: *const (),
    recorded: *const (),
    no_class_def: *const (),
) {
    THROWN.store(thrown.cast_mut(), Ordering::Relaxed);
    RECORDED.store(recorded.cast_mut(), Ordering::Relaxed);
    NO_CLASS_DEF.store(no_class_def.cast_mut(), Ordering::Relaxed);
}

/// Forgets the helpers between JIT runs, whose code is freed with their module.
pub(crate) fn reset() {
    for helper in [&THROWN, &RECORDED, &NO_CLASS_DEF] {
        helper.store(ptr::null_mut(), Ordering::Relaxed);
    }
}

fn helpers() -> ClassInitHelpers {
    let [thrown, recorded, no_class_def] =
        [&THROWN, &RECORDED, &NO_CLASS_DEF].map(|h| h.load(Ordering::Relaxed));
    assert!(
        !thrown.is_null() && !recorded.is_null() && !no_class_def.is_null(),
        "a class initializer ran before main registered the helpers"
    );
    // SAFETY: `jrt_set_class_init_helpers` stored compiled helpers with these signatures.
    unsafe {
        ClassInitHelpers {
            thrown: std::mem::transmute::<*mut (), Unary>(thrown),
            recorded: std::mem::transmute::<*mut (), Unary>(recorded),
            no_class_def: std::mem::transmute::<*mut (), Binary>(no_class_def),
        }
    }
}

/// Initializes the class of `record` unless its initialization has started (JLS 12.4.2):
/// - done or in progress on this thread: returns at once, so a cycle reads default values;
/// - in progress on another task: waits for it to end, then tests the state again;
/// - erroneous: throws a new `NoClassDefFoundError` naming the class;
/// - otherwise: marks it in progress, initializes its predecessors and runs its `<clinit>`, in
///   that order unless the record says `CLASS_INIT_CLINIT_FIRST`. If either throws, the class
///   becomes erroneous and the failure is thrown, wrapped in an `ExceptionInInitializerError`
///   unless it is an `Error`.
///
/// The predecessors are walked with a list on the heap, not by recursion, so the runtime's stack
/// use does not grow with the depth of a class hierarchy. Only a `<clinit>` adds frames, and it
/// checks the stack first.
///
/// # Safety
/// `record` must be a compiler-emitted record whose predecessors are records too.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn jrt_init_class(record: *mut ClassInitRecord) {
    let _entry = crate::throw_guard::enter_runtime_entry!(jrt_init_class);
    // SAFETY: Caller guarantees `record` and its predecessors are valid records.
    unsafe {
        if !begin(record) {
            return;
        }
        let mut walk = vec![Step { record, next: 0 }];
        // Whether the class whose step just ended threw, which makes each class below it in the
        // walk fail in turn.
        let mut threw = false;
        while let Some(step) = walk.last_mut() {
            let record = step.record;
            if threw {
                walk.pop();
                fail(record);
                continue;
            }
            match predecessors(record).get(step.next) {
                Some(&predecessor) => {
                    step.next += 1;
                    if begin(predecessor) {
                        walk.push(Step {
                            record: predecessor,
                            next: 0,
                        });
                    } else {
                        threw = !get_pending_exception().is_null();
                    }
                }
                None => {
                    walk.pop();
                    threw = !finish(record);
                }
            }
        }
    }
}

/// A class whose initialization the walk has begun, and the index of the next predecessor to
/// initialize.
struct Step {
    record: *mut ClassInitRecord,
    next: usize,
}

/// Begins initializing the class of `record`, and returns whether its predecessors come next.
/// Returns false, with nothing pending, when its initialization has started or finished, and
/// with the failure pending when it is erroneous or a `<clinit>` that runs first throws.
///
/// # Safety
/// `record` must be a valid record.
unsafe fn begin(record: *mut ClassInitRecord) -> bool {
    let tasks = crate::tasks::cooperative();
    let key = record as usize;
    // SAFETY: Caller guarantees `record` is valid.
    unsafe {
        loop {
            match (*record).state {
                CLASS_INIT_DONE => return false,
                CLASS_INIT_IN_PROGRESS => match tasks.map(|paths| (paths.init_begin)(key)) {
                    None | Some(InitStart::Recursive) => return false,
                    Some(InitStart::Blocked) => {}
                    Some(InitStart::Owner) => panic!("a class in progress has an owner"),
                },
                CLASS_INIT_ERRONEOUS => {
                    throw_no_class_def(record);
                    return false;
                }
                CLASS_INIT_UNINITIALIZED => break,
                state => panic!("class init record in state {state}"),
            }
        }
        // The owner is installed before the predecessors run. A use of the class from them
        // then returns on this task and waits on any other.
        if let Some(paths) = tasks {
            assert_eq!((paths.init_begin)(key), InitStart::Owner);
        }
        (*record).state = CLASS_INIT_IN_PROGRESS;
        (*record).flags & CLASS_INIT_CLINIT_FIRST == 0 || run_clinit(record)
    }
}

/// Finishes initializing the class of `record` once its predecessors are initialized. Returns
/// false, with the failure pending, when its `<clinit>` throws.
///
/// # Safety
/// `record` must be a valid record in progress.
unsafe fn finish(record: *mut ClassInitRecord) -> bool {
    // SAFETY: Caller guarantees `record` is valid.
    unsafe {
        if (*record).flags & CLASS_INIT_CLINIT_FIRST == 0 && !run_clinit(record) {
            return false;
        }
        (*record).state = CLASS_INIT_DONE;
    }
    ended(record);
    true
}

/// The class of `record` holds its final state, initialized or erroneous, and its error: wakes
/// every task waiting for it.
fn ended(record: *mut ClassInitRecord) {
    if let Some(paths) = crate::tasks::cooperative() {
        (paths.init_end)(record as usize);
    }
}

/// The records of the classes initialized before `record`'s.
///
/// # Safety
/// `record` must be a valid record.
unsafe fn predecessors<'a>(record: *mut ClassInitRecord) -> &'a [*mut ClassInitRecord] {
    // SAFETY: Caller guarantees `record` is valid. A record with no predecessors has a null
    // array.
    unsafe {
        match (*record).predecessor_count {
            0 => &[],
            count => slice::from_raw_parts((*record).predecessors, count),
        }
    }
}

/// Runs the `<clinit>` of `record`'s class, if it has one. Returns false after making the class
/// erroneous when the initializer throws or the stack is exhausted.
///
/// # Safety
/// `record` must be a valid record in progress.
unsafe fn run_clinit(record: *mut ClassInitRecord) -> bool {
    // SAFETY: Caller guarantees `record` is valid; `clinit` is a compiled `<clinit>`.
    unsafe {
        let Some(clinit) = (*record).clinit else {
            return true;
        };
        if crate::limits::check_stack() {
            fail(record);
            return false;
        }
        let _pause = crate::throw_guard::pause_runtime_entry();
        clinit();
        drop(_pause);
        if !get_pending_exception().is_null() {
            fail(record);
            return false;
        }
        true
    }
}

/// Marks the class of `record` erroneous with the pending exception, and throws what a failed
/// initialization throws.
///
/// # Safety
/// `record` must be a valid record, and an exception must be pending.
#[inline(never)]
unsafe fn fail(record: *mut ClassInitRecord) {
    let failure = get_pending_exception();
    set_pending_exception(ptr::null_mut());
    let helpers = helpers();
    // The helpers build the recorded and thrown errors from the reserve, so a failure caused
    // by the heap maximum or the stack limit does not fail again here.
    let record_failure = || {
        crate::gc::in_reserve(|| {
            with_gc_roots([failure], |_| {
                // SAFETY: The helpers are compiled Java methods with these signatures, `failure` is
                // rooted across both calls, and the record's `error` slot is a registered root.
                unsafe {
                    (*record).state = CLASS_INIT_ERRONEOUS;
                    let _pause = crate::throw_guard::pause_runtime_entry();
                    (*record).error = (helpers.recorded)(failure);
                    if !get_pending_exception().is_null() {
                        return;
                    }
                    let thrown = (helpers.thrown)(failure);
                    if get_pending_exception().is_null() {
                        set_pending_exception(thrown);
                    }
                }
            })
        })
    };
    // The helpers call no program code. Recording an implicit VM error is part of raising it;
    // a later use still allocates a counted NoClassDefFoundError.
    // SAFETY: `failure` is the live exception just taken from the pending slot.
    if unsafe { crate::is_implicit_vm_error(failure) } {
        crate::gc::uncounted_allocations(record_failure);
    } else {
        record_failure();
    }

    ended(record);
}

/// Throws the `NoClassDefFoundError` a use of an erroneous class throws.
///
/// # Safety
/// `record` must be a valid record in the erroneous state.
#[inline(never)]
unsafe fn throw_no_class_def(record: *mut ClassInitRecord) {
    crate::gc::in_reserve(|| {
        // SAFETY: Caller guarantees `record` is valid; its `meta` is a static `ClassMeta`.
        let name = crate::intern_class_name(unsafe { crate::BinaryName::of((*record).meta) });
        if name.is_null() {
            // The name's buffer was refused; `OutOfMemoryError` is pending.
            return;
        }
        // SAFETY: `no_class_def` is a compiled Java method with this signature. `name` is not
        // collected before the call, which allocates nothing first, and is an argument after.
        unsafe {
            let _pause = crate::throw_guard::pause_runtime_entry();
            let error = (helpers().no_class_def)(name, (*record).error);
            if get_pending_exception().is_null() {
                set_pending_exception(error);
            }
        }
    });
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::Mutex;

    static ORDER: Mutex<Vec<&'static str>> = Mutex::new(Vec::new());

    unsafe extern "C" fn first_clinit() {
        ORDER.lock().unwrap().push("first");
    }

    unsafe extern "C" fn second_clinit() {
        ORDER.lock().unwrap().push("second");
    }

    fn record(
        clinit: unsafe extern "C" fn(),
        flags: u8,
        predecessors: &[*mut ClassInitRecord],
    ) -> ClassInitRecord {
        ClassInitRecord {
            error: ptr::null_mut(),
            state: CLASS_INIT_UNINITIALIZED,
            flags,
            meta: ptr::null(),
            clinit: Some(clinit),
            predecessors: predecessors.as_ptr(),
            predecessor_count: predecessors.len(),
        }
    }

    /// The order the two initializers ran in when the class with `flags` is initialized after its
    /// one predecessor.
    fn order_with(flags: u8) -> Vec<&'static str> {
        let _lock = crate::gc::TEST_LOCK
            .lock()
            .unwrap_or_else(|e| e.into_inner());
        crate::reset_runtime();
        ORDER.lock().unwrap().clear();
        let mut predecessor = record(second_clinit, 0, &[]);
        let predecessors = [&raw mut predecessor];
        let mut class = record(first_clinit, flags, &predecessors);
        // SAFETY: Both records are valid and nothing else uses them; the initializers do not throw.
        unsafe { jrt_init_class(&raw mut class) };
        assert_eq!(class.state, CLASS_INIT_DONE);
        assert_eq!(predecessor.state, CLASS_INIT_DONE);
        ORDER.lock().unwrap().clone()
    }

    #[test]
    fn predecessors_are_initialized_before_the_class_by_default() {
        assert_eq!(order_with(0), ["second", "first"]);
    }

    #[test]
    fn a_class_marked_clinit_first_runs_its_initializer_before_its_predecessors() {
        assert_eq!(order_with(CLASS_INIT_CLINIT_FIRST), ["first", "second"]);
    }

    unsafe extern "C" fn a_clinit() {
        ORDER.lock().unwrap().push("a");
    }

    unsafe extern "C" fn b_clinit() {
        ORDER.lock().unwrap().push("b");
    }

    unsafe extern "C" fn c_clinit() {
        ORDER.lock().unwrap().push("c");
    }

    unsafe extern "C" fn d_clinit() {
        ORDER.lock().unwrap().push("d");
    }

    /// A diamond: A after B and C, each after D. Each predecessor is initialized in full before
    /// the next, D only once, and a class marked clinit-first runs before its own predecessors.
    #[test]
    fn predecessors_are_initialized_depth_first_in_order() {
        for (b_flags, expected) in [
            (0, ["d", "b", "c", "a"]),
            (CLASS_INIT_CLINIT_FIRST, ["b", "d", "c", "a"]),
        ] {
            let _lock = crate::gc::TEST_LOCK
                .lock()
                .unwrap_or_else(|e| e.into_inner());
            crate::reset_runtime();
            ORDER.lock().unwrap().clear();
            let mut d = record(d_clinit, 0, &[]);
            let below = [&raw mut d];
            let mut b = record(b_clinit, b_flags, &below);
            let mut c = record(c_clinit, 0, &below);
            let both = [&raw mut b, &raw mut c];
            let mut a = record(a_clinit, 0, &both);
            // SAFETY: Every record is valid and nothing else uses them; no initializer throws.
            unsafe { jrt_init_class(&raw mut a) };
            for state in [a.state, b.state, c.state, d.state] {
                assert_eq!(state, CLASS_INIT_DONE);
            }
            assert_eq!(*ORDER.lock().unwrap(), expected);
        }
    }

    /// The walk down a long chain of predecessors uses no more of the runtime's stack allowance
    /// than a short one: the first `<clinit>` runs within `RUNTIME_STACK` of the caller.
    #[test]
    #[cfg_attr(miri, ignore = "frame pointers require inline assembly")]
    fn predecessor_walk_fits_the_runtime_stack_allowance() {
        use std::sync::atomic::AtomicUsize;
        static BOTTOM: AtomicUsize = AtomicUsize::new(0);

        unsafe extern "C" fn measure() {
            BOTTOM.store(crate::gc::current_frame_pointer(), Ordering::Relaxed);
        }

        let _guard = crate::gc::TEST_LOCK
            .lock()
            .unwrap_or_else(|e| e.into_inner());
        crate::reset_runtime();
        const DEPTH: usize = 1000;
        let mut nodes: Vec<_> = (0..DEPTH).map(|_| record(measure, 0, &[])).collect();
        let mut links = vec![ptr::null_mut(); DEPTH];
        for (i, node) in nodes.iter_mut().enumerate() {
            if i > 0 {
                node.predecessors = &raw const links[i - 1];
                node.predecessor_count = 1;
                node.clinit = None;
            }
            links[i] = &raw mut *node;
        }
        let top = crate::gc::current_frame_pointer();
        // SAFETY: All records and predecessor slots stay live for the call. Only the first
        // class has an initializer. It records its frame pointer and cannot throw.
        unsafe { jrt_init_class(links[DEPTH - 1]) };
        let depth = top - BOTTOM.load(Ordering::Relaxed);
        assert!(
            depth <= crate::limits::RUNTIME_STACK,
            "predecessor walk used {depth} bytes"
        );
        assert!(nodes.iter().all(|n| n.state == CLASS_INIT_DONE));
    }
}
