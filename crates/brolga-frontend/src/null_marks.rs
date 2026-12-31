//! Reads the null annotations from class files: which code is marked, and what each field,
//! parameter and return is declared as. Marks and `@NonNull` are JSpecify's; `@Nullable` is any
//! annotation of that simple name. Nothing here refuses a program. An annotation that fits
//! nowhere, by its index, its type path or its bound, is counted and ignored, and what it may
//! have meant is unspecified. The checker reads these; the optimizer never trusts them.

use std::collections::{BTreeMap, BTreeSet};

use ristretto_classfile::{
    ClassAccessFlags, ClassFile, Constant, FieldAccessFlags, Method, MethodAccessFlags,
    attributes::{
        Annotation, Attribute, Instruction, MethodParameterAccessFlags, NestedClassAccessFlags,
        TargetPath, TargetType, TypeAnnotation,
    },
};

use crate::{
    FrontendError, MethodName,
    descriptor::{JvmType, parse_field_descriptor, parse_method_descriptor},
    facts::is_package_info,
    generic_signature::{
        ClassType, ReferenceType, TypeArgument, TypeParameter, class_signature, field_signature,
        method_signature,
    },
    mangle_method_symbol,
};

const PACKAGE: &str = "Lorg/jspecify/annotations/";
const NULL_MARKED: &str = "Lorg/jspecify/annotations/NullMarked;";
const NULL_UNMARKED: &str = "Lorg/jspecify/annotations/NullUnmarked;";
const NON_NULL: &str = "Lorg/jspecify/annotations/NonNull;";

/// The kinds of step in the path of a type annotation (JVMS 4.7.20.2).
const ARRAY: u8 = 0;
const INNER_TYPE: u8 = 1;
const WILDCARD: u8 = 2;
const TYPE_ARGUMENT: u8 = 3;

/// What a declaration says of one reference.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Nullness {
    NonNull,
    Nullable,
    Unspecified,
}

/// What a declaration says of a reference type.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Declared {
    /// The reference itself, then each level of array elements that is a reference: `String[][]`
    /// has three, `int[]` one.
    pub levels: Vec<Nullness>,
    /// Whether the innermost level is a type variable, whose nullness a type argument decides.
    pub variable: bool,
    /// Whether exactly one nullness annotation is written on the root reference.
    pub root_explicit: bool,
}

impl Declared {
    /// What the reference itself is declared as.
    pub fn nullness(&self) -> Nullness {
        self.levels[0]
    }
}

/// How a method's code is taken.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CodeStatus {
    /// Marked, and the project's own.
    Checked,
    /// Marked, and somebody else's.
    Declared,
    Unspecified,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct MethodNullness {
    pub code: CodeStatus,
    /// One for each parameter of the descriptor, `None` for a primitive.
    pub parameters: Vec<Option<Declared>>,
    /// `None` for `void` and for a primitive.
    pub returns: Option<Declared>,
    /// Whether the method has code that somebody wrote or `javac` wrote for a declaration or a
    /// lambda, and the build can reach it.
    pub counted: bool,
    /// Whether it is in generated code, where nothing is reported.
    pub generated: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct ClassNullness {
    /// By name and descriptor, without synthetic fields. `None` for a primitive.
    pub fields: BTreeMap<(String, String), Option<Declared>>,
    /// The generic fields of a marked class whose declaration says that what they hold isn't
    /// null: the last type argument, a map's value or a queue's element, is a class or an array
    /// without `@Nullable`.
    pub contents_not_null: BTreeSet<(String, String)>,
    pub methods: BTreeMap<MethodName, MethodNullness>,
    /// Where the source declares each parameter of a method's descriptor, counted from 0;
    /// `None` for one that `javac` added.
    pub positions: BTreeMap<MethodName, Vec<Option<usize>>>,
    /// The annotations that fit nowhere. Synthetic methods other than lambdas are not read.
    pub ignored: usize,
}

/// What the annotations of a program say, for each of its classes that the build can reach.
#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct NullTables {
    /// By internal name.
    pub classes: BTreeMap<String, ClassNullness>,
}

/// Whether `descriptor`, an annotation's, names one with the simple name `wanted`, at the top
/// level or nested in a class.
fn is_named(descriptor: &[u8], wanted: &str) -> bool {
    descriptor
        .strip_prefix(b"L")
        .and_then(|name| name.strip_suffix(b";"))
        .and_then(|name| name.strip_suffix(wanted.as_bytes()))
        .is_some_and(|before| matches!(before.last(), None | Some(b'/' | b'$')))
}

/// Whether `annotation` of `cf` has the simple name `wanted`.
fn annotation_is(cf: &ClassFile, annotation: &Annotation, wanted: &str) -> bool {
    cf.constant_pool
        .try_get_utf8(annotation.type_index)
        .is_ok_and(|kind| is_named(kind.as_bytes(), wanted))
}

/// The annotations on a declaration, the ones kept for run time and the ones that aren't.
fn declaration_annotations(attributes: &[Attribute]) -> impl Iterator<Item = &Annotation> {
    attributes
        .iter()
        .filter_map(|attribute| match attribute {
            Attribute::RuntimeVisibleAnnotations { annotations, .. }
            | Attribute::RuntimeInvisibleAnnotations { annotations, .. } => Some(annotations),
            _ => None,
        })
        .flatten()
}

/// The types of the annotations named `Nullable` among `annotations`.
fn nullables<'a>(
    cf: &'a ClassFile,
    annotations: impl Iterator<Item = &'a Annotation>,
) -> Vec<&'a [u8]> {
    annotations
        .filter_map(|annotation| {
            let kind = cf.constant_pool.try_get_utf8(annotation.type_index).ok()?;
            is_named(kind.as_bytes(), "Nullable").then_some(kind.as_bytes())
        })
        .collect()
}

/// Whether the declaration says that its code was generated.
fn is_generated(cf: &ClassFile, attributes: &[Attribute]) -> bool {
    declaration_annotations(attributes).any(|annotation| annotation_is(cf, annotation, "Generated"))
}

/// Class files by the name of their class.
type Files<'a, 'c> = BTreeMap<String, &'a ClassFile<'c>>;

/// Whether the constant pool names an annotation of JSpecify, without which no attribute of the
/// class can hold one.
fn names_annotations(cf: &ClassFile) -> bool {
    cf.constant_pool.iter().any(|constant| {
        matches!(constant, Constant::Utf8(text) if text.as_bytes().starts_with(PACKAGE.as_bytes()))
    })
}

/// What one annotated type says, before marks apply.
#[derive(Debug, Clone, Default)]
struct Written {
    /// The annotations at each level: `(Nullable, NonNull)`.
    levels: Vec<(bool, bool)>,
    /// The type variable at the innermost level.
    variable: Option<String>,
    /// Nothing is said, whatever the marks: nobody declares this, as for a captured variable,
    /// or an annotation that may have meant it fits nowhere.
    unspecified: bool,
}

/// A type annotation of ours, or one whose type cannot be read, and where it is.
struct Note<'a> {
    /// Whether it is `@Nullable` and not `@NonNull`; `None` where its type cannot be read.
    nullable: Option<bool>,
    /// The annotation's type, where it can be read.
    kind: Option<&'a [u8]>,
    target: &'a TargetType,
    path: &'a [TargetPath],
}

