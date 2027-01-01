//! Closed-world Class Hierarchy Analysis (CHA) devirtualization on the `java` dialect.

use rustc_hash::{FxHashMap, FxHashSet};
use std::{collections::BTreeSet, sync::Arc};

use brolga_frontend::{
    ClassInfo, ProgramMetadata, ResolvedMethod,
    hierarchy::Visibility,
    java_dialect::{
        DispatchCall, DispatchKind, JavaCheckExceptionOp, JavaDispatchCheckOp, JavaGetStaticOp,
        JavaInvokeInterfaceOp, JavaInvokeSpecialOp, JavaInvokeVirtualOp, JavaNewOp,
        JavaNonnullFoldCheckOp, JavaRefType,
    },
};
use pliron::{
    builtin::{
        op_interfaces::{OneRegionInterface, SingleBlockRegionInterface, SymbolOpInterface},
        ops::{FuncOp, ModuleOp},
    },
    context::{Context, Ptr},
    linked_list::ContainsLinkedList,
    op::Op,
    operation::Operation,
    r#type::Typed,
    value::Value,
};

use crate::opt::{
    OpProvenance,
    check_exception::{drop_covering_check, erase_unreachable_blocks},
    decisions::{DecisionLog, DevirtBlocker},
    exact_fields::ExactFields,
    singleton_fields::SingletonFields,
    type_check::verifier_trusts,
    unwrap_upcast,
};

