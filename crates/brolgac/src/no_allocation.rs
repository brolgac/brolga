//! Checks each method marked `@NoAllocation`: whether it, or anything it can call, may put
//! something on the Java heap.
//!
//! The walk reads the lifted class files after reachability and before anything optimizes them,
//! so every optimization level, `--run` and `--check` give one verdict.
//!
//! **Failure paths.** A block is failing when every way on from it leaves its method by a throw
//! (the least fixed point, so a loop is never failing). What a failing block does counts only
//! when a caller catches what it throws. The exceptions of a `try` are followed only to the
//! handlers whose types can catch them.
//!
//! **Contexts.** A method is judged for what its callers catch and for the classes of the
//! arguments they pass. Those classes narrow the methods that a virtual or interface call can
//! run. A class is followed [`ARGUMENT_DEPTH`] calls from the last place that fixed it: a
//! declared type, a `new`, a literal or a checked cast. Each mark is judged alone, so no other
//! mark changes its verdict.
//!
//! **The walk ends** because a mark judges a context once, and a method has a bounded number of
//! them: after [`CONTEXT_LIMIT`], the rest share one that knows no argument and lets everything
//! be caught, which refuses no less.

use std::{cell::OnceCell, collections::BTreeSet, rc::Rc};

use brolga_frontend::{
    Allocates, AllocationStep, Finding, FindingKind, FindingLocation, LiftedProgram, MethodId,
    ProgramMetadata,
    descriptor::{JvmType, parse_method_descriptor},
    hierarchy::ARRAY_INTERFACES,
    is_library_class,
    java_dialect::{
        self, JavaArrayGetOp, JavaArrayLengthOp, JavaArraySetOp, JavaBinOp, JavaBinOpKind,
        JavaBrOp, JavaCCallOp, JavaCatchExceptionOp, JavaCheckCastOp, JavaCheckExceptionOp,
        JavaCheckReceiverOp, JavaClearExceptionOp, JavaCondBrOp, JavaConstClassOp, JavaConstNullOp,
        JavaConstPrimitiveClassOp, JavaConstStringOp, JavaEnumLabelOp, JavaGetFieldOp,
        JavaGetStaticOp, JavaInitClassOp, JavaInstanceOfOp, JavaInvokeInterfaceOp,
        JavaInvokeSpecialOp, JavaInvokeStaticOp, JavaInvokeVirtualOp, JavaLocalLoadOp,
        JavaLocalStoreOp, JavaMonitorEnterOp, JavaMonitorExitOp, JavaMultiNewArrayOp,
        JavaNewArrayOp, JavaNewOp, JavaNullCheckOp, JavaPutFieldOp, JavaReturnOp, JavaThrowOp,
        JavaUnwindReturnOp, JavaUpcastOp, JavaWalkClaimOp, ReceiverRule, jvm_type_to_pliron,
        may_throw,
    },
    mangle_method_symbol, shown,
};
use brolga_rt::HeapUse;
use pliron::{
    basic_block::BasicBlock,
    builtin::{
        op_interfaces::{
            OneRegionInterface, OneResultInterface, SingleBlockRegionInterface, SymbolOpInterface,
        },
        ops::FuncOp,
    },
    context::{Context, Ptr},
    linked_list::{ContainsLinkedList, LinkedList},
    op::Op,
    operation::Operation,
    value::{DefiningEntity, Value},
};
use rustc_hash::{FxHashMap, FxHashSet};

use crate::{
    class_init,
    execution::JavaThreads,
    layout::{Layouts, ProgramLayout},
    lowering::NO_ALLOCATION_WATCH,
    lowering::calls::{
        CallTarget, CallableFuncs, InlineStringCall, classify_interface, classify_special,
        classify_static, classify_virtual,
    },
    opt::type_check::verifier_trusts,
    reach::Reachability,
    throws::{
        collect_value_flow_maps, is_nonneg_const_i32, is_nonzero_const_int, is_subtype_or_builtin,
    },
    upcalls,
};

/// How many calls a class is handed on from the place that fixed it. A lookup in a `HashMap`
/// reaches the key's `hashCode` in five.
const ARGUMENT_DEPTH: u8 = 8;

/// How many contexts of one method one mark tells apart.
const CONTEXT_LIMIT: usize = 32;

const THROWABLE: &str = "java/lang/Throwable";
const ERROR: &str = "java/lang/Error";
const VM_ERROR: &str = "java/lang/VirtualMachineError";
const NPE: &str = "java/lang/NullPointerException";
const AIOOBE: &str = "java/lang/ArrayIndexOutOfBoundsException";
const ASE: &str = "java/lang/ArrayStoreException";
const CCE: &str = "java/lang/ClassCastException";
const AE: &str = "java/lang/ArithmeticException";
const NASE: &str = "java/lang/NegativeArraySizeException";

/// Defines `is_silent_op` over the ops that neither allocate, call nor raise anything, with their
/// names for the test that asks of every `java` op whether the walk accounts for it.
macro_rules! silent_ops {
    ($($op:ident),* $(,)?) => {
        fn is_silent_op(ctx: &Context, op: Ptr<Operation>) -> bool {
            $(Operation::is_op::<java_dialect::$op>(op, ctx))||*
        }

        #[cfg(test)]
        const SILENT_OPS: &[&str] = &[$(stringify!($op)),*];
    };
}

silent_ops!(
    JavaConstIntOp,
    JavaConstLongOp,
    JavaConstFloatOp,
    JavaConstDoubleOp,
    JavaConstNullOp,
    // The one string that the program has for a literal is made before any Java code runs.
    JavaConstStringOp,
    JavaLocalLoadOp,
    JavaLocalStoreOp,
    JavaUnaryOp,
    JavaICmpOp,
    JavaRefCmpOp,
    JavaUpcastOp,
    JavaInstanceOfOp,
    // The guard before one is an op of its own.
    JavaGetStaticOp,
    JavaPutStaticOp,
    // The exit of a structured lock does not throw.
    JavaMonitorExitOp,
    JavaNativeLoadOp,
    JavaNativeStoreOp,
    JavaViewLoadOp,
    JavaViewStoreOp,
    JavaCatchExceptionOp,
    JavaClearExceptionOp,
    JavaCheckExceptionOp,
    JavaUnwindReturnOp,
    JavaBrOp,
    JavaCondBrOp,
    JavaSwitchOp,
    JavaReturnOp,
    // Another task runs on its own stack, and a collection allocates nothing.
    JavaPollSignalOp,
    JavaProgramEntryOp,
);

/// What a walk forbids the methods it judges to do.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(crate) enum Forbidden {
    HeapAllocation,
}

/// How a walk judges.
#[derive(Debug, Clone, Copy)]
pub(crate) struct Rules {
    pub forbidden: Forbidden,
    /// Whether what a method does on a failure path counts.
    pub failure_paths_count: bool,
}

/// The rules of `@NoAllocation`.
pub(crate) const NO_ALLOCATION: Rules = Rules {
    forbidden: Forbidden::HeapAllocation,
    failure_paths_count: false,
};

/// What became of one mark.
#[derive(Debug, Clone, PartialEq, Eq, serde::Serialize)]
#[serde(tag = "verdict", rename_all = "snake_case")]
pub enum Verdict {
    Holds {
        /// The methods the walk judged, the marked one included.
        methods: usize,
        /// The failure paths with a call or an allocation that were not counted.
        failure_paths: usize,
        /// The calls that can run several methods.
        calls_with_several: usize,
    },
    Refused,
    NotReached,
}

/// One marked method and what became of it.
#[derive(Debug, Clone, PartialEq, Eq, serde::Serialize)]
pub struct Contract {
    /// The method, as `package.Class.name(types)`.
    pub method: String,
    #[serde(flatten)]
    pub verdict: Verdict,
}

/// What the walk found.
#[derive(Debug, Default)]
pub(crate) struct Checked {
    /// One for each mark, by the marked method's symbol.
    pub contracts: Vec<Contract>,
    pub findings: Vec<Finding>,
    /// What the walk took for granted that a run can contradict, when asked for.
    claims: Vec<Claim>,
}

impl Checked {
    pub(crate) fn take_claims(&mut self) -> Vec<Claim> {
        std::mem::take(&mut self.claims)
    }
}

/// Something the walk relies on that a run can show to be wrong.
#[derive(Debug)]
pub(crate) enum Claim {
    /// Nothing reaches this handler.
    Unreached(Ptr<BasicBlock>),
    /// The guard before which this stands runs no initializer of the last class of `path`,
    /// which it would reach through the others: one of them has started.
    NoInitializer {
        guard: Ptr<Operation>,
        path: Vec<String>,
    },
    /// `class` has started wherever the marked method `root` runs.
    Started { root: String, class: String },
}

/// What one run of the walk is told beside the program.
#[derive(Debug, Default)]
pub(crate) struct Asked<'a> {
    /// Whether to return the claims that a run can contradict.
    pub claims: bool,
    pub mistakes: Mistakes<'a>,
    /// The tests of arguments that `runtime-checks` put on entry, which no source shows.
    pub argument_tests: FxHashMap<Ptr<Operation>, &'a str>,
}

/// Walk facts that a test makes wrong, to show that the checks at run time report them.
#[derive(Debug, Default, Clone, Copy)]
pub(crate) struct Mistakes<'a> {
    /// Functions whose handlers the walk takes for unreachable.
    pub handlers_unreached_in: &'a [&'a str],
    /// Classes the walk takes to have started everywhere.
    pub taken_as_started: &'a [&'a str],
}

/// The exceptions an op can raise, or that can leave a method from a block.
#[derive(Debug, Clone, Default)]
struct Raised {
    any: bool,
    classes: BTreeSet<String>,
}

impl Raised {
    fn any() -> Self {
        Self {
            any: true,
            classes: BTreeSet::new(),
        }
    }

    fn of(classes: &[&str]) -> Self {
        Self {
            any: false,
            classes: classes.iter().map(|&c| c.to_owned()).collect(),
        }
    }

    fn is_empty(&self) -> bool {
        !self.any && self.classes.is_empty()
    }

    fn add(&mut self, other: &Self) {
        self.any |= other.any;
        self.classes.extend(other.classes.iter().cloned());
    }

    /// Whether a `catch` of `caught` can catch one of these.
    fn may_be_caught_by(&self, metadata: &ProgramMetadata, caught: &str) -> bool {
        self.any
            || self.classes.iter().any(|raised| {
                is_subtype_or_builtin(metadata, raised, caught)
                    || is_subtype_or_builtin(metadata, caught, raised)
            })
    }

    fn meets(&self, metadata: &ProgramMetadata, caught: &BTreeSet<String>) -> bool {
        caught.iter().any(|c| self.may_be_caught_by(metadata, c))
    }
}

/// What an op does that the walk judges.
#[derive(Debug)]
enum Effect {
    /// Only raises exceptions.
    None,
    Allocate(Allocates),
    Call(Box<Call>),
    /// Initializes these classes at first use, whose initializers are these functions.
    Initialize(Vec<String>),
}

/// A call to Java code or to the runtime.
#[derive(Debug)]
struct Call {
    target: CallTarget,
    /// The operands, the receiver first where there is one.
    operands: Vec<Value>,
    /// The call as its source writes it, without arguments.
    called_as: String,
}

/// One op that does or raises something.
#[derive(Debug)]
struct Action {
    block: Ptr<BasicBlock>,
    op: Ptr<Operation>,
    effect: Effect,
    raised: Raised,
    /// The handlers that can catch what the op raises, with the class each names.
    arms: Vec<(String, Ptr<BasicBlock>)>,
    /// What it raises can leave the method without meeting a handler.
    escapes: bool,
}

/// What the walk knows of one function, whatever calls it.
struct Body {
    func: FuncOp,
    actions: Vec<Action>,
    /// The handlers of the function that no action reaches.
    unreached: Vec<Ptr<BasicBlock>>,
    /// The failing blocks, each with what can leave the method from it.
    failing: FxHashMap<Ptr<BasicBlock>, Raised>,
}

/// A class that a value is an instance of.
#[derive(Debug, Clone, PartialEq, Eq, Hash)]
struct Known {
    class: String,
    exact: bool,
    /// The calls that have handed the value on since its class was fixed.
    age: u8,
}

