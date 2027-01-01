//! Facts about the whole program that library and generated code ask and the compiler answers.
//! Each holds once reachability reaches one of its trigger methods.
//! Until then reachability does not follow the arm a branch on the fact takes when it holds, so
//! a program without the fact links none of that arm's code. `reach::prune` then folds every
//! branch on a fact to the arm of its answer, and IR verification checks that no query is left.

use std::sync::LazyLock;

use brolga_frontend::{
    ProgramMetadata,
    generic_signature::{
        ClassType, ReferenceType, TypeArgument, TypeParameter, class_signature,
        method_type_parameters,
    },
    java_dialect::{
        JavaBrOp, JavaCheckCastOp, JavaCmpPred, JavaCondBrOp, JavaConstClassOp, JavaConstIntOp,
        JavaICmpOp, JavaInstanceOfOp, JavaInvokeStaticOp, JavaMultiNewArrayOp, JavaNewArrayOp,
        JavaNewOp, JavaRefType, JavaUpcastOp,
    },
    mangle_method_symbol,
};
use pliron::{
    basic_block::BasicBlock,
    builtin::{
        op_interfaces::{
            BranchOpInterface, OneRegionInterface, OneResultInterface, SymbolOpInterface,
        },
        ops::FuncOp,
    },
    context::{Context, Ptr},
    linked_list::ContainsLinkedList,
    op::Op,
    operation::Operation,
    r#type::Typed,
    value::Value,
};
use rustc_hash::FxHashSet;

use crate::opt::check_exception::{drop_covering_check, erase_unreachable_blocks};

/// The library class whose static methods ask the facts.
pub(crate) const THREADS_CLASS: &str = "brolga/internal/Threads";

/// The library class that asks [`ProgramFact::ContentHandlerFactorySettable`].
const CONTENT_TYPES_CLASS: &str = "brolga/internal/net/ContentTypes";

/// A fact about the whole program.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) enum ProgramFact {
    /// More than one thread can run Java code: the task runner is reached.
    Cooperative,
    /// An uncaught exception's report depends on its `Thread`: code that can set an
    /// uncaught-exception handler, group or thread rename is reached.
    UncaughtNeedsThread,
    /// A pool of fork/join workers can start one: `PoolEngine.signal` is reached.
    TaskPool,
    /// The program names a fork/join class: a method of one is reached, or a type test.
    ForkJoin,
    /// System properties can change while the program runs: `System.props` is reached.
    SystemProperties,
    /// Some reachable code can create a handle with exact invocation behavior.
    ExactHandles,
    /// Reachable code can create a routed downcall handle.
    RoutedCalls,
    /// The program can set a content handler factory: `URLConnection.setContentHandlerFactory`
    /// is reached.
    ContentHandlerFactorySettable,
}

impl ProgramFact {
    pub(crate) const ALL: [ProgramFact; 8] = [
        ProgramFact::Cooperative,
        ProgramFact::UncaughtNeedsThread,
        ProgramFact::TaskPool,
        ProgramFact::ForkJoin,
        ProgramFact::SystemProperties,
        ProgramFact::ExactHandles,
        ProgramFact::RoutedCalls,
        ProgramFact::ContentHandlerFactorySettable,
    ];

