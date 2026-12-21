//! The enum shape that pattern switch labels rely on, checked on an enum class's bytecode.
//!
//! A `java.enum_label` reads its constant's field once the enum's constant table exists. The
//! table is a clone of the array `values()` returns, so it exists only after `<clinit>` stored
//! that array. javac stores every constant before the array, so the field then holds its
//! constant. An enum is accepted only when its bytecode shows that order:
//! - `values()` is static, returns a clone of one static array field of the class, and does
//!   nothing else. It can then fail only with `NullPointerException` before the array is
//!   stored, or by running out of heap or stack.
//! - `<clinit>` stores that field once, and every `ACC_ENUM` static field once before it, on
//!   every path. No branch or exception handler enters the code between a constant's store and
//!   the array's store from outside it.
//!
//! A store in `<clinit>` that names another class may still reach one of these fields, when that
//! class is a subclass of the enum. One class file cannot tell, so such stores are returned for
//! the label to resolve against the hierarchy.
//!
//! Only `<clinit>` is read. A store to one of these final fields from another method throws
//! `IllegalAccessError` on the JVM (JVMS `putstatic`), which the compiler does not model for any
//! field. A label then reads what the field holds, as a guarded `getstatic` does.

use ristretto_classfile::{
    ClassFile, ConstantPool, FieldAccessFlags, Method, MethodAccessFlags,
    attributes::{Attribute, ExceptionTableEntry, Instruction},
};

use crate::finding::{CodeOffsets, EnumLabelDefect};

/// A `putstatic` that names a class other than the enum, with the name and descriptor of the
/// enum's array field or of one of its constants.
#[derive(Debug, Clone, PartialEq)]
pub struct StoreElsewhere {
    pub owner: String,
    pub name: String,
    pub descriptor: String,
}

/// Checks that the enum `class`, parsed as `cf`, has the shape label matching relies on. The
/// shape holds only if none of the returned stores reaches a field of `class`.
pub fn check(cf: &ClassFile<'_>, class: &str) -> Result<Vec<StoreElsewhere>, EnumLabelDefect> {
    let cp = &cf.constant_pool;
    let array = format!("[L{class};");
    let values = method(cf, "values", &format!("()[L{class};"))
        .filter(|m| m.access_flags.contains(MethodAccessFlags::STATIC))
        .ok_or(EnumLabelDefect::NoStaticValues)?;
    let (code, _) = code_of(values).ok_or(EnumLabelDefect::ValuesNotClone)?;
    let array_field =
        cloned_field(cf, code, class, &array).ok_or(EnumLabelDefect::ValuesNotClone)?;
    let clinit = method(cf, "<clinit>", "()V")
        .filter(|m| m.access_flags.contains(MethodAccessFlags::STATIC))
        .ok_or(EnumLabelDefect::ArrayNotStoredOnce)?;
    let (code, handlers) = code_of(clinit).ok_or(EnumLabelDefect::ArrayNotStoredOnce)?;
    let constants: Vec<(String, String)> = cf
        .fields
        .iter()
        .filter(|f| {
            f.access_flags
                .contains(FieldAccessFlags::STATIC | FieldAccessFlags::ENUM)
        })
        .map(|f| {
            let name = cp.try_get_utf8(f.name_index).map(|s| s.to_rust_string());
            let desc = cp
                .try_get_utf8(f.descriptor_index)
                .map(|s| s.to_rust_string());
            name.and_then(|n| desc.map(|d| (n, d)))
        })
        .collect::<Result<_, _>>()
        .map_err(|_| EnumLabelDefect::UnreadableCode)?;
    initializer_order(
        cp,
        class,
        code,
        handlers,
        (&array_field, &array),
        &constants,
    )
}

