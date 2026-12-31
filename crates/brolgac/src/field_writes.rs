//! Which ordinary fields running each method may write, for the null check.
//!
//! A test of a field counts until something may set that field to null. This computes, over the
//! graph that `no_switch` builds of the lifted program, the fields each call and each class
//! initialization of the project's methods may store to, and those of them it may set to null:
//! one bottom-up pass over the graph's strongly connected components, with at most
//! [`MOST_FIELDS`] fields in a set.
//!
//! A store sets no null where its value can't be null. That is found in two passes, without a
//! loop. The first counts every store as one that may set null, and the check reads off under
//! those sets which values can't be null. What it proves so holds in every run, because the
//! sets allowed everything that any store does. The second pass then leaves those stores out of
//! what may set null. They stay stores, since the field may hold another object after one.
//!
//! A field that no store anywhere may set to null is never nulled, whatever else is unknown: a
//! call into C or to code that isn't given can only reach a field through the program's stores.
//! Without a `main` that holds for `private` fields only, because code that isn't given can
//! store to another one itself.
//!
//! Every field is written by a call into C and by a call of which nothing is known, and in a
//! program with threads by a monitor that the checked method itself enters.
//!
//! In a program with threads another task can run during a call that enters a monitor, may
//! switch in the runtime, starts a thread, waits for another task's class initialization, or,
//! in a program with shutdown hooks, begins with a poll.
//!
//! On a JVM one thread sees what another wrote wherever the JLS (17.4.4) or the documentation of
//! `java.util.concurrent` ("Memory Consistency Properties") says so, which is in more places
//! than brolga switches tasks. So does a call that reads or writes a `volatile` field, reaches a
//! method of `java.util.concurrent` or its subpackages or one of [`SHOWING`], or accesses a
//! `VarHandle` in a mode other than `get` and `set`. So does such an access, or a `volatile`
//! read, in the checked method itself.
//!
//! All of these also write what the other tasks' code can write. That is what the runners of
//! threads and hooks reach, and for a method that they reach themselves, `main`'s code as well,
//! with what the start of the program runs before it.

use brolga_frontend::{
    CallWrites, Change, KnownFacts, LiftedProgram, NonNullStores, NullTables, ProgramMetadata,
    StoredValues, Visibility, Writes, is_library_class,
    java_dialect::{
        JavaCCallOp, JavaGetFieldOp, JavaGetStaticOp, JavaInvokeInterfaceOp, JavaInvokeSpecialOp,
        JavaInvokeStaticOp, JavaInvokeVirtualOp, JavaPutFieldOp, JavaPutStaticOp,
    },
    mangle_method_symbol,
};
use pliron::{
    builtin::op_interfaces::{OneRegionInterface, SymbolOpInterface},
    context::{Context, Ptr},
    linked_list::ContainsLinkedList,
    operation::Operation,
};
use rustc_hash::{FxHashMap, FxHashSet};

use crate::{
    CompilerError, class_init,
    execution::JavaThreads,
    layout::ProgramLayout,
    lift_program_bytes_for_check_with_stdlib,
    no_switch::{self, Node, Runs, Shape},
    opt::ProofChecks,
    platform,
    reach::{self, Reachability},
    shutdown,
    stack_check::strongly_connected,
    tasks,
};

/// A method that may write more fields than this counts as writing every field.
const MOST_FIELDS: usize = 256;

fn add(into: &mut Writes, more: &Writes) {
    match (&mut *into, more) {
        (Writes::All, _) => {}
        (_, Writes::All) => *into = Writes::All,
        (Writes::Fields(fields), Writes::Fields(more)) => {
            if more.is_empty() {
                return;
            }
            fields.extend_from_slice(more);
            fields.sort_unstable();
            fields.dedup();
            if fields.len() > MOST_FIELDS {
                *into = Writes::All;
            }
        }
    }
}