/// Rewrites monomorphic `java.invoke_virtual` and `java.invoke_interface` sites into direct
/// `java.invoke_special` calls using closed-world CHA and receivers whose class is known: a new
/// object, a singleton field's object, or a read of a field that holds one class. Else the
/// receivers are those of the call's type, or of the class the receiver is declared with.
/// Only classes in `instantiated` can be receivers, so other subtypes do not count. A
/// `java.dispatch_check` right before each direct call records the dispatch it replaces, so a
/// test build can check the choice; a private method is selected as resolved and gets none.
/// Also removes no-op `Object.<init>()V` and `Record.<init>()V` calls on non-null receivers so
/// constructors become pure field stores eligible for inlining and scalar replacement.
/// Each call left dispatched is recorded in `log` with the reason. With `only`, the pass looks at
/// the functions of these names, and what `log` says about the others stays.
/// With `guess_iterators`, a polymorphic iterator call can get a guarded loop copy before inlining.
#[allow(
    clippy::too_many_arguments,
    reason = "The module, the facts about receivers and the logs the pass writes."
)]
pub fn run_cha_devirt(
    ctx: &mut Context,
    module: ModuleOp,
    metadata: &ProgramMetadata,
    instantiated: &FxHashSet<String>,
    singletons: &SingletonFields,
    exact_fields: &ExactFields<'_>,
    provenance: &mut OpProvenance<'_>,
    log: &mut DecisionLog,
    only: Option<&FxHashSet<String>>,
    guess_iterators: bool,
) -> usize {
    if only.is_none() {
        log.begin_devirt();
    }
    let top_ops: Vec<Ptr<Operation>> = module.get_body(ctx, 0).deref(ctx).iter(ctx).collect();
    let mut defined_funcs: FxHashSet<String> = FxHashSet::default();
    let mut funcs: Vec<FuncOp> = Vec::new();
    for op_ptr in top_ops {
        if let Some(func) = Operation::get_op::<FuncOp>(op_ptr, ctx) {
            let sym = func.get_symbol_name(ctx).to_string();
            if only.is_none_or(|only| only.contains(&sym)) {
                funcs.push(func);
            }
            defined_funcs.insert(sym);
        }
    }

    let mut devirtualized = 0;

    // The possible receivers, in metadata order, so lookups scale with them, not with the
    // whole class path.
    let receivers: Vec<&ClassInfo> = metadata
        .classes
        .iter()
        .filter(|c| !c.is_interface && !c.is_abstract && instantiated.contains(&c.name))
        .collect();

    // A dispatched call's target depends only on this within one run: the hierarchy, the
    // instantiated classes and the compiled functions do not change.
    let mut dispatch: FxHashMap<Asked, Result<String, DevirtBlocker>> = FxHashMap::default();

    // The first pass alone has both ordinary inline rounds ahead of it.
    let guess_iterators = guess_iterators && instantiated.contains(super::guess::ARRAY_LIST);
    for func in funcs {
        let mut dropped_check = false;
        let mut has_iterator = false;
        let blocks: Vec<_> = func.get_region(ctx).deref(ctx).iter(ctx).collect();
        for bb in blocks {
            // Erasing `Object.<init>` may erase the check after it, so the walk leaves checks out.
            let ops: Vec<Ptr<Operation>> = bb
                .deref(ctx)
                .iter(ctx)
                .filter(|&op| !Operation::is_op::<JavaCheckExceptionOp>(op, ctx))
                .collect();
            for op_ptr in ops {
                if let Some(sp) = Operation::get_op::<JavaInvokeSpecialOp>(op_ptr, ctx) {
                    let owner = sp.owner(ctx);
                    let name = sp.name(ctx);
                    let desc = sp.descriptor(ctx);
                    if (owner == "java/lang/Object" || owner == "java/lang/Record")
                        && name == "<init>"
                        && desc == "()V"
                        && receiver_proven_nonnull(ctx, sp)
                    {
                        if sp.receiver_proven_nonnull(ctx) {
                            let receiver = op_ptr.deref(ctx).get_operand(0);
                            let check = JavaNonnullFoldCheckOp::for_receiver(ctx, receiver);
                            check.get_operation().insert_before(ctx, op_ptr);
                            provenance.replace(op_ptr, check.get_operation());
                        }
                        dropped_check |= drop_covering_check(ctx, op_ptr);
                        Operation::erase(op_ptr, ctx);
                        continue;
                    }
                }

                let (kind, owner, name, desc, was_nonnull) = if let Some(v) =
                    Operation::get_op::<JavaInvokeVirtualOp>(op_ptr, ctx)
                {
                    (
                        DispatchKind::Virtual,
                        v.owner(ctx),
                        v.name(ctx),
                        v.descriptor(ctx),
                        v.is_nonnull(ctx),
                    )
                } else if let Some(i) = Operation::get_op::<JavaInvokeInterfaceOp>(op_ptr, ctx) {
                    (
                        DispatchKind::Interface,
                        i.owner(ctx),
                        i.name(ctx),
                        i.descriptor(ctx),
                        i.is_nonnull(ctx),
                    )
                } else {
                    continue;
                };

                let args: Vec<Value> = op_ptr.deref(ctx).operands().collect();
                if args.is_empty() {
                    continue;
                }
                let recv = receiver_origin(ctx, args[0]);

                let exact_cls = recv.defining_op().and_then(|def_op| {
                    if let Some(new) = Operation::get_op::<JavaNewOp>(def_op, ctx) {
                        Some(new.class_name(ctx))
                    } else {
                        let get = Operation::get_op::<JavaGetStaticOp>(def_op, ctx)?;
                        singletons.class_of(ctx, metadata, get).map(str::to_owned)
                    }
                });

                let Some(resolved) = metadata
                    .resolve_method(&owner, &name, &desc)
                    .filter(|r| !r.method.is_static)
                else {
                    continue;
                };
                // A field's class says which method runs, and nothing about null. A class that
                // is no subtype of the call's owner leaves the call to its receiver check.
                let field_cls = exact_fields
                    .class_of(ctx, recv)
                    .filter(|cls| exact_cls.is_none() && metadata.is_subtype(cls, &owner))
                    .map(str::to_owned);
                let (target_owner, proven_nonnull) =
                    if resolved.method.visibility == Visibility::Private {
                        if !defined_funcs.contains(&resolved.method.symbol) {
                            log.devirt(op_ptr, || DevirtBlocker::TargetNotCompiled {
                                receiver_class: resolved.declarer.name.clone(),
                            });
                            continue;
                        }
                        (
                            resolved.declarer.name.clone(),
                            was_nonnull || exact_cls.is_some(),
                        )
                    } else if let Some((cls, proven_nonnull)) = exact_cls
                        .map(|cls| (cls, true))
                        .or_else(|| field_cls.map(|cls| (cls, was_nonnull)))
                    {
                        match selected_owner(metadata, &cls, kind, resolved, &defined_funcs) {
                            Some(impl_owner) => (impl_owner, proven_nonnull),
                            None => {
                                log.devirt(op_ptr, || DevirtBlocker::TargetNotCompiled {
                                    receiver_class: cls,
                                });
                                continue;
                            }
                        }
                    } else {
                        let bound = declared_class(ctx, metadata, recv, &owner)
                            .unwrap_or_else(|| owner.clone());
                        let asked = Asked {
                            kind,
                            owner: owner.clone(),
                            name: name.clone(),
                            descriptor: desc.clone(),
                            bound: bound.clone(),
                        };
                        let decision = dispatch
                            .entry(asked)
                            .or_insert_with(|| {
                                monomorphic_owner(
                                    metadata,
                                    &receivers,
                                    &bound,
                                    kind,
                                    resolved,
                                    &defined_funcs,
                                )
                            })
                            .clone();
                        match decision {
                            Ok(impl_owner) => (impl_owner, was_nonnull),
                            Err(blocker) => {
                                has_iterator |= name == "iterator";
                                log.devirt(op_ptr, || blocker);
                                continue;
                            }
                        }
                    };

                log.forget_devirt(op_ptr);
                rewrite_to_direct(
                    ctx,
                    op_ptr,
                    Direct {
                        kind,
                        owner,
                        name,
                        descriptor: desc,
                        target: target_owner,
                        private: resolved.method.visibility == Visibility::Private,
                        proven_nonnull,
                        was_nonnull,
                    },
                    provenance,
                );
                devirtualized += 1;
            }
        }
        if dropped_check {
            erase_unreachable_blocks(ctx, func);
        }
        if has_iterator && guess_iterators {
            devirtualized +=
                super::guess::iterator_loop(ctx, func, metadata, &defined_funcs, provenance, log);
        }
    }

    devirtualized
}