/// The static field of `class` that `code`, the body of `values()`, returns a clone of: exactly
/// `getstatic`, `clone`, `checkcast` to `array`, `areturn`, as javac writes it.
fn cloned_field(
    cf: &ClassFile<'_>,
    code: &[Instruction],
    class: &str,
    array: &str,
) -> Option<String> {
    let cp = &cf.constant_pool;
    let [
        Instruction::Getstatic(field),
        Instruction::Invokevirtual(clone),
        Instruction::Checkcast(cast),
        Instruction::Areturn,
    ] = code
    else {
        return None;
    };
    let (owner, name, descriptor) = member_ref(cp, cp.try_get_field_ref(*field).ok()?)?;
    let (clone_owner, clone_name, clone_descriptor) =
        member_ref(cp, cp.try_get_method_ref(*clone).ok()?)?;
    let cast = cp.try_get_class(*cast).ok()?.to_rust_string();
    let declared = cf.fields.iter().any(|f| {
        f.access_flags.contains(FieldAccessFlags::STATIC)
            && cp
                .try_get_utf8(f.name_index)
                .is_ok_and(|n| n.to_rust_string() == name)
            && cp
                .try_get_utf8(f.descriptor_index)
                .is_ok_and(|d| d.to_rust_string() == array)
    });
    let canonical = owner == class
        && descriptor == array
        && declared
        && clone_owner == array
        && clone_name == "clone"
        && clone_descriptor == "()Ljava/lang/Object;"
        && cast == array;
    canonical.then_some(name)
}

/// Checks that `code`, the body of `<clinit>` of `class`, stores the array field `(name, descriptor)` once,
/// and each of `constants` once before it on every path.
///
/// A path from the entry to the array's store crosses each constant's store unless an edge
/// lands between the two stores from outside that stretch, so no such edge may exist. Only a
/// store naming `class` counts, and the others with a matching name and descriptor are returned.
fn initializer_order(
    cp: &ConstantPool<'_>,
    class: &str,
    code: &[Instruction],
    handlers: &[ExceptionTableEntry],
    (array_name, array_descriptor): (&str, &str),
    constants: &[(String, String)],
) -> Result<Vec<StoreElsewhere>, EnumLabelDefect> {
    let offsets = CodeOffsets::new(code);
    let mut array_stores = Vec::new();
    let mut constant_stores: Vec<Vec<usize>> = vec![Vec::new(); constants.len()];
    let mut edges = Vec::new();
    let mut elsewhere = Vec::new();
    for (i, instruction) in code.iter().enumerate() {
        match instruction {
            Instruction::Jsr(_)
            | Instruction::Jsr_w(_)
            | Instruction::Ret(_)
            | Instruction::Ret_w(_) => return Err(EnumLabelDefect::UnreadableCode),
            Instruction::Putstatic(field) => {
                let (owner, name, descriptor) = cp
                    .try_get_field_ref(*field)
                    .ok()
                    .and_then(|r| member_ref(cp, r))
                    .ok_or(EnumLabelDefect::UnreadableCode)?;
                let array = name == array_name && descriptor == array_descriptor;
                let constant = constants
                    .iter()
                    .position(|(n, d)| *n == name && *d == descriptor);
                if owner != class {
                    if array || constant.is_some() {
                        elsewhere.push(StoreElsewhere {
                            owner,
                            name,
                            descriptor,
                        });
                    }
                } else {
                    if array {
                        array_stores.push(i);
                    }
                    if let Some(k) = constant {
                        constant_stores[k].push(i);
                    }
                }
            }
            _ => {}
        }
        for displacement in instruction.branch_offsets() {
            let target = offsets
                .branch_target(i, displacement)
                .map_err(|_| EnumLabelDefect::UnreadableCode)?;
            edges.push((i, target));
        }
    }
    let [array_at] = array_stores[..] else {
        return Err(EnumLabelDefect::ArrayNotStoredOnce);
    };
    let index = |offset: u16| {
        offsets
            .index_at(i64::from(offset))
            .map_err(|_| EnumLabelDefect::UnreadableCode)
    };
    let mut ranges = Vec::with_capacity(handlers.len());
    for handler in handlers {
        // A range may end at the code's length, which has no instruction.
        let end = if usize::from(handler.range_pc.end) == byte_len(code) {
            code.len()
        } else {
            index(handler.range_pc.end)?
        };
        ranges.push((
            index(handler.range_pc.start)?,
            end,
            index(handler.handler_pc)?,
        ));
    }
    for stores in &constant_stores {
        let [at] = stores[..] else {
            return Err(EnumLabelDefect::ConstantAfterArray);
        };
        let lands_between = |target: usize| target > at && target <= array_at;
        let from_outside_branch = edges
            .iter()
            .any(|&(source, target)| lands_between(target) && !(at..=array_at).contains(&source));
        let from_outside_handler = ranges.iter().any(|&(start, end, handler)| {
            lands_between(handler) && (start < at || end > array_at + 1)
        });
        if at > array_at || from_outside_branch || from_outside_handler {
            return Err(EnumLabelDefect::ConstantAfterArray);
        }
    }
    Ok(elsewhere)
}