    /// The static method that asks this fact.
    fn method(self) -> &'static str {
        match self {
            ProgramFact::Cooperative => "cooperative",
            ProgramFact::UncaughtNeedsThread => "uncaughtNeedsThread",
            ProgramFact::TaskPool => "taskPool",
            ProgramFact::ForkJoin => "forkJoin",
            ProgramFact::SystemProperties => "systemProperties",
            ProgramFact::ExactHandles => brolga_frontend::handles::EXACT_HANDLES_QUERY_METHOD,
            ProgramFact::RoutedCalls => "possible",
            ProgramFact::ContentHandlerFactorySettable => "factorySettable",
        }
    }

    fn owner(self) -> &'static str {
        match self {
            ProgramFact::ExactHandles => brolga_frontend::handles::EXACT_HANDLES_QUERY_CLASS,
            ProgramFact::RoutedCalls => "brolga/internal/foreign/Router",
            ProgramFact::ContentHandlerFactorySettable => CONTENT_TYPES_CLASS,
            _ => THREADS_CLASS,
        }
    }

    /// The methods whose reaching makes this fact hold.
    pub(crate) fn triggers(self) -> &'static [String] {
        static UNCAUGHT: LazyLock<[String; 6]> = LazyLock::new(|| {
            let handler = "(Ljava/lang/Thread$UncaughtExceptionHandler;)V";
            [
                mangle_method_symbol("java/lang/Thread", "setUncaughtExceptionHandler", handler),
                mangle_method_symbol(
                    "java/lang/Thread",
                    "setDefaultUncaughtExceptionHandler",
                    handler,
                ),
                mangle_method_symbol("java/lang/Thread$Common", "setHandler", handler),
                mangle_method_symbol("java/lang/Thread", "setName", "(Ljava/lang/String;)V"),
                mangle_method_symbol("java/lang/ThreadGroup", "<init>", "(Ljava/lang/String;)V"),
                mangle_method_symbol(
                    "java/lang/ThreadGroup",
                    "<init>",
                    "(Ljava/lang/ThreadGroup;Ljava/lang/String;)V",
                ),
            ]
        });
        static TASK_POOL: LazyLock<[String; 1]> = LazyLock::new(|| {
            [mangle_method_symbol(
                "java/util/concurrent/PoolEngine",
                "signal",
                "()V",
            )]
        });
        static SYSTEM_PROPERTIES: LazyLock<[String; 1]> = LazyLock::new(|| {
            [mangle_method_symbol(
                "java/lang/System",
                "props",
                "()Ljava/util/Properties;",
            )]
        });
        static EXACT_HANDLES: LazyLock<[String; 1]> = LazyLock::new(|| {
            [mangle_method_symbol(
                "java/lang/invoke/VarHandle",
                "withInvokeExactBehavior",
                "()Ljava/lang/invoke/VarHandle;",
            )]
        });
        static SET_CONTENT_FACTORY: LazyLock<[String; 1]> = LazyLock::new(|| {
            [mangle_method_symbol(
                "java/net/URLConnection",
                "setContentHandlerFactory",
                "(Ljava/net/ContentHandlerFactory;)V",
            )]
        });
        static ROUTED_CALLS: LazyLock<[String; 1]> = LazyLock::new(|| {
            [mangle_method_symbol(
                "java/lang/invoke/MethodHandle",
                "__jrtRouted",
                "(Ljava/lang/invoke/MethodType;Ljava/lang/Object;)Ljava/lang/invoke/MethodHandle;",
            )]
        });
        match self {
            ProgramFact::RoutedCalls => &*ROUTED_CALLS,
            ProgramFact::ContentHandlerFactorySettable => &*SET_CONTENT_FACTORY,
            ProgramFact::ExactHandles => &*EXACT_HANDLES,
            ProgramFact::Cooperative => std::slice::from_ref(&*crate::tasks::RUNNER_SYMBOL),
            ProgramFact::UncaughtNeedsThread => &*UNCAUGHT,
            ProgramFact::TaskPool => &*TASK_POOL,
            // By class and not by method: see `is_triggered_by`.
            ProgramFact::ForkJoin => &[],
            ProgramFact::SystemProperties => &*SYSTEM_PROPERTIES,
        }
    }

    /// Whether a method among `methods` makes this fact hold.
    pub(crate) fn is_reached(self, methods: &FxHashSet<String>) -> bool {
        match self {
            ProgramFact::ForkJoin => methods.iter().any(|symbol| self.is_triggered_by(symbol)),
            _ => self.triggers().iter().any(|s| methods.contains(s)),
        }
    }

    /// Whether reaching the method `symbol` makes this fact hold.
    pub(crate) fn is_triggered_by(self, symbol: &str) -> bool {
        static FORK_JOIN: LazyLock<[String; 3]> = LazyLock::new(|| {
            ["ForkJoinPool", "ForkJoinTask", "ForkJoinWorkerThread"].map(|class| {
                // The part of a method's symbol that all methods of the class and of its
                // nested classes start with.
                let class = format!("java/util/concurrent/{class}");
                let symbol = mangle_method_symbol(&class, "", "()V");
                let end = symbol
                    .find("__")
                    .expect("a method symbol separates the class");
                symbol[..end].to_string()
            })
        });
        match self {
            ProgramFact::ForkJoin => FORK_JOIN.iter().any(|prefix| symbol.starts_with(prefix)),
            _ => self.triggers().iter().any(|s| s == symbol),
        }
    }

    fn bit(self) -> u8 {
        1 << self as u8
    }
}

/// A set of facts: the ones that hold, or the ones whose arms reachability follows.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct ProgramFacts(u8);

impl ProgramFacts {
    pub(crate) fn holds(self, fact: ProgramFact) -> bool {
        self.0 & fact.bit() != 0
    }