/// What is known of a reference value: nothing yet (it can only be null), its class, or nothing
/// at all. Of an array, only what its declared type says of its elements.
#[derive(Debug, Clone, PartialEq, Eq, Hash)]
enum Bound {
    Null,
    Of(Known),
    /// An array whose declared type has this component type. A call dispatched on the array
    /// takes it for [`Bound::Any`].
    Elements(String),
    Any,
}

impl Bound {
    /// A class that is fixed where it is known.
    fn fixed(class: String, exact: bool) -> Self {
        Self::Of(Known {
            class,
            exact,
            age: 0,
        })
    }
}

/// The classes a caller knows its arguments to have, where its callee does not declare them.
type Arguments = Vec<Option<Known>>;

#[derive(Debug, Clone, PartialEq, Eq, Hash)]
struct Situation {
    symbol: String,
    /// The classes that the callers catch.
    caught: BTreeSet<String>,
    arguments: Arguments,
}

/// A method the walk of one mark reached, and how.
struct Node {
    situation: Situation,
    parent: Option<usize>,
    /// The op in the parent that reaches this one.
    from: Option<Ptr<Operation>>,
    /// How many methods that op can run, and what it calls, when more than one.
    several: Option<(u32, String)>,
    initializer: bool,
}

struct Walk<'a, 'p> {
    ctx: &'a Context,
    lifted: &'a LiftedProgram<'p>,
    layout: Layouts<'a>,
    reach: &'a Reachability,
    rules: Rules,
    funcs: FxHashMap<String, FuncOp>,
    /// The guards whose class is ready where they stand, which initialize nothing. Finding
    /// them reads the whole program, so it waits for a guard that could run an initializer.
    ready: OnceCell<FxHashSet<Ptr<Operation>>>,
    lazy: class_init::ClassInitPlan,
    /// The instantiated classes whose objects a call on a type can meet. `Object` stands for
    /// every array.
    instances: FxHashMap<String, Vec<String>>,
    bodies: FxHashMap<String, Rc<Body>>,
    /// What each value of a function is known to be, by the function and its arguments'
    /// classes, which many marks share.
    bounds: FxHashMap<(String, Arguments), Rc<FxHashMap<Value, Bound>>>,
    /// The symbols of the instance methods, made when a static method is first asked about.
    instance_symbols: OnceCell<FxHashSet<&'a str>>,
    /// The classes whose initializers a mark dropped as started, by the marked method.
    dropped: BTreeSet<(String, String)>,
    mistakes: Mistakes<'a>,
    /// Whether the walk's claims are to be checked at run time.
    claims_wanted: bool,
    /// The tests of arguments that `runtime-checks` put on entry, which no source shows.
    argument_tests: FxHashMap<Ptr<Operation>, &'a str>,
}

fn blocks(ctx: &Context, func: FuncOp) -> Vec<Ptr<BasicBlock>> {
    func.get_region(ctx).deref(ctx).iter(ctx).collect()
}

/// The value behind any number of upcasts.
fn source(ctx: &Context, mut value: Value) -> Value {
    while let DefiningEntity::Op(op) = value.defining_entity()
        && Operation::is_op::<JavaUpcastOp>(op, ctx)
    {
        value = op.deref(ctx).get_operand(0);
    }
    value
}

fn defined_by<T: Op>(ctx: &Context, value: Value) -> Option<T> {
    match source(ctx, value).defining_entity() {
        DefiningEntity::Op(op) => Operation::get_op::<T>(op, ctx),
        DefiningEntity::Block(_) => None,
    }
}

/// The handlers of the dispatch chain at `block` that can catch `raised`, and whether any of it
/// gets past them all. The chain has the shape the lifter writes.
fn dispatch(
    ctx: &Context,
    metadata: &ProgramMetadata,
    mut block: Ptr<BasicBlock>,
    raised: &Raised,
) -> (Vec<(String, Ptr<BasicBlock>)>, bool) {
    let mut arms = Vec::new();
    if raised.is_empty() {
        return (arms, false);
    }
    assert!(
        block
            .deref(ctx)
            .iter(ctx)
            .next()
            .is_some_and(|op| Operation::is_op::<JavaCatchExceptionOp>(op, ctx)),
        "a dispatch block starts by reading the exception"
    );
    // Each turn moves on to the next clause of the chain, which is finite.
    loop {
        let terminator = block
            .deref(ctx)
            .get_terminator(ctx)
            .expect("a block ends in a terminator");
        if Operation::is_op::<JavaUnwindReturnOp>(terminator, ctx) {
            return (arms, true);
        }
        if Operation::is_op::<JavaBrOp>(terminator, ctx) {
            assert!(
                block
                    .deref(ctx)
                    .iter(ctx)
                    .any(|op| Operation::is_op::<JavaClearExceptionOp>(op, ctx)),
                "a clause that catches everything clears the exception"
            );
            let handler = terminator.deref(ctx).get_successor(0);
            arms.push((THROWABLE.to_owned(), handler));
            return (arms, false);
        }
        assert!(
            Operation::is_op::<JavaCondBrOp>(terminator, ctx),
            "a dispatch clause tests the exception's class"
        );
        let test = defined_by::<JavaInstanceOfOp>(ctx, terminator.deref(ctx).get_operand(0))
            .expect("a dispatch clause tests the exception's class");
        let class = test.target(ctx);
        let accept = terminator.deref(ctx).get_successor(0);
        if raised.may_be_caught_by(metadata, &class) {
            let branch = accept
                .deref(ctx)
                .get_terminator(ctx)
                .expect("a clause ends in a branch");
            arms.push((class.clone(), branch.deref(ctx).get_successor(0)));
            let all = !raised.any
                && raised
                    .classes
                    .iter()
                    .all(|r| is_subtype_or_builtin(metadata, r, &class));
            if all {
                return (arms, false);
            }
        }
        block = terminator.deref(ctx).get_successor(1);
    }
}

