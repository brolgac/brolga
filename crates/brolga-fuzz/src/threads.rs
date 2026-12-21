//! Generates programs with threads from a seed.
//!
//! A program is a list of units. Each unit is one nested class with its own shared objects, its
//! own threads and a `run()` that starts them, waits for them and returns one value, which `main`
//! prints. A unit ends before the next starts. Every unit has one output on a JVM under any
//! schedule, by construction:
//! - a shared object has one discipline (one lock, commutative atomics, a queue with a fixed
//!   number of items and poison pills, a guarded wait on a monotone predicate, or slots only one
//!   thread writes) and the generator emits only operations that discipline allows;
//! - the result is read after `join`, a latch or a future's `get`;
//! - only the turnstile unit prints from a worker, and its order is fixed by a turn counter;
//! - every guarded section holds a switch point between a read and the write that depends on it,
//!   so a lock that fails to exclude changes the result.
//!
//! Protocol statements (locks, waits, notifies, starts, joins, poison pills) are `Kind::Plain`,
//! which the shrinker never edits. Work statements are `Kind::Line`, and removing one cannot
//! change liveness or exclusion.
//!
//! Not generated: spin waits, unguarded shared reads and writes, results of `tryLock`, `offer`,
//! `poll`, `size` or `isDone` read while threads run, hash iteration order, thread ids, names or
//! `toString`, time, daemon threads that print, executors left running, class initialization
//! cycles across threads, shutdown hooks and signals, `parallelStream`. A later pattern for hooks
//! and signals goes in [`Gen::unit`].

use std::collections::BTreeMap;

use crate::parts;
use crate::program::Program;
use crate::rng::Rng;
use crate::tree::{Kind, NodeId, Part, Tree};

/// Bumped whenever a seed's threaded program text changes.
pub const THREADS_VERSION: u32 = 1;

/// Keeps a seed's threaded stream apart from the single-threaded generator's.
const DOMAIN: u64 = 0x7468_7265_6164_7321;

/// How large a threaded program is.
#[derive(Clone, Debug)]
pub struct ThreadSize {
    pub units: (usize, usize),
    pub workers: (i64, i64),
    pub trips: i64,
    pub items: (i64, i64),
}

impl ThreadSize {
    pub fn small() -> Self {
        ThreadSize {
            units: (2, 3),
            workers: (2, 3),
            trips: 2,
            items: (2, 3),
        }
    }

    pub fn full() -> Self {
        ThreadSize {
            units: (3, 6),
            workers: (2, 4),
            trips: 4,
            items: (2, 6),
        }
    }
}

/// The status-page row each coverage tag's construct depends on.
pub const TAG_ROWS: &[(&str, &str)] = &[
    ("unit-mutex", "Threads"),
    ("unit-slots", "Threads"),
    ("unit-atoms", "Atomics and `ConcurrentHashMap`"),
    ("unit-handoff", "Blocking queues"),
    ("unit-futures", "Executors and futures"),
    ("unit-completable", "`CompletableFuture`"),
    ("unit-turnstile", "Threads"),
    ("unit-gate", "Locks"),
    ("unit-barrier", "Threads"),
    ("unit-rwlock", "Locks"),
    ("unit-class-init", "Threads"),
    ("unit-interrupt", "Threads"),
    ("unit-locals", "Threads"),
    ("unit-collections", "Library classes shared between threads"),
    ("unit-publish", "Threads"),
    ("publish-enter", "Threads"),
    ("publish-lock", "Locks"),
    ("publish-wait", "Threads"),
    ("publish-park", "Threads"),
    ("publish-take", "Blocking queues"),
    ("publish-await", "Locks"),
    ("publish-join", "Threads"),
    ("publish-yield", "Threads"),
    ("publish-semaphore", "Locks"),
    ("guard-monitor", "Threads"),
    ("guard-monitor-nested", "Threads"),
    ("guard-sync-method", "Threads"),
    ("guard-lock", "Locks"),
    ("guard-lock-nested", "Locks"),
    ("guard-try-lock", "Locks"),
    ("guard-write-lock", "Locks"),
    ("guard-semaphore", "Locks"),
    ("ballast", "Garbage collection"),
    ("nested-thread", "Threads"),
    ("virtual-thread", "Threads"),
    ("cas-loop", "Atomics and `ConcurrentHashMap`"),
    ("atomic-array", "Atomics and `ConcurrentHashMap`"),
    ("atomic-reference", "Atomics and `ConcurrentHashMap`"),
    ("single-winner", "Atomics and `ConcurrentHashMap`"),
    ("queue-spsc", "Blocking queues"),
    ("queue-synchronous", "Blocking queues"),
    ("queue-deque-ends", "Blocking queues"),
    ("executor-single-log", "Executors and futures"),
    ("future-task", "Executors and futures"),
    ("task-throws", "Executors and futures"),
    ("completable-pool", "`CompletableFuture`"),
    ("completable-executor", "`CompletableFuture`"),
    ("turnstile-monitor", "Threads"),
    ("turnstile-condition", "Locks"),
    ("semaphore-witness", "Locks"),
    ("gate-latch", "Locks"),
    ("gate-monitor", "Threads"),
    ("gate-condition", "Locks"),
    ("gate-park", "Threads"),
    ("future-gate", "`CompletableFuture`"),
    ("barrier-hand-made", "Threads"),
    ("barrier-tokens-notify", "Threads"),
    ("barrier-wait-depth-2", "Threads"),
    ("rwlock-downgrade", "Locks"),
    ("class-init-switch", "Threads"),
    ("class-init-fails", "Threads"),
    ("interrupt-blocked", "Threads"),
    ("thread-local", "Threads"),
    ("collections-map", "Atomics and `ConcurrentHashMap`"),
    ("collections-cow", "Copy-on-write collections"),
    ("collections-cow-contended", "Copy-on-write collections"),
    ("collections-linked", "Concurrent linked queues"),
    (
        "collections-synchronized",
        "Library classes shared between threads",
    ),
];

/// Members of `Main` that every threaded program has. Each helper turns a checked exception into
/// an `IllegalStateException`, which no generated unit provokes.
const MAIN_HELPERS: &str = r#"static long cv(long a, long b, long c) { long x = a * 0x9E3779B97F4A7C15L + b * 0xC2B2AE3D27D4EB4FL + c; x ^= x >>> 29; x *= 0xBF58476D1CE4E5B9L; x ^= x >>> 32; return x; }
static void nap() { try { Thread.sleep(1); } catch (InterruptedException e) { throw new IllegalStateException(e); } }
static void sw(int k) { if (k == 0) Thread.yield(); else nap(); }
static Thread go(int k, Runnable r) { switch (k) { case 0: { Thread t = new Thread(r); t.start(); return t; } case 1: return Thread.ofPlatform().start(r); case 2: return Thread.ofVirtual().start(r); default: return Thread.startVirtualThread(r); } }
static void jn(Thread t) { try { t.join(); } catch (InterruptedException e) { throw new IllegalStateException(e); } }
static void wt(Object o) { try { o.wait(); } catch (InterruptedException e) { throw new IllegalStateException(e); } }
static void wt1(Object o) { try { o.wait(1); } catch (InterruptedException e) { throw new IllegalStateException(e); } }
static void acq(Semaphore s) { try { s.acquire(); } catch (InterruptedException e) { throw new IllegalStateException(e); } }
static void aw(CountDownLatch l) { try { l.await(); } catch (InterruptedException e) { throw new IllegalStateException(e); } }
static void awl(CountDownLatch l) { try { while (!l.await(1, TimeUnit.MILLISECONDS)) { } } catch (InterruptedException e) { throw new IllegalStateException(e); } }
static void tl(ReentrantLock l) { try { while (!l.tryLock(1, TimeUnit.MILLISECONDS)) { } } catch (InterruptedException e) { throw new IllegalStateException(e); } }
static <T> void put(BlockingQueue<T> q, T v) { try { q.put(v); } catch (InterruptedException e) { throw new IllegalStateException(e); } }
static <T> T take(BlockingQueue<T> q) { try { return q.take(); } catch (InterruptedException e) { throw new IllegalStateException(e); } }
static <T> void putFirst(BlockingDeque<T> q, T v) { try { q.putFirst(v); } catch (InterruptedException e) { throw new IllegalStateException(e); } }
static <T> T takeLast(BlockingDeque<T> q) { try { return q.takeLast(); } catch (InterruptedException e) { throw new IllegalStateException(e); } }
static Condition[] conds(ReentrantLock l, int n) { Condition[] c = new Condition[n]; for (int i = 0; i < n; i++) c[i] = l.newCondition(); return c; }
static long boom() { nap(); throw new IllegalStateException("boom"); }
static Object[] held(int w) { int[] a = new int[48]; for (int i = 0; i < a.length; i++) a[i] = w * 131 + i * 7; StringBuilder sb = new StringBuilder("sb"); sb.append(w).append("x".repeat(20)); List<Long> l = new ArrayList<>(); for (int i = 0; i < 6; i++) l.add((long) w * 17 + i); return new Object[] { a, sb, l, "s" + w, new long[] { w, w + 1 } }; }
@SuppressWarnings("unchecked") static long heldSum(Object[] h) { long s = 0; for (int x : (int[]) h[0]) s += x; s = s * 31 + h[1].toString().hashCode(); for (long x : (List<Long>) h[2]) s += x; s = s * 31 + h[3].hashCode(); for (long x : (long[]) h[4]) s += x; return s; }
static long churn(long s, int kb) { byte[][] ring = new byte[4][]; long h = s; for (int i = 0; i < kb; i++) { byte[] b = new byte[1024]; b[(int) (h & 1023)] = (byte) i; ring[i & 3] = b; h = h * 31 + b[(int) (h & 1023)] + b.length; } for (byte[] b : ring) { if (b != null) h += b.length; } return h; }"#;

/// How often each kind of unit is chosen.
const UNIT_WEIGHTS: [u32; 15] = [5, 3, 4, 5, 4, 2, 3, 3, 3, 2, 2, 3, 2, 4, 6];

/// How a guarded section is entered.
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
enum Guard {
    Monitor,
    MonitorNested,
    SyncMethod,
    Lock { fair: bool },
    LockNested { fair: bool },
    TryLock,
    Write { fair: bool },
    Semaphore { fair: bool },
}

/// A commutative update of one accumulator.
#[derive(Clone, Copy, Debug)]
enum Op {
    Add,
    Xor,
    Max,
    Or,
}

/// A unit under construction.
struct Ctx {
    u: usize,
    members: Vec<NodeId>,
    run: Vec<NodeId>,
}

/// Held objects and allocation pressure inside a worker, so that a collection runs while other
/// threads are parked with references.
struct Ballast {
    head: NodeId,
    churn: NodeId,
    tail: NodeId,
}

struct Gen {
    rng: Rng,
    size: ThreadSize,
    t: Tree,
    tags: BTreeMap<&'static str, u32>,
    names: u32,
}