    pub(crate) fn insert(&mut self, fact: ProgramFact) {
        self.0 |= fact.bit();
    }

    /// The set holding `fact` alone.
    pub(crate) fn only(fact: ProgramFact) -> ProgramFacts {
        let mut facts = ProgramFacts::default();
        facts.insert(fact);
        facts
    }

    /// The facts of `self` that are not in `other`.
    pub(crate) fn without(self, other: ProgramFacts) -> ProgramFacts {
        ProgramFacts(self.0 & !other.0)
    }

    pub(crate) fn is_empty(self) -> bool {
        self.0 == 0
    }
}

/// The class `op` tests or casts for, makes an array or an instance of, or names as a constant.
/// For an array, of any depth, the element's class, which `getComponentType` gives back.
pub(crate) fn named_class(ctx: &Context, op: Ptr<Operation>) -> Option<String> {
    let class = if let Some(test) = Operation::get_op::<JavaInstanceOfOp>(op, ctx) {
        test.target(ctx)
    } else if let Some(cast) = Operation::get_op::<JavaCheckCastOp>(op, ctx) {
        cast.target(ctx)
    } else if let Some(constant) = Operation::get_op::<JavaConstClassOp>(op, ctx) {
        constant.class_name(ctx)
    } else if let Some(new) = Operation::get_op::<JavaNewOp>(op, ctx) {
        new.class_name(ctx)
    } else if Operation::is_op::<JavaNewArrayOp>(op, ctx)
        || Operation::is_op::<JavaMultiNewArrayOp>(op, ctx)
    {
        let ty = op.deref(ctx).get_result(0).get_type(ctx);
        ty.deref(ctx)
            .downcast_ref::<JavaRefType>()
            .expect("a new array has a reference type")
            .descriptor()
            .to_owned()
    } else {
        return None;
    };
    let element = class.trim_start_matches('[');
    if element.len() == class.len() {
        return Some(class);
    }
    let element = element.strip_prefix('L').unwrap_or(element);
    Some(element.strip_suffix(';').unwrap_or(element).to_owned())
}

/// Whether `Class`'s queries lead from `class` to a fork/join class: it is one, or one is among
/// its supertypes, the classes it is nested in, or the types its generic signature and theirs
/// name. A program that has such a class can tell which class the common pool and its threads
/// have without calling a method of one.
///
/// `cleared` holds the classes earlier calls walked. No class is walked twice, so it is only good
/// while every call has returned false.
pub(crate) fn leads_to_fork_join(
    metadata: &ProgramMetadata,
    class: &str,
    cleared: &mut FxHashSet<String>,
) -> bool {
    let mut pending = vec![class.to_owned()];
    while let Some(name) = pending.pop() {
        if name.starts_with("java/util/concurrent/ForkJoin") {
            return true;
        }
        if !cleared.insert(name.clone()) {
            continue;
        }
        class_relations(metadata, &name, &mut pending);
    }
    false
}

/// Classes a Class object can expose through hierarchy, enclosure and generic queries.
pub(crate) fn class_relations(metadata: &ProgramMetadata, name: &str, pending: &mut Vec<String>) {
    if let Some(info) = metadata.get(name) {
        pending.extend(info.super_name.clone());
        pending.extend(info.interfaces.iter().cloned());
    }
    pending.extend(metadata.declaring_classes.get(name).cloned());
    if let Some(enclosing) = metadata.enclosing_classes.get(name) {
        pending.push(enclosing.class.clone());
        // A method's type variables are seen from the classes declared in it. A
        // signature that cannot be read names nothing: the JVM throws for it.
        if let Some(method) = &enclosing.method
            && let Some(generic) = metadata
                .generic_methods
                .get(&(enclosing.class.clone(), method.clone()))
            && let Ok(parameters) = method_type_parameters(&generic.signature)
        {
            bound_classes(&parameters, pending);
        }
    }
    if let Some(text) = metadata.signatures.get(name)
        && let Ok(signature) = class_signature(text)
    {
        bound_classes(&signature.parameters, pending);
        for supertype in std::iter::once(&signature.superclass).chain(&signature.interfaces) {
            class_type_classes(supertype, pending);
        }
    }
}

fn bound_classes(parameters: &[TypeParameter], found: &mut Vec<String>) {
    for bound in parameters.iter().flat_map(|parameter| &parameter.bounds) {
        reference_classes(bound, found);
    }
}

