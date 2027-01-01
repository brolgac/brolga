//! Facts about fields and parameters that hold everywhere in the program, for the null-check
//! pass.
//!
//! - An instance field is never null when read if every write of it stores a value known
//!   non-null and every constructor of its class assigns it before anything can read it.
//! - A static field is never null when read if only its class's initializer writes it, with
//!   values known non-null, and one store runs on every path through the initializer after
//!   nothing that could read the field or run code outside the initializer.
//! - A parameter of a static method, private method or constructor is never null if every call
//!   of the method passes a value known non-null there and the program holds every call.
//!
//! A static field's rule looks past a quiet call, which runs no code of any class and reads no
//! static field: a concatenation of primitives and strings, and the constructor of a built-in
//! exception, with no argument or a message, on an object the function creates. A constructor
//! that refuses an argument with such an exception stays inert. The refusal ends in a throw, and
//! the rules hold for whatever catches it: a handler's ops are ops of the same function, and a
//! failed initializer leaves a class whose guards throw.
//!
//! A constructor that runs before the store may read static fields other than the one being
//! proven, and may create objects whose constructors are inert in turn. Neither starts a class:
//! that takes a `java.init_class`, which makes a constructor run code.
//!
//! The first run of the null-check pass gathers the premises while it walks each function. It
//! uses no facts, so no fact rests on itself. The facts derived at the end of that run freeze,
//! before inlining moves code between methods, and later runs only use them.
//!
//! Every fact the pass uses leaves a mark that a binary built with proof checks tests at run
//! time: `value_nonnull` on a `java.get_field`, `nonnull` on a `java.get_static`, and the
//! `java_nonnull_params` function attribute.

use std::hash::{Hash, Hasher};

use rustc_hash::{FxHashMap, FxHashSet};

use brolga_frontend::{
    ClassInfo, ClassOrigin, FieldInfo, ProgramMetadata, Visibility,
    hierarchy::is_concatenation,
    java_dialect::{
        JavaBrOp, JavaCCallOp, JavaCheckCastOp, JavaCheckExceptionOp, JavaCondBrOp,
        JavaEnumLabelOp, JavaFieldFactCheckOp, JavaGetFieldOp, JavaGetStaticOp, JavaInitClassOp,
        JavaInstanceOfOp, JavaInvokeInterfaceOp, JavaInvokeSpecialOp, JavaInvokeStaticOp,
        JavaInvokeVirtualOp, JavaLocalLoadOp, JavaLocalStoreOp, JavaNewOp, JavaPutFieldOp,
        JavaPutStaticOp, JavaRefCmpOp, JavaReturnOp, JavaSwitchOp, JavaUpcastOp,
    },
    mangle_method_symbol,
};
use brolga_rt::runtime_writes::{RUNTIME_CLASSES, RUNTIME_WRITTEN_FIELDS, SYSTEM_STREAM_FIELDS};
use pliron::{
    basic_block::BasicBlock,
    builtin::{
        attributes::{IntegerAttr, VecAttr},
        op_interfaces::{
            BranchOpInterface, OneRegionInterface, OneResultInterface, SingleBlockRegionInterface,
            SymbolOpInterface,
        },
        ops::{FuncOp, ModuleOp},
        types::{IntegerType, Signedness},
    },
    context::{Context, Ptr},
    identifier::Identifier,
    linked_list::{ContainsLinkedList, LinkedList},
    op::Op,
    operation::Operation,
    utils::apint::{APInt, bw},
    value::Value,
};

use crate::{
    execution::JavaThreads,
    opt::{
        OpProvenance, decisions::DecisionLog, domtree::DomTree, null_check::CallKind, unwrap_upcast,
    },
};

/// The longest chain of constructor calls followed before giving up. Chains follow the class
/// hierarchy and delegating constructors, so real ones are short.
const MAX_CONSTRUCTOR_CHAIN: usize = 64;

/// A premise a fact rests on. `testing::WrongAnalysis` ignores some, so a test can show that the
/// proof checks catch the wrong fact that results.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum FieldPremise {
    /// Every write of the field stores a value known non-null.
    NonnullWrites,
    /// Neither the runtime nor the compiler writes the field or creates objects of its class
    /// without a constructor.
    NoRuntimeWrites,
    /// The store runs on every path that returns normally.
    StoreOnEveryPath,
    /// `this` does not escape before the store.
    NoEscapeBeforeStore,
    /// The constructor does not read the field before the store.
    NoReadBeforeStore,
    /// A constructor called on `this` before the store keeps `this` to itself and does not read
    /// the field, and each constructor runs a superclass or delegated constructor before it
    /// uses `this`.
    SafeConstructorCalls,
    /// Nothing before the static store can run code outside the initializer or read the field.
    InertPrefix,
    /// A call counts as quiet only when it can run no code of the program: an object is not
    /// converted to a string, and a constructed exception is a built-in one, with no argument or
    /// a message.
    QuietCalls,
    /// A constructor that may start a class runs that class's code.
    NoClassStart,
    /// No constructor that runs before the static store reads the field.
    UnreadByConstructors,
    /// An object a constructor creates, other than a `Throwable`, has an inert constructor.
    InertConstruction,
    /// Every call passes a value known non-null.
    NonnullArguments,
    /// Every call of the method is a call op that resolves to it alone.
    EveryCallSeen,
    /// A store or constructor call counts as one on `this` only when its receiver is `this` on
    /// every execution.
    ExactReceiver,
    /// A constructor call counts as run only on paths where it returned normally.
    NormalCompletion,
}

/// A field, as `ProgramMetadata::resolve_field` resolves an access. Two keys are equal when they
/// name the same declaration.
#[derive(Clone, Copy)]
pub(crate) struct FieldKey<'m> {
    declarer: &'m ClassInfo,
    field: &'m FieldInfo,
}

impl PartialEq for FieldKey<'_> {
    fn eq(&self, other: &Self) -> bool {
        std::ptr::eq(self.field, other.field)
    }
}

impl Eq for FieldKey<'_> {}

impl Hash for FieldKey<'_> {
    fn hash<H: Hasher>(&self, state: &mut H) {
        std::ptr::hash(self.field, state);
    }
}

impl<'m> FieldKey<'m> {
    /// The field an access of `owner.name descriptor` reads or writes, if it resolves to a
    /// field of the access's kind.
    pub(crate) fn resolve(
        metadata: &'m ProgramMetadata,
        owner: &str,
        name: &str,
        descriptor: &str,
        is_static: bool,
    ) -> Option<Self> {
        let resolved = metadata.resolve_field(owner, name, descriptor)?;
        (resolved.is_static == is_static).then_some(Self {
            declarer: resolved.declarer,
            field: resolved.field,
        })
    }

    /// Whether the field holds a reference. Only such a field gets a fact.
    fn is_reference(&self) -> bool {
        matches!(self.field.descriptor.as_bytes().first(), Some(b'L' | b'['))
    }

    /// The declaring class, name and descriptor.
    pub(crate) fn parts(&self) -> (&'m str, &'m str, &'m str) {
        (
            &self.declarer.name,
            &self.field.name,
            &self.field.descriptor,
        )
    }