impl<'a> Walk<'a, '_> {
    fn metadata(&self) -> &'a ProgramMetadata {
        &self.lifted.metadata
    }

    fn method(&self, symbol: &str) -> &'a MethodId {
        self.lifted
            .func_methods
            .get(symbol)
            .unwrap_or_else(|| panic!("lifted function `{symbol}` missing from func_methods"))
    }

    fn line(&self, op: Ptr<Operation>) -> Option<u32> {
        self.lifted.op_locations.get(&op).and_then(|site| site.line)
    }

    fn ready(&self) -> &FxHashSet<Ptr<Operation>> {
        self.ready
            .get_or_init(|| class_init::ready_guards(self.ctx, self.lifted, &self.lazy))
    }

    /// The class of `symbol`'s method and its superclasses, whose initialization has started
    /// wherever that method runs. An interface's instance methods say nothing: a class starts its
    /// interfaces after its superclass, whose initializer can call them on an object of the
    /// class. Nor does a method that the compiler calls with no guard.
    fn started(&self, symbol: &str) -> Vec<&'a str> {
        let mut classes = Vec::new();
        let method = self.method(symbol);
        let instance_of_interface = self.metadata().get(&method.class).is_some_and(|class| {
            class.is_interface
                && !class
                    .methods
                    .iter()
                    .any(|m| m.symbol == symbol && m.is_static)
        });
        if instance_of_interface || self.called_without_guard(symbol) {
            return classes;
        }
        let mut next = Some(method.class.as_str());
        while let Some(name) = next {
            classes.push(name);
            next = self
                .metadata()
                .get(name)
                .and_then(|info| info.super_name.as_deref());
        }
        classes
    }

    /// Whether the compiler calls the static method `symbol` with no guard for its class: it
    /// does the work of another class's instance method, such as
    /// `Class.getGenericSuperclass`, or runs every callback from C.
    fn called_without_guard(&self, symbol: &str) -> bool {
        let is_static = self
            .metadata()
            .get(&self.method(symbol).class)
            .is_some_and(|class| {
                class
                    .methods
                    .iter()
                    .any(|m| m.symbol == symbol && m.is_static)
            });
        // An instance method that is the static one's symbol is one that it does the work of.
        is_static
            && (symbol == upcalls::RUN_SYMBOL.as_str()
                || self
                    .instance_symbols
                    .get_or_init(|| {
                        self.metadata()
                            .classes
                            .iter()
                            .flat_map(|class| &class.methods)
                            .filter(|m| !m.is_static && !m.is_abstract && !m.is_runtime)
                            .map(|m| m.symbol.as_str())
                            .collect()
                    })
                    .contains(symbol))
    }

    /// The initializers that a guard for `class` in `symbol` can run.
    fn initializers(&self, class: &str, symbol: &str) -> Vec<String> {
        let metadata = self.metadata();
        let started = self.started(symbol);
        let mut all = Vec::new();
        let mut seen = FxHashSet::default();
        let mut stack = vec![class.to_owned()];
        while let Some(name) = stack.pop() {
            if !seen.insert(name.clone())
                || started.contains(&name.as_str())
                || self.mistakes.taken_as_started.contains(&name.as_str())
            {
                continue;
            }
            let Some(info) = metadata.get(&name) else {
                continue;
            };
            if let Some(clinit) = &info.clinit_symbol
                && self.lazy.is_lazy(&name)
                && self.reach.methods.contains(clinit)
            {
                all.push(clinit.clone());
            }
            if info.is_interface {
                continue;
            }
            stack.extend(info.super_name.iter().cloned());
            stack.extend(
                metadata
                    .transitive_interfaces(&name)
                    .into_iter()
                    .filter(|interface| {
                        metadata.get(interface).is_some_and(|i| {
                            i.methods.iter().any(|m| !m.is_abstract && !m.is_static)
                        })
                    }),
            );
        }
        all.sort();
        all
    }

    /// The array each `...` call of `func` takes, by the op that makes it.
    fn varargs_arrays(&self, func: FuncOp) -> FxHashMap<Ptr<Operation>, String> {
        let ctx = self.ctx;
        let metadata = self.metadata();
        let mut arrays = FxHashMap::default();
        for block in blocks(ctx, func) {
            for op in block.deref(ctx).iter(ctx) {
                let (target, owner, name, descriptor) =
                    if let Some(call) = Operation::get_op::<JavaInvokeStaticOp>(op, ctx) {
                        let (o, n, d) = (call.owner(ctx), call.name(ctx), call.descriptor(ctx));
                        (metadata.static_call_target(&o, &n, &d), o, n, d)
                    } else if let Some(call) = Operation::get_op::<JavaInvokeSpecialOp>(op, ctx) {
                        let (o, n, d) = (call.owner(ctx), call.name(ctx), call.descriptor(ctx));
                        (metadata.special_call_target(&o, &n, &d), o, n, d)
                    } else if let Some(call) = Operation::get_op::<JavaInvokeVirtualOp>(op, ctx) {
                        let (o, n, d) = (call.owner(ctx), call.name(ctx), call.descriptor(ctx));
                        (metadata.resolve_method(&o, &n, &d), o, n, d)
                    } else if let Some(call) = Operation::get_op::<JavaInvokeInterfaceOp>(op, ctx) {
                        let (o, n, d) = (call.owner(ctx), call.name(ctx), call.descriptor(ctx));
                        (metadata.resolve_method(&o, &n, &d), o, n, d)
                    } else {
                        continue;
                    };
                if !target.is_some_and(|t| metadata.varargs_methods.contains(&t.method.symbol)) {
                    continue;
                }
                let operands = op.deref(ctx).get_num_operands();
                if operands == 0 {
                    continue;
                }
                let last = source(ctx, op.deref(ctx).get_operand(operands - 1));
                if let DefiningEntity::Op(array) = last.defining_entity()
                    && Operation::is_op::<JavaNewArrayOp>(array, ctx)
                {
                    arrays.insert(array, call_text(&owner, &name, &descriptor));
                }
            }
        }
        arrays
    }

    fn new_object(&self, symbol: &str, class: String) -> Allocates {
        let method = self.method(symbol);
        if self.lifted.lambda_captures.contains_key(&class) {
            Allocates::Lambda
        } else if method.class == class && method.name == "valueOf" && is_wrapper(&class) {
            Allocates::Boxing { class }
        } else {
            Allocates::Object { class }
        }
    }

    /// Whether a call is a library exception's constructor that runs none of the program's code
    /// and raises nothing of its own. A constructor that takes only a cause asks the cause for
    /// its text, and one that calls anything but such a constructor may refuse its argument.
    fn makes_exception(&self, owner: &str, name: &str, descriptor: &str) -> bool {
        let ctx = self.ctx;
        let metadata = self.metadata();
        name == "<init>"
            && matches!(
                descriptor,
                "()V" | "(Ljava/lang/String;)V" | "(Ljava/lang/String;Ljava/lang/Throwable;)V"
            )
            && is_library_class(owner)
            && is_subtype_or_builtin(metadata, owner, THROWABLE)
            && (metadata.is_builtin_exception(owner)
                || self
                    .funcs
                    .get(&mangle_method_symbol(owner, name, descriptor))
                    .is_some_and(|&func| {
                        blocks(ctx, func).into_iter().all(|block| {
                            block.deref(ctx).iter(ctx).all(|op| {
                                match Operation::get_op::<JavaInvokeSpecialOp>(op, ctx) {
                                    Some(call) => self.makes_exception(
                                        &call.owner(ctx),
                                        &call.name(ctx),
                                        &call.descriptor(ctx),
                                    ),
                                    None => {
                                        !Operation::is_op::<JavaThrowOp>(op, ctx)
                                            && (!may_throw(ctx, op)
                                                || Operation::is_op::<JavaPutFieldOp>(op, ctx))
                                    }
                                }
                            })
                        })
                    }))
    }

    /// Every action of `func`, without what its handlers are.
    fn actions(&self, symbol: &str, func: FuncOp) -> Vec<Action> {
        let ctx = self.ctx;
        let metadata = self.metadata();
        let view = self.layout;
        let none = FxHashSet::default();
        let callable = CallableFuncs {
            defined: &self.reach.methods,
            removed: &none,
        };
        let entry = func.get_entry_block(ctx);
        let method = self.method(symbol);
        let info = metadata
            .get(&method.class)
            .and_then(|c| c.methods.iter().find(|m| m.symbol == symbol));
        // `this` is never null, and a load of slot 0 reads it while nothing else is stored there.
        let receiver = metadata
            .nullness
            .instance_methods
            .contains(symbol)
            .then(|| entry.deref(ctx).arguments().next())
            .flatten()
            .filter(|_| {
                blocks(ctx, func).iter().all(|&block| {
                    block == entry
                        || block.deref(ctx).iter(ctx).all(|op| {
                            Operation::get_op::<JavaLocalStoreOp>(op, ctx)
                                .is_none_or(|store| store.slot(ctx) != 0)
                        })
                })
            });
        let nonnull = |value: Value| {
            let value = source(ctx, value);
            if receiver == Some(value) {
                return true;
            }
            let DefiningEntity::Op(op) = value.defining_entity() else {
                return false;
            };
            Operation::is_op::<JavaNewOp>(op, ctx)
                || Operation::is_op::<JavaNewArrayOp>(op, ctx)
                || Operation::is_op::<JavaConstStringOp>(op, ctx)
                || receiver.is_some()
                    && Operation::get_op::<JavaLocalLoadOp>(op, ctx)
                        .is_some_and(|load| load.slot(ctx) == 0)
        };
        let npe = |value: Value| {
            if nonnull(value) {
                Raised::default()
            } else {
                Raised::of(&[NPE])
            }
        };
        let varargs = self.varargs_arrays(func);
        let mut actions = Vec::new();
        let mut push = |block, op, effect, mut raised: Raised| {
            // Running out of memory or stack is raised here too. Making the error does not
            // count, but what the program allocated before a handler catches it does.
            if !matches!(effect, Effect::None) || Operation::is_op::<JavaMonitorEnterOp>(op, ctx) {
                raised.classes.insert(VM_ERROR.to_owned());
            }
            actions.push(Action {
                block,
                op,
                effect,
                raised,
                arms: Vec::new(),
                escapes: false,
            });
        };
        // Entering a `static synchronized` method locks its class's object, which is made at its
        // first use. A program of one thread has no monitors to enter.
        if self.reach.java_threads == JavaThreads::Cooperative
            && info.is_some_and(|m| m.is_static && m.is_synchronized)
        {
            // The finding's line is that of the method's first instruction.
            let ops = || {
                blocks(ctx, func)
                    .into_iter()
                    .flat_map(|block| block.deref(ctx).iter(ctx).collect::<Vec<_>>())
            };
            let first = ops()
                .find(|op| self.lifted.op_locations.contains_key(op))
                .or_else(|| ops().next())
                .expect("a body has an op");
            let class = method.class.clone();
            push(
                entry,
                first,
                Effect::Allocate(Allocates::ClassObject { class }),
                Raised::default(),
            );
        }
        for block in blocks(ctx, func) {
            for op in block.deref(ctx).iter(ctx) {
                let operand = |i| op.deref(ctx).get_operand(i);
                let call = |target: CallTarget, owner: &str, name: &str, descriptor: &str| {
                    Effect::Call(Box::new(Call {
                        target,
                        operands: op.deref(ctx).operands().collect(),
                        called_as: call_text(owner, name, descriptor),
                    }))
                };
                if let Some(new) = Operation::get_op::<JavaNewOp>(op, ctx) {
                    let what = self.new_object(symbol, new.class_name(ctx));
                    push(block, op, Effect::Allocate(what), Raised::default());
                } else if Operation::is_op::<JavaNewArrayOp>(op, ctx) {
                    let what =
                        varargs
                            .get(&op)
                            .map_or(Allocates::Array, |method| Allocates::Varargs {
                                method: method.clone(),
                            });
                    let raised = if is_nonneg_const_i32(ctx, operand(0)) {
                        Raised::default()
                    } else {
                        Raised::of(&[NASE])
                    };
                    push(block, op, Effect::Allocate(what), raised);
                } else if Operation::is_op::<JavaMultiNewArrayOp>(op, ctx) {
                    push(
                        block,
                        op,
                        Effect::Allocate(Allocates::Array),
                        Raised::of(&[NASE]),
                    );
                } else if let Some(class) = Operation::get_op::<JavaConstClassOp>(op, ctx) {
                    let class = class.class_name(ctx);
                    push(
                        block,
                        op,
                        Effect::Allocate(Allocates::ClassObject { class }),
                        Raised::default(),
                    );
                } else if let Some(class) = Operation::get_op::<JavaConstPrimitiveClassOp>(op, ctx)
                {
                    let class = class.descriptor(ctx).to_string();
                    push(
                        block,
                        op,
                        Effect::Allocate(Allocates::ClassObject { class }),
                        Raised::default(),
                    );
                } else if let Some(c) = Operation::get_op::<JavaInvokeStaticOp>(op, ctx) {
                    let (o, n, d) = (c.owner(ctx), c.name(ctx), c.descriptor(ctx));
                    let target = classify_static(metadata, &callable, &o, &n, &d);
                    let raised = raised_by(&target);
                    push(block, op, call(target, &o, &n, &d), raised);
                } else if let Some(c) = Operation::get_op::<JavaInvokeSpecialOp>(op, ctx) {
                    let (o, n, d) = (c.owner(ctx), c.name(ctx), c.descriptor(ctx));
                    let target = classify_special(metadata, &callable, &o, &n, &d);
                    let mut raised = if self.makes_exception(&o, &n, &d) {
                        Raised::default()
                    } else {
                        raised_by(&target)
                    };
                    raised.add(&npe(operand(0)));
                    push(block, op, call(target, &o, &n, &d), raised);
                } else if let Some(c) = Operation::get_op::<JavaInvokeVirtualOp>(op, ctx) {
                    let (o, n, d) = (c.owner(ctx), c.name(ctx), c.descriptor(ctx));
                    let target = classify_virtual(metadata, view, &callable, &o, &n, &d);
                    let mut raised = raised_by(&target);
                    raised.add(&npe(operand(0)));
                    push(block, op, call(target, &o, &n, &d), raised);
                } else if let Some(c) = Operation::get_op::<JavaInvokeInterfaceOp>(op, ctx) {
                    let (o, n, d) = (c.owner(ctx), c.name(ctx), c.descriptor(ctx));
                    let target = classify_interface(metadata, view, &callable, &o, &n, &d);
                    let mut raised = raised_by(&target);
                    raised.add(&npe(operand(0)));
                    push(block, op, call(target, &o, &n, &d), raised);
                } else if Operation::is_op::<JavaCCallOp>(op, ctx) {
                    // C can call back into Java, through the method that runs every callback.
                    let run = &*upcalls::RUN_SYMBOL;
                    if self.reach.methods.contains(run) {
                        let effect = Effect::Call(Box::new(Call {
                            target: CallTarget::Direct(run.clone()),
                            operands: Vec::new(),
                            called_as: "a callback from C".to_owned(),
                        }));
                        push(block, op, effect, Raised::default());
                    }
                } else if let Some(guard) = Operation::get_op::<JavaInitClassOp>(op, ctx) {
                    let initializers = self.initializers(&guard.class_name(ctx), symbol);
                    if self.lazy.is_lazy(&guard.class_name(ctx)) && !self.ready().contains(&op) {
                        let raised = if initializers.is_empty() {
                            Raised::of(&["java/lang/NoClassDefFoundError"])
                        } else {
                            Raised::of(&[ERROR])
                        };
                        push(block, op, Effect::Initialize(initializers), raised);
                    }
                } else if let Some(label) = Operation::get_op::<JavaEnumLabelOp>(op, ctx) {
                    let class = label.class_name(ctx);
                    if self.lazy.is_lazy(&class) {
                        let values =
                            mangle_method_symbol(&class, "values", &format!("()[L{class};"));
                        let effect = Effect::Call(Box::new(Call {
                            target: CallTarget::Direct(values),
                            operands: Vec::new(),
                            called_as: format!("{}.values()", simple(&class)),
                        }));
                        push(block, op, effect, Raised::of(&[ERROR]));
                        let member = format!("a switch over {}", simple(&class));
                        push(
                            block,
                            op,
                            Effect::Allocate(Allocates::RuntimeCall { member }),
                            Raised::default(),
                        );
                    }
                } else if let Some(check) = Operation::get_op::<JavaCheckReceiverOp>(op, ctx) {
                    let error = match check.rule(ctx) {
                        ReceiverRule::InterfaceCall => "java/lang/IncompatibleClassChangeError",
                        ReceiverRule::InterfaceSpecial => "java/lang/IllegalAccessError",
                    };
                    push(block, op, Effect::None, Raised::of(&[error]));
                } else if Operation::is_op::<JavaGetFieldOp>(op, ctx)
                    || Operation::is_op::<JavaPutFieldOp>(op, ctx)
                    || Operation::is_op::<JavaArrayLengthOp>(op, ctx)
                    || Operation::is_op::<JavaNullCheckOp>(op, ctx)
                    || Operation::is_op::<JavaMonitorEnterOp>(op, ctx)
                {
                    push(block, op, Effect::None, npe(operand(0)));
                } else if Operation::is_op::<JavaArrayGetOp>(op, ctx) {
                    let mut raised = Raised::of(&[AIOOBE]);
                    raised.add(&npe(operand(0)));
                    push(block, op, Effect::None, raised);
                } else if Operation::is_op::<JavaArraySetOp>(op, ctx) {
                    let mut raised = Raised::of(&[AIOOBE, ASE]);
                    raised.add(&npe(operand(0)));
                    push(block, op, Effect::None, raised);
                } else if Operation::is_op::<JavaCheckCastOp>(op, ctx) {
                    push(block, op, Effect::None, Raised::of(&[CCE]));
                } else if let Some(binary) = Operation::get_op::<JavaBinOp>(op, ctx) {
                    if matches!(binary.kind(ctx), JavaBinOpKind::Div | JavaBinOpKind::Rem)
                        && may_throw(ctx, op)
                        && !is_nonzero_const_int(ctx, operand(1))
                    {
                        push(block, op, Effect::None, Raised::of(&[AE]));
                    }
                } else if Operation::is_op::<JavaThrowOp>(op, ctx) {
                    let mut raised = match defined_by::<JavaNewOp>(ctx, operand(0)) {
                        Some(new) => Raised::of(&[&new.class_name(ctx)]),
                        None => Raised::any(),
                    };
                    raised.add(&npe(operand(0)));
                    push(block, op, Effect::None, raised);
                } else {
                    assert!(
                        is_silent_op(ctx, op),
                        "the walk of @NoAllocation does not know what {} does",
                        Operation::get_opid(op, ctx)
                    );
                }
            }
        }
        actions
    }

    /// The function's actions with their handlers, and its failing blocks.
    fn body(&mut self, symbol: &str) -> Rc<Body> {
        if let Some(body) = self.bodies.get(symbol) {
            return body.clone();
        }
        let ctx = self.ctx;
        let metadata = self.metadata();
        let func = self.funcs[symbol];
        let mut actions = self.actions(symbol, func);

        self.account_for_checks(func, &actions);

        // The handler blocks each block reaches through what it raises.
        let mut handlers: FxHashMap<Ptr<BasicBlock>, Vec<Ptr<BasicBlock>>> = FxHashMap::default();
        for action in &mut actions {
            let next = action.op.deref(ctx).get_next();
            let chain = next.and_then(|next| {
                if Operation::is_op::<JavaCheckExceptionOp>(next, ctx) {
                    Some(next.deref(ctx).get_successor(1))
                } else if Operation::is_op::<JavaThrowOp>(action.op, ctx)
                    && Operation::is_op::<JavaBrOp>(next, ctx)
                {
                    Some(next.deref(ctx).get_successor(0))
                } else {
                    None
                }
            });
            let unreached = self.mistakes.handlers_unreached_in.contains(&symbol);
            match chain.filter(|_| !unreached) {
                Some(chain) => {
                    let (arms, escapes) = dispatch(ctx, metadata, chain, &action.raised);
                    handlers
                        .entry(action.block)
                        .or_default()
                        .extend(arms.iter().map(|&(_, block)| block));
                    action.arms = arms;
                    action.escapes = escapes;
                }
                None => action.escapes = !action.raised.is_empty(),
            }
        }

        // The blocks that run, each with where it can go on, and whether it can return.
        let entry = func.get_entry_block(ctx);
        let mut successors: FxHashMap<Ptr<BasicBlock>, (Vec<Ptr<BasicBlock>>, bool)> =
            FxHashMap::default();
        let mut order = vec![entry];
        let mut seen = FxHashSet::from_iter([entry]);
        let mut next = 0;
        while let Some(&block) = order.get(next) {
            next += 1;
            let terminator = block
                .deref(ctx)
                .get_terminator(ctx)
                .expect("a block ends in a terminator");
            let thrown = terminator
                .deref(ctx)
                .get_prev()
                .is_some_and(|op| Operation::is_op::<JavaThrowOp>(op, ctx));
            let mut after = if Operation::is_op::<JavaCheckExceptionOp>(terminator, ctx) {
                vec![terminator.deref(ctx).get_successor(0)]
            } else if thrown {
                Vec::new()
            } else {
                block.deref(ctx).succs(ctx)
            };
            after.extend(handlers.get(&block).into_iter().flatten().copied());
            for &block in &after {
                if seen.insert(block) {
                    order.push(block);
                }
            }
            let returns = Operation::is_op::<JavaReturnOp>(terminator, ctx);
            successors.insert(block, (after, returns));
        }

        // What leaves the method from each block's own ops.
        let mut leaving: FxHashMap<Ptr<BasicBlock>, Raised> = FxHashMap::default();
        for action in &actions {
            if action.escapes {
                leaving.entry(action.block).or_default().add(&action.raised);
            }
        }

        // The least fixed point: each block is added once, after every block it can go on to.
        let mut before: FxHashMap<Ptr<BasicBlock>, Vec<Ptr<BasicBlock>>> = FxHashMap::default();
        let mut open: FxHashMap<Ptr<BasicBlock>, usize> = FxHashMap::default();
        let mut work = Vec::new();
        for &block in &order {
            let (after, returns) = &successors[&block];
            for &succ in after {
                before.entry(succ).or_default().push(block);
            }
            open.insert(block, after.len());
            if after.is_empty() && !returns {
                work.push(block);
            }
        }
        let mut failing: FxHashMap<Ptr<BasicBlock>, Raised> = FxHashMap::default();
        while let Some(block) = work.pop() {
            let mut leaves = leaving.remove(&block).unwrap_or_default();
            for succ in &successors[&block].0 {
                leaves.add(&failing[succ]);
            }
            failing.insert(block, leaves);
            for &pred in before.get(&block).into_iter().flatten() {
                let open = open.get_mut(&pred).expect("a predecessor runs");
                *open -= 1;
                if *open == 0 {
                    work.push(pred);
                }
            }
        }
        let unreached = if self.claims_wanted {
            unreached_handlers(ctx, metadata, func, &seen)
        } else {
            Vec::new()
        };
        actions.retain(|action| seen.contains(&action.block));
        let body = Rc::new(Body {
            func,
            actions,
            unreached,
            failing,
        });
        self.bodies.insert(symbol.to_owned(), body.clone());
        body
    }

    /// Panics where an op that the lifter follows with an exception check raises nothing for
    /// the walk without being one of the ops that can: an op the walk forgot reads the same as
    /// one that raises nothing, and lets the mark hold.
    fn account_for_checks(&self, func: FuncOp, actions: &[Action]) {
        let ctx = self.ctx;
        let raises: FxHashMap<Ptr<Operation>, bool> = actions
            .iter()
            .map(|action| (action.op, !action.raised.is_empty()))
            .collect();
        for block in blocks(ctx, func) {
            let terminator = block
                .deref(ctx)
                .get_terminator(ctx)
                .expect("a block ends in a terminator");
            if !Operation::is_op::<JavaCheckExceptionOp>(terminator, ctx) {
                continue;
            }
            let Some(op) = terminator.deref(ctx).get_prev() else {
                continue;
            };
            let allowed = match raises.get(&op) {
                Some(true) => continue,
                // Judged, and found to raise nothing: its receiver is not null.
                Some(false) => {
                    Operation::is_op::<JavaGetFieldOp>(op, ctx)
                        || Operation::is_op::<JavaPutFieldOp>(op, ctx)
                        || Operation::is_op::<JavaArrayLengthOp>(op, ctx)
                        || Operation::is_op::<JavaNullCheckOp>(op, ctx)
                }
                None => {
                    // The exit of a structured lock does not throw.
                    Operation::is_op::<JavaMonitorExitOp>(op, ctx)
                        // A guard that is ready, or whose class is not lazy, runs nothing.
                        || Operation::get_op::<JavaInitClassOp>(op, ctx).is_some_and(|guard| {
                            !self.lazy.is_lazy(&guard.class_name(ctx))
                                || self.ready().contains(&op)
                        })
                        // A label of an enum that is not lazy is a field read.
                        || Operation::get_op::<JavaEnumLabelOp>(op, ctx)
                            .is_some_and(|label| !self.lazy.is_lazy(&label.class_name(ctx)))
                        // A division by a constant that is not zero.
                        || Operation::is_op::<JavaBinOp>(op, ctx)
                            && is_nonzero_const_int(ctx, op.deref(ctx).get_operand(1))
                        // A C call in a program with no method that C can call back.
                        || Operation::is_op::<JavaCCallOp>(op, ctx)
                            && !self.reach.methods.contains(&*upcalls::RUN_SYMBOL)
                }
            };
            assert!(
                allowed,
                "the walk of @NoAllocation says that {} raises nothing, and the lifter checks it",
                Operation::get_opid(op, ctx)
            );
        }
    }

    fn descriptor_bound(&self, ty: &JvmType) -> Bound {
        match ty {
            JvmType::Reference(name) => self.class_bound(name),
            _ => Bound::Any,
        }
    }

    /// What a value that the verifier accepted as `name` is known to be.
    fn class_bound(&self, name: &str) -> Bound {
        let metadata = self.metadata();
        if name == "java/lang/Object" || !verifier_trusts(metadata, name) {
            return Bound::Any;
        }
        if let Some(component) = name.strip_prefix('[') {
            return Bound::Elements(component.to_owned());
        }
        match metadata.get(name) {
            Some(info) => Bound::fixed(name.to_owned(), info.is_final),
            None => Bound::Any,
        }
    }

    fn return_bound(&self, descriptor: &str) -> Bound {
        parse_method_descriptor(descriptor)
            .ok()
            .and_then(|signature| signature.return_type)
            .map_or(Bound::Any, |ty| self.descriptor_bound(&ty))
    }

    /// What is known of a value that is either `a` or `b`. It is as old as the older of them.
    fn join(&self, a: &Bound, b: &Bound) -> Bound {
        let (x, y) = match (a, b) {
            (Bound::Null, other) | (other, Bound::Null) => return other.clone(),
            (Bound::Elements(x), Bound::Elements(y)) if x == y => return a.clone(),
            (Bound::Of(x), Bound::Of(y)) => (x, y),
            _ => return Bound::Any,
        };
        let age = x.age.max(y.age);
        if x.class == y.class {
            return Bound::Of(Known {
                class: x.class.clone(),
                exact: x.exact && y.exact,
                age,
            });
        }
        let metadata = self.metadata();
        let mut common = Some(x.class.as_str());
        while let Some(class) = common {
            if is_subtype_or_builtin(metadata, &y.class, class) {
                return match self.class_bound(class) {
                    Bound::Of(Known { class, .. }) => Bound::Of(Known {
                        class,
                        exact: false,
                        age,
                    }),
                    other => other,
                };
            }
            common = metadata.get(class).and_then(|i| i.super_name.as_deref());
        }
        Bound::Any
    }

    /// What a value that passed a cast to `target` is known to be.
    fn cast(&self, value: Bound, target: &str) -> Bound {
        match (value, self.class_bound(target)) {
            (Bound::Null, _) => Bound::Null,
            (value, Bound::Any) => value,
            (_, to @ Bound::Elements(_)) => to,
            // The cast says less than what was known.
            (Bound::Of(known), Bound::Of(to))
                if known.exact && !to.exact && known.class != to.class =>
            {
                Bound::Of(known)
            }
            (_, to) => to,
        }
    }

    /// The declared classes of a function's parameters, the receiver included. A generated
    /// lambda class's functions declare nothing.
    fn declared(&self, symbol: &str) -> Vec<Bound> {
        let metadata = self.metadata();
        let method = self.method(symbol);
        let is_lambda = symbol != method_symbol(method);
        let Some(info) = metadata
            .get(&method.class)
            .and_then(|c| {
                c.methods
                    .iter()
                    .find(|m| m.name == method.name && m.descriptor == method.descriptor)
            })
            .filter(|_| !is_lambda)
        else {
            return Vec::new();
        };
        let mut bounds = Vec::new();
        if !info.is_static {
            bounds.push(self.class_bound(&method.class));
        }
        let signature =
            parse_method_descriptor(&method.descriptor).expect("a method descriptor parses");
        bounds.extend(signature.params.iter().map(|ty| self.descriptor_bound(ty)));
        bounds
    }

    fn known_bounds(&mut self, body: &Body, situation: &Situation) -> Rc<FxHashMap<Value, Bound>> {
        let key = (situation.symbol.clone(), situation.arguments.clone());
        if let Some(values) = self.bounds.get(&key) {
            return values.clone();
        }
        let values = Rc::new(self.bounds(body, situation));
        self.bounds.insert(key, values.clone());
        values
    }

    /// What each value of the situation's function is known to be.
    fn bounds(&self, body: &Body, situation: &Situation) -> FxHashMap<Value, Bound> {
        let ctx = self.ctx;
        let func = body.func;
        let declared = self.declared(&situation.symbol);
        let mut values: FxHashMap<Value, Bound> = FxHashMap::default();
        for (i, argument) in func.get_entry_block(ctx).deref(ctx).arguments().enumerate() {
            let bound = match situation.arguments.get(i).cloned().flatten() {
                Some(known) => Bound::Of(known),
                None => declared.get(i).cloned().unwrap_or(Bound::Any),
            };
            values.insert(argument, bound);
        }
        let flow = collect_value_flow_maps(ctx, func);
        assert!(
            flow.incomplete_block_args.is_empty(),
            "every edge to a block with arguments says what they are"
        );
        let mut slots: FxHashMap<u16, Bound> = FxHashMap::default();
        let all = blocks(ctx, func);
        // Bounds start at the bottom and only move up, through as many classes as the deepest
        // hierarchy has and no more ages than the arguments came with, so this ends.
        let mut changed = true;
        while changed {
            changed = false;
            for &block in &all {
                if block != func.get_entry_block(ctx) {
                    for argument in block.deref(ctx).arguments() {
                        let joined = flow
                            .block_arg_preds
                            .get(&argument)
                            .into_iter()
                            .flatten()
                            .fold(Bound::Null, |bound, from| {
                                self.join(&bound, values.get(from).unwrap_or(&Bound::Null))
                            });
                        changed |= raise(self, &mut values, argument, joined);
                    }
                }
                for op in block.deref(ctx).iter(ctx) {
                    if let Some(store) = Operation::get_op::<JavaLocalStoreOp>(op, ctx) {
                        let value = op.deref(ctx).get_operand(0);
                        let value = values.get(&value).cloned().unwrap_or(Bound::Null);
                        let slot = slots.entry(store.slot(ctx)).or_insert(Bound::Null);
                        let joined = self.join(slot, &value);
                        changed |= joined != *slot;
                        *slot = joined;
                        continue;
                    }
                    if op.deref(ctx).get_num_results() != 1 {
                        continue;
                    }
                    let result = op.deref(ctx).get_result(0);
                    let of = |i: usize, values: &FxHashMap<Value, Bound>| {
                        let operand = op.deref(ctx).get_operand(i);
                        values.get(&operand).cloned().unwrap_or(Bound::Null)
                    };
                    let bound = if let Some(load) = Operation::get_op::<JavaLocalLoadOp>(op, ctx) {
                        slots.get(&load.slot(ctx)).cloned().unwrap_or(Bound::Null)
                    } else if let Some(new) = Operation::get_op::<JavaNewOp>(op, ctx) {
                        Bound::fixed(new.class_name(ctx), true)
                    } else if Operation::is_op::<JavaConstStringOp>(op, ctx) {
                        Bound::fixed("java/lang/String".to_owned(), true)
                    } else if Operation::is_op::<JavaConstNullOp>(op, ctx) {
                        Bound::Null
                    } else if Operation::is_op::<JavaUpcastOp>(op, ctx) {
                        of(0, &values)
                    } else if let Some(cast) = Operation::get_op::<JavaCheckCastOp>(op, ctx) {
                        self.cast(of(0, &values), &cast.target(ctx))
                    } else if Operation::is_op::<JavaArrayGetOp>(op, ctx) {
                        match of(0, &values) {
                            Bound::Elements(component) => self.field_bound(&component),
                            Bound::Null => Bound::Null,
                            Bound::Of(_) | Bound::Any => Bound::Any,
                        }
                    } else if let Some(get) = Operation::get_op::<JavaGetFieldOp>(op, ctx) {
                        self.field_bound(&get.descriptor(ctx))
                    } else if let Some(get) = Operation::get_op::<JavaGetStaticOp>(op, ctx) {
                        self.field_bound(&get.descriptor(ctx))
                    } else if let Some(c) = Operation::get_op::<JavaInvokeStaticOp>(op, ctx) {
                        self.return_bound(&c.descriptor(ctx))
                    } else if let Some(c) = Operation::get_op::<JavaInvokeSpecialOp>(op, ctx) {
                        self.return_bound(&c.descriptor(ctx))
                    } else if let Some(c) = Operation::get_op::<JavaInvokeVirtualOp>(op, ctx) {
                        self.return_bound(&c.descriptor(ctx))
                    } else if let Some(c) = Operation::get_op::<JavaInvokeInterfaceOp>(op, ctx) {
                        self.return_bound(&c.descriptor(ctx))
                    } else {
                        Bound::Any
                    };
                    changed |= raise(self, &mut values, result, bound);
                }
            }
        }
        values
    }

    /// What a value of a field or an array element of type `descriptor` is known to be.
    fn field_bound(&self, descriptor: &str) -> Bound {
        if descriptor.starts_with('[') {
            return self.class_bound(descriptor);
        }
        descriptor
            .strip_prefix('L')
            .and_then(|class| class.strip_suffix(';'))
            .map_or(Bound::Any, |class| self.class_bound(class))
    }

    /// Whether an object of exactly `class` can be a value of `bound`.
    fn admits(&self, bound: &Bound, class: &str) -> bool {
        match bound {
            Bound::Null => false,
            Bound::Of(known) if known.exact => known.class == class,
            Bound::Of(known) => is_subtype_or_builtin(self.metadata(), class, &known.class),
            Bound::Elements(_) | Bound::Any => true,
        }
    }

    /// The methods that dispatch through a slot can run on a receiver of `bound`: the compiled
    /// ones, then the runtime's.
    fn targets(&self, target: &CallTarget, bound: &Bound) -> (BTreeSet<String>, BTreeSet<String>) {
        let mut java = BTreeSet::new();
        let mut runtime = BTreeSet::new();
        let on = match target {
            CallTarget::VTable { receiver, .. } if receiver.starts_with('[') => "[",
            CallTarget::VTable { receiver, .. } => receiver,
            CallTarget::ITable { interface, .. } => interface,
            _ => unreachable!("only a dispatched call has a table"),
        };
        for class in self.instances.get(on).into_iter().flatten() {
            if !self.admits(bound, class) {
                continue;
            }
            let layout = self
                .layout
                .class(class)
                .unwrap_or_else(|| panic!("instantiated class {class} has no layout"));
            let entry = match target {
                CallTarget::VTable { slot, .. } => {
                    let entry = &layout.vtable[*slot];
                    entry.impl_symbol.clone().map(|s| (s, entry.is_runtime))
                }
                CallTarget::ITable {
                    interface_id, slot, ..
                } => layout
                    .itables
                    .iter()
                    .find(|t| t.interface_id == *interface_id)
                    .and_then(|t| t.methods[*slot].clone()),
                _ => unreachable!("only a dispatched call has a table"),
            };
            match entry {
                Some((symbol, true)) => runtime.insert(symbol),
                Some((symbol, false)) => java.insert(symbol),
                None => false,
            };
        }
        for symbol in &java {
            self.require_function(symbol);
        }
        (java, runtime)
    }

    /// Panics unless the walk can read the method that a call runs.
    fn require_function(&self, symbol: &str) {
        assert!(
            self.funcs.contains_key(symbol),
            "the walk of @NoAllocation cannot find the call target `{symbol}`"
        );
    }

    /// What a call of the runtime function `symbol` allocates, the exceptions it makes, and the
    /// methods it calls back.
    fn runtime_call(
        &self,
        symbol: &str,
        receiver: &Bound,
        java: &mut BTreeSet<String>,
    ) -> (HeapUse, BTreeSet<String>) {
        let mut heap = HeapUse::Never;
        let mut made = BTreeSet::new();
        let mut seen = FxHashSet::default();
        let mut work = vec![symbol.to_owned()];
        while let Some(symbol) = work.pop() {
            if !seen.insert(symbol.clone()) {
                continue;
            }
            let spec = brolga_rt::lookup_runtime_fn(&symbol)
                .unwrap_or_else(|| panic!("runtime function `{symbol}` has no spec"));
            heap = heap.max(spec.heap);
            made.extend(raised_by_runtime(&symbol).classes);
            for callback in brolga_rt::VIRTUAL_CALLBACKS
                .iter()
                .filter(|c| c.caller == symbol)
            {
                let target = CallTarget::VTable {
                    receiver: callback.receiver.to_owned(),
                    slot: callback.slot,
                };
                // `String.valueOf(Object)` calls `toString` on its argument. The others call
                // back on objects the arguments hold.
                let bound = if symbol == "jrt_string_value_of_obj" {
                    receiver.clone()
                } else {
                    Bound::Any
                };
                let (compiled, runtime) = self.targets(&target, &bound);
                java.extend(compiled);
                work.extend(runtime);
            }
            if brolga_rt::ENUM_VALUES_CALLERS.contains(&symbol.as_str()) {
                for class in &self.metadata().classes {
                    if class.super_name.as_deref() == Some("java/lang/Enum") {
                        let descriptor = format!("()[L{};", class.name);
                        let values = mangle_method_symbol(&class.name, "values", &descriptor);
                        if self.reach.methods.contains(&values) {
                            self.require_function(&values);
                            java.insert(values);
                        }
                    }
                }
            }
        }
        (heap, made)
    }

    /// The context in which `caller`'s `action` runs `symbol`.
    fn callee(
        &self,
        symbol: String,
        caught: BTreeSet<String>,
        operands: &[Value],
        values: &FxHashMap<Value, Bound>,
    ) -> Situation {
        let mut arguments = Arguments::new();
        if !operands.is_empty() {
            let declared = self.declared(&symbol);
            for (operand, declared) in operands.iter().zip(&declared) {
                arguments.push(match values.get(operand) {
                    Some(Bound::Of(known))
                        if known.age < ARGUMENT_DEPTH
                            // What the callee declares, it knows without being told.
                            && !matches!(declared, Bound::Of(d)
                                if d.class == known.class && d.exact == known.exact)
                            // A dispatched call runs `symbol` only on a receiver that fits it.
                            && self.narrows(declared, &known.class) =>
                    {
                        Some(Known {
                            age: known.age + 1,
                            ..known.clone()
                        })
                    }
                    _ => None,
                });
            }
            while arguments.last() == Some(&None) {
                arguments.pop();
            }
        }
        Situation {
            symbol,
            caught,
            arguments,
        }
    }

    fn narrows(&self, declared: &Bound, class: &str) -> bool {
        match declared {
            Bound::Of(of) => is_subtype_or_builtin(self.metadata(), class, &of.class),
            Bound::Elements(_) | Bound::Any => true,
            Bound::Null => false,
        }
    }

    /// Whether `action`, in a method whose callers catch `caught`, is on a path that counts.
    fn counts(&self, body: &Body, action: &Action, caught: &BTreeSet<String>) -> bool {
        self.rules.failure_paths_count
            || body
                .failing
                .get(&action.block)
                .is_none_or(|leaves| leaves.meets(self.metadata(), caught))
    }

    /// Whether the program can go on after `handler` catches an exception: the handler can
    /// return, or it ends in a throw of its own that a caller catches. A handler that throws
    /// another exception than it caught hands the first on under the second's class.
    fn goes_on(&self, body: &Body, handler: Ptr<BasicBlock>, caught: &BTreeSet<String>) -> bool {
        body.failing
            .get(&handler)
            .is_none_or(|leaves| leaves.meets(self.metadata(), caught))
    }

    /// The first of `made`, exceptions that the runtime makes at `action`, that a handler which
    /// goes on, or a caller, catches.
    fn caught_implicit(
        &self,
        body: &Body,
        action: &Action,
        caught: &BTreeSet<String>,
        made: impl IntoIterator<Item = String>,
    ) -> Option<String> {
        let metadata = self.metadata();
        let catches = |exception: &str| {
            let raised = Raised::of(&[exception]);
            self.rules.failure_paths_count
                || action.arms.iter().any(|(class, handler)| {
                    raised.may_be_caught_by(metadata, class) && self.goes_on(body, *handler, caught)
                })
                || leaves(body, action)
                    && caught
                        .iter()
                        .any(|class| raised.may_be_caught_by(metadata, class))
        };
        made.into_iter().find(|exception| {
            !is_subtype_or_builtin(metadata, exception, VM_ERROR) && catches(exception)
        })
    }

    /// What the callers of a method that `action` calls catch.
    fn caught_around(
        &self,
        body: &Body,
        action: &Action,
        caught: &BTreeSet<String>,
    ) -> BTreeSet<String> {
        let mut around: BTreeSet<String> = action
            .arms
            .iter()
            .filter(|(_, handler)| self.goes_on(body, *handler, caught))
            .map(|(class, _)| class.clone())
            .collect();
        if leaves(body, action) {
            around.extend(caught.iter().cloned());
        }
        around
    }

    fn step(&self, symbol: &str, line: Option<u32>, node: &Node) -> AllocationStep {
        let method = self.method(symbol);
        AllocationStep {
            class: method.class.clone(),
            method: method.name.clone(),
            descriptor: method.descriptor.clone(),
            line,
            implementations: node.several.as_ref().map(|&(count, _)| count),
            called_as: node.several.as_ref().map(|(_, called)| called.clone()),
            initializer: node.initializer,
        }
    }

    fn finding(&self, nodes: &[Node], at: usize, op: Ptr<Operation>, what: Allocates) -> Finding {
        let mut chain = Vec::new();
        let (mut next, mut reaching) = (Some(at), op);
        while let Some(i) = next {
            let node = &nodes[i];
            chain.push(self.step(&node.situation.symbol, self.line(reaching), node));
            next = node.parent;
            reaching = node.from.unwrap_or(reaching);
        }
        chain.reverse();
        let root = &nodes[0].situation.symbol;
        let mut first = at;
        let mut from = op;
        while let Some(parent) = nodes[first].parent {
            from = nodes[first].from.expect("a called method has a call");
            first = parent;
        }
        let location = FindingLocation::from_method_site(
            self.method(root),
            self.lifted.op_locations.get(&from).copied(),
        );
        Finding::contract(FindingKind::Allocation { what, chain }, location)
    }

    /// The class whose initializer `clinit` is.
    fn initialized_by(&self, clinit: &str) -> String {
        self.metadata()
            .classes
            .iter()
            .find(|class| class.clinit_symbol.as_deref() == Some(clinit))
            .expect("an initializer is one class's")
            .name
            .clone()
    }

    /// The claims of every function: its unreached handlers, and at each guard the lazy
    /// initializers that the guard would reach and the walk does not run there. The classes are
    /// found by `init_predecessors`, apart from the walk's own reading.
    fn claims(&mut self) -> Vec<Claim> {
        let ctx = self.ctx;
        let metadata = self.metadata();
        let mut symbols: Vec<String> = self
            .funcs
            .keys()
            .filter(|symbol| self.lifted.func_methods.contains_key(*symbol))
            .cloned()
            .collect();
        symbols.sort();
        let mut claims = Vec::new();
        for symbol in symbols {
            let body = self.body(&symbol);
            claims.extend(body.unreached.iter().copied().map(Claim::Unreached));
            let listed: FxHashMap<Ptr<Operation>, &Vec<String>> = body
                .actions
                .iter()
                .filter_map(|action| match &action.effect {
                    Effect::Initialize(initializers) => Some((action.op, initializers)),
                    _ => None,
                })
                .collect();
            for block in blocks(ctx, body.func) {
                for op in block.deref(ctx).iter(ctx) {
                    let Some(guard) = Operation::get_op::<JavaInitClassOp>(op, ctx) else {
                        continue;
                    };
                    let mut paths = vec![vec![guard.class_name(ctx)]];
                    // A class's predecessors are its supertypes, which have no cycle.
                    while let Some(path) = paths.pop() {
                        let class = path.last().expect("a path has its end").clone();
                        if !self.lazy.is_lazy(&class) {
                            continue;
                        }
                        for next in metadata.init_predecessors(&class) {
                            let mut longer = path.clone();
                            longer.push(next.to_owned());
                            paths.push(longer);
                        }
                        let runs = metadata
                            .get(&class)
                            .and_then(|info| info.clinit_symbol.as_ref())
                            .filter(|clinit| self.reach.methods.contains(*clinit));
                        if runs.is_some_and(|clinit| {
                            !listed.get(&op).is_some_and(|all| all.contains(clinit))
                        }) {
                            claims.push(Claim::NoInitializer { guard: op, path });
                        }
                    }
                }
            }
        }
        claims.extend(
            self.dropped
                .iter()
                .filter(|(_, class)| self.lazy.is_lazy(class))
                .map(|(root, class)| Claim::Started {
                    root: root.clone(),
                    class: class.clone(),
                }),
        );
        claims
    }

    /// Judges the mark on `root`, which reachability reached.
    fn judge(&mut self, root: &str) -> (Verdict, Option<Finding>) {
        let start = Situation {
            symbol: root.to_owned(),
            caught: BTreeSet::new(),
            arguments: Vec::new(),
        };
        let mut seen = FxHashSet::from_iter([start.clone()]);
        let mut per_method: FxHashMap<String, usize> = FxHashMap::default();
        let mut nodes = vec![Node {
            situation: start,
            parent: None,
            from: None,
            several: None,
            initializer: false,
        }];
        let mut methods = FxHashSet::default();
        let mut failure_paths = FxHashSet::default();
        let mut several_calls = FxHashSet::default();
        let mut at = 0;
        // The marked method runs only once its class's initialization has started, so nothing
        // it calls can be that class's first use.
        let started = self.started(root);
        let root_method = self.method(root);
        let root_static = self
            .metadata()
            .get(&root_method.class)
            .is_some_and(|class| {
                class
                    .methods
                    .iter()
                    .any(|method| method.symbol == root && method.is_static)
            });
        // Each method has a bounded number of contexts, and `seen` keeps each to one visit, so
        // the list ends.
        while at < nodes.len() {
            let symbol = nodes[at].situation.symbol.clone();
            let caught = nodes[at].situation.caught.clone();
            methods.insert(symbol.clone());
            let body = self.body(&symbol);
            // What the method allocates itself, before what it raises.
            let own = body.actions.iter().find_map(|action| match &action.effect {
                Effect::Allocate(what) if self.counts(&body, action, &caught) => {
                    Some((action.op, what.clone()))
                }
                _ => None,
            });
            if let Some((op, what)) = own {
                return (Verdict::Refused, Some(self.finding(&nodes, at, op, what)));
            }
            let mut values = None;
            let mut calls = Vec::new();
            for action in &body.actions {
                if matches!(action.effect, Effect::Call(_) | Effect::Allocate(_))
                    && !self.counts(&body, action, &caught)
                {
                    failure_paths.insert((symbol.clone(), action.block));
                }
                // A call's own exceptions, a null receiver's included, are raised here.
                // A static entry passed this exact class's guard. It cannot become erroneous
                // during this activation: an initializer still in progress is below it. This
                // says nothing about a superclass, or about a mark on an instance method.
                let root_guard = root_static
                    && Operation::get_op::<JavaInitClassOp>(action.op, self.ctx)
                        .is_some_and(|guard| guard.class_name(self.ctx) == root_method.class);
                if let Some(exception) = (!root_guard)
                    .then(|| {
                        self.caught_implicit(&body, action, &caught, implicit(self.ctx, action))
                    })
                    .flatten()
                {
                    let tested_argument = self.argument_tests.get(&action.op);
                    let what = Allocates::CaughtException {
                        exception,
                        tested_argument: tested_argument.map(|&name| name.to_owned()),
                    };
                    let finding = self.finding(&nodes, at, action.op, what);
                    return (Verdict::Refused, Some(finding));
                }
                match &action.effect {
                    Effect::Call(call) if self.counts(&body, action, &caught) => {
                        let values = match &mut values {
                            Some(values) => values,
                            none => none.insert(self.known_bounds(&body, &nodes[at].situation)),
                        };
                        let around = self.caught_around(&body, action, &caught);
                        let receiver = call
                            .operands
                            .first()
                            .and_then(|v| values.get(v))
                            .cloned()
                            .unwrap_or(Bound::Any);
                        let mut java = BTreeSet::new();
                        let mut runtime = BTreeSet::new();
                        match &call.target {
                            CallTarget::Direct(symbol) => {
                                self.require_function(symbol);
                                java.insert(symbol.clone());
                            }
                            CallTarget::Runtime(symbol) => {
                                runtime.insert((*symbol).to_owned());
                            }
                            CallTarget::ExceptionInit(init) => {
                                runtime.insert(init.runtime_sym.to_owned());
                            }
                            target @ (CallTarget::VTable { .. } | CallTarget::ITable { .. }) => {
                                (java, runtime) = self.targets(target, &receiver);
                            }
                            CallTarget::Inline(
                                InlineStringCall::Length
                                | InlineStringCall::IsEmpty
                                | InlineStringCall::CharAt
                                | InlineStringCall::HashCode,
                            )
                            | CallTarget::Erased
                            | CallTarget::CurrentThread => {}
                            CallTarget::Unresolved(kind) => panic!(
                                "a build with an unresolved call stops before the walk: {kind:?}"
                            ),
                        }
                        let count = java.len() + runtime.len();
                        if count > 1 {
                            several_calls.insert((symbol.clone(), action.op));
                        }
                        for native in runtime {
                            let (heap, made) = self.runtime_call(&native, &receiver, &mut java);
                            if let Some(exception) =
                                self.caught_implicit(&body, action, &caught, made)
                            {
                                let what = Allocates::CaughtException {
                                    exception,
                                    tested_argument: None,
                                };
                                let finding = self.finding(&nodes, at, action.op, what);
                                return (Verdict::Refused, Some(finding));
                            }
                            let allocates = match heap {
                                HeapUse::May => true,
                                HeapUse::Never | HeapUse::OnlyToThrow => false,
                            };
                            if allocates {
                                let what = if matches!(
                                    native.as_str(),
                                    "jrt_concat" | "jrt_concat_fp" | "jrt_string_concat"
                                ) {
                                    Allocates::JoinedString
                                } else {
                                    Allocates::RuntimeCall {
                                        member: call.called_as.clone(),
                                    }
                                };
                                let finding = self.finding(&nodes, at, action.op, what);
                                return (Verdict::Refused, Some(finding));
                            }
                        }
                        let several = (count > 1).then(|| {
                            let count = u32::try_from(count).expect("fewer than 2^32 methods");
                            (count, call.called_as.clone())
                        });
                        for symbol in java {
                            let situation =
                                self.callee(symbol, around.clone(), &call.operands, values);
                            calls.push((situation, action.op, several.clone(), false));
                        }
                    }
                    Effect::Initialize(initializers) if self.counts(&body, action, &caught) => {
                        let around = self.caught_around(&body, action, &caught);
                        // A lambda class's initializer is listed under the method of its
                        // site, whose class says nothing about the lambda class.
                        let mut first_uses = Vec::new();
                        for initializer in initializers {
                            let method = self.method(initializer);
                            if *initializer == method_symbol(method)
                                && started.contains(&method.class.as_str())
                            {
                                self.dropped
                                    .insert((root.to_owned(), self.initialized_by(initializer)));
                            } else {
                                first_uses.push(initializer);
                            }
                        }
                        for symbol in first_uses {
                            let situation = Situation {
                                symbol: symbol.clone(),
                                caught: around.clone(),
                                arguments: Vec::new(),
                            };
                            calls.push((situation, action.op, None, true));
                        }
                    }
                    _ => {}
                }
            }
            for (mut situation, from, several, initializer) in calls {
                if seen.contains(&situation) {
                    continue;
                }
                let count = per_method.entry(situation.symbol.clone()).or_default();
                if *count >= CONTEXT_LIMIT {
                    situation.arguments.clear();
                    if !situation.caught.is_empty() {
                        situation.caught = BTreeSet::from([THROWABLE.to_owned()]);
                    }
                    if seen.contains(&situation) {
                        continue;
                    }
                }
                *count += 1;
                seen.insert(situation.clone());
                nodes.push(Node {
                    situation,
                    parent: Some(at),
                    from: Some(from),
                    several,
                    initializer,
                });
            }
            at += 1;
        }
        let verdict = Verdict::Holds {
            methods: methods.len(),
            failure_paths: failure_paths.len(),
            calls_with_several: several_calls.len(),
        };
        (verdict, None)
    }
}