fn nothing() -> Writes {
    Writes::Fields(Vec::new())
}

/// The names of the methods that the documentation of the collection interfaces gives to change
/// a collection, a map, an entry of one or what an iterator walks: `Collection`, `List`,
/// `Set`, `Queue`, `Deque`, `BlockingQueue`, `BlockingDeque`, `Map`, `Map.Entry`, `Iterator`,
/// `ListIterator`, `SequencedCollection`, `SequencedMap` and `NavigableMap`.
const CHANGING: [&str; 41] = [
    "add",
    "addAll",
    "addFirst",
    "addLast",
    "clear",
    "compute",
    "computeIfAbsent",
    "computeIfPresent",
    "drainTo",
    "merge",
    "offer",
    "offerFirst",
    "offerLast",
    "poll",
    "pollFirst",
    "pollFirstEntry",
    "pollLast",
    "pollLastEntry",
    "pop",
    "push",
    "put",
    "putAll",
    "putFirst",
    "putIfAbsent",
    "putLast",
    "remove",
    "removeAll",
    "removeFirst",
    "removeFirstOccurrence",
    "removeIf",
    "removeLast",
    "removeLastOccurrence",
    "replace",
    "replaceAll",
    "retainAll",
    "set",
    "setValue",
    "sort",
    "take",
    "takeFirst",
    "takeLast",
];

/// The package whose classes, with those of its subpackages, hand data from thread to thread.
const CONCURRENT: &str = "java/util/concurrent/";

/// The methods outside `java.util.concurrent` after which a JVM may show what another thread
/// wrote. Those of `Thread` tell whether a thread has ended or was interrupted (JLS 17.4.4); its
/// other methods that tell it, `join`, `start`, `setDaemon`, `toString` and `getAllStackTraces`,
/// switch tasks or call one of these, as `activeCount` and `enumerate` of `ThreadGroup` do. Those
/// of `java.lang.ref` hand a reference from thread to thread (its "Memory Consistency
/// Properties"). `reachabilityFence` only publishes, and what it publishes arrives through a
/// queue.
const SHOWING: [(&str, &str, &str); 12] = [
    ("java/lang/Thread", "isAlive", "()Z"),
    ("java/lang/Thread", "isInterrupted", "()Z"),
    ("java/lang/Thread", "interrupted", "()Z"),
    ("java/lang/Thread", "getState", "()Ljava/lang/Thread$State;"),
    (
        "java/lang/Thread",
        "getThreadGroup",
        "()Ljava/lang/ThreadGroup;",
    ),
    (
        "java/lang/Thread",
        "getUncaughtExceptionHandler",
        "()Ljava/lang/Thread$UncaughtExceptionHandler;",
    ),
    (
        "java/lang/Thread",
        "getStackTrace",
        "()[Ljava/lang/StackTraceElement;",
    ),
    (
        "java/lang/ref/ReferenceQueue",
        "poll",
        "()Ljava/lang/ref/Reference;",
    ),
    (
        "java/lang/ref/ReferenceQueue",
        "remove",
        "()Ljava/lang/ref/Reference;",
    ),
    (
        "java/lang/ref/ReferenceQueue",
        "remove",
        "(J)Ljava/lang/ref/Reference;",
    ),
    ("java/lang/ref/Reference", "enqueue", "()Z"),
    ("java/lang/ref/Reference", "isEnqueued", "()Z"),
];

/// The methods that matter by what they are declared as, by symbol.
#[derive(Default)]
struct Marked {
    /// `synchronized`.
    synchronized: FxHashSet<String>,
    /// A collection's method that changes it.
    changing: FxHashSet<String>,
}