    /// The field's name for a failed proof check.
    pub(crate) fn display_name(&self) -> String {
        format!("{}.{}", self.declarer.name, self.field.name)
    }
}

/// What a function is to the rules.
#[derive(Clone, Copy)]
enum Role<'m> {
    Constructor(&'m ClassInfo),
    Initializer(&'m ClassInfo),
    Other,
}

/// What may run in a function before an anchor op: every op in a block the anchor's block does
/// not dominate, and the ops before the anchor in its own block.
#[derive(Default)]
struct Before<'m> {
    escape: bool,
    reads: FxHashSet<FieldKey<'m>>,
    calls: Vec<&'m str>,
}

/// What a constructor does with `this`.
struct ConstructorSummary<'m> {
    class: &'m ClassInfo,
    /// Stores of the class's own fields on `this` in a block that dominates every normal
    /// return, each with what may run before it.
    stores: Vec<(FieldKey<'m>, Before<'m>)>,
    /// Calls of another constructor of the same class on `this`, each with what may run
    /// before it.
    delegates: Vec<(&'m str, Before<'m>)>,
    /// Whether a superclass or delegated constructor runs on every normal path, after nothing
    /// but stores into `this`.
    super_first: bool,
    /// Every constructor called on `this`.
    calls: Vec<&'m str>,
    /// Whether every use of `this` is a field access on it, a copy, a comparison, or a
    /// constructor call with `this` only as the receiver.
    contained: bool,
    /// The fields read through `this`.
    reads: FxHashSet<FieldKey<'m>>,
    /// Whether the body may run code other than constructors, writes a static field or
    /// initializes a class.
    effects: bool,
    /// The static fields the body reads.
    static_reads: FxHashSet<FieldKey<'m>>,
    /// The constructors of the objects the body creates.
    builds: Vec<&'m str>,
}

/// One use of `this` by an op.
enum ThisUse<'m> {
    Escape,
    Read(FieldKey<'m>),
    Store(FieldKey<'m>),
    Construct(&'m str),
    Harmless,
}

/// What one run gathers.
#[derive(Default)]
struct Gathered<'m> {
    /// Whether every write of each instance field stores a value known non-null.
    field_writes: FxHashMap<FieldKey<'m>, bool>,
    /// Whether every write of each static field stores a value known non-null. A write outside
    /// the class initializer cannot run before the initializer's anchoring store, because it
    /// would need the initialization guard or code that the store's prefix may not contain.
    static_writes: FxHashMap<FieldKey<'m>, bool>,
    constructors: FxHashMap<&'m str, ConstructorSummary<'m>>,
    /// For each static field, the initializer stores that may anchor a fact, each with the
    /// constructors that run before it and must be inert.
    static_stores: FxHashMap<FieldKey<'m>, Vec<Vec<&'m str>>>,
    /// For each candidate method, whether every call so far passes each argument non-null.
    arguments: FxHashMap<&'m str, Vec<bool>>,
    /// The descriptors, by method name, of calls that may reach a candidate without resolving to
    /// it.
    unseen_calls: FxHashMap<String, FxHashSet<String>>,
}

/// The facts, and the premises the current run gathers for the next.
pub struct FieldFacts<'m> {
    metadata: &'m ProgramMetadata,
    ignored: Vec<FieldPremise>,
    /// The symbols of the methods that the runtime calls.
    hidden: FxHashSet<String>,
    /// Classes the runtime creates objects of, with their superclasses.
    runtime_classes: FxHashSet<&'m str>,
    gathering: bool,
    gathered: Gathered<'m>,
    current: Role<'m>,
    nonnull_fields: FxHashSet<FieldKey<'m>>,
    nonnull_statics: FxHashSet<FieldKey<'m>>,
    nonnull_params: FxHashMap<&'m str, Vec<usize>>,
    java_threads: JavaThreads,
}

impl<'m> FieldFacts<'m> {
    pub fn new(
        metadata: &'m ProgramMetadata,
        ignored: &[FieldPremise],
        java_threads: JavaThreads,
    ) -> Self {
        let mut hidden = crate::reach::runtime_called_methods(metadata);
        hidden.push(crate::upcalls::RUN_SYMBOL.clone());
        let mut runtime_classes = FxHashSet::default();
        for &(name, _) in RUNTIME_CLASSES {
            if let Some(class) = metadata.get(name) {
                runtime_classes
                    .extend(self_and_superclasses(metadata, class).map(|c| c.name.as_str()));
            }
        }
        Self {
            metadata,
            ignored: ignored.to_vec(),
            hidden: hidden.into_iter().collect(),
            runtime_classes,
            gathering: true,
            gathered: Gathered::default(),
            current: Role::Other,
            nonnull_fields: FxHashSet::default(),
            nonnull_statics: FxHashSet::default(),
            nonnull_params: FxHashMap::default(),
            java_threads,
        }
    }

    /// What the function `symbol` is, and its own symbol in the metadata.
    fn role(&self, symbol: &str) -> (Role<'m>, Option<&'m str>) {
        let Some((class, method)) = self.metadata.method_of_symbol(symbol) else {
            return (Role::Other, None);
        };
        let role = if class.clinit_symbol.as_ref() == Some(&method.symbol) {
            Role::Initializer(class)
        } else if method.name == "<init>" {
            Role::Constructor(class)
        } else {
            Role::Other
        };
        (role, Some(&method.symbol))
    }

