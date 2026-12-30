//! `java.lang.ref`: the registered references, what a collection does with them, and the entry
//! points `Reference` calls.
//!
//! The rule is that a referent left unmarked by marking has its reference cleared before its
//! slot is reused. `referent` is not among a class's reference offsets; only the soft retention
//! phase follows it. Compiled code never loads or stores it; a referent reaches a program only
//! through [`jrt_reference_get`], whose result the stack maps root.

use super::*;
use crate::{runtime_writes::write_field, throw_guard::enter_runtime_entry};

/// The fields `java.lang.ref.Reference` declares, which the compiler's layout must match.
#[repr(C)]
struct JrtReferenceHeader {
    class_meta: *const ClassMeta,
    /// Not traced. Only the runtime reads or writes it.
    referent: *mut JrtObjectHeader,
    /// Traced. The `ReferenceQueue` the reference is registered with, or null; while the
    /// reference waits in its queue, what Java code links it with.
    queue: *mut JrtObjectHeader,
}

pub const REFERENCE_REFERENT_OFFSET: usize = offset_of!(JrtReferenceHeader, referent);
pub const REFERENCE_QUEUE_OFFSET: usize = offset_of!(JrtReferenceHeader, queue);

/// The entries a list keeps room for however few it holds.
const LIST_KEPT: usize = if cfg!(test) { 4 } else { 64 };

/// Sixteen age buckets keep ordering linear and need no scratch allocation. Uses older
/// than fifteen collections tie; uses within a collection tie too.
const AGE_BUCKETS: usize = 16;
/// Exists only during a transactional soft closure, never at sweep or ordinary marking.
const SLOT_TRIAL: u8 = 2;

/// The part of the maximum heap that the log of one trial may take while the heap is full. One
/// entry may hold a whole cache, and then its log has a place for each object in it.
const SOFT_LOG_SHARE: usize = 16;
/// Half of the room left by strong objects is the initial cache budget.
const SOFT_SHARE: usize = 2;
/// Refusal retries halve the ordinary budget three times, then use zero: four pressure passes.
pub(super) const PRESSURE_STEPS: u32 = 4;
static SOFT_EPOCH: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);

#[repr(C)]
struct JrtSoftReferenceHeader {
    reference: JrtReferenceHeader,
    used: u64,
}

pub const SOFT_REFERENCE_USED_OFFSET: usize = offset_of!(JrtSoftReferenceHeader, used);

fn touch(reference: *mut JrtObjectHeader) {
    // SAFETY: Callers pass a live SoftReference, whose field is runtime-written.
    unsafe {
        write_field(
            reference,
            SOFT_REFERENCE_USED_OFFSET,
            SOFT_EPOCH.load(Ordering::Relaxed),
        )
    };
}

fn age(reference: *mut JrtObjectHeader) -> usize {
    if !is_soft(reference) {
        return AGE_BUCKETS - 1;
    }
    // SAFETY: This live registration is a SoftReference or subclass.
    let used = unsafe { (*reference.cast::<JrtSoftReferenceHeader>()).used };
    SOFT_EPOCH
        .load(Ordering::Relaxed)
        .wrapping_sub(used)
        .min((AGE_BUCKETS - 1) as u64) as usize
}

/// In-place counting partition; each swap fills a bucket slot, bounding swaps by registrations.
fn order(references: &mut [*mut JrtObjectHeader]) {
    let mut ends = [0; AGE_BUCKETS];
    for &r in references.iter() {
        ends[age(r)] += 1;
    }
    let mut next = [0; AGE_BUCKETS];
    for i in 1..AGE_BUCKETS {
        ends[i] += ends[i - 1];
    }
    next[1..].copy_from_slice(&ends[..AGE_BUCKETS - 1]);
    for bucket in 0..AGE_BUCKETS {
        while next[bucket] < ends[bucket] {
            let at = next[bucket];
            let dest = age(references[at]);
            if dest == bucket {
                next[bucket] += 1;
            } else {
                references.swap(at, next[dest]);
                next[dest] += 1;
            }
        }
    }
}

