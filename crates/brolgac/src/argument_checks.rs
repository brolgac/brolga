//! Puts the tests of parameters that `[null-safety] runtime-checks` asks for into the IR, and
//! verifies that every one is still passed after optimization. Which parameters are tested is
//! the frontend's to say (`brolga_frontend::MethodArgumentChecks`).
//!
//! Each test is a `java.null_check` in a block of its own between the function's entry and its
//! body. So it comes before everything the method does, inside the lock of a `synchronized`
//! method, and outside every handler of the method.

use std::collections::BTreeMap;

use brolga_frontend::{
    BytecodeSite, LiftedProgram, MethodArgumentChecks, NullAction, NullMessage,
    java_dialect::{JavaBrOp, JavaNonnullFoldCheckOp, JavaNullCheckOp, JavaReturnOp},
};
use pliron::{
    basic_block::BasicBlock,
    builtin::{
        op_interfaces::{OneRegionInterface, SingleBlockRegionInterface, SymbolOpInterface},
        ops::{FuncOp, ModuleOp},
    },
    context::{Context, Ptr},
    linked_list::ContainsLinkedList,
    op::Op,
    operation::Operation,
};
use rustc_hash::FxHashMap;

use crate::opt::{domtree::DomTree, unwrap_upcast};

/// The bytecode offsets under which the tests of one method are recorded, one for each
/// parameter. A method's code is shorter (JVMS 4.7.3), so no instruction has one of them.
pub(crate) const FIRST_SITE: u32 = 1 << 16;

/// A function and the arguments it tests.
pub(crate) struct Inserted {
    symbol: String,
    arguments: Vec<usize>,
    /// Each test with the name or position that its exception carries.
    tests: Vec<(Ptr<Operation>, String)>,
}

/// The inserted tests, each with what its exception calls the argument.
pub(crate) fn tests(inserted: &[Inserted]) -> FxHashMap<Ptr<Operation>, &str> {
    inserted
        .iter()
        .flat_map(|function| &function.tests)
        .map(|(op, argument)| (*op, argument.as_str()))
        .collect()
}

fn functions(ctx: &Context, module: ModuleOp) -> FxHashMap<String, FuncOp> {
    module
        .get_body(ctx, 0)
        .deref(ctx)
        .iter(ctx)
        .filter_map(|op| Operation::get_op::<FuncOp>(op, ctx))
        .map(|f| (f.get_symbol_name(ctx).to_string(), f))
        .collect()
}

/// Inserts the tests of `plan`. `is_static` says whether a function's method is, by symbol.
pub(crate) fn insert(
    ctx: &mut Context,
    lifted: &mut LiftedProgram,
    plan: &BTreeMap<String, MethodArgumentChecks>,
    is_static: &dyn Fn(&str) -> bool,
) -> Vec<Inserted> {
    if plan.is_empty() {
        return Vec::new();
    }
    let functions = functions(ctx, lifted.module);
    let mut inserted = Vec::with_capacity(plan.len());
    for (symbol, method_checks) in plan {
        let func = *functions
            .get(symbol)
            .unwrap_or_else(|| panic!("the reached method `{symbol}` has a body"));
        let method = lifted
            .func_methods
            .get(symbol)
            .unwrap_or_else(|| panic!("`{symbol}` is a method's function"))
            .clone();
        let method = lifted.op_frames.chains.method_index(&method);

        let entry = func.get_entry_block(ctx);
        let into_body = entry
            .deref(ctx)
            .get_terminator(ctx)
            .expect("a lifted function's entry block branches to its body");
        assert!(
            Operation::is_op::<JavaBrOp>(into_body, ctx),
            "a lifted function's entry block ends in a branch"
        );
        let body = into_body.deref(ctx).get_successor(0);

        let block = BasicBlock::new(ctx, None, vec![]);
        block.insert_after(ctx, entry);
        let receiver = usize::from(!is_static(symbol));
        let mut arguments = Vec::with_capacity(method_checks.checks.len());
        let mut tests = Vec::with_capacity(method_checks.checks.len());
        for check in &method_checks.checks {
            let argument = receiver + check.parameter;
            arguments.push(argument);
            let value = entry.deref(ctx).get_argument(argument);
            let op = JavaNullCheckOp::new(ctx, value);
            op.set_checks_argument(ctx);
            op.get_operation().insert_at_back(block, ctx);
            tests.push((op.get_operation(), check.message.clone()));
            let offset = FIRST_SITE
                + u32::try_from(check.parameter).expect("a method has at most 255 parameters");
            let site = BytecodeSite {
                bytecode_offset: offset,
                line: method_checks.line,
            };
            lifted.op_locations.insert(op.get_operation(), site);
            let message = lifted.op_frames.chains.message_index(NullMessage {
                action: NullAction::Argument(check.message.clone()),
                source: None,
            });
            lifted
                .op_frames
                .null_messages
                .insert((method, offset), message);
        }
        let on = JavaBrOp::new(ctx, body, vec![]).get_operation();
        on.insert_at_back(block, ctx);
        if let Some(&site) = lifted.op_locations.get(&into_body) {
            lifted.op_locations.insert(on, site);
        }
        Operation::replace_successor(into_body, ctx, 0, block);
        inserted.push(Inserted {
            symbol: symbol.clone(),
            arguments,
            tests,
        });
    }
    inserted
}