    /// The symbol of the method `symbol` if it is a candidate: a static method, a private method
    /// or a constructor with a compiled body that no hidden caller calls.
    fn candidate(&self, symbol: &str) -> Option<&'m str> {
        let (class, method) = self.metadata.method_of_symbol(symbol)?;
        let direct =
            method.is_static || method.visibility == Visibility::Private || method.name == "<init>";
        (direct
            && !method.is_abstract
            && !method.is_runtime
            && class.clinit_symbol.as_ref() != Some(&method.symbol)
            && !self.hidden.contains(&method.symbol))
        .then_some(method.symbol.as_str())
    }

    fn checks(&self, premise: FieldPremise) -> bool {
        !self.ignored.contains(&premise)
    }

    pub(crate) fn gathering(&self) -> bool {
        self.gathering
    }

    pub(crate) fn begin_run(&mut self) {
        if self.gathering() {
            self.gathered = Gathered::default();
        }
    }

    /// Derives the facts from what the first run gathered.
    pub(crate) fn end_run(&mut self) {
        if !self.gathering() {
            return;
        }
        match self.java_threads {
            // What one function does cannot interleave with another's.
            JavaThreads::One => {}
            // The facts are program-wide invariants about stores, so interleaving changes none.
            // Another task sees an object under construction only if `this` escaped before the
            // store, which `NoEscapeBeforeStore` refuses. A static fact (`InertPrefix`) holds
            // because another task's guard waits for the initializer to end.
            JavaThreads::Cooperative => {}
        }
        self.nonnull_fields = self.derive_fields();
        self.nonnull_statics = self.derive_statics();
        self.nonnull_params = self.derive_params();
        self.gathering = false;
    }

    /// Starts the walk of the function `symbol`, whose `this` is `this` when it has one.
    pub(crate) fn begin_func(
        &mut self,
        ctx: &Context,
        symbol: &str,
        this: Option<Value>,
        dom: &DomTree,
    ) {
        let (role, symbol) = self.role(symbol);
        self.current = role;
        if !self.gathering() {
            return;
        }
        match (self.current, this) {
            (Role::Constructor(class), Some(this)) => {
                let summary = self.summarize_constructor(ctx, dom, this, class);
                let symbol = symbol.expect("a constructor is a method");
                self.gathered.constructors.insert(symbol, summary);
            }
            (Role::Initializer(class), _) => self.summarize_initializer(ctx, dom, class),
            _ => {}
        }
    }

    /// Records the facts in `log`.
    pub(crate) fn log(&self, log: &mut DecisionLog) {
        if !log.is_on() {
            return;
        }
        log.nonnull_fields = self
            .nonnull_fields
            .iter()
            .map(FieldKey::display_name)
            .collect();
        log.nonnull_statics = self
            .nonnull_statics
            .iter()
            .map(FieldKey::display_name)
            .collect();
        log.nonnull_params = self
            .nonnull_params
            .iter()
            .flat_map(|(symbol, params)| params.iter().map(|&i| ((*symbol).to_owned(), i)))
            .collect();
    }

    /// The parameters of `symbol` every call passes non-null, by entry argument index.
    pub(crate) fn nonnull_params(&self, symbol: &str) -> &[usize] {
        self.nonnull_params.get(symbol).map_or(&[], Vec::as_slice)
    }

    /// Puts a `java.field_fact_check` before each normal return of every constructor whose class
    /// declares a field with a fact, one per field. A constructor's own class, not a subclass,
    /// assigns the fields it declares, so the check reads them where the fact says they are set.
    pub(crate) fn insert_constructor_checks(
        &self,
        ctx: &mut Context,
        module: ModuleOp,
        provenance: &mut OpProvenance<'_>,
    ) {
        let mut fields: FxHashMap<&str, Vec<&FieldInfo>> = FxHashMap::default();
        for key in &self.nonnull_fields {
            fields
                .entry(key.declarer.name.as_str())
                .or_default()
                .push(key.field);
        }
        if fields.is_empty() {
            return;
        }
        for declared in fields.values_mut() {
            declared.sort_by(|a, b| (&a.name, &a.descriptor).cmp(&(&b.name, &b.descriptor)));
        }
        let funcs: Vec<FuncOp> = module
            .get_body(ctx, 0)
            .deref(ctx)
            .iter(ctx)
            .filter_map(|op| Operation::get_op::<FuncOp>(op, ctx))
            .collect();
        for func in funcs {
            let symbol = func.get_symbol_name(ctx).to_string();
            let (Role::Constructor(class), _) = self.role(&symbol) else {
                continue;
            };
            let Some(declared) = fields.get(class.name.as_str()) else {
                continue;
            };
            let region = func.get_region(ctx);
            let this = func.get_entry_block(ctx).deref(ctx).get_argument(0);
            let returns: Vec<Ptr<Operation>> = region
                .deref(ctx)
                .iter(ctx)
                .filter_map(|bb| bb.deref(ctx).get_tail())
                .filter(|&op| Operation::is_op::<JavaReturnOp>(op, ctx))
                .collect();
            for ret in returns {
                for field in declared {
                    let check = JavaFieldFactCheckOp::new(
                        ctx,
                        this,
                        class.name.as_str(),
                        field.name.as_str(),
                        field.descriptor.as_str(),
                    );
                    check.get_operation().insert_before(ctx, ret);
                    provenance.replace(ret, check.get_operation());
                }
            }
        }
    }

    pub(crate) fn field_nonnull(&self, key: &FieldKey<'m>) -> bool {
        self.nonnull_fields.contains(key)
    }

    pub(crate) fn static_nonnull(&self, key: &FieldKey<'m>) -> bool {
        self.nonnull_statics.contains(key)
    }

    /// A `putfield` of `key` storing a value known non-null or not.
    pub(crate) fn write_field(&mut self, key: FieldKey<'m>, nonnull: bool) {
        if self.gathering() && key.is_reference() {
            *self.gathered.field_writes.entry(key).or_insert(true) &= nonnull;
        }
    }

    /// A `putstatic` of `key` storing a value known non-null or not.
    pub(crate) fn write_static(&mut self, key: FieldKey<'m>, nonnull: bool) {
        if self.gathering() && key.is_reference() {
            *self.gathered.static_writes.entry(key).or_insert(true) &= nonnull;
        }
    }

    /// A call of `name descriptor` that runs exactly `callee` when it is `Some`, passing
    /// arguments known non-null or not. A static or special call that runs no compiled body
    /// reaches no candidate, since resolution names its one target. A dispatched one may reach
    /// any method of its name and descriptor.
    pub(crate) fn call(
        &mut self,
        name: &str,
        descriptor: &str,
        kind: CallKind,
        callee: Option<&str>,
        arguments: impl Iterator<Item = bool>,
    ) {
        if !self.gathering() {
            return;
        }
        match callee {
            Some(callee) => {
                let Some(callee) = self.candidate(callee) else {
                    return;
                };
                match self.gathered.arguments.get_mut(callee) {
                    Some(known) => {
                        for (k, a) in known.iter_mut().zip(arguments) {
                            *k &= a;
                        }
                    }
                    None => {
                        self.gathered.arguments.insert(callee, arguments.collect());
                    }
                }
            }
            None if kind != CallKind::Dispatched => {}
            None => {
                let unseen = &mut self.gathered.unseen_calls;
                match unseen.get_mut(name) {
                    Some(descriptors) if descriptors.contains(descriptor) => {}
                    Some(descriptors) => {
                        descriptors.insert(descriptor.to_owned());
                    }
                    None => {
                        let descriptors = std::iter::once(descriptor.to_owned()).collect();
                        unseen.insert(name.to_owned(), descriptors);
                    }
                }
            }
        }
    }

    fn resolve(
        &self,
        owner: &str,
        name: &str,
        descriptor: &str,
        is_static: bool,
    ) -> Option<FieldKey<'m>> {
        FieldKey::resolve(self.metadata, owner, name, descriptor, is_static)
    }

    /// Whether the runtime or the compiler may write `key` or create an object holding it
    /// without a constructor.
    fn runtime_written(&self, key: &FieldKey<'m>) -> bool {
        let class = key.declarer.name.as_str();
        key.declarer.origin != ClassOrigin::User
            || self.runtime_classes.contains(class)
            || RUNTIME_WRITTEN_FIELDS.iter().any(|f| {
                f.class == class && f.name == key.field.name && f.descriptor == key.field.descriptor
            })
            || (class == crate::lowering::CLS_SYSTEM
                && SYSTEM_STREAM_FIELDS
                    .iter()
                    .any(|&(n, d)| n == key.field.name && d == key.field.descriptor))
    }

    fn summarize_constructor(
        &self,
        ctx: &Context,
        dom: &DomTree,
        this: Value,
        class: &'m ClassInfo,
    ) -> ConstructorSummary<'m> {
        let aliases = this_aliases(ctx, dom, this);
        let returns = normal_returns(ctx, dom);
        let own_chain: FxHashSet<&str> = self_and_superclasses(self.metadata, class)
            .map(|c| c.name.as_str())
            .collect();
        let mut summary = ConstructorSummary {
            class,
            stores: Vec::new(),
            delegates: Vec::new(),
            super_first: class.super_name.is_none(),
            calls: Vec::new(),
            contained: true,
            reads: FxHashSet::default(),
            effects: false,
            static_reads: FxHashSet::default(),
            builds: Vec::new(),
        };
        // Each block's uses of `this`, in op order, with the op that makes each.
        let mut uses: FxHashMap<Ptr<BasicBlock>, Vec<(Ptr<Operation>, ThisUse<'m>)>> =
            FxHashMap::default();
        for &bb in &dom.rpo {
            let block_uses = uses.entry(bb).or_default();
            for op in bb.deref(ctx).iter(ctx) {
                let u = self.use_of_this(ctx, op, &aliases);
                match self.constructor_op(ctx, op, &u) {
                    ConstructorOp::Inert => {}
                    ConstructorOp::Reads(key) => {
                        summary.static_reads.insert(key);
                    }
                    ConstructorOp::Builds(target) => summary.builds.push(target),
                    ConstructorOp::Runs => summary.effects = true,
                }
                match &u {
                    None => continue,
                    Some(ThisUse::Escape) => summary.contained = false,
                    Some(ThisUse::Read(key)) => {
                        summary.contained &= own_chain.contains(key.declarer.name.as_str());
                        summary.reads.insert(*key);
                    }
                    Some(ThisUse::Construct(target)) => summary.calls.push(target),
                    Some(ThisUse::Store(_) | ThisUse::Harmless) => {}
                }
                block_uses.push((op, u.expect("a use was matched")));
            }
        }
        // The block where the constructor call `anchor`, in `bb`, has returned normally. A check
        // right after it leads there on its normal edge, and its handler path runs while the call
        // has not completed. A store to `this` never throws, so it completes in its own block.
        let completed = |bb: Ptr<BasicBlock>, anchor: Ptr<Operation>| -> Ptr<BasicBlock> {
            match anchor.deref(ctx).get_next() {
                Some(next)
                    if Operation::is_op::<JavaCheckExceptionOp>(next, ctx)
                        && self.checks(FieldPremise::NormalCompletion) =>
                {
                    next.deref(ctx).get_successor(0)
                }
                _ => bb,
            }
        };
        // What runs before `anchor` in `bb` on some path to a normal return, where `done` is the
        // block in which the anchor has completed.
        let before = |bb: Ptr<BasicBlock>,
                      anchor: Ptr<Operation>,
                      done: Ptr<BasicBlock>|
         -> Option<Before<'m>> {
            let on_every_path = returns.iter().all(|&r| dom.dominates(done, r));
            if !on_every_path && self.checks(FieldPremise::StoreOnEveryPath) {
                return None;
            }
            let mut b = Before::default();
            let mut add = |u: &ThisUse<'m>| match u {
                ThisUse::Escape => b.escape = true,
                ThisUse::Read(key) => {
                    b.reads.insert(*key);
                }
                ThisUse::Construct(target) => b.calls.push(target),
                ThisUse::Store(_) | ThisUse::Harmless => {}
            };
            for &blk in &dom.rpo {
                if blk != bb && !dom.dominates(done, blk) {
                    uses[&blk].iter().for_each(|(_, u)| add(u));
                }
            }
            uses[&bb]
                .iter()
                .take_while(|(op, _)| *op != anchor)
                .for_each(|(_, u)| add(u));
            Some(b)
        };
        for &bb in &dom.rpo {
            for (op, u) in &uses[&bb] {
                match u {
                    ThisUse::Store(key) if std::ptr::eq(key.declarer, class) => {
                        if let Some(b) = before(bb, *op, bb) {
                            summary.stores.push((*key, b));
                        }
                    }
                    ThisUse::Construct(target) => {
                        let b = before(bb, *op, completed(bb, *op));
                        if b.as_ref()
                            .is_some_and(|b| !b.escape && b.reads.is_empty() && b.calls.is_empty())
                        {
                            summary.super_first = true;
                        }
                        let same_class = matches!(
                            self.role(target),
                            (Role::Constructor(c), _) if std::ptr::eq(c, class)
                        );
                        if same_class && let Some(b) = b {
                            summary.delegates.push((target, b));
                        }
                    }
                    _ => {}
                }
            }
        }
        summary
    }

    /// What `op`, whose use of `this` is `this_use`, does in a constructor besides that use.
    fn constructor_op(
        &self,
        ctx: &Context,
        op: Ptr<Operation>,
        this_use: &Option<ThisUse<'m>>,
    ) -> ConstructorOp<'m> {
        // A constructor called on `this` is followed through the summary's `calls`.
        if matches!(this_use, Some(ThisUse::Construct(_))) || self.quiet_call(ctx, op) {
            return ConstructorOp::Inert;
        }
        if let Some((class, target)) = self.construction(ctx, op) {
            if self.checks(FieldPremise::InertConstruction) {
                return ConstructorOp::Builds(target);
            }
            // A `Throwable`'s constructor stays with `QuietCalls`.
            if !self.metadata.is_subtype(&class, "java/lang/Throwable") {
                return ConstructorOp::Inert;
            }
        }
        match effect_of(ctx, op) {
            None => ConstructorOp::Inert,
            // A read starts no class by itself: the guard that would is an op of its own.
            Some(Effect::ReadStatic) => self
                .static_read(ctx, op)
                .map_or(ConstructorOp::Runs, ConstructorOp::Reads),
            Some(Effect::Init) if !self.checks(FieldPremise::NoClassStart) => ConstructorOp::Inert,
            Some(
                Effect::Invoke
                | Effect::CCall
                | Effect::WriteStatic
                | Effect::Init
                | Effect::EnumLabel,
            ) => ConstructorOp::Runs,
        }
    }

    /// The field a `java.get_static` reads.
    fn static_read(&self, ctx: &Context, op: Ptr<Operation>) -> Option<FieldKey<'m>> {
        let g = Operation::get_op::<JavaGetStaticOp>(op, ctx)
            .expect("only java.get_static reads a static field");
        self.resolve(&g.owner(ctx), &g.name(ctx), &g.descriptor(ctx), true)
    }

    /// For a constructor call on an object of exactly its class that the function creates, the
    /// class and the constructor.
    fn construction(&self, ctx: &Context, op: Ptr<Operation>) -> Option<(String, &'m str)> {
        let c = Operation::get_op::<JavaInvokeSpecialOp>(op, ctx)?;
        let owner = created_by_init(ctx, op)?;
        let target = self
            .metadata
            .special_call_target(&owner, "<init>", &c.descriptor(ctx))?;
        Some((owner, target.method.symbol.as_str()))
    }

    /// Whether `op` is a call that runs no code of any class and reads no static field, though
    /// it may allocate or throw. A concatenation formats primitives and reads strings in the
    /// runtime. A built-in exception has no subclass's `fillInStackTrace` when the object is
    /// exactly of its class, and only a cause makes its constructor call `toString`.
    fn quiet_call(&self, ctx: &Context, op: Ptr<Operation>) -> bool {
        let exact = self.checks(FieldPremise::QuietCalls);
        if let Some(c) = Operation::get_op::<JavaInvokeStaticOp>(op, ctx) {
            let owner = c.owner(ctx);
            let name = c.name(ctx);
            // The lifter converts any other reference to a string before the call.
            return is_concatenation(&owner, &name)
                || (!exact && owner == "java/lang/String" && name == "valueOf");
        }
        let Some(c) = Operation::get_op::<JavaInvokeSpecialOp>(op, ctx) else {
            return false;
        };
        let Some(owner) = created_by_init(ctx, op) else {
            return false;
        };
        if exact {
            self.metadata.is_builtin_exception(&owner)
                && matches!(c.descriptor(ctx).as_str(), "()V" | "(Ljava/lang/String;)V")
        } else {
            self.metadata.is_subtype(&owner, "java/lang/Throwable")
        }
    }

    /// How `op` uses `this`, when one of its operands is an alias of it.
    fn use_of_this(
        &self,
        ctx: &Context,
        op: Ptr<Operation>,
        aliases: &Aliases,
    ) -> Option<ThisUse<'m>> {
        let operands: Vec<Value> = op.deref(ctx).operands().collect();
        if !operands.iter().any(|v| aliases.may.contains(v)) {
            return None;
        }
        let is_alias = |i: usize| aliases.may.contains(&operands[i]);
        let is_this = |i: usize| {
            aliases.must.contains(&operands[i])
                || (!self.checks(FieldPremise::ExactReceiver) && is_alias(i))
        };
        if let Some(p) = Operation::get_op::<JavaPutFieldOp>(op, ctx) {
            if is_alias(1) {
                return Some(ThisUse::Escape);
            }
            // A store through a value that may be another object leaks nothing, and the null-check
            // pass records it with every other write of the field.
            if !is_this(0) {
                return Some(ThisUse::Harmless);
            }
            let key = self.resolve(&p.owner(ctx), &p.name(ctx), &p.descriptor(ctx), false);
            return Some(key.map_or(ThisUse::Escape, ThisUse::Store));
        }
        if let Some(g) = Operation::get_op::<JavaGetFieldOp>(op, ctx) {
            let key = self.resolve(&g.owner(ctx), &g.name(ctx), &g.descriptor(ctx), false);
            return Some(key.map_or(ThisUse::Escape, ThisUse::Read));
        }
        if let Some(c) = Operation::get_op::<JavaInvokeSpecialOp>(op, ctx)
            && c.name(ctx) == "<init>"
            && is_this(0)
            && !(1..operands.len()).any(is_alias)
        {
            let target = self
                .metadata
                .special_call_target(&c.owner(ctx), "<init>", &c.descriptor(ctx))
                .map(|r| r.method.symbol.as_str());
            return Some(target.map_or(ThisUse::Escape, ThisUse::Construct));
        }
        let harmless = Operation::is_op::<JavaUpcastOp>(op, ctx)
            || Operation::is_op::<JavaCheckCastOp>(op, ctx)
            || Operation::is_op::<JavaInstanceOfOp>(op, ctx)
            || Operation::is_op::<JavaLocalStoreOp>(op, ctx)
            || Operation::is_op::<JavaRefCmpOp>(op, ctx)
            || forwarded_operands(ctx, op).is_some();
        Some(if harmless {
            ThisUse::Harmless
        } else {
            ThisUse::Escape
        })
    }

    /// Records, for each static field of `class`, the stores in its initializer that may anchor
    /// a fact.
    fn summarize_initializer(&mut self, ctx: &Context, dom: &DomTree, class: &'m ClassInfo) {
        let returns = normal_returns(ctx, dom);
        // Initializing `class` first initializes the classes in its closure, while `class` is
        // already in progress. Their initializers could read its fields.
        let closure_runs_nothing = self.metadata.init_closure(&class.name).iter().all(|&c| {
            c == class.name
                || self
                    .metadata
                    .get(c)
                    .is_none_or(|i| i.clinit_symbol.is_none())
        });
        let mut ops_by_block: FxHashMap<Ptr<BasicBlock>, Vec<(Ptr<Operation>, Prefix<'m>)>> =
            FxHashMap::default();
        for &bb in &dom.rpo {
            let ops = ops_by_block.entry(bb).or_default();
            for op in bb.deref(ctx).iter(ctx) {
                ops.push((op, self.prefix_op(ctx, op, class)));
            }
        }
        let mut found: Vec<(FieldKey<'m>, Vec<&'m str>)> = Vec::new();
        for &bb in &dom.rpo {
            for (idx, (op, _)) in ops_by_block[&bb].iter().enumerate() {
                let Some(p) = Operation::get_op::<JavaPutStaticOp>(*op, ctx) else {
                    continue;
                };
                let Some(key) = self.resolve(&p.owner(ctx), &p.name(ctx), &p.descriptor(ctx), true)
                else {
                    continue;
                };
                if !std::ptr::eq(key.declarer, class) {
                    continue;
                }
                let on_every_path = returns.iter().all(|&r| dom.dominates(bb, r));
                if !on_every_path && self.checks(FieldPremise::StoreOnEveryPath) {
                    continue;
                }
                let mut required = Vec::new();
                let earlier = dom
                    .rpo
                    .iter()
                    .filter(|&&blk| blk != bb && !dom.dominates(bb, blk))
                    .flat_map(|blk| ops_by_block[blk].iter())
                    .chain(ops_by_block[&bb][..idx].iter());
                let mut inert = closure_runs_nothing;
                for (_, prefix) in earlier {
                    match prefix {
                        Prefix::Inert => {}
                        Prefix::Reads(read) => inert &= *read != key,
                        Prefix::Constructs(target) => required.push(*target),
                        Prefix::Runs => inert = false,
                    }
                }
                if inert || !self.checks(FieldPremise::InertPrefix) {
                    found.push((key, required));
                }
            }
        }
        for (key, required) in found {
            self.gathered
                .static_stores
                .entry(key)
                .or_default()
                .push(required);
        }
    }

    /// What `op` can do when it runs in `class`'s initializer before a static store.
    fn prefix_op(&self, ctx: &Context, op: Ptr<Operation>, class: &ClassInfo) -> Prefix<'m> {
        if self.quiet_call(ctx, op) {
            return Prefix::Inert;
        }
        if let Some(c) = Operation::get_op::<JavaInvokeSpecialOp>(op, ctx)
            && c.name(ctx) == "<init>"
        {
            return self
                .metadata
                .special_call_target(&c.owner(ctx), "<init>", &c.descriptor(ctx))
                .map_or(Prefix::Runs, |r| {
                    Prefix::Constructs(r.method.symbol.as_str())
                });
        }
        match effect_of(ctx, op) {
            // A write reads nothing.
            None | Some(Effect::WriteStatic) => Prefix::Inert,
            // C can call back, and the callback runs any code. A label can run its enum's
            // initializer and `values()`.
            Some(Effect::Invoke | Effect::CCall | Effect::EnumLabel) => Prefix::Runs,
            Some(Effect::ReadStatic) => self
                .static_read(ctx, op)
                .map_or(Prefix::Runs, Prefix::Reads),
            Some(Effect::Init) => {
                let i = Operation::get_op::<JavaInitClassOp>(op, ctx)
                    .expect("only java.init_class initializes a class");
                if i.class_name(ctx) == class.name {
                    Prefix::Inert
                } else {
                    Prefix::Runs
                }
            }
        }
    }

    fn derive_fields(&self) -> FxHashSet<FieldKey<'m>> {
        let g = &self.gathered;
        let mut constructors_of: FxHashMap<&str, Vec<&'m str>> = FxHashMap::default();
        for (&symbol, summary) in &g.constructors {
            constructors_of
                .entry(summary.class.name.as_str())
                .or_default()
                .push(symbol);
        }
        // A constructor that uses `this` before a superclass constructor runs, or may skip it,
        // exposes the fields of every class above its own before their constructors assign them.
        let mut exposed: FxHashSet<&str> = FxHashSet::default();
        if self.checks(FieldPremise::SafeConstructorCalls) {
            for summary in g.constructors.values().filter(|s| !s.super_first) {
                let superclasses = self_and_superclasses(self.metadata, summary.class).skip(1);
                exposed.extend(superclasses.map(|c| c.name.as_str()));
            }
        }
        let mut memo = Memo::default();
        let mut out = FxHashSet::default();
        for (key, &all_nonnull) in &g.field_writes {
            if !all_nonnull && self.checks(FieldPremise::NonnullWrites) {
                continue;
            }
            if self.runtime_written(key) && self.checks(FieldPremise::NoRuntimeWrites) {
                continue;
            }
            if exposed.contains(key.declarer.name.as_str()) {
                continue;
            }
            let Some(constructors) = constructors_of.get(key.declarer.name.as_str()) else {
                continue;
            };
            if constructors
                .iter()
                .all(|c| self.assigns(c, key, &mut memo, 0))
            {
                out.insert(*key);
            }
        }
        out
    }

    /// Whether the constructor `symbol` assigns `key` before anything can read it, itself or
    /// through a delegated constructor.
    fn assigns(&self, symbol: &str, key: &FieldKey<'m>, memo: &mut Memo<'m>, depth: usize) -> bool {
        let Some(summary) = self.gathered.constructors.get(symbol) else {
            return false;
        };
        let ok = |b: &Before<'m>, memo: &mut Memo<'m>| {
            (!b.escape || !self.checks(FieldPremise::NoEscapeBeforeStore))
                && (!b.reads.contains(key) || !self.checks(FieldPremise::NoReadBeforeStore))
                && (!self.checks(FieldPremise::SafeConstructorCalls)
                    || b.calls.iter().all(|c| self.keeps_this(c, key, memo, 0)))
        };
        summary.stores.iter().any(|(k, b)| k == key && ok(b, memo))
            || (depth < MAX_CONSTRUCTOR_CHAIN
                && summary
                    .delegates
                    .iter()
                    .any(|(g, b)| ok(b, memo) && self.assigns(g, key, memo, depth + 1)))
    }

    /// Whether the constructor `symbol`, and every constructor it calls on `this`, keeps `this`
    /// to itself and does not read `key`. A cycle or an unknown constructor answers false.
    fn keeps_this(
        &self,
        symbol: &'m str,
        key: &FieldKey<'m>,
        memo: &mut Memo<'m>,
        depth: usize,
    ) -> bool {
        if is_object_init(symbol) {
            return true;
        }
        if let Some(&known) = memo.keeps_this.get(&(symbol, *key)) {
            return known;
        }
        memo.keeps_this.insert((symbol, *key), false);
        let known = depth < MAX_CONSTRUCTOR_CHAIN
            && self.gathered.constructors.get(symbol).is_some_and(|s| {
                s.contained
                    && !s.reads.contains(key)
                    && s.calls
                        .iter()
                        .all(|c| self.keeps_this(c, key, memo, depth + 1))
            });
        memo.keeps_this.insert((symbol, *key), known);
        known
    }

    /// The inert constructors, each with the static fields it and the constructors below it
    /// read. A constructor is inert if it keeps `this` to itself, runs no code, and every
    /// constructor it calls, on `this` or on an object it creates, is inert. The levels are
    /// built from the constructors that call none, so a cycle is never inert, and there are at
    /// most [`MAX_CONSTRUCTOR_CHAIN`] of them. The result is the same in any order.
    fn inert_constructors(&self) -> FxHashMap<&'m str, FxHashSet<FieldKey<'m>>> {
        let constructors = &self.gathered.constructors;
        let below = |s: &ConstructorSummary<'m>| -> Vec<&'m str> {
            s.calls
                .iter()
                .chain(&s.builds)
                .copied()
                .filter(|c| !is_object_init(c))
                .collect()
        };
        let mut waiting: FxHashMap<&'m str, usize> = FxHashMap::default();
        let mut callers: FxHashMap<&'m str, Vec<&'m str>> = FxHashMap::default();
        let mut level: Vec<&'m str> = Vec::new();
        for (&symbol, summary) in constructors {
            if !summary.contained || summary.effects {
                continue;
            }
            let called = below(summary);
            if called.is_empty() {
                level.push(symbol);
                continue;
            }
            waiting.insert(symbol, called.len());
            for c in called {
                callers.entry(c).or_default().push(symbol);
            }
        }
        let mut inert: FxHashMap<&'m str, FxHashSet<FieldKey<'m>>> = FxHashMap::default();
        for _ in 0..MAX_CONSTRUCTOR_CHAIN {
            let mut next = Vec::new();
            for symbol in level {
                let summary = &constructors[symbol];
                let mut reads = summary.static_reads.clone();
                for c in below(summary) {
                    reads.extend(&inert[c]);
                }
                inert.insert(symbol, reads);
                for &caller in callers.get(symbol).into_iter().flatten() {
                    let left = waiting
                        .get_mut(caller)
                        .expect("a caller waits for its calls");
                    *left -= 1;
                    if *left == 0 {
                        next.push(caller);
                    }
                }
            }
            level = next;
        }
        inert
    }

    fn derive_statics(&self) -> FxHashSet<FieldKey<'m>> {
        let g = &self.gathered;
        let inert = self.inert_constructors();
        let mut out = FxHashSet::default();
        for (key, &all_nonnull) in &g.static_writes {
            if !all_nonnull && self.checks(FieldPremise::NonnullWrites) {
                continue;
            }
            if self.runtime_written(key) && self.checks(FieldPremise::NoRuntimeWrites) {
                continue;
            }
            let Some(stores) = g.static_stores.get(key) else {
                continue;
            };
            let anchored = stores.iter().any(|required| {
                !self.checks(FieldPremise::InertPrefix)
                    || required.iter().all(|&c| {
                        is_object_init(c)
                            || inert.get(c).is_some_and(|reads| {
                                !reads.contains(key)
                                    || !self.checks(FieldPremise::UnreadByConstructors)
                            })
                    })
            });
            if anchored {
                out.insert(*key);
            }
        }
        out
    }

    fn derive_params(&self) -> FxHashMap<&'m str, Vec<usize>> {
        let g = &self.gathered;
        g.arguments
            .iter()
            .filter(|(symbol, _)| {
                let (_, method) = self
                    .metadata
                    .method_of_symbol(symbol)
                    .expect("a candidate is a method");
                let unseen = g
                    .unseen_calls
                    .get(&method.name)
                    .is_some_and(|descriptors| descriptors.contains(&method.descriptor));
                !unseen || !self.checks(FieldPremise::EveryCallSeen)
            })
            .map(|(&symbol, known)| {
                let proven = known
                    .iter()
                    .enumerate()
                    .filter(|&(_, &k)| k || !self.checks(FieldPremise::NonnullArguments))
                    .map(|(i, _)| i)
                    .collect();
                (symbol, proven)
            })
            .collect()
    }
}