/// The collector's lists. Neither is a root by itself; their capacity counts as heap storage.
///
/// `pending.capacity() >= pending.len() + registered.len()` always holds, so that a collection
/// moves references from one to the other without asking the allocator for memory.
pub(super) struct References {
    /// Set by the first registration.
    pub(super) paths: Option<&'static ReferencePaths>,
    /// Constructed references whose referent was not null when they were last looked at.
    registered: Vec<*mut JrtObjectHeader>,
    /// Whether a registration may retain a soft target.
    pub(super) has_soft: bool,
    /// A pressure pass traces only strong fields.
    pub(super) clear_soft: bool,
    /// Refusal pressure for the current allocation only.
    pub(super) pressure: u32,
    /// Object bytes retained only softly by the last collection.
    pub(super) soft_bytes: usize,
    /// References a collection cleared, waiting for Java code to move them to their queues.
    pending: Vec<*mut JrtObjectHeader>,
}

impl References {
    pub(super) const fn new() -> Self {
        Self {
            paths: None,
            registered: Vec::new(),
            has_soft: false,
            clear_soft: false,
            pressure: 0,
            soft_bytes: 0,
            pending: Vec::new(),
        }
    }
}

impl References {
    pub(super) fn storage_bytes(&self) -> usize {
        (self.registered.capacity() + self.pending.capacity()) * size_of::<*mut JrtObjectHeader>()
    }

    pub(super) fn trim(&mut self) {
        let registered = self.registered.len();
        let pending = self.pending.len() + registered;
        super::heap_limit::trim_vector(&mut self.registered, registered);
        super::heap_limit::trim_vector(&mut self.pending, pending);
    }

    /// Every reference either list holds.
    pub(super) fn listed(&self) -> impl Iterator<Item = &*mut JrtObjectHeader> {
        self.registered.iter().chain(&self.pending)
    }
}

/// What a collection does in a program that constructs references.
#[repr(C)]
pub struct ReferencePaths {
    pub(super) process: fn(&mut GcState, &mut Worklist, &mut usize),
}

/// Only compiled code that registers a reference names this table, so in any other program the
/// linker drops it and the code it points to. The runtime never names it, because the optimizer
/// would then turn the collector's call into a direct one and keep that code in every program.
#[unsafe(no_mangle)]
pub static JRT_REFERENCE_PATHS: ReferencePaths = ReferencePaths { process };