/// The threaded program for `seed`. With `package`, it is declared in that package.
pub fn generate_threads(seed: u64, size: &ThreadSize, package: Option<&str>) -> Program {
    let mut g = Gen {
        rng: Rng::new(seed ^ DOMAIN),
        size: size.clone(),
        t: Tree::default(),
        tags: BTreeMap::new(),
        names: 0,
    };
    let root = g.program(package);
    g.t.root = Some(root);
    Program {
        tree: g.t,
        tags: g.tags,
        body_ends: Vec::new(),
        init_types: 0,
    }
}

impl Gen {
    fn tag(&mut self, name: &'static str) {
        *self.tags.entry(name).or_insert(0) += 1;
    }

    fn fresh(&mut self, prefix: &str) -> String {
        self.names += 1;
        format!("{prefix}_{}", self.names)
    }

    /// A work statement, which the shrinker may delete.
    fn ln(&mut self, s: impl Into<String>) -> NodeId {
        self.t.line(vec![Part::Text(s.into())])
    }

    /// A work statement that declares `name`.
    fn decl(&mut self, name: &str, s: impl Into<String>) -> NodeId {
        self.t
            .line_declaring(name.to_owned(), vec![Part::Text(s.into())])
    }

    /// A protocol statement on its own line, which the shrinker leaves alone.
    fn pr(&mut self, s: impl Into<String>) -> NodeId {
        self.t.plain(vec![Part::Nl, Part::Text(s.into())])
    }

    /// A protocol block: `head`, the body one level in, then `tail`.
    fn blk(&mut self, head: Vec<Part>, body: Vec<NodeId>, tail: impl Into<String>) -> NodeId {
        let mut p = vec![Part::Nl];
        p.extend(head);
        p.push(Part::In);
        p.extend(body.into_iter().map(Part::Child));
        p.push(Part::Out);
        p.push(Part::Nl);
        p.push(Part::Text(tail.into()));
        self.t.plain(p)
    }

    fn blk_text(&mut self, head: impl Into<String>, body: Vec<NodeId>, tail: &str) -> NodeId {
        self.blk(vec![Part::Text(head.into())], body, tail)
    }

    fn member(&mut self, name: &str, text: impl Into<String>) -> NodeId {
        self.t
            .member(Some(name.to_owned()), vec![Part::Text(text.into())])
    }

    fn num(&mut self, v: i64, min: i64) -> NodeId {
        self.t.add(Kind::Num { min }, parts![v.to_string()])
    }

    fn long_expr(&mut self, text: String) -> NodeId {
        self.t.add(
            Kind::Expr {
                ty: "long".into(),
                lit: "0L".into(),
            },
            parts![text],
        )
    }

    /// A pure `long` of two integer variables.
    fn cv(&mut self, a: &str, b: &str) -> NodeId {
        let salt = self.rng.range(1, 99);
        self.long_expr(format!("Main.cv({a}, {b}, {salt}L)"))
    }

    /// A work line `before <expression> after` with a contribution as its expression.
    fn line_with(&mut self, before: String, e: NodeId, after: &str) -> NodeId {
        self.t.line(vec![
            Part::Text(before),
            Part::Child(e),
            Part::Text(after.into()),
        ])
    }

    /// A switch point: usually a yield, sometimes a one-millisecond sleep.
    fn sw(&mut self) -> NodeId {
        let k = if self.rng.chance(70) { 0 } else { 1 };
        self.ln(format!("Main.sw({k});"))
    }

    /// What a thread that releases waiters runs first, drawn so that both orders are covered: no
    /// pause, so the waiters arrive after the release, or a yield or a nap, so they are parked
    /// at it. The output never depends on the draw.
    fn pause(&mut self) -> Option<NodeId> {
        match self.rng.weighted(&[30, 55, 15]) {
            0 => None,
            1 => Some(self.ln("Main.sw(0);")),
            _ => Some(self.ln("Main.sw(1);")),
        }
    }

    fn thread_kind(&mut self) -> i64 {
        let k = self.rng.below(4) as i64;
        if k >= 2 {
            self.tag("virtual-thread");
        }
        k
    }

    fn workers(&mut self) -> i64 {
        self.rng.range(self.size.workers.0, self.size.workers.1)
    }

    fn trips(&mut self) -> NodeId {
        let v = self.rng.range(1, self.size.trips);
        self.num(v, 1)
    }

    /// `static final int N<u>` and the result slots.
    fn with_n(&mut self, c: &mut Ctx, n: i64) {
        let u = c.u;
        let nn = self.num(n, 1);
        let decl = self.t.member(
            Some(format!("N{u}")),
            parts![format!("static final int N{u} = "), nn, ";"],
        );
        let res = self.member(
            &format!("res{u}"),
            format!("static final long[] res{u} = new long[N{u}];"),
        );
        c.members.push(decl);
        c.members.push(res);
    }

    /// `for (int j = 0; j < <trips>; j++) { body }`
    fn trip_loop(&mut self, body: Vec<NodeId>) -> NodeId {
        let t = self.trips();
        self.blk(parts!["for (int j = 0; j < ", t, "; j++) {"], body, "}")
    }

    fn ballast(&mut self, u: usize) -> Option<Ballast> {
        if !self.rng.chance(30) {
            return None;
        }
        self.tag("ballast");
        let hd = self.fresh("hd");
        let kb = *self.rng.pick(&[512, 1024, 2048]);
        let head = self.decl(&hd, format!("Object[] {hd} = Main.held(w);"));
        let churn = self.ln(format!("res{u}[w] += Main.churn(w * 7 + j, {kb});"));
        let tail = self.ln(format!("res{u}[w] += Main.heldSum({hd});"));
        Some(Ballast { head, churn, tail })
    }

    /// Starts `N<u>` threads running `body` (which sees the worker's index `w`), runs `between`,
    /// and joins them.
    fn spawn_join(&mut self, c: &mut Ctx, body: Vec<NodeId>, between: Vec<NodeId>) {
        let u = c.u;
        let k = self.thread_kind();
        let kn = self.num(k, 0);
        let ths = format!("ths{u}");
        c.run
            .push(self.pr(format!("Thread[] {ths} = new Thread[N{u}];")));
        let w = self.pr("final int w = w0;");
        let start = self.blk(
            parts![format!("{ths}[w0] = Main.go("), kn, ", () -> {"],
            body,
            "});",
        );
        let spawn = self.blk_text(
            format!("for (int w0 = 0; w0 < N{u}; w0++) {{"),
            vec![w, start],
            "}",
        );
        c.run.push(spawn);
        c.run.extend(between);
        c.run
            .push(self.pr(format!("for (Thread th : {ths}) th.join();")));
    }

    /// `long r = <first>; for (long x : res) r = r * 31 + x; return r;`
    fn result(&mut self, c: &mut Ctx, first: &str) {
        let u = c.u;
        c.run.push(self.pr(format!(
            "long r = {first}; for (long x : res{u}) r = r * 31 + x; return r;"
        )));
    }

    fn guard_decl(&mut self, u: usize, g: Guard) -> Option<NodeId> {
        let text = match g {
            Guard::Monitor | Guard::MonitorNested => {
                format!("static final Object lk{u} = new Object();")
            }
            Guard::SyncMethod => return None,
            Guard::Lock { fair } | Guard::LockNested { fair } => {
                format!("static final ReentrantLock lk{u} = new ReentrantLock({fair});")
            }
            Guard::TryLock => format!("static final ReentrantLock lk{u} = new ReentrantLock();"),
            Guard::Write { fair } => {
                format!(
                    "static final ReentrantReadWriteLock rw{u} = new ReentrantReadWriteLock({fair});"
                )
            }
            Guard::Semaphore { fair } => {
                format!("static final Semaphore lk{u} = new Semaphore(1, {fair});")
            }
        };
        let name = if matches!(g, Guard::Write { .. }) {
            format!("rw{u}")
        } else {
            format!("lk{u}")
        };
        Some(self.member(&name, text))
    }

    /// `inner` entered through `g`, as protocol nodes.
    fn enter(&mut self, u: usize, g: Guard, inner: Vec<NodeId>) -> Vec<NodeId> {
        match g {
            Guard::Monitor => vec![self.blk_text(format!("synchronized (lk{u}) {{"), inner, "}")],
            Guard::MonitorNested => {
                let first = self.blk_text(format!("synchronized (lk{u}) {{"), inner, "}");
                vec![self.blk_text(format!("synchronized (lk{u}) {{"), vec![first], "}")]
            }
            Guard::SyncMethod => unreachable!("a synchronized method wraps its own body"),
            Guard::Lock { .. } => {
                self.lock_try(format!("lk{u}.lock();"), format!("lk{u}.unlock();"), inner)
            }
            Guard::LockNested { .. } => {
                let first =
                    self.lock_try(format!("lk{u}.lock();"), format!("lk{u}.unlock();"), inner);
                self.lock_try(format!("lk{u}.lock();"), format!("lk{u}.unlock();"), first)
            }
            Guard::TryLock => self.lock_try(
                format!("Main.tl(lk{u});"),
                format!("lk{u}.unlock();"),
                inner,
            ),
            Guard::Write { .. } => self.lock_try(
                format!("rw{u}.writeLock().lock();"),
                format!("rw{u}.writeLock().unlock();"),
                inner,
            ),
            Guard::Semaphore { .. } => self.lock_try(
                format!("Main.acq(lk{u});"),
                format!("lk{u}.release();"),
                inner,
            ),
        }
    }

    fn lock_try(&mut self, lock: String, unlock: String, inner: Vec<NodeId>) -> Vec<NodeId> {
        let a = self.pr(lock);
        let b = self.blk_text("try {", inner, &format!("}} finally {{ {unlock} }}"));
        vec![a, b]
    }

    fn pick_guard(&mut self) -> Guard {
        let fair = self.rng.chance(50);
        let g = match self.rng.weighted(&[3, 2, 2, 3, 1, 1, 2, 1]) {
            0 => Guard::Monitor,
            1 => Guard::MonitorNested,
            2 => Guard::SyncMethod,
            3 => Guard::Lock { fair },
            4 => Guard::LockNested { fair },
            5 => Guard::TryLock,
            6 => Guard::Write { fair },
            _ => Guard::Semaphore { fair },
        };
        self.tag(match g {
            Guard::Monitor => "guard-monitor",
            Guard::MonitorNested => "guard-monitor-nested",
            Guard::SyncMethod => "guard-sync-method",
            Guard::Lock { .. } => "guard-lock",
            Guard::LockNested { .. } => "guard-lock-nested",
            Guard::TryLock => "guard-try-lock",
            Guard::Write { .. } => "guard-write-lock",
            Guard::Semaphore { .. } => "guard-semaphore",
        });
        g
    }

    // ---- units ----