/// The handlers of `func`'s dispatch chains that are not among the blocks that run.
fn unreached_handlers(
    ctx: &Context,
    metadata: &ProgramMetadata,
    func: FuncOp,
    run: &FxHashSet<Ptr<BasicBlock>>,
) -> Vec<Ptr<BasicBlock>> {
    let mut handlers = FxHashSet::default();
    for block in blocks(ctx, func) {
        let terminator = block
            .deref(ctx)
            .get_terminator(ctx)
            .expect("a block ends in a terminator");
        let chain = if Operation::is_op::<JavaCheckExceptionOp>(terminator, ctx) {
            Some(terminator.deref(ctx).get_successor(1))
        } else if Operation::is_op::<JavaBrOp>(terminator, ctx)
            && terminator
                .deref(ctx)
                .get_prev()
                .is_some_and(|op| Operation::is_op::<JavaThrowOp>(op, ctx))
        {
            Some(terminator.deref(ctx).get_successor(0))
        } else {
            None
        };
        if let Some(chain) = chain {
            let (arms, _) = dispatch(ctx, metadata, chain, &Raised::any());
            handlers.extend(arms.into_iter().map(|(_, handler)| handler));
        }
    }
    blocks(ctx, func)
        .into_iter()
        .filter(|block| handlers.contains(block) && !run.contains(block))
        .collect()
}

