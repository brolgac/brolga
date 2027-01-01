//! Exact-type and subtype-check elimination (`java.checkcast`, `java.instanceof` and
//! `java.check_receiver`), and proof that a reference `java.array_set` cannot throw
//! `ArrayStoreException`.

use brolga_frontend::{
    ProgramMetadata,
    descriptor::{ArrayComponent, array_component},
    java_dialect::{
        ElemKind, JavaArrayGetOp, JavaArraySetOp, JavaBrOp, JavaCastProofCheckOp, JavaCheckCastOp,
        JavaCheckExceptionOp, JavaCheckReceiverOp, JavaCmpPred, JavaCondBrOp, JavaConstClassOp,
        JavaConstIntOp, JavaConstNullOp, JavaConstPrimitiveClassOp, JavaConstStringOp,
        JavaGetFieldOp, JavaGetStaticOp, JavaHasClassOp, JavaICmpOp, JavaInstanceOfFoldCheckOp,
        JavaInstanceOfOp, JavaInvokeInterfaceOp, JavaInvokeSpecialOp, JavaInvokeStaticOp,
        JavaInvokeVirtualOp, JavaLocalLoadOp, JavaLocalStoreOp, JavaNewArrayOp, JavaNewOp,
        JavaRefCmpOp, JavaRefType, JavaSwitchOp, JavaUpcastOp,
    },
};
use pliron::{
    basic_block::BasicBlock,
    builtin::{
        op_interfaces::{
            BranchOpInterface, OneRegionInterface, OneResultInterface, SingleBlockRegionInterface,
            SymbolOpInterface,
        },
        ops::{FuncOp, ModuleOp},
        types::{FP64Type, IntegerType},
    },
    context::{Context, Ptr},
    linked_list::{ContainsLinkedList, LinkedList},
    op::Op,
    operation::Operation,
    r#type::Typed,
    value::Value,
};
use rustc_hash::FxHashMap;

use crate::opt::{
    OpProvenance,
    check_exception::{drop_covering_check, erase_unreachable_blocks},
    decisions::{CastBlocker, DecisionLog, StoreBlocker},
    domtree::DomTree,
    exact_fields::ExactFields,
    unwrap_upcast,
};

#[derive(Debug, Clone, PartialEq, Eq)]
enum TypeFact {
    /// Exact dynamic concrete runtime class (always non-null).
    Exact(String),
    /// Static upper-bound type (may be null unless `nonnull` is true). `checked` is true when a
    /// runtime check, an allocation or `exact_fields` made the bound hold, and false when only a
    /// declared type gave it, which the verifier guarantees only for a type that is not an
    /// interface.
    Subtype {
        class: String,
        nonnull: bool,
        checked: bool,
    },
}

impl TypeFact {
    /// Whether the fact bounds the runtime type of its value. An exact class always does, and so
    /// does a bound a runtime check or an allocation made hold. A bound only a declared type
    /// gave does when the verifier enforces it, which it does not for an interface.
    fn bounds(&self, metadata: &ProgramMetadata) -> bool {
        match self {
            TypeFact::Exact(_) => true,
            TypeFact::Subtype { class, checked, .. } => {
                *checked || verifier_trusts(metadata, class)
            }
        }
    }
}

/// Branch-edge refinement for one value (an `instanceof` guard or a `!= null` test).
struct EdgeRefinement {
    obj: Value,
    unwrapped: Value,
    fact: TypeFact,
}

/// What a block knows about JVM local slots that `local_promote` left in place: the merged type
/// fact each slot holds on entry, and the last store to each slot in this block (`None` clears
/// a slot, as the upper half of a wide store does).
#[derive(Debug, Default)]
struct Slots {
    entry: FxHashMap<u16, TypeFact>,
    stores: FxHashMap<u16, Option<Value>>,
}

impl Slots {
    fn fact(
        &self,
        ctx: &Context,
        facts: &FxHashMap<Value, TypeFact>,
        edge_ref: Option<&EdgeRefinement>,
        slot: u16,
    ) -> Option<TypeFact> {
        match self.stores.get(&slot) {
            Some(Some(val)) => lookup_edge_fact(ctx, facts, edge_ref, *val).cloned(),
            Some(None) => None,
            None => self.entry.get(&slot).cloned(),
        }
    }
}

/// What `run_type_check_elim` removed.
#[derive(Debug, Default, Clone, Copy)]
pub struct TypeCheckElim {
    /// `java.checkcast` ops erased and `java.instanceof` ops folded.
    pub checks_eliminated: usize,
    /// `java.check_receiver` ops erased.
    pub receiver_checks_eliminated: usize,
    /// Reference `java.array_set` ops marked store-safe.
    pub store_checks_elided: usize,
    /// Erased casts whose `java.check_exception` became a branch to its normal successor.
    pub exception_checks_dropped: usize,
}

/// Eliminates provably redundant `java.checkcast`, folds statically decidable
/// `java.instanceof` checks, and marks reference array stores that cannot fail their element
/// type check, across `module`. Each cast and reference store left checked is recorded in `log`
/// with the reason.
pub fn run_type_check_elim(
    ctx: &mut Context,
    module: ModuleOp,
    metadata: &ProgramMetadata,
    exact_fields: &ExactFields<'_>,
    provenance: &mut OpProvenance<'_>,
    log: &mut DecisionLog,
) -> TypeCheckElim {
    let top_ops: Vec<Ptr<Operation>> = module.get_body(ctx, 0).deref(ctx).iter(ctx).collect();
    let mut stats = TypeCheckElim::default();

    for op_ptr in top_ops {
        let Some(func) = Operation::get_op::<FuncOp>(op_ptr, ctx) else {
            continue;
        };
        if !func_has_type_check(ctx, func) {
            continue;
        }
        run_in_func(
            ctx,
            func,
            metadata,
            exact_fields,
            provenance,
            &mut stats,
            log,
        );
    }

    stats
}

/// Whether `func` contains any op `run_in_func` can rewrite or log (`java.checkcast`,
/// `java.instanceof`, or an unchecked reference `java.array_set`). `run_in_func` is purely
/// intraprocedural, so skipping functions without any of these ops skips `DomTree::build` and
/// fact propagation with no change to output IR, findings, or stats.
fn func_has_type_check(ctx: &Context, func: FuncOp) -> bool {
    for bb in func.get_region(ctx).deref(ctx).iter(ctx) {
        for op in bb.deref(ctx).iter(ctx) {
            if Operation::is_op::<JavaCheckCastOp>(op, ctx)
                || Operation::is_op::<JavaInstanceOfOp>(op, ctx)
                || Operation::is_op::<JavaCheckReceiverOp>(op, ctx)
            {
                return true;
            }
            if let Some(set) = Operation::get_op::<JavaArraySetOp>(op, ctx)
                && set.elem_kind(ctx) == ElemKind::Ref
                && !set.is_store_safe(ctx)
            {
                return true;
            }
        }
    }
    false
}

