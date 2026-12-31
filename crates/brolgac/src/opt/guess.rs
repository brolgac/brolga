//! Guesses the class of the receiver of a call that objects of several classes can answer.
//!
//! A library method asks for a copy in its callers with `@brolga.internal.InlineOften`. A call
//! that could run it, but for other classes in the program, gets a test in front. An object of
//! exactly the class that declares the method takes a direct call, which the inliner then
//! copies, and any other takes the call as it was, null included.
//!
//! The guesses are the classes that declare such a method and have objects, at most
//! [`MAX_CLASSES`] for a call. A superclass comes before its subclasses, which are the more special
//! ones. That needs no fact about the program. A wrong guess costs the test.
//!
//! Bounds: each block is read once. A caller gets at most [`MAX_TESTS`] tests, for its deepest
//! calls, so what splitting its blocks moves is linear in its size.

use std::{cmp::Reverse, collections::BTreeMap};

use brolga_frontend::{
    ProgramMetadata,
    java_dialect::{
        JavaBrOp, JavaCondBrOp, JavaHasClassOp, JavaInvokeInterfaceOp, JavaInvokeVirtualOp,
        inline_requested,
    },
};
use pliron::{
    basic_block::BasicBlock,
    builtin::{
        op_interfaces::{
            OneRegionInterface, OneResultInterface, SingleBlockRegionInterface, SymbolOpInterface,
        },
        ops::{FuncOp, ModuleOp},
    },
    context::{Context, Ptr},
    linked_list::ContainsLinkedList,
    op::Op,
    operation::Operation,
    r#type::Typed,
    value::Value,
};
use rustc_hash::FxHashSet;

use crate::opt::{
    OpProvenance, cha,
    domtree::DomTree,
    inline,
    often::{Often, Sites},
};

/// The most tests in one caller. A copied lookup takes up to six of the
/// [`inline::MAX_REQUESTED_INLINES_PER_CALLER`] copies a caller may get, and a test without a copy
/// behind it gains nothing.
const MAX_TESTS: usize = 16;

/// The most classes to test for in front of one call. `opt::class_switch` makes the tests load the
/// object's class once, so the second is one comparison.
const MAX_CLASSES: usize = 2;

/// The classes whose methods ask to be copied, by the method's name and descriptor.
type Asking = BTreeMap<(String, String), Vec<String>>;

/// Puts a test in front of each call of `module` that runs often and that a method asking for a
/// copy could answer. Returns how many.
pub(super) fn run_guess(
    ctx: &mut Context,
    module: ModuleOp,
    metadata: &ProgramMetadata,
    instantiated: &FxHashSet<String>,
    provenance: &mut OpProvenance<'_>,
    often: &Often,
) -> usize {
    let mut funcs: Vec<(String, FuncOp)> = Vec::new();
    let mut asking = Asking::new();
    let mut defined = FxHashSet::default();
    for op in module.get_body(ctx, 0).deref(ctx).iter(ctx) {
        let Some(func) = Operation::get_op::<FuncOp>(op, ctx) else {
            continue;
        };
        let sym = func.get_symbol_name(ctx).to_string();
        if inline_requested(ctx, func).is_some()
            && let Some(method) = provenance.func_methods.get(&sym)
            && instantiated.contains(&method.class)
        {
            asking
                .entry((method.name.clone(), method.descriptor.clone()))
                .or_default()
                .push(method.class.clone());
        }
        defined.insert(sym.clone());
        funcs.push((sym, func));
    }
    if asking.is_empty() {
        return 0;
    }
    let mut guessed = 0;
    for (sym, func) in funcs {
        let sites = often.sites(provenance, &sym);
        let found = guesses(ctx, func, metadata, &asking, &defined, sites);
        for (call, class) in found {
            test_receiver(ctx, call, &class, metadata, &defined, provenance);
            guessed += 1;
        }
    }
    guessed
}