/// Runs after marking has finished and before anything is swept, with the program stopped. It
/// allocates nothing it cannot do without and calls no Java code.
fn process(state: &mut GcState, worklist: &mut Worklist, peak: &mut usize) {
    let mut pending = std::mem::take(&mut state.references.pending);
    assert!(
        pending.capacity() - pending.len() >= state.references.registered.len(),
        "every registered reference has room to be pending"
    );
    state.references.soft_bytes = 0;
    let retaining = state.references.has_soft && !state.references.clear_soft;
    // Pending references reachable without soft links belong to the strong baseline.
    keep_pending::<false>(state, &mut pending, worklist, peak);
    if retaining {
        let strong = marked_bytes(state);
        let budget = if state.heap_max == usize::MAX {
            // When memory discovery fails, retain until an actual refusal.
            usize::MAX
        } else {
            (state.heap_max.saturating_sub(strong) / SOFT_SHARE) >> state.references.pressure
        };
        order(&mut state.references.registered);
        let mut closure = Closure::new(
            budget,
            worklist
                .capacity_limit
                .max(state.heap_max / SOFT_LOG_SHARE / size_of::<*mut JrtObjectHeader>()),
            std::mem::take(&mut worklist.stack),
        );
        // Entries that share data too large for the budget walk it again each time. Together
        // they may walk as much as everything that is kept, and what is left then goes.
        let failing = strong + budget.min(state.backing_bytes());
        for &reference in &state.references.registered {
            if closure.wasted > failing {
                break;
            }
            if is_marked(reference) && is_soft(reference) {
                // SAFETY: Marked registrations are live references.
                closure.retain(unsafe { fields(reference) }.0);
            }
        }
        state.references.soft_bytes = closure.retained;
        closure.log.clear();
        worklist.stack = closure.log;
        SOFT_EPOCH.fetch_add(1, Ordering::Relaxed);
    }
    // A queue that a soft reference keeps also keeps its pending references. They are outside
    // the budget, because looking for them at every entry would take the product of both lists.
    let kept = keep_pending::<false>(state, &mut pending, worklist, peak);
    pending.truncate(kept);
    let registered = &mut state.references.registered;
    registered.retain(|&reference| {
        if !is_marked(reference) {
            return false;
        }
        // SAFETY: A marked entry is a live `Reference`.
        let (referent, queue) = unsafe { fields(reference) };
        if referent.is_null() {
            return false;
        }
        if is_marked(referent) {
            return true;
        }
        // SAFETY: A live `Reference` holds `referent` at this offset.
        unsafe {
            write_field::<*mut JrtObjectHeader>(
                reference,
                REFERENCE_REFERENT_OFFSET,
                ptr::null_mut(),
            );
        }
        if !queue.is_null() {
            assert!(pending.len() < pending.capacity(), "pending has room");
            pending.push(reference);
        }
        false
    });
    state.references.has_soft = state.references.has_soft && registered.iter().any(|&r| is_soft(r));
    let needed = pending.len() + registered.len();
    cut(registered, registered.len());
    cut(&mut pending, needed);
    state.references.pending = pending;
}

/// Follows one soft referent at a time and marks what it keeps, or nothing when that doesn't fit.
/// The log holds the marks of the current trial. An entry also doesn't fit when the log can't
/// grow, because then memory is short.
struct Closure {
    log: Vec<*mut JrtObjectHeader>,
    retained: usize,
    remaining: usize,
    capacity_limit: usize,
    /// Bytes walked by trials that failed.
    wasted: usize,
}

impl Closure {
    fn new(budget: usize, capacity_limit: usize, log: Vec<*mut JrtObjectHeader>) -> Self {
        Self {
            log,
            retained: 0,
            remaining: budget,
            capacity_limit,
            wasted: 0,
        }
    }

    fn add(&mut self, object: *mut JrtObjectHeader) -> bool {
        if object.is_null() || is_marked(object) {
            return true;
        }
        // SAFETY: Unmarked referents are live until this pass sweeps.
        let bytes = unsafe {
            let header = payload_to_header(object);
            match (*header).kind {
                HEAP_KIND_SLAB => usize::from((*header).size),
                HEAP_KIND_LARGE | HEAP_KIND_RESERVE_LARGE => (*large_prefix(header)).size,
                kind => panic!("a soft object has invalid heap kind {kind}"),
            }
        };
        if bytes > self.remaining {
            return false;
        }
        if self.log.len() == self.log.capacity() {
            let room = (2 * self.log.len()).max(64).min(self.capacity_limit);
            if room <= self.log.len() || self.log.try_reserve_exact(room - self.log.len()).is_err()
            {
                return false;
            }
        }
        #[cfg(test)]
        tests::WALKED.set(tests::WALKED.get() + 1);
        self.log.push(object);
        self.remaining -= bytes;
        // SAFETY: Trial state is private to this closure and is restored before ordinary marking.
        unsafe {
            (*payload_to_header(object)).state = SLOT_TRIAL;
        }
        true
    }