/// What decides which method a dispatched call runs. The class it names counts beside the
/// receivers' class: a method that the receivers declare again does not override one it cannot
/// see, such as a package-private one of another package.
#[derive(PartialEq, Eq, Hash)]
struct Asked {
    kind: DispatchKind,
    /// The class or interface the call names.
    owner: String,
    name: String,
    descriptor: String,
    /// The class whose subclasses are the possible receivers.
    bound: String,
}

/// A dispatched call and the method it was found to select.
struct Direct {
    kind: DispatchKind,
    owner: String,
    name: String,
    descriptor: String,
    /// The declaring class of the selected method.
    target: String,
    private: bool,
    proven_nonnull: bool,
    was_nonnull: bool,
}

/// Replaces the dispatched call `op` with a direct call of `direct`'s method, and returns it.
fn rewrite_to_direct(
    ctx: &mut Context,
    op_ptr: Ptr<Operation>,
    direct: Direct,
    provenance: &mut OpProvenance<'_>,
) -> Ptr<Operation> {
    let Direct {
        kind,
        owner,
        name,
        descriptor: desc,
        target: target_owner,
        private,
        proven_nonnull,
        was_nonnull,
    } = direct;
    let args: Vec<Value> = op_ptr.deref(ctx).operands().collect();
    let res_ty = if op_ptr.deref(ctx).get_num_results() > 0 {
        Some(op_ptr.deref(ctx).get_result(0).get_type(ctx))
    } else {
        None
    };

    // The check before an `invokeinterface` covers the direct call too.
    let interface = (kind == DispatchKind::Interface).then(|| owner.clone());
    if !private {
        let call = Arc::new(DispatchCall {
            kind,
            owner,
            name: name.clone(),
            descriptor: desc.clone(),
            target: target_owner.clone(),
        });
        let check = JavaDispatchCheckOp::new(ctx, args[0], call);
        check.get_operation().insert_before(ctx, op_ptr);
        provenance.replace(op_ptr, check.get_operation());
    }
    let direct = JavaInvokeSpecialOp::new(ctx, target_owner, name, desc, args, res_ty);
    if !proven_nonnull {
        direct.set_check_receiver_null(ctx, true);
    } else if was_nonnull {
        direct.set_receiver_proven_nonnull(ctx);
    }
    if let Some(interface) = interface {
        direct.set_receiver_interface(ctx, interface);
    }
    direct.get_operation().insert_before(ctx, op_ptr);
    provenance.replace(op_ptr, direct.get_operation());
    if res_ty.is_some() {
        let old_res = op_ptr.deref(ctx).get_result(0);
        let new_res = direct.get_operation().deref(ctx).get_result(0);
        old_res.replace_all_uses_with(ctx, &new_res);
    }
    Operation::erase(op_ptr, ctx);
    direct.get_operation()
}