/// One type parameter: its bounds as annotated and, where a bound is a variable, its name.
#[derive(Debug, Clone)]
struct Variable {
    name: String,
    bounds: Vec<Written>,
    /// An annotation on a bound of it fits nowhere.
    unknown: bool,
}

#[derive(Debug)]
struct Member {
    name: MethodName,
    /// `None` for a primitive or `void`; otherwise what is written.
    parameters: Vec<Option<Written>>,
    returns: Option<Written>,
    positions: Vec<Option<usize>>,
    mark: Option<bool>,
    variables: Vec<Variable>,
    synthetic: bool,
    lambda: bool,
    has_code: bool,
    /// Whether it is annotated `Generated`, or is a lambda's body in a method that is.
    generated: bool,
}

#[derive(Debug)]
struct Class {
    name: String,
    mark: Option<bool>,
    generated: bool,
    outer: Option<String>,
    enclosing: Option<(String, Option<MethodName>)>,
    synthetic: bool,
    variables: Vec<Variable>,
    fields: Vec<((String, String), Option<Written>)>,
    /// The fields of [`ClassNullness::contents_not_null`], if the class is marked.
    contents: Vec<(String, String)>,
    methods: Vec<Member>,
    ignored: usize,
}

/// Whether `@NullMarked` or `@NullUnmarked` is on a declaration. One with both has neither.
fn mark(cf: &ClassFile, attributes: &[Attribute], ignored: &mut usize) -> Option<bool> {
    let mut marked = false;
    let mut unmarked = false;
    for attribute in attributes {
        if let Attribute::RuntimeVisibleAnnotations { annotations, .. } = attribute {
            for annotation in annotations {
                match cf.constant_pool.try_get_utf8(annotation.type_index) {
                    Ok(kind) => {
                        marked |= *kind == NULL_MARKED;
                        unmarked |= *kind == NULL_UNMARKED;
                    }
                    Err(_) => *ignored += 1,
                }
            }
        }
    }
    (marked != unmarked).then_some(marked)
}

fn notes<'a>(cf: &'a ClassFile, attributes: &'a [Attribute]) -> Vec<Note<'a>> {
    let mut notes = Vec::new();
    for attribute in attributes {
        let (type_annotations, visible) = match attribute {
            Attribute::RuntimeVisibleTypeAnnotations {
                type_annotations, ..
            } => (type_annotations, true),
            Attribute::RuntimeInvisibleTypeAnnotations {
                type_annotations, ..
            } => (type_annotations, false),
            _ => continue,
        };
        for TypeAnnotation {
            target_type,
            type_path,
            type_index,
            ..
        } in type_annotations
        {
            let (nullable, kind) = match cf.constant_pool.try_get_utf8(*type_index) {
                Ok(kind) if is_named(kind.as_bytes(), "Nullable") => {
                    (Some(true), Some(kind.as_bytes()))
                }
                Ok(kind) if visible && *kind == NON_NULL => (Some(false), Some(kind.as_bytes())),
                Ok(_) => continue,
                Err(_) => (None, None),
            };
            notes.push(Note {
                nullable,
                kind,
                target: target_type,
                path: type_path,
            });
        }
    }
    notes
}

/// Whether a field's type `ty`, with the annotations `notes` on the field, names a last type
/// argument that isn't declared `@Nullable`.
fn contents_not_null(ty: &ReferenceType, notes: &[Note<'_>]) -> bool {
    let ReferenceType::Class(class) = ty else {
        return false;
    };
    let arguments = arguments_at(class, 0);
    matches!(
        arguments.last(),
        Some(TypeArgument::Exact(
            ReferenceType::Class(_) | ReferenceType::Array { .. }
        ))
    ) && !notes.iter().any(|note| {
        matches!(note.target, TargetType::Empty { target_type: 0x13 })
            && note.nullable != Some(false)
            // A type that is nested in an instance has a step into each enclosing one.
            && matches!(note.path, [step, inner @ ..] if step.type_path_kind == TYPE_ARGUMENT
                && usize::from(step.type_argument_index) + 1 == arguments.len()
                && inner.iter().all(|step| step.type_path_kind == INNER_TYPE))
    })
}

/// How many enclosing instances' types `name` is nested in, which is how many `INNER_TYPE` steps
/// lead to it. `None` where `entries` cannot tell, as for a local class.
fn depth(
    name: &str,
    entries: &BTreeMap<String, (Option<String>, bool)>,
    local: &dyn Fn(&str) -> Option<usize>,
) -> Option<usize> {
    let mut current = name;
    let mut steps = 0;
    // A chain visits each entry once at most; a longer one is a loop.
    for _ in 0..=entries.len() {
        match entries.get(current) {
            Some((_, true)) => return Some(steps),
            Some((Some(outer), false)) => {
                steps += 1;
                current = outer;
            }
            Some((None, false)) => return local(current).map(|more| steps + more),
            None if current.contains('$') => return local(current).map(|more| steps + more),
            None => return Some(steps),
        }
    }
    None
}

/// What a type path is walked against.
struct Walk<'a> {
    entries: &'a BTreeMap<String, (Option<String>, bool)>,
    local: &'a dyn Fn(&str) -> Option<usize>,
    /// Whether the type comes from a `Signature`, which says what type arguments there are. A
    /// descriptor does not, and `javac` writes none for a lambda's method.
    generic: bool,
}

/// The arguments of the part of `class` that is `outside` `INNER_TYPE` steps from the innermost.
fn arguments_at(class: &ClassType, outside: usize) -> &[TypeArgument] {
    match class.inner.len().checked_sub(outside) {
        None => &[],
        Some(0) => &class.arguments,
        Some(i) => &class.inner[i - 1].1,
    }
}