fn byte_len(code: &[Instruction]) -> usize {
    Instruction::with_offsets(code)
        .last()
        .map_or(0, |(start, last)| start + last.byte_len(start))
}

fn method<'c>(cf: &'c ClassFile<'_>, name: &str, descriptor: &str) -> Option<&'c Method> {
    let cp = &cf.constant_pool;
    cf.methods.iter().find(|m| {
        cp.try_get_utf8(m.name_index)
            .is_ok_and(|n| n.to_rust_string() == name)
            && cp
                .try_get_utf8(m.descriptor_index)
                .is_ok_and(|d| d.to_rust_string() == descriptor)
    })
}

fn code_of(method: &Method) -> Option<(&[Instruction], &[ExceptionTableEntry])> {
    method.attributes.iter().find_map(|a| match a {
        Attribute::Code {
            code,
            exception_table,
            ..
        } => Some((code.as_slice(), exception_table.as_slice())),
        _ => None,
    })
}

/// The owner, name and descriptor of a field or method reference's `(class, name_and_type)`.
fn member_ref(
    cp: &ConstantPool<'_>,
    (class, nat): (&u16, &u16),
) -> Option<(String, String, String)> {
    let owner = cp.try_get_class(*class).ok()?.to_rust_string();
    let (name, descriptor) = cp.try_get_name_and_type(*nat).ok()?;
    Some((
        owner,
        cp.try_get_utf8(*name).ok()?.to_rust_string(),
        cp.try_get_utf8(*descriptor).ok()?.to_rust_string(),
    ))
}

#[cfg(test)]
mod tests {
    use super::*;

    const ARRAY: (&str, &str) = ("$VALUES", "[LE;");

    /// A pool with `putstatic` targets for constants `A`, `B` and the array, at the returned
    /// indices.
    fn pool() -> (ConstantPool<'static>, [u16; 3]) {
        let mut cp = ConstantPool::default();
        let class = cp.add_class("E").expect("pool");
        let a = cp.add_field_ref(class, "A", "LE;").expect("pool");
        let b = cp.add_field_ref(class, "B", "LE;").expect("pool");
        let values = cp.add_field_ref(class, ARRAY.0, ARRAY.1).expect("pool");
        (cp, [a, b, values])
    }

    fn constants() -> Vec<(String, String)> {
        vec![("A".into(), "LE;".into()), ("B".into(), "LE;".into())]
    }

    fn order(
        code: &[Instruction],
        handlers: &[ExceptionTableEntry],
    ) -> Result<(), EnumLabelDefect> {
        let (cp, _) = pool();
        initializer_order(&cp, "E", code, handlers, ARRAY, &constants())
            .map(|elsewhere| assert!(elsewhere.is_empty()))
    }

    #[test]
    fn a_store_naming_another_class_is_returned_and_not_counted() {
        let (mut cp, [a, b, values]) = pool();
        let other = cp.add_class("Cache").expect("pool");
        let cached = cp.add_field_ref(other, "A", "LE;").expect("pool");
        let code = [
            Instruction::Aconst_null,
            Instruction::Putstatic(a),
            Instruction::Aconst_null,
            Instruction::Putstatic(b),
            Instruction::Aconst_null,
            Instruction::Putstatic(values),
            Instruction::Aconst_null,
            Instruction::Putstatic(cached),
            Instruction::Return,
        ];
        let elsewhere =
            initializer_order(&cp, "E", &code, &[], ARRAY, &constants()).expect("shape");
        let owners: Vec<&str> = elsewhere.iter().map(|s| s.owner.as_str()).collect();
        assert_eq!(owners, ["Cache"]);
    }

    #[test]
    fn javac_order_is_accepted() {
        let [a, b, values] = pool().1;
        let code = [
            Instruction::Aconst_null,
            Instruction::Putstatic(a),
            Instruction::Aconst_null,
            Instruction::Putstatic(b),
            Instruction::Aconst_null,
            Instruction::Putstatic(values),
            Instruction::Return,
        ];
        assert_eq!(order(&code, &[]), Ok(()));
    }

    #[test]
    fn array_before_a_constant_is_refused() {
        let [a, b, values] = pool().1;
        let code = [
            Instruction::Aconst_null,
            Instruction::Putstatic(a),
            Instruction::Aconst_null,
            Instruction::Putstatic(values),
            Instruction::Aconst_null,
            Instruction::Putstatic(b),
            Instruction::Return,
        ];
        assert_eq!(order(&code, &[]), Err(EnumLabelDefect::ConstantAfterArray));
    }

