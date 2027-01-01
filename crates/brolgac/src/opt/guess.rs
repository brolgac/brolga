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
//! When several calls in a small innermost loop test the same invariant receiver for the same
//! classes, test it on entry instead. Each match runs a copy with those calls made direct.
//! Only the class is invariant. The calls and their checks stay where they were in the loop.
//!
//! Bounds: at most [`MAX_TESTS`] guesses for the deepest calls. Only original loops are visited,
//! at most [`MAX_TESTS`] bodies are scanned for copying, and [`MAX_COPIED_OPS`] bounds the copies.
//! After loop discovery the work is linear in the caller's size.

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
    decisions::DecisionLog,
    domtree::{DomTree, NaturalLoop},
    inline,
    often::Often,
    peel,
};

/// The most tests in one caller. A copied lookup takes up to six of the
/// [`inline::MAX_REQUESTED_INLINES_PER_CALLER`] copies a caller may get, and a test without a copy
/// behind it gains nothing.
const MAX_TESTS: usize = 16;

/// The most classes to test for in front of one call. `opt::class_switch` makes the tests load the
/// object's class once, so the second is one comparison.
const MAX_CLASSES: usize = 2;

/// As in peeling, count work without proof checks. Large loops spend less on the tests.
const MAX_LOOP_OPS: usize = 40;
const MAX_COPIED_OPS: usize = 160;

struct Guess<'a> {
    block: Ptr<BasicBlock>,
    call: Ptr<Operation>,
    classes: Vec<&'a String>,
}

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
    log: &mut DecisionLog,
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
        // In a cold library method even the sites inside loops get no guesses.
        if !sites.can_run_often() {
            continue;
        }
        let mut found = guesses(ctx, func, metadata, &asking, &defined);
        // The inliner copies nothing into a caller this large.
        let too_large =
            || inline::count_func_ops(ctx, func, true) >= inline::MAX_REQUESTED_CALLER_OPS;
        if found.is_empty() || too_large() {
            continue;
        }
        let dom = DomTree::build(ctx, func);
        let loops = dom.loops_by_header();
        let depths = dom.depths_for(&loops);
        let depth = |g: &Guess| depths.get(&g.block).copied().unwrap_or(0);
        found.retain(|g| sites.runs_often(depth(g)));
        found.sort_by_key(|g| Reverse(depth(g)));
        let mut remaining = MAX_TESTS;
        found.retain_mut(|guess| {
            guess.classes.truncate(remaining);
            remaining -= guess.classes.len();
            !guess.classes.is_empty()
        });
        if found.len() > 1 && !loops.is_empty() {
            let caller = CallerLoops {
                func,
                dom: &dom,
                loops,
            };
            guessed += unswitch(ctx, caller, &mut found, metadata, &defined, provenance, log);
        }
        for Guess { call, classes, .. } in found {
            for class in classes {
                test_receiver(ctx, call, class, metadata, &defined, provenance);
                guessed += 1;
            }
        }
    }
    guessed
}

/// The calls of `func` to put tests in front of, each with the classes to test for.
fn guesses<'a>(
    ctx: &Context,
    func: FuncOp,
    metadata: &ProgramMetadata,
    asking: &'a Asking,
    defined: &FxHashSet<String>,
) -> Vec<Guess<'a>> {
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
            found.push(Guess {
                block: bb,
                call: op,
                classes: fitting,
            });
        }
    }
    found
}

struct CallerLoops<'a> {
    func: FuncOp,
    dom: &'a DomTree,
    loops: Vec<NaturalLoop>,
}