impl Walk<'_> {
    fn internal_name(class: &ClassType) -> String {
        class
            .inner
            .iter()
            .fold(class.name.clone(), |name, (inner, _)| {
                format!("{name}${inner}")
            })
    }

    /// The array level of `ty` that `path` annotates, `None` where it annotates something within
    /// a type argument or an enclosing type. `Err` where the path does not fit the type.
    fn level(&self, ty: &ReferenceType, path: &[TargetPath]) -> Result<Option<usize>, ()> {
        let mut rest = path;
        let (dimensions, element) = match ty {
            ReferenceType::Array {
                dimensions,
                element,
            } => (*dimensions, element.as_ref()),
            other => (0, other),
        };
        let arrays = rest
            .iter()
            .take_while(|step| step.type_path_kind == ARRAY)
            .count();
        if arrays > dimensions || (arrays < dimensions && arrays < rest.len()) {
            // Before the element is reached, only `ARRAY` steps apply.
            return Err(());
        }
        if arrays < dimensions {
            return Ok(Some(arrays));
        }
        rest = &rest[arrays..];
        let inner = rest
            .iter()
            .take_while(|step| step.type_path_kind == INNER_TYPE)
            .count();
        rest = &rest[inner..];
        let class = match element {
            ReferenceType::Class(class) => class,
            ReferenceType::Variable(_) | ReferenceType::Primitive(_) => {
                return match (inner, rest.is_empty()) {
                    (0, true) => Ok(Some(dimensions)),
                    _ => Err(()),
                };
            }
            ReferenceType::Array { .. } => return Err(()),
        };
        let depth = depth(&Self::internal_name(class), self.entries, self.local).ok_or(())?;
        if inner > depth {
            return Err(());
        }
        let Some(step) = rest.first() else {
            return Ok((inner == depth).then_some(dimensions));
        };
        if step.type_path_kind != TYPE_ARGUMENT {
            return Err(());
        }
        if !self.generic {
            return Ok(None);
        };
        let argument = arguments_at(class, depth - inner)
            .get(usize::from(step.type_argument_index))
            .ok_or(())?;
        let rest = &rest[1..];
        match argument {
            TypeArgument::Exact(ty) => self.level(ty, rest).map(|_| None),
            TypeArgument::Extends(bound) | TypeArgument::Super(bound) => match rest.split_first() {
                None => Ok(None),
                Some((step, rest)) if step.type_path_kind == WILDCARD => {
                    self.level(bound, rest).map(|_| None)
                }
                Some(_) => Err(()),
            },
            TypeArgument::Any if rest.is_empty() => Ok(None),
            TypeArgument::Any => Err(()),
        }
    }

    /// What `notes`, the type annotations, and `declared`, the types of the `Nullable`
    /// annotations on the declaration, say of `ty`. `None` for a primitive.
    fn written<'n>(
        &self,
        ty: &ReferenceType,
        notes: impl Iterator<Item = &'n Note<'n>>,
        declared: &[&[u8]],
        ignored: &mut usize,
    ) -> Option<Written> {
        let (levels, variable) = match ty {
            ReferenceType::Primitive(_) => (0, None),
            ReferenceType::Class(_) => (1, None),
            ReferenceType::Variable(name) => (1, Some(name.clone())),
            ReferenceType::Array {
                dimensions,
                element,
            } => match element.as_ref() {
                ReferenceType::Primitive(_) => (*dimensions, None),
                ReferenceType::Variable(name) => (dimensions + 1, Some(name.clone())),
                _ => (dimensions + 1, None),
            },
        };
        let mut found = vec![(false, false); levels];
        let mut unspecified = false;
        // Where each `@Nullable` of the type landed.
        let mut landed = Vec::new();
        for note in notes {
            match (note.nullable, self.level(ty, note.path)) {
                (Some(nullable), Ok(level)) => {
                    if let (true, Some(kind), Some(level)) = (nullable, note.kind, level) {
                        landed.push((kind, level));
                    }
                    // An annotation on a primitive says nothing.
                    if let Some((is_nullable, is_non_null)) =
                        level.and_then(|level| found.get_mut(level))
                    {
                        *is_nullable |= nullable;
                        *is_non_null |= !nullable;
                    }
                }
                _ => {
                    *ignored += 1;
                    unspecified = true;
                }
            }
        }
        // A declaration's annotation is about the declared reference. `javac` writes one that
        // may stand on a type too to both places, and on an array type it then stands on the
        // element. Which of the two was meant can't be told, so neither is said anything of.
        for &kind in declared {
            let on_type = || landed.iter().filter(move |(of, _)| *of == kind);
            let elsewhere = on_type().next().is_some() && on_type().all(|&(_, level)| level > 0);
            if elsewhere {
                for level in std::iter::once(0).chain(on_type().map(|&(_, level)| level)) {
                    if let Some(said) = found.get_mut(level) {
                        *said = (true, true);
                    }
                }
            } else if let Some(said) = found.first_mut() {
                said.0 = true;
            }
        }
        (levels > 0).then_some(Written {
            levels: found,
            variable,
            unspecified,
        })
    }
}

/// A Signature may refine a reference, but cannot change the descriptor's value category.
fn same_kind(signature: &ReferenceType, descriptor: &JvmType) -> bool {
    matches!(signature, ReferenceType::Primitive(_)) != matches!(descriptor, JvmType::Reference(_))
}

/// An explicit local array type use, scoped in original bytecode offsets. A missing descriptor
/// cannot distinguish an element annotation from an enclosing qualifier's annotation.
pub(crate) struct LocalArray {
    pub start: u32,
    pub end: u32,
    pub slot: usize,
    pub levels: Option<Vec<Option<Nullness>>>,
}

pub(crate) fn local_arrays(
    cf: &ClassFile,
    attributes: &[Attribute],
    files: &BTreeMap<String, &ClassFile>,
) -> Vec<LocalArray> {
    let mut targets = BTreeMap::new();
    let found = notes(cf, attributes);
    for note in &found {
        if let TargetType::LocalVar {
            local_variable_targets,
            ..
        } = note.target
        {
            for t in local_variable_targets {
                targets
                    .entry((t.start_pc, t.length, t.index))
                    .or_insert_with(Vec::new)
                    .push(note);
            }
        }
    }
    let entries = inner_entries(cf).expect("verified inner class metadata");
    let local = |name: &str| local_depth(name, files);
    targets
        .into_iter()
        .map(|((start, length, index), notes)| {
            let descriptors: BTreeSet<_> = attributes
                .iter()
                .filter_map(|a| match a {
                    Attribute::LocalVariableTable { variables, .. } => Some(variables),
                    _ => None,
                })
                .flatten()
                .filter(|v| v.start_pc == start && v.length == length && v.index == index)
                .filter_map(|v| cf.constant_pool.try_get_utf8(v.descriptor_index).ok())
                .map(|d| d.to_rust_string())
                .collect();
            let levels = if descriptors.len() == 1 {
                descriptors
                    .first()
                    .and_then(|d| parse_field_descriptor(d).ok())
                    .and_then(|ty| {
                        let walk = Walk {
                            entries: &entries,
                            local: &local,
                            generic: false,
                        };
                        walk.written(&erased(&ty), notes.into_iter(), &[], &mut 0)
                            .and_then(|written| {
                                (!written.unspecified).then(|| {
                                    written
                                        .levels
                                        .into_iter()
                                        .map(|pair| match pair {
                                            (true, false) => Some(Nullness::Nullable),
                                            (false, true) => Some(Nullness::NonNull),
                                            (true, true) => Some(Nullness::Unspecified),
                                            _ => None,
                                        })
                                        .collect()
                                })
                            })
                    })
            } else {
                None
            };
            LocalArray {
                start: u32::from(start),
                end: u32::from(start) + u32::from(length),
                slot: usize::from(index),
                levels,
            }
        })
        .collect()
}

/// The type a descriptor names, as a signature would.
fn erased(ty: &JvmType) -> ReferenceType {
    let class = |name: &str| {
        ReferenceType::Class(ClassType {
            name: name.to_owned(),
            arguments: Vec::new(),
            inner: Vec::new(),
        })
    };
    match ty {
        JvmType::Reference(name) if name.starts_with('[') => {
            let dimensions = name.len() - name.trim_start_matches('[').len();
            let element = &name[dimensions..];
            let element = match element.strip_prefix('L') {
                Some(name) => class(name.trim_end_matches(';')),
                None => ReferenceType::Primitive(
                    element
                        .chars()
                        .next()
                        .expect("a parsed array has an element"),
                ),
            };
            ReferenceType::Array {
                dimensions,
                element: Box::new(element),
            }
        }
        JvmType::Reference(name) => class(name),
        _ => ReferenceType::Primitive('I'),
    }
}

/// The signature of a declaration, if it has one.
fn signature_of(cf: &ClassFile, attributes: &[Attribute]) -> Result<Option<String>, FrontendError> {
    for attribute in attributes {
        if let Attribute::Signature {
            signature_index, ..
        } = attribute
        {
            let text = cf.constant_pool.try_get_utf8(*signature_index)?;
            return Ok(Some(text.to_rust_string()));
        }
    }
    Ok(None)
}

