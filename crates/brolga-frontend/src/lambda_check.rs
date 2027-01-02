//! What a `LambdaMetafactory` call site's method types and implementation handle must agree on.
//! The class file verifier does not check bootstrap arguments, so a verifiable class file can
//! disagree. The JVM rejects such a site when it links, so each disagreement is a finding.
//!
//! The rules follow the `LambdaMetafactory` API documentation, except where the JVM links
//! differently. A captured value must have the implementation parameter's exact type, and the
//! instantiated return type only has to convert to the interface method's.

use ristretto_classfile::ReferenceKind;

use crate::{
    FrontendError,
    descriptor::{ArrayComponent, JvmType, MethodSignature, array_component},
    finding::{
        Finding, FindingKind, ImplementationMismatch, LambdaPart, MethodHandleKind, is_jdk_class,
    },
    hierarchy::ProgramMetadata,
    indy::{SynthesizedLambda, jvm_type_descriptor},
    java_dialect::JavaUnaryOpKind,
};

/// Where a lambda adapts a value. `LambdaMetafactory` allows different conversions for
/// parameters and for the return value.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(crate) enum AdaptPosition {
    Parameter,
    Return,
}

/// How a value of one type becomes a value of another.
#[derive(Debug)]
pub(crate) enum Conversion {
    /// The value is used as it is.
    Same,
    CheckCast(String),
    Widen(JavaUnaryOpKind),
    /// A cast to `class`, its `<prim>Value` method, then any widening.
    Unbox {
        class: &'static str,
        prim: JvmType,
        widen: Option<JavaUnaryOpKind>,
    },
    /// `valueOf` of this wrapper class.
    Box(&'static str),
}

/// The conversion from `from` to `to` by the adaptation table in the `LambdaMetafactory` API
/// documentation, or the finding for a pair it rejects. A pair the program cannot decide,
/// because the library lacks a JDK class it depends on, converts: `javac` checked it against the
/// whole JDK, and the missing class is reported where it is used.
pub(crate) fn conversion(
    metadata: &ProgramMetadata,
    from: &JvmType,
    to: &JvmType,
    position: AdaptPosition,
) -> Result<Conversion, FindingKind> {
    let refused = || unadaptable(Some(from), Some(to));
    if from == to {
        return Ok(Conversion::Same);
    }
    match (from, to) {
        (JvmType::Reference(q), JvmType::Reference(s)) => {
            if metadata.is_subtype(q, s) {
                return Ok(Conversion::Same);
            }
            reject_missing_dependency(metadata, [q, s])?;
            // Linkage requires the implementation's parameter to be a supertype. A return is
            // cast to the type of the interface method being implemented: the JVM casts to
            // that method's erased type, not to the instantiated type.
            if position == AdaptPosition::Parameter && knows(metadata, from) && knows(metadata, to)
            {
                return Err(refused());
            }
            // A missing type has nothing to cast to, and a direct call passes such a value
            // unchecked too.
            Ok(if is_missing(metadata, s) {
                Conversion::Same
            } else {
                Conversion::CheckCast(s.clone())
            })
        }
        (JvmType::Reference(q), prim) => {
            if let Some((class, q_prim)) = unwrapped_primitive(q) {
                let widen = match widening(&q_prim, prim).ok_or_else(refused)? {
                    Conversion::Widen(kind) => Some(kind),
                    _ => None,
                };
                return Ok(Conversion::Unbox {
                    class,
                    prim: q_prim,
                    widen,
                });
            }
            match position {
                AdaptPosition::Parameter => Err(refused()),
                // A return that is not a wrapper is cast to the base wrapper of `prim`,
                // `Number` for the numeric types, and unboxed there.
                AdaptPosition::Return => Ok(Conversion::Unbox {
                    class: base_wrapper(prim),
                    prim: prim.clone(),
                    widen: None,
                }),
            }
        }
        (prim, JvmType::Reference(s)) => {
            let wrapper = wrapper_class(prim);
            if !metadata.is_subtype(wrapper, s) {
                reject_missing_dependency(metadata, [s])?;
                // The program holds every supertype of a wrapper that it holds at all, so only
                // a missing target is undecided.
                if !is_missing(metadata, s) {
                    return Err(refused());
                }
            }
            Ok(Conversion::Box(wrapper))
        }
        (q, s) => widening(q, s).ok_or_else(refused),
    }
}

/// The primitive widening conversion from `from` to `to` (JLS 5.1.2), or `None` when there is
/// none. `byte`, `short`, `char` and `int` share one IR type, so widening among them changes
/// nothing.
fn widening(from: &JvmType, to: &JvmType) -> Option<Conversion> {
    use JvmType::{Byte, Char, Double, Float, Int, Long, Short};
    let kind = match (from, to) {
        _ if from == to => return Some(Conversion::Same),
        (Byte, Short) | (Byte | Short | Char, Int) => return Some(Conversion::Same),
        (Byte | Short | Char | Int, Long) => JavaUnaryOpKind::I2l,
        (Byte | Short | Char | Int, Float) => JavaUnaryOpKind::I2f,
        (Byte | Short | Char | Int, Double) => JavaUnaryOpKind::I2d,
        (Long, Float) => JavaUnaryOpKind::L2f,
        (Long, Double) => JavaUnaryOpKind::L2d,
        (Float, Double) => JavaUnaryOpKind::F2d,
        _ => return None,
    };
    Some(Conversion::Widen(kind))
}

/// The wrapper class of a primitive type.
fn wrapper_class(prim: &JvmType) -> &'static str {
    match prim {
        JvmType::Boolean => "java/lang/Boolean",
        JvmType::Byte => "java/lang/Byte",
        JvmType::Char => "java/lang/Character",
        JvmType::Short => "java/lang/Short",
        JvmType::Int => "java/lang/Integer",
        JvmType::Long => "java/lang/Long",
        JvmType::Float => "java/lang/Float",
        JvmType::Double => "java/lang/Double",
        JvmType::Reference(name) => panic!("{name} is not a primitive type"),
    }
}