/// Answers already computed while deriving one run's facts.
#[derive(Default)]
struct Memo<'m> {
    keeps_this: FxHashMap<(&'m str, FieldKey<'m>), bool>,
}

/// What an op does in a constructor, apart from how it uses `this`.
enum ConstructorOp<'m> {
    Inert,
    Reads(FieldKey<'m>),
    /// Calls this constructor on an object the function creates.
    Builds(&'m str),
    Runs,
}

/// What an op in a class initializer can do before a static store.
enum Prefix<'m> {
    Inert,
    Reads(FieldKey<'m>),
    Constructs(&'m str),
    Runs,
}

/// `class` and each of its superclasses, nearest first. The walk ends at a class with no
/// superclass, so its length is the hierarchy's depth.
fn self_and_superclasses<'m>(
    metadata: &'m ProgramMetadata,
    class: &'m ClassInfo,
) -> impl Iterator<Item = &'m ClassInfo> {
    std::iter::successors(Some(class), |c| {
        c.super_name.as_deref().and_then(|s| metadata.get(s))
    })
}

fn is_object_init(symbol: &str) -> bool {
    symbol == mangle_method_symbol("java/lang/Object", "<init>", "()V")
}

/// The class of the object `op` initializes, when `op` calls `<init>` on a `java.new` of the
/// class it names.
fn created_by_init(ctx: &Context, op: Ptr<Operation>) -> Option<String> {
    let c = Operation::get_op::<JavaInvokeSpecialOp>(op, ctx)?;
    if c.name(ctx) != "<init>" {
        return None;
    }
    let receiver = unwrap_upcast(ctx, op.deref(ctx).get_operand(0));
    let new = Operation::get_op::<JavaNewOp>(receiver.defining_op()?, ctx)?;
    let owner = c.owner(ctx);
    (new.class_name(ctx) == owner).then_some(owner)
}