/// The type parameters of one declaration with what `notes` say of their bounds.
fn variables(
    walk: &Walk,
    parameters: &[TypeParameter],
    notes: &[Note],
    target: u8,
    ignored: &mut usize,
) -> Vec<Variable> {
    // `bound_index` 0 is the class bound, which may be left out.
    let slot = |parameter: &TypeParameter, bound: u8| {
        usize::from(bound)
            .checked_sub(usize::from(!parameter.has_class_bound))
            .filter(|&slot| slot < parameter.bounds.len())
    };
    // An annotation on a parameter that is not there may have meant any of them.
    let mut all_unknown = false;
    let mut unknown = BTreeSet::new();
    for note in notes {
        if let TargetType::TypeParameterBound {
            target_type,
            type_parameter_index,
            bound_index,
        } = note.target
            && *target_type == target
        {
            let index = usize::from(*type_parameter_index);
            match parameters.get(index) {
                Some(parameter) if slot(parameter, *bound_index).is_some() => {}
                Some(_) => {
                    *ignored += 1;
                    unknown.insert(index);
                }
                None => {
                    *ignored += 1;
                    all_unknown = true;
                }
            }
        }
    }
    let mut out = Vec::with_capacity(parameters.len());
    for (index, parameter) in parameters.iter().enumerate() {
        let mut bounds = Vec::with_capacity(parameter.bounds.len());
        for (position, bound) in parameter.bounds.iter().enumerate() {
            let on_bound = notes.iter().filter(|note| {
                matches!(note.target, TargetType::TypeParameterBound {
                    target_type,
                    type_parameter_index,
                    bound_index,
                } if *target_type == target
                    && usize::from(*type_parameter_index) == index
                    && slot(parameter, *bound_index) == Some(position))
            });
            bounds.extend(walk.written(bound, on_bound, &[], ignored));
        }
        out.push(Variable {
            name: parameter.name.clone(),
            unknown: all_unknown
                || unknown.contains(&index)
                || bounds.iter().any(|bound| bound.unspecified),
            bounds,
        });
    }
    out
}

/// The annotations of `notes` whose target `fits` does not allow where they are. A class file
/// puts each kind of target in one kind of place (JVMS 4.7.20).
fn misplaced(notes: &[Note], fits: impl Fn(u8) -> bool) -> usize {
    notes
        .iter()
        .filter(|note| !fits(note.target.target_type()))
        .count()
}

/// The `InnerClasses` entries: each class's outer class and whether it is static.
fn inner_entries(
    cf: &ClassFile,
) -> Result<BTreeMap<String, (Option<String>, bool)>, FrontendError> {
    let cp = &cf.constant_pool;
    let mut entries = BTreeMap::new();
    for attribute in &cf.attributes {
        if let Attribute::InnerClasses { classes, .. } = attribute {
            for inner in classes {
                let name = cp.try_get_class(inner.class_info_index)?.to_rust_string();
                let outer = match inner.outer_class_info_index {
                    0 => None,
                    index => Some(cp.try_get_class(index)?.to_rust_string()),
                };
                let is_static = inner
                    .access_flags
                    .intersects(NestedClassAccessFlags::STATIC | NestedClassAccessFlags::INTERFACE);
                entries.insert(name, (outer, is_static));
            }
        }
    }
    Ok(entries)
}

/// The `MethodParameters` flags, where they are given for each parameter of the descriptor.
fn parameter_flags(method: &Method, count: usize) -> Option<Vec<MethodParameterAccessFlags>> {
    method
        .attributes
        .iter()
        .find_map(|attribute| match attribute {
            Attribute::MethodParameters { parameters, .. } if parameters.len() == count => {
                Some(parameters.iter().map(|p| p.access_flags).collect())
            }
            _ => None,
        })
}

/// How many parameters each lambda body of `cf` has of its own, by name and descriptor. The
/// ones before them are what it captures.
fn lambda_arities(
    cf: &ClassFile,
    class: &str,
) -> Result<BTreeMap<MethodName, usize>, FrontendError> {
    let cp = &cf.constant_pool;
    let mut arities = BTreeMap::new();
    for attribute in &cf.attributes {
        let Attribute::BootstrapMethods { methods, .. } = attribute else {
            continue;
        };
        for bootstrap in methods {
            // `LambdaMetafactory`'s: the interface method's type, the implementation, and the
            // type it is used at.
            let &[_, implementation, used_at, ..] = bootstrap.arguments.as_slice() else {
                continue;
            };
            let (Some(Constant::MethodHandle { .. }), Some(&Constant::MethodType(used_at))) =
                (cp.get(implementation), cp.get(used_at))
            else {
                continue;
            };
            let (_, &reference) = cp.try_get_method_handle(implementation)?;
            let (owner, name_and_type) = match cp.get(reference) {
                Some(Constant::MethodRef {
                    class_index,
                    name_and_type_index,
                })
                | Some(Constant::InterfaceMethodRef {
                    class_index,
                    name_and_type_index,
                }) => (*class_index, *name_and_type_index),
                _ => continue,
            };
            if cp.try_get_class(owner)?.to_rust_string() != class {
                continue;
            }
            let (name, descriptor) = cp.try_get_name_and_type(name_and_type)?;
            let name = MethodName {
                name: cp.try_get_utf8(*name)?.to_rust_string(),
                descriptor: cp.try_get_utf8(*descriptor)?.to_rust_string(),
            };
            let used_at = cp.try_get_utf8(used_at)?.to_rust_string();
            arities.insert(name, parse_method_descriptor(&used_at)?.params.len());
        }
    }
    Ok(arities)
}