/// A wrapper class with the primitive type it holds, or `None` for any other class.
fn unwrapped_primitive(class: &str) -> Option<(&'static str, JvmType)> {
    use JvmType::{Boolean, Byte, Char, Double, Float, Int, Long, Short};
    [Boolean, Byte, Char, Short, Int, Long, Float, Double]
        .into_iter()
        .map(|prim| (wrapper_class(&prim), prim))
        .find(|(wrapper, _)| *wrapper == class)
}

/// The class `LambdaMetafactory` casts a non-wrapper return to before unboxing it to `prim`.
fn base_wrapper(prim: &JvmType) -> &'static str {
    match prim {
        JvmType::Boolean | JvmType::Char => wrapper_class(prim),
        _ => "java/lang/Number",
    }
}

/// The class a reference type names: itself, or an array's innermost component. `None` for an
/// array of a primitive.
fn named_class(mut name: &str) -> Option<&str> {
    loop {
        match array_component(name) {
            Some(ArrayComponent::Ref(component)) => name = component,
            Some(_) => return None,
            None => return Some(name),
        }
    }
}

/// Whether the program lacks the class `name` names.
fn is_missing(metadata: &ProgramMetadata, name: &str) -> bool {
    named_class(name).is_some_and(|class| metadata.get(class).is_none())
}

/// A class the program lacks that a subtype answer about `name` depends on, the class `name`
/// names or one of its supertypes, and that `wanted` accepts.
fn missing_class<'a>(
    metadata: &'a ProgramMetadata,
    name: &'a str,
    wanted: fn(&str) -> bool,
) -> Option<&'a str> {
    fn search<'a>(
        metadata: &'a ProgramMetadata,
        class: &'a str,
        wanted: fn(&str) -> bool,
    ) -> Option<&'a str> {
        match metadata.get(class) {
            None => wanted(class).then_some(class),
            Some(info) => info
                .super_name
                .iter()
                .chain(&info.interfaces)
                .find_map(|parent| search(metadata, parent, wanted)),
        }
    }
    search(metadata, named_class(name)?, wanted)
}

/// A missing class outside the JDK is a dependency the program lacks, and the JVM fails to link
/// a lambda that has to load it.
fn reject_missing_dependency<const N: usize>(
    metadata: &ProgramMetadata,
    names: [&str; N],
) -> Result<(), FindingKind> {
    let outside_jdk = |class: &str| !is_jdk_class(class);
    match names
        .into_iter()
        .find_map(|name| missing_class(metadata, name, outside_jdk))
    {
        None => Ok(()),
        Some(class) => Err(FindingKind::UnresolvedClass {
            class: class.to_owned(),
            annotation: None,
        }),
    }
}