/// Visits every reachable block once in reverse postorder (bound: 1 pass over `dom.rpo`).
///
/// Block arguments and local-slot entry facts are merged only when every predecessor of a block
/// has already been analyzed. Because facts flow strictly forward in RPO, the dependency graph
/// is a DAG: any cycle has a back-edge whose source is not yet in `out_facts`, so a loop-carried
/// block argument or local slot receives no fact from itself.
fn run_in_func(
    ctx: &mut Context,
    func: FuncOp,
    metadata: &ProgramMetadata,
    exact_fields: &ExactFields<'_>,
    provenance: &mut OpProvenance<'_>,
    stats: &mut TypeCheckElim,
    log: &mut DecisionLog,
) {
    let dom = DomTree::build(ctx, func);
    let func_sym = func.get_symbol_name(ctx).to_string();
    let is_instance = metadata.nullness.instance_methods.contains(&func_sym);

    let mut initial_facts: FxHashMap<Value, TypeFact> = FxHashMap::default();
    let entry_args: Vec<Value> = dom.entry.deref(ctx).arguments().collect();
    for (idx, &arg) in entry_args.iter().enumerate() {
        if let Some(ref_ty) = arg.get_type(ctx).deref(ctx).downcast_ref::<JavaRefType>() {
            let nonnull = is_instance && idx == 0;
            let class = ref_ty.descriptor();
            if class != "java/lang/Object" || nonnull {
                initial_facts.insert(
                    arg,
                    TypeFact::Subtype {
                        class: class.to_owned(),
                        nonnull,
                        checked: false,
                    },
                );
            }
        }
    }

    let dropped_before = stats.exception_checks_dropped;
    let mut out_facts: FxHashMap<Ptr<BasicBlock>, FxHashMap<Value, TypeFact>> =
        FxHashMap::default();
    let mut slots_by_bb: FxHashMap<Ptr<BasicBlock>, Slots> = FxHashMap::default();

    for &bb in &dom.rpo {
        let mut facts = if bb == dom.entry {
            initial_facts.clone()
        } else {
            let idom = dom
                .idom(bb)
                .expect("reachable non-entry block must have idom");
            let mut facts = out_facts
                .get(&idom)
                .expect("idom precedes bb in RPO")
                .clone();
            if dom.preds(bb).len() == 1 {
                let pred = dom.preds(bb)[0];
                if let Some(refinement) = edge_refinement(ctx, pred, bb, &facts, metadata) {
                    facts.insert(refinement.obj, refinement.fact.clone());
                    facts.insert(refinement.unwrapped, refinement.fact);
                }
            }
            propagate_block_arg_facts(ctx, &dom, bb, metadata, &out_facts, &mut facts);
            facts
        };

        let mut slots = Slots {
            entry: entry_slots(ctx, &dom, bb, metadata, &out_facts, &slots_by_bb),
            stores: FxHashMap::default(),
        };

        process_block(
            ctx,
            bb,
            metadata,
            exact_fields,
            &mut facts,
            &mut slots,
            provenance,
            stats,
            log,
        );

        out_facts.insert(bb, facts);
        slots_by_bb.insert(bb, slots);
    }

    if stats.exception_checks_dropped > dropped_before {
        erase_unreachable_blocks(ctx, func);
    }
}

/// Whether the static type `ty` bounds the runtime type of a value the verifier accepted as
/// `ty`. The verifier treats an interface as `Object`, so a type built from an interface
/// bounds nothing.
pub(crate) fn verifier_trusts(metadata: &ProgramMetadata, ty: &str) -> bool {
    match array_component(ty) {
        Some(ArrayComponent::Primitive(_)) => true,
        Some(ArrayComponent::Ref(component)) => verifier_trusts(metadata, component),
        None => !metadata.is_interface(ty),
    }
}

/// Lattice meet of two type facts. Produces `Exact(C)` only when both facts are `Exact(C)`;
/// otherwise yields the weakest common `Subtype` bound below `java/lang/Object` whose `nonnull`
/// holds on both paths, or `None` when the common supertype is `java/lang/Object`.
fn merge_facts(metadata: &ProgramMetadata, a: &TypeFact, b: &TypeFact) -> Option<TypeFact> {
    let (class, nonnull, checked) = match (a, b) {
        (TypeFact::Exact(ca), TypeFact::Exact(cb)) if ca == cb => {
            return Some(TypeFact::Exact(ca.clone()));
        }
        (TypeFact::Exact(ca), TypeFact::Exact(cb)) => {
            (common_supertype(metadata, ca, cb)?, true, true)
        }
        (
            TypeFact::Exact(ca),
            TypeFact::Subtype {
                class: cb,
                nonnull,
                checked,
            },
        )
        | (
            TypeFact::Subtype {
                class: cb,
                nonnull,
                checked,
            },
            TypeFact::Exact(ca),
        ) => (common_supertype(metadata, ca, cb)?, *nonnull, *checked),
        (
            TypeFact::Subtype {
                class: ca,
                nonnull: na,
                checked: ka,
            },
            TypeFact::Subtype {
                class: cb,
                nonnull: nb,
                checked: kb,
            },
        ) => (common_supertype(metadata, ca, cb)?, *na && *nb, *ka && *kb),
    };
    (class != "java/lang/Object").then_some(TypeFact::Subtype {
        class,
        nonnull,
        checked,
    })
}

/// Nearest common supertype of `a` and `b` in `metadata`. Always returns a type assignable from
/// both `a` and `b`.
fn common_supertype(metadata: &ProgramMetadata, a: &str, b: &str) -> Option<String> {
    if a == b {
        return Some(a.to_owned());
    }
    if metadata.is_subtype(a, b) {
        return Some(b.to_owned());
    }
    if metadata.is_subtype(b, a) {
        return Some(a.to_owned());
    }
    if a.starts_with('[') && b.starts_with('[') {
        if let (Some(ArrayComponent::Ref(ca)), Some(ArrayComponent::Ref(cb))) =
            (array_component(a), array_component(b))
            && let Some(common) = common_supertype(metadata, ca, cb)
        {
            return Some(if common.starts_with('[') {
                format!("[{common}")
            } else {
                format!("[L{common};")
            });
        }
        return Some("java/lang/Object".to_owned());
    }
    if a.starts_with('[') || b.starts_with('[') {
        return Some("java/lang/Object".to_owned());
    }
    if metadata.is_interface(a) || metadata.is_interface(b) {
        return Some("java/lang/Object".to_owned());
    }
    let mut ancestors_a: Vec<&str> = Vec::new();
    let mut cur = Some(a);
    while let Some(name) = cur {
        if ancestors_a.contains(&name) {
            break;
        }
        ancestors_a.push(name);
        cur = metadata.get(name).and_then(|c| c.super_name.as_deref());
    }
    let mut visited_b: Vec<&str> = Vec::new();
    let mut cur = Some(b);
    while let Some(name) = cur {
        if ancestors_a.contains(&name) {
            return Some(name.to_owned());
        }
        if visited_b.contains(&name) {
            break;
        }
        visited_b.push(name);
        cur = metadata.get(name).and_then(|c| c.super_name.as_deref());
    }
    Some("java/lang/Object".to_owned())
}

/// Whether storing `val` into `arr` cannot throw `ArrayStoreException`, or which type is not
/// known well enough. A null value always fits. Otherwise the array's runtime component type
/// must be known, either from its allocation or because its static component type has no
/// proper subtype, and the value's type must be assignable to it.
fn store_is_safe(
    ctx: &Context,
    facts: &FxHashMap<Value, TypeFact>,
    metadata: &ProgramMetadata,
    arr: Value,
    val: Value,
) -> Result<(), StoreBlocker> {
    let val = unwrap_upcast(ctx, val);
    if val
        .defining_op()
        .is_some_and(|d| Operation::is_op::<JavaConstNullOp>(d, ctx))
    {
        return Ok(());
    }
    let component = match lookup_fact(ctx, facts, arr) {
        Some(TypeFact::Exact(desc)) => match array_component(desc) {
            Some(ArrayComponent::Ref(component)) => component,
            _ => return Err(StoreBlocker::ElementTypeUnknown),
        },
        Some(TypeFact::Subtype { class, .. }) => match array_component(class) {
            Some(ArrayComponent::Ref(component))
                if verifier_trusts(metadata, class) && metadata.is_leaf_type(component) =>
            {
                component
            }
            _ => return Err(StoreBlocker::ElementTypeUnknown),
        },
        None => return Err(StoreBlocker::ElementTypeUnknown),
    };
    if component == "java/lang/Object" {
        return Ok(());
    }
    let fits = match lookup_fact(ctx, facts, val) {
        Some(TypeFact::Exact(cls)) => metadata.is_subtype(cls, component),
        Some(TypeFact::Subtype { class, .. }) => {
            verifier_trusts(metadata, class) && metadata.is_subtype(class, component)
        }
        None => false,
    };
    if fits {
        Ok(())
    } else {
        Err(StoreBlocker::ValueTypeUnknown)
    }
}