fn reference_classes(ty: &ReferenceType, found: &mut Vec<String>) {
    match ty {
        ReferenceType::Class(class) => class_type_classes(class, found),
        ReferenceType::Array { element, .. } => reference_classes(element, found),
        ReferenceType::Variable(_) | ReferenceType::Primitive(_) => {}
    }
}

fn class_type_classes(class: &ClassType, found: &mut Vec<String>) {
    let mut name = class.name.clone();
    found.push(name.clone());
    let mut arguments = vec![&class.arguments];
    for (inner, inner_arguments) in &class.inner {
        name = format!("{name}${inner}");
        found.push(name.clone());
        arguments.push(inner_arguments);
    }
    for argument in arguments.into_iter().flatten() {
        match argument {
            TypeArgument::Any => {}
            TypeArgument::Extends(ty) | TypeArgument::Super(ty) | TypeArgument::Exact(ty) => {
                reference_classes(ty, found);
            }
        }
    }
}

/// The fact `op` asks, when it calls a program query.
pub(crate) fn query_fact(ctx: &Context, op: Ptr<Operation>) -> Option<ProgramFact> {
    let call = Operation::get_op::<JavaInvokeStaticOp>(op, ctx)?;
    if call.descriptor(ctx) != "()Z" {
        return None;
    }
    let name = call.name(ctx);
    let owner = call.owner(ctx);
    ProgramFact::ALL
        .into_iter()
        .find(|f| f.owner() == owner && f.method() == name)
}

/// The fact the branch ending `block` tests, with the successor it takes when the fact holds.
pub(crate) fn fact_successor(
    ctx: &Context,
    block: Ptr<BasicBlock>,
) -> Option<(ProgramFact, usize)> {
    let branch = block.deref(ctx).get_terminator(ctx)?;
    Operation::get_op::<JavaCondBrOp>(branch, ctx)?;
    let cmp_op = branch.deref(ctx).get_operand(0).defining_op()?;
    let cmp = Operation::get_op::<JavaICmpOp>(cmp_op, ctx)?;
    let fact = cmp_op
        .deref(ctx)
        .get_operand(0)
        .defining_op()
        .and_then(|d| query_fact(ctx, d))?;
    Some((
        fact,
        match cmp.pred(ctx) {
            JavaCmpPred::Ne => 0,
            JavaCmpPred::Eq => 1,
            pred => panic!(
                "{}.{}() is tested with `{}`",
                fact.owner(),
                fact.method(),
                pred.as_str()
            ),
        },
    ))
}

/// Panics unless `query`, a call that asks a fact, is only the condition of `if`s, which `javac`
/// writes as a compare with zero that a branch tests. Reachability then follows the arm of the
/// answer and nothing else that depends on it.
pub(crate) fn assert_query_branches(ctx: &Context, query: Ptr<Operation>) {
    for u in query.deref(ctx).get_result(0).uses(ctx) {
        let cmp = u.user_op();
        let zero = cmp.deref(ctx).get_operand(1).defining_op();
        let tested = Operation::is_op::<JavaICmpOp>(cmp, ctx)
            && u.find_index(ctx) == 0
            && zero
                .and_then(|z| Operation::get_op::<JavaConstIntOp>(z, ctx))
                .is_some_and(|z| z.value(ctx) == 0)
            && cmp.deref(ctx).get_result(0).uses(ctx).iter().all(|b| {
                let branch = b.user_op();
                Operation::is_op::<JavaCondBrOp>(branch, ctx)
                    && b.find_index(ctx) == 0
                    && branch
                        .deref(ctx)
                        .get_parent_block()
                        .is_some_and(|bb| fact_successor(ctx, bb).is_some())
            });
        assert!(
            tested,
            "a program query is used other than as the condition of an `if`"
        );
    }
}

/// The successor a branch on `fact` keeps when `facts` hold: `held`, the arm for the fact
/// holding, or the other. Pruning folds each branch to it, and `--why` follows only it.
pub(crate) fn taken_arm(fact: ProgramFact, held: usize, facts: ProgramFacts) -> usize {
    if facts.holds(fact) { held } else { 1 - held }
}