/// How an op runs code, or touches a class or a static field.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum Effect {
    Invoke,
    CCall,
    ReadStatic,
    WriteStatic,
    Init,
    EnumLabel,
}

/// Makes [`effect_of`], which `prefix_op` and `constructor_op` decide by, and the names of the ops
/// it knows, which the test of the dialect's ops reads.
macro_rules! effects {
    ($($op:ident => $effect:ident,)*) => {
        fn effect_of(ctx: &Context, op: Ptr<Operation>) -> Option<Effect> {
            $(if Operation::is_op::<$op>(op, ctx) {
                return Some(Effect::$effect);
            })*
            None
        }

        #[cfg(test)]
        const EFFECT_OPS: &[&str] = &[$(stringify!($op)),*];
    };
}

effects! {
    JavaInvokeStaticOp => Invoke,
    JavaInvokeSpecialOp => Invoke,
    JavaInvokeVirtualOp => Invoke,
    JavaInvokeInterfaceOp => Invoke,
    JavaCCallOp => CCall,
    JavaGetStaticOp => ReadStatic,
    JavaPutStaticOp => WriteStatic,
    JavaInitClassOp => Init,
    JavaEnumLabelOp => EnumLabel,
}

/// The blocks that end in a normal return.
fn normal_returns(ctx: &Context, dom: &DomTree) -> Vec<Ptr<BasicBlock>> {
    dom.rpo
        .iter()
        .copied()
        .filter(|&bb| {
            bb.deref(ctx)
                .get_terminator(ctx)
                .is_some_and(|t| Operation::is_op::<JavaReturnOp>(t, ctx))
        })
        .collect()
}