fn marked(metadata: &ProgramMetadata) -> Marked {
    let kinds: Vec<&str> = [
        "java/util/Collection",
        "java/util/Map",
        "java/util/Map$Entry",
        "java/util/Iterator",
    ]
    .into_iter()
    .filter(|kind| metadata.get(kind).is_some())
    .collect();
    let mut marked = Marked::default();
    for class in &metadata.classes {
        let collection = kinds
            .iter()
            .any(|kind| metadata.is_subtype(&class.name, kind));
        for method in &class.methods {
            if method.is_synchronized {
                marked.synchronized.insert(method.symbol.clone());
            }
            if collection && CHANGING.contains(&method.name.as_str()) {
                marked.changing.insert(method.symbol.clone());
            }
        }
    }
    marked
}

/// The classes and interfaces that the parameters and fields of the classes which aren't the
/// library's are declared with, and all that those extend and implement: what a caller that
/// isn't given can hand to them.
fn handed_in(metadata: &ProgramMetadata) -> FxHashSet<&str> {
    let mut found = FxHashSet::default();
    for class in metadata
        .classes
        .iter()
        .filter(|c| !is_library_class(&c.name))
    {
        let parameters = class.methods.iter().map(|m| {
            m.descriptor
                .split_once(')')
                .expect("a method descriptor closes its parameters")
                .0
        });
        let fields = class
            .instance_fields
            .iter()
            .chain(&class.static_fields)
            .map(|f| f.descriptor.as_str());
        for mut rest in parameters.chain(fields) {
            while let Some((_, named)) = rest.split_once('L') {
                let (name, after) = named.split_once(';').expect("a class name ends with `;`");
                found.insert(name);
                rest = after;
            }
        }
    }
    // Each class is taken up once.
    let mut work: Vec<&str> = found.iter().copied().collect();
    while let Some(name) = work.pop() {
        let Some(class) = metadata.get(name) else {
            continue;
        };
        for above in class.super_name.iter().chain(&class.interfaces) {
            if found.insert(above.as_str()) {
                work.push(above.as_str());
            }
        }
    }
    found
}

/// Whether a collection of this class changes without a call on it, or is used from several
/// threads by design: one that drops entries by itself, a concurrent or blocking one, or one
/// whose methods are `synchronized`.
fn changes_by_itself(metadata: &ProgramMetadata, class: &str) -> bool {
    class.starts_with("java/util/concurrent/Concurrent")
        || class.starts_with("java/util/SynchronizedCollections$")
        || [
            "java/util/WeakHashMap",
            "java/util/Hashtable",
            "java/util/concurrent/ConcurrentMap",
            "java/util/concurrent/BlockingQueue",
        ]
        .iter()
        .any(|kind| metadata.get(kind).is_some() && metadata.is_subtype(class, kind))
}

/// Adds to `memo` what the first use of `class` runs or waits for: its `<clinit>`, which `own`
/// gives, and those of the classes initialized before it. Each class is visited once.
fn initialization<'a>(
    metadata: &'a ProgramMetadata,
    class: &'a str,
    own: &dyn Fn(&str) -> Effect,
    memo: &mut FxHashMap<&'a str, Effect>,
) {
    let mut work = vec![class];
    while let Some(&name) = work.last() {
        if memo.contains_key(name) {
            work.pop();
            continue;
        }
        let before = metadata.init_predecessors(name);
        let waiting = work.len();
        work.extend(before.iter().filter(|b| !memo.contains_key(**b)).copied());
        if work.len() > waiting {
            continue;
        }
        let mut effect = own(name);
        for earlier in before {
            effect.add(&memo[earlier]);
        }
        memo.insert(name, effect);
        work.pop();
    }
}

fn nothing_changes() -> Change {
    Change {
        stored: nothing(),
        nulled: nothing(),
    }
}

/// The change by code of which nothing is known.
fn anything() -> Change {
    Change::default()
}

fn add_change(into: &mut Change, more: &Change) {
    add(&mut into.stored, &more.stored);
    add(&mut into.nulled, &more.nulled);
}

