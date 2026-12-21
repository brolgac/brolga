//! What the runtime writes into Java objects and static fields outside compiled code, and the
//! classes whose objects it creates without running a constructor. The compiler reads these
//! lists and holds no copy: its layout checks them, and the null-check pass proves no fact about a
//! field or class they name. Debug builds assert that every such write and allocation in the
//! runtime is listed, so a new one cannot make a proof wrong unnoticed. What is checked:
//!
//! - A field write goes through [`write_field`], which asserts that a listed field of the
//!   object's class or a superclass sits at the offset and has the written type's size.
//! - The class of an object the runtime allocates on its own is a `RuntimeClassMetas` slot, and
//!   a test requires [`RUNTIME_CLASSES`] to name every slot. The one allocation whose class
//!   arrives as an argument, an exception thrown by [`crate::throw_vm_error`], is asserted by
//!   [`debug_assert_runtime_class`].
//!
//! Allocations a Java program asks for (`new`, array creation, `Array.newInstance`) take their
//! class from the program. `jrt_object_clone` copies every field of an object whose constructor
//! has run, so the copy holds only values that object already held.

use std::{mem::offset_of, slice};

use crate::gc::{
    ClassMeta, JrtObjectHeader, RuntimeClassMetas, THROWABLE_BACKTRACE_OFFSET,
    THROWABLE_CAUSE_OFFSET, THROWABLE_CAUSE_SET_OFFSET, THROWABLE_DETAIL_MSG_OFFSET,
    THROWABLE_STACK_TRACE_DISABLED_OFFSET, THROWABLE_STACK_TRACE_OFFSET,
    THROWABLE_SUPPRESSED_OFFSET, THROWABLE_SUPPRESSION_DISABLED_OFFSET, runtime_class_meta,
};

/// The types whose objects the runtime creates, each with the `RuntimeClassMetas` field that
/// holds its `ClassMeta`, and `Cloneable`, which `Object.clone()` tests for.
pub const RUNTIME_CLASSES: &[(&str, usize)] = &[
    ("java/lang/String", offset_of!(RuntimeClassMetas, string)),
    (
        "java/lang/StringIndexOutOfBoundsException",
        offset_of!(RuntimeClassMetas, sioobe),
    ),
    (
        "java/lang/NumberFormatException",
        offset_of!(RuntimeClassMetas, nfe),
    ),
    (
        "java/lang/OutOfMemoryError",
        offset_of!(RuntimeClassMetas, oom),
    ),
    (
        "java/lang/StackOverflowError",
        offset_of!(RuntimeClassMetas, soe),
    ),
    (
        "java/lang/NullPointerException",
        offset_of!(RuntimeClassMetas, npe),
    ),
    (
        "java/lang/ArrayIndexOutOfBoundsException",
        offset_of!(RuntimeClassMetas, aioobe),
    ),
    (
        "java/lang/ClassCastException",
        offset_of!(RuntimeClassMetas, cce),
    ),
    (
        "java/lang/ArithmeticException",
        offset_of!(RuntimeClassMetas, ae),
    ),
    (
        "java/lang/NegativeArraySizeException",
        offset_of!(RuntimeClassMetas, nase),
    ),
    (
        "java/lang/IllegalArgumentException",
        offset_of!(RuntimeClassMetas, iae),
    ),
    (
        "java/lang/IllegalStateException",
        offset_of!(RuntimeClassMetas, ise),
    ),
    (
        "java/lang/ArrayStoreException",
        offset_of!(RuntimeClassMetas, ase),
    ),
    (
        "[Ljava/lang/Throwable;",
        offset_of!(RuntimeClassMetas, throwable_array),
    ),
    (
        "java/lang/CloneNotSupportedException",
        offset_of!(RuntimeClassMetas, cnse),
    ),
    (
        "java/lang/Cloneable",
        offset_of!(RuntimeClassMetas, cloneable),
    ),
    ("[J", offset_of!(RuntimeClassMetas, long_array)),
    (
        "java/lang/IncompatibleClassChangeError",
        offset_of!(RuntimeClassMetas, icce),
    ),
    (
        "java/lang/IllegalAccessError",
        offset_of!(RuntimeClassMetas, illegal_access),
    ),
];

/// An instance field the runtime writes, at the offset it writes it.
#[derive(Debug, Clone, Copy)]
pub struct RuntimeField {
    pub class: &'static str,
    pub name: &'static str,
    pub descriptor: &'static str,
    pub offset: usize,
}