/// The values that may be `this`, and those that are `this` on every execution.
struct Aliases {
    /// The entry argument, its casts, loads of slots it was stored to, and block arguments an
    /// edge forwards it to.
    may: FxHashSet<Value>,
    /// The entry argument, its casts, and block arguments every edge forwards one of these to.
    /// A slot load is never included. Local promotion has already replaced the loads of a slot
    /// stored once, which covers `this` in slot 0.
    must: FxHashSet<Value>,
}

fn this_aliases(ctx: &Context, dom: &DomTree, this: Value) -> Aliases {
    Aliases {
        may: may_be_this(ctx, dom, this),
        must: must_be_this(ctx, dom, this),
    }
}

fn must_be_this(ctx: &Context, dom: &DomTree, this: Value) -> FxHashSet<Value> {
    let mut must: FxHashSet<Value> = FxHashSet::default();
    must.insert(this);
    // Each pass that changes nothing ends the loop, and each other pass adds a value, so the
    // passes are bounded by the function's casts and block arguments.
    loop {
        let before = must.len();
        for &bb in &dom.rpo {
            let preds = dom.preds(bb);
            if !preds.is_empty() {
                let args: Vec<Value> = bb.deref(ctx).arguments().collect();
                for (i, &arg) in args.iter().enumerate() {
                    let every_edge = preds.iter().all(|&p| {
                        let term = p
                            .deref(ctx)
                            .get_terminator(ctx)
                            .expect("a predecessor ends in a terminator");
                        forwarded_operands(ctx, term)
                            .expect("a block with arguments is reached only by branches")
                            .iter()
                            .filter(|(succ, _)| *succ == bb)
                            .all(|(_, forwarded)| must.contains(&forwarded[i]))
                    });
                    if every_edge {
                        must.insert(arg);
                    }
                }
            }
            for op in bb.deref(ctx).iter(ctx) {
                if (Operation::is_op::<JavaUpcastOp>(op, ctx)
                    || Operation::is_op::<JavaCheckCastOp>(op, ctx))
                    && must.contains(&op.deref(ctx).get_operand(0))
                {
                    must.insert(op.deref(ctx).get_result(0));
                }
            }
        }
        if must.len() == before {
            return must;
        }
    }
}