/// What running something does to fields.
#[derive(Clone)]
struct Effect {
    /// What it stores, on whatever task runs it.
    writes: Change,
    /// Whether it can show what another thread wrote, without a switch.
    hands_over: bool,
    /// Whether another task can run during it.
    switches: bool,
}

impl Effect {
    fn none() -> Self {
        Effect {
            writes: nothing_changes(),
            hands_over: false,
            switches: false,
        }
    }

    fn add(&mut self, more: &Effect) {
        add_change(&mut self.writes, &more.writes);
        self.hands_over |= more.hands_over;
        self.switches |= more.switches;
    }

    /// What can have changed afterwards, where `others` is what other tasks can write.
    fn with(&self, others: &Change) -> Change {
        let mut writes = self.writes.clone();
        // A hand-over can only show what another thread wrote, as a switch can.
        if self.switches || self.hands_over {
            add_change(&mut writes, others);
        }
        writes
    }
}

/// [`analyze`] for classes checked without a `main`, which are taken to be the whole program:
/// every method of theirs is called. This lifts them again, because the analysis rewrites what
/// it lifts.
pub(crate) fn of_library(
    program_binaries: &[Vec<u8>],
    stdlib_binaries: &[Vec<u8>],
    checked: &dyn Fn(&str) -> bool,
    tables: &NullTables,
) -> Result<CallWrites, CompilerError> {
    let mut ctx = Context::new();
    let mut program = lift_program_bytes_for_check_with_stdlib(
        &mut ctx,
        program_binaries,
        KnownFacts::default(),
        stdlib_binaries,
        None,
    )?;
    crate::lowering::bind_runtime_natives(&mut program.metadata);
    let layout = ProgramLayout::build_classes(&program.metadata);
    let mut reach = reach::analyze_library(&mut ctx, &mut program, &layout, platform::target())?;
    program.finish_lifting(&mut ctx)?;
    reach::prune(&mut ctx, &program, &reach);
    reach.class_init = class_init::plan(&ctx, program.module, &program.metadata, &reach);
    class_init::elide_guards(
        &mut ctx,
        &mut program,
        &mut reach.class_init,
        ProofChecks::Trust,
    );
    let stored = |writes: &CallWrites| program.stored_values(tables, writes, &|_| true);
    Ok(analyze(
        &ctx, &program, &layout, &reach, true, checked, &stored,
    ))
}