/// Every instance field the runtime writes.
pub const RUNTIME_WRITTEN_FIELDS: &[RuntimeField] = &[
    throwable(
        "detailMessage",
        "Ljava/lang/String;",
        THROWABLE_DETAIL_MSG_OFFSET,
    ),
    throwable("cause", "Ljava/lang/Throwable;", THROWABLE_CAUSE_OFFSET),
    throwable(
        "suppressedExceptions",
        "[Ljava/lang/Throwable;",
        THROWABLE_SUPPRESSED_OFFSET,
    ),
    throwable(
        "suppressionDisabled",
        "I",
        THROWABLE_SUPPRESSION_DISABLED_OFFSET,
    ),
    throwable("backtrace", "[J", THROWABLE_BACKTRACE_OFFSET),
    throwable(
        "stackTrace",
        "[Ljava/lang/StackTraceElement;",
        THROWABLE_STACK_TRACE_OFFSET,
    ),
    throwable(
        "stackTraceDisabled",
        "I",
        THROWABLE_STACK_TRACE_DISABLED_OFFSET,
    ),
    throwable("causeSet", "I", THROWABLE_CAUSE_SET_OFFSET),
];

const fn throwable(name: &'static str, descriptor: &'static str, offset: usize) -> RuntimeField {
    RuntimeField {
        class: "java/lang/Throwable",
        name,
        descriptor,
        offset,
    }
}

/// `System`'s static fields the runtime writes for `setIn`, `setOut` and `setErr`, in the order
/// `jrt_init_system_streams` takes their addresses.
pub const SYSTEM_STREAM_FIELDS: [(&str, &str); 3] = [
    ("in", "Ljava/io/InputStream;"),
    ("out", "Ljava/io/PrintStream;"),
    ("err", "Ljava/io/PrintStream;"),
];

/// The bytes a field with `descriptor` takes in an object.
fn descriptor_size(descriptor: &str) -> usize {
    match descriptor.as_bytes()[0] {
        b'I' => size_of::<i32>(),
        b'J' => size_of::<i64>(),
        b'L' | b'[' => size_of::<*mut JrtObjectHeader>(),
        other => panic!("RUNTIME_WRITTEN_FIELDS lists descriptor {descriptor} ({other})"),
    }
}

/// Writes `value` to the field at `offset` of `obj`.
///
/// # Safety
/// `obj` must be a live object whose class has a field of type `T` at `offset`.
pub(crate) unsafe fn write_field<T>(obj: *mut JrtObjectHeader, offset: usize, value: T) {
    if cfg!(debug_assertions) {
        // SAFETY: The caller guarantees `obj` is a live object, so its class chain is valid.
        let listed = unsafe { is_listed(obj, offset, size_of::<T>()) };
        assert!(
            listed,
            "the runtime writes {} bytes at offset {offset} that RUNTIME_WRITTEN_FIELDS does not \
             list for the object's class or a superclass",
            size_of::<T>()
        );
    }
    // SAFETY: The caller guarantees a field of type `T` at `offset` of the live object `obj`.
    unsafe { (obj as *mut u8).add(offset).cast::<T>().write(value) };
}

/// Whether `RUNTIME_WRITTEN_FIELDS` lists a field of `size` bytes at `offset` of `obj`'s class or
/// a superclass.
///
/// # Safety
/// `obj` must be a live object.
unsafe fn is_listed(obj: *mut JrtObjectHeader, offset: usize, size: usize) -> bool {
    // SAFETY: A live object's `class_meta` is null or a valid class, as is each `super_meta`.
    let mut meta = unsafe { (*obj).class_meta };
    while !meta.is_null() {
        // SAFETY: `meta` is a valid class whose name is `name_len` bytes at `name_ptr`.
        let name = unsafe { slice::from_raw_parts((*meta).name_ptr, (*meta).name_len) };
        if RUNTIME_WRITTEN_FIELDS.iter().any(|f| {
            f.offset == offset
                && f.class.as_bytes() == name
                && descriptor_size(f.descriptor) == size
        }) {
            return true;
        }
        // SAFETY: `meta` is a valid class.
        meta = unsafe { (*meta).super_meta };
    }
    false
}

/// Asserts in debug builds that the runtime may create objects of `meta`'s class without a
/// constructor: that `meta` fills a `RuntimeClassMetas` slot `RUNTIME_CLASSES` names.
pub(crate) fn debug_assert_runtime_class(meta: *const ClassMeta) {
    if cfg!(debug_assertions) {
        let listed = RUNTIME_CLASSES.iter().any(|&(_, slot)| {
            runtime_class_meta(|metas| {
                let base = (metas as *const RuntimeClassMetas).cast::<u8>();
                // SAFETY: Every `RUNTIME_CLASSES` slot is the offset of a `*const ClassMeta`
                // field of `RuntimeClassMetas`.
                unsafe { base.add(slot).cast::<*const ClassMeta>().read() }
            }) == meta
        });
        assert!(
            listed,
            "the runtime allocates a class RUNTIME_CLASSES does not list"
        );
    }
}

#[cfg(test)]
mod tests {
    use std::ptr;

    use super::*;