/// Replaces every branch on a fact in `func` with a jump to the arm of its answer in `facts`,
/// then erases the queries and the arms that no longer run. A block whose branch was folded
/// then absorbs the blocks it alone jumps to, so the method is left as it would be written
/// without the branch.
pub(crate) fn fold(ctx: &mut Context, func: FuncOp, facts: ProgramFacts) {
    let blocks: Vec<Ptr<BasicBlock>> = func.get_region(ctx).deref(ctx).iter(ctx).collect();
    let mut folded = Vec::new();
    for block in blocks {
        let Some((fact, held)) = fact_successor(ctx, block) else {
            continue;
        };
        let taken = taken_arm(fact, held, facts);
        let branch = block
            .deref(ctx)
            .get_terminator(ctx)
            .expect("a fact branch ends its block");
        let args = Operation::get_op::<JavaCondBrOp>(branch, ctx)
            .expect("a fact branch is a cond_br")
            .successor_operands(ctx, taken);
        let target = branch.deref(ctx).get_successor(taken);
        let cmp = branch
            .deref(ctx)
            .get_operand(0)
            .defining_op()
            .expect("a fact branch tests a compare");
        JavaBrOp::new(ctx, target, args)
            .get_operation()
            .insert_before(ctx, branch);
        Operation::erase(branch, ctx);
        if cmp.deref(ctx).get_result(0).uses(ctx).is_empty() {
            let zero = cmp
                .deref(ctx)
                .get_operand(1)
                .defining_op()
                .expect("a fact is compared with a constant zero");
            Operation::erase(cmp, ctx);
            if zero.deref(ctx).get_result(0).uses(ctx).is_empty() {
                Operation::erase(zero, ctx);
            }
        }
        folded.push(block);
    }
    if folded.is_empty() {
        return;
    }
    // Every compare of a query fed only branches, all folded above, so each query is unused.
    let queries: Vec<Ptr<Operation>> = func
        .get_region(ctx)
        .deref(ctx)
        .iter(ctx)
        .flat_map(|bb| bb.deref(ctx).iter(ctx).collect::<Vec<_>>())
        .filter(|&op| query_fact(ctx, op).is_some())
        .collect();
    for query in queries {
        drop_covering_check(ctx, query);
        Operation::erase(query, ctx);
    }
    erase_unreachable_blocks(ctx, func);
    let mut live: FxHashSet<Ptr<BasicBlock>> = func.get_region(ctx).deref(ctx).iter(ctx).collect();
    for block in folded {
        if live.contains(&block) {
            absorb_jump_targets(ctx, block, &mut live);
        }
    }
}

/// While `block` ends with a jump to another block that has no other predecessor, moves that
/// block's ops to the end of `block`, gives its arguments the jump's values, and erases it,
/// removing it from `live`. The moved ops keep their source locations, and a moved
/// `java.check_exception` keeps its handler.
fn absorb_jump_targets(
    ctx: &mut Context,
    block: Ptr<BasicBlock>,
    live: &mut FxHashSet<Ptr<BasicBlock>>,
) {
    loop {
        let jump = block
            .deref(ctx)
            .get_terminator(ctx)
            .expect("a block ends with a terminator");
        if !Operation::is_op::<JavaBrOp>(jump, ctx) {
            return;
        }
        let succ = jump.deref(ctx).get_successor(0);
        if succ == block || succ.num_preds(ctx) != 1 {
            return;
        }
        let args: Vec<Value> = jump.deref(ctx).operands().collect();
        Operation::erase(jump, ctx);
        let params: Vec<Value> = succ.deref(ctx).arguments().collect();
        for (param, arg) in params.into_iter().zip(args) {
            let param_ty = param.get_type(ctx);
            // An edge widens a reference to the block argument's type; an upcast keeps the
            // type every use was written against.
            let value = if arg.get_type(ctx) != param_ty
                && arg.get_type(ctx).deref(ctx).is::<JavaRefType>()
                && param_ty.deref(ctx).is::<JavaRefType>()
            {
                let up = JavaUpcastOp::new(ctx, arg, param_ty);
                up.get_operation().insert_at_back(block, ctx);
                up.get_result(ctx)
            } else {
                arg
            };
            param.replace_all_uses_with(ctx, &value);
        }
        let ops: Vec<Ptr<Operation>> = succ.deref(ctx).iter(ctx).collect();
        for op in ops {
            op.unlink(ctx);
            op.insert_at_back(block, ctx);
        }
        live.remove(&succ);
        BasicBlock::erase(succ, ctx);
    }
}