fn lookup_fact<'a>(
    ctx: &Context,
    facts: &'a FxHashMap<Value, TypeFact>,
    val: Value,
) -> Option<&'a TypeFact> {
    facts
        .get(&val)
        .or_else(|| facts.get(&unwrap_upcast(ctx, val)))
}

fn lookup_edge_fact<'a>(
    ctx: &Context,
    facts: &'a FxHashMap<Value, TypeFact>,
    edge_ref: Option<&'a EdgeRefinement>,
    val: Value,
) -> Option<&'a TypeFact> {
    if let Some(refinement) = edge_ref
        && (val == refinement.obj
            || val == refinement.unwrapped
            || unwrap_upcast(ctx, val) == refinement.unwrapped)
    {
        return Some(&refinement.fact);
    }
    lookup_fact(ctx, facts, val)
}

fn edge_refinement(
    ctx: &Context,
    pred: Ptr<BasicBlock>,
    succ: Ptr<BasicBlock>,
    pred_facts: &FxHashMap<Value, TypeFact>,
    metadata: &ProgramMetadata,
) -> Option<EdgeRefinement> {
    let term_op = pred.deref(ctx).get_terminator(ctx)?;
    if Operation::is_op::<JavaCheckExceptionOp>(term_op, ctx) {
        if succ != term_op.deref(ctx).get_successor(0) {
            return None;
        }
        let covered = term_op.deref(ctx).get_prev()?;
        let check = Operation::get_op::<JavaCheckReceiverOp>(covered, ctx)?;
        let obj = covered.deref(ctx).get_operand(0);
        let fact = passed_receiver_check(
            lookup_fact(ctx, pred_facts, obj),
            &check.interface(ctx),
            metadata,
        )?;
        return Some(EdgeRefinement {
            obj,
            unwrapped: unwrap_upcast(ctx, obj),
            fact,
        });
    }
    if !Operation::is_op::<JavaCondBrOp>(term_op, ctx) {
        return None;
    }
    let true_bb = term_op.deref(ctx).get_successor(0);
    let false_bb = term_op.deref(ctx).get_successor(1);
    if true_bb == false_bb {
        return None;
    }
    let cond = term_op.deref(ctx).get_operand(0);
    let taken_true = succ == true_bb;
    if let Some((obj, target)) = extract_instanceof_branch_fact(ctx, cond, taken_true) {
        let (refined_class, checked) = match lookup_fact(ctx, pred_facts, obj) {
            Some(TypeFact::Exact(_)) => return None,
            Some(TypeFact::Subtype { class, checked, .. })
                if metadata.is_subtype(class, &target)
                    && (*checked || verifier_trusts(metadata, class)) =>
            {
                (class.clone(), *checked)
            }
            _ => (target, true),
        };
        return Some(EdgeRefinement {
            obj,
            unwrapped: unwrap_upcast(ctx, obj),
            fact: TypeFact::Subtype {
                class: refined_class,
                nonnull: true,
                checked,
            },
        });
    }
    if let Some(obj) = extract_nonnull_branch_fact(ctx, cond, taken_true)
        && let Some(TypeFact::Subtype {
            class,
            nonnull: false,
            checked,
        }) = lookup_fact(ctx, pred_facts, obj)
    {
        return Some(EdgeRefinement {
            obj,
            unwrapped: unwrap_upcast(ctx, obj),
            fact: TypeFact::Subtype {
                class: class.clone(),
                nonnull: true,
                checked: *checked,
            },
        });
    }
    None
}

/// Whether a `java.check_exception` covers `op`.
fn is_covered(ctx: &Context, op: Ptr<Operation>) -> bool {
    op.deref(ctx)
        .get_next()
        .is_some_and(|n| Operation::is_op::<JavaCheckExceptionOp>(n, ctx))
}

/// What a value is known to be after passing a `java.check_receiver` against `interface`, or
/// `None` when `prior` says more: an exact class, or a class bound that the interface does not
/// imply.
fn passed_receiver_check(
    prior: Option<&TypeFact>,
    interface: &str,
    metadata: &ProgramMetadata,
) -> Option<TypeFact> {
    match prior {
        Some(TypeFact::Exact(_)) => return None,
        Some(fact @ TypeFact::Subtype { class, .. })
            if fact.bounds(metadata) && !metadata.is_subtype(interface, class) =>
        {
            return None;
        }
        _ => {}
    }
    Some(TypeFact::Subtype {
        class: interface.to_owned(),
        nonnull: matches!(prior, Some(TypeFact::Subtype { nonnull: true, .. })),
        checked: true,
    })
}

/// Merges `TypeFact`s across incoming branch operands into `bb`'s block arguments when every
/// predecessor has already been analyzed in RPO. A block argument gets a fact only if every
/// incoming edge provides one.
fn propagate_block_arg_facts(
    ctx: &Context,
    dom: &DomTree,
    bb: Ptr<BasicBlock>,
    metadata: &ProgramMetadata,
    out_facts: &FxHashMap<Ptr<BasicBlock>, FxHashMap<Value, TypeFact>>,
    target_facts: &mut FxHashMap<Value, TypeFact>,
) {
    let bb_args: Vec<Value> = bb.deref(ctx).arguments().collect();
    if bb_args.is_empty() {
        return;
    }
    let preds = dom.preds(bb);
    if preds.is_empty() {
        return;
    }

    let mut merged: Vec<Option<TypeFact>> = vec![None; bb_args.len()];
    let mut saw_edge = false;

    for &pred in preds {
        let Some(pred_out) = out_facts.get(&pred) else {
            return;
        };
        let Some(term_op) = pred.deref(ctx).get_terminator(ctx) else {
            return;
        };
        let edge_ref = edge_refinement(ctx, pred, bb, pred_out, metadata);

        let succ_count = term_op.deref(ctx).get_num_successors();
        let mut matched_any = false;
        for succ_idx in 0..succ_count {
            if term_op.deref(ctx).get_successor(succ_idx) != bb {
                continue;
            }
            let forwarded = if let Some(br) = Operation::get_op::<JavaBrOp>(term_op, ctx) {
                br.successor_operands(ctx, succ_idx)
            } else if let Some(cbr) = Operation::get_op::<JavaCondBrOp>(term_op, ctx) {
                cbr.successor_operands(ctx, succ_idx)
            } else if let Some(sw) = Operation::get_op::<JavaSwitchOp>(term_op, ctx) {
                sw.successor_operands(ctx, succ_idx)
            } else {
                return;
            };
            if forwarded.len() != bb_args.len() {
                return;
            }
            for (arg_idx, &val) in forwarded.iter().enumerate() {
                let edge_fact = lookup_edge_fact(ctx, pred_out, edge_ref.as_ref(), val);
                if !saw_edge {
                    merged[arg_idx] = edge_fact.cloned();
                } else {
                    merged[arg_idx] = match (&merged[arg_idx], edge_fact) {
                        (Some(acc), Some(next)) => merge_facts(metadata, acc, next),
                        _ => None,
                    };
                }
            }
            saw_edge = true;
            matched_any = true;
        }
        if !matched_any {
            return;
        }
    }

    if !saw_edge {
        return;
    }
    for (arg, fact) in bb_args.into_iter().zip(merged) {
        if let Some(fact) = fact {
            target_facts.insert(arg, fact);
        }
    }
}