/// Takes the guesses shared at loop entry out of `found`. Returns the number of tests made.
fn unswitch(
    ctx: &mut Context,
    caller: CallerLoops<'_>,
    found: &mut Vec<Guess<'_>>,
    metadata: &ProgramMetadata,
    defined: &FxHashSet<String>,
    provenance: &mut OpProvenance<'_>,
    log: &mut DecisionLog,
) -> usize {
    let CallerLoops { func, dom, loops } = caller;
    let headers: FxHashSet<_> = loops.iter().map(|(header, _)| *header).collect();
    let mut room = MAX_COPIED_OPS;
    let mut tests = 0;
    for (header, body) in loops {
        if header == dom.entry
            || body.len() > MAX_LOOP_OPS
            || body.iter().any(|&bb| bb != header && headers.contains(&bb))
        {
            continue;
        }
        let calls: Vec<_> = found.iter().filter(|g| body.contains(&g.block)).collect();
        let [first, _, ..] = calls.as_slice() else {
            continue;
        };
        let receiver = first.call.deref(ctx).get_operand(0);
        let definition = receiver
            .get_parent_block(ctx)
            .expect("a receiver has a defining block");
        if body.contains(&definition)
            || calls
                .iter()
                .any(|g| g.classes != first.classes || g.call.deref(ctx).get_operand(0) != receiver)
            || header.deref(ctx).arguments().next().is_some()
            || peel::is_handler(ctx, header)
        {
            continue;
        }
        // Copy in reverse postorder so that block placement never depends on hashing.
        let blocks: Vec<_> = dom
            .rpo
            .iter()
            .copied()
            .filter(|b| body.contains(b))
            .collect();
        let size: usize = blocks.iter().map(|&b| peel::work(ctx, b)).sum();
        if size > MAX_LOOP_OPS
            || size * first.classes.len() > room
            || peel::values_escape(ctx, &blocks, &body)
        {
            continue;
        }
        room -= size * first.classes.len();

        // Build the chain from its last miss. Even a null receiver takes the original loop.
        let entering = header.preds(ctx);
        let mut miss = header;
        for class in first.classes.iter().rev() {
            let mapping = peel::copy_blocks(ctx, func, &blocks, provenance, log);
            for guess in &calls {
                let copy = mapping
                    .lookup_op(guess.call)
                    .expect("the loop contains the call");
                cha::devirtualize_for_class(ctx, copy, class, true, metadata, defined, provenance)
                    .expect("the class says which method runs");
            }
            let copy_header = mapping
                .lookup_block(header)
                .expect("a loop copy has a header");
            // The successful edge alone enters this block, so its type fact dominates the loop.
            let matched = BasicBlock::new(ctx, None, vec![]);
            matched.insert_before(ctx, copy_header);
            JavaBrOp::new(ctx, copy_header, vec![])
                .get_operation()
                .insert_at_back(matched, ctx);
            let test = BasicBlock::new(ctx, None, vec![]);
            test.insert_before(ctx, miss);
            branch_on_class(ctx, first.call, class, test, matched, miss, provenance);
            miss = test;
            tests += 1;
        }
        let mut seen = FxHashSet::default();
        for pred in entering {
            if !body.contains(&pred) && seen.insert(pred) {
                peel::retarget(ctx, pred, header, miss);
            }
        }
        found.retain(|g| !body.contains(&g.block));
    }
    tests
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

    branch_on_class(ctx, call, class, before, matched, other, provenance);
}

fn branch_on_class(
    ctx: &mut Context,
    call: Ptr<Operation>,
    class: &str,
    before: Ptr<BasicBlock>,
    matched: Ptr<BasicBlock>,
    other: Ptr<BasicBlock>,
    provenance: &mut OpProvenance<'_>,
) {
    let receiver = call.deref(ctx).get_operand(0);
    let test = JavaHasClassOp::new(ctx, receiver, class);
    test.get_operation().insert_at_back(before, ctx);
    provenance.replace(call, test.get_operation());
    let condition = test.get_result(ctx);
    let branch = JavaCondBrOp::new(ctx, condition, matched, vec![], other, vec![]).get_operation();
    branch.insert_at_back(before, ctx);
    provenance.replace(call, branch);
}