/// Fails if `func` still asks a fact, which `prune` folds. With the queries gone and every block
/// reachable, no arm of the other answer is left.
pub(crate) fn verify_folded(ctx: &Context, func: FuncOp) -> Result<(), String> {
    let asked = func
        .get_region(ctx)
        .deref(ctx)
        .iter(ctx)
        .flat_map(|bb| bb.deref(ctx).iter(ctx).collect::<Vec<_>>())
        .find_map(|op| query_fact(ctx, op));
    match asked {
        Some(fact) => Err(format!(
            "`{}` still asks {}.{}()",
            func.get_symbol_name(ctx),
            fact.owner(),
            fact.method()
        )),
        None => Ok(()),
    }
}

#[cfg(test)]
mod tests {
    use brolga_frontend::java_dialect::JavaReturnOp;
    use pliron::{
        builtin::{
            op_interfaces::SingleBlockRegionInterface,
            ops::ModuleOp,
            types::{FunctionType, IntegerType, Signedness},
        },
        printable::Printable,
        r#type::TypeHandle,
    };

    use super::*;
    use crate::opt::check_exception::{Pass, verify_after};

    /// A module with `f() -> int` that returns 1 when `fact` holds and 2 when it does not,
    /// testing it with `pred`, as `javac`'s `ifne` (`Ne`) or `ifeq` (`Eq`) does.
    fn fact_function(
        ctx: &mut Context,
        fact: ProgramFact,
        pred: JavaCmpPred,
    ) -> (ModuleOp, FuncOp) {
        let module = ModuleOp::new(ctx, "m".try_into().unwrap());
        let i32_ty: TypeHandle = IntegerType::get(ctx, 32, Signedness::Signed).into();
        let func = FuncOp::new(
            ctx,
            "f".try_into().unwrap(),
            FunctionType::get(ctx, vec![], vec![i32_ty]),
        );
        let entry = func.get_entry_block(ctx);
        let region = func.get_region(ctx);
        let returning = |ctx: &mut Context, value: i32| {
            let bb = BasicBlock::new(ctx, None, vec![]);
            bb.insert_at_back(region, ctx);
            let k = JavaConstIntOp::new(ctx, value);
            k.get_operation().insert_at_back(bb, ctx);
            JavaReturnOp::new(ctx, Some(k.get_result(ctx)))
                .get_operation()
                .insert_at_back(bb, ctx);
            bb
        };
        let holds = returning(ctx, 1);
        let fails = returning(ctx, 2);
        let query = JavaInvokeStaticOp::new(
            ctx,
            fact.owner(),
            fact.method(),
            "()Z",
            vec![],
            Some(i32_ty),
        );
        query.get_operation().insert_at_back(entry, ctx);
        let zero = JavaConstIntOp::new(ctx, 0);
        zero.get_operation().insert_at_back(entry, ctx);
        let answer = query.get_operation().deref(ctx).get_result(0);
        let cmp = JavaICmpOp::new(ctx, pred, answer, zero.get_result(ctx));
        cmp.get_operation().insert_at_back(entry, ctx);
        let (taken, fallthrough) = match pred {
            JavaCmpPred::Ne => (holds, fails),
            _ => (fails, holds),
        };
        JavaCondBrOp::new(ctx, cmp.get_result(ctx), taken, vec![], fallthrough, vec![])
            .get_operation()
            .insert_at_back(entry, ctx);
        module.append_operation(ctx, func.get_operation(), 0);
        (module, func)
    }

    /// The constants `func` returns.
    fn returned(ctx: &Context, func: FuncOp) -> Vec<i32> {
        func.get_region(ctx)
            .deref(ctx)
            .iter(ctx)
            .flat_map(|bb| bb.deref(ctx).iter(ctx).collect::<Vec<_>>())
            .filter(|&op| Operation::is_op::<JavaReturnOp>(op, ctx))
            .map(|ret| {
                let k = ret.deref(ctx).get_operand(0).defining_op().unwrap();
                Operation::get_op::<JavaConstIntOp>(k, ctx)
                    .unwrap()
                    .value(ctx)
            })
            .collect()
    }

    #[test]
    fn each_answer_keeps_only_its_own_arm() {
        for fact in ProgramFact::ALL {
            for pred in [JavaCmpPred::Ne, JavaCmpPred::Eq] {
                for holds in [false, true] {
                    let ctx = &mut Context::new();
                    let (module, func) = fact_function(ctx, fact, pred);
                    let entry = func.get_entry_block(ctx);
                    assert_eq!(fact_successor(ctx, entry).map(|(f, _)| f), Some(fact));
                    let mut facts = ProgramFacts::default();
                    // The other fact holds, so only `fact` decides the arm.
                    for other in ProgramFact::ALL.into_iter().filter(|&f| f != fact) {
                        facts.insert(other);
                    }
                    if holds {
                        facts.insert(fact);
                    }
                    fold(ctx, func, facts);
                    let kept = if holds { 1 } else { 2 };
                    assert_eq!(
                        returned(ctx, func),
                        [kept],
                        "{fact:?} {holds} with {pred:?}"
                    );
                    verify_after(ctx, module, Pass::ClassInit).unwrap();
                }
            }
        }
    }