/// Whether the program holds every class a subtype answer about `ty` depends on.
fn knows(metadata: &ProgramMetadata, ty: &JvmType) -> bool {
    let JvmType::Reference(name) = ty else {
        return true;
    };
    missing_class(metadata, name, |_| true).is_none()
}

/// The finding for `sub` where it must be `sup` itself or, both being references, a subtype.
fn subtype_mismatch(
    metadata: &ProgramMetadata,
    sub: &JvmType,
    sup: &JvmType,
) -> Option<FindingKind> {
    match (sub, sup) {
        (JvmType::Reference(_), JvmType::Reference(_)) => {
            conversion(metadata, sub, sup, AdaptPosition::Parameter).err()
        }
        _ => (sub != sup).then(|| unadaptable(Some(sub), Some(sup))),
    }
}

fn unadaptable(from: Option<&JvmType>, to: Option<&JvmType>) -> FindingKind {
    let descriptor = |ty: Option<&JvmType>| ty.map_or("V".to_owned(), jvm_type_descriptor);
    FindingKind::UnadaptableLambdaType {
        from: descriptor(from),
        to: descriptor(to),
    }
}

impl SynthesizedLambda {
    /// Whether the implementation's first parameter is its receiver.
    pub(crate) fn takes_receiver(&self) -> bool {
        match self.impl_kind {
            ReferenceKind::InvokeStatic | ReferenceKind::NewInvokeSpecial => false,
            ReferenceKind::InvokeVirtual
            | ReferenceKind::InvokeSpecial
            | ReferenceKind::InvokeInterface => true,
            ReferenceKind::GetField
            | ReferenceKind::GetStatic
            | ReferenceKind::PutField
            | ReferenceKind::PutStatic => unreachable!("a field handle gets no lambda class"),
        }
    }

    /// Checks everything the site's parts must agree on. A site that passes has a lambda class
    /// whose methods can be built.
    pub(crate) fn check_site(&self, metadata: &ProgramMetadata) -> Result<(), FrontendError> {
        let disagreement = self
            .non_interface(metadata)
            // The type checks below index by position, so the counts come first.
            .or_else(|| self.parameter_count_mismatch())
            .or_else(|| self.implementation_mismatch(metadata))
            .or_else(|| self.method_type_mismatch(metadata))
            .or_else(|| self.argument_mismatch(metadata))
            .or_else(|| self.return_mismatch(metadata));
        match disagreement {
            None => Ok(()),
            Some(kind) => Err(self.refusal(kind)),
        }
    }

    pub(crate) fn refusal(&self, kind: FindingKind) -> FrontendError {
        FrontendError::Unsupported(Box::new(Finding::unsupported(kind, self.site_location())))
    }

    pub(crate) fn implementation_finding(&self, mismatch: ImplementationMismatch) -> FindingKind {
        FindingKind::LambdaImplementationMismatch {
            handle_kind: MethodHandleKind::from_reference_kind(&self.impl_kind),
            owner: self.impl_owner.clone(),
            name: self.impl_name.clone(),
            descriptor: self.impl_descriptor.clone(),
            mismatch,
        }
    }

    fn non_interface(&self, metadata: &ProgramMetadata) -> Option<FindingKind> {
        std::iter::once(&self.functional_interface)
            .chain(&self.marker_interfaces)
            .find(|name| {
                name.starts_with('[') || metadata.get(name).is_some_and(|c| !c.is_interface)
            })
            .map(|class| FindingKind::LambdaNonInterface {
                class: class.clone(),
            })
    }

    fn parameter_count_mismatch(&self) -> Option<FindingKind> {
        let interface = self.sam_sig.params.len();
        let instantiated = (
            LambdaPart::InstantiatedType,
            interface,
            self.instantiated_sig.params.len(),
        );
        let bridges = self
            .bridges
            .iter()
            .map(|(_, sig)| (LambdaPart::Bridge, interface, sig.params.len()));
        let implementation = (
            LambdaPart::Implementation,
            self.captured_types.len() + interface,
            usize::from(self.takes_receiver()) + self.impl_sig.params.len(),
        );
        std::iter::once(instantiated)
            .chain(bridges)
            .chain([implementation])
            .find(|(_, expected, found)| expected != found)
            .map(
                |(part, expected, found)| FindingKind::LambdaParameterCount {
                    part,
                    expected,
                    found,
                },
            )
    }