/// The symbol of the compiled method the dispatched call `op` runs on a receiver of exactly
/// `class`.
pub(super) fn target_for_class(
    ctx: &Context,
    op: Ptr<Operation>,
    class: &str,
    metadata: &ProgramMetadata,
) -> Option<String> {
    let (owner, name, descriptor) =
        if let Some(v) = Operation::get_op::<JavaInvokeVirtualOp>(op, ctx) {
            (v.owner(ctx), v.name(ctx), v.descriptor(ctx))
        } else {
            let i = Operation::get_op::<JavaInvokeInterfaceOp>(op, ctx)?;
            (i.owner(ctx), i.name(ctx), i.descriptor(ctx))
        };
    let resolved = metadata.resolve_method(&owner, &name, &descriptor)?;
    metadata
        .select_override(class, &resolved.declarer.name, &name, &descriptor)
        .filter(|selected| !selected.method.is_abstract && !selected.method.is_runtime)
        .map(|selected| selected.method.symbol.clone())
}

/// Makes the dispatched call `op` direct, given that a receiver that is not null has exactly
/// the class `class`. Returns the direct call, or `None` when [`declarer_for_class`] does.
/// `nonnull` says the receiver cannot be null.
pub(super) fn devirtualize_for_class(
    ctx: &mut Context,
    op: Ptr<Operation>,
    class: &str,
    nonnull: bool,
    metadata: &ProgramMetadata,
    defined_funcs: &FxHashSet<String>,
    provenance: &mut OpProvenance<'_>,
) -> Option<Ptr<Operation>> {
    let target = declarer_for_class(ctx, op, class, metadata, defined_funcs)?;
    let (kind, owner, name, descriptor, was_nonnull) = dispatched(ctx, op)?;
    let direct = Direct {
        kind,
        owner,
        name,
        descriptor,
        target,
        private: false,
        proven_nonnull: was_nonnull || nonnull,
        was_nonnull,
    };
    Some(rewrite_to_direct(ctx, op, direct, provenance))
}

/// The class that declares the compiled method the dispatched call `op` runs on a receiver of
/// exactly `class`. `None` when `op` is no dispatched call or `class` does not say.
pub(super) fn declarer_for_class(
    ctx: &Context,
    op: Ptr<Operation>,
    class: &str,
    metadata: &ProgramMetadata,
    defined_funcs: &FxHashSet<String>,
) -> Option<String> {
    let (kind, owner, name, descriptor, _) = dispatched(ctx, op)?;
    let resolved = metadata
        .resolve_method(&owner, &name, &descriptor)
        .filter(|r| !r.method.is_static && r.method.visibility != Visibility::Private)?;
    if !metadata.is_subtype(class, &owner) {
        return None;
    }
    selected_owner(metadata, class, kind, resolved, defined_funcs)
}

/// The kind, owner, name and descriptor of the dispatched call `op`, and whether its receiver is
/// known not to be null.
fn dispatched(
    ctx: &Context,
    op: Ptr<Operation>,
) -> Option<(DispatchKind, String, String, String, bool)> {
    if let Some(v) = Operation::get_op::<JavaInvokeVirtualOp>(op, ctx) {
        return Some((
            DispatchKind::Virtual,
            v.owner(ctx),
            v.name(ctx),
            v.descriptor(ctx),
            v.is_nonnull(ctx),
        ));
    }
    let i = Operation::get_op::<JavaInvokeInterfaceOp>(op, ctx)?;
    Some((
        DispatchKind::Interface,
        i.owner(ctx),
        i.name(ctx),
        i.descriptor(ctx),
        i.is_nonnull(ctx),
    ))
}