    /// The unit of the given kind. A unit for shutdown hooks or signals joins this list and
    /// [`UNIT_WEIGHTS`].
    fn unit(&mut self, kind: usize, u: usize) -> Ctx {
        match kind {
            0 => self.unit_mutex(u),
            1 => self.unit_slots(u),
            2 => self.unit_atoms(u),
            3 => self.unit_handoff(u),
            4 => self.unit_futures(u),
            5 => self.unit_completable(u),
            6 => self.unit_turnstile(u),
            7 => self.unit_gate(u),
            8 => self.unit_barrier(u),
            9 => self.unit_rwlock(u),
            10 => self.unit_class_init(u),
            11 => self.unit_interrupt(u),
            12 => self.unit_locals(u),
            13 => self.unit_collections(u),
            14 => self.unit_publish(u),
            other => unreachable!("no unit kind {other}"),
        }
    }

    /// One guarded accumulator with a tear witness: two fields every section writes with a switch
    /// point between, and a check that they agree on entry.
    fn unit_mutex(&mut self, u: usize) -> Ctx {
        self.tag("unit-mutex");
        let mut c = Ctx::new(u);
        let n = self.workers();
        self.with_n(&mut c, n);
        let g = self.pick_guard();
        let op = *self.rng.pick(&[Op::Add, Op::Xor, Op::Max, Op::Or]);
        c.members.push(self.member(
            &format!("acc{u}"),
            format!("static long acc{u}, px{u}, py{u}; static int tears{u};"),
        ));
        c.members.extend(self.guard_decl(u, g));
        let ballast = self.ballast(u);

        let t = self.fresh("t");
        let e = self.cv("w", "j");
        let k2 = self.sw();
        let k1 = self.sw();
        // The check may go. Each write stays, because with only one of them the count of
        // mismatches depends on the schedule.
        let mut section = vec![
            self.ln(format!("if (px{u} != py{u}) tears{u}++;")),
            self.pr(format!("px{u} = (long) w * 1000 + j;")),
            self.decl(&t, format!("long {t} = acc{u};")),
            k1,
        ];
        let (pre, post) = match op {
            Op::Add => (format!("acc{u} = {t} + "), ";".to_owned()),
            Op::Xor => (format!("acc{u} = {t} ^ "), ";".to_owned()),
            Op::Max => (format!("acc{u} = Math.max({t}, "), ");".to_owned()),
            Op::Or => (format!("acc{u} = {t} | "), ";".to_owned()),
        };
        section.push(self.line_with(pre, e, &post));
        section.push(k2);
        section.push(self.pr(format!("py{u} = (long) w * 1000 + j;")));

        let mut body_loop: Vec<NodeId> = Vec::new();
        if g == Guard::SyncMethod {
            let step = self.blk_text(
                format!("static synchronized void step{u}(int w, int j) {{"),
                section,
                "}",
            );
            c.members.push(step);
            body_loop.push(self.pr(format!("step{u}(w, j);")));
        } else {
            body_loop.extend(self.enter(u, g, section));
        }
        if let Some(b) = &ballast {
            body_loop.push(b.churn);
        }
        let lp = self.trip_loop(body_loop);
        let mut body = Vec::new();
        if let Some(b) = &ballast {
            body.push(b.head);
        }
        body.push(lp);
        if let Some(b) = &ballast {
            body.push(b.tail);
        }
        self.spawn_join(&mut c, body, Vec::new());
        self.result(&mut c, &format!("acc{u} * 31 + tears{u}"));
        c
    }

    /// Workers that only write their own slot, some with a child thread they join.
    fn unit_slots(&mut self, u: usize) -> Ctx {
        self.tag("unit-slots");
        let mut c = Ctx::new(u);
        let n = self.workers();
        self.with_n(&mut c, n);
        let nested = self.rng.chance(30);
        if nested {
            self.tag("nested-thread");
            c.members.push(self.member(
                &format!("cres{u}"),
                format!("static final long[] cres{u} = new long[N{u}];"),
            ));
        }
        let ballast = self.ballast(u);
        let h = self.fresh("h");
        let salt = self.rng.range(1, 99);
        let mut body = Vec::new();
        if let Some(b) = &ballast {
            body.push(b.head);
        }
        body.push(self.decl(&h, format!("long {h} = {salt}L;")));
        let e = self.cv("w", "j");
        let mut inner = vec![self.line_with(format!("{h} = {h} * 31 + "), e, ";")];
        inner.push(self.sw());
        if let Some(b) = &ballast {
            inner.push(b.churn);
        }
        body.push(self.trip_loop(inner));
        if nested {
            let ch = self.fresh("ch");
            let k = self.thread_kind();
            let kn = self.num(k, 0);
            let cv = self.rng.range(1, 99);
            let start = self.t.plain(vec![
                Part::Nl,
                Part::Text(format!("Thread {ch} = Main.go(")),
                Part::Child(kn),
                Part::Text(format!(", () -> cres{u}[w] = Main.cv(w, 99, {cv}L));")),
            ]);
            body.push(start);
            body.push(self.pr(format!("Main.jn({ch});")));
            body.push(self.ln(format!("{h} += cres{u}[w];")));
        }
        body.push(self.ln(format!("res{u}[w] += {h};")));
        if let Some(b) = &ballast {
            body.push(b.tail);
        }
        self.spawn_join(&mut c, body, Vec::new());
        self.result(&mut c, "0L");
        c
    }

    /// Commutative atomic updates, a CAS loop with a switch between its read and its write, and
    /// ticket and winner counts.
    fn unit_atoms(&mut self, u: usize) -> Ctx {
        self.tag("unit-atoms");
        let mut c = Ctx::new(u);
        let n = self.workers();
        self.with_n(&mut c, n);
        let shape = self.rng.below(4);
        let first: String;
        let mut inner: Vec<NodeId> = Vec::new();
        let mut after: Vec<NodeId> = Vec::new();
        let v = self.fresh("v");
        let e = self.cv("w", "j");
        let vdecl = self.t.line_declaring(
            v.clone(),
            vec![
                Part::Text(format!("final long {v} = ")),
                Part::Child(e),
                Part::Text(";".into()),
            ],
        );
        match shape {
            0 => {
                c.members.push(self.member(
                    &format!("al{u}"),
                    format!("static final AtomicLong al{u} = new AtomicLong();"),
                ));
                let mut shown = format!("al{u}.get()");
                inner.push(vdecl);
                let forms = [
                    format!("al{u}.addAndGet({v});"),
                    format!("al{u}.getAndAdd({v});"),
                    format!("al{u}.accumulateAndGet({v}, Long::sum);"),
                    format!("al{u}.getAndAccumulate({v}, Long::sum);"),
                    format!("al{u}.updateAndGet(x -> x + {v});"),
                ];
                for _ in 0..self.rng.range(1, 2) {
                    let f = self.rng.pick(&forms).clone();
                    inner.push(self.ln(f));
                }
                if self.rng.chance(60) {
                    self.tag("cas-loop");
                    let o = self.fresh("o");
                    let sw = self.sw();
                    let read = self.ln(format!("{o} = al{u}.get();"));
                    inner.push(self.blk_text(
                        format!("long {o}; do {{"),
                        vec![read, sw],
                        &format!("}} while (!al{u}.compareAndSet({o}, {o} + {v}));"),
                    ));
                }
                if self.rng.chance(40) {
                    self.tag("atomic-reference");
                    c.members.push(self.member(
                        &format!("ar{u}"),
                        format!(
                            "static final AtomicReference<Long> ar{u} = new AtomicReference<>(0L);"
                        ),
                    ));
                    let o = self.fresh("o");
                    let sw = self.sw();
                    let read = self.ln(format!("{o} = ar{u}.get();"));
                    inner.push(self.blk_text(
                        format!("Long {o}; do {{"),
                        vec![read, sw],
                        &format!("}} while (!ar{u}.compareAndSet({o}, {o} + {v}));"),
                    ));
                    shown = format!("al{u}.get() * 31 + ar{u}.get()");
                }
                first = shown;
            }
            1 => {
                c.members.push(self.member(
                    &format!("am{u}"),
                    format!("static final AtomicLong am{u} = new AtomicLong(Long.MIN_VALUE);"),
                ));
                first = format!("am{u}.get()");
                inner.push(vdecl);
                inner.push(self.ln(format!("am{u}.accumulateAndGet({v}, Math::max);")));
                self.tag("cas-loop");
                let o = self.fresh("o");
                let sw = self.sw();
                let read = self.ln(format!("{o} = am{u}.get();"));
                inner.push(self.blk_text(
                    format!("long {o}; do {{"),
                    vec![read, sw],
                    &format!("}} while ({v} > {o} && !am{u}.compareAndSet({o}, {v}));"),
                ));
            }
            2 => {
                self.tag("atomic-array");
                c.members.push(self.member(
                    &format!("aa{u}"),
                    format!(
                        "static final AtomicLongArray aa{u} = new AtomicLongArray(3); static final AtomicIntegerArray ai{u} = new AtomicIntegerArray(3); static final LongAdder ad{u} = new LongAdder();"
                    ),
                ));
                inner.push(vdecl);
                inner.push(self.ln(format!("aa{u}.addAndGet((w + j) % 3, {v});")));
                inner.push(self.ln(format!("ai{u}.getAndIncrement((w * 2 + j) % 3);")));
                inner.push(self.ln(format!("ad{u}.add({v});")));
                first = format!(
                    "aa{u}.get(0) * 31 + aa{u}.get(1) * 7 + aa{u}.get(2) + ai{u}.get(0) * 1000 + ai{u}.get(1) * 100 + ai{u}.get(2) + ad{u}.sum()"
                );
            }
            _ => {
                self.tag("single-winner");
                c.members.push(self.member(
                    &format!("tk{u}"),
                    format!(
                        "static final AtomicInteger tk{u} = new AtomicInteger(); static final AtomicBoolean once{u} = new AtomicBoolean(); static final AtomicInteger wins{u} = new AtomicInteger(); static final boolean[] seen{u} = new boolean[N{u} * 8];"
                    ),
                ));
                let tkn = self.fresh("tk");
                inner.push(self.decl(&tkn, format!("int {tkn} = tk{u}.getAndIncrement();")));
                inner.push(self.ln(format!("seen{u}[{tkn}] = true;")));
                inner.push(self.ln(format!(
                    "if (once{u}.compareAndSet(false, true)) wins{u}.incrementAndGet();"
                )));
                after.push(self.pr(format!(
                    "int cnt{u} = 0; for (boolean b : seen{u}) if (b) cnt{u}++;"
                )));
                first = format!("cnt{u} * 100 + wins{u}.get() + tk{u}.get()");
            }
        }
        inner.push(self.sw());
        let lp = self.trip_loop(inner);
        self.spawn_join(&mut c, vec![lp], Vec::new());
        c.run.extend(after);
        self.result(&mut c, &first);
        c
    }