/// Merges local-slot type facts across every predecessor of `bb` when all predecessors have
/// already been analyzed in RPO. An unvisited predecessor (such as a loop back-edge) empties
/// the map so no slot fact crosses a loop header.
fn entry_slots(
    ctx: &Context,
    dom: &DomTree,
    bb: Ptr<BasicBlock>,
    metadata: &ProgramMetadata,
    out_facts: &FxHashMap<Ptr<BasicBlock>, FxHashMap<Value, TypeFact>>,
    slots_by_bb: &FxHashMap<Ptr<BasicBlock>, Slots>,
) -> FxHashMap<u16, TypeFact> {
    let mut entry: Option<FxHashMap<u16, TypeFact>> = None;
    for &pred in dom.preds(bb) {
        let (Some(pred_facts), Some(pred_slots)) = (out_facts.get(&pred), slots_by_bb.get(&pred))
        else {
            return FxHashMap::default();
        };
        let edge_ref = edge_refinement(ctx, pred, bb, pred_facts, metadata);
        let next = match entry {
            None => {
                let mut map = FxHashMap::default();
                for &slot in pred_slots.entry.keys().chain(pred_slots.stores.keys()) {
                    if let Some(fact) = pred_slots.fact(ctx, pred_facts, edge_ref.as_ref(), slot) {
                        map.insert(slot, fact);
                    }
                }
                map
            }
            Some(prev) => {
                let mut map = FxHashMap::default();
                for (slot, acc) in prev {
                    if let Some(next_fact) =
                        pred_slots.fact(ctx, pred_facts, edge_ref.as_ref(), slot)
                        && let Some(merged) = merge_facts(metadata, &acc, &next_fact)
                    {
                        map.insert(slot, merged);
                    }
                }
                map
            }
        };
        if next.is_empty() {
            return next;
        }
        entry = Some(next);
    }
    entry.unwrap_or_default()
}

fn is_wide_type(ctx: &Context, val: Value) -> bool {
    let ty = val.get_type(ctx);
    let ty = ty.deref(ctx);
    ty.is::<FP64Type>()
        || ty
            .downcast_ref::<IntegerType>()
            .is_some_and(|int| int.width() == 64)
}