/// The calls of `func` to put a test in front of, each with the class to test for.
fn guesses(
    ctx: &Context,
    func: FuncOp,
    metadata: &ProgramMetadata,
    asking: &Asking,
    defined: &FxHashSet<String>,
    sites: Sites,
) -> Vec<(Ptr<Operation>, String)> {
    let mut found = Vec::new();
    for bb in func.get_region(ctx).deref(ctx).iter(ctx) {
        for op in bb.deref(ctx).iter(ctx) {
            let Some((_, name, descriptor)) = dispatched(ctx, op) else {
                continue;
            };
            let Some(classes) = asking.get(&(name, descriptor)) else {
                continue;
            };
            // Only where the call runs the method that asks.
            let mut fitting: Vec<&String> = classes
                .iter()
                .filter(|class| {
                    cha::declarer_for_class(ctx, op, class, metadata, defined).as_ref()
                        == Some(class)
                })
                .collect();
            // The inliner copies nothing into a `try`.
            if fitting.is_empty() || inline::is_in_try(ctx, op) {
                continue;
            }
            // The number of other candidates that a class extends puts superclasses first.
            let supers = |class: &str| {
                classes
                    .iter()
                    .filter(|c| metadata.is_subtype(class, c))
                    .count()
            };
            fitting.sort_by_key(|class| (supers(class), *class));
            fitting.truncate(MAX_CLASSES);
            found.extend(fitting.into_iter().map(|class| (bb, op, class.clone())));
        }
    }
    // The inliner copies nothing into a caller this large.
    let too_large = || inline::count_func_ops(ctx, func, true) >= inline::MAX_REQUESTED_CALLER_OPS;
    if found.is_empty() || too_large() {
        return Vec::new();
    }
    let depths = DomTree::build(ctx, func).loop_depths();
    let mut found: Vec<(u32, Ptr<Operation>, String)> = found
        .into_iter()
        .map(|(bb, op, class)| (depths.get(&bb).copied().unwrap_or(0), op, class))
        .filter(|&(depth, ..)| sites.runs_often(depth))
        .collect();
    found.sort_by_key(|&(depth, ..)| Reverse(depth));
    found.truncate(MAX_TESTS);
    found
        .into_iter()
        .map(|(_, op, class)| (op, class))
        .collect()
}

/// The class or interface, name and descriptor that the dispatched call `op` names.
fn dispatched(ctx: &Context, op: Ptr<Operation>) -> Option<(String, String, String)> {
    if let Some(call) = Operation::get_op::<JavaInvokeInterfaceOp>(op, ctx) {
        return Some((call.owner(ctx), call.name(ctx), call.descriptor(ctx)));
    }
    let call = Operation::get_op::<JavaInvokeVirtualOp>(op, ctx)?;
    Some((call.owner(ctx), call.name(ctx), call.descriptor(ctx)))
}

/// Turns `call` into a test of its receiver, a direct call for an object of exactly `class`, and
/// `call` itself for any other.
fn test_receiver(
    ctx: &mut Context,
    call: Ptr<Operation>,
    class: &str,
    metadata: &ProgramMetadata,
    defined: &FxHashSet<String>,
    provenance: &mut OpProvenance<'_>,
) {
    let before = call
        .deref(ctx)
        .get_parent_block()
        .expect("a call is in a block");
    let args: Vec<Value> = call.deref(ctx).operands().collect();
    let result = (call.deref(ctx).get_num_results() > 0).then(|| call.deref(ctx).get_result(0));
    let result_ty = result.map(|value| value.get_type(ctx));

    let matched = BasicBlock::new(ctx, None, vec![]);
    let other = BasicBlock::new(ctx, None, vec![]);
    let after = BasicBlock::new(ctx, None, result_ty.into_iter().collect());
    matched.insert_after(ctx, before);
    other.insert_after(ctx, matched);
    after.insert_after(ctx, other);

    let tail: Vec<Ptr<Operation>> = {
        let ops = before.deref(ctx);
        let from_call = ops.iter(ctx).skip_while(|&op| op != call);
        from_call.skip(1).collect()
    };
    for op in tail {
        op.unlink(ctx);
        op.insert_at_back(after, ctx);
    }
    if let Some(result) = result {
        let joined = after.deref(ctx).get_argument(0);
        result.replace_all_uses_with(ctx, &joined);
    }

    let (owner, name, descriptor) = dispatched(ctx, call).expect("a dispatched call");
    let guess = if Operation::is_op::<JavaInvokeInterfaceOp>(call, ctx) {
        JavaInvokeInterfaceOp::new(ctx, owner, name, descriptor, args.clone(), result_ty)
            .get_operation()
    } else {
        JavaInvokeVirtualOp::new(ctx, owner, name, descriptor, args.clone(), result_ty)
            .get_operation()
    };
    guess.insert_at_back(matched, ctx);
    provenance.replace(call, guess);
    let direct =
        cha::devirtualize_for_class(ctx, guess, class, true, metadata, defined, provenance)
            .expect("the class says which method runs");

    call.unlink(ctx);
    call.insert_at_back(other, ctx);
    for (block, made_by) in [(matched, direct), (other, call)] {
        let values = result
            .map(|_| made_by.deref(ctx).get_result(0))
            .into_iter()
            .collect();
        let join = JavaBrOp::new(ctx, after, values).get_operation();
        join.insert_at_back(block, ctx);
        provenance.replace(call, join);
    }

    let test = JavaHasClassOp::new(ctx, args[0], class);
    test.get_operation().insert_at_back(before, ctx);
    provenance.replace(call, test.get_operation());
    let condition = test.get_result(ctx);
    let branch = JavaCondBrOp::new(ctx, condition, matched, vec![], other, vec![]).get_operation();
    branch.insert_at_back(before, ctx);
    provenance.replace(call, branch);
}