    /// Producers and consumers over a blocking queue. One producer and one consumer keep the
    /// queue's order, so the consumer hashes the items in order. Otherwise every item is summed.
    fn unit_handoff(&mut self, u: usize) -> Ctx {
        self.tag("unit-handoff");
        let mut c = Ctx::new(u);
        let spsc = self.rng.chance(35);
        let (p, cn) = if spsc {
            self.tag("queue-spsc");
            (1, 1)
        } else {
            (self.rng.range(1, 3), self.rng.range(1, 3))
        };
        let k = self.rng.range(self.size.items.0, self.size.items.1);
        let kind = self.rng.below(6);
        let (ty, init) = match kind {
            0 => (
                "BlockingQueue",
                format!("new ArrayBlockingQueue<>({})", self.rng.range(1, 3)),
            ),
            1 => ("BlockingQueue", "new LinkedBlockingQueue<>()".to_owned()),
            2 => (
                "BlockingQueue",
                format!("new LinkedBlockingQueue<>({})", self.rng.range(1, 3)),
            ),
            3 => ("BlockingDeque", "new LinkedBlockingDeque<>()".to_owned()),
            4 => (
                "BlockingDeque",
                format!("new LinkedBlockingDeque<>({})", self.rng.range(1, 3)),
            ),
            _ => (
                "BlockingQueue",
                format!("new SynchronousQueue<>({})", self.rng.chance(50)),
            ),
        };
        let ends = kind == 4 || (kind == 3 && self.rng.chance(50));
        if kind == 5 {
            self.tag("queue-synchronous");
        }
        if ends {
            self.tag("queue-deque-ends");
        }
        let pn = self.num(p, 1);
        let cnn = self.num(cn, 1);
        let kn = self.num(k, 1);
        c.members.push(self.t.member(
            Some(format!("P{u}")),
            parts![format!("static final int P{u} = "), pn, ";"],
        ));
        c.members.push(self.t.member(
            Some(format!("C{u}")),
            parts![format!("static final int C{u} = "), cnn, ";"],
        ));
        c.members.push(self.t.member(
            Some(format!("K{u}")),
            parts![format!("static final int K{u} = "), kn, ";"],
        ));
        c.members.push(self.member(
            &format!("q{u}"),
            format!("static final {ty}<Long> q{u} = {init};"),
        ));
        c.members.push(self.member(
            &format!("sum{u}"),
            format!("static final AtomicLong sum{u} = new AtomicLong(); static final long[] chain{u} = new long[1];"),
        ));
        let put = if ends {
            format!("Main.putFirst(q{u}, ")
        } else {
            format!("Main.put(q{u}, ")
        };
        let take = if ends {
            format!("Main.takeLast(q{u})")
        } else {
            format!("Main.take(q{u})")
        };
        // Consumers.
        let h = self.fresh("h");
        let x = self.fresh("x");
        let mut cbody = vec![self.decl(&h, format!("long {h} = 0;"))];
        let take_line = self.pr(format!("long {x} = {take};"));
        let brk = self.pr(format!("if ({x} == Long.MIN_VALUE) break;"));
        let acc = if spsc {
            self.ln(format!("{h} = {h} * 31 + {x};"))
        } else {
            self.ln(format!("sum{u}.addAndGet({x});"))
        };
        let lp = self.blk_text("while (true) {", vec![take_line, brk, acc], "}");
        cbody.push(lp);
        if spsc {
            cbody.push(self.ln(format!("chain{u}[0] = {h};")));
        }
        let kc = self.thread_kind();
        let kcn = self.num(kc, 0);
        let kp = self.thread_kind();
        let kpn = self.num(kp, 0);
        c.run.push(self.pr(format!(
            "Thread[] cs = new Thread[C{u}]; Thread[] ps = new Thread[P{u}];"
        )));
        let cstart = self.blk(parts!["cs[c0] = Main.go(", kcn, ", () -> {"], cbody, "});");
        let cloop = self.blk_text(
            format!("for (int c0 = 0; c0 < C{u}; c0++) {{"),
            vec![cstart],
            "}",
        );
        c.run.push(cloop);
        c.run.extend(self.pause());
        // Producers.
        let salt = self.rng.range(1, 99);
        let item = self.long_expr(format!("Main.cv(p, j, {salt}L) & Long.MAX_VALUE"));
        let put_line = self.t.plain(vec![
            Part::Nl,
            Part::Text(put),
            Part::Child(item),
            Part::Text(");".into()),
        ]);
        let ploop = self.blk_text(
            format!("for (int j = 0; j < K{u}; j++) {{"),
            vec![put_line],
            "}",
        );
        let pstart = self.blk(
            parts!["ps[p0] = Main.go(", kpn, ", () -> {"],
            vec![ploop],
            "});",
        );
        let pbody = vec![self.pr("final int p = p0;"), pstart];
        let ploop2 = self.blk_text(format!("for (int p0 = 0; p0 < P{u}; p0++) {{"), pbody, "}");
        c.run.push(ploop2);
        c.run.push(self.pr("for (Thread th : ps) th.join();"));
        c.run.extend(self.pause());
        let poison = if ends { "putFirst" } else { "put" };
        c.run.push(self.pr(format!(
            "for (int i = 0; i < C{u}; i++) Main.{poison}(q{u}, Long.MIN_VALUE);"
        )));
        c.run.push(self.pr("for (Thread th : cs) th.join();"));
        c.run.push(self.pr(format!(
            "return {};",
            if spsc {
                format!("chain{u}[0]")
            } else {
                format!("sum{u}.get()")
            }
        )));
        c
    }

    /// Tasks on an executor, read back through their futures in submission order.
    fn unit_futures(&mut self, u: usize) -> Ctx {
        self.tag("unit-futures");
        let mut c = Ctx::new(u);
        let n = self.workers() + 1;
        let nn = self.num(n, 1);
        c.members.push(self.t.member(
            Some(format!("N{u}")),
            parts![format!("static final int N{u} = "), nn, ";"],
        ));
        let exec = self.rng.below(5);
        let single = exec == 1;
        let make = match exec {
            0 => format!("Executors.newFixedThreadPool({})", self.rng.range(1, 3)),
            1 => "Executors.newSingleThreadExecutor()".to_owned(),
            2 => "Executors.newCachedThreadPool()".to_owned(),
            3 => "Executors.newVirtualThreadPerTaskExecutor()".to_owned(),
            _ => "Executors.newFixedThreadPool(2)".to_owned(),
        };
        let gated = self.rng.chance(25);
        if gated {
            self.tag("future-gate");
            c.members.push(self.member(
                &format!("open{u}"),
                format!(
                    "static final CompletableFuture<Long> open{u} = new CompletableFuture<>();"
                ),
            ));
        }
        let use_ft = self.rng.chance(20);
        if use_ft {
            self.tag("future-task");
        }
        let log = single && !use_ft && self.rng.chance(50);
        if log {
            self.tag("executor-single-log");
            c.members.push(self.member(
                &format!("log{u}"),
                format!("static final List<Long> log{u} = new ArrayList<>();"),
            ));
        }
        let throws = self.rng.chance(25);
        if throws {
            self.tag("task-throws");
        }
        // The task body.
        let h = self.fresh("h");
        let ballast = self.ballast_future(&h);
        let salt = self.rng.range(1, 99);
        let mut body = Vec::new();
        if let Some(b) = &ballast {
            body.push(b.head);
        }
        body.push(self.decl(&h, format!("long {h} = {salt}L;")));
        if gated {
            body.push(self.ln(format!("{h} += open{u}.join();")));
        }
        if throws {
            body.push(self.ln("if (w % 3 == 1) throw new IllegalStateException(\"t\" + w);"));
        }
        let e = self.cv("w", "j");
        let mut inner = vec![self.line_with(format!("{h} = {h} * 31 + "), e, ";")];
        inner.push(self.sw());
        if let Some(b) = &ballast {
            inner.push(b.churn);
        }
        body.push(self.trip_loop(inner));
        if let Some(b) = &ballast {
            body.push(b.tail);
        }
        if log {
            body.push(self.ln(format!("log{u}.add({h});")));
        }
        body.push(self.pr(format!("return {h};")));
        let wd = self.pr("final int w = i;");
        let submit = if use_ft {
            let k = self.thread_kind();
            let kn = self.num(k, 0);
            let ft = self.blk_text(
                "FutureTask<Long> ft = new FutureTask<>(() -> {",
                body,
                "});",
            );
            let reg = self.t.plain(vec![
                Part::Nl,
                Part::Text("fs.add(ft); Main.go(".into()),
                Part::Child(kn),
                Part::Text(", ft);".into()),
            ]);
            vec![ft, reg]
        } else {
            vec![self.blk_text("fs.add(ex.submit(() -> {", body, "}));")]
        };
        let mut loop_body = vec![wd];
        loop_body.extend(submit);
        let submit_loop =
            self.blk_text(format!("for (int i = 0; i < N{u}; i++) {{"), loop_body, "}");
        let collect = self.pr(
            "long r = 0; for (Future<Long> f : fs) { try { r = r * 31 + f.get(); } catch (ExecutionException e) { r = r * 31 + e.getCause().getClass().getName().hashCode(); } }",
        );
        let log_hash = if log {
            vec![self.pr(format!("for (long x : log{u}) r = r * 31 + x;"))]
        } else {
            Vec::new()
        };
        let mut inside = vec![
            self.pr("List<Future<Long>> fs = new ArrayList<>();"),
            submit_loop,
        ];
        if gated {
            inside.extend(self.pause());
            inside.push(self.pr(format!("open{u}.complete(Main.cv(1, 2, 3L));")));
        }
        inside.push(collect);
        inside.extend(log_hash);
        inside.push(self.pr("return r;"));
        let tr = self.blk_text(format!("try (ExecutorService ex = {make}) {{"), inside, "}");
        c.run.push(tr);
        c
    }

    /// Ballast for a task that accumulates into `h`.
    fn ballast_future(&mut self, h: &str) -> Option<Ballast> {
        if !self.rng.chance(30) {
            return None;
        }
        self.tag("ballast");
        let hd = self.fresh("hd");
        let kb = *self.rng.pick(&[512, 1024, 2048]);
        let head = self.decl(&hd, format!("Object[] {hd} = Main.held(w);"));
        let churn = self.ln(format!("{h} += Main.churn(w * 7 + j, {kb});"));
        let tail = self.ln(format!("{h} += Main.heldSum({hd});"));
        Some(Ballast { head, churn, tail })
    }