/// Removes the checks `facts` prove in `bb` and updates `facts` and `slots` for the ops in `bb`.
#[allow(
    clippy::too_many_arguments,
    reason = "One block, and the state the walk carries from block to block."
)]
fn process_block(
    ctx: &mut Context,
    bb: Ptr<BasicBlock>,
    metadata: &ProgramMetadata,
    exact_fields: &ExactFields<'_>,
    facts: &mut FxHashMap<Value, TypeFact>,
    slots: &mut Slots,
    provenance: &mut OpProvenance<'_>,
    stats: &mut TypeCheckElim,
    log: &mut DecisionLog,
) {
    // Erasing a cast may erase the check after it, so the walk leaves checks out.
    let ops: Vec<Ptr<Operation>> = bb
        .deref(ctx)
        .iter(ctx)
        .filter(|&op| !Operation::is_op::<JavaCheckExceptionOp>(op, ctx))
        .collect();
    for op_ptr in ops {
        if let Some(op) = Operation::get_op::<JavaArraySetOp>(op_ptr, ctx) {
            let (arr, val) = {
                let op_ref = op_ptr.deref(ctx);
                (op_ref.get_operand(0), op_ref.get_operand(2))
            };
            if op.elem_kind(ctx) == ElemKind::Ref && !op.is_store_safe(ctx) {
                match store_is_safe(ctx, facts, metadata, arr, val) {
                    Ok(()) => {
                        op.set_store_safe(ctx, true);
                        stats.store_checks_elided += 1;
                    }
                    Err(blocker) => log.store(op_ptr, blocker),
                }
            }
        } else if let Some(op) = Operation::get_op::<JavaArrayGetOp>(op_ptr, ctx) {
            if op.elem_kind(ctx) == ElemKind::Ref {
                let arr = op_ptr.deref(ctx).get_operand(0);
                // An element of an array of known runtime type was checked against that type when
                // it was stored.
                let component = match lookup_fact(ctx, facts, arr) {
                    Some(TypeFact::Exact(desc)) => match array_component(desc) {
                        Some(ArrayComponent::Ref(c)) => Some((c.to_owned(), true)),
                        _ => None,
                    },
                    Some(TypeFact::Subtype { class, .. }) if verifier_trusts(metadata, class) => {
                        match array_component(class) {
                            Some(ArrayComponent::Ref(c)) => Some((c.to_owned(), false)),
                            _ => None,
                        }
                    }
                    _ => None,
                };
                if let Some((class, checked)) = component
                    && class != "java/lang/Object"
                {
                    facts.insert(
                        op.get_result(ctx),
                        TypeFact::Subtype {
                            class,
                            nonnull: false,
                            checked,
                        },
                    );
                }
            }
        } else if let Some(op) = Operation::get_op::<JavaLocalStoreOp>(op_ptr, ctx) {
            let slot = op.slot(ctx);
            let val = op_ptr.deref(ctx).get_operand(0);
            slots.stores.insert(slot, Some(val));
            if is_wide_type(ctx, val) {
                slots.stores.insert(slot + 1, None);
            }
        } else if let Some(op) = Operation::get_op::<JavaLocalLoadOp>(op_ptr, ctx) {
            let res = op.get_result(ctx);
            if res.get_type(ctx).deref(ctx).is::<JavaRefType>()
                && let Some(fact) = slots.fact(ctx, facts, None, op.slot(ctx))
            {
                facts.insert(res, fact);
            }
        } else if let Some(op) = Operation::get_op::<JavaNewOp>(op_ptr, ctx) {
            facts.insert(op.get_result(ctx), TypeFact::Exact(op.class_name(ctx)));
        } else if let Some(op) = Operation::get_op::<JavaConstStringOp>(op_ptr, ctx) {
            facts.insert(
                op.get_result(ctx),
                TypeFact::Exact("java/lang/String".to_owned()),
            );
        } else if let Some(op) = Operation::get_op::<JavaConstClassOp>(op_ptr, ctx) {
            facts.insert(
                op.get_result(ctx),
                TypeFact::Exact("java/lang/Class".to_owned()),
            );
        } else if let Some(op) = Operation::get_op::<JavaConstPrimitiveClassOp>(op_ptr, ctx) {
            facts.insert(
                op.get_result(ctx),
                TypeFact::Exact("java/lang/Class".to_owned()),
            );
        } else if let Some(op) = Operation::get_op::<JavaNewArrayOp>(op_ptr, ctx) {
            let res = op.get_result(ctx);
            if let Some(ref_ty) = res.get_type(ctx).deref(ctx).downcast_ref::<JavaRefType>() {
                facts.insert(res, TypeFact::Exact(ref_ty.descriptor().to_owned()));
            }
        } else if let Some(op) = Operation::get_op::<JavaUpcastOp>(op_ptr, ctx) {
            let src = op_ptr.deref(ctx).get_operand(0);
            if let Some(f) = lookup_fact(ctx, facts, src).cloned() {
                facts.insert(op.get_result(ctx), f);
            }
        } else if Operation::is_op::<JavaGetFieldOp>(op_ptr, ctx)
            || Operation::is_op::<JavaGetStaticOp>(op_ptr, ctx)
            || Operation::is_op::<JavaInvokeStaticOp>(op_ptr, ctx)
            || Operation::is_op::<JavaInvokeSpecialOp>(op_ptr, ctx)
            || Operation::is_op::<JavaInvokeVirtualOp>(op_ptr, ctx)
            || Operation::is_op::<JavaInvokeInterfaceOp>(op_ptr, ctx)
        {
            if op_ptr.deref(ctx).get_num_results() > 0 {
                let res = op_ptr.deref(ctx).get_result(0);
                if let Some(class) = exact_fields.class_of(ctx, res) {
                    facts.insert(
                        res,
                        TypeFact::Subtype {
                            class: class.to_owned(),
                            nonnull: false,
                            checked: true,
                        },
                    );
                } else if let Some(ref_ty) =
                    res.get_type(ctx).deref(ctx).downcast_ref::<JavaRefType>()
                {
                    let cls = ref_ty.descriptor();
                    if cls != "java/lang/Object" {
                        facts.insert(
                            res,
                            TypeFact::Subtype {
                                class: cls.to_owned(),
                                nonnull: false,
                                checked: false,
                            },
                        );
                    }
                }
            }
        } else if let Some(op) = Operation::get_op::<JavaCheckReceiverOp>(op_ptr, ctx) {
            let obj = op_ptr.deref(ctx).get_operand(0);
            let interface = op.interface(ctx);
            // An interface the program lacks has no layout, so a proof check could not test
            // for it. Every type is its own subtype, so the facts alone would prove it.
            let proven = metadata.absent_class(&interface).is_none()
                && match lookup_fact(ctx, facts, obj) {
                    Some(TypeFact::Exact(cls)) => metadata.is_subtype(cls, &interface),
                    Some(fact @ TypeFact::Subtype { class, .. }) => {
                        fact.bounds(metadata) && metadata.is_subtype(class, &interface)
                    }
                    None => false,
                };
            if proven {
                let check = JavaCastProofCheckOp::new(ctx, obj, interface);
                check.get_operation().insert_before(ctx, op_ptr);
                provenance.replace(op_ptr, check.get_operation());
                if drop_covering_check(ctx, op_ptr) {
                    stats.exception_checks_dropped += 1;
                }
                Operation::erase(op_ptr, ctx);
                stats.receiver_checks_eliminated += 1;
            } else if !is_covered(ctx, op_ptr) {
                // A covered check teaches only its normal successor (see `edge_refinement`).
                if let Some(fact) =
                    passed_receiver_check(lookup_fact(ctx, facts, obj), &interface, metadata)
                {
                    facts.insert(unwrap_upcast(ctx, obj), fact.clone());
                    facts.insert(obj, fact);
                }
            }
        } else if let Some(op) = Operation::get_op::<JavaCheckCastOp>(op_ptr, ctx) {
            let obj = op_ptr.deref(ctx).get_operand(0);
            let target = op.target(ctx);
            let res = op.get_result(ctx);
            let res_ty = res.get_type(ctx);

            // A fact from a declared interface type proves nothing (see `TypeFact::bounds`), so a
            // class file that skips a cast the verifier does not require keeps its runtime check.
            let fact_proves = match lookup_fact(ctx, facts, obj) {
                Some(TypeFact::Exact(cls)) => metadata.is_subtype(cls, &target),
                Some(fact @ TypeFact::Subtype { class, .. }) => {
                    fact.bounds(metadata) && metadata.is_subtype(class, &target)
                }
                None => false,
            };
            let proven_ok = target == "java/lang/Object" || fact_proves;

            if proven_ok {
                let check = JavaCastProofCheckOp::new(ctx, obj, target);
                check.get_operation().insert_before(ctx, op_ptr);
                provenance.replace(op_ptr, check.get_operation());
                let replacement = if obj.get_type(ctx) == res_ty {
                    obj
                } else {
                    let up = JavaUpcastOp::new(ctx, obj, res_ty);
                    up.get_operation().insert_before(ctx, op_ptr);
                    if let Some(f) = lookup_fact(ctx, facts, obj).cloned() {
                        facts.insert(up.get_result(ctx), f);
                    }
                    up.get_result(ctx)
                };
                res.replace_all_uses_with(ctx, &replacement);
                if drop_covering_check(ctx, op_ptr) {
                    stats.exception_checks_dropped += 1;
                }
                Operation::erase(op_ptr, ctx);
                stats.checks_eliminated += 1;
            } else {
                log.cast(op_ptr, || match lookup_fact(ctx, facts, obj) {
                    Some(TypeFact::Exact(cls)) => CastBlocker::KnownOnlyAs { class: cls.clone() },
                    Some(TypeFact::Subtype { class: cls, .. }) if cls != "java/lang/Object" => {
                        CastBlocker::KnownOnlyAs { class: cls.clone() }
                    }
                    _ => CastBlocker::TypeUnknown,
                });
                let prev_nonnull = matches!(
                    lookup_fact(ctx, facts, obj),
                    Some(TypeFact::Exact(_)) | Some(TypeFact::Subtype { nonnull: true, .. })
                );
                facts.insert(
                    res,
                    TypeFact::Subtype {
                        class: target,
                        nonnull: prev_nonnull,
                        checked: true,
                    },
                );
            }
        } else if let Some(op) = Operation::get_op::<JavaInstanceOfOp>(op_ptr, ctx) {
            let obj = op_ptr.deref(ctx).get_operand(0);
            let target = op.target(ctx);
            let folded: Option<i32> = match lookup_fact(ctx, facts, obj) {
                Some(TypeFact::Exact(cls)) => Some(i32::from(metadata.is_subtype(cls, &target))),
                Some(fact @ TypeFact::Subtype { class, nonnull, .. }) if fact.bounds(metadata) => {
                    if *nonnull && metadata.is_subtype(class, &target) {
                        Some(1)
                    } else if !class.starts_with('[')
                        && !target.starts_with('[')
                        && !(ProgramMetadata::arrays_are_subtypes_of(class)
                            && ProgramMetadata::arrays_are_subtypes_of(&target))
                        && metadata.get(class).is_some()
                        && metadata
                            .concrete_subtypes(class)
                            .iter()
                            .all(|sub| !metadata.is_subtype(&sub.name, &target))
                    {
                        Some(0)
                    } else {
                        None
                    }
                }
                _ => None,
            };

            if let Some(val) = folded {
                let check = JavaInstanceOfFoldCheckOp::new(ctx, obj, target, val);
                check.get_operation().insert_before(ctx, op_ptr);
                provenance.replace(op_ptr, check.get_operation());
                let k = JavaConstIntOp::new(ctx, val);
                k.get_operation().insert_before(ctx, op_ptr);
                op.get_result(ctx)
                    .replace_all_uses_with(ctx, &k.get_result(ctx));
                Operation::erase(op_ptr, ctx);
                stats.checks_eliminated += 1;
            }
        }
    }
}

/// Recognizes a branch condition testing `obj != null` or `obj == null` and returns `obj` on the
/// branch where it is non-null.
fn extract_nonnull_branch_fact(ctx: &Context, cond: Value, taken_true: bool) -> Option<Value> {
    let cond_op = cond.defining_op()?;
    let rc = Operation::get_op::<JavaRefCmpOp>(cond_op, ctx)?;
    let lhs = cond_op.deref(ctx).get_operand(0);
    let rhs = cond_op.deref(ctx).get_operand(1);
    let lhs_null = lhs
        .defining_op()
        .is_some_and(|d| Operation::is_op::<JavaConstNullOp>(d, ctx));
    let rhs_null = rhs
        .defining_op()
        .is_some_and(|d| Operation::is_op::<JavaConstNullOp>(d, ctx));
    let obj = if rhs_null && !lhs_null {
        lhs
    } else if lhs_null && !rhs_null {
        rhs
    } else {
        return None;
    };
    let is_nonnull_edge = match rc.pred(ctx) {
        JavaCmpPred::Ne => taken_true,
        JavaCmpPred::Eq => !taken_true,
        _ => false,
    };
    is_nonnull_edge.then_some(obj)
}