/// Whether what `action` raises can leave its method: past every handler, or through one that
/// ends in a throw.
fn leaves(body: &Body, action: &Action) -> bool {
    action.escapes
        || action
            .arms
            .iter()
            .any(|(_, handler)| body.failing.contains_key(handler))
}

/// The exceptions that `action` itself has the runtime make, which the program did not write.
fn implicit(ctx: &Context, action: &Action) -> Vec<String> {
    if Operation::is_op::<JavaThrowOp>(action.op, ctx) {
        return action
            .raised
            .classes
            .get(NPE)
            .cloned()
            .into_iter()
            .collect();
    }
    let all = || action.raised.classes.iter().cloned().collect();
    match &action.effect {
        Effect::None | Effect::Allocate(_) => all(),
        Effect::Call(call) => match &call.target {
            CallTarget::Runtime(_) | CallTarget::ExceptionInit(_) | CallTarget::Inline(_) => all(),
            // A compiled method's own exceptions are judged in that method.
            _ => action
                .raised
                .classes
                .get(NPE)
                .cloned()
                .into_iter()
                .collect(),
        },
        Effect::Initialize(_) => all(),
    }
}

/// What a runtime call or a call to Java code can raise, without its receiver.
fn raised_by(target: &CallTarget) -> Raised {
    let symbol = match target {
        CallTarget::Runtime(symbol) => symbol,
        CallTarget::ExceptionInit(init) => init.runtime_sym,
        CallTarget::Direct(_) | CallTarget::VTable { .. } | CallTarget::ITable { .. } => {
            return Raised::any();
        }
        CallTarget::Inline(InlineStringCall::CharAt) => {
            return Raised::of(&["java/lang/StringIndexOutOfBoundsException"]);
        }
        CallTarget::Inline(_)
        | CallTarget::Erased
        | CallTarget::CurrentThread
        | CallTarget::Unresolved(_) => return Raised::default(),
    };
    raised_by_runtime(symbol)
}