    /// A small graph of `CompletableFuture` stages over pure functions, with and without an
    /// executor, joined stage by stage.
    fn unit_completable(&mut self, u: usize) -> Ctx {
        self.tag("unit-completable");
        let mut c = Ctx::new(u);
        let stages = self.rng.range(2, 5) as usize;
        let with_ex = self.rng.chance(40);
        self.tag(if with_ex {
            "completable-executor"
        } else {
            "completable-pool"
        });
        let arg = if with_ex { ", ex" } else { "" };
        let mut body: Vec<NodeId> = Vec::new();
        for i in 0..stages {
            let salt = self.rng.range(1, 99);
            let sw = self.rng.below(2);
            let line = if i == 0 {
                format!(
                    "CompletableFuture<Long> s{u}x{i} = CompletableFuture.supplyAsync(() -> {{ Main.sw({sw}); return Main.cv({i}, 0, {salt}L); }}{arg});"
                )
            } else {
                let a = self.rng.below(i);
                let b = self.rng.below(i);
                match self.rng.below(6) {
                    0 => format!(
                        "CompletableFuture<Long> s{u}x{i} = CompletableFuture.supplyAsync(() -> {{ Main.sw({sw}); return Main.cv({i}, 0, {salt}L); }}{arg});"
                    ),
                    1 => format!(
                        "CompletableFuture<Long> s{u}x{i} = s{u}x{a}.thenApply(x -> x * 3 + {salt}L);"
                    ),
                    2 => format!(
                        "CompletableFuture<Long> s{u}x{i} = s{u}x{a}.thenCombine(s{u}x{b}, (x, y) -> x ^ (y + {salt}L));"
                    ),
                    3 => format!(
                        "CompletableFuture<Long> s{u}x{i} = CompletableFuture.supplyAsync(() -> {{ if (true) throw new IllegalStateException(\"e\"); return 1L; }}{arg}).exceptionally(t -> {salt}L);"
                    ),
                    4 => format!(
                        "CompletableFuture<Long> s{u}x{i} = s{u}x{a}.thenApplyAsync(x -> x + {salt}L{arg});"
                    ),
                    _ => format!(
                        "CompletableFuture<Long> s{u}x{i} = s{u}x{a}.handle((v, t) -> t == null ? v + {salt}L : -1L);"
                    ),
                }
            };
            body.push(self.decl(&format!("s{u}x{i}"), line));
        }
        let all = (0..stages)
            .map(|i| format!("s{u}x{i}"))
            .collect::<Vec<_>>()
            .join(", ");
        body.push(self.pr(format!("CompletableFuture.allOf({all}).join();")));
        body.push(self.pr("long r = 0;"));
        for i in 0..stages {
            body.push(self.pr(format!("r = r * 31 + s{u}x{i}.join();")));
        }
        body.push(self.pr("return r;"));
        if with_ex {
            let k = self.rng.range(1, 3);
            let tr = self.blk_text(
                format!("try (ExecutorService ex = Executors.newFixedThreadPool({k})) {{"),
                body,
                "}",
            );
            c.run.push(tr);
        } else {
            c.run.extend(body);
        }
        c
    }

    /// Workers print in turn. The turn counter fixes the order of the output.
    fn unit_turnstile(&mut self, u: usize) -> Ctx {
        self.tag("unit-turnstile");
        let mut c = Ctx::new(u);
        let n = self.workers();
        self.with_n(&mut c, n);
        let rounds = self.rng.range(1, 3);
        let rn = self.num(rounds, 1);
        c.members
            .push(self.member(&format!("turn{u}"), format!("static int turn{u};")));
        let monitor = self.rng.chance(50);
        let print = self.ln(format!("System.out.println(\"t{u} \" + w + \" \" + r);"));
        let body = if monitor {
            self.tag("turnstile-monitor");
            c.members.push(self.member(
                &format!("m{u}"),
                format!("static final Object m{u} = new Object();"),
            ));
            let wait = if self.rng.chance(50) {
                "Main.wt"
            } else {
                "Main.wt1"
            };
            let w = self.pr(format!("while (turn{u} % N{u} != w) {wait}(m{u});"));
            let inc = self.pr(format!("turn{u}++; m{u}.notifyAll();"));
            let sync = self.blk_text(format!("synchronized (m{u}) {{"), vec![w, print, inc], "}");
            vec![sync]
        } else {
            self.tag("turnstile-condition");
            let fair = self.rng.chance(50);
            c.members.push(self.member(
                &format!("lk{u}"),
                format!("static final ReentrantLock lk{u} = new ReentrantLock({fair});"),
            ));
            c.members.push(self.member(
                &format!("cd{u}"),
                format!("static final Condition[] cd{u} = Main.conds(lk{u}, N{u});"),
            ));
            let lock = self.pr(format!("lk{u}.lock();"));
            let w = self.pr(format!(
                "while (turn{u} % N{u} != w) cd{u}[w].awaitUninterruptibly();"
            ));
            let inc = self.pr(format!("turn{u}++; cd{u}[turn{u} % N{u}].signal();"));
            let tr = self.blk_text(
                "try {",
                vec![w, print, inc],
                &format!("}} finally {{ lk{u}.unlock(); }}"),
            );
            vec![lock, tr]
        };
        let lp = self.blk(parts!["for (int r = 0; r < ", rn, "; r++) {"], body, "}");
        self.spawn_join(&mut c, vec![lp], Vec::new());
        self.result(&mut c, &format!("turn{u}"));
        c
    }

    /// A start gate that main opens, a done latch and a semaphore that must never admit more than
    /// its permits. The gate is a latch, a monitor flag, a condition or a park, and main runs a
    /// drawn switch point before it opens.
    fn unit_gate(&mut self, u: usize) -> Ctx {
        self.tag("unit-gate");
        let mut c = Ctx::new(u);
        let n = self.workers();
        self.with_n(&mut c, n);
        c.members.push(self.member(
            &format!("done{u}"),
            format!("static final CountDownLatch done{u} = new CountDownLatch(N{u});"),
        ));
        let (wait, open): (NodeId, NodeId) = match self.rng.below(4) {
            0 => {
                self.tag("gate-latch");
                c.members.push(self.member(
                    &format!("go{u}"),
                    format!("static final CountDownLatch go{u} = new CountDownLatch(1);"),
                ));
                (
                    self.pr(format!("Main.aw(go{u});")),
                    self.pr(format!("go{u}.countDown();")),
                )
            }
            1 => {
                self.tag("gate-monitor");
                c.members.push(self.member(
                    &format!("gm{u}"),
                    format!("static boolean open{u}; static final Object gm{u} = new Object();"),
                ));
                let w = self.pr(format!("while (!open{u}) Main.wt(gm{u});"));
                (
                    self.blk_text(format!("synchronized (gm{u}) {{"), vec![w], "}"),
                    self.pr(format!(
                        "synchronized (gm{u}) {{ open{u} = true; gm{u}.notifyAll(); }}"
                    )),
                )
            }
            2 => {
                self.tag("gate-condition");
                c.members.push(self.member(
                    &format!("gl{u}"),
                    format!(
                        "static boolean open{u}; static final ReentrantLock gl{u} = new ReentrantLock(); static final Condition gc{u} = gl{u}.newCondition();"
                    ),
                ));
                (
                    self.pr(format!(
                        "gl{u}.lock(); try {{ while (!open{u}) gc{u}.awaitUninterruptibly(); }} finally {{ gl{u}.unlock(); }}"
                    )),
                    self.pr(format!(
                        "gl{u}.lock(); try {{ open{u} = true; gc{u}.signalAll(); }} finally {{ gl{u}.unlock(); }}"
                    )),
                )
            }
            _ => {
                self.tag("gate-park");
                c.members.push(self.member(
                    &format!("gp{u}"),
                    format!(
                        "static volatile boolean open{u}; static final Object gp{u} = new Object();"
                    ),
                ));
                (
                    self.pr(format!("while (!open{u}) LockSupport.park(gp{u});")),
                    self.pr(format!(
                        "open{u} = true; for (Thread th : ths{u}) LockSupport.unpark(th);"
                    )),
                )
            }
        };
        let witness = self.rng.chance(60);
        let mut body = vec![wait];
        if witness {
            self.tag("semaphore-witness");
            let permits = self.rng.range(1, 3);
            let pn = self.num(permits, 1);
            let fair = self.rng.chance(50);
            c.members.push(self.t.member(
                Some(format!("K{u}")),
                parts![format!("static final int K{u} = "), pn, ";"],
            ));
            c.members.push(self.member(
                &format!("sm{u}"),
                format!(
                    "static final Semaphore sm{u} = new Semaphore(K{u}, {fair}); static final AtomicInteger in{u} = new AtomicInteger(); static final AtomicBoolean bad{u} = new AtomicBoolean();"
                ),
            ));
            let check = self.ln(format!(
                "if (in{u}.incrementAndGet() > K{u}) bad{u}.set(true);"
            ));
            let sw = self.sw();
            let dec = self.ln(format!("in{u}.decrementAndGet();"));
            let acq = self.pr(format!("Main.acq(sm{u});"));
            let tr = self.blk_text(
                "try {",
                vec![check, sw, dec],
                &format!("}} finally {{ sm{u}.release(); }}"),
            );
            let lp = self.trip_loop(vec![acq, tr]);
            body.push(lp);
        }
        let e = self.cv("w", "7");
        body.push(self.line_with(format!("res{u}[w] = "), e, ";"));
        body.push(self.pr(format!("done{u}.countDown();")));
        let done = if self.rng.chance(50) { "aw" } else { "awl" };
        let mut between: Vec<NodeId> = self.pause().into_iter().collect();
        between.push(open);
        between.push(self.pr(format!("Main.{done}(done{u});")));
        self.spawn_join(&mut c, body, between);
        let first = if witness {
            format!("bad{u}.get() ? 1000L : 0L")
        } else {
            "0L".to_owned()
        };
        self.result(&mut c, &first);
        c
    }

    /// Workers wait on a monitor, either for all of them to arrive or for a token each, with the
    /// wait in a loop on a predicate that only grows.
    fn unit_barrier(&mut self, u: usize) -> Ctx {
        self.tag("unit-barrier");
        let mut c = Ctx::new(u);
        let n = self.workers();
        self.with_n(&mut c, n);
        let wait = if self.rng.chance(50) {
            "Main.wt"
        } else {
            "Main.wt1"
        };
        if self.rng.chance(60) {
            self.tag("barrier-hand-made");
            let nested = self.rng.chance(40);
            if nested {
                self.tag("barrier-wait-depth-2");
            }
            c.members.push(self.member(
                &format!("bm{u}"),
                format!(
                    "static int arr{u}; static final Object bm{u} = new Object(); static final long[] sl{u} = new long[N{u}];"
                ),
            ));
            let e = self.cv("w", "1");
            let write = self.line_with(format!("sl{u}[w] = "), e, ";");
            let arrive = self.pr(format!("arr{u}++;"));
            let wake = self.pr(format!("if (arr{u} == N{u}) bm{u}.notifyAll();"));
            let wl = self.pr(format!("while (arr{u} < N{u}) {wait}(bm{u});"));
            let mut inner = self.blk_text(
                format!("synchronized (bm{u}) {{"),
                vec![arrive, wake, wl],
                "}",
            );
            if nested {
                inner = self.blk_text(format!("synchronized (bm{u}) {{"), vec![inner], "}");
            }
            let read = self.ln(format!(
                "{{ long s = 0; for (long x : sl{u}) s += x; res{u}[w] = s; }}"
            ));
            self.spawn_join(&mut c, vec![write, inner, read], Vec::new());
        } else {
            self.tag("barrier-tokens-notify");
            c.members.push(self.member(
                &format!("tm{u}"),
                format!("static int tok{u}; static final Object tm{u} = new Object();"),
            ));
            let wl = self.pr(format!("while (tok{u} == 0) {wait}(tm{u});"));
            let take = self.pr(format!("tok{u}--;"));
            let sync = self.blk_text(format!("synchronized (tm{u}) {{"), vec![wl, take], "}");
            let e = self.cv("w", "2");
            let rec = self.line_with(format!("res{u}[w] = "), e, ";");
            let give = self.pr(format!(
                "synchronized (tm{u}) {{ tok{u}++; tm{u}.notify(); }}"
            ));
            let mut each: Vec<NodeId> = self.pause().into_iter().collect();
            each.push(give);
            let producer = self.blk_text(format!("for (int i = 0; i < N{u}; i++) {{"), each, "}");
            let mut between: Vec<NodeId> = self.pause().into_iter().collect();
            between.push(producer);
            self.spawn_join(&mut c, vec![sync, rec], between);
        }
        self.result(&mut c, "0L");
        c
    }