    /// A module with `f() -> int` shaped as the lifter writes a method: an entry block that jumps
    /// to the block of the first instruction, which defines `5`. With `arm`, that block then
    /// branches on `fact` to an arm that calls `A.arm()` and joins the rest of the method, which
    /// returns the `5` it is passed. Without it, the block returns the `5` directly, after a
    /// call to `A.arm()` when `call` is set: the method written without the branch.
    fn head_function(
        ctx: &mut Context,
        arm: Option<ProgramFact>,
        call: bool,
    ) -> (ModuleOp, FuncOp) {
        let module = ModuleOp::new(ctx, "m".try_into().unwrap());
        let i32_ty: TypeHandle = IntegerType::get(ctx, 32, Signedness::Signed).into();
        let func = FuncOp::new(
            ctx,
            "f".try_into().unwrap(),
            FunctionType::get(ctx, vec![], vec![i32_ty]),
        );
        let entry = func.get_entry_block(ctx);
        let region = func.get_region(ctx);
        let block = |ctx: &mut Context, args: Vec<TypeHandle>| {
            let bb = BasicBlock::new(ctx, None, args);
            bb.insert_at_back(region, ctx);
            bb
        };
        let call_arm = |ctx: &mut Context, bb: Ptr<BasicBlock>| {
            JavaInvokeStaticOp::new(ctx, "A", "arm", "()V", vec![], None)
                .get_operation()
                .insert_at_back(bb, ctx);
        };
        let head = block(ctx, vec![]);
        JavaBrOp::new(ctx, head, vec![])
            .get_operation()
            .insert_at_back(entry, ctx);
        let five = JavaConstIntOp::new(ctx, 5);
        five.get_operation().insert_at_back(head, ctx);
        let five = five.get_result(ctx);
        let Some(fact) = arm else {
            if call {
                call_arm(ctx, head);
            }
            JavaReturnOp::new(ctx, Some(five))
                .get_operation()
                .insert_at_back(head, ctx);
            module.append_operation(ctx, func.get_operation(), 0);
            return (module, func);
        };
        let arm = block(ctx, vec![]);
        let rest = block(ctx, vec![i32_ty]);
        let query = JavaInvokeStaticOp::new(
            ctx,
            fact.owner(),
            fact.method(),
            "()Z",
            vec![],
            Some(i32_ty),
        );
        query.get_operation().insert_at_back(head, ctx);
        let zero = JavaConstIntOp::new(ctx, 0);
        zero.get_operation().insert_at_back(head, ctx);
        let answer = query.get_operation().deref(ctx).get_result(0);
        let cmp = JavaICmpOp::new(ctx, JavaCmpPred::Eq, answer, zero.get_result(ctx));
        cmp.get_operation().insert_at_back(head, ctx);
        JavaCondBrOp::new(ctx, cmp.get_result(ctx), rest, vec![five], arm, vec![])
            .get_operation()
            .insert_at_back(head, ctx);
        call_arm(ctx, arm);
        JavaBrOp::new(ctx, rest, vec![five])
            .get_operation()
            .insert_at_back(arm, ctx);
        let x = rest.deref(ctx).get_argument(0);
        JavaReturnOp::new(ctx, Some(x))
            .get_operation()
            .insert_at_back(rest, ctx);
        module.append_operation(ctx, func.get_operation(), 0);
        (module, func)
    }

    /// `func` as text, with its value and block names numbered in order of appearance, so two
    /// functions built in different contexts compare equal when only those names differ.
    fn ir_text(ctx: &Context, func: FuncOp) -> String {
        let text = func.get_operation().disp(ctx).to_string();
        let mut names: Vec<String> = Vec::new();
        let mut out = String::new();
        let mut token = String::new();
        let mut flush = |token: &mut String, out: &mut String| {
            let generated = token
                .strip_prefix('v')
                .is_some_and(|n| !n.is_empty() && n.bytes().all(|b| b.is_ascii_digit()))
                || token.contains("block");
            if generated {
                let i = names.iter().position(|n| n == token).unwrap_or_else(|| {
                    names.push(token.clone());
                    names.len() - 1
                });
                out.push_str(&format!("n{i}"));
            } else {
                out.push_str(token);
            }
            token.clear();
        };
        for c in text.chars() {
            if c.is_ascii_alphanumeric() || c == '_' {
                token.push(c);
            } else {
                flush(&mut token, &mut out);
                out.push(c);
            }
        }
        flush(&mut token, &mut out);
        out
    }