/// Numbers the ordinary fields of the classes that aren't the library's, and says what the calls
/// of the methods of the classes `checked` names may write. `reach` says what the program runs,
/// and `stored` what the stores put in the fields, given what every store may change.
/// With `unseen`, code that isn't given may implement what a given method calls, so such a call
/// that reaches nothing writes every field.
pub(crate) fn analyze(
    ctx: &Context,
    program: &LiftedProgram,
    layout: &ProgramLayout,
    reach: &Reachability,
    unseen: bool,
    checked: &dyn Fn(&str) -> bool,
    stored: &dyn Fn(&CallWrites) -> StoredValues,
) -> CallWrites {
    let metadata = &program.metadata;
    let mut found = CallWrites {
        instantiated: (!unseen).then(|| reach.instantiated.clone()),
        shared: reach
            .instantiated
            .iter()
            .any(|class| changes_by_itself(metadata, class)),
        ..CallWrites::default()
    };
    for class in metadata
        .classes
        .iter()
        .filter(|c| !is_library_class(&c.name))
    {
        for field in class.instance_fields.iter().chain(&class.static_fields) {
            if !field.is_final {
                let next = u32::try_from(found.fields.len()).expect("fields fit a number");
                found.fields.insert(
                    (
                        class.name.clone(),
                        field.name.clone(),
                        field.descriptor.clone(),
                    ),
                    next,
                );
            }
        }
    }
    let numbers_of = found.fields.clone();
    let mut instantiated: Vec<String> = reach.instantiated.iter().cloned().collect();
    instantiated.sort_unstable();
    let marked = marked(metadata);
    let showing: FxHashSet<String> = SHOWING
        .iter()
        .map(|(class, name, descriptor)| mangle_method_symbol(class, name, descriptor))
        .collect();
    let ordered_accesses = program.ordered_accesses();
    let shape = Shape {
        instantiated,
        lazy: &|class| reach.class_init.is_lazy(class),
        polls: false,
        io_switches: reach.java_threads == JavaThreads::Cooperative,
        partial: true,
    };
    no_switch::with_analysis(
        ctx,
        program.module,
        metadata,
        &program.func_methods,
        layout,
        shape,
        |analysis| {
            let graph = &analysis.graph;
            let count = graph.nodes.len();
            let mut edges = vec![Vec::new(); count];
            for (to, callers) in graph.callers.iter().enumerate() {
                for &from in callers {
                    edges[from].push(Some(to));
                }
            }
            let components = strongly_connected(&edges);

            let symbol = |id: usize| analysis.funcs[id].get_symbol_name(ctx).to_string();
            let class_of = |symbol: &str| program.func_methods.get(symbol).map(|m| &m.class);
            let threads = reach.java_threads == JavaThreads::Cooperative;
            let hooks = shutdown::polls_for_signals(reach);
            // A dispatch that reaches nothing may reach code not given.
            let open = |node: &Node| {
                unseen
                    && matches!(node, Node::VTable { .. } | Node::ITable { .. })
                    && graph.id(node).is_some_and(|id| edges[id].is_empty())
            };

            // Whether the dispatch is on a type that the given code can be handed.
            let taken = handed_in(metadata);
            let handed = |node: &Node| match node {
                Node::VTable { receiver, .. } => taken.contains(receiver.as_str()),
                Node::ITable { interface, .. } => taken.contains(interface.as_str()),
                _ => false,
            };

            // What one op of the method with this symbol writes by itself, where `kept` are
            // the stores that set no null.
            let own = |op: Ptr<Operation>, symbol: &str, kept: &NonNullStores| -> Change {
                let stored = |owner: &str, name: &str, descriptor: &str| {
                    let Some(field) = metadata.resolve_field(owner, name, descriptor) else {
                        return anything();
                    };
                    let key = (
                        field.declarer.name.clone(),
                        name.to_owned(),
                        descriptor.to_owned(),
                    );
                    let written =
                        Writes::Fields(numbers_of.get(&key).copied().into_iter().collect());
                    let nonnull = program.op_locations.get(&op).is_some_and(|site| {
                        kept.get(symbol)
                            .is_some_and(|at| at.contains(&site.bytecode_offset))
                    });
                    Change {
                        nulled: if nonnull { nothing() } else { written.clone() },
                        stored: written,
                    }
                };
                if let Some(put) = Operation::get_op::<JavaPutFieldOp>(op, ctx) {
                    stored(&put.owner(ctx), &put.name(ctx), &put.descriptor(ctx))
                } else if let Some(put) = Operation::get_op::<JavaPutStaticOp>(op, ctx) {
                    stored(&put.owner(ctx), &put.name(ctx), &put.descriptor(ctx))
                } else if Operation::is_op::<JavaCCallOp>(op, ctx) {
                    anything()
                } else {
                    nothing_changes()
                }
            };
            let volatile = |owner: &str, name: &str, descriptor: &str| {
                metadata
                    .resolve_field(owner, name, descriptor)
                    .is_none_or(|field| field.field.is_volatile)
            };
            let reads_volatile = |op: Ptr<Operation>| {
                if let Some(get) = Operation::get_op::<JavaGetFieldOp>(op, ctx) {
                    volatile(&get.owner(ctx), &get.name(ctx), &get.descriptor(ctx))
                } else if let Some(get) = Operation::get_op::<JavaGetStaticOp>(op, ctx) {
                    volatile(&get.owner(ctx), &get.name(ctx), &get.descriptor(ctx))
                } else {
                    false
                }
            };
            // Whether `op`, of the method with this symbol, can show what another thread wrote.
            let hands_over = |op: Ptr<Operation>, symbol: &str| {
                let stores_volatile =
                    if let Some(put) = Operation::get_op::<JavaPutFieldOp>(op, ctx) {
                        volatile(&put.owner(ctx), &put.name(ctx), &put.descriptor(ctx))
                    } else if let Some(put) = Operation::get_op::<JavaPutStaticOp>(op, ctx) {
                        volatile(&put.owner(ctx), &put.name(ctx), &put.descriptor(ctx))
                    } else {
                        false
                    };
                // A field updater's calls run a generated class, so the site says what it is.
                let owner = Operation::get_op::<JavaInvokeVirtualOp>(op, ctx)
                    .map(|call| call.owner(ctx))
                    .or_else(|| {
                        Operation::get_op::<JavaInvokeInterfaceOp>(op, ctx)
                            .map(|call| call.owner(ctx))
                    })
                    .or_else(|| {
                        Operation::get_op::<JavaInvokeStaticOp>(op, ctx).map(|call| call.owner(ctx))
                    })
                    .or_else(|| {
                        Operation::get_op::<JavaInvokeSpecialOp>(op, ctx)
                            .map(|call| call.owner(ctx))
                    });
                let ordered = || {
                    ordered_accesses
                        .get(symbol)
                        .zip(program.op_locations.get(&op))
                        .is_some_and(|(at, site)| at.contains(&site.bytecode_offset))
                };
                reads_volatile(op)
                    || stores_volatile
                    || owner.is_some_and(|owner| owner.starts_with(CONCURRENT))
                    || ordered()
            };
            // What a node does by itself, apart from what it reaches.
            let local = |id: usize, kept: &NonNullStores| -> Effect {
                let mut effect = Effect::none();
                effect.switches = threads && graph.itself[id];
                if graph.unknown[id] {
                    effect.writes = anything();
                }
                match &graph.nodes[id] {
                    Node::Function(func) => {
                        let symbol = symbol(*func);
                        let program_code = class_of(&symbol).is_some_and(|c| !is_library_class(c));
                        let switches = symbol == *tasks::START_SYMBOL
                            || (hooks && program_code)
                            || marked.synchronized.contains(&symbol);
                        effect.switches |= threads && switches;
                        effect.hands_over |= threads
                            && (showing.contains(&symbol)
                                || class_of(&symbol).is_some_and(|c| c.starts_with(CONCURRENT)));
                        if marked.changing.contains(&symbol) {
                            add(
                                &mut effect.writes.stored,
                                &Writes::Fields(vec![CallWrites::COLLECTIONS]),
                            );
                        }
                        for block in analysis.funcs[*func].get_region(ctx).deref(ctx).iter(ctx) {
                            for op in block.deref(ctx).iter(ctx) {
                                effect.hands_over |= threads && hands_over(op, &symbol);
                                add_change(&mut effect.writes, &own(op, &symbol, kept));
                            }
                        }
                        // Library code too calls what it was handed.
                        if edges[id].iter().flatten().any(|&to| {
                            let node = &graph.nodes[to];
                            open(node) && (program_code || handed(node))
                        }) {
                            effect.writes = anything();
                        }
                    }
                    Node::Runtime(name)
                        if threads
                            && hooks
                            && brolga_rt::shutdown::SWITCHING_WAITS.contains(name) =>
                    {
                        effect.switches = true;
                    }
                    // Another task may be running the initializer, and this one waits.
                    Node::ClassInit(class)
                        if threads
                            && metadata
                                .get(class)
                                .is_some_and(|c| c.clinit_symbol.is_some()) =>
                    {
                        effect.switches = true;
                    }
                    _ => {}
                }
                effect
            };

            let asked = program.asked_offsets(checked);
            let summarize = |kept: &NonNullStores, found: &mut CallWrites| {
                let mut run_by = FxHashSet::default();
                let mut sets = Vec::new();
                let mut calls = FxHashMap::default();
                let mut initializations = FxHashMap::default();
                // The calls and initializations, where `kept` are the stores that set no null.
                // Components come callees first, so every edge out of one is already summarized.
                let mut component_of = vec![usize::MAX; count];
                let mut summaries: Vec<Effect> = Vec::with_capacity(components.len());
                for (number, members) in components.iter().enumerate() {
                    for &id in members {
                        component_of[id] = number;
                    }
                    let mut effect = Effect::none();
                    for &id in members {
                        effect.add(&local(id, kept));
                        for to in edges[id].iter().flatten() {
                            let other = component_of[*to];
                            assert_ne!(other, usize::MAX, "callees come first");
                            if other != number {
                                effect.add(&summaries[other]);
                            }
                        }
                    }
                    summaries.push(effect);
                }
                let of_function = |id: usize| &summaries[component_of[id]];
                let function = |symbol: &str| analysis.sym_to_id.get(symbol).copied();
                let clinit = |class: &str| mangle_method_symbol(class, "<clinit>", "()V");

                // What the other tasks can write, and which methods they run. Every thread's body
                // and every shutdown hook goes through one of the two runners.
                let runners: Vec<usize> = [&tasks::RUNNER_SYMBOL, &shutdown::RUNNER_SYMBOL]
                    .into_iter()
                    .filter_map(|runner| function(runner))
                    .collect();
                let mut others = nothing_changes();
                let mut run_by_others = vec![false; count];
                let mut work = runners.clone();
                for &id in &runners {
                    add_change(&mut others, &of_function(id).writes);
                }
                while let Some(id) = work.pop() {
                    if !std::mem::replace(&mut run_by_others[id], true) {
                        work.extend(edges[id].iter().flatten().copied());
                    }
                }
                // What can be written while one of those methods runs: by `main`'s code too.
                let mut everyone = others.clone();
                let mut main = reach::runtime_called_methods(metadata);
                main.push(tasks::MAIN_ENDED_SYMBOL.clone());
                main.extend(
                    metadata
                        .classes
                        .iter()
                        .filter(|c| !reach.class_init.is_lazy(&c.name))
                        .map(|c| clinit(&c.name)),
                );
                // The entry class is initialized before `main`, with what it needs first.
                let mut earlier = vec![program.metadata.entry_class.as_str()];
                let mut seen = FxHashSet::default();
                while let Some(class) = earlier.pop() {
                    if !class.is_empty() && seen.insert(class) {
                        main.push(clinit(class));
                        earlier.extend(metadata.init_predecessors(class));
                    }
                }
                if unseen {
                    main.extend(
                        (0..analysis.funcs.len())
                            .map(symbol)
                            .filter(|s| class_of(s).is_some_and(|c| !is_library_class(c))),
                    );
                }
                for id in main.iter().filter_map(|s| function(s)) {
                    add_change(&mut everyone, &of_function(id).writes);
                }

                // What each instruction of a checked method runs, for those the check asks about.
                let mut numbers: FxHashMap<Change, u32> = FxHashMap::default();
                for (id, func) in analysis.funcs.iter().enumerate() {
                    let symbol = symbol(id);
                    let Some(asked) = asked.get(&symbol) else {
                        continue;
                    };
                    let others = if run_by_others[id] {
                        run_by.insert(symbol.clone());
                        &everyone
                    } else {
                        &others
                    };
                    let mut sites: FxHashMap<u32, Change> = FxHashMap::default();
                    // What an op without a place in the bytecode runs, any instruction may run.
                    let mut anywhere = nothing_changes();
                    for block in func.get_region(ctx).deref(ctx).iter(ctx) {
                        for op in block.deref(ctx).iter(ctx) {
                            let mut effect = Effect::none();
                            effect.writes = own(op, &symbol, kept);
                            // A hand-over of the method's own shows what other tasks wrote.
                            effect.hands_over = threads
                                && !Operation::is_op::<JavaPutFieldOp>(op, ctx)
                                && !Operation::is_op::<JavaPutStaticOp>(op, ctx)
                                && hands_over(op, &symbol);
                            if !no_switch::never_switches(ctx, op) {
                                match analysis.runs(op) {
                                    // A monitor the method itself enters.
                                    Runs::Switch if threads => effect.writes = anything(),
                                    Runs::Switch => {}
                                    Runs::Unknown => effect.writes = anything(),
                                    Runs::Nodes(nodes) => {
                                        for node in &nodes {
                                            if open(node) {
                                                effect.writes = anything();
                                            }
                                            match graph.id(node) {
                                                Some(to) => effect.add(of_function(to)),
                                                None => effect.writes = anything(),
                                            }
                                        }
                                    }
                                }
                            }
                            let writes = effect.with(others);
                            match program.op_locations.get(&op) {
                                Some(site) if asked.contains(&site.bytecode_offset) => add_change(
                                    sites
                                        .entry(site.bytecode_offset)
                                        .or_insert_with(nothing_changes),
                                    &writes,
                                ),
                                Some(_) => {}
                                None => add_change(&mut anywhere, &writes),
                            }
                        }
                    }
                    let sites = sites
                        .into_iter()
                        .map(|(offset, mut writes)| {
                            add_change(&mut writes, &anywhere);
                            let next = u32::try_from(numbers.len()).expect("sets fit a number");
                            let number = *numbers.entry(writes).or_insert_with_key(|writes| {
                                sets.push(writes.clone());
                                next
                            });
                            (offset, number)
                        })
                        .collect();
                    calls.insert(symbol, sites);
                }

                // What the first use of each class runs or waits for.
                let failed: FxHashSet<&str> = program
                    .lift_failures
                    .iter()
                    .map(|f| f.symbol.as_str())
                    .collect();
                let own_initialization = |name: &str| {
                    let mut effect = Effect::none();
                    let has_clinit = metadata.get(name).is_some_and(|info| {
                        info.clinit_symbol.is_some()
                            || info.methods.iter().any(|m| m.name == "<clinit>")
                    });
                    if has_clinit {
                        // A class that is initialized before `main` makes nobody wait.
                        effect.switches = threads && reach.class_init.is_lazy(name);
                        let clinit = clinit(name);
                        if let Some(id) = function(&clinit) {
                            effect.add(of_function(id));
                        } else if failed.contains(clinit.as_str()) {
                            effect.writes = anything();
                        }
                        // Otherwise no guard reaches it, so no first use runs it.
                    }
                    effect
                };
                let mut memo = FxHashMap::default();
                for class in &metadata.classes {
                    initialization(metadata, &class.name, &own_initialization, &mut memo);
                    let effect = &memo[class.name.as_str()];
                    initializations.insert(
                        class.name.clone(),
                        [effect.with(&others), effect.with(&everyone)],
                    );
                }
                found.run_by_others = run_by;
                found.sets = sets;
                found.calls = calls;
                found.initializations = initializations;
            };
            summarize(&NonNullStores::default(), &mut found);
            let values = stored(&found);
            found.never_nulled = found
                .fields
                .iter()
                .filter(|&(key, _)| !values.nullable.contains(key))
                .filter(|&((class, name, descriptor), _)| {
                    !unseen
                        || metadata
                            .resolve_field(class, name, descriptor)
                            .is_some_and(|f| f.field.visibility == Visibility::Private)
                            && metadata.knows_nest_of(class)
                })
                .map(|(_, &number)| number)
                .collect();
            if !values.nonnull.is_empty() {
                summarize(&values.nonnull, &mut found);
            }
        },
    );
    found
}
