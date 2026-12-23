//! Which `getClass()` results and class literals only a comparison reads. Each of those yields a
//! class word, the address of a class's metadata as an object's header holds it, in place of a
//! `Class` object. The runtime keeps one `Class` object for each metadata record, so two words are
//! equal exactly when the two objects are one. No `getClass()` answers a primitive type, so a
//! primitive type's literal is a word that no header holds.
//!
//! The optimizer leaves checks that a value is not null where it relied on that. A `getClass()`
//! result and a class literal are never null, so such a check of a class word is dropped.

use brolga_frontend::java_dialect::{
    JavaCmpPred, JavaConstClassOp, JavaConstPrimitiveClassOp, JavaFieldValueFactCheckOp,
    JavaInvokeInterfaceOp, JavaInvokeVirtualOp, JavaNonnullFoldCheckOp, JavaNonnullReturnCheckOp,
    JavaParamFactCheckOp, JavaRefCmpOp,
};
use pliron::{
    builtin::op_interfaces::BranchOpInterface,
    context::{Context, Ptr},
    linked_list::ContainsLinkedList,
    op::op_cast,
    operation::Operation,
    value::{DefiningEntity, Value},
};
use rustc_hash::{FxHashMap, FxHashSet};

use crate::opt::domtree::DomTree;

/// The values of a function that hold a class word.
#[derive(Default)]
pub(super) struct ClassWords {
    /// The `getClass()` calls and class literals that yield one.
    pub ops: FxHashSet<Ptr<Operation>>,
    /// The block arguments that hand one on, as the return of an inlined method does.
    pub args: FxHashSet<Value>,
}

impl ClassWords {
    pub fn holds(&self, value: Value) -> bool {
        value
            .defining_op()
            .map_or_else(|| self.args.contains(&value), |op| self.ops.contains(&op))
    }
}

/// What one side of a comparison reads.
struct Side {
    op: Ptr<Operation>,
    kind: SideKind,
    /// The block arguments between `op`'s result and the comparison.
    passed: Vec<Value>,
    /// Whether a check that the value is not null reads it on the way.
    checked: bool,
}

/// How many ops read a value.
#[derive(Default)]
struct Uses {
    /// Every op that reads it, but for the checks that it is not null.
    reads: usize,
    checks: usize,
}

enum SideKind {
    /// `getClass()`, by `invokevirtual`.
    VirtualCall,
    /// `getClass()`, by `invokeinterface`, as `javac` calls it on a receiver of interface type.
    InterfaceCall,
    Literal,
}

/// The class words of the function `dom` describes: the two sides of each `==` or `!=` between
/// two `getClass()` results, or between one and a class literal, where nothing else reads either
/// side. Keeping each op's position preserves evaluation and exception order across blocks.
pub(super) fn class_words(ctx: &Context, dom: &DomTree) -> ClassWords {
    let mut uses: FxHashMap<Value, Uses> = FxHashMap::default();
    let mut comparisons = Vec::new();
    for &bb in &dom.rpo {
        for op in bb.deref(ctx).iter(ctx) {
            let check = is_nonnull_check(ctx, op);
            for value in op.deref(ctx).operands() {
                let uses = uses.entry(value).or_default();
                if check {
                    uses.checks += 1;
                } else {
                    uses.reads += 1;
                }
            }
            if let Some(cmp) = Operation::get_op::<JavaRefCmpOp>(op, ctx)
                && matches!(cmp.pred(ctx), JavaCmpPred::Eq | JavaCmpPred::Ne)
            {
                comparisons.push(op);
            }
        }
    }
    let mut words = ClassWords::default();
    for cmp in comparisons {
        let lhs = cmp.deref(ctx).get_operand(0);
        let rhs = cmp.deref(ctx).get_operand(1);
        if lhs == rhs {
            continue;
        }
        let [Some(a), Some(b)] = [lhs, rhs].map(|value| side(ctx, dom, &uses, value)) else {
            continue;
        };
        let pair = match (&a.kind, &b.kind) {
            (SideKind::Literal, SideKind::Literal) => false,
            (SideKind::Literal, _) | (_, SideKind::Literal) => true,
            // Two calls are taken only when both are `invokevirtual` in the function's own code,
            // with no check of either result.
            (SideKind::VirtualCall, SideKind::VirtualCall) => [&a, &b]
                .iter()
                .all(|side| side.passed.is_empty() && !side.checked),
            _ => false,
        };
        if pair {
            for side in [a, b] {
                words.ops.insert(side.op);
                words.args.extend(side.passed);
            }
        }
    }
    words
}

/// Whether `op` does nothing but check that its operand is not null.
fn is_nonnull_check(ctx: &Context, op: Ptr<Operation>) -> bool {
    Operation::is_op::<JavaParamFactCheckOp>(op, ctx)
        || Operation::is_op::<JavaNonnullReturnCheckOp>(op, ctx)
        || Operation::is_op::<JavaNonnullFoldCheckOp>(op, ctx)
        || Operation::is_op::<JavaFieldValueFactCheckOp>(op, ctx)
}

/// The call or literal whose result `value` is, directly or through the arguments of blocks with
/// one incoming edge, when one op reads each value on the way. Each step goes to a predecessor of
/// a block with no other, so the walk takes at most one step a block.
fn side(
    ctx: &Context,
    dom: &DomTree,
    uses: &FxHashMap<Value, Uses>,
    mut value: Value,
) -> Option<Side> {
    let mut passed = Vec::new();
    let mut checked = false;
    loop {
        let uses = uses.get(&value).filter(|uses| uses.reads == 1)?;
        checked |= uses.checks > 0;
        if let Some(op) = value.defining_op() {
            let kind = side_kind(ctx, op)?;
            return Some(Side {
                op,
                kind,
                passed,
                checked,
            });
        }
        passed.push(value);
        value = incoming(ctx, dom, value)?;
    }
}

fn side_kind(ctx: &Context, op: Ptr<Operation>) -> Option<SideKind> {
    let is_get_class = |name: String, descriptor: String| {
        name == "getClass" && descriptor == "()Ljava/lang/Class;"
    };
    if let Some(call) = Operation::get_op::<JavaInvokeVirtualOp>(op, ctx) {
        is_get_class(call.name(ctx), call.descriptor(ctx)).then_some(SideKind::VirtualCall)
    } else if let Some(call) = Operation::get_op::<JavaInvokeInterfaceOp>(op, ctx) {
        is_get_class(call.name(ctx), call.descriptor(ctx)).then_some(SideKind::InterfaceCall)
    } else {
        (Operation::is_op::<JavaConstClassOp>(op, ctx)
            || Operation::is_op::<JavaConstPrimitiveClassOp>(op, ctx))
        .then_some(SideKind::Literal)
    }
}

/// What the only incoming edge of `value`'s block passes for the block argument `value`.
fn incoming(ctx: &Context, dom: &DomTree, value: Value) -> Option<Value> {
    let DefiningEntity::Block(block) = value.defining_entity() else {
        return None;
    };
    let &[pred] = dom.preds(block) else {
        return None;
    };
    let terminator = pred.deref(ctx).get_tail()?;
    let mut edges = (0..terminator.deref(ctx).get_num_successors())
        .filter(|&i| terminator.deref(ctx).get_successor(i) == block);
    let (Some(edge), None) = (edges.next(), edges.next()) else {
        return None;
    };
    let index = block.deref(ctx).arguments().position(|arg| arg == value)?;
    let op = Operation::get_op_dyn(terminator, ctx);
    let branch = op_cast::<dyn BranchOpInterface>(&*op)?;
    branch.successor_operands(ctx, edge).get(index).copied()
}
