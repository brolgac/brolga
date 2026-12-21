//! What an `ObjectMethods`, `StringConcatFactory` or `SwitchBootstraps` call site must agree
//! on. The class file verifier checks a call site's descriptor against the operand stack and
//! checks nothing in the bootstrap arguments, and the lifter turns both into field reads, casts
//! and values of a stated type. A disagreement that could put a value where another type is
//! expected is therefore a finding.
//!
//! `LambdaMetafactory` sites are `lambda_check`'s.

use ristretto_classfile::{
    ClassAccessFlags, ClassFile, Constant, FieldAccessFlags, ReferenceKind, attributes::Attribute,
};

use crate::{
    FrontendError,
    descriptor::{JvmType, MethodSignature, parse_field_descriptor},
    finding::{BootstrapMismatch, ConstantKind, FindingKind, MethodHandleKind},
    hierarchy::ProgramMetadata,
    indy::{RecordField, RecordMethodKind, SwitchLabel, jvm_type_descriptor},
    lifter::STRING_CLASS,
};

const OBJECT_METHODS_DESCRIPTOR: &str = "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;\
    Ljava/lang/invoke/TypeDescriptor;Ljava/lang/Class;Ljava/lang/String;\
    [Ljava/lang/invoke/MethodHandle;)Ljava/lang/Object;";

const RECORD_CLASS: &str = "java/lang/Record";

/// One `ObjectMethods.bootstrap` call site, with the class that holds it.
pub(crate) struct RecordSite<'a, 'c> {
    pub(crate) class: &'a ClassFile<'c>,
    pub(crate) class_name: &'a str,
    pub(crate) method_name: &'a str,
    pub(crate) descriptor: &'a str,
    pub(crate) bootstrap_kind: ReferenceKind,
    pub(crate) bootstrap_descriptor: &'a str,
    /// The record class argument, the name list and the getter handles.
    pub(crate) record: u16,
    pub(crate) names: u16,
    pub(crate) getters: &'a [u16],
}

impl RecordSite<'_, '_> {
    /// Checks the site and returns what it asks for, with the fields its getters read. A site
    /// that passes reads only instance fields that its own record class declares, from a
    /// receiver the verifier knows to be of that class.
    pub(crate) fn check(
        &self,
        refused: &dyn Fn(FindingKind) -> FrontendError,
    ) -> Result<(RecordMethodKind, Vec<RecordField>), FrontendError> {
        let cp = &self.class.constant_pool;
        let mismatch = |site| refused(FindingKind::BootstrapSiteMismatch { site });
        let wrong_constant = |index| {
            refused(FindingKind::UnsupportedConstant {
                kind: ConstantKind::from_constant(cp.get(index)),
            })
        };

        if self.bootstrap_kind != ReferenceKind::InvokeStatic
            || self.bootstrap_descriptor != OBJECT_METHODS_DESCRIPTOR
        {
            return Err(mismatch(BootstrapMismatch::BootstrapHandle {
                handle_kind: MethodHandleKind::from_reference_kind(&self.bootstrap_kind),
                descriptor: self.bootstrap_descriptor.to_owned(),
            }));
        }
        let Some(Constant::Class(_)) = cp.get(self.record) else {
            return Err(wrong_constant(self.record));
        };
        let Some(Constant::String(_)) = cp.get(self.names) else {
            return Err(wrong_constant(self.names));
        };

        let own = format!("L{};", self.class_name);
        let (kind, descriptor) = match self.method_name {
            "toString" => (
                RecordMethodKind::ToString,
                format!("({own})Ljava/lang/String;"),
            ),
            "hashCode" => (RecordMethodKind::HashCode, format!("({own})I")),
            "equals" => (
                RecordMethodKind::Equals,
                format!("({own}Ljava/lang/Object;)Z"),
            ),
            other => {
                return Err(refused(FindingKind::UnsupportedObjectMethodsTarget {
                    method_name: other.to_owned(),
                }));
            }
        };

        let record_class = cp.try_get_class(self.record)?.to_rust_string();
        if record_class != self.class_name {
            return Err(mismatch(BootstrapMismatch::RecordClass {
                class: record_class,
            }));
        }
        let components = self.components()?.ok_or_else(|| {
            mismatch(BootstrapMismatch::NotARecord {
                class: record_class.clone(),
            })
        })?;
        if self.descriptor != descriptor {
            return Err(mismatch(BootstrapMismatch::RecordCallSite {
                method_name: self.method_name.to_owned(),
                descriptor: self.descriptor.to_owned(),
            }));
        }

        let names = cp.try_get_string(self.names)?.to_str_lossy();
        let names: Vec<&str> = if names.is_empty() {
            Vec::new()
        } else {
            names.split(';').collect()
        };
        if names.len() != components.len() || self.getters.len() != components.len() {
            return Err(mismatch(BootstrapMismatch::RecordComponentCount {
                components: components.len(),
                names: names.len(),
                getters: self.getters.len(),
            }));
        }

        let mut fields = Vec::with_capacity(components.len());
        for (index, ((&getter, label), component)) in
            self.getters.iter().zip(names).zip(components).enumerate()
        {
            let (handle_kind, &reference) = cp.try_get_method_handle(getter)?;
            if *handle_kind != ReferenceKind::GetField {
                return Err(refused(FindingKind::UnsupportedMethodHandleKind {
                    kind: MethodHandleKind::from_reference_kind(handle_kind),
                }));
            }
            let (&owner, &name_and_type) = cp.try_get_field_ref(reference)?;
            let owner = cp.try_get_class(owner)?.to_rust_string();
            let (&name, &field_descriptor) = cp.try_get_name_and_type(name_and_type)?;
            let name = cp.try_get_utf8(name)?.to_rust_string();
            let field_descriptor = cp.try_get_utf8(field_descriptor)?.to_rust_string();
            if owner != self.class_name
                || field_descriptor != component
                || !self.declares_instance_field(&name, &field_descriptor)?
            {
                return Err(mismatch(BootstrapMismatch::RecordGetter {
                    index,
                    owner,
                    name,
                    descriptor: field_descriptor,
                }));
            }
            fields.push(RecordField {
                jvm_type: parse_field_descriptor(&field_descriptor)?,
                label: label.to_owned(),
                name,
                descriptor: field_descriptor,
            });
        }
        Ok((kind, fields))
    }