/// Whether the local or anonymous class `cf` has an enclosing instance. `None` where that takes
/// a class file that `files` does not have.
fn has_enclosing_instance(cf: &ClassFile, files: &Files) -> Option<bool> {
    let cp = &cf.constant_pool;
    let constructors = || {
        cf.methods.iter().filter(|method| {
            cp.try_get_utf8(method.name_index)
                .is_ok_and(|name| name.to_rust_string() == "<init>")
        })
    };
    // `javac` marks the enclosing instance's parameter as mandated.
    for attribute in constructors().flat_map(|method| &method.attributes) {
        if let Attribute::MethodParameters { parameters, .. } = attribute {
            return Some(parameters.first().is_some_and(|p| {
                p.access_flags
                    .contains(MethodParameterAccessFlags::MANDATED)
            }));
        }
    }
    // Without them, as from an older `javac`: a constructor takes the enclosing class first,
    // and the class is not declared in a static method.
    let (class_index, method_index) = cf.attributes.iter().find_map(|a| match a {
        Attribute::EnclosingMethod {
            class_index,
            method_index,
            ..
        } => Some((*class_index, *method_index)),
        _ => None,
    })?;
    let outer = cp.try_get_class(class_index).ok()?.to_rust_string();
    let first = format!("(L{outer};");
    if !constructors().any(|method| {
        cp.try_get_utf8(method.descriptor_index)
            .is_ok_and(|d| d.to_rust_string().starts_with(&first))
    }) {
        return Some(false);
    }
    if method_index == 0 {
        // Initializers share the same EnclosingMethod form. Only a creation in a constructor
        // proves an instance context; a creation in <clinit> proves a static context.
        let enclosing = files.get(&outer)?;
        let name = cf.class_name().ok()?.to_rust_string();
        let mut context = None;
        for method in &enclosing.methods {
            let host = enclosing
                .constant_pool
                .try_get_utf8(method.name_index)
                .ok()?;
            if !matches!(host.to_rust_string().as_str(), "<init>" | "<clinit>") {
                continue;
            }
            let creates = method.attributes.iter().any(|a| match a {
                Attribute::Code { code, .. } => code.iter().any(|i| match i {
                    ristretto_classfile::attributes::Instruction::New(index) => enclosing
                        .constant_pool
                        .try_get_class(*index)
                        .is_ok_and(|n| n.to_rust_string() == name),
                    _ => false,
                }),
                _ => false,
            });
            if creates {
                let instance = host.to_rust_string() == "<init>";
                if context.is_some_and(|previous| previous != instance) {
                    return None;
                }
                context = Some(instance);
            }
        }
        return context;
    }
    let (name, descriptor) = cp.try_get_name_and_type(method_index).ok()?;
    let name = cp.try_get_utf8(*name).ok()?;
    let descriptor = cp.try_get_utf8(*descriptor).ok()?;
    let outer = files.get(&outer)?;
    let method = outer.methods.iter().find(|method| {
        let is = |index, text| {
            outer
                .constant_pool
                .try_get_utf8(index)
                .is_ok_and(|t| t == text)
        };
        is(method.name_index, name) && is(method.descriptor_index, descriptor)
    })?;
    Some(!method.access_flags.contains(MethodAccessFlags::STATIC))
}

/// The depth of the local class `name`, as [`depth`] counts it.
fn local_depth(name: &str, files: &Files) -> Option<usize> {
    let mut current = name.to_owned();
    // Each step goes to an enclosing class; a longer chain than the program is a loop.
    for steps in 0..files.len() {
        let cf = files.get(&current)?;
        match inner_entries(cf).ok()?.get(&current) {
            Some((_, true)) | None => return Some(steps),
            Some((Some(outer), false)) => current = outer.clone(),
            Some((None, false)) => {
                if !has_enclosing_instance(cf, files)? {
                    return Some(steps);
                }
                current = enclosing_class(cf)?;
            }
        }
    }
    None
}