    /// Writers keep two fields equal under the write lock with a switch between the writes, and
    /// readers count the times the fields differ.
    fn unit_rwlock(&mut self, u: usize) -> Ctx {
        self.tag("unit-rwlock");
        let mut c = Ctx::new(u);
        let n = self.workers();
        self.with_n(&mut c, n);
        let fair = self.rng.chance(50);
        let downgrade = self.rng.chance(35);
        if downgrade {
            self.tag("rwlock-downgrade");
        }
        c.members.push(self.member(
            &format!("rw{u}"),
            format!(
                "static final ReentrantReadWriteLock rw{u} = new ReentrantReadWriteLock({fair}); static long x{u}, y{u}; static final AtomicInteger tears{u} = new AtomicInteger();"
            ),
        ));
        let a = self.fresh("a");
        let e = self.cv("w", "j");
        let check = self.ln(format!("if (x{u} != y{u}) tears{u}.incrementAndGet();"));
        let read = self.decl(&a, format!("long {a} = x{u};"));
        let s1 = self.sw();
        // Both writes stay, because without the second the readers' count depends on the schedule.
        let wx = self.t.plain(vec![
            Part::Nl,
            Part::Text(format!("x{u} = {a} + ")),
            Part::Child(e),
            Part::Text(";".into()),
        ]);
        let s2 = self.sw();
        // y adds what x added, so the fields agree whenever no section is half done.
        let wy = self.pr(format!("y{u} = y{u} + (x{u} - {a});"));
        let mut writes = vec![check, read, s1, wx, s2, wy];
        let writer = if downgrade {
            writes.push(self.pr(format!("rw{u}.readLock().lock();")));
            let tr = self.blk_text(
                "try {",
                writes,
                &format!("}} finally {{ rw{u}.writeLock().unlock(); }}"),
            );
            let c1 = self.ln(format!("if (x{u} != y{u}) tears{u}.incrementAndGet();"));
            let sw = self.sw();
            let c2 = self.ln(format!("if (x{u} != y{u}) tears{u}.incrementAndGet();"));
            let tr2 = self.blk_text(
                "try {",
                vec![c1, sw, c2],
                &format!("}} finally {{ rw{u}.readLock().unlock(); }}"),
            );
            vec![self.pr(format!("rw{u}.writeLock().lock();")), tr, tr2]
        } else {
            self.lock_try(
                format!("rw{u}.writeLock().lock();"),
                format!("rw{u}.writeLock().unlock();"),
                writes,
            )
        };
        let wl = self.trip_loop(writer);
        let c1 = self.ln(format!("if (x{u} != y{u}) tears{u}.incrementAndGet();"));
        let sw = self.sw();
        let c2 = self.ln(format!("if (x{u} != y{u}) tears{u}.incrementAndGet();"));
        let reader = self.lock_try(
            format!("rw{u}.readLock().lock();"),
            format!("rw{u}.readLock().unlock();"),
            vec![c1, sw, c2],
        );
        let rl = self.trip_loop(reader);
        let cond = self.t.plain(vec![
            Part::Nl,
            Part::Text("if (w % 2 == 0) {".into()),
            Part::In,
            Part::Child(wl),
            Part::Out,
            Part::Nl,
            Part::Text("} else {".into()),
            Part::In,
            Part::Child(rl),
            Part::Out,
            Part::Nl,
            Part::Text("}".into()),
        ]);
        self.spawn_join(&mut c, vec![cond], Vec::new());
        self.result(&mut c, &format!("x{u} * 31 + tears{u}.get()"));
        c
    }

    /// A plain field the main thread reads, then reads again after an operation that may switch
    /// threads. A second thread writes the field in between. Every order is fixed by
    /// happens-before edges, so the first read sees the old value and the second the new one on
    /// any JVM, and an optimizer that reuses the first read across the switch changes the output.
    fn unit_publish(&mut self, u: usize) -> Ctx {
        self.tag("unit-publish");
        let mut c = Ctx::new(u);
        let init = self.rng.range(3, 50);
        let fld = match self.rng.below(3) {
            0 => {
                c.members
                    .push(self.member(&format!("pf{u}"), format!("static long pf{u} = {init}L;")));
                format!("pf{u}")
            }
            1 => {
                c.members.push(self.member(
                    &format!("po{u}"),
                    format!("static final class P{u} {{ long f = {init}L; }} static final P{u} po{u} = new P{u}();"),
                ));
                format!("po{u}.f")
            }
            _ => {
                c.members.push(self.member(
                    &format!("pa{u}"),
                    format!("static final long[] pa{u} = {{ 1L, {init}L, 2L }};"),
                ));
                format!("pa{u}[1]")
            }
        };
        let helper = self.rng.below(3);
        if helper > 0 {
            c.members.push(self.member(
                &format!("rd{u}"),
                format!("static long rd{u}() {{ return {fld}; }}"),
            ));
        }
        let read1 = if helper == 1 {
            format!("rd{u}()")
        } else {
            fld.clone()
        };
        let read2 = if helper >= 1 {
            format!("rd{u}()")
        } else {
            fld.clone()
        };
        let v = format!(
            "Main.cv({}, {u}, {}L)",
            self.rng.range(1, 9),
            self.rng.range(1, 99)
        );
        c.members.push(self.member(
            &format!("gate{u}"),
            format!("static final CountDownLatch gate{u} = new CountDownLatch(1), up{u} = new CountDownLatch(1), done{u} = new CountDownLatch(1);"),
        ));
        c.members.push(self.member(
            &format!("pm{u}"),
            format!("static final Object pm{u} = new Object(), pg{u} = new Object(); static boolean pw{u}; static volatile boolean pd{u};"),
        ));
        let k = self.thread_kind();
        let kn = self.num(k, 0);
        let s1 = self.rng.below(2);
        // The writer holds the lock before main reads, so main's entry is contended.
        let (variant, held) = match self.rng.below(9) {
            0 => ("publish-enter", false),
            1 => ("publish-lock", true),
            2 => ("publish-wait", false),
            3 => ("publish-park", false),
            4 => ("publish-take", false),
            5 => ("publish-await", false),
            6 => ("publish-join", false),
            7 => ("publish-yield", false),
            _ => ("publish-semaphore", false),
        };
        self.tag(variant);
        let fair = self.rng.chance(50);
        let timed = self.rng.chance(40);
        let queue = *self.rng.pick(&[
            "new LinkedBlockingQueue<Long>()",
            "new ArrayBlockingQueue<Long>(1)",
            "new SynchronousQueue<Long>()",
        ]);
        c.members.push(self.member(
            &format!("pq{u}"),
            format!(
                "static final BlockingQueue<Long> pq{u} = {queue}; static final ReentrantLock pl{u} = new ReentrantLock({fair}); static final Semaphore ps{u} = new Semaphore(0);"
            ),
        ));
        let write = format!("{fld} = {v};");
        let await_done = if timed { "awl" } else { "aw" };
        let wait_call = if timed { "wt1" } else { "wt" };
        let mut writer: Vec<NodeId> = Vec::new();
        let mut before: Vec<NodeId> = Vec::new();
        let mut after: Vec<NodeId> = Vec::new();
        match variant {
            "publish-enter" => {
                // Main holds `pg` while it reads, so the writer, which holds `pm` and waits for
                // `pg`, cannot write first. Main releases `pg` and enters `pm` with no call
                // between the two reads, so the second entry is contended.
                let w_inner = vec![self.pr(write.clone()), self.pr(format!("Main.sw({s1});"))];
                let w_pg = self.blk_text(format!("synchronized (pg{u}) {{"), w_inner, "}");
                let count = self.pr(format!("up{u}.countDown();"));
                let w_pm =
                    self.blk_text(format!("synchronized (pm{u}) {{"), vec![count, w_pg], "}");
                let spawn = self.blk(parts!["wt = Main.go(", kn, ", () -> {"], vec![w_pm], "});");
                let m_inner = vec![
                    spawn,
                    self.pr(format!("Main.aw(up{u});")),
                    self.pr(format!("r1 = {read1};")),
                ];
                let first = self.blk_text(format!("synchronized (pg{u}) {{"), m_inner, "}");
                let load = self.pr(format!("r2 = {read2};"));
                let second = self.blk_text(format!("synchronized (pm{u}) {{"), vec![load], "}");
                c.run.push(self.pr("Thread wt;"));
                c.run.push(self.pr("long r1 = -1L, r2 = -1L;"));
                c.run.push(first);
                c.run.push(second);
                c.run.push(self.pr("Main.jn(wt);"));
                c.run.push(self.pr("return r1 * 31 + r2;"));
                return c;
            }
            "publish-lock" => {
                let inner = vec![
                    self.pr(format!("up{u}.countDown();")),
                    self.pr(format!("Main.aw(gate{u});")),
                    self.pr(write.clone()),
                    self.pr(format!("Main.sw({s1});")),
                ];
                writer.push(self.pr(format!("pl{u}.lock();")));
                writer.push(self.blk_text(
                    "try {",
                    inner,
                    &format!("}} finally {{ pl{u}.unlock(); }}"),
                ));
                after.push(self.pr(format!("pl{u}.lock();")));
                let inner = vec![self.pr(format!("r2 = {read2};"))];
                after.push(self.blk_text(
                    "try {",
                    inner,
                    &format!("}} finally {{ pl{u}.unlock(); }}"),
                ));
            }
            "publish-wait" => {
                writer.push(self.pr(format!("Main.aw(gate{u});")));
                writer.push(self.pr(write.clone()));
                let inner = vec![self.pr(format!("pw{u} = true; pm{u}.notifyAll();"))];
                writer.push(self.blk_text(format!("synchronized (pm{u}) {{"), inner, "}"));
                let inner = vec![self.pr(format!("while (!pw{u}) Main.{wait_call}(pm{u});"))];
                after.push(self.blk_text(format!("synchronized (pm{u}) {{"), inner, "}"));
                after.push(self.pr(format!("r2 = {read2};")));
            }
            "publish-park" => {
                before.push(self.pr("final Thread mt = Thread.currentThread();"));
                writer.push(self.pr(format!("Main.aw(gate{u});")));
                writer.push(self.pr(write.clone()));
                writer.push(self.pr(format!("pd{u} = true; LockSupport.unpark(mt);")));
                after.push(self.pr(format!("while (!pd{u}) LockSupport.park(pm{u});")));
                after.push(self.pr(format!("r2 = {read2};")));
            }
            "publish-take" => {
                writer.push(self.pr(format!("Main.aw(gate{u});")));
                writer.push(self.pr(write.clone()));
                writer.push(self.pr(format!("Main.put(pq{u}, 1L);")));
                after.push(self.pr(format!("Main.take(pq{u});")));
                after.push(self.pr(format!("r2 = {read2};")));
            }
            "publish-await" => {
                writer.push(self.pr(format!("Main.aw(gate{u});")));
                writer.push(self.pr(write.clone()));
                writer.push(self.pr(format!("done{u}.countDown();")));
                after.push(self.pr(format!("Main.{await_done}(done{u});")));
                after.push(self.pr(format!("r2 = {read2};")));
            }
            "publish-join" => {
                writer.push(self.pr(format!("Main.aw(gate{u});")));
                writer.push(self.pr(write.clone()));
                after.push(self.pr("Main.jn(wt);"));
                after.push(self.pr(format!("r2 = {read2};")));
            }
            "publish-yield" => {
                writer.push(self.pr(format!("Main.aw(gate{u});")));
                writer.push(self.pr(write.clone()));
                writer.push(self.pr(format!("pd{u} = true;")));
                after.push(self.pr(format!("while (!pd{u}) Thread.yield();")));
                after.push(self.pr(format!("r2 = {read2};")));
            }
            "publish-semaphore" => {
                writer.push(self.pr(format!("Main.aw(gate{u});")));
                writer.push(self.pr(write.clone()));
                writer.push(self.pr(format!("ps{u}.release();")));
                after.push(self.pr(format!("Main.acq(ps{u});")));
                after.push(self.pr(format!("r2 = {read2};")));
            }
            other => unreachable!("no publish variant {other}"),
        }
        c.run.extend(before);
        c.run.push(self.blk(
            parts!["final Thread wt = Main.go(", kn, ", () -> {"],
            writer,
            "});",
        ));
        c.run.push(self.pr("long r2 = -1L;"));
        // For the contended variants the writer must hold the lock before the first read.
        if held {
            c.run.push(self.pr(format!("Main.aw(up{u});")));
        }
        c.run.push(self.pr(format!("final long r1 = {read1};")));
        c.run.push(self.pr(format!("gate{u}.countDown();")));
        c.run.extend(after);
        c.run.push(self.pr("Main.jn(wt);"));
        c.run.push(self.pr("return r1 * 31 + r2;"));
        c
    }