/// A successful class test proves `instanceof`, as does the true side of a direct
/// `instanceof` or its comparison with zero.
pub(crate) fn extract_instanceof_branch_fact(
    ctx: &Context,
    cond: Value,
    taken_true: bool,
) -> Option<(Value, String)> {
    let cond_op = cond.defining_op()?;
    if let Some(io) = Operation::get_op::<JavaInstanceOfOp>(cond_op, ctx) {
        if taken_true {
            return Some((cond_op.deref(ctx).get_operand(0), io.target(ctx)));
        }
        return None;
    }
    if let Some(cmp) = Operation::get_op::<JavaICmpOp>(cond_op, ctx) {
        let lhs = cond_op.deref(ctx).get_operand(0);
        let rhs = cond_op.deref(ctx).get_operand(1);
        let is_zero = |v: Value| {
            v.defining_op()
                .and_then(|d| Operation::get_op::<JavaConstIntOp>(d, ctx))
                .is_some_and(|k| k.value(ctx) == 0)
        };
        let io_op = if is_zero(rhs) {
            lhs.defining_op()?
        } else if is_zero(lhs) {
            rhs.defining_op()?
        } else {
            return None;
        };
        let io = Operation::get_op::<JavaInstanceOfOp>(io_op, ctx)?;
        let proves_true = match cmp.pred(ctx) {
            JavaCmpPred::Eq => !taken_true,
            JavaCmpPred::Ne => taken_true,
            _ => false,
        };
        if proves_true {
            return Some((io_op.deref(ctx).get_operand(0), io.target(ctx)));
        }
    } else if taken_true && let Some(test) = Operation::get_op::<JavaHasClassOp>(cond_op, ctx) {
        return Some((cond_op.deref(ctx).get_operand(0), test.class(ctx)));
    }
    None
}

#[cfg(test)]
mod tests {
    use super::*;
    use brolga_frontend::{
        ClassInfo, ClassOrigin, DeclaredNames, ProgramMetadata, java_dialect::JavaReturnOp,
    };
    use pliron::{
        builtin::types::{FunctionType, Signedness},
        op::verify_op,
        r#type::TypeHandle,
    };

    fn hierarchy_metadata() -> ProgramMetadata {
        let mut meta =
            brolga_frontend::hierarchy::build_program_metadata(Vec::new(), &[], Some("TestMain"))
                .unwrap();
        for (name, super_name, is_final) in [
            ("Base", "java/lang/Object", false),
            ("SubA", "Base", true),
            ("SubB", "Base", true),
            ("Unrelated", "java/lang/Object", true),
        ] {
            let idx = meta.classes.len();
            meta.classes.push(ClassInfo {
                name: name.to_owned(),
                super_name: Some(super_name.to_owned()),
                interfaces: vec![],
                is_interface: false,
                is_abstract: false,
                is_final,
                is_synthetic: false,
                is_public: true,
                declared_names: DeclaredNames::top_level(name),
                modifiers: 0,
                origin: ClassOrigin::User,
                instance_fields: vec![],
                static_fields: vec![],
                methods: vec![],
                clinit_symbol: None,
                enum_info: None,
            });
            meta.class_index.insert(name.to_owned(), idx);
        }
        meta
    }

    fn run_elim(ctx: &mut Context, module: ModuleOp, meta: &ProgramMetadata) -> TypeCheckElim {
        let mut locations = FxHashMap::default();
        let mut methods = FxHashMap::default();
        let mut func_methods = FxHashMap::default();
        let mut frames = brolga_frontend::OpFrames::default();
        let mut provenance = OpProvenance {
            locations: &mut locations,
            methods: &mut methods,
            func_methods: &mut func_methods,
            frames: &mut frames,
        };
        let exact_fields = ExactFields::of(ctx, module, meta);
        run_type_check_elim(
            ctx,
            module,
            meta,
            &exact_fields,
            &mut provenance,
            &mut DecisionLog::off(),
        )
    }

    #[test]
    fn merge_facts_lattice_properties() {
        let meta = hierarchy_metadata();
        assert_eq!(
            merge_facts(
                &meta,
                &TypeFact::Exact("SubA".to_owned()),
                &TypeFact::Exact("SubA".to_owned())
            ),
            Some(TypeFact::Exact("SubA".to_owned()))
        );
        assert_eq!(
            merge_facts(
                &meta,
                &TypeFact::Exact("SubA".to_owned()),
                &TypeFact::Exact("SubB".to_owned())
            ),
            Some(TypeFact::Subtype {
                class: "Base".to_owned(),
                nonnull: true,
                checked: true,
            })
        );
        assert_eq!(
            merge_facts(
                &meta,
                &TypeFact::Exact("SubA".to_owned()),
                &TypeFact::Subtype {
                    class: "SubA".to_owned(),
                    nonnull: false,
                    checked: false,
                }
            ),
            Some(TypeFact::Subtype {
                class: "SubA".to_owned(),
                nonnull: false,
                checked: false,
            })
        );
        assert_eq!(
            merge_facts(
                &meta,
                &TypeFact::Exact("SubA".to_owned()),
                &TypeFact::Exact("Unrelated".to_owned())
            ),
            None
        );
        assert_eq!(
            merge_facts(
                &meta,
                &TypeFact::Exact("[[I".to_owned()),
                &TypeFact::Exact("[[J".to_owned())
            ),
            Some(TypeFact::Subtype {
                class: "[Ljava/lang/Object;".to_owned(),
                nonnull: true,
                checked: true,
            })
        );
        assert_eq!(
            merge_facts(
                &meta,
                &TypeFact::Exact("[LSubA;".to_owned()),
                &TypeFact::Exact("[LSubB;".to_owned())
            ),
            Some(TypeFact::Subtype {
                class: "[LBase;".to_owned(),
                nonnull: true,
                checked: true,
            })
        );
    }

    /// A self-looping block argument initialized to `SubA` on entry and forwarded to itself on the
    /// back-edge must not derive a `TypeFact` from itself.
    #[test]
    fn self_loop_block_arg_does_not_bootstrap_fact() {
        let ctx = &mut Context::new();
        let meta = hierarchy_metadata();
        let module = ModuleOp::new(ctx, "loop_mod".try_into().unwrap());
        let i32_ty: TypeHandle = IntegerType::get(ctx, 32, Signedness::Signed).into();
        let obj_ty: TypeHandle = JavaRefType::get(ctx, "java/lang/Object".to_owned()).into();
        let fty = FunctionType::get(ctx, vec![i32_ty], vec![obj_ty]);
        let func = FuncOp::new(ctx, "self_loop".try_into().unwrap(), fty);
        let entry = func.get_entry_block(ctx);
        let cond = entry.deref(ctx).get_argument(0);

        let header = BasicBlock::new(ctx, Some("header".try_into().unwrap()), vec![obj_ty]);
        let exit = BasicBlock::new(ctx, Some("exit".try_into().unwrap()), vec![]);
        let reg = func.get_region(ctx);
        header.insert_at_back(reg, ctx);
        exit.insert_at_back(reg, ctx);

        let alloc = JavaNewOp::new(ctx, "SubA");
        let up = JavaUpcastOp::new(ctx, alloc.get_result(ctx), obj_ty);
        let br_hdr = JavaBrOp::new(ctx, header, vec![up.get_result(ctx)]);
        alloc.get_operation().insert_at_back(entry, ctx);
        up.get_operation().insert_at_back(entry, ctx);
        br_hdr.get_operation().insert_at_back(entry, ctx);

        let loop_arg = header.deref(ctx).get_argument(0);
        let cast = JavaCheckCastOp::new(ctx, loop_arg, "SubA");
        let cast_up = JavaUpcastOp::new(ctx, cast.get_result(ctx), obj_ty);
        let cbr = JavaCondBrOp::new(ctx, cond, header, vec![loop_arg], exit, vec![]);
        cast.get_operation().insert_at_back(header, ctx);
        cast_up.get_operation().insert_at_back(header, ctx);
        cbr.get_operation().insert_at_back(header, ctx);

        let ret = JavaReturnOp::new(ctx, Some(cast_up.get_result(ctx)));
        ret.get_operation().insert_at_back(exit, ctx);

        module.append_operation(ctx, func.get_operation(), 0);
        verify_op(&module, ctx).unwrap();

        let elim = run_elim(ctx, module, &meta);
        assert_eq!(elim.checks_eliminated, 0);
        assert!(
            header
                .deref(ctx)
                .iter(ctx)
                .any(|op| Operation::is_op::<JavaCheckCastOp>(op, ctx)),
            "loop-carried block argument must keep its checkcast"
        );
    }