fn may_be_this(ctx: &Context, dom: &DomTree, this: Value) -> FxHashSet<Value> {
    let mut values: FxHashSet<Value> = FxHashSet::default();
    values.insert(this);
    let mut slots: FxHashSet<u16> = FxHashSet::default();
    // Each pass that changes nothing ends the loop, and each other pass adds a value or a slot,
    // so the passes are bounded by the function's values and slots.
    loop {
        let before = (values.len(), slots.len());
        for &bb in &dom.rpo {
            for op in bb.deref(ctx).iter(ctx) {
                if let Some(s) = Operation::get_op::<JavaLocalStoreOp>(op, ctx) {
                    if values.contains(&op.deref(ctx).get_operand(0)) {
                        slots.insert(s.slot(ctx));
                    }
                } else if let Some(l) = Operation::get_op::<JavaLocalLoadOp>(op, ctx) {
                    if slots.contains(&l.slot(ctx)) {
                        values.insert(l.get_result(ctx));
                    }
                } else if Operation::is_op::<JavaUpcastOp>(op, ctx)
                    || Operation::is_op::<JavaCheckCastOp>(op, ctx)
                {
                    if values.contains(&op.deref(ctx).get_operand(0)) {
                        values.insert(op.deref(ctx).get_result(0));
                    }
                } else if let Some(edges) = forwarded_operands(ctx, op) {
                    for (succ, forwarded) in edges {
                        let args: Vec<Value> = succ.deref(ctx).arguments().collect();
                        for (a, f) in args.iter().zip(forwarded) {
                            if values.contains(&f) {
                                values.insert(*a);
                            }
                        }
                    }
                }
            }
        }
        if (values.len(), slots.len()) == before {
            return values;
        }
    }
}