/// Whether the receiver of `call` cannot be null: an object `java.new` creates, or a call that
/// does not check its receiver. The JVM throws for a null receiver even when the method does
/// nothing, so only such a call may be erased.
fn receiver_proven_nonnull(ctx: &Context, call: JavaInvokeSpecialOp) -> bool {
    let receiver = unwrap_upcast(ctx, call.get_operation().deref(ctx).get_operand(0));
    let from_new = receiver
        .defining_op()
        .is_some_and(|def| Operation::is_op::<JavaNewOp>(def, ctx));
    from_new || !call.checks_receiver_null(ctx)
}

/// The declaring class of the one method every subtype of `owner` in `receivers` selects. With
/// no such subtype no receiver reaches the call, so the resolved method is as good a target as
/// any and keeps the call inlinable. A null receiver throws at the call's null check, and for an
/// interface call any other object throws at its `java.check_receiver`.
///
/// That conclusion holds only if `receivers` names every class whose objects exist, which is
/// the precondition reachability analysis provides (`reach::Reachability::instantiated`,
/// including the classes the runtime creates). A binary built with proof checks aborts on any
/// allocation of a class outside that set.
fn monomorphic_owner(
    metadata: &ProgramMetadata,
    receivers: &[&ClassInfo],
    owner: &str,
    kind: DispatchKind,
    resolved: ResolvedMethod<'_>,
    defined_funcs: &FxHashSet<String>,
) -> Result<String, DevirtBlocker> {
    if ProgramMetadata::arrays_are_subtypes_of(owner) {
        // Arrays are instances too, and they select `Object`'s methods in the runtime.
        return Err(DevirtBlocker::ArrayReceiver {
            static_type: owner.to_owned(),
        });
    }
    let subtypes: Vec<&ClassInfo> = receivers
        .iter()
        .copied()
        .filter(|c| metadata.is_subtype(&c.name, owner))
        .collect();
    if subtypes.is_empty() {
        let compiled = !resolved.method.is_abstract
            && !resolved.method.is_runtime
            && defined_funcs.contains(&resolved.method.symbol);
        return if compiled {
            Ok(resolved.declarer.name.clone())
        } else {
            Err(DevirtBlocker::TargetNotCompiled {
                receiver_class: resolved.declarer.name.clone(),
            })
        };
    }
    let mut targets: BTreeSet<String> = BTreeSet::new();
    for sub in subtypes {
        let selected = selected_owner(metadata, &sub.name, kind, resolved, defined_funcs)
            .ok_or_else(|| DevirtBlocker::TargetNotCompiled {
                receiver_class: sub.name.clone(),
            })?;
        targets.insert(selected);
    }
    let mut targets = targets.into_iter();
    match (targets.next(), targets.len()) {
        (Some(only), 0) => Ok(only),
        (first, _) => Err(DevirtBlocker::SeveralTargets {
            targets: first.into_iter().chain(targets).collect(),
        }),
    }
}

/// The declaring class of the compiled method selected for `resolved` on receivers of exactly
/// `class`. An `invokeinterface` that selects a method that is not public throws
/// `IllegalAccessError`, so its itable entry holds a stub and it has no such method.
fn selected_owner(
    metadata: &ProgramMetadata,
    class: &str,
    kind: DispatchKind,
    resolved: ResolvedMethod<'_>,
    defined_funcs: &FxHashSet<String>,
) -> Option<String> {
    let (name, desc) = (&resolved.method.name, &resolved.method.descriptor);
    metadata
        .select_override(class, &resolved.declarer.name, name, desc)
        .filter(|s| {
            !s.method.is_abstract
                && !s.method.is_runtime
                && defined_funcs.contains(&s.method.symbol)
                && (kind == DispatchKind::Virtual || s.method.visibility == Visibility::Public)
        })
        .map(|s| s.declarer.name.clone())
}

