//! Verifies that no interface call runs on an unchecked receiver.
//!
//! The JVM's verifier lets any object through where an interface is declared, so every
//! `java.invoke_interface`, and every `java.invoke_special` that records an interface, must come
//! after a `java.check_receiver` of the same value for that interface, or the
//! `java.cast_proof_check` left where one was proven.

use brolga_frontend::java_dialect::{
    JavaCastProofCheckOp, JavaCheckExceptionOp, JavaCheckReceiverOp, JavaInvokeInterfaceOp,
    JavaInvokeSpecialOp,
};
use pliron::{
    basic_block::BasicBlock,
    builtin::{
        op_interfaces::{OneRegionInterface, SymbolOpInterface},
        ops::FuncOp,
    },
    context::{Context, Ptr},
    linked_list::{ContainsLinkedList, LinkedList},
    operation::Operation,
    value::Value,
};
use rustc_hash::FxHashMap;

use crate::opt::{domtree::DomTree, unwrap_upcast};

/// Where a receiver is known to have passed: from index `from` of `block` on, and in every block
/// `block` dominates.
struct Passed {
    block: Ptr<BasicBlock>,
    from: usize,
}

pub(super) fn verify(ctx: &Context, func: FuncOp) -> Result<(), String> {
    let mut passed: FxHashMap<(Value, String), Vec<Passed>> = FxHashMap::default();
    let mut calls = Vec::new();
    for block in func.get_region(ctx).deref(ctx).iter(ctx) {
        for (index, op) in block.deref(ctx).iter(ctx).enumerate() {
            let receiver = || unwrap_upcast(ctx, op.deref(ctx).get_operand(0));
            let interface = if let Some(check) = Operation::get_op::<JavaCheckReceiverOp>(op, ctx) {
                Some(check.interface(ctx))
            } else {
                Operation::get_op::<JavaCastProofCheckOp>(op, ctx).map(|c| c.target(ctx))
            };
            if let Some(interface) = interface {
                // A covered check can throw, so it holds only where it returns normally.
                let covering = op
                    .deref(ctx)
                    .get_next()
                    .filter(|&n| Operation::is_op::<JavaCheckExceptionOp>(n, ctx));
                let place = match covering {
                    Some(check) => Passed {
                        block: check.deref(ctx).get_successor(0),
                        from: 0,
                    },
                    None => Passed {
                        block,
                        from: index + 1,
                    },
                };
                passed
                    .entry((receiver(), interface))
                    .or_default()
                    .push(place);
            } else if let Some(call) = Operation::get_op::<JavaInvokeInterfaceOp>(op, ctx) {
                calls.push((block, index, receiver(), call.owner(ctx)));
            } else if let Some(call) = Operation::get_op::<JavaInvokeSpecialOp>(op, ctx)
                && let Some(interface) = call.receiver_interface(ctx)
            {
                calls.push((block, index, receiver(), interface));
            }
        }
    }
    if calls.is_empty() {
        return Ok(());
    }
    let dom = DomTree::build(ctx, func);
    for (block, index, receiver, interface) in calls {
        let key = (receiver, interface);
        let checked = passed.get(&key).is_some_and(|places| {
            places.iter().any(|p| {
                if p.block == block {
                    index >= p.from
                } else {
                    dom.dominates(p.block, block)
                }
            })
        });
        if !checked {
            return Err(format!(
                "`{}` calls a method of `{}` on a receiver no check has passed",
                func.get_symbol_name(ctx),
                key.1
            ));
        }
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use brolga_frontend::java_dialect::{
        JavaInvokeInterfaceOp, JavaRefType, JavaReturnOp, ReceiverRule,
    };
    use pliron::{
        builtin::{op_interfaces::SingleBlockRegionInterface, ops::ModuleOp, types::FunctionType},
        op::Op,
        r#type::TypeHandle,
    };

    use super::*;
    use crate::opt::check_exception::{Pass, verify_after};

    /// A function `f(I)` holding the ops `body` makes for its parameter, then a return.
    fn function(
        ctx: &mut Context,
        body: impl FnOnce(&mut Context, Value) -> Vec<Ptr<Operation>>,
    ) -> FuncOp {
        let module = ModuleOp::new(ctx, "m".try_into().unwrap());
        let iface: TypeHandle = JavaRefType::get(ctx, "I".to_owned()).into();
        let fty = FunctionType::get(ctx, vec![iface], vec![]);
        let func = FuncOp::new(ctx, "f".try_into().unwrap(), fty);
        let entry = func.get_entry_block(ctx);
        let receiver = entry.deref(ctx).get_argument(0);
        for op in body(ctx, receiver) {
            op.insert_at_back(entry, ctx);
        }
        JavaReturnOp::new(ctx, None)
            .get_operation()
            .insert_at_back(entry, ctx);
        module.append_operation(ctx, func.get_operation(), 0);
        func
    }

    fn call(ctx: &mut Context, receiver: Value) -> Ptr<Operation> {
        JavaInvokeInterfaceOp::new(ctx, "I", "m", "()V", vec![receiver], None).get_operation()
    }

    fn check(ctx: &mut Context, receiver: Value, interface: &str) -> Ptr<Operation> {
        JavaCheckReceiverOp::new(ctx, receiver, interface, ReceiverRule::InterfaceCall)
            .get_operation()
    }

    /// The `invokespecial` that devirtualization leaves for an interface call.
    fn direct_call(ctx: &mut Context, receiver: Value) -> Ptr<Operation> {
        let call = JavaInvokeSpecialOp::new(ctx, "C", "m", "()V", vec![receiver], None);
        call.set_receiver_interface(ctx, "I".to_owned());
        call.get_operation()
    }

    #[test]
    fn a_devirtualized_call_without_a_check_fails() {
        let ctx = &mut Context::new();
        let func = function(ctx, |ctx, recv| vec![direct_call(ctx, recv)]);
        let err = verify(ctx, func).unwrap_err();
        assert!(err.contains("no check has passed"), "{err}");
    }

    #[test]
    fn a_devirtualized_call_after_its_check_or_proof_passes() {
        let ctx = &mut Context::new();
        let checked = function(ctx, |ctx, recv| {
            vec![check(ctx, recv, "I"), direct_call(ctx, recv)]
        });
        verify(ctx, checked).unwrap();
        let proven = function(ctx, |ctx, recv| {
            let proof = JavaCastProofCheckOp::new(ctx, recv, "I").get_operation();
            vec![proof, direct_call(ctx, recv)]
        });
        verify(ctx, proven).unwrap();
    }

    #[test]
    fn a_check_for_another_interface_or_after_the_call_does_not_count() {
        let ctx = &mut Context::new();
        let other = function(ctx, |ctx, recv| {
            vec![check(ctx, recv, "J"), call(ctx, recv)]
        });
        verify(ctx, other).unwrap_err();
        let late = function(ctx, |ctx, recv| {
            vec![call(ctx, recv), check(ctx, recv, "I")]
        });
        verify(ctx, late).unwrap_err();
    }

    #[test]
    fn verification_after_a_pass_includes_the_receiver_check() {
        let ctx = &mut Context::new();
        let func = function(ctx, |ctx, recv| vec![direct_call(ctx, recv)]);
        let module = func
            .get_operation()
            .deref(ctx)
            .get_parent_op(ctx)
            .and_then(|op| Operation::get_op::<ModuleOp>(op, ctx))
            .expect("the function sits in its module");
        let err = verify_after(ctx, module, Pass::Devirtualize)
            .unwrap_err()
            .to_string();
        assert!(err.contains("no check has passed"), "{err}");
    }
}