/// For a branch, each successor with the values the branch forwards to its arguments.
fn forwarded_operands(
    ctx: &Context,
    op: Ptr<Operation>,
) -> Option<Vec<(Ptr<BasicBlock>, Vec<Value>)>> {
    let n = op.deref(ctx).get_num_successors();
    let edge = |i: usize| -> Option<Vec<Value>> {
        if let Some(br) = Operation::get_op::<JavaBrOp>(op, ctx) {
            Some(br.successor_operands(ctx, i))
        } else if let Some(cbr) = Operation::get_op::<JavaCondBrOp>(op, ctx) {
            Some(cbr.successor_operands(ctx, i))
        } else {
            Operation::get_op::<JavaSwitchOp>(op, ctx).map(|sw| sw.successor_operands(ctx, i))
        }
    };
    if !(Operation::is_op::<JavaBrOp>(op, ctx)
        || Operation::is_op::<JavaCondBrOp>(op, ctx)
        || Operation::is_op::<JavaSwitchOp>(op, ctx))
    {
        return None;
    }
    Some(
        (0..n)
            .map(|i| {
                (
                    op.deref(ctx).get_successor(i),
                    edge(i).expect("the op is a branch"),
                )
            })
            .collect(),
    )
}

const NONNULL_PARAMS_ATTR: &str = "java_nonnull_params";

fn nonnull_params_key() -> Identifier {
    NONNULL_PARAMS_ATTR
        .try_into()
        .expect("the attribute name is an identifier")
}

/// The entry arguments of `func` the null-check pass treated as non-null from a parameter fact,
/// by index.
pub fn proven_params(ctx: &Context, func: FuncOp) -> Vec<usize> {
    let op = func.get_operation();
    let op = op.deref(ctx);
    let Some(list) = op.attributes.get::<VecAttr>(&nonnull_params_key()) else {
        return Vec::new();
    };
    list.0
        .iter()
        .map(|a| {
            let i = a
                .downcast_ref::<IntegerAttr>()
                .expect("java_nonnull_params holds integers");
            Into::<APInt>::into(i.clone()).to_u32() as usize
        })
        .collect()
}

/// Adds `params` to the entry arguments `func` records as proven non-null.
pub fn mark_proven_params(ctx: &mut Context, func: FuncOp, params: &[usize]) {
    let mut all = proven_params(ctx, func);
    let before = all.len();
    let added: Vec<usize> = params
        .iter()
        .copied()
        .filter(|p| !all.contains(p))
        .collect();
    all.extend(added);
    if all.len() == before {
        return;
    }
    all.sort_unstable();
    let u32_ty = IntegerType::get(ctx, 32, Signedness::Unsigned);
    let list = all
        .iter()
        .map(|&p| {
            let p = u32::try_from(p).expect("a parameter index fits in u32");
            IntegerAttr::new(u32_ty, APInt::from_u32(p, bw(32))).into()
        })
        .collect();
    func.get_operation()
        .deref_mut(ctx)
        .attributes
        .set(nonnull_params_key(), VecAttr::new(list));
}

#[cfg(test)]
mod tests {
    use std::collections::BTreeSet;

    use crate::opt::load_elim::dialect_ops;

    /// The ops with no [`Effect`](super::Effect).
    const INERT: &[&str] = &[
        "JavaArrayGetOp",
        "JavaArrayLengthOp",
        "JavaArraySetOp",
        "JavaBinOp",
        "JavaBrOp",
        "JavaCastProofCheckOp",
        "JavaCatchExceptionOp",
        "JavaCheckCastOp",
        "JavaCheckExceptionOp",
        "JavaCheckReceiverOp",
        "JavaClassDeclOp",
        "JavaClearExceptionOp",
        "JavaCondBrOp",
        "JavaConstClassOp",
        "JavaConstDoubleOp",
        "JavaConstFloatOp",
        "JavaConstIntOp",
        "JavaConstLongOp",
        "JavaConstNullOp",
        "JavaConstPrimitiveClassOp",
        "JavaConstStringOp",
        "JavaDispatchCheckOp",
        "JavaFieldFactCheckOp",
        "JavaFieldValueFactCheckOp",
        "JavaGetFieldOp",
        "JavaICmpOp",
        "JavaInitClassCheckOp",
        "JavaWalkClaimOp",
        "JavaInstanceOfFoldCheckOp",
        "JavaInstanceOfOp",
        "JavaHasClassOp",
        "JavaLoadCheckOp",
        "JavaLocalLoadOp",
        "JavaLocalStoreOp",
        "JavaMonitorEnterOp",
        "JavaMonitorExitOp",
        "JavaMultiNewArrayOp",
        "JavaNativeLoadOp",
        "JavaNativeStoreOp",
        "JavaHeapBaseOp",
        "JavaHeapOnlyOp",
        "JavaNewArrayOp",
        "JavaNewOp",
        "JavaNonnullFoldCheckOp",
        "JavaNonnullReturnCheckOp",
        "JavaNullCheckOp",
        "JavaParamFactCheckOp",
        "JavaPollSignalOp",
        "JavaProgramEntryOp",
        "JavaPutFieldOp",
        "JavaRefCmpOp",
        "JavaReturnOp",
        "JavaStaticFieldOp",
        "JavaSwitchOp",
        "JavaThrowOp",
        "JavaUnaryOp",
        "JavaUnwindReturnOp",
        "JavaUpcastOp",
        "JavaViewLoadOp",
        "JavaViewStoreOp",
    ];

    /// A new op is inert to both until it is listed, so it is looked at here.
    #[test]
    fn every_java_op_is_classified_once() {
        let dialect = dialect_ops();
        let inert: BTreeSet<&str> = INERT.iter().copied().collect();
        let effects: BTreeSet<&str> = super::EFFECT_OPS.iter().copied().collect();
        assert_eq!(inert.len(), INERT.len(), "an op is listed twice");
        assert!(inert.is_disjoint(&effects), "an op is classified twice");
        let classified: BTreeSet<&str> = inert.union(&effects).copied().collect();
        assert_eq!(classified, dialect);
    }
}