/// Fails unless every return of each function that is left comes after a test of each argument
/// that was given one, or after the fold check that stands for a test proven to pass.
pub(crate) fn verify(ctx: &Context, module: ModuleOp, inserted: &[Inserted]) -> Result<(), String> {
    if inserted.is_empty() {
        return Ok(());
    }
    let functions = functions(ctx, module);
    for Inserted {
        symbol, arguments, ..
    } in inserted
    {
        let Some(&func) = functions.get(symbol) else {
            continue;
        };
        let entry = func.get_entry_block(ctx);
        let mut tests = Vec::new();
        let mut returns = Vec::new();
        for block in func.get_region(ctx).deref(ctx).iter(ctx) {
            for op in block.deref(ctx).iter(ctx) {
                if Operation::is_op::<JavaNullCheckOp>(op, ctx)
                    || Operation::is_op::<JavaNonnullFoldCheckOp>(op, ctx)
                {
                    tests.push((block, unwrap_upcast(ctx, op.deref(ctx).get_operand(0))));
                } else if Operation::is_op::<JavaReturnOp>(op, ctx) {
                    returns.push(block);
                }
            }
        }
        let dom = DomTree::build(ctx, func);
        for &argument in arguments {
            let value = entry.deref(ctx).get_argument(argument);
            let passed = |to| {
                tests.iter().any(|&(block, tested)| {
                    tested == value && (block == to || dom.dominates(block, to))
                })
            };
            if !returns.iter().all(|&r| passed(r)) {
                return Err(format!(
                    "`{symbol}` returns without the test of argument {argument}"
                ));
            }
        }
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use brolga_frontend::java_dialect::{JavaCondBrOp, JavaConstIntOp, JavaRefType};
    use pliron::{
        builtin::{op_interfaces::OneResultInterface, types::FunctionType},
        r#type::TypeHandle,
    };

    use super::*;

    #[test]
    fn a_return_that_a_test_does_not_come_before_is_refused() {
        // A function of one reference: a test on one branch, on both, and as a fold check.
        for (tests, holds) in [
            (&[][..], false),
            (&["left"][..], false),
            (&["left", "right"][..], true),
            (&["entry"][..], true),
            (&["fold"][..], true),
        ] {
            let ctx = &mut Context::new();
            let module = ModuleOp::new(ctx, "m".try_into().expect("an identifier"));
            let object: TypeHandle = JavaRefType::get(ctx, "java/lang/Object".to_owned()).into();
            let ty = FunctionType::get(ctx, vec![object], vec![]);
            let func = FuncOp::new(ctx, "f".try_into().expect("an identifier"), ty);
            module.append_operation(ctx, func.get_operation(), 0);
            let entry = func.get_entry_block(ctx);
            let value = entry.deref(ctx).get_argument(0);
            if tests.contains(&"entry") {
                JavaNullCheckOp::new(ctx, value)
                    .get_operation()
                    .insert_at_back(entry, ctx);
            }
            if tests.contains(&"fold") {
                JavaNonnullFoldCheckOp::new(ctx, value)
                    .get_operation()
                    .insert_at_back(entry, ctx);
            }
            let left = BasicBlock::new(ctx, None, vec![]);
            let right = BasicBlock::new(ctx, None, vec![]);
            let condition = JavaConstIntOp::new(ctx, 0);
            condition.get_operation().insert_at_back(entry, ctx);
            let condition = condition.get_result(ctx);
            JavaCondBrOp::new(ctx, condition, left, vec![], right, vec![])
                .get_operation()
                .insert_at_back(entry, ctx);
            for (name, block) in [("left", left), ("right", right)] {
                block.insert_at_back(func.get_region(ctx), ctx);
                if tests.contains(&name) {
                    JavaNullCheckOp::new(ctx, value)
                        .get_operation()
                        .insert_at_back(block, ctx);
                }
                JavaReturnOp::new(ctx, None)
                    .get_operation()
                    .insert_at_back(block, ctx);
            }
            let inserted = [Inserted {
                symbol: "f".to_owned(),
                arguments: vec![0],
                tests: Vec::new(),
            }];
            assert_eq!(verify(ctx, module, &inserted).is_ok(), holds, "{tests:?}");
        }
    }
}