    #[test]
    fn a_constant_stored_twice_or_never_is_refused() {
        let [a, _, values] = pool().1;
        let twice = [
            Instruction::Aconst_null,
            Instruction::Putstatic(a),
            Instruction::Aconst_null,
            Instruction::Putstatic(a),
            Instruction::Aconst_null,
            Instruction::Putstatic(values),
            Instruction::Return,
        ];
        assert_eq!(order(&twice, &[]), Err(EnumLabelDefect::ConstantAfterArray));
    }

    #[test]
    fn the_array_stored_twice_is_refused() {
        let [a, b, values] = pool().1;
        let code = [
            Instruction::Aconst_null,
            Instruction::Putstatic(a),
            Instruction::Aconst_null,
            Instruction::Putstatic(b),
            Instruction::Aconst_null,
            Instruction::Putstatic(values),
            Instruction::Aconst_null,
            Instruction::Putstatic(values),
            Instruction::Return,
        ];
        assert_eq!(order(&code, &[]), Err(EnumLabelDefect::ArrayNotStoredOnce));
    }

    /// Byte offsets: 0 aconst_null, 1 putstatic A, 4 goto, 7 aconst_null, 8 putstatic B,
    /// 11 aconst_null, 12 putstatic array, 15 return.
    #[test]
    fn a_branch_over_a_constant_store_is_refused() {
        let [a, b, values] = pool().1;
        let skip_b = [
            Instruction::Aconst_null,
            Instruction::Putstatic(a),
            Instruction::Goto(7),
            Instruction::Aconst_null,
            Instruction::Putstatic(b),
            Instruction::Aconst_null,
            Instruction::Putstatic(values),
            Instruction::Return,
        ];
        assert_eq!(
            order(&skip_b, &[]),
            Err(EnumLabelDefect::ConstantAfterArray)
        );
    }

    /// A ternary in a constant's arguments branches within the code before that constant's
    /// store, as javac writes it. Byte offsets: 0 iconst_0, 1 ifeq +7 (8), 4 aconst_null,
    /// 5 goto +4 (9), 8 aconst_null, 9 putstatic A, 12 aconst_null, 13 putstatic B,
    /// 16 aconst_null, 17 putstatic array, 20 return.
    #[test]
    fn branches_before_a_store_are_accepted() {
        let [a, b, values] = pool().1;
        let code = [
            Instruction::Iconst_0,
            Instruction::Ifeq(7),
            Instruction::Aconst_null,
            Instruction::Goto(4),
            Instruction::Aconst_null,
            Instruction::Putstatic(a),
            Instruction::Aconst_null,
            Instruction::Putstatic(b),
            Instruction::Aconst_null,
            Instruction::Putstatic(values),
            Instruction::Return,
        ];
        assert_eq!(order(&code, &[]), Ok(()));
    }

    /// A handler covering A's store lands after it and before the array's store, so the array
    /// can be stored when A's store threw. Byte offsets: 0 aconst_null, 1 putstatic A,
    /// 4 aconst_null, 5 putstatic B, 8 aconst_null, 9 putstatic array, 12 return.
    #[test]
    fn a_handler_entering_past_a_store_is_refused() {
        let [a, b, values] = pool().1;
        let code = [
            Instruction::Aconst_null,
            Instruction::Putstatic(a),
            Instruction::Aconst_null,
            Instruction::Putstatic(b),
            Instruction::Aconst_null,
            Instruction::Putstatic(values),
            Instruction::Return,
        ];
        let handler = ExceptionTableEntry {
            range_pc: 0..4,
            handler_pc: 8,
            catch_type: 0,
        };
        assert_eq!(
            order(&code, &[handler]),
            Err(EnumLabelDefect::ConstantAfterArray)
        );
    }

    #[test]
    fn a_subroutine_is_refused() {
        let [a, b, values] = pool().1;
        let code = [
            Instruction::Aconst_null,
            Instruction::Putstatic(a),
            Instruction::Aconst_null,
            Instruction::Putstatic(b),
            Instruction::Aconst_null,
            Instruction::Putstatic(values),
            Instruction::Ret(0),
        ];
        assert_eq!(order(&code, &[]), Err(EnumLabelDefect::UnreadableCode));
    }
}