impl Class {
    /// Reads `cf`, one of the program's class files `files`.
    fn read(cf: &ClassFile, files: &Files) -> Result<Self, FrontendError> {
        let local = |name: &str| local_depth(name, files);
        let local: &dyn Fn(&str) -> Option<usize> = &local;
        let cp = &cf.constant_pool;
        let name = cf.class_name()?.to_rust_string();
        let entries = inner_entries(cf)?;
        let outer = entries.get(&name).and_then(|(outer, _)| outer.clone());
        let mut enclosing = None;
        for attribute in &cf.attributes {
            if let Attribute::EnclosingMethod {
                class_index,
                method_index,
                ..
            } = attribute
            {
                let method = match *method_index {
                    0 => None,
                    index => {
                        let (name, descriptor) = cp.try_get_name_and_type(index)?;
                        Some(MethodName {
                            name: cp.try_get_utf8(*name)?.to_rust_string(),
                            descriptor: cp.try_get_utf8(*descriptor)?.to_rust_string(),
                        })
                    }
                };
                enclosing = Some((cp.try_get_class(*class_index)?.to_rust_string(), method));
            }
        }
        let mut ignored = 0;
        let class_notes = notes(cf, &cf.attributes);
        ignored += misplaced(&class_notes, |target| matches!(target, 0x00 | 0x10 | 0x11));
        let generic = signature_of(cf, &cf.attributes)?.and_then(|s| class_signature(&s).ok());
        let walk = Walk {
            entries: &entries,
            local,
            generic: true,
        };
        let class_variables = variables(
            &walk,
            generic.as_ref().map_or(&[][..], |s| &s.parameters),
            &class_notes,
            0x11,
            &mut ignored,
        );

        let mut fields = Vec::with_capacity(cf.fields.len());
        let mut contents = Vec::new();
        for field in &cf.fields {
            if field.access_flags.contains(FieldAccessFlags::SYNTHETIC) {
                continue;
            }
            let field_name = cp.try_get_utf8(field.name_index)?.to_rust_string();
            let descriptor = cp.try_get_utf8(field.descriptor_index)?.to_rust_string();
            let signature =
                signature_of(cf, &field.attributes)?.and_then(|s| field_signature(&s).ok());
            let walk = Walk {
                entries: &entries,
                local,
                generic: true,
            };
            let erasure = parse_field_descriptor(&descriptor)?;
            let ty = signature
                .filter(|ty| same_kind(ty, &erasure))
                .unwrap_or_else(|| erased(&erasure));
            let found = notes(cf, &field.attributes);
            let strays = misplaced(&found, |target| target == 0x13);
            ignored += strays;
            let on_field = found
                .iter()
                .filter(|n| matches!(n.target, TargetType::Empty { target_type: 0x13 }));
            let declared = nullables(cf, declaration_annotations(&field.attributes));
            let mut written = walk.written(&ty, on_field, &declared, &mut ignored);
            if let Some(written) = &mut written {
                written.unspecified |= strays > 0;
            }
            let holds = signature_of(cf, &field.attributes)?
                .and_then(|s| field_signature(&s).ok())
                .is_some_and(|ty| contents_not_null(&ty, &found));
            if holds {
                contents.push((field_name.clone(), descriptor.clone()));
            }
            fields.push(((field_name, descriptor), written));
        }

        let arities = lambda_arities(cf, &name)?;
        let is_record = cf
            .super_class
            .ne(&0)
            .then(|| cp.try_get_class(cf.super_class))
            .transpose()?
            .is_some_and(|s| s.to_rust_string() == "java/lang/Record");
        let is_enum = cf.access_flags.contains(ClassAccessFlags::ENUM);
        // An anonymous class's constructor is `javac`'s, and nobody declares its parameters.
        let anonymous = enclosing.is_some()
            && cf.attributes.iter().any(|a| match a {
                Attribute::InnerClasses { classes, .. } => classes.iter().any(|c| {
                    c.name_index == 0
                        && cp
                            .try_get_class(c.class_info_index)
                            .is_ok_and(|n| n.to_rust_string() == name)
                }),
                _ => false,
            });
        let outer_instance = match entries.get(&name) {
            Some((Some(_), is_static)) => !is_static,
            Some((None, false)) => has_enclosing_instance(cf, files) == Some(true),
            _ => false,
        };

        let mut methods = Vec::with_capacity(cf.methods.len());
        for method in &cf.methods {
            let method_name = cp.try_get_utf8(method.name_index)?.to_rust_string();
            let descriptor = cp.try_get_utf8(method.descriptor_index)?.to_rust_string();
            let erasure = parse_method_descriptor(&descriptor)?;
            let count = erasure.params.len();
            let synthetic = method
                .access_flags
                .intersects(MethodAccessFlags::SYNTHETIC | MethodAccessFlags::BRIDGE);
            let lambda = synthetic
                && method_name.starts_with("lambda$")
                && !method.access_flags.contains(MethodAccessFlags::BRIDGE);
            let constructor = method_name == "<init>";
            let id = MethodName {
                name: method_name.clone(),
                descriptor,
            };
            let has_code = !method
                .access_flags
                .intersects(MethodAccessFlags::ABSTRACT | MethodAccessFlags::NATIVE);
            // `javac` copies annotations to a bridge, whose own types they need not fit.
            if synthetic && !lambda {
                let undeclared = |ty: &JvmType| {
                    let walk = Walk {
                        entries: &entries,
                        local,
                        generic: false,
                    };
                    let mut written = walk.written(&erased(ty), std::iter::empty(), &[], &mut 0)?;
                    written.unspecified = true;
                    Some(written)
                };
                methods.push(Member {
                    name: id,
                    parameters: erasure.params.iter().map(undeclared).collect(),
                    returns: erasure.return_type.as_ref().and_then(undeclared),
                    positions: vec![None; count],
                    mark: None,
                    variables: Vec::new(),
                    synthetic,
                    lambda,
                    has_code,
                    generated: false,
                });
                continue;
            }
            let signature =
                signature_of(cf, &method.attributes)?.and_then(|s| method_signature(&s).ok());

            // The positions in the descriptor of the parameters that the source declares, which
            // `formal_parameter_index` counts.
            let flags = parameter_flags(method, count);
            // With no parameter metadata, synthetic capture fields do not identify which
            // constructor parameters were written in source. None of those references is a proof.
            let unknown_captures = constructor
                && enclosing.is_some()
                && flags.is_none()
                && signature.is_none()
                && cf
                    .fields
                    .iter()
                    .any(|f| f.access_flags.contains(FieldAccessFlags::SYNTHETIC));
            let declared: Vec<usize> = if lambda {
                let own = arities.get(&id).copied().unwrap_or(count).min(count);
                (count - own..count).collect()
            } else if constructor && anonymous {
                Vec::new()
            } else if let Some(flags) = flags {
                (0..count)
                    .filter(|&i| {
                        // A compact record constructor's parameters are mandated and counted.
                        let outer_this = i == 0
                            && constructor
                            && !is_record
                            && flags[i].contains(MethodParameterAccessFlags::MANDATED);
                        !outer_this && !flags[i].contains(MethodParameterAccessFlags::SYNTHETIC)
                    })
                    .collect()
            } else {
                let added = match () {
                    () if constructor && is_enum => 2,
                    () if constructor && outer_instance => 1,
                    () => 0,
                };
                (added.min(count)..count).collect()
            };

            let found = notes(cf, &method.attributes);
            let strays = misplaced(&found, |target| matches!(target, 0x01 | 0x12 | 0x14..=0x17));
            ignored += strays;
            // An index past the parameters may have meant any of them.
            let past = found
                .iter()
                .filter(|note| {
                    matches!(note.target, TargetType::FormalParameter {
                        formal_parameter_index, ..
                    } if usize::from(*formal_parameter_index) >= declared.len())
                })
                .count();
            ignored += past;
            let walk = Walk {
                entries: &entries,
                local,
                // `javac` writes no `Signature` for a lambda's method.
                generic: !lambda,
            };
            let method_variables = variables(
                &walk,
                signature.as_ref().map_or(&[][..], |s| &s.type_parameters),
                &found,
                0x12,
                &mut ignored,
            );

            // The declaration annotations of the parameters. A table has an entry for each
            // parameter of the descriptor, or, as `javac` writes it, for each that the
            // source declares, which the `Signature` counts where nothing else does. One of
            // another length says nothing of where its entries go.
            let tables: Vec<_> = method
                .attributes
                .iter()
                .filter_map(|attribute| match attribute {
                    Attribute::RuntimeVisibleParameterAnnotations {
                        parameter_annotations,
                        ..
                    }
                    | Attribute::RuntimeInvisibleParameterAnnotations {
                        parameter_annotations,
                        ..
                    } => Some(parameter_annotations),
                    _ => None,
                })
                .collect();
            let written = signature.as_ref().map(|s| s.parameters.len());
            // Where an entry of a table of `length` stands for the parameter at `position` of
            // the descriptor, the `index`th that the source declares.
            let entry = |length: usize, position: usize, index: Option<usize>| {
                if length == declared.len() {
                    index
                } else if length == count {
                    Some(position)
                } else {
                    index.filter(|&i| Some(length) == written && i < length)
                }
            };
            let lost = tables.iter().any(|table| {
                table.len() != declared.len()
                    && Some(table.len()) != written
                    && table.len() != count
                    && !nullables(cf, table.iter().flat_map(|entry| &entry.annotations)).is_empty()
            });

            let mut parameters = vec![None; count];
            for (position, ty) in erasure.params.iter().enumerate() {
                let index = declared.iter().position(|&p| p == position);
                // A signature lists what the source declares, or every parameter.
                let generic = signature.as_ref().and_then(|s| {
                    if s.parameters.len() == count {
                        Some(&s.parameters[position])
                    } else {
                        index.and_then(|i| s.parameters.get(i))
                    }
                });
                // What the signature of a capturing class's constructor leaves out is captured.
                let captured = signature.is_some() && generic.is_none();
                let on_parameter = found.iter().filter(|n| {
                    index.is_some()
                        && matches!(n.target, TargetType::FormalParameter {
                            formal_parameter_index, ..
                        } if Some(usize::from(*formal_parameter_index)) == index)
                });
                let fallback = erased(ty);
                let ty = generic
                    .filter(|ty| same_kind(ty, &erasure.params[position]))
                    .unwrap_or(&fallback);
                // An annotation on what the signature leaves out has nothing to fit.
                if captured {
                    ignored += on_parameter.clone().count();
                }
                let annotated: Vec<&[u8]> = tables
                    .iter()
                    .filter_map(|table| {
                        let at = entry(table.len(), position, index)?;
                        Some(nullables(cf, table[at].annotations.iter()))
                    })
                    .flatten()
                    .collect();
                let written = if captured {
                    walk.written(ty, std::iter::empty(), &[], &mut ignored)
                } else {
                    walk.written(ty, on_parameter, &annotated, &mut ignored)
                };
                parameters[position] = written.map(|mut written| {
                    written.unspecified |= index.is_none()
                        || captured
                        || unknown_captures
                        || past > 0
                        || strays > 0
                        || lost;
                    written
                });
            }

            let on_return = found
                .iter()
                .filter(|n| matches!(n.target, TargetType::Empty { target_type: 0x14 }));
            let returns = match &erasure.return_type {
                // A constructor's annotation is on the type it makes.
                None => {
                    if !constructor {
                        ignored += on_return.count();
                    }
                    None
                }
                Some(ty) => {
                    let generic = signature.as_ref().and_then(|s| s.result.as_ref());
                    let fallback = erased(ty);
                    let ty = generic
                        .filter(|generic| same_kind(generic, ty))
                        .unwrap_or(&fallback);
                    let declared = nullables(cf, declaration_annotations(&method.attributes));
                    let written = walk.written(ty, on_return, &declared, &mut ignored);
                    written.map(|mut written| {
                        written.unspecified |= strays > 0;
                        written
                    })
                }
            };

            methods.push(Member {
                name: id,
                parameters,
                returns,
                positions: (0..count)
                    .map(|position| declared.iter().position(|&p| p == position))
                    .collect(),
                mark: mark(cf, &method.attributes, &mut ignored),
                variables: method_variables,
                synthetic,
                lambda,
                has_code,
                generated: is_generated(cf, &method.attributes),
            });
        }
        spread_generated(cf, &name, &mut methods)?;

        Ok(Self {
            mark: mark(cf, &cf.attributes, &mut ignored),
            synthetic: cf.access_flags.contains(ClassAccessFlags::SYNTHETIC),
            generated: is_generated(cf, &cf.attributes),
            name,
            outer,
            enclosing,
            variables: class_variables,
            fields,
            contents,
            methods,
            ignored,
        })
    }

