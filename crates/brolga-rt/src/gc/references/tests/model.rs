//! Random graphs of nodes and soft and weak references with queues (a phantom reference is a
//! weak one to the collector), collected in every way there is: ordinary, clearing, triggered by
//! an allocation, with and without mark-stack overflow and stress mode. After every collection the heap, both reference lists, `has_soft`
//! and `soft_bytes` are compared with a model written from the collector's stated rules.

use super::*;

static M_NODE: ClassMeta = meta("ModelNode", 32, &[8, 16, 24], ptr::null());
static M_WEAK: ClassMeta = meta("ModelWeak", 40, &[16, 24, 32], &raw const REFERENCE);
static M_SOFT: ClassMeta = ClassMeta {
    elem_size: CLASS_SOFT_REFERENCE,
    ..meta("ModelSoft", 48, &[16, 32, 40], &raw const SOFT)
};

const SLOTS: usize = 10;

/// What the cases met, so that a run that tests little shows it.
static COLLECTIONS: AtomicUsize = AtomicUsize::new(0);
static SOFT_CLEARED: AtomicUsize = AtomicUsize::new(0);
static SOFT_KEPT_SOFTLY: AtomicUsize = AtomicUsize::new(0);
static WEAK_CLEARED: AtomicUsize = AtomicUsize::new(0);
static HANDED_OVER: AtomicUsize = AtomicUsize::new(0);
static PENDING_DROPPED: AtomicUsize = AtomicUsize::new(0);
static KEPT_BY_QUEUE: AtomicUsize = AtomicUsize::new(0);

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
enum Kind {
    Node,
    Weak,
    Soft,
}

struct Obj {
    ptr: *mut JrtObjectHeader,
    kind: Kind,
    /// A node's three fields; a reference's queue field and its two own fields.
    fields: [Option<usize>; 3],
    referent: Option<usize>,
    /// In the collector's `registered` list.
    registered: bool,
    /// Linked into a queue by Java code, so `fields[0]` is the next link and not a queue.
    linked: bool,
    bytes: usize,
    alive: bool,
}

struct Rng(u64);

impl Rng {
    fn next(&mut self) -> u64 {
        self.0 ^= self.0 << 13;
        self.0 ^= self.0 >> 7;
        self.0 ^= self.0 << 17;
        self.0.wrapping_mul(0x2545_f491_4f6c_dd1d)
    }

    fn below(&mut self, n: usize) -> usize {
        (self.next() >> 33) as usize % n
    }
}

struct Model {
    objs: Vec<Obj>,
    roots: [Option<usize>; SLOTS],
    pending: Vec<usize>,
    paths: bool,
    has_soft: bool,
    /// No discoverable maximum; retention lasts until an allocation refusal.
    unlimited: bool,
    physical: usize,
    soft_bytes: usize,
    log: Vec<String>,
    verbose: bool,
}

impl Model {
    fn note(&mut self, text: String) {
        if self.verbose {
            println!("{text}");
        }
        self.log.push(text);
    }

    fn offset(kind: Kind, field: usize) -> usize {
        match kind {
            Kind::Node => 8 + 8 * field,
            Kind::Weak => 16 + 8 * field,
            Kind::Soft => {
                if field == 0 {
                    16
                } else {
                    24 + 8 * field
                }
            }
        }
    }

    fn ptr(&self, id: Option<usize>) -> *mut JrtObjectHeader {
        id.map_or(ptr::null_mut(), |id| {
            assert!(self.objs[id].alive, "the model names a dead object");
            self.objs[id].ptr
        })
    }

    fn id_of(&self, ptr: *mut JrtObjectHeader) -> usize {
        self.objs
            .iter()
            .position(|o| o.alive && o.ptr == ptr)
            .unwrap_or_else(|| panic!("the runtime named an object the model has freed"))
    }

    fn trace(&self, live: &mut [bool], stack: &mut Vec<usize>, soft: bool) {
        while let Some(id) = stack.pop() {
            if live[id] {
                continue;
            }
            assert!(self.objs[id].alive, "the model traced a dead object");
            live[id] = true;
            let obj = &self.objs[id];
            stack.extend(obj.fields.iter().flatten());
            if soft && obj.kind == Kind::Soft {
                stack.extend(obj.referent);
            }
        }
    }