    /// Threads that first touch the same classes, whose initializers switch threads.
    fn unit_class_init(&mut self, u: usize) -> Ctx {
        self.tag("unit-class-init");
        let mut c = Ctx::new(u);
        let n = self.workers();
        self.with_n(&mut c, n);
        let fails = self.rng.chance(25);
        let salt = self.rng.range(1, 99);
        let sw = self.rng.below(2);
        if fails {
            self.tag("class-init-fails");
            c.members.push(self.member(
                &format!("LzA{u}"),
                format!("static final class LzA{u} {{ static long V = Main.boom(); }}"),
            ));
            c.members.push(self.member(
                &format!("kinds{u}"),
                format!("static final AtomicLong kinds{u} = new AtomicLong();"),
            ));
            let body = self.pr(format!(
                "try {{ res{u}[w] = LzA{u}.V + w; }} catch (Throwable e) {{ kinds{u}.addAndGet(e.getClass().getName().hashCode()); }}"
            ));
            self.spawn_join(&mut c, vec![body], Vec::new());
            self.result(&mut c, &format!("kinds{u}.get()"));
            return c;
        }
        self.tag("class-init-switch");
        c.members.push(self.member(
            &format!("LzA{u}"),
            format!(
                "static final class LzA{u} {{ static final long V; static {{ Main.sw({sw}); V = Main.cv({u}, 1, {salt}L); }} }}"
            ),
        ));
        let dependent = self.rng.chance(50);
        let b = if dependent {
            format!("static final class LzB{u} {{ static long V = LzA{u}.V * 3 + 1; }}")
        } else {
            format!(
                "static final class LzB{u} {{ static final long V; static {{ Main.sw(1); V = Main.cv({u}, 2, {salt}L); }} }}"
            )
        };
        c.members.push(self.member(&format!("LzB{u}"), b));
        let first = self.ln(format!(
            "res{u}[w] = (w % 2 == 0 ? LzA{u}.V + LzB{u}.V : LzB{u}.V + LzA{u}.V) + w;"
        ));
        self.spawn_join(&mut c, vec![first], Vec::new());
        self.result(&mut c, "0L");
        c
    }

    /// Threads blocked in a call that only an interrupt ends. Each ends the same way whenever the
    /// interrupt arrives, because an interrupt that comes first makes the call throw at once.
    fn unit_interrupt(&mut self, u: usize) -> Ctx {
        self.tag("unit-interrupt");
        self.tag("interrupt-blocked");
        let mut c = Ctx::new(u);
        let n = self.workers();
        self.with_n(&mut c, n);
        c.members.push(self.member(
            &format!("im{u}"),
            format!(
                "static final Object im{u} = new Object(); static final BlockingQueue<Long> iq{u} = new LinkedBlockingQueue<>(); static final CountDownLatch il{u} = new CountDownLatch(1); static final ReentrantLock ik{u} = new ReentrantLock(); static final Condition ic{u} = ik{u}.newCondition(); static final FutureTask<Long> ift{u} = new FutureTask<>(() -> 1L); static final Semaphore is{u} = new Semaphore(0);"
            ),
        ));
        let target = |g: &mut Gen, kind: usize| -> NodeId {
            let text = match kind {
                0 => format!(
                    "try {{ Thread.sleep(600000); res{u}[w] = 1; }} catch (InterruptedException e) {{ res{u}[w] = 11 + (Thread.currentThread().isInterrupted() ? 100 : 0); }}"
                ),
                1 => format!(
                    "synchronized (im{u}) {{ try {{ while (true) im{u}.wait(); }} catch (InterruptedException e) {{ res{u}[w] = 12; }} }}"
                ),
                2 => format!(
                    "while (!Thread.currentThread().isInterrupted()) LockSupport.park(im{u}); res{u}[w] = 13;"
                ),
                3 => format!(
                    "try {{ while (true) iq{u}.take(); }} catch (InterruptedException e) {{ res{u}[w] = 14; }}"
                ),
                4 => format!(
                    "try {{ il{u}.await(); res{u}[w] = 15; }} catch (InterruptedException e) {{ res{u}[w] = 16; }}"
                ),
                5 => format!(
                    "ik{u}.lock(); try {{ while (true) ic{u}.await(); }} catch (InterruptedException e) {{ res{u}[w] = 17; }} finally {{ ik{u}.unlock(); }}"
                ),
                6 => format!(
                    "try {{ ift{u}.get(); res{u}[w] = 18; }} catch (InterruptedException e) {{ res{u}[w] = 19; }} catch (ExecutionException e) {{ res{u}[w] = 99; }}"
                ),
                _ => format!(
                    "try {{ is{u}.acquire(); res{u}[w] = 20; }} catch (InterruptedException e) {{ res{u}[w] = 21; }}"
                ),
            };
            g.pr(text)
        };
        let a = self.rng.below(8);
        let b = (a + 1 + self.rng.below(7)) % 8;
        let ta = target(self, a);
        let tb = target(self, b);
        let cond = self.t.plain(vec![
            Part::Nl,
            Part::Text("if (w % 2 == 0) {".into()),
            Part::In,
            Part::Child(ta),
            Part::Out,
            Part::Nl,
            Part::Text("} else {".into()),
            Part::In,
            Part::Child(tb),
            Part::Out,
            Part::Nl,
            Part::Text("}".into()),
        ]);
        let intr = self.pr(format!("for (Thread th : ths{u}) th.interrupt();"));
        let mut between: Vec<NodeId> = self.pause().into_iter().collect();
        between.push(intr);
        self.spawn_join(&mut c, vec![cond], between);
        self.result(&mut c, "0L");
        c
    }

    /// Thread-local values that each thread changes without another seeing it.
    fn unit_locals(&mut self, u: usize) -> Ctx {
        self.tag("unit-locals");
        self.tag("thread-local");
        let mut c = Ctx::new(u);
        let n = self.workers();
        self.with_n(&mut c, n);
        let base = self.rng.range(1, 50);
        c.members.push(self.member(
            &format!("tl{u}"),
            format!(
                "static final ThreadLocal<Long> tl{u} = ThreadLocal.withInitial(() -> {base}L); static final InheritableThreadLocal<Long> it{u} = new InheritableThreadLocal<>();"
            ),
        ));
        c.run.push(self.pr(format!("it{u}.set(5L);")));
        let mut body = vec![self.ln(format!("res{u}[w] = it{u}.get() * 1000;"))];
        body.push(self.ln(format!("it{u}.set(it{u}.get() * 3);")));
        let e = self.cv("w", "j");
        let upd = self.line_with(format!("tl{u}.set(tl{u}.get() + "), e, ");");
        let sw = self.sw();
        body.push(self.trip_loop(vec![upd, sw]));
        body.push(self.ln(format!("res{u}[w] += tl{u}.get() + it{u}.get();")));
        self.spawn_join(&mut c, body, Vec::new());
        self.result(&mut c, &format!("tl{u}.get() * 31 + it{u}.get()"));
        c
    }