    /// Every runtime allocation takes its class from a `RuntimeClassMetas` slot, so naming every
    /// slot once covers every class the runtime creates without a constructor.
    #[test]
    fn runtime_classes_name_every_slot_once() {
        let slot = size_of::<*const ClassMeta>();
        let mut named: Vec<usize> = RUNTIME_CLASSES.iter().map(|&(_, at)| at).collect();
        named.sort_unstable();
        let every: Vec<usize> = (0..size_of::<RuntimeClassMetas>() / slot)
            .map(|i| i * slot)
            .collect();
        assert_eq!(named, every);
    }

    /// A class record named `name` with superclass `super_meta`, for the write checks.
    const fn class(name: &'static str, super_meta: *const ClassMeta) -> ClassMeta {
        ClassMeta {
            name_ptr: name.as_ptr(),
            name_len: name.len(),
            instance_size: 128,
            flags: 0,
            elem_size: 0,
            ref_field_count: 0,
            ref_offsets: ptr::null(),
            super_meta,
            vtable_len: 0,
            itable_len: 0,
            vtable: ptr::null(),
            itable: ptr::null(),
            euler_in: 0,
            euler_out: 0,
            component_meta: ptr::null(),
            elem_euler_in: 0,
            elem_euler_out: 0,
        }
    }

    /// 128 bytes whose header names a class. The header is pointer-typed so the class pointer
    /// keeps its provenance.
    #[repr(C)]
    struct TestObject {
        meta: *const ClassMeta,
        words: [u64; 15],
    }

    impl TestObject {
        fn of(meta: &ClassMeta) -> Self {
            TestObject {
                meta: ptr::from_ref(meta),
                words: [0; 15],
            }
        }

        fn header(&mut self) -> *mut JrtObjectHeader {
            ptr::from_mut(self).cast()
        }
    }

    fn detail_offset() -> usize {
        RUNTIME_WRITTEN_FIELDS
            .iter()
            .find(|f| f.name == "detailMessage")
            .unwrap()
            .offset
    }

    #[test]
    #[cfg(debug_assertions)]
    #[should_panic(expected = "RUNTIME_WRITTEN_FIELDS does not list")]
    fn an_unlisted_offset_panics() {
        let throwable = class("java/lang/Throwable", ptr::null());
        let mut object = TestObject::of(&throwable);
        // The header's offset is never a field's. The check panics before the write.
        // SAFETY: `object` holds 128 aligned bytes.
        unsafe { write_field(object.header(), 0, 1u64) };
    }

    #[test]
    #[cfg(debug_assertions)]
    #[should_panic(expected = "RUNTIME_WRITTEN_FIELDS does not list")]
    fn a_listed_offset_on_another_class_panics() {
        let object_class = class("java/lang/Object", ptr::null());
        let other = class("Other", &object_class);
        let mut object = TestObject::of(&other);
        // SAFETY: `object` holds 128 aligned bytes, past every Throwable field offset.
        unsafe { write_field(object.header(), detail_offset(), 7u64) };
    }

    #[test]
    #[cfg(debug_assertions)]
    #[should_panic(expected = "writes 8 bytes at offset")]
    fn a_write_wider_than_the_field_panics() {
        let throwable = class("java/lang/Throwable", ptr::null());
        let mut object = TestObject::of(&throwable);
        let int_field = RUNTIME_WRITTEN_FIELDS
            .iter()
            .find(|f| f.descriptor == "I")
            .unwrap()
            .offset;
        // SAFETY: `object` holds 128 aligned bytes, past every Throwable field offset.
        unsafe { write_field(object.header(), int_field, 1u64) };
    }

    #[test]
    #[cfg(debug_assertions)]
    #[should_panic(expected = "writes 4 bytes at offset")]
    fn a_write_narrower_than_the_field_panics() {
        let throwable = class("java/lang/Throwable", ptr::null());
        let mut object = TestObject::of(&throwable);
        // SAFETY: `object` holds 128 aligned bytes, past every Throwable field offset.
        unsafe { write_field(object.header(), detail_offset(), 1i32) };
    }

    #[test]
    fn every_listed_field_has_a_known_size() {
        for f in RUNTIME_WRITTEN_FIELDS {
            assert!(descriptor_size(f.descriptor) <= 8, "{}", f.name);
        }
    }

    #[test]
    #[cfg(debug_assertions)]
    #[should_panic(expected = "RUNTIME_CLASSES does not list")]
    fn allocating_an_unlisted_class_panics() {
        let unlisted = class("Unlisted", ptr::null());
        debug_assert_runtime_class(&unlisted);
    }

    #[test]
    fn a_listed_write_on_a_subclass_lands_at_its_offset() {
        let throwable = class("java/lang/Throwable", ptr::null());
        let error = class("MyError", &throwable);
        let mut object = TestObject::of(&error);
        let offset = detail_offset();
        // SAFETY: `object` holds 128 aligned bytes, past every Throwable field offset.
        unsafe { write_field(object.header(), offset, 7u64) };
        assert_eq!(object.words[offset / 8 - 1], 7);
    }
}
