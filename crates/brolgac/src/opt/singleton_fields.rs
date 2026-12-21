//! Static fields that hold one object of a known class whenever code can read them.
//!
//! A static reference field `C.f` is a singleton field of class `C` when all of these hold:
//!
//! - The only `java.put_static` in the module that resolves to `C.f` sits in the entry block of
//!   `C`'s `<clinit>`.
//! - It stores the result of a `java.new C` in that block.
//! - Before the store the block holds only that `java.new`, an init guard of `C`, and the call
//!   of a constructor of `C` on the new object whose body is a single `java.return`.
//! - No class other than `C` in `C`'s initialization closure has a `<clinit>`.
//! - The runtime does not write the field (`SYSTEM_STREAM_FIELDS`).
//!
//! Initializing `C` runs no other initializer before `C`'s own, and that initializer runs no
//! code before the store. So the store happens before any code can read the field, and every
//! read outside the initializer waits for `C` to be initialized. If the `java.new` throws, `C`
//! is erroneous and every later read throws `NoClassDefFoundError`. A read therefore never sees
//! null, and it sees an object whose class is exactly `C`.
//!
//! The compiler gives each lambda class that captures nothing such a field. A binary built with
//! `--trap-proofs` checks each read the null-check pass marks.

use rustc_hash::{FxHashMap, FxHashSet};

use brolga_frontend::{
    ProgramMetadata,
    java_dialect::{
        JavaGetStaticOp, JavaInitClassOp, JavaInvokeSpecialOp, JavaNewOp, JavaPutStaticOp,
        JavaReturnOp,
    },
    mangle_field_symbol,
};
use pliron::{
    builtin::{
        op_interfaces::{OneRegionInterface, OneResultInterface},
        ops::FuncOp,
    },
    context::{Context, Ptr},
    linked_list::ContainsLinkedList,
    operation::Operation,
};

use crate::lowering::SYSTEM_STREAM_FIELDS;

/// The singleton fields of a module, by the symbol of the field's global, with the class of the
/// object each holds.
#[derive(Debug, Clone, Default)]
pub struct SingletonFields {
    classes: FxHashMap<String, String>,
    /// The names of those fields, which rule out most accesses before resolution.
    names: FxHashSet<String>,
}

impl SingletonFields {
    /// The singleton fields of the module whose functions `funcs` holds by symbol.
    pub fn of(
        ctx: &Context,
        funcs: &FxHashMap<String, FuncOp>,
        metadata: &ProgramMetadata,
    ) -> Self {
        let mut candidates: FxHashMap<String, (String, Ptr<Operation>)> = FxHashMap::default();
        let mut names: FxHashSet<String> = FxHashSet::default();
        for class in &metadata.classes {
            let Some(clinit) = class.clinit_symbol.as_deref() else {
                continue;
            };
            let Some(&func) = funcs.get(clinit) else {
                continue;
            };
            let Some((field, store)) = first_store(ctx, metadata, funcs, &class.name, func) else {
                continue;
            };
            let others_initialize = metadata.init_closure(&class.name).into_iter().any(|c| {
                c != class.name && metadata.get(c).is_some_and(|i| i.clinit_symbol.is_some())
            });
            if !others_initialize {
                let put = Operation::get_op::<JavaPutStaticOp>(store, ctx)
                    .expect("the store is a put_static");
                names.insert(put.name(ctx));
                candidates.insert(field, (class.name.clone(), store));
            }
        }
        if candidates.is_empty() {
            return Self::default();
        }

        // Any other store to a candidate disqualifies it.
        for &func in funcs.values() {
            for bb in func.get_region(ctx).deref(ctx).iter(ctx) {
                for op in bb.deref(ctx).iter(ctx) {
                    let Some(put) = Operation::get_op::<JavaPutStaticOp>(op, ctx) else {
                        continue;
                    };
                    let name = put.name(ctx);
                    if !names.contains(&name) {
                        continue;
                    }
                    let Some(field) =
                        metadata.resolve_field(&put.owner(ctx), &name, &put.descriptor(ctx))
                    else {
                        continue;
                    };
                    if !field.is_static {
                        continue;
                    }
                    let sym = field.static_symbol();
                    if candidates.get(&sym).is_some_and(|&(_, store)| store != op) {
                        candidates.remove(&sym);
                    }
                }
            }
        }
        Self {
            classes: candidates
                .into_iter()
                .map(|(field, (class, _))| (field, class))
                .collect(),
            names,
        }
    }