/// What the runtime function `symbol` can raise, without its receiver.
fn raised_by_runtime(symbol: &str) -> Raised {
    let spec = brolga_rt::lookup_runtime_fn(symbol)
        .unwrap_or_else(|| panic!("runtime function `{symbol}` has no spec"));
    let mut raised = Raised::of(spec.throws.exceptions);
    raised.any = brolga_rt::VIRTUAL_CALLBACKS
        .iter()
        .any(|c| c.caller == symbol);
    if spec.throws.arg_npe {
        raised.classes.insert(NPE.to_owned());
    }
    raised
}

fn raise(
    walk: &Walk<'_, '_>,
    values: &mut FxHashMap<Value, Bound>,
    value: Value,
    by: Bound,
) -> bool {
    let old = values.entry(value).or_insert(Bound::Null);
    let new = walk.join(old, &by);
    let changed = new != *old;
    *old = new;
    changed
}

fn is_wrapper(class: &str) -> bool {
    matches!(
        class,
        "java/lang/Boolean"
            | "java/lang/Byte"
            | "java/lang/Character"
            | "java/lang/Short"
            | "java/lang/Integer"
            | "java/lang/Long"
            | "java/lang/Float"
            | "java/lang/Double"
    )
}

fn simple(class: &str) -> &str {
    class.rsplit('/').next().expect("a class has a name")
}

