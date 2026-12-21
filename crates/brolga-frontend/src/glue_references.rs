//! References from a program class to the runtime glue package.
//!
//! The glue package exists only in this library, so a program that names one of its classes
//! runs here and stops on a JVM with `NoClassDefFoundError`. A class file refers to a class
//! through a `Class` constant, through the type names in a descriptor (a member reference, a
//! `MethodType`, or a declared field or method), or through a method handle or dynamic constant
//! that holds one of those. Each is a finding. Annotations, generic signatures and debug tables
//! do not make the JVM load a class, so they are not read.

use ristretto_classfile::{ClassFile, Constant};

use crate::{
    Finding, FindingKind, FindingLocation, FrontendError,
    frames::{RUNTIME_GLUE_PACKAGE, is_library_class},
};

/// The glue classes a program may name. `TestHooks` is a runtime entry that only the task
/// fixtures call, and each runs on a JVM against a class of the same name written for that run.
const NAMEABLE: &[&str] = &["brolga/internal/TestHooks"];

/// Whether `name` is a glue class that a program may not name.
fn is_reserved(name: &str) -> bool {
    name.starts_with(RUNTIME_GLUE_PACKAGE) && !NAMEABLE.contains(&name)
}

/// Refuses a program class that refers to a class of the glue package. A library class is let
/// through, and so is a class the compiler generates, which has a name in the glue package.
pub(crate) fn refuse_glue_references(cf: &ClassFile, class: &str) -> Result<(), FrontendError> {
    if is_library_class(class) {
        return Ok(());
    }
    let cp = &cf.constant_pool;
    let refuse = |target: String| {
        FrontendError::Unsupported(Box::new(Finding::unsupported(
            FindingKind::ReservedPackageReference {
                class: class.to_owned(),
                target,
            },
            FindingLocation {
                class: class.to_owned(),
                method_name: String::new(),
                method_descriptor: String::new(),
                bytecode_offset: None,
                line: None,
            },
        )))
    };
    for constant in cp.iter() {
        let target = match constant {
            Constant::Class(name) => in_class_name(&cp.try_get_utf8(*name)?.to_str_lossy()),
            Constant::NameAndType {
                descriptor_index, ..
            }
            | Constant::MethodType(descriptor_index) => {
                in_descriptor(&cp.try_get_utf8(*descriptor_index)?.to_str_lossy())
            }
            _ => None,
        };
        if let Some(target) = target {
            return Err(refuse(target));
        }
    }
    let members = cf
        .fields
        .iter()
        .map(|field| field.descriptor_index)
        .chain(cf.methods.iter().map(|method| method.descriptor_index));
    for descriptor in members {
        if let Some(target) = in_descriptor(&cp.try_get_utf8(descriptor)?.to_str_lossy()) {
            return Err(refuse(target));
        }
    }
    Ok(())
}

/// The glue class that a `Class` constant's name refers to, which for an array is the element's.
fn in_class_name(name: &str) -> Option<String> {
    if name.starts_with('[') {
        in_descriptor(name)
    } else {
        is_reserved(name).then(|| name.to_owned())
    }
}

/// The first glue class named in a field or method descriptor. A class name is the text between
/// an `L` and the next `;`, and no other character of a descriptor is an `L`.
fn in_descriptor(descriptor: &str) -> Option<String> {
    let mut rest = descriptor;
    while let Some(start) = rest.find('L') {
        let after = &rest[start + 1..];
        let end = after.find(';')?;
        let name = &after[..end];
        if is_reserved(name) {
            return Some(name.to_owned());
        }
        rest = &after[end + 1..];
    }
    None
}

#[cfg(test)]
mod tests {
    use super::*;

    const GLUE: &str = "brolga/internal/WaitQueue";

    #[test]
    fn a_descriptor_names_a_glue_class_in_any_position() {
        for descriptor in [
            "Lbrolga/internal/WaitQueue;",
            "(Lbrolga/internal/WaitQueue;)V",
            "(ILjava/lang/String;)Lbrolga/internal/WaitQueue;",
            "([[Lbrolga/internal/WaitQueue;J)V",
            "(Ljava/lang/String;Lbrolga/internal/WaitQueue;)V",
        ] {
            assert_eq!(
                in_descriptor(descriptor).as_deref(),
                Some(GLUE),
                "{descriptor}"
            );
        }
    }

    #[test]
    fn a_descriptor_without_a_glue_class_names_none() {
        for descriptor in [
            "I",
            "(JD)V",
            "(Ljava/lang/String;[I)Ljava/util/List;",
            "Lapp/brolga/internal/WaitQueue;",
            "Lbrolga/internalx/WaitQueue;",
            "Lbrolga/internal;",
        ] {
            assert_eq!(in_descriptor(descriptor), None, "{descriptor}");
        }
    }

    #[test]
    fn a_class_name_is_a_class_or_an_array_of_one() {
        assert_eq!(in_class_name(GLUE).as_deref(), Some(GLUE));
        assert_eq!(
            in_class_name("[[Lbrolga/internal/WaitQueue;").as_deref(),
            Some(GLUE)
        );
        assert_eq!(in_class_name("[I"), None);
        assert_eq!(in_class_name("java/lang/String"), None);
        assert_eq!(in_class_name("brolga/internalx/WaitQueue"), None);
    }

    #[test]
    fn the_test_entry_may_be_named() {
        let test_hooks = "brolga/internal/TestHooks";
        assert_eq!(in_class_name(test_hooks), None);
        assert_eq!(in_descriptor("(Lbrolga/internal/TestHooks;)V"), None);
        assert_eq!(
            in_descriptor("(Lbrolga/internal/TestHooks;Lbrolga/internal/WaitQueue;)V").as_deref(),
            Some(GLUE)
        );
    }
}