    fn children(&mut self, object: *mut JrtObjectHeader) -> bool {
        // SAFETY: The trial log contains marked live objects with valid class metadata.
        unsafe {
            let meta = &*(*object).class_meta;
            if meta.flags & CLASS_FLAG_ARRAY != 0 {
                if meta.flags & CLASS_FLAG_REF_ARRAY != 0 {
                    let array = &*object.cast::<JrtArrayHeader>();
                    let elements = object
                        .cast::<u8>()
                        .add(ARRAY_PAYLOAD_OFFSET)
                        .cast::<*mut JrtObjectHeader>();
                    for i in 0..array.length.max(0) as usize {
                        if !self.add(*elements.add(i)) {
                            return false;
                        }
                    }
                }
            } else if meta.flags & CLASS_FLAG_STRING == 0 {
                for i in 0..meta.ref_field_count as usize {
                    let offset = *meta.ref_offsets.add(i) as usize;
                    if !self.add(
                        *object
                            .cast::<u8>()
                            .add(offset)
                            .cast::<*mut JrtObjectHeader>(),
                    ) {
                        return false;
                    }
                }
                if meta.elem_size & CLASS_SOFT_REFERENCE != 0 && !self.add(fields(object).0) {
                    return false;
                }
            }
        }
        true
    }

    fn retain(&mut self, object: *mut JrtObjectHeader) {
        self.log.clear();
        let before = self.remaining;
        let mut fits = self.add(object);
        let mut scanned = 0;
        while fits && scanned < self.log.len() {
            fits = self.children(self.log[scanned]);
            scanned += 1;
        }
        let final_state = if fits { SLOT_MARKED } else { SLOT_UNMARKED };
        for &object in &self.log {
            // SAFETY: The log holds exactly the objects this trial marked.
            unsafe {
                (*payload_to_header(object)).state = final_state;
            }
        }
        let walked = before - self.remaining;
        if fits {
            self.retained += walked;
        } else {
            self.wasted = self.wasted.saturating_add(walked);
            self.remaining = before;
        }
    }
}

/// Moves reachable pending references, or those with reachable queues, to the front and marks
/// them. Returns the kept prefix; the caller drops the rest after the soft closure.
///
/// Each pass but the last keeps at least one more, so there are at most as many passes as
/// pending references.
fn keep_pending<const SOFT: bool>(
    state: &GcState,
    pending: &mut [*mut JrtObjectHeader],
    worklist: &mut Worklist,
    peak: &mut usize,
) -> usize {
    let mut kept = 0;
    loop {
        let before = kept;
        for i in before..pending.len() {
            let reference = pending[i];
            // SAFETY: Every pending reference was marked by the collection that last looked at
            // the list, so it has not been swept.
            let (_, queue) = unsafe { fields(reference) };
            assert!(!queue.is_null(), "a pending reference has a queue");
            if is_marked(reference) || is_marked(queue) {
                mark_object(reference, worklist);
                pending.swap(kept, i);
                kept += 1;
            }
        }
        if kept == before {
            break;
        }
        worklist.drain::<SOFT>(peak);
        trace_overflowed::<SOFT>(state, worklist, peak);
    }
    kept
}

/// Counts marked objects with the same header and large-prefix accounting as the sweep.
fn marked_bytes(state: &GcState) -> usize {
    let mut bytes = 0;
    for_each_marked_object(state, |object| {
        // SAFETY: The walk supplies live objects whose kind identifies their allocation.
        unsafe {
            let header = payload_to_header(object);
            bytes += match (*header).kind {
                HEAP_KIND_SLAB => usize::from((*header).size),
                HEAP_KIND_LARGE | HEAP_KIND_RESERVE_LARGE => (*large_prefix(header)).size,
                other => panic!("a marked object has invalid heap kind {other}"),
            };
        }
    });
    bytes
}