/// The class that `receiver` is declared with where that says more than `owner`, the type its
/// call names. A body copied into a caller calls `Object.hashCode` on what the caller holds as an
/// `Integer`. Only a type the verifier enforces counts, which an interface is not.
fn declared_class(
    ctx: &Context,
    metadata: &ProgramMetadata,
    receiver: Value,
    owner: &str,
) -> Option<String> {
    let ty = receiver.get_type(ctx);
    let ty = ty.deref(ctx);
    let class = ty.downcast_ref::<JavaRefType>()?.descriptor();
    // Arrays run `Object`'s methods in the runtime, and have no entry here.
    metadata.get(class)?;
    (class != owner && verifier_trusts(metadata, class) && metadata.is_subtype(class, owner))
        .then(|| class.to_owned())
}

/// Follows at most 32 aliases, each an upcast or an unconditional single-predecessor argument.
/// Blocks with more than 32 arguments are left alone, bounding argument-index searches too.
fn receiver_origin(ctx: &Context, mut value: Value) -> Value {
    use brolga_frontend::java_dialect::{JavaBrOp, JavaUpcastOp};
    use pliron::value::DefiningEntity;
    for _ in 0..32 {
        match value.defining_entity() {
            DefiningEntity::Op(op) if Operation::is_op::<JavaUpcastOp>(op, ctx) => {
                value = op.deref(ctx).get_operand(0);
            }
            DefiningEntity::Block(block) => {
                if block.num_preds(ctx) != 1 || block.deref(ctx).get_num_arguments() > 32 {
                    break;
                }
                let pred = block.get_pred(ctx, 0);
                let Some(term) = pred.deref(ctx).get_terminator(ctx) else {
                    break;
                };
                if !Operation::is_op::<JavaBrOp>(term, ctx) {
                    break;
                }
                value = term.deref(ctx).get_operand(value.find_index(ctx));
            }
            _ => break,
        }
    }
    value
}

#[cfg(test)]
mod alias_tests {
    use super::*;
    use brolga_frontend::java_dialect::{JavaBrOp, JavaCondBrOp, JavaRefType};
    use pliron::{
        basic_block::BasicBlock,
        builtin::{
            op_interfaces::OneResultInterface,
            types::{FunctionType, IntegerType, Signedness},
        },
    };

    #[test]
    fn an_unconditional_argument_exposes_its_allocation() {
        let ctx = &mut Context::new();
        let reference = JavaRefType::get(ctx, "java/lang/Object".to_owned()).into();
        let ty = FunctionType::get(ctx, vec![], vec![]);
        let f = FuncOp::new(ctx, "f".try_into().unwrap(), ty);
        let entry = f.get_entry_block(ctx);
        let next = BasicBlock::new(ctx, None, vec![reference]);
        next.insert_at_back(f.get_region(ctx), ctx);
        let new = JavaNewOp::new(ctx, "java/lang/Object");
        new.get_operation().insert_at_back(entry, ctx);
        JavaBrOp::new(ctx, next, vec![new.get_result(ctx)])
            .get_operation()
            .insert_at_back(entry, ctx);
        assert_eq!(
            receiver_origin(ctx, next.deref(ctx).get_argument(0)),
            new.get_result(ctx)
        );
    }

    #[test]
    fn two_arguments_on_conditional_edges_do_not_expose_an_allocation() {
        let ctx = &mut Context::new();
        let reference = JavaRefType::get(ctx, "java/lang/Object".to_owned()).into();
        let int = IntegerType::get(ctx, 32, Signedness::Signed).into();
        let ty = FunctionType::get(ctx, vec![int], vec![]);
        let f = FuncOp::new(ctx, "f".try_into().unwrap(), ty);
        let entry = f.get_entry_block(ctx);
        let next = BasicBlock::new(ctx, None, vec![reference]);
        next.insert_at_back(f.get_region(ctx), ctx);
        let a = JavaNewOp::new(ctx, "java/lang/Object");
        let b = JavaNewOp::new(ctx, "java/lang/Object");
        a.get_operation().insert_at_back(entry, ctx);
        b.get_operation().insert_at_back(entry, ctx);
        let cond = entry.deref(ctx).get_argument(0);
        JavaCondBrOp::new(
            ctx,
            cond,
            next,
            vec![a.get_result(ctx)],
            next,
            vec![b.get_result(ctx)],
        )
        .get_operation()
        .insert_at_back(entry, ctx);
        let argument = next.deref(ctx).get_argument(0);
        assert_eq!(receiver_origin(ctx, argument), argument);
    }
}