    fn pending_closure(&self, live: &mut [bool], soft: bool) {
        loop {
            let mut stack = Vec::new();
            for &p in &self.pending {
                let queue = self.objs[p].fields[0].expect("a pending reference has a queue");
                if !live[p] && live[queue] {
                    stack.push(p);
                }
            }
            if stack.is_empty() {
                break;
            }
            self.trace(live, &mut stack, soft);
        }
    }

    fn bytes(&self, live: &[bool]) -> usize {
        (0..live.len())
            .filter(|&i| live[i])
            .map(|i| self.objs[i].bytes)
            .sum()
    }

    /// One mark and sweep with a generous budget, or clearing all soft targets. Without memory for
    /// the log no soft target is followed.
    fn pass(&mut self, clearing: bool, refused: bool) -> Vec<usize> {
        let mut live = vec![false; self.objs.len()];
        let mut stack: Vec<usize> = self.roots.iter().flatten().copied().collect();
        self.trace(&mut live, &mut stack, false);
        let strong = live.clone();
        COLLECTIONS.fetch_add(1, Ordering::Relaxed);
        if self.paths {
            let retaining = self.has_soft && !clearing;
            let reachable: Vec<bool> = self.pending.iter().map(|&p| live[p]).collect();
            self.pending_closure(&mut live, false);
            let strong_bytes = self.bytes(&live);
            if retaining && !refused {
                let mut stack: Vec<usize> = (0..live.len())
                    .filter(|&i| {
                        live[i] && self.objs[i].registered && self.objs[i].kind == Kind::Soft
                    })
                    .filter_map(|i| self.objs[i].referent)
                    .collect();
                self.trace(&mut live, &mut stack, true);
            }
            let soft_bytes = self.bytes(&live) - strong_bytes;
            let followed = live.clone();
            // What a softly held queue keeps isn't followed through soft references again.
            self.pending_closure(&mut live, false);
            let before = self.pending.len();
            KEPT_BY_QUEUE.fetch_add(
                (0..before)
                    .filter(|&i| !reachable[i] && live[self.pending[i]])
                    .count(),
                Ordering::Relaxed,
            );
            self.pending.retain(|&p| live[p]);
            PENDING_DROPPED.fetch_add(before - self.pending.len(), Ordering::Relaxed);
            self.soft_bytes = if retaining { soft_bytes } else { 0 };
            for id in 0..self.objs.len() {
                if !self.objs[id].alive || !self.objs[id].registered {
                    continue;
                }
                if !live[id] {
                    self.objs[id].registered = false;
                    continue;
                }
                match self.objs[id].referent {
                    None => self.objs[id].registered = false,
                    Some(target) if live[target] => {
                        if self.objs[id].kind == Kind::Soft && !strong[target] {
                            SOFT_KEPT_SOFTLY.fetch_add(1, Ordering::Relaxed);
                        }
                    }
                    Some(_) => {
                        if self.objs[id].kind == Kind::Soft {
                            SOFT_CLEARED.fetch_add(1, Ordering::Relaxed);
                        } else {
                            WEAK_CLEARED.fetch_add(1, Ordering::Relaxed);
                        }
                        assert!(
                            self.objs[id].kind != Kind::Soft
                                || !retaining
                                || refused
                                || !followed[id],
                            "a generous model budget keeps every softly reachable target"
                        );
                        self.objs[id].referent = None;
                        self.objs[id].registered = false;
                        if self.objs[id].fields[0].is_some() {
                            self.pending.push(id);
                        }
                    }
                }
            }
            self.has_soft = self.has_soft
                && self
                    .objs
                    .iter()
                    .any(|o| o.alive && o.registered && o.kind == Kind::Soft);
        }
        let mut freed = Vec::new();
        for id in 0..self.objs.len() {
            if self.objs[id].alive && !live[id] {
                self.objs[id].alive = false;
                freed.push(id);
            }
        }
        freed
    }

    /// A collection as `collect_locked` runs it. Returns what it freed and how many passes.
    fn collect(&mut self, clearing: bool, refused: bool) -> (Vec<usize>, usize) {
        let freed = self.pass(clearing, refused);
        (freed, 1)
    }