    #[test]
    fn a_folded_arm_at_the_head_leaves_the_method_written_without_it() {
        for fact in ProgramFact::ALL {
            for holds in [false, true] {
                let ctx = &mut Context::new();
                let (module, func) = head_function(ctx, Some(fact), false);
                let facts = if holds {
                    ProgramFacts::only(fact)
                } else {
                    ProgramFacts::default()
                };
                fold(ctx, func, facts);
                verify_after(ctx, module, Pass::ClassInit).unwrap();
                let plain = &mut Context::new();
                let (_, written) = head_function(plain, None, holds);
                assert_eq!(
                    ir_text(ctx, func),
                    ir_text(plain, written),
                    "{fact:?} {holds}"
                );
            }
        }
    }

    #[test]
    fn an_absorbed_argument_keeps_its_wider_type() {
        let ctx = &mut Context::new();
        let module = ModuleOp::new(ctx, "m".try_into().unwrap());
        let i32_ty: TypeHandle = IntegerType::get(ctx, 32, Signedness::Signed).into();
        let string: TypeHandle = JavaRefType::get(ctx, "java/lang/String".to_owned()).into();
        let object: TypeHandle = JavaRefType::get(ctx, "java/lang/Object".to_owned()).into();
        let func = FuncOp::new(
            ctx,
            "f".try_into().unwrap(),
            FunctionType::get(ctx, vec![string], vec![object]),
        );
        let entry = func.get_entry_block(ctx);
        let s = entry.deref(ctx).get_argument(0);
        let region = func.get_region(ctx);
        let rest = BasicBlock::new(ctx, None, vec![object]);
        rest.insert_at_back(region, ctx);
        let x = rest.deref(ctx).get_argument(0);
        JavaReturnOp::new(ctx, Some(x))
            .get_operation()
            .insert_at_back(rest, ctx);
        let other = BasicBlock::new(ctx, None, vec![]);
        other.insert_at_back(region, ctx);
        JavaReturnOp::new(ctx, Some(s))
            .get_operation()
            .insert_at_back(other, ctx);
        let fact = ProgramFact::Cooperative;
        let query = JavaInvokeStaticOp::new(
            ctx,
            fact.owner(),
            fact.method(),
            "()Z",
            vec![],
            Some(i32_ty),
        );
        query.get_operation().insert_at_back(entry, ctx);
        let zero = JavaConstIntOp::new(ctx, 0);
        zero.get_operation().insert_at_back(entry, ctx);
        let answer = query.get_operation().deref(ctx).get_result(0);
        let cmp = JavaICmpOp::new(ctx, JavaCmpPred::Ne, answer, zero.get_result(ctx));
        cmp.get_operation().insert_at_back(entry, ctx);
        JavaCondBrOp::new(ctx, cmp.get_result(ctx), other, vec![], rest, vec![s])
            .get_operation()
            .insert_at_back(entry, ctx);
        module.append_operation(ctx, func.get_operation(), 0);

        fold(ctx, func, ProgramFacts::default());
        verify_after(ctx, module, Pass::ClassInit).unwrap();
        assert_eq!(func.get_region(ctx).deref(ctx).iter(ctx).count(), 1);
        let ret = entry.deref(ctx).get_terminator(ctx).unwrap();
        let returned = ret.deref(ctx).get_operand(0);
        let up = returned.defining_op().unwrap();
        assert!(Operation::is_op::<JavaUpcastOp>(up, ctx));
        assert_eq!(up.deref(ctx).get_operand(0), s);
        assert_eq!(returned.get_type(ctx), object);
    }

    #[test]
    fn a_query_left_unfolded_fails_verification() {
        for fact in ProgramFact::ALL {
            let ctx = &mut Context::new();
            let (module, _) = fact_function(ctx, fact, JavaCmpPred::Ne);
            let err = verify_after(ctx, module, Pass::ClassInit)
                .unwrap_err()
                .to_string();
            let expected = format!("`f` still asks {}.{}()", fact.owner(), fact.method());
            assert!(err.contains(&expected), "{err}");
        }
    }
}