/// Gives back a list's room after it has emptied out, keeping at least `needed` places. A smaller
/// list the allocator refuses leaves the larger one in place.
fn cut(list: &mut Vec<*mut JrtObjectHeader>, needed: usize) {
    let kept = needed.saturating_mul(2).max(LIST_KEPT);
    if list.capacity() / 2 > kept {
        let mut smaller = Vec::new();
        if smaller.try_reserve_exact(kept).is_ok() {
            smaller.extend_from_slice(list);
            *list = smaller;
        }
    }
}

/// Whether the compiler marked this reference class as soft, including subclasses.
fn is_soft(reference: *mut JrtObjectHeader) -> bool {
    // SAFETY: Every registration is a live reference until this collection sweeps it.
    unsafe { (*(*reference).class_meta).elem_size & CLASS_SOFT_REFERENCE != 0 }
}

/// Whether marking reached `obj`.
fn is_marked(obj: *mut JrtObjectHeader) -> bool {
    // SAFETY: `obj` is a payload of this heap, which has a header whatever its state.
    match unsafe { (*payload_to_header(obj)).state } {
        SLOT_MARKED | SLOT_TRIAL => true,
        SLOT_UNMARKED => false,
        state => panic!("a reference holds a corrupted or swept object (state={state:#x})"),
    }
}

/// The referent and queue fields of `reference`.
///
/// # Safety
/// `reference` must be a live `Reference`.
pub(super) unsafe fn fields(
    reference: *mut JrtObjectHeader,
) -> (*mut JrtObjectHeader, *mut JrtObjectHeader) {
    // SAFETY: The caller gives a live `Reference`, whose layout this struct is.
    unsafe {
        let reference = reference.cast::<JrtReferenceHeader>();
        ((*reference).referent, (*reference).queue)
    }
}

/// Makes room for one more registered reference, or says the allocator refused.
fn reserve() -> bool {
    with_gc(|state| {
        let References {
            registered,
            pending,
            ..
        } = &mut state.references;
        registered.try_reserve(1).is_ok() && pending.try_reserve(registered.len() + 1).is_ok()
    })
}

pub(crate) fn stressed() -> bool {
    with_gc(|state| *state.stress_interval.get_or_insert_with(read_gc_stress_env) > 0)
}

/// Gives `reference` its referent and registers it with the collector. Either both happen or,
/// with `OutOfMemoryError` pending, neither does.
///
/// # Safety
/// `reference` must be a live `Reference` whose `referent` is null, `referent` null or a live
/// object, and `paths` [`JRT_REFERENCE_PATHS`].
#[unsafe(no_mangle)]
pub unsafe extern "C" fn jrt_reference_init(
    reference: *mut JrtObjectHeader,
    referent: *mut JrtObjectHeader,
    paths: *const ReferencePaths,
) {
    let _entry = enter_runtime_entry!(jrt_reference_init);
    if referent.is_null() {
        return;
    }
    // SAFETY: The caller passes the static table.
    let paths: &'static ReferencePaths = unsafe { &*paths };
    // The caller may not use either object again, so no stack map need hold them.
    with_gc_roots([reference, referent], |_| {
        // Only this part may collect or throw. Stress mode collects here too, since no
        // allocation on the managed heap would.
        if stressed() {
            collect_now();
        }
        if !reserve() {
            let mut reserved = false;
            for pressure in 1..=PRESSURE_STEPS {
                // Without a soft reference the smaller steps free nothing more.
                let clearing = pressure == PRESSURE_STEPS
                    || with_gc(|s| s.heap_max == usize::MAX || !s.references.has_soft);
                if clearing {
                    collect_clearing_soft();
                } else {
                    with_gc(|s| s.references.pressure = pressure);
                    collect_now();
                    with_gc(|s| s.references.pressure = 0);
                }
                if reserve() {
                    reserved = true;
                    break;
                }
                if clearing {
                    break;
                }
            }
            if !reserved {
                throw_out_of_memory_after_clearing();
                return;
            }
        }
        // Nothing from here on allocates, so no collection sees the referent stored and the
        // reference unregistered, or the other way round.
        with_gc(|state| {
            // SAFETY: A live `Reference` holds `referent` at this offset.
            unsafe { write_field(reference, REFERENCE_REFERENT_OFFSET, referent) };
            state.references.paths = Some(paths);
            let soft = is_soft(reference);
            if soft {
                touch(reference);
            }
            state.references.has_soft |= soft;
            state.references.registered.push(reference);
        });
    });
}