    /// An irreducible 2-block cycle (`a <-> b`) where entry passes `SubA` to both blocks and
    /// each block passes its own argument to the other must keep its cast on both blocks.
    #[test]
    fn irreducible_cycle_block_args_do_not_bootstrap_fact() {
        let ctx = &mut Context::new();
        let meta = hierarchy_metadata();
        let module = ModuleOp::new(ctx, "irred_mod".try_into().unwrap());
        let i32_ty: TypeHandle = IntegerType::get(ctx, 32, Signedness::Signed).into();
        let obj_ty: TypeHandle = JavaRefType::get(ctx, "java/lang/Object".to_owned()).into();
        let fty = FunctionType::get(ctx, vec![i32_ty], vec![obj_ty]);
        let func = FuncOp::new(ctx, "irred".try_into().unwrap(), fty);
        let entry = func.get_entry_block(ctx);
        let cond = entry.deref(ctx).get_argument(0);

        let bb_a = BasicBlock::new(ctx, Some("a".try_into().unwrap()), vec![obj_ty]);
        let bb_b = BasicBlock::new(ctx, Some("b".try_into().unwrap()), vec![obj_ty]);
        let exit = BasicBlock::new(ctx, Some("exit".try_into().unwrap()), vec![obj_ty]);
        let reg = func.get_region(ctx);
        bb_a.insert_at_back(reg, ctx);
        bb_b.insert_at_back(reg, ctx);
        exit.insert_at_back(reg, ctx);

        let alloc = JavaNewOp::new(ctx, "SubA");
        let up = JavaUpcastOp::new(ctx, alloc.get_result(ctx), obj_ty);
        let entry_br = JavaCondBrOp::new(
            ctx,
            cond,
            bb_a,
            vec![up.get_result(ctx)],
            bb_b,
            vec![up.get_result(ctx)],
        );
        alloc.get_operation().insert_at_back(entry, ctx);
        up.get_operation().insert_at_back(entry, ctx);
        entry_br.get_operation().insert_at_back(entry, ctx);

        let arg_a = bb_a.deref(ctx).get_argument(0);
        let cast_a = JavaCheckCastOp::new(ctx, arg_a, "SubA");
        let up_a = JavaUpcastOp::new(ctx, cast_a.get_result(ctx), obj_ty);
        let br_a = JavaCondBrOp::new(
            ctx,
            cond,
            bb_b,
            vec![arg_a],
            exit,
            vec![up_a.get_result(ctx)],
        );
        cast_a.get_operation().insert_at_back(bb_a, ctx);
        up_a.get_operation().insert_at_back(bb_a, ctx);
        br_a.get_operation().insert_at_back(bb_a, ctx);

        let arg_b = bb_b.deref(ctx).get_argument(0);
        let cast_b = JavaCheckCastOp::new(ctx, arg_b, "SubA");
        let up_b = JavaUpcastOp::new(ctx, cast_b.get_result(ctx), obj_ty);
        let br_b = JavaCondBrOp::new(
            ctx,
            cond,
            bb_a,
            vec![arg_b],
            exit,
            vec![up_b.get_result(ctx)],
        );
        cast_b.get_operation().insert_at_back(bb_b, ctx);
        up_b.get_operation().insert_at_back(bb_b, ctx);
        br_b.get_operation().insert_at_back(bb_b, ctx);

        let exit_arg = exit.deref(ctx).get_argument(0);
        let ret = JavaReturnOp::new(ctx, Some(exit_arg));
        ret.get_operation().insert_at_back(exit, ctx);

        module.append_operation(ctx, func.get_operation(), 0);
        verify_op(&module, ctx).unwrap();

        let elim = run_elim(ctx, module, &meta);
        assert_eq!(elim.checks_eliminated, 0);
        assert!(
            bb_a.deref(ctx)
                .iter(ctx)
                .any(|op| Operation::is_op::<JavaCheckCastOp>(op, ctx))
        );
        assert!(
            bb_b.deref(ctx)
                .iter(ctx)
                .any(|op| Operation::is_op::<JavaCheckCastOp>(op, ctx))
        );
    }

    /// Merging `Exact(SubA)` and `JavaConstNullOp` on a block argument produces no fact, so both
    /// `instanceof` and `checkcast` remain.
    #[test]
    fn null_incoming_edge_yields_no_merged_fact() {
        let ctx = &mut Context::new();
        let meta = hierarchy_metadata();
        let module = ModuleOp::new(ctx, "null_edge_mod".try_into().unwrap());
        let i32_ty: TypeHandle = IntegerType::get(ctx, 32, Signedness::Signed).into();
        let obj_ty: TypeHandle = JavaRefType::get(ctx, "java/lang/Object".to_owned()).into();
        let fty = FunctionType::get(ctx, vec![i32_ty], vec![i32_ty]);
        let func = FuncOp::new(ctx, "null_edge".try_into().unwrap(), fty);
        let entry = func.get_entry_block(ctx);
        let cond = entry.deref(ctx).get_argument(0);

        let left = BasicBlock::new(ctx, Some("left".try_into().unwrap()), vec![]);
        let right = BasicBlock::new(ctx, Some("right".try_into().unwrap()), vec![]);
        let join = BasicBlock::new(ctx, Some("join".try_into().unwrap()), vec![obj_ty]);
        let reg = func.get_region(ctx);
        left.insert_at_back(reg, ctx);
        right.insert_at_back(reg, ctx);
        join.insert_at_back(reg, ctx);

        let cbr = JavaCondBrOp::new(ctx, cond, left, vec![], right, vec![]);
        cbr.get_operation().insert_at_back(entry, ctx);

        let alloc = JavaNewOp::new(ctx, "SubA");
        let up = JavaUpcastOp::new(ctx, alloc.get_result(ctx), obj_ty);
        let br_l = JavaBrOp::new(ctx, join, vec![up.get_result(ctx)]);
        alloc.get_operation().insert_at_back(left, ctx);
        up.get_operation().insert_at_back(left, ctx);
        br_l.get_operation().insert_at_back(left, ctx);

        let null_val = JavaConstNullOp::new(ctx);
        let br_r = JavaBrOp::new(ctx, join, vec![null_val.get_result(ctx)]);
        null_val.get_operation().insert_at_back(right, ctx);
        br_r.get_operation().insert_at_back(right, ctx);

        let merged = join.deref(ctx).get_argument(0);
        let io = JavaInstanceOfOp::new(ctx, merged, "SubA");
        let cast = JavaCheckCastOp::new(ctx, merged, "SubA");
        let ret = JavaReturnOp::new(ctx, Some(io.get_result(ctx)));
        io.get_operation().insert_at_back(join, ctx);
        cast.get_operation().insert_at_back(join, ctx);
        ret.get_operation().insert_at_back(join, ctx);

        module.append_operation(ctx, func.get_operation(), 0);
        verify_op(&module, ctx).unwrap();

        let elim = run_elim(ctx, module, &meta);
        assert_eq!(elim.checks_eliminated, 0);
        assert!(
            join.deref(ctx)
                .iter(ctx)
                .any(|op| Operation::is_op::<JavaInstanceOfOp>(op, ctx))
        );
        assert!(
            join.deref(ctx)
                .iter(ctx)
                .any(|op| Operation::is_op::<JavaCheckCastOp>(op, ctx))
        );
    }