    /// The exact class of the object `get` reads, when it reads a singleton field.
    pub fn class_of(
        &self,
        ctx: &Context,
        metadata: &ProgramMetadata,
        get: JavaGetStaticOp,
    ) -> Option<&str> {
        let name = get.name(ctx);
        if !self.names.contains(&name) {
            return None;
        }
        let field = metadata.resolve_field(&get.owner(ctx), &name, &get.descriptor(ctx))?;
        if !field.is_static {
            return None;
        }
        self.classes.get(&field.static_symbol()).map(String::as_str)
    }

    /// Treats `field` as a singleton field of `class` without proof, as a wrong analysis would.
    pub(crate) fn assume(&mut self, field: &str, name: &str, class: &str) {
        self.classes.insert(field.to_owned(), class.to_owned());
        self.names.insert(name.to_owned());
    }

    pub fn len(&self) -> usize {
        self.classes.len()
    }

    pub fn is_empty(&self) -> bool {
        self.classes.is_empty()
    }
}

/// The field symbol and the op of the store that `class`'s `<clinit>` `func` begins with, when
/// it has the shape the module documentation describes.
fn first_store(
    ctx: &Context,
    metadata: &ProgramMetadata,
    funcs: &FxHashMap<String, FuncOp>,
    class: &str,
    func: FuncOp,
) -> Option<(String, Ptr<Operation>)> {
    let entry = func.get_region(ctx).deref(ctx).get_head()?;
    let mut new_obj = None;
    let mut constructed = false;
    for op in entry.deref(ctx).iter(ctx) {
        if let Some(guard) = Operation::get_op::<JavaInitClassOp>(op, ctx) {
            if guard.class_name(ctx) != class {
                return None;
            }
        } else if let Some(new) = Operation::get_op::<JavaNewOp>(op, ctx) {
            if new_obj.is_some() || new.class_name(ctx) != class {
                return None;
            }
            new_obj = Some(new.get_result(ctx));
        } else if let Some(init) = Operation::get_op::<JavaInvokeSpecialOp>(op, ctx) {
            let receiver = op.deref(ctx).get_operand(0);
            if constructed
                || new_obj != Some(receiver)
                || init.name(ctx) != "<init>"
                || init.owner(ctx) != class
                || !empty_constructor(ctx, metadata, funcs, class, &init.descriptor(ctx))
            {
                return None;
            }
            constructed = true;
        } else {
            // Any other op ends the shape.
            let put = Operation::get_op::<JavaPutStaticOp>(op, ctx)?;
            let value = op.deref(ctx).get_operand(0);
            if !constructed || new_obj != Some(value) {
                return None;
            }
            let field =
                metadata.resolve_field(&put.owner(ctx), &put.name(ctx), &put.descriptor(ctx))?;
            if !field.is_static || field.declarer.name != class {
                return None;
            }
            let runtime_written = class == "java/lang/System"
                && SYSTEM_STREAM_FIELDS
                    .iter()
                    .any(|&(n, d)| n == field.field.name && d == field.field.descriptor);
            if runtime_written {
                return None;
            }
            return Some((
                mangle_field_symbol(class, &field.field.name, &field.field.descriptor),
                op,
            ));
        }
    }
    None
}

/// Whether the constructor `class.<init>descriptor` has a body of one `java.return`.
fn empty_constructor(
    ctx: &Context,
    metadata: &ProgramMetadata,
    funcs: &FxHashMap<String, FuncOp>,
    class: &str,
    descriptor: &str,
) -> bool {
    let Some(target) = metadata.special_call_target(class, "<init>", descriptor) else {
        return false;
    };
    let Some(&func) = funcs.get(&target.method.symbol) else {
        return false;
    };
    let region = func.get_region(ctx).deref(ctx);
    let mut blocks = region.iter(ctx);
    let (Some(entry), None) = (blocks.next(), blocks.next()) else {
        return false;
    };
    let mut ops = entry.deref(ctx).iter(ctx);
    matches!(
        (ops.next(), ops.next()),
        (Some(op), None) if Operation::is_op::<JavaReturnOp>(op, ctx)
    )
}