    fn verify(&self, freed: &[usize], check_freed: bool) {
        for obj in self.objs.iter().filter(|o| o.alive) {
            assert_eq!(
                slot_state(obj.ptr),
                SLOT_UNMARKED,
                "a live object was swept"
            );
            let meta = match obj.kind {
                Kind::Node => &raw const M_NODE,
                Kind::Weak => &raw const M_WEAK,
                Kind::Soft => &raw const M_SOFT,
            };
            // SAFETY: The object is live, so its header and fields are readable.
            unsafe {
                assert_eq!((*obj.ptr).class_meta, meta, "a live object lost its class");
                for (index, &field) in obj.fields.iter().enumerate() {
                    let at = obj.ptr.cast::<u8>().add(Self::offset(obj.kind, index));
                    assert_eq!(
                        at.cast::<*mut JrtObjectHeader>().read(),
                        self.ptr(field),
                        "a field differs"
                    );
                }
                if obj.kind != Kind::Node {
                    assert_eq!(
                        fields(obj.ptr).0,
                        self.ptr(obj.referent),
                        "a referent differs from the model ({:?})",
                        obj.kind
                    );
                }
            }
        }
        if check_freed {
            for &id in freed {
                assert_eq!(
                    slot_state(self.objs[id].ptr),
                    SLOT_FREE,
                    "an unreachable object survived"
                );
            }
        }
        let sorted = |mut list: Vec<*mut JrtObjectHeader>| {
            list.sort();
            list
        };
        let (registered, pending, has_soft, soft_bytes) = with_gc(|s| {
            (
                s.references.registered.clone(),
                s.references.pending.clone(),
                s.references.has_soft,
                s.references.soft_bytes,
            )
        });
        let ids = |keep: &dyn Fn(usize) -> bool| {
            sorted(
                (0..self.objs.len())
                    .filter(|&i| self.objs[i].alive && keep(i))
                    .map(|i| self.objs[i].ptr)
                    .collect(),
            )
        };
        assert_eq!(
            sorted(registered),
            ids(&|i| self.objs[i].registered),
            "the registered list differs"
        );
        let mut seen = pending.clone();
        seen.sort();
        seen.dedup();
        assert_eq!(seen.len(), pending.len(), "a reference is pending twice");
        assert_eq!(
            sorted(pending),
            ids(&|i| self.pending.contains(&i)),
            "the pending list differs"
        );
        assert_eq!(has_soft, self.has_soft, "has_soft differs");
        assert_eq!(soft_bytes, self.soft_bytes, "soft_bytes differs");
    }

    /// Runs `f`, which may collect before it changes anything the model knows. The model then
    /// collects too; the caller applies what `f` changed and calls [`Self::after`].
    fn tracked<R>(&mut self, f: impl FnOnce() -> R) -> (R, bool) {
        let before = with_gc(|s| s.collections);
        let result = f();
        let after = with_gc(|s| s.collections);
        if after != before {
            let (_, passes) = self.collect(false, false);
            self.note(format!("  (collected in {passes})"));
            assert_eq!(after - before, passes, "the number of passes differs");
        }
        (result, after != before)
    }

    /// Compares after an operation that collected. What it freed may be in use again.
    fn after(&self, collected: bool) {
        if collected {
            self.verify(&[], false);
        }
    }

    fn new_object(&mut self, kind: Kind) -> usize {
        let meta = match kind {
            Kind::Node => &M_NODE,
            Kind::Weak => &M_WEAK,
            Kind::Soft => &M_SOFT,
        };
        let (ptr, collected) = self.tracked(|| alloc(meta));
        assert!(!ptr.is_null());
        // SAFETY: A fresh slab object has its header.
        let bytes = usize::from(unsafe { (*payload_to_header(ptr)).size });
        self.objs.push(Obj {
            ptr,
            kind,
            fields: [None; 3],
            referent: None,
            registered: false,
            linked: false,
            bytes,
            alive: true,
        });
        self.after(collected);
        self.objs.len() - 1
    }

    fn set_field(&mut self, id: usize, field: usize, value: Option<usize>) {
        store(
            self.objs[id].ptr,
            Self::offset(self.objs[id].kind, field),
            self.ptr(value),
        );
        self.objs[id].fields[field] = value;
    }