    fn method(&self, name: &MethodName) -> Option<&Member> {
        self.methods.iter().find(|m| m.name == *name)
    }
}

/// Marks the bodies of the lambdas that the generated `methods` of the class `class` make, and
/// of the lambdas in those: the ones whose method handle such a method's code names.
fn spread_generated(
    cf: &ClassFile,
    class: &str,
    methods: &mut [Member],
) -> Result<(), FrontendError> {
    let mut pending: Vec<usize> = (0..methods.len())
        .filter(|&at| methods[at].generated)
        .collect();
    if pending.is_empty() {
        return Ok(());
    }
    let cp = &cf.constant_pool;
    let Some(bootstraps) = cf.attributes.iter().find_map(|a| match a {
        Attribute::BootstrapMethods { methods, .. } => Some(methods),
        _ => None,
    }) else {
        return Ok(());
    };
    // `methods` has one entry for each of the class file's, in order.
    while let Some(at) = pending.pop() {
        let code = cf.methods[at].attributes.iter().find_map(|a| match a {
            Attribute::Code { code, .. } => Some(code),
            _ => None,
        });
        for instruction in code.into_iter().flatten() {
            let Instruction::Invokedynamic(index) = instruction else {
                continue;
            };
            let Some(Constant::InvokeDynamic {
                bootstrap_method_attr_index,
                ..
            }) = cp.get(*index)
            else {
                continue;
            };
            let Some(bootstrap) = bootstraps.get(usize::from(*bootstrap_method_attr_index)) else {
                continue;
            };
            for &argument in &bootstrap.arguments {
                let Some(&Constant::MethodHandle {
                    reference_index, ..
                }) = cp.get(argument)
                else {
                    continue;
                };
                let (owner, name_and_type) = match cp.get(reference_index) {
                    Some(&Constant::MethodRef {
                        class_index,
                        name_and_type_index,
                    })
                    | Some(&Constant::InterfaceMethodRef {
                        class_index,
                        name_and_type_index,
                    }) => (class_index, name_and_type_index),
                    _ => continue,
                };
                if cp.try_get_class(owner)?.to_rust_string() != class {
                    continue;
                }
                let (name, descriptor) = cp.try_get_name_and_type(name_and_type)?;
                let name = cp.try_get_utf8(*name)?.to_rust_string();
                let descriptor = cp.try_get_utf8(*descriptor)?.to_rust_string();
                if let Some(body) = methods.iter().position(|m| {
                    m.lambda && m.name.name == name && m.name.descriptor == descriptor
                }) && !methods[body].generated
                {
                    methods[body].generated = true;
                    pending.push(body);
                }
            }
        }
    }
    Ok(())
}

/// The name of the method that the lambda body `name` is written in: `lambda$m$0` is in `m`, and
/// `javac` calls a constructor `new` there and a static initializer `static`.
fn lambda_hosts<'c>(class: &'c Class, name: &str) -> impl Iterator<Item = &'c Member> {
    let mut rest = name.strip_prefix("lambda$").unwrap_or(name);
    let mut hosts = Vec::new();
    // A serializable lambda's name has a hash before its number.
    while hosts.is_empty()
        && let Some((head, _)) = rest.rsplit_once('$')
    {
        rest = head;
        let host = match rest {
            "new" => "<init>",
            "static" => "<clinit>",
            other => other,
        };
        hosts = class
            .methods
            .iter()
            .filter(|m| !m.synthetic && m.name.name == host)
            .collect();
    }
    hosts.into_iter()
}

/// The marks and type variables of a program's classes, and what encloses each.
struct Program<'a> {
    classes: &'a BTreeMap<String, Class>,
    /// The classes of a folder or jar whose `module-info.class` is marked.
    module_marked: &'a BTreeSet<String>,
}

impl<'a> Program<'a> {
    /// The class and, where one is named, the method that directly encloses `class`.
    fn around(&self, class: &'a Class) -> Option<(&'a Class, Option<&'a Member>)> {
        match &class.enclosing {
            Some((outer, method)) => {
                let outer = self.classes.get(outer)?;
                Some((outer, method.as_ref().and_then(|m| outer.method(m))))
            }
            None => Some((self.classes.get(class.outer.as_ref()?)?, None)),
        }
    }

    /// `class`, then each class around it, each with the method between it and the one before.
    fn scopes(&self, class: &'a Class) -> impl Iterator<Item = (&'a Class, Option<&'a Member>)> {
        // A chain visits each class once at most; a longer one is a loop.
        std::iter::successors(Some((class, None)), |&(class, _)| self.around(class))
            .take(self.classes.len())
    }

    fn marked(&self, class: &'a Class) -> bool {
        let mut last = class;
        for (scope, method) in self.scopes(class) {
            if let Some(mark) = method.and_then(|m| m.mark).or(scope.mark) {
                return mark;
            }
            last = scope;
        }
        let package = match last.name.rsplit_once('/') {
            Some((package, _)) => format!("{package}/package-info"),
            None => "package-info".to_owned(),
        };
        self.classes
            .get(&package)
            .and_then(|info| info.mark)
            .unwrap_or_else(|| self.module_marked.contains(&class.name))
    }

    /// Whether `method` of `class` is generated code, or written inside some.
    fn generated(&self, class: &'a Class, method: &'a Member) -> bool {
        method.generated
            || self
                .scopes(class)
                .any(|(scope, between)| scope.generated || between.is_some_and(|m| m.generated))
    }

    fn method_marked(&self, class: &'a Class, method: &'a Member) -> bool {
        if let Some(mark) = method.mark {
            return mark;
        }
        if method.lambda {
            let mut hosts = lambda_hosts(class, &method.name.name)
                .map(|host| host.mark.unwrap_or_else(|| self.marked(class)));
            if let Some(first) = hosts.next()
                && hosts.all(|other| other == first)
            {
                return first;
            }
        }
        self.marked(class)
    }

    /// Whether the type variable `name`, seen from `method` of `class`, excludes null. `seen`
    /// holds the variables on the way here.
    fn excludes_null(
        &self,
        class: &'a Class,
        method: Option<&'a Member>,
        name: &str,
        seen: &mut BTreeSet<String>,
    ) -> bool {
        if !seen.insert(name.to_owned()) {
            return false;
        }
        let mut inside = method;
        for (scope, between) in self.scopes(class) {
            // The method that encloses the class before this one.
            inside = inside.or(between);
            let of_method = inside.and_then(|m| {
                let variable = m.variables.iter().find(|v| v.name == name)?;
                Some((variable, self.method_marked(scope, m), Some(m)))
            });
            let found = of_method.or_else(|| {
                let variable = scope.variables.iter().find(|v| v.name == name)?;
                Some((variable, self.marked(scope), None))
            });
            if let Some((variable, marked, method)) = found {
                if variable.unknown {
                    return false;
                }
                return variable.bounds.iter().any(|bound| {
                    let (nullable, non_null) = bound.levels[0];
                    match (nullable, non_null) {
                        (false, true) => true,
                        (false, false) if marked => bound
                            .variable
                            .as_ref()
                            .is_none_or(|next| self.excludes_null(scope, method, next, seen)),
                        _ => false,
                    }
                });
            }
            inside = None;
        }
        false
    }

