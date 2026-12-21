//! `synchronized` methods in a program that runs tasks. Each reachable synchronized method's
//! body is wrapped in the monitor of `this`, or of its class's `Class` object for a static
//! method, in the shape `javac` gives a `synchronized` block:
//!
//! - the entry block enters the monitor after it stores the parameters, outside every handler,
//!   so a failed entry holds nothing;
//! - each return exits it first;
//! - every exception that would leave the method reaches one handler, which exits once and
//!   rethrows the same exception. The method's own handlers keep priority: only an exception
//!   none of them catches reaches it. A body where nothing can throw gets no handler, because
//!   every block must be reachable from the entry.
//!
//! The pass runs before the optimizer, so an inlined body carries its monitor ops, and the
//! functions it changes are verified right after it in every build. The lock is the entry
//! block's `this` argument or a class constant made there, so it dominates every exit and stays
//! live until the last one.

use brolga_frontend::{
    BytecodeSite,
    hierarchy::ProgramMetadata,
    java_dialect::{
        JavaBrOp, JavaCatchExceptionOp, JavaCheckExceptionOp, JavaClearExceptionOp,
        JavaConstClassOp, JavaMonitorEnterOp, JavaMonitorExitOp, JavaReturnOp, JavaThrowOp,
        JavaUnwindReturnOp, may_throw,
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
    value::Value,
};
use rustc_hash::FxHashMap;

use crate::{execution::JavaThreads, reach::Reachability};

/// Wraps every reachable synchronized method of a cooperative program, and returns the
/// functions it wrapped. `keep_unreached_handlers`, for tests, keeps each exit handler even when
/// nothing reaches it, which breaks the IR.
pub(crate) fn wrap(
    ctx: &mut Context,
    module: ModuleOp,
    metadata: &ProgramMetadata,
    reach: &Reachability,
    sites: &mut Sites,
    keep_unreached_handlers: bool,
) -> Vec<FuncOp> {
    match reach.java_threads {
        // No monitor can be contended, and monitors reduce to null checks.
        JavaThreads::One => return Vec::new(),
        JavaThreads::Cooperative => {}
    }
    let funcs: FxHashMap<String, FuncOp> = module
        .get_body(ctx, 0)
        .deref(ctx)
        .iter(ctx)
        .filter_map(|op| Operation::get_op::<FuncOp>(op, ctx))
        .map(|f| (f.get_symbol_name(ctx).to_string(), f))
        .collect();
    let mut targets: Vec<(&str, Option<&str>)> = metadata
        .classes
        .iter()
        .flat_map(|class| class.methods.iter().map(move |m| (class, m)))
        .filter(|(_, m)| m.is_synchronized && reach.methods.contains(&m.symbol))
        .map(|(class, m)| {
            (
                m.symbol.as_str(),
                m.is_static.then_some(class.name.as_str()),
            )
        })
        .collect();
    targets.sort_unstable();
    targets
        .into_iter()
        .map(|(symbol, static_class)| {
            let func = *funcs
                .get(symbol)
                .unwrap_or_else(|| panic!("the reachable method `{symbol}` has a body"));
            wrap_func(ctx, func, static_class, sites, keep_unreached_handlers);
            func
        })
        .collect()
}

/// Wraps `func`'s body in the monitor of `this`, or of `static_class`'s `Class` object.
fn wrap_func(
    ctx: &mut Context,
    func: FuncOp,
    static_class: Option<&str>,
    sites: &mut Sites,
    keep_unreached_handler: bool,
) {
    let region = func.get_region(ctx);
    let entry = func.get_entry_block(ctx);
    let body: Vec<Ptr<BasicBlock>> = region
        .deref(ctx)
        .iter(ctx)
        .filter(|&bb| bb != entry)
        .collect();

    let into_body = entry
        .deref(ctx)
        .get_terminator(ctx)
        .expect("a lifted function's entry block branches to its body");
    assert!(
        Operation::is_op::<JavaBrOp>(into_body, ctx),
        "a lifted function's entry block ends in a branch"
    );
    // The entry and the handler take the site of the body's first op, so the calls they make
    // have a frame chain.
    let site = body
        .iter()
        .flat_map(|bb| bb.deref(ctx).iter(ctx).collect::<Vec<_>>())
        .find_map(|op| sites.get(&op).copied())
        .expect("a lifted method's body has an op with a bytecode site");
    let lock = match static_class {
        Some(class) => {
            let class = JavaConstClassOp::new(ctx, class);
            sites.insert(class.get_operation(), site);
            class.get_operation().insert_before(ctx, into_body);
            class.get_result(ctx)
        }
        None => entry.deref(ctx).get_argument(0),
    };
    let enter = JavaMonitorEnterOp::new(ctx, lock).get_operation();
    sites.insert(enter, site);
    enter.insert_before(ctx, into_body);

    let handler = exit_and_rethrow(ctx, lock, site, sites);
    handler.insert_at_back(region, ctx);
    for bb in body {
        cover_throwing_ops(ctx, bb, handler, sites);
    }
    if !handler.has_pred(ctx) && !keep_unreached_handler {
        for op in handler.deref(ctx).iter(ctx).collect::<Vec<_>>() {
            sites.remove(&op);
        }
        BasicBlock::drop_all_uses(handler, ctx);
        BasicBlock::erase(handler, ctx);
    }
}

/// The bytecode site of each lifted op.
type Sites = FxHashMap<Ptr<Operation>, BytecodeSite>;

/// The block every uncaught exception reaches: it exits the monitor and rethrows.
fn exit_and_rethrow(
    ctx: &mut Context,
    lock: Value,
    site: BytecodeSite,
    sites: &mut Sites,
) -> Ptr<BasicBlock> {
    let bb = BasicBlock::new(ctx, None, vec![]);
    let catch = JavaCatchExceptionOp::new(ctx);
    let exception = catch.get_result(ctx);
    let ops = [
        catch.get_operation(),
        JavaClearExceptionOp::new(ctx).get_operation(),
        JavaMonitorExitOp::new(ctx, lock).get_operation(),
        JavaThrowOp::new(ctx, exception).get_operation(),
        JavaUnwindReturnOp::new(ctx).get_operation(),
    ];
    for op in ops {
        sites.insert(op, site);
        op.insert_at_back(bb, ctx);
    }
    bb
}

/// Sends every way out of `bb` through the monitor exit: a return exits first, an unwind goes
/// to `handler`, and each op that may throw with no check after it gets one to `handler`.
fn cover_throwing_ops(
    ctx: &mut Context,
    bb: Ptr<BasicBlock>,
    handler: Ptr<BasicBlock>,
    sites: &mut Sites,
) {
    let lock = handler
        .deref(ctx)
        .iter(ctx)
        .find_map(|op| Operation::get_op::<JavaMonitorExitOp>(op, ctx))
        .expect("the handler exits the monitor")
        .get_operation()
        .deref(ctx)
        .get_operand(0);
    let mut current = bb;
    loop {
        let ops: Vec<Ptr<Operation>> = current.deref(ctx).iter(ctx).collect();
        let (&last, rest) = ops.split_last().expect("a block ends in a terminator");
        let uncovered = rest.iter().enumerate().find(|&(i, &op)| {
            may_throw(ctx, op)
                && !Operation::is_op::<JavaThrowOp>(op, ctx)
                && !(i + 1 == rest.len() && Operation::is_op::<JavaCheckExceptionOp>(last, ctx))
        });
        let Some((i, _)) = uncovered else {
            let site = sites.get(&last).copied();
            let new = if Operation::is_op::<JavaReturnOp>(last, ctx) {
                let exit = JavaMonitorExitOp::new(ctx, lock).get_operation();
                exit.insert_before(ctx, last);
                Some(exit)
            } else if Operation::is_op::<JavaUnwindReturnOp>(last, ctx) {
                let branch = JavaBrOp::new(ctx, handler, vec![]).get_operation();
                branch.insert_before(ctx, last);
                sites.remove(&last);
                Operation::erase(last, ctx);
                Some(branch)
            } else {
                None
            };
            if let (Some(op), Some(site)) = (new, site) {
                sites.insert(op, site);
            }
            return;
        };
        let tail = BasicBlock::new(ctx, None, vec![]);
        tail.insert_after(ctx, current);
        for &op in &ops[i + 1..] {
            op.unlink(ctx);
            op.insert_at_back(tail, ctx);
        }
        let check = JavaCheckExceptionOp::new(ctx, tail, handler).get_operation();
        if let Some(&site) = sites.get(&ops[i]) {
            sites.insert(check, site);
        }
        check.insert_at_back(current, ctx);
        current = tail;
    }
}