/// A call as a chain names it: `List.iterator()`.
fn call_text(owner: &str, name: &str, descriptor: &str) -> String {
    let shown = shown(owner, name, descriptor);
    shown.member(simple(shown.owner), "()")
}

fn method_symbol(method: &MethodId) -> String {
    mangle_method_symbol(&method.class, &method.name, &method.descriptor)
}

/// A marked method as the report names it.
fn named(method: &MethodId) -> String {
    let shown = shown(&method.class, &method.name, &method.descriptor);
    let class = shown.owner.replace('/', ".");
    // A library method that the compiler names by a step shows no descriptor. No source can
    // mark one, but a test that marks every method does.
    let Ok(signature) = parse_method_descriptor(&shown.descriptor) else {
        return format!("{}.{}{}", method.class, method.name, method.descriptor);
    };
    let parameters = signature
        .params
        .iter()
        .map(|ty| match ty {
            JvmType::Reference(name) => {
                let name = name.trim_start_matches('[');
                let name = name.strip_prefix('L').unwrap_or(name);
                let arrays = match ty {
                    JvmType::Reference(n) => n.len() - n.trim_start_matches('[').len(),
                    _ => 0,
                };
                format!(
                    "{}{}",
                    simple(name.trim_end_matches(';')),
                    "[]".repeat(arrays)
                )
            }
            other => format!("{other:?}").to_lowercase(),
        })
        .collect::<Vec<_>>()
        .join(", ");
    shown.member(&class, &format!("({parameters})"))
}

/// The findings for marks on methods of the program's classes that have no body. A class counts
/// when the program can run any of it or of a subtype.
fn marks_without_body(metadata: &ProgramMetadata, reach: &Reachability) -> Vec<(String, Finding)> {
    let mut used: FxHashSet<&str> = FxHashSet::default();
    let mut work: Vec<&str> = reach
        .instantiated
        .iter()
        .chain(&reach.initialized)
        .map(String::as_str)
        .collect();
    while let Some(name) = work.pop() {
        if used.insert(name)
            && let Some(info) = metadata.get(name)
        {
            work.extend(
                info.super_name
                    .iter()
                    .chain(&info.interfaces)
                    .map(String::as_str),
            );
        }
    }
    let mut findings = Vec::new();
    for class in &metadata.classes {
        if is_library_class(&class.name) || !used.contains(class.name.as_str()) {
            continue;
        }
        for method in &class.methods {
            if (method.is_abstract || method.is_native)
                && metadata.marked_methods.contains(&method.symbol)
            {
                let id = MethodId {
                    class: class.name.clone(),
                    name: method.name.clone(),
                    descriptor: method.descriptor.clone(),
                };
                let kind = FindingKind::MarkWithoutBody {
                    class: class.name.clone(),
                    name: method.name.clone(),
                    descriptor: method.descriptor.clone(),
                };
                let location = FindingLocation::from_method_site(&id, None);
                findings.push((method.symbol.clone(), Finding::contract(kind, location)));
            }
        }
    }
    findings
}

/// The methods of the program and the library that have a body and that a source could mark,
/// for a test that judges every one. A class's initializer cannot be marked.
pub(crate) fn every_method(ctx: &Context, lifted: &LiftedProgram) -> BTreeSet<String> {
    lifted
        .module
        .get_body(ctx, 0)
        .deref(ctx)
        .iter(ctx)
        .filter_map(|op| Operation::get_op::<FuncOp>(op, ctx))
        .map(|func| func.get_symbol_name(ctx).to_string())
        .filter(|symbol| {
            lifted
                .func_methods
                .get(symbol)
                .is_some_and(|method| *symbol == method_symbol(method) && method.name != "<clinit>")
        })
        .collect()
}

/// Unmarks every method whose mark did not hold.
pub(crate) fn keep_held(lifted: &mut LiftedProgram, checked: &Checked) {
    let held = lifted
        .metadata
        .marked_methods
        .iter()
        .zip(&checked.contracts)
        .filter(|(_, contract)| matches!(contract.verdict, Verdict::Holds { .. }))
        .map(|(symbol, _)| symbol.clone())
        .collect();
    lifted.metadata.marked_methods = held;
}

/// Judges every mark of a program that lifted and was pruned, and nothing else has rewritten.
/// A program without a mark costs one look at the list of marks. A build with proof checks
/// passes `claims` to have the walk's claims about every function, marked or not.
pub(crate) fn check<'a>(
    ctx: &'a Context,
    lifted: &'a LiftedProgram<'_>,
    layout: &'a ProgramLayout,
    reach: &'a Reachability,
    rules: Rules,
    Asked {
        claims,
        mistakes,
        argument_tests,
    }: Asked<'a>,
) -> Checked {
    let metadata = &lifted.metadata;
    let mut checked = Checked::default();
    if metadata.marked_methods.is_empty() && !claims {
        return checked;
    }
    let Forbidden::HeapAllocation = rules.forbidden;
    let funcs: FxHashMap<String, FuncOp> = lifted
        .module
        .get_body(ctx, 0)
        .deref(ctx)
        .iter(ctx)
        .filter_map(|op| Operation::get_op::<FuncOp>(op, ctx))
        .map(|func| (func.get_symbol_name(ctx).to_string(), func))
        .collect();
    let lazy = class_init::plan(ctx, lifted.module, metadata, reach);
    let mut instances: FxHashMap<String, Vec<String>> = FxHashMap::default();
    let mut classes: Vec<&String> = reach.instantiated.iter().collect();
    classes.sort_unstable();
    for class in classes {
        let mut types = FxHashSet::from_iter([class.as_str(), "java/lang/Object"]);
        let mut work = vec![class.as_str()];
        while let Some(name) = work.pop() {
            let Some(info) = metadata.get(name) else {
                continue;
            };
            for next in info.super_name.iter().chain(&info.interfaces) {
                if types.insert(next) {
                    work.push(next);
                }
            }
        }
        for name in types {
            instances
                .entry(name.to_owned())
                .or_default()
                .push(class.clone());
        }
    }
    // An array has `Object`'s methods, also where it is held as an interface.
    for name in ["java/lang/Object", "["].iter().chain(ARRAY_INTERFACES) {
        let classes = instances.entry((*name).to_owned()).or_default();
        if !classes.iter().any(|class| class == "java/lang/Object") {
            classes.push("java/lang/Object".to_owned());
        }
    }
    let mut walk = Walk {
        ctx,
        lifted,
        layout: layout.view(metadata),
        reach,
        rules,
        funcs,
        ready: OnceCell::new(),
        lazy,
        instances,
        bodies: FxHashMap::default(),
        bounds: FxHashMap::default(),
        instance_symbols: OnceCell::new(),
        claims_wanted: claims,
        dropped: BTreeSet::new(),
        mistakes,
        argument_tests,
    };
    let without_body = marks_without_body(metadata, reach);
    for symbol in &metadata.marked_methods {
        if let Some((_, finding)) = without_body.iter().find(|(s, _)| s == symbol) {
            let id = MethodId {
                class: finding.location.class.clone(),
                name: finding.location.method_name.clone(),
                descriptor: finding.location.method_descriptor.clone(),
            };
            checked.contracts.push(Contract {
                method: named(&id),
                verdict: Verdict::Refused,
            });
            checked.findings.push(finding.clone());
            continue;
        }
        let reached = reach.methods.contains(symbol) && walk.funcs.contains_key(symbol);
        let (verdict, finding) = if reached {
            walk.judge(symbol)
        } else {
            (Verdict::NotReached, None)
        };
        let method = match lifted.func_methods.get(symbol) {
            Some(id) => named(id),
            None => unlifted_name(metadata, symbol),
        };
        checked.contracts.push(Contract { method, verdict });
        checked.findings.extend(finding);
    }
    if claims {
        checked.claims = walk.claims();
    }
    checked
}

/// The name of a marked method that reachability never lifted.
fn unlifted_name(metadata: &ProgramMetadata, symbol: &str) -> String {
    metadata
        .classes
        .iter()
        .find_map(|class| {
            class.methods.iter().find(|m| m.symbol == symbol).map(|m| {
                named(&MethodId {
                    class: class.name.clone(),
                    name: m.name.clone(),
                    descriptor: m.descriptor.clone(),
                })
            })
        })
        .expect("a marked method is one of its class's")
}