    /// The handle's kind against its name, its owner and the method it resolves to. A method
    /// that does not resolve is reported where it is called.
    fn implementation_mismatch(&self, metadata: &ProgramMetadata) -> Option<FindingKind> {
        use ImplementationMismatch::{
            MethodIsInstance, MethodIsStatic, Name, OwnerIsClass, OwnerIsInterface,
        };
        let constructor = self.impl_kind == ReferenceKind::NewInvokeSpecial;
        if constructor != (self.impl_name == "<init>") || self.impl_name == "<clinit>" {
            return Some(self.implementation_finding(Name));
        }
        let owner_is_interface = metadata.get(&self.impl_owner).map(|c| c.is_interface);
        let mismatch = match (self.impl_kind, owner_is_interface) {
            (ReferenceKind::InvokeVirtual | ReferenceKind::NewInvokeSpecial, Some(true)) => {
                OwnerIsInterface
            }
            (ReferenceKind::InvokeInterface, Some(false)) => OwnerIsClass,
            _ if constructor => return None,
            _ => {
                let resolved = metadata.resolve_method(
                    &self.impl_owner,
                    &self.impl_name,
                    &self.impl_descriptor,
                )?;
                let wants_static = self.impl_kind == ReferenceKind::InvokeStatic;
                match (resolved.method.is_static, wants_static) {
                    (true, false) => MethodIsStatic,
                    (false, true) => MethodIsInstance,
                    _ => return None,
                }
            }
        };
        Some(self.implementation_finding(mismatch))
    }

    /// The instantiated type against the interface method type and each bridge type.
    fn method_type_mismatch(&self, metadata: &ProgramMetadata) -> Option<FindingKind> {
        let instantiated = &self.instantiated_sig;
        let against = |erased: &MethodSignature| {
            let parameter = instantiated
                .params
                .iter()
                .zip(&erased.params)
                .find_map(|(from, to)| subtype_mismatch(metadata, from, to));
            parameter.or_else(|| {
                match (
                    instantiated.return_type.as_ref(),
                    erased.return_type.as_ref(),
                ) {
                    (Some(from), Some(to)) => {
                        conversion(metadata, from, to, AdaptPosition::Parameter).err()
                    }
                    (None, None) => None,
                    (from, to) => Some(unadaptable(from, to)),
                }
            })
        };
        std::iter::once(&self.sam_sig)
            .chain(self.bridges.iter().map(|(_, sig)| sig))
            .find_map(against)
    }

    /// Each captured value and instantiated parameter against the implementation parameter it
    /// fills, the receiver included.
    fn argument_mismatch(&self, metadata: &ProgramMetadata) -> Option<FindingKind> {
        let receiver = self
            .takes_receiver()
            .then(|| JvmType::Reference(self.impl_owner.clone()));
        let has_receiver = receiver.is_some();
        let targets = receiver.iter().chain(&self.impl_sig.params);
        let captured = self.captured_types.iter().map(|(_, ty)| (ty, true));
        let passed = self.instantiated_sig.params.iter().map(|ty| (ty, false));
        captured
            .chain(passed)
            .zip(targets)
            .enumerate()
            .find_map(|(i, ((from, captured), to))| {
                let refused = || unadaptable(Some(from), Some(to));
                if i == 0 && has_receiver {
                    // A receiver is never boxed.
                    match from {
                        JvmType::Reference(_) => subtype_mismatch(metadata, from, to),
                        _ => Some(refused()),
                    }
                } else if captured {
                    (from != to).then(refused)
                } else {
                    conversion(metadata, from, to, AdaptPosition::Parameter).err()
                }
            })
    }

    /// What the implementation returns against the instantiated return type.
    fn return_mismatch(&self, metadata: &ProgramMetadata) -> Option<FindingKind> {
        let to = self.instantiated_sig.return_type.as_ref()?;
        let from = self.impl_return_type();
        match &from {
            Some(from) => conversion(metadata, from, to, AdaptPosition::Return).err(),
            None => Some(unadaptable(None, Some(to))),
        }
    }

    /// The type of the value the implementation produces: a constructor's is its class.
    pub(crate) fn impl_return_type(&self) -> Option<JvmType> {
        if self.impl_kind == ReferenceKind::NewInvokeSpecial {
            Some(JvmType::Reference(self.impl_owner.clone()))
        } else {
            self.impl_sig.return_type.clone()
        }
    }
}