    /// `ReferenceQueue.add` for a reference whose queue field still names its queue.
    fn link(&mut self, id: usize) {
        let queue = self.objs[id].fields[0].expect("a registered queue");
        let newest = self.objs[queue].fields[0];
        self.set_field(id, 0, newest);
        self.set_field(queue, 0, Some(id));
        self.objs[id].linked = true;
    }

    /// `ReferenceQueue.drain`, for up to `most` references.
    fn drain(&mut self, most: usize) {
        for _ in 0..most {
            let taken = jrt_reference_take_pending();
            if taken.is_null() {
                assert!(self.pending.is_empty(), "a pending reference was lost");
                return;
            }
            let id = self.id_of(taken);
            let at = self
                .pending
                .iter()
                .position(|&p| p == id)
                .expect("the runtime handed over a reference that was not pending");
            self.pending.remove(at);
            HANDED_OVER.fetch_add(1, Ordering::Relaxed);
            self.link(id);
        }
    }
}

fn run_case(seed: u64, verbose: bool) {
    let mut rng = Rng(seed.wrapping_mul(0x9e37_79b9_7f4a_7c15) | 1);
    let stress = rng.below(4) == 0;
    let _heap = Heap::new(usize::from(stress));
    let roots = Roots::<SLOTS>::new();
    let mut model = Model {
        objs: Vec::new(),
        roots: [None; SLOTS],
        pending: Vec::new(),
        paths: false,
        has_soft: false,
        unlimited: rng.below(3) != 0,
        physical: 0,
        soft_bytes: 0,
        log: Vec::new(),
        verbose,
    };
    if model.unlimited {
        let limit = [0, 40, 96, 200, 480, 2000, 1 << 30][rng.below(7)];
        model.physical = limit * 4 + rng.below(4);
        TEST_PHYSICAL_MEMORY.set(Some(model.physical));
    } else {
        set_heap_max(64 << 20);
    }
    model.note(format!(
        "seed {seed} stress {stress} unlimited {} physical {}",
        model.unlimited, model.physical
    ));
    let steps = 40 + rng.below(120);
    for _ in 0..steps {
        let slot = rng.below(SLOTS);
        let other = rng.below(SLOTS);
        match rng.below(20) {
            0..=3 => {
                let id = model.new_object(Kind::Node);
                model.note(format!("{slot} = node #{id}"));
                roots.set(slot, model.objs[id].ptr);
                model.roots[slot] = Some(id);
            }
            4..=7 => {
                let kind = if rng.below(2) == 0 {
                    Kind::Soft
                } else {
                    Kind::Weak
                };
                let id = model.new_object(kind);
                roots.set(slot, model.objs[id].ptr);
                model.roots[slot] = Some(id);
                // The queue is a node, as a `ReferenceQueue` holds no referent.
                let queue = model.roots[other].filter(|&q| model.objs[q].kind == Kind::Node);
                if rng.below(3) != 0 {
                    model.set_field(id, 0, queue);
                }
                let referent = model.roots[rng.below(SLOTS)].filter(|&r| r != id);
                model.note(format!(
                    "{slot} = {kind:?} #{id} to {referent:?} queue {:?}",
                    model.objs[id].fields[0]
                ));
                let (reference, target) = (model.objs[id].ptr, model.ptr(referent));
                let ((), collected) = model.tracked(|| init(reference, target));
                if referent.is_some() {
                    model.objs[id].referent = referent;
                    model.objs[id].registered = true;
                    model.paths = true;
                    model.has_soft |= kind == Kind::Soft;
                }
                model.after(collected);
            }
            8..=10 => {
                if let Some(id) = model.roots[slot] {
                    let first = usize::from(model.objs[id].kind != Kind::Node);
                    let field = first + rng.below(3 - first);
                    let value = model.roots[other];
                    model.note(format!("#{id}.{field} = {value:?}"));
                    model.set_field(id, field, value);
                }
            }
            11..=12 => {
                model.note(format!("{slot} = null"));
                roots.set(slot, ptr::null_mut());
                model.roots[slot] = None;
            }
            13 => {
                model.note(format!("{slot} = {other}"));
                roots.set(slot, roots.get(other));
                model.roots[slot] = model.roots[other];
            }
            14 => {
                if let Some(id) = model.roots[slot].filter(|&id| model.objs[id].kind != Kind::Node)
                {
                    if rng.below(2) == 0 {
                        model.note(format!("clear #{id}"));
                        // SAFETY: A live reference.
                        unsafe { jrt_reference_clear(model.objs[id].ptr) };
                        model.objs[id].referent = None;
                    } else {
                        // `Reference.enqueue`.
                        model.note(format!("enqueue #{id}"));
                        model.drain(usize::MAX);
                        // SAFETY: A live reference.
                        unsafe { jrt_reference_clear(model.objs[id].ptr) };
                        model.objs[id].referent = None;
                        if !model.objs[id].linked && model.objs[id].fields[0].is_some() {
                            model.link(id);
                        }
                    }
                }
            }
            15 => {
                if let Some(id) = model.roots[slot].filter(|&id| model.objs[id].kind != Kind::Node)
                {
                    let target = get(model.objs[id].ptr);
                    assert_eq!(target, model.ptr(model.objs[id].referent), "get differs");
                    model.note(format!(
                        "{other} = #{id}.get() = {:?}",
                        model.objs[id].referent
                    ));
                    roots.set(other, target);
                    model.roots[other] = model.objs[id].referent;
                }
            }
            16 => {
                let most = if rng.below(2) == 0 {
                    usize::MAX
                } else {
                    1 + rng.below(2)
                };
                model.note(format!("drain {most}"));
                model.drain(most);
            }
            17 => {
                // `ReferenceQueue.poll`, after its drain.
                if let Some(queue) = model.roots[slot].filter(|&q| model.objs[q].kind == Kind::Node)
                {
                    model.drain(usize::MAX);
                    if let Some(taken) =
                        model.objs[queue].fields[0].filter(|&r| model.objs[r].linked)
                    {
                        model.note(format!("{other} = #{queue}.poll() = #{taken}"));
                        let next = model.objs[taken].fields[0];
                        model.set_field(queue, 0, next);
                        model.set_field(taken, 0, None);
                        model.objs[taken].linked = false;
                        roots.set(other, model.objs[taken].ptr);
                        model.roots[other] = Some(taken);
                    }
                }
            }
            _ => {
                let clearing = rng.below(4) == 0;
                let overflow = rng.below(3) == 0;
                model.note(format!("collect clearing {clearing} overflow {overflow}"));
                let before = with_gc(|s| s.collections);
                let run = || {
                    if clearing {
                        let fp = current_frame_pointer();
                        with_gc(|s| collect_clearing_soft_locked(s, fp));
                    } else {
                        collect_now();
                    }
                };
                if overflow {
                    with_gc(|s| s.mark_stack = Vec::new());
                    refusing(run);
                } else {
                    run();
                }
                let (freed, passes) = model.collect(clearing, overflow);
                assert_eq!(
                    with_gc(|s| s.collections) - before,
                    passes,
                    "the number of passes differs"
                );
                model.verify(&freed, true);
            }
        }
    }
    // Everything still pending is handed over once.
    model.drain(usize::MAX);
    assert!(jrt_reference_take_pending().is_null());
    assert!(model.pending.is_empty());
}

/// "All soft references to softly-reachable objects" are cleared together, and weak references
/// follow them; a referent is never freed while something still reaches it.
#[test]
fn random_graphs_match_the_model() {
    let cases = if cfg!(miri) { 20 } else { 3000 };
    for seed in 1..=cases {
        if let Err(panic) = std::panic::catch_unwind(|| run_case(seed, false)) {
            println!("seed {seed} fails; its operations:");
            run_case(seed, true);
            std::panic::resume_unwind(panic);
        }
    }
    if cfg!(miri) {
        return;
    }
    // The cases met what they are there to test.
    for (what, count) in [
        ("passes", &COLLECTIONS),
        ("soft references cleared", &SOFT_CLEARED),
        ("referents kept only softly", &SOFT_KEPT_SOFTLY),
        ("weak references cleared", &WEAK_CLEARED),
        ("references handed over", &HANDED_OVER),
        ("pending references dropped", &PENDING_DROPPED),
        ("pending references kept by their queue", &KEPT_BY_QUEUE),
    ] {
        let count = count.load(Ordering::Relaxed);
        println!("model: {count} {what}");
        assert!(count > 100, "too few {what}");
    }
}