    /// The descriptors of the class's record components, or `None` for a class that is not a
    /// record as `Class.isRecord` defines one: final, a direct subclass of `Record` and with a
    /// `Record` attribute.
    fn components(&self) -> Result<Option<Vec<String>>, FrontendError> {
        let class = self.class;
        let cp = &class.constant_pool;
        if !class.access_flags.contains(ClassAccessFlags::FINAL)
            || class.super_class == 0
            || cp.try_get_class(class.super_class)?.to_str_lossy() != RECORD_CLASS
        {
            return Ok(None);
        }
        let Some(records) = class.attributes.iter().find_map(|a| match a {
            Attribute::Record { records, .. } => Some(records),
            _ => None,
        }) else {
            return Ok(None);
        };
        records
            .iter()
            .map(|r| Ok(cp.try_get_utf8(r.descriptor_index)?.to_rust_string()))
            .collect::<Result<_, FrontendError>>()
            .map(Some)
    }

    fn declares_instance_field(&self, name: &str, descriptor: &str) -> Result<bool, FrontendError> {
        let cp = &self.class.constant_pool;
        for field in &self.class.fields {
            if !field.access_flags.contains(FieldAccessFlags::STATIC)
                && cp.try_get_utf8(field.name_index)?.to_rust_string() == name
                && cp.try_get_utf8(field.descriptor_index)?.to_rust_string() == descriptor
            {
                return Ok(true);
            }
        }
        Ok(false)
    }
}

/// Whether a concatenation call site may return `returns`: the factory links one whose return
/// type a `String` can be assigned to.
pub(crate) fn concat_may_return(metadata: &ProgramMetadata, returns: Option<&JvmType>) -> bool {
    matches!(returns, Some(JvmType::Reference(class)) if metadata.is_subtype(STRING_CLASS, class))
}

/// The selector type of a switch call site, whose descriptor must take a selector and an `int`
/// restart index and return an `int`.
pub(crate) fn switch_selector(signature: &MethodSignature) -> Option<&JvmType> {
    match (&signature.params[..], &signature.return_type) {
        ([selector, JvmType::Int], Some(JvmType::Int)) => Some(selector),
        _ => None,
    }
}

/// The first label the lifter cannot test a selector of type `selector` against. It tests a
/// reference selector against every label, and a primitive one only against a primitive class,
/// or against an `int` where the selector is an integer the verifier holds as one.
pub(crate) fn untestable_label(selector: &JvmType, labels: &[SwitchLabel]) -> Option<usize> {
    if let JvmType::Reference(_) = selector {
        return None;
    }
    labels.iter().position(|label| match label {
        SwitchLabel::PrimitiveClass(_) => false,
        SwitchLabel::Int(_) => !matches!(
            selector,
            JvmType::Byte | JvmType::Short | JvmType::Char | JvmType::Int
        ),
        SwitchLabel::Class(_) | SwitchLabel::Str(_) | SwitchLabel::EnumConstant { .. } => true,
    })
}

pub(crate) fn selector_mismatch(selector: &JvmType, label: usize) -> FindingKind {
    FindingKind::BootstrapSiteMismatch {
        site: BootstrapMismatch::SwitchLabel {
            label,
            selector: jvm_type_descriptor(selector),
        },
    }
}