    fn declared(
        &self,
        written: &Written,
        marked: bool,
        class: &'a Class,
        method: Option<&'a Member>,
    ) -> Declared {
        let innermost = written.levels.len() - 1;
        let levels = written.levels.iter().enumerate().map(|(level, &said)| {
            match said {
                _ if written.unspecified => Nullness::Unspecified,
                (true, false) => Nullness::Nullable,
                (false, true) => Nullness::NonNull,
                // Both at once say nothing.
                (true, true) => Nullness::Unspecified,
                (false, false) if !marked => Nullness::Unspecified,
                (false, false) => match &written.variable {
                    Some(name)
                        if level == innermost
                            && !self.excludes_null(class, method, name, &mut BTreeSet::new()) =>
                    {
                        Nullness::Unspecified
                    }
                    _ => Nullness::NonNull,
                },
            }
        });
        Declared {
            levels: levels.collect(),
            variable: written.variable.is_some(),
            root_explicit: !written.unspecified
                && matches!(written.levels[0], (true, false) | (false, true)),
        }
    }
}

/// Whether the `module-info.class` in `bytes` is marked `@NullMarked`. One that cannot be read
/// marks nothing, and neither does an ordinary class under that name.
pub fn marks_module(bytes: &[u8]) -> bool {
    ClassFile::from_slice(bytes).is_ok_and(|cf| {
        cf.access_flags.contains(ClassAccessFlags::MODULE)
            && mark(&cf, &cf.attributes, &mut 0) == Some(true)
    })
}

/// The tables of a program: `files` are its class files, the standard library's left out.
/// `reached` holds the symbols of the methods the build can reach, or is `None` for all of them.
/// `own` says whether a class is in the project. `None` when no class has an annotation.
pub(crate) fn tables(
    files: &[&ClassFile],
    reached: Option<&dyn Fn(&str) -> bool>,
    own: &dyn Fn(&str) -> bool,
    module_marked: &BTreeSet<String>,
) -> Result<Option<NullTables>, FrontendError> {
    if module_marked.is_empty() && !files.iter().any(|cf| names_annotations(cf)) {
        return Ok(None);
    }
    let mut by_name = BTreeMap::new();
    for cf in files {
        by_name
            .entry(cf.class_name()?.to_rust_string())
            .or_insert(*cf);
    }
    let mut classes = BTreeMap::new();
    for (name, cf) in &by_name {
        classes.insert(name.clone(), Class::read(cf, &by_name)?);
    }
    if module_marked.is_empty() && !classes.values().any(has_annotation) {
        return Ok(None);
    }

    let reaches = |class: &str, method: &MethodName| {
        reached.is_none_or(|reached| {
            reached(&mangle_method_symbol(
                class,
                &method.name,
                &method.descriptor,
            ))
        })
    };
    let wanted = reachable_classes(&by_name, &classes, &reaches, reached.is_none())?;

    let program = Program {
        classes: &classes,
        module_marked,
    };
    let mut tables = NullTables::default();
    for name in &wanted {
        let class = &classes[name];
        if is_package_info(name) || class.synthetic {
            continue;
        }
        let mut table = ClassNullness {
            ignored: class.ignored,
            ..ClassNullness::default()
        };
        let class_marked = program.marked(class);
        for (field, written) in &class.fields {
            let declared = written
                .as_ref()
                .map(|w| program.declared(w, class_marked, class, None));
            table.fields.insert(field.clone(), declared);
        }
        if class_marked {
            table.contents_not_null = class.contents.iter().cloned().collect();
        }
        for method in &class.methods {
            table
                .positions
                .insert(method.name.clone(), method.positions.clone());
            let marked = program.method_marked(class, method);
            let judged = !method.synthetic || method.lambda;
            let code = match () {
                () if !marked || !judged => CodeStatus::Unspecified,
                () if own(name) => CodeStatus::Checked,
                () => CodeStatus::Declared,
            };
            // A lambda body's parameters and result say only what is written on them.
            let declare =
                |w: &Written| program.declared(w, marked && !method.lambda, class, Some(method));
            table.methods.insert(
                method.name.clone(),
                MethodNullness {
                    code,
                    parameters: method
                        .parameters
                        .iter()
                        .map(|p| p.as_ref().map(declare))
                        .collect(),
                    returns: method.returns.as_ref().map(declare),
                    counted: judged && method.has_code && reaches(name, &method.name),
                    generated: program.generated(class, method),
                },
            );
        }
        tables.classes.insert(name.clone(), table);
    }
    Ok(Some(tables))
}

fn enclosing_class(cf: &ClassFile) -> Option<String> {
    cf.attributes.iter().find_map(|a| match a {
        Attribute::EnclosingMethod { class_index, .. } => cf
            .constant_pool
            .try_get_class(*class_index)
            .ok()
            .map(|name| name.to_rust_string()),
        _ => None,
    })
}

fn has_annotation(class: &Class) -> bool {
    let said = |written: &Written| written.levels.iter().any(|&(a, b)| a || b);
    let of_variables = |variables: &[Variable]| variables.iter().any(|v| v.bounds.iter().any(said));
    class.mark.is_some()
        || class.ignored > 0
        || of_variables(&class.variables)
        || class
            .fields
            .iter()
            .any(|(_, w)| w.as_ref().is_some_and(said))
        || class.methods.iter().any(|m| {
            m.mark.is_some()
                || of_variables(&m.variables)
                || m.parameters.iter().flatten().any(said)
                || m.returns.as_ref().is_some_and(said)
        })
}

/// The classes with a reached method, the classes they name, and the supertypes of all of those.
fn reachable_classes(
    files: &Files,
    classes: &BTreeMap<String, Class>,
    reaches: &dyn Fn(&str, &MethodName) -> bool,
    all: bool,
) -> Result<BTreeSet<String>, FrontendError> {
    if all {
        return Ok(classes.keys().cloned().collect());
    }
    let mut wanted = BTreeSet::new();
    for class in classes.values() {
        if !class.methods.iter().any(|m| reaches(&class.name, &m.name)) {
            continue;
        }
        wanted.insert(class.name.clone());
        let cp = &files[&class.name].constant_pool;
        for constant in cp.iter() {
            if let Constant::Class(index) = constant {
                let named = cp.try_get_utf8(*index)?.to_rust_string();
                if classes.contains_key(&named) {
                    wanted.insert(named);
                }
            }
        }
    }
    let mut pending: Vec<String> = wanted.iter().cloned().collect();
    while let Some(name) = pending.pop() {
        let cf = files[&name];
        let supertypes = cf
            .interfaces
            .iter()
            .chain((cf.super_class != 0).then_some(&cf.super_class));
        for &index in supertypes {
            let named = cf.constant_pool.try_get_class(index)?.to_rust_string();
            if classes.contains_key(&named) && wanted.insert(named.clone()) {
                pending.push(named);
            }
        }
    }
    Ok(wanted)
}