/// `Reference.get()`.
///
/// # Safety
/// `reference` must be a live `Reference`.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn jrt_reference_get(
    reference: *mut JrtObjectHeader,
) -> *mut JrtObjectHeader {
    // SAFETY: The caller gives a live `Reference`.
    let (referent, _) = unsafe { fields(reference) };
    if is_soft(reference) {
        touch(reference);
    }
    if !referent.is_null() && stressed() {
        // SAFETY: `referent` is a payload of this heap.
        let state = unsafe { (*payload_to_header(referent)).state };
        assert!(state != SLOT_FREE, "a reference holds a freed object");
    }
    referent
}

/// `Reference.refersTo(obj)`, which hands `obj`'s referent to no one.
///
/// # Safety
/// `reference` must be a live `Reference`.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn jrt_reference_refers_to(
    reference: *mut JrtObjectHeader,
    obj: *mut JrtObjectHeader,
) -> i32 {
    // SAFETY: The caller gives a live `Reference`.
    let (referent, _) = unsafe { fields(reference) };
    i32::from(referent == obj)
}

/// Sets `reference`'s referent to null. A collection drops the reference from its list.
///
/// # Safety
/// `reference` must be a live `Reference`.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn jrt_reference_clear(reference: *mut JrtObjectHeader) {
    // SAFETY: A live `Reference` holds `referent` at this offset.
    unsafe {
        write_field::<*mut JrtObjectHeader>(reference, REFERENCE_REFERENT_OFFSET, ptr::null_mut());
    }
}

/// Takes one reference a collection cleared, for the caller to add to its queue, or null.
#[unsafe(no_mangle)]
pub extern "C" fn jrt_reference_take_pending() -> *mut JrtObjectHeader {
    with_gc(|state| state.references.pending.pop().unwrap_or(ptr::null_mut()))
}

/// Whether references a collection cleared still wait to be moved to their queues.
pub(crate) fn has_cleared_references() -> bool {
    with_gc(|state| !state.references.pending.is_empty())
}

/// Whether a collection could clear a reference.
pub(crate) fn has_registered_references() -> bool {
    with_gc(|state| !state.references.registered.is_empty())
}

/// How many collections have run and how many bytes are live, which differ from an earlier pair
/// once something has been allocated or collected since.
pub(crate) fn heap_mark() -> (usize, usize) {
    with_gc(|state| {
        (
            state.collections,
            JRT_GC_ALLOC.bytes_live.load(Ordering::Relaxed),
        )
    })
}

/// A collection for a waiting `ReferenceQueue.remove`, while something else will wake a thread,
/// waits for this part of the live bytes to be allocated, and at least [`REST_MINIMUM`].
const REST_SHARE: usize = 4;
const REST_MINIMUM: usize = 1 << 18;

/// Whether enough has been allocated since the last collection for such a collection to pay.
pub(crate) fn rest_collection_pays() -> bool {
    with_gc(|state| {
        let allocated = JRT_GC_ALLOC.bytes_live.load(Ordering::Relaxed) - state.live_after;
        allocated >= (state.live_after / REST_SHARE).max(REST_MINIMUM)
    })
}

/// `Reference.reachabilityFence(obj)`: a call compiled code cannot see into, so `obj` is live at
/// every safepoint before it.
#[unsafe(no_mangle)]
pub extern "C" fn jrt_reachability_fence(_obj: *mut JrtObjectHeader) {}

#[cfg(test)]
mod tests;