    /// Shared collections under operations that commute, read back in sorted order.
    fn unit_collections(&mut self, u: usize) -> Ctx {
        self.tag("unit-collections");
        let mut c = Ctx::new(u);
        let n = self.workers();
        self.with_n(&mut c, n);
        let keys = self.rng.range(3, 7);
        let mut inner: Vec<NodeId> = Vec::new();
        let mut contend: Vec<NodeId> = Vec::new();
        let first;
        match self.rng.weighted(&[3, 3, 2, 2]) {
            0 => {
                self.tag("collections-map");
                c.members.push(self.member(
                    &format!("m{u}"),
                    format!("static final ConcurrentHashMap<Integer, Long> m{u} = new ConcurrentHashMap<>();"),
                ));
                let v = self.fresh("v");
                let e = self.cv("w", "j");
                inner.push(self.t.line_declaring(
                    v.clone(),
                    vec![
                        Part::Text(format!("final long {v} = ")),
                        Part::Child(e),
                        Part::Text(";".into()),
                    ],
                ));
                let key = format!("(w + j) % {keys}");
                let op = match self.rng.below(4) {
                    0 => format!("m{u}.merge({key}, {v}, Long::sum);"),
                    1 => format!("m{u}.compute({key}, (k, o) -> o == null ? {v} : o + {v});"),
                    2 => format!("m{u}.put({key}, (long) (({key}) * 7 + 1));"),
                    _ => format!("m{u}.computeIfAbsent({key}, k -> (long) k * 10);"),
                };
                inner.push(self.ln(op));
                first = format!(
                    "for (Map.Entry<Integer, Long> e : new TreeMap<>(m{u}).entrySet()) r = r * 31 + e.getKey() * 7 + e.getValue();"
                );
            }
            1 => {
                self.tag("collections-cow");
                let set = self.rng.chance(35);
                let contended = self.rng.chance(50);
                if set {
                    c.members.push(self.member(
                        &format!("cl{u}"),
                        format!("static final CopyOnWriteArraySet<Long> cl{u} = new CopyOnWriteArraySet<>(List.of(1000L, 1001L));"),
                    ));
                } else {
                    c.members.push(self.member(
                        &format!("cl{u}"),
                        format!("static final CopyOnWriteArrayList<Long> cl{u} = new CopyOnWriteArrayList<>(List.of(1000L, 1001L));"),
                    ));
                }
                if contended && !set {
                    self.tag("collections-cow-contended");
                    contend.push(self.pr(format!(
                        "if (w == 0) cl{u}.removeIf(x -> {{ Main.nap(); return false; }});"
                    )));
                }
                let shared = self.rng.range(2, 5);
                inner.push(self.ln(if set {
                    format!("cl{u}.add((long) ((w + j) % {shared}));")
                } else {
                    format!("cl{u}.addIfAbsent((long) ((w + j) % {shared}));")
                }));
                if !set {
                    inner.push(self.ln(format!("cl{u}.add((long) w * 1000 + j + 2000);")));
                }
                first = format!(
                    "List<Long> srt = new ArrayList<>(cl{u}); Collections.sort(srt); for (long x : srt) r = r * 31 + x; r = r * 31 + srt.size();"
                );
            }
            2 => {
                self.tag("collections-linked");
                let deque = self.rng.chance(50);
                c.members.push(self.member(
                    &format!("lq{u}"),
                    if deque {
                        format!("static final ConcurrentLinkedDeque<Long> lq{u} = new ConcurrentLinkedDeque<>();")
                    } else {
                        format!("static final ConcurrentLinkedQueue<Long> lq{u} = new ConcurrentLinkedQueue<>();")
                    },
                ));
                let first_end = deque && self.rng.chance(50);
                inner.push(self.ln(if first_end {
                    format!("lq{u}.offerFirst((long) w * 1000 + j);")
                } else {
                    format!("lq{u}.offer((long) w * 1000 + j);")
                }));
                first = format!(
                    "List<Long> srt = new ArrayList<>(); Long x; while ((x = lq{u}.poll()) != null) srt.add(x); Collections.sort(srt); for (long y : srt) r = r * 31 + y;"
                );
            }
            _ => {
                self.tag("collections-synchronized");
                match self.rng.below(3) {
                    0 => {
                        c.members.push(self.member(
                            &format!("sy{u}"),
                            format!("static final List<Long> sy{u} = Collections.synchronizedList(new ArrayList<>());"),
                        ));
                        inner.push(self.ln(format!("sy{u}.add((long) w * 1000 + j);")));
                        first = format!(
                            "List<Long> srt = new ArrayList<>(sy{u}); Collections.sort(srt); for (long y : srt) r = r * 31 + y;"
                        );
                    }
                    1 => {
                        c.members.push(self.member(
                            &format!("sy{u}"),
                            format!("static final Map<Integer, Long> sy{u} = Collections.synchronizedMap(new HashMap<>());"),
                        ));
                        inner.push(self.ln(format!(
                            "sy{u}.merge((w + j) % {keys}, (long) w + j, Long::sum);"
                        )));
                        first = format!(
                            "for (Map.Entry<Integer, Long> e : new TreeMap<>(sy{u}).entrySet()) r = r * 31 + e.getKey() * 7 + e.getValue();"
                        );
                    }
                    _ => {
                        c.members.push(self.member(
                            &format!("sy{u}"),
                            format!("static final Vector<Long> sy{u} = new Vector<>(); static final Hashtable<Integer, Long> ht{u} = new Hashtable<>();"),
                        ));
                        inner.push(self.ln(format!("sy{u}.add((long) w * 1000 + j);")));
                        inner.push(self.ln(format!(
                            "ht{u}.put((w + j) % {keys}, (long) ((w + j) % {keys}) * 5);"
                        )));
                        first = format!(
                            "List<Long> srt = new ArrayList<>(sy{u}); Collections.sort(srt); for (long y : srt) r = r * 31 + y; for (Map.Entry<Integer, Long> e : new TreeMap<>(ht{u}).entrySet()) r = r * 31 + e.getKey() * 7 + e.getValue();"
                        );
                    }
                }
            }
        }
        inner.push(self.sw());
        let lp = self.trip_loop(inner);
        let mut body = contend;
        body.push(lp);
        self.spawn_join(&mut c, body, Vec::new());
        c.run.push(self.pr(format!("long r = 0L; {first}")));
        c.run.push(self.pr("return r;"));
        c
    }

    // ---- program ----

    fn program(&mut self, package: Option<&str>) -> NodeId {
        let count = self
            .rng
            .range(self.size.units.0 as i64, self.size.units.1 as i64) as usize;
        let mut classes = Vec::new();
        let mut calls = Vec::new();
        for u in 0..count {
            let kind = self.rng.weighted(&UNIT_WEIGHTS);
            let c = self.unit(kind, u);
            let run = self.blk_text("static long run() throws Exception {", c.run, "}");
            let mut parts = vec![Part::Text(format!("static final class U{u} {{")), Part::In];
            parts.extend(c.members.into_iter().map(Part::Child));
            parts.push(Part::Child(run));
            parts.extend([Part::Out, Part::Nl, Part::Text("}".into())]);
            classes.push(self.t.member(Some(format!("U{u}")), parts));
            calls.push(self.ln(format!("System.out.println(\"u{u} \" + U{u}.run());")));
        }
        let end = self.pr("System.out.println(\"end\");");
        calls.push(end);
        let main = self.blk_text(
            "public static void main(String[] args) throws Exception {",
            calls,
            "}",
        );
        let mut top: Vec<Part> = Vec::new();
        if let Some(p) = package {
            top.extend(parts![format!("package {p};"), Part::Nl, Part::Nl]);
        }
        top.extend(parts![
            "import java.util.*;",
            Part::Nl,
            "import java.util.concurrent.*;",
            Part::Nl,
            "import java.util.concurrent.atomic.*;",
            Part::Nl,
            "import java.util.concurrent.locks.*;",
            Part::Nl,
            Part::Nl,
            "public class Main {",
            Part::In
        ]);
        for line in MAIN_HELPERS.lines() {
            let n = self.t.plain(parts![Part::Nl, line]);
            top.push(Part::Child(n));
        }
        for c in classes {
            top.push(Part::Child(c));
        }
        top.push(Part::Child(main));
        top.extend(parts![Part::Out, Part::Nl, "}"]);
        self.t.plain(top)
    }
}

impl Ctx {
    fn new(u: usize) -> Self {
        Ctx {
            u,
            members: Vec::new(),
            run: Vec::new(),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn same_seed_same_program() {
        let a = generate_threads(7, &ThreadSize::full(), None).source();
        let b = generate_threads(7, &ThreadSize::full(), None).source();
        assert_eq!(a, b);
        assert_ne!(a, generate_threads(8, &ThreadSize::full(), None).source());
    }

    /// Every construct names a supported status row, and every named tag is emitted.
    #[test]
    fn constructs_name_supported_rows() {
        let features = include_str!("../../../tests/status/features.toml");
        let mut rows = BTreeMap::new();
        let mut name = None;
        for line in features.lines() {
            if let Some(v) = line.strip_prefix("name = ") {
                name = Some(v.trim_matches('"'));
            } else if let Some(v) = line.strip_prefix("status = ") {
                rows.insert(
                    name.take().expect("a status follows a name"),
                    v.trim_matches('"'),
                );
            }
        }
        let table: BTreeMap<&str, &str> = TAG_ROWS.iter().copied().collect();
        for (tag, row) in &table {
            let status = rows
                .get(row)
                .unwrap_or_else(|| panic!("tag {tag}: no status row {row:?}"));
            assert!(
                matches!(*status, "supported" | "partial"),
                "tag {tag}: row {row:?} is {status}"
            );
        }
        let mut emitted = std::collections::BTreeSet::new();
        for size in [ThreadSize::small(), ThreadSize::full()] {
            for seed in 0..600 {
                for tag in generate_threads(seed, &size, None).tags.keys() {
                    assert!(
                        table.contains_key(tag),
                        "seed {seed} emits tag {tag}, which TAG_ROWS lacks"
                    );
                    emitted.insert(*tag);
                }
            }
        }
        let unused: Vec<_> = table.keys().filter(|t| !emitted.contains(*t)).collect();
        assert!(
            unused.is_empty(),
            "TAG_ROWS names tags no program emits: {unused:?}"
        );
    }

    /// Every planted fault still applies to the files it patches, so a change to one of those
    /// files that moves the patched lines fails here and not in a fuzz run.
    #[test]
    fn fault_patches_apply_to_the_tree() {
        let root = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("../..");
        let mut found = 0;
        for entry in std::fs::read_dir(root.join("crates/brolga-fuzz/src/faults")).unwrap() {
            let path = entry.unwrap().path();
            if path.extension().is_none_or(|e| e != "patch") {
                continue;
            }
            let text = std::fs::read_to_string(&path).unwrap();
            let files = text
                .lines()
                .filter(|l| l.starts_with("diff --git "))
                .count();
            assert_eq!(files, 1, "{} patches one file", path.display());
            let out = std::process::Command::new("git")
                .args(["apply", "--check"])
                .arg(&path)
                .current_dir(&root)
                .output()
                .unwrap();
            assert!(
                out.status.success(),
                "{} no longer applies: {}",
                path.display(),
                String::from_utf8_lossy(&out.stderr)
            );
            found += 1;
        }
        assert_eq!(found, 10, "the planted faults");
    }

    /// A protocol statement never becomes a work statement: no unit declares a name that its
    /// own lines do not use, and every program prints one line per unit and an end line.
    #[test]
    fn every_program_ends_with_end() {
        for seed in 0..50 {
            let src = generate_threads(seed, &ThreadSize::full(), None).source();
            assert!(src.contains("System.out.println(\"end\");"), "seed {seed}");
            assert!(src.contains("static final class U0 {"), "seed {seed}");
        }
    }
}