/// The blocks that start a loop of `func`: those an edge goes back to in a depth-first walk. The
/// handler that a `synchronized` block puts over its own monitor exit makes no loop, since the
/// exit of a structured lock does not throw.
fn loop_headers(ctx: &Context, func: FuncOp) -> Vec<Ptr<BasicBlock>> {
    let successors = |block: Ptr<BasicBlock>| {
        let mut after = block.deref(ctx).succs(ctx);
        let terminator = block
            .deref(ctx)
            .get_terminator(ctx)
            .expect("a block ends in a terminator");
        if Operation::is_op::<JavaCheckExceptionOp>(terminator, ctx)
            && terminator
                .deref(ctx)
                .get_prev()
                .is_some_and(|op| Operation::is_op::<JavaMonitorExitOp>(op, ctx))
        {
            after.truncate(1);
        }
        after
    };
    let entry = func.get_entry_block(ctx);
    let mut seen = FxHashSet::from_iter([entry]);
    let mut open = FxHashSet::from_iter([entry]);
    let mut headers = FxHashSet::default();
    let mut stack = vec![(entry, successors(entry))];
    while let Some((block, after)) = stack.last_mut() {
        match after.pop() {
            Some(next) if seen.insert(next) => {
                open.insert(next);
                stack.push((next, successors(next)));
            }
            Some(next) => {
                if open.contains(&next) {
                    headers.insert(next);
                }
            }
            None => {
                open.remove(block);
                stack.pop();
            }
        }
    }
    blocks(ctx, func)
        .into_iter()
        .filter(|block| headers.contains(block))
        .collect()
}

/// Puts each of the walk's claims where a run can contradict it, for a build with proof checks.
/// What guard elision has removed since the walk is left out: a ready guard has a check of its
/// own.
pub(crate) fn watch_claims(
    ctx: &mut Context,
    lifted: &mut LiftedProgram,
    reach: &Reachability,
    claims: &[Claim],
) {
    let funcs: Vec<(String, FuncOp)> = lifted
        .module
        .get_body(ctx, 0)
        .deref(ctx)
        .iter(ctx)
        .filter_map(|op| Operation::get_op::<FuncOp>(op, ctx))
        .map(|func| (func.get_symbol_name(ctx).to_string(), func))
        .collect();
    let live_blocks: FxHashSet<Ptr<BasicBlock>> = funcs
        .iter()
        .flat_map(|&(_, func)| blocks(ctx, func))
        .collect();
    let live_ops: FxHashSet<Ptr<Operation>> = live_blocks
        .iter()
        .flat_map(|block| block.deref(ctx).iter(ctx).collect::<Vec<_>>())
        .collect();
    let by_symbol: FxHashMap<String, FuncOp> = funcs.into_iter().collect();
    for claim in claims {
        let (place, classes) = match claim {
            Claim::Unreached(block) => {
                if !live_blocks.contains(block) {
                    continue;
                }
                let head = block.deref(ctx).get_head().expect("a block has an op");
                (head, Vec::new())
            }
            Claim::NoInitializer { guard, path } => {
                if !live_ops.contains(guard) {
                    continue;
                }
                (*guard, path.clone())
            }
            Claim::Started { root, class } => {
                // Only a mark that holds is watched.
                if !lifted.metadata.marked_methods.contains(root) {
                    continue;
                }
                let Some(func) = by_symbol.get(root) else {
                    continue;
                };
                let head = func
                    .get_entry_block(ctx)
                    .deref(ctx)
                    .get_head()
                    .expect("a body has an op");
                (head, vec![class.clone()])
            }
        };
        // A class that is not lazy has started before `main`.
        if classes.iter().any(|class| !reach.class_init.is_lazy(class)) {
            continue;
        }
        let check = JavaWalkClaimOp::new(ctx, &classes).get_operation();
        check.insert_before(ctx, place);
        if let Some(site) = lifted.op_locations.get(&place).copied() {
            lifted.op_locations.insert(check, site);
        }
    }
}

/// Makes each marked method of the program check itself, for a build with proof checks: it
/// takes the count of allocations as it is entered, and checks it where it returns and where it
/// goes round a loop. No path that only throws gets to either, so the check needs nothing of what
/// the walk says about failure paths.
///
/// This checks the compiler in test builds and promises a user nothing: it sees only what a run
/// executes, and misses a method that leaves by a throw and recursion that never returns.
pub(crate) fn watch(ctx: &mut Context, lifted: &mut LiftedProgram, reach: &Reachability) {
    let marked = &lifted.metadata.marked_methods;
    if marked.is_empty() {
        return;
    }
    let funcs: Vec<(String, FuncOp)> = lifted
        .module
        .get_body(ctx, 0)
        .deref(ctx)
        .iter(ctx)
        .filter_map(|op| Operation::get_op::<FuncOp>(op, ctx))
        .map(|func| (func.get_symbol_name(ctx).to_string(), func))
        .filter(|(symbol, _)| marked.contains(symbol) && reach.methods.contains(symbol))
        .collect();
    for (symbol, func) in funcs {
        let method = named(
            lifted
                .func_methods
                .get(&symbol)
                .expect("a lifted function has its method"),
        );
        let entry = func.get_entry_block(ctx);
        let headers = loop_headers(ctx, func);
        let returns: Vec<Ptr<Operation>> = blocks(ctx, func)
            .into_iter()
            .filter_map(|block| block.deref(ctx).get_terminator(ctx))
            .filter(|&op| Operation::is_op::<JavaReturnOp>(op, ctx))
            .collect();
        let site = blocks(ctx, func)
            .into_iter()
            .flat_map(|block| block.deref(ctx).iter(ctx).collect::<Vec<_>>())
            .find_map(|op| lifted.op_locations.get(&op).copied())
            .expect("a lifted method's body has an op with a bytecode site");
        let long = jvm_type_to_pliron(ctx, &JvmType::Long);
        let begin = JavaInvokeStaticOp::new(
            ctx,
            NO_ALLOCATION_WATCH,
            "begin",
            "()J",
            Vec::new(),
            Some(long),
        )
        .get_operation();
        let first = entry.deref(ctx).get_head().expect("a body has an op");
        begin.insert_before(ctx, first);
        lifted.op_locations.insert(begin, site);
        let before = begin.deref(ctx).get_result(0);
        // Each check goes where the method can still be left alone: ahead of its return, or
        // ahead of everything a loop does.
        let places = returns.into_iter().chain(headers.into_iter().map(|block| {
            block
                .deref(ctx)
                .get_head()
                .expect("a block ends in a terminator")
        }));
        for place in places.collect::<Vec<_>>() {
            let name = JavaConstStringOp::from_str(ctx, &method);
            let text = name.get_result(ctx);
            let check = JavaInvokeStaticOp::new(
                ctx,
                NO_ALLOCATION_WATCH,
                "check",
                "(JLjava/lang/String;)V",
                vec![before, text],
                None,
            )
            .get_operation();
            name.get_operation().insert_before(ctx, place);
            check.insert_before(ctx, place);
            let at = lifted.op_locations.get(&place).copied().unwrap_or(site);
            lifted.op_locations.insert(name.get_operation(), at);
            lifted.op_locations.insert(check, at);
        }
    }
}

#[cfg(test)]
mod tests {
    use std::collections::BTreeSet;

    use super::SILENT_OPS;

    /// The ops that `Walk::actions` turns into what they allocate, call or raise.
    const JUDGED_OPS: &[&str] = &[
        "JavaNewOp",
        "JavaNewArrayOp",
        "JavaMultiNewArrayOp",
        "JavaConstClassOp",
        "JavaConstPrimitiveClassOp",
        "JavaInvokeStaticOp",
        "JavaInvokeSpecialOp",
        "JavaInvokeVirtualOp",
        "JavaInvokeInterfaceOp",
        "JavaCCallOp",
        "JavaInitClassOp",
        "JavaEnumLabelOp",
        "JavaCheckReceiverOp",
        "JavaGetFieldOp",
        "JavaPutFieldOp",
        "JavaArrayLengthOp",
        "JavaNullCheckOp",
        "JavaMonitorEnterOp",
        "JavaArrayGetOp",
        "JavaArraySetOp",
        "JavaCheckCastOp",
        "JavaBinOp",
        "JavaThrowOp",
    ];

    /// The ops of no method body the walk reads: the optimizer adds them after it, or they stand
    /// at module scope.
    const NEVER_READ_OPS: &[&str] = &[
        "JavaCastProofCheckOp",
        "JavaClassDeclOp",
        "JavaDispatchCheckOp",
        "JavaFieldFactCheckOp",
        "JavaFieldValueFactCheckOp",
        "JavaInitClassCheckOp",
        "JavaInstanceOfFoldCheckOp",
        "JavaLoadCheckOp",
        "JavaNonnullFoldCheckOp",
        "JavaNonnullReturnCheckOp",
        "JavaParamFactCheckOp",
        "JavaStaticFieldOp",
        "JavaWalkClaimOp",
    ];

    #[test]
    fn every_op_is_judged_or_known_to_do_nothing_once() {
        let dialect = crate::opt::load_elim::dialect_ops();
        let mut classified = BTreeSet::new();
        for op in [JUDGED_OPS, SILENT_OPS, NEVER_READ_OPS].concat() {
            assert!(classified.insert(op), "{op} is classified twice");
        }
        assert_eq!(classified, dialect);
    }

    /// The entries that codegen calls for an op, without a call in the program, and that can put
    /// something on the Java heap, with the op that the walk judges in their place.
    const EMITTED_ENTRIES: &[(&str, &str)] = &[
        ("jrt_alloc_array", "JavaNewArrayOp"),
        ("jrt_alloc_object", "JavaNewOp"),
        ("jrt_array_store_check", "JavaArraySetOp"),
        ("jrt_check_receiver", "JavaCheckReceiverOp"),
        ("jrt_check_special_receiver", "JavaCheckReceiverOp"),
        ("jrt_checkcast_array", "JavaCheckCastOp"),
        ("jrt_checkcast_class", "JavaCheckCastOp"),
        ("jrt_checkcast_interface", "JavaCheckCastOp"),
        ("jrt_class_for_meta", "JavaConstClassOp"),
        ("jrt_concat", "JavaInvokeStaticOp"),
        ("jrt_concat_fp", "JavaInvokeStaticOp"),
        ("jrt_enum_label", "JavaEnumLabelOp"),
        ("jrt_init_class", "JavaInitClassOp"),
        // The receiver check before an interface call finds what this would.
        ("jrt_itable_lookup", "JavaCheckReceiverOp"),
        // Runs before `main`.
        ("jrt_main_args", ""),
        ("jrt_monitor_enter", "JavaMonitorEnterOp"),
        ("jrt_multianewarray", "JavaMultiNewArrayOp"),
        ("jrt_primitive_class", "JavaConstPrimitiveClassOp"),
        // Implicit errors of the virtual machine do not count.
        ("jrt_signal_poll", ""),
        ("jrt_signal_poll_c_calls", ""),
        ("jrt_string_char_at", "JavaInvokeVirtualOp"),
        ("jrt_string_hash_code", "JavaInvokeVirtualOp"),
        ("jrt_system_arraycopy", "JavaInvokeStaticOp"),
        ("jrt_throw", "JavaThrowOp"),
        ("jrt_throw_aioobe", "JavaArrayGetOp"),
        ("jrt_throw_div_by_zero", "JavaBinOp"),
        ("jrt_throw_npe", "JavaNullCheckOp"),
        ("jrt_throw_sioobe", "JavaInvokeVirtualOp"),
        ("jrt_throw_stack_overflow", ""),
    ];

    #[test]
    fn every_entry_that_codegen_calls_itself_and_that_can_allocate_is_judged() {
        let mut emitted = BTreeSet::new();
        for source in [
            include_str!("codegen.rs"),
            include_str!("codegen/emit.rs"),
            include_str!("codegen/float_ops.rs"),
            include_str!("codegen/pending_check.rs"),
            include_str!("jrt_dialect.rs"),
            include_str!("lowering/ops.rs"),
        ] {
            // Every other piece between quotes is a literal, or code that names no entry.
            for text in source.split('"').filter(|text| text.starts_with("jrt_")) {
                if brolga_rt::lookup_runtime_fn(text)
                    .is_some_and(|spec| spec.heap != brolga_rt::HeapUse::Never)
                {
                    emitted.insert(text);
                }
            }
        }
        let listed: BTreeSet<&str> = EMITTED_ENTRIES.iter().map(|&(entry, _)| entry).collect();
        assert_eq!(emitted, listed);
        for (entry, op) in EMITTED_ENTRIES {
            assert!(
                op.is_empty() || JUDGED_OPS.contains(op),
                "{entry} belongs to {op}, which the walk does not judge"
            );
        }
    }
}
