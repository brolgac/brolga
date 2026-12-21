//! A program's collection that overrides `spliterator()` streams through it.
//!
//! `Collection.stream()` calls `__jrtStream()`, which the library's collections implement by
//! reading their elements directly. A class whose `spliterator()` resolves to a method of the
//! program gets the library's static `__jrtStream(Collection)` as its `__jrtStream()`.

use crate::{
    Finding, FindingKind, FindingLocation, FrontendError, MethodInfo, ProgramMetadata,
    hierarchy::Visibility, is_library_class, mangle_method_symbol,
};

const COLLECTION: &str = "java/util/Collection";
const STATIC_DESCRIPTOR: &str = "(Ljava/util/Collection;)Ljava/util/stream/Stream;";

pub const STREAM: &str = "__jrtStream";
pub const STREAM_DESCRIPTOR: &str = "()Ljava/util/stream/Stream;";
pub const SPLITERATOR: &str = "spliterator";
pub const SPLITERATOR_DESCRIPTOR: &str = "()Ljava/util/Spliterator;";

/// The function an overriding class's `__jrtStream()` entry names.
pub fn spliterator_stream_symbol() -> String {
    mangle_method_symbol(COLLECTION, STREAM, STATIC_DESCRIPTOR)
}

pub(crate) fn route(metadata: &mut ProgramMetadata) -> Result<(), FrontendError> {
    if metadata.get(COLLECTION).is_none() {
        return Ok(());
    }
    let mut overriding = Vec::new();
    let program = metadata.classes.iter().enumerate();
    for (index, class) in program.filter(|(_, c)| !is_library_class(&c.name)) {
        if class
            .methods
            .iter()
            .any(|m| m.name == STREAM && m.descriptor == STREAM_DESCRIPTOR)
        {
            return Err(reserved_name(&class.name));
        }
        // Selection finds the method a call runs, declared by the class, a superclass or an
        // interface's default.
        if !class.is_interface
            && metadata.is_subtype(&class.name, COLLECTION)
            && metadata
                .select_virtual(&class.name, SPLITERATOR, SPLITERATOR_DESCRIPTOR)
                .is_some_and(|m| {
                    m.method.visibility == Visibility::Public && !is_library_class(&m.declarer.name)
                })
        {
            overriding.push(index);
        }
    }
    let method =
        MethodInfo::virtual_java_helper(STREAM, STREAM_DESCRIPTOR, COLLECTION, STATIC_DESCRIPTOR);
    for index in overriding {
        metadata.classes[index].methods.push(method.clone());
    }
    Ok(())
}

fn reserved_name(class: &str) -> FrontendError {
    FrontendError::Unsupported(Box::new(Finding::unsupported(
        FindingKind::ReservedMethodName {
            class: class.to_owned(),
            method: STREAM.to_owned(),
        },
        FindingLocation {
            class: class.to_owned(),
            method_name: STREAM.to_owned(),
            method_descriptor: STREAM_DESCRIPTOR.to_owned(),
            bytecode_offset: None,
            line: None,
        },
    )))
}