    #[test]
    fn func_has_type_check_matches_only_checked_ops() {
        let ctx = &mut Context::new();
        let i32_ty: TypeHandle = IntegerType::get(ctx, 32, Signedness::Signed).into();
        let obj_ty: TypeHandle = JavaRefType::get(ctx, "java/lang/Object".to_owned()).into();
        let arr_ty: TypeHandle = JavaRefType::get(ctx, "[Ljava/lang/Object;".to_owned()).into();

        // Function with no cast, instanceof, or ref array store.
        let f_plain = FuncOp::new(
            ctx,
            "plain".try_into().unwrap(),
            FunctionType::get(ctx, vec![obj_ty], vec![obj_ty]),
        );
        let entry = f_plain.get_entry_block(ctx);
        let arg = entry.deref(ctx).get_argument(0);
        let ret = JavaReturnOp::new(ctx, Some(arg));
        ret.get_operation().insert_at_back(entry, ctx);
        assert!(!func_has_type_check(ctx, f_plain));

        // Already store-safe ref store or primitive store still skips.
        let f_safe = FuncOp::new(
            ctx,
            "safe_store".try_into().unwrap(),
            FunctionType::get(ctx, vec![arr_ty, i32_ty, obj_ty], vec![]),
        );
        let entry = f_safe.get_entry_block(ctx);
        let (arr, idx, val) = (
            entry.deref(ctx).get_argument(0),
            entry.deref(ctx).get_argument(1),
            entry.deref(ctx).get_argument(2),
        );
        let safe_set = JavaArraySetOp::new(ctx, ElemKind::Ref, arr, idx, val);
        safe_set.set_store_safe(ctx, true);
        let prim_set = JavaArraySetOp::new(ctx, ElemKind::Int, arr, idx, idx);
        let ret = JavaReturnOp::new(ctx, None);
        safe_set.get_operation().insert_at_back(entry, ctx);
        prim_set.get_operation().insert_at_back(entry, ctx);
        ret.get_operation().insert_at_back(entry, ctx);
        assert!(!func_has_type_check(ctx, f_safe));

        // Unchecked ref store triggers the pass.
        safe_set.set_store_safe(ctx, false);
        assert!(func_has_type_check(ctx, f_safe));

        // Cast and instanceof each trigger the pass.
        let f_cast = FuncOp::new(
            ctx,
            "with_cast".try_into().unwrap(),
            FunctionType::get(ctx, vec![obj_ty], vec![]),
        );
        let entry = f_cast.get_entry_block(ctx);
        let arg = entry.deref(ctx).get_argument(0);
        let cast = JavaCheckCastOp::new(ctx, arg, "SubA");
        let ret = JavaReturnOp::new(ctx, None);
        cast.get_operation().insert_at_back(entry, ctx);
        ret.get_operation().insert_at_back(entry, ctx);
        assert!(func_has_type_check(ctx, f_cast));

        let f_io = FuncOp::new(
            ctx,
            "with_io".try_into().unwrap(),
            FunctionType::get(ctx, vec![obj_ty], vec![i32_ty]),
        );
        let entry = f_io.get_entry_block(ctx);
        let arg = entry.deref(ctx).get_argument(0);
        let io = JavaInstanceOfOp::new(ctx, arg, "SubA");
        let ret = JavaReturnOp::new(ctx, Some(io.get_result(ctx)));
        io.get_operation().insert_at_back(entry, ctx);
        ret.get_operation().insert_at_back(entry, ctx);
        assert!(func_has_type_check(ctx, f_io));
    }

    /// Top-type `java/lang/Object` values from `Object[]` loads, `Object` parameters, and
    /// unrelated merges record no subtype fact, so failed casts report `TypeUnknown` rather than
    /// `KnownOnlyAs { class: "java/lang/Object" }`. Concrete `Exact("java/lang/Object")` and
    /// narrower bounds like `Base` still report `KnownOnlyAs`.
    #[test]
    fn object_top_type_reports_type_unknown_blocker() {
        let ctx = &mut Context::new();
        let meta = hierarchy_metadata();
        let module = ModuleOp::new(ctx, "obj_blocker_mod".try_into().unwrap());
        let i32_ty: TypeHandle = IntegerType::get(ctx, 32, Signedness::Signed).into();
        let obj_ty: TypeHandle = JavaRefType::get(ctx, "java/lang/Object".to_owned()).into();
        let obj_arr_ty: TypeHandle = JavaRefType::get(ctx, "[Ljava/lang/Object;".to_owned()).into();
        let base_ty: TypeHandle = JavaRefType::get(ctx, "Base".to_owned()).into();
        let fty = FunctionType::get(ctx, vec![obj_arr_ty, obj_ty, base_ty, i32_ty], vec![]);
        let func = FuncOp::new(ctx, "obj_blockers".try_into().unwrap(), fty);
        let entry = func.get_entry_block(ctx);
        let arr = entry.deref(ctx).get_argument(0);
        let obj_param = entry.deref(ctx).get_argument(1);
        let base_param = entry.deref(ctx).get_argument(2);
        let idx = entry.deref(ctx).get_argument(3);

        let load = JavaArrayGetOp::new(ctx, ElemKind::Ref, arr, idx, obj_ty);
        let cast_elem = JavaCheckCastOp::new(ctx, load.get_result(ctx), "SubA");
        let cast_param = JavaCheckCastOp::new(ctx, obj_param, "SubA");
        let cast_base = JavaCheckCastOp::new(ctx, base_param, "SubA");
        let exact_obj = JavaNewOp::new(ctx, "java/lang/Object");
        let cast_exact = JavaCheckCastOp::new(ctx, exact_obj.get_result(ctx), "SubA");
        let ret = JavaReturnOp::new(ctx, None);
        for op in [
            load.get_operation(),
            cast_elem.get_operation(),
            cast_param.get_operation(),
            cast_base.get_operation(),
            exact_obj.get_operation(),
            cast_exact.get_operation(),
            ret.get_operation(),
        ] {
            op.insert_at_back(entry, ctx);
        }

        module.append_operation(ctx, func.get_operation(), 0);
        verify_op(&module, ctx).unwrap();

        let mut locations = FxHashMap::default();
        let mut methods = FxHashMap::default();
        let mut func_methods = FxHashMap::default();
        let mut frames = brolga_frontend::OpFrames::default();
        let mut provenance = OpProvenance {
            locations: &mut locations,
            methods: &mut methods,
            func_methods: &mut func_methods,
            frames: &mut frames,
        };
        let mut log = DecisionLog::on();
        let exact_fields = ExactFields::of(ctx, module, &meta);
        let elim =
            run_type_check_elim(ctx, module, &meta, &exact_fields, &mut provenance, &mut log);
        assert_eq!(elim.checks_eliminated, 0);
        assert_eq!(
            log.cast.get(&cast_elem.get_operation()),
            Some(&CastBlocker::TypeUnknown)
        );
        assert_eq!(
            log.cast.get(&cast_param.get_operation()),
            Some(&CastBlocker::TypeUnknown)
        );
        assert_eq!(
            log.cast.get(&cast_base.get_operation()),
            Some(&CastBlocker::KnownOnlyAs {
                class: "Base".to_owned()
            })
        );
        assert_eq!(
            log.cast.get(&cast_exact.get_operation()),
            Some(&CastBlocker::KnownOnlyAs {
                class: "java/lang/Object".to_owned()
            })
        );
    }
}
