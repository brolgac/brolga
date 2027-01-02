//! Class declaration annotations (JVMS 4.7.16, 4.7.22). Factories contain ordinary Java
//! instructions, so the compiler sees every allocation, call, and read of an enum constant.

use crate::{
    ClassFacts, FrontendError,
    descriptor::element_class,
    handles::assembler::{
        Builder, Code, box_of, constant_name, descriptor_of, is_reference, primitive_name, returns,
    },
    hierarchy::builtin_classes,
    index::LibraryClasses,
    is_library_class,
};
use ristretto_classfile::{
    ClassAccessFlags, ClassFile, Constant, ConstantPool, FieldAccessFlags,
    MethodAccessFlags as Flags,
    attributes::{Annotation, AnnotationElement as Value, ArrayType, Attribute, Instruction as I},
};
use rustc_hash::{FxHashMap, FxHashSet};
use std::collections::BTreeMap;

pub const TABLE: &str = "brolga/internal/AnnotationTable";
pub const HELPER: &str = "brolga/internal/Annotations";
const FACTORY: &str = "brolga/internal/Annotations$Factory";
const FACTORY_PREFIX: &str = "brolga/internal/AnnotationFactory$";
const BASE: &str = "brolga/internal/AnnotationValue";
const OBJECT: &str = "java/lang/Object";
const BOXED: &str = "Ljava/lang/Object;";
const NEW_VALUE: &str = "([Ljava/lang/Object;)V";
const CONSTRUCTOR: &str = "(Ljava/lang/Class;[Ljava/lang/String;[Ljava/lang/Object;)V";
const CREATE: &str = "()Ljava/lang/annotation/Annotation;";

#[derive(Clone, Debug)]
pub struct Registration {
    pub owner: String,
    pub annotation: String,
    pub repeated: Option<String>,
}

/// The registration whose factory the class `name` is.
pub(crate) fn factory_index(name: &str) -> Option<usize> {
    name.strip_prefix(FACTORY_PREFIX)?.parse().ok()
}

pub fn is_query(name: &str, descriptor: &str) -> bool {
    match name {
        "isAnnotationPresent" => descriptor == "(Ljava/lang/Class;)Z",
        "getAnnotation" | "getDeclaredAnnotation" => {
            descriptor == "(Ljava/lang/Class;)Ljava/lang/annotation/Annotation;"
        }
        "getAnnotations" | "getDeclaredAnnotations" => {
            descriptor == "()[Ljava/lang/annotation/Annotation;"
        }
        "getAnnotationsByType" | "getDeclaredAnnotationsByType" => {
            descriptor == "(Ljava/lang/Class;)[Ljava/lang/annotation/Annotation;"
        }
        _ => false,
    }
}

/// Additional library types would renumber every program's interfaces and subtype
/// intervals, and Class.getEnumConstants would retain both meta-annotation enums.
pub(crate) fn support_class(name: &str) -> bool {
    matches!(
        name,
        TABLE
            | BASE
            | HELPER
            | FACTORY
            | "brolga/internal/Annotations$Declarations"
            | "java/lang/Deprecated"
            | "java/lang/FunctionalInterface"
            | "java/lang/EnumConstantNotPresentException"
            | "java/lang/annotation/AnnotationFormatError"
            | "java/lang/annotation/AnnotationTypeMismatchException"
            | "java/lang/annotation/IncompleteAnnotationException"
            | "java/lang/annotation/Documented"
            | "java/lang/annotation/ElementType"
            | "java/lang/annotation/Inherited"
            | "java/lang/annotation/Repeatable"
            | "java/lang/annotation/Retention"
            | "java/lang/annotation/RetentionPolicy"
            | "java/lang/annotation/Target"
    )
}

fn query_reference(pool: &ConstantPool, constant: &Constant) -> bool {
    let Constant::NameAndType {
        name_index,
        descriptor_index,
    } = constant
    else {
        return false;
    };
    let (Ok(name), Ok(desc)) = (
        pool.try_get_utf8(*name_index),
        pool.try_get_utf8(*descriptor_index),
    ) else {
        return false;
    };
    is_query(&name.to_str_lossy(), &desc.to_str_lossy())
}

/// An annotation declaration or a method override alone does not request reflection.
/// A class constant can also name one of the new library types without a query.
pub(crate) fn requested(files: &[ClassFile]) -> bool {
    files.iter().any(|cf| {
        cf.class_name()
            .is_ok_and(|n| !is_library_class(&n.to_str_lossy()))
            && cf.constant_pool.iter().any(|constant| match constant {
                Constant::Class(index) => cf.constant_pool.try_get_utf8(*index).is_ok_and(|name| {
                    element_class(&name.to_str_lossy()).is_some_and(support_class)
                }),
                Constant::Utf8(text) => {
                    let name = text.to_str_lossy();
                    (name.starts_with('(') || name.contains('<'))
                        && name.split('L').any(|part| {
                            part.split_once(';')
                                .is_some_and(|(ty, _)| support_class(ty))
                        })
                }
                _ => query_reference(&cf.constant_pool, constant),
            })
    })
}

#[derive(Default)]
pub(crate) struct Plan {
    pub table: Option<ClassFile<'static>>,
    pub classes: Vec<ClassFile<'static>>,
    pub registrations: Vec<Registration>,
}

fn declarations<'a>(cf: &'a ClassFile<'_>) -> &'a [Annotation] {
    cf.attributes
        .iter()
        .find_map(|attr| match attr {
            Attribute::RuntimeVisibleAnnotations { annotations, .. } => {
                Some(annotations.as_slice())
            }
            _ => None,
        })
        .unwrap_or_default()
}

struct Member<'a> {
    name: String,
    descriptor: String,
    default: Option<&'a Value>,
}

struct Definition<'a> {
    implementation: String,
    pool: &'a ConstantPool<'a>,
    runtime: bool,
    inherited: bool,
    container: Option<String>,
    members: Vec<Member<'a>>,
    slots: FxHashMap<String, usize>,
}

fn definition<'a>(cf: &'a ClassFile<'a>, index: usize) -> Result<Definition<'a>, FrontendError> {
    let pool = &cf.constant_pool;
    let mut def = Definition {
        implementation: format!("brolga/internal/AnnotationValue${index}"),
        pool,
        runtime: false,
        inherited: false,
        container: None,
        members: vec![],
        slots: FxHashMap::default(),
    };
    for meta in declarations(cf) {
        let value = meta
            .elements
            .iter()
            .find(|pair| {
                pool.try_get_utf8(pair.name_index)
                    .is_ok_and(|n| n == "value")
            })
            .map(|pair| &pair.value);
        match (
            pool.try_get_utf8(meta.type_index)?.to_str_lossy().as_ref(),
            value,
        ) {
            ("Ljava/lang/annotation/Inherited;", _) => def.inherited = true,
            (
                "Ljava/lang/annotation/Retention;",
                Some(Value::Enum {
                    const_name_index, ..
                }),
            ) => {
                def.runtime = pool.try_get_utf8(*const_name_index)? == "RUNTIME";
            }
            ("Ljava/lang/annotation/Repeatable;", Some(Value::Class { class_info_index })) => {
                def.container = Some(
                    constant_name(&pool.try_get_utf8(*class_info_index)?.to_str_lossy()).to_owned(),
                );
            }
            _ => {}
        }
    }
    for method in &cf.methods {
        if method.access_flags.contains(Flags::STATIC) {
            continue;
        }
        let descriptor = pool.try_get_utf8(method.descriptor_index)?.to_rust_string();
        let Some(result) = descriptor.strip_prefix("()").filter(|s| *s != "V") else {
            continue;
        };
        let name = pool.try_get_utf8(method.name_index)?.to_rust_string();
        def.slots.insert(name.clone(), def.members.len());
        def.members.push(Member {
            name,
            descriptor: result.to_owned(),
            default: method.attributes.iter().find_map(|attr| match attr {
                Attribute::AnnotationDefault { element, .. } => Some(element),
                _ => None,
            }),
        });
    }
    Ok(def)
}

/// The classes that cannot load because a library below them is missing. To an annotation they
/// are missing too. Each round but the last finds a class, so there is at most one per class.
fn without_supertypes<'a>(
    facts: &'a [ClassFacts],
    classes: &FxHashSet<&str>,
    set_aside: &FxHashSet<String>,
) -> FxHashSet<&'a str> {
    let mut lost = FxHashSet::default();
    loop {
        let before = lost.len();
        for info in facts.iter().map(|f| &f.info) {
            if is_library_class(&info.name) {
                continue;
            }
            let mut supertypes = info.super_name.iter().chain(&info.interfaces);
            if supertypes.any(|name| {
                lost.contains(name.as_str())
                    || !classes.contains(name.as_str())
                        && crate::hierarchy::optional_dependency(name, set_aside)
            }) {
                lost.insert(info.name.as_str());
            }
        }
        if lost.len() == before {
            return lost;
        }
    }
}

/// Only classes with annotation attributes need opening from the library index.
pub(crate) fn plan(
    program: &[ClassFile],
    facts: &[ClassFacts],
    library: Option<&LibraryClasses>,
    set_aside: &FxHashSet<String>,
) -> Result<Plan, FrontendError> {
    let mut plan = Plan::default();
    if !facts.iter().any(|f| f.info.name == TABLE)
        || !program.iter().any(|cf| {
            cf.class_name()
                .is_ok_and(|n| !is_library_class(&n.to_str_lossy()))
                && cf
                    .constant_pool
                    .iter()
                    .any(|c| query_reference(&cf.constant_pool, c))
        })
    {
        return Ok(plan);
    }
    let mut indexed = Vec::new();
    if let Some(lib) = library {
        for (idx, fact) in facts.iter().take(lib.len()).enumerate() {
            if fact.runtime_annotations
                || fact.info.modifiers & ClassAccessFlags::ANNOTATION.bits() != 0
            {
                indexed.push(ClassFile::from_slice(lib.bytes(idx)?)?);
            }
        }
    }
    let files = indexed.iter().chain(program);
    let mut definitions = BTreeMap::new();
    let mut containers = FxHashMap::default();
    for cf in files
        .clone()
        .filter(|cf| cf.access_flags.contains(ClassAccessFlags::ANNOTATION))
    {
        let name = cf.class_name()?.to_rust_string();
        let def = definition(cf, definitions.len())?;
        if let Some(container) = &def.container {
            containers.insert(container.clone(), name.clone());
        }
        definitions.insert(name, def);
    }
    let builtins = builtin_classes();
    let mut classes = FxHashSet::default();
    let mut constants = FxHashMap::default();
    for info in facts.iter().map(|f| &f.info).chain(builtins.values()) {
        classes.insert(info.name.as_str());
        if let Some(enumeration) = &info.enum_info {
            constants.insert(
                info.name.as_str(),
                enumeration.constants.iter().map(String::as_str).collect(),
            );
        }
    }
    for class in without_supertypes(facts, &classes, set_aside) {
        classes.remove(class);
    }
    let types = Types {
        definitions,
        classes,
        constants,
        set_aside,
    };
    for (name, def) in &types.definitions {
        // No factory creates such an annotation, and a getter would cast to the missing class.
        if types.missing_element(name).is_some() {
            continue;
        }
        let mut b = implementation(name, def)?;
        // Resolve defaults once, before the first explicit value (Activation.java).
        // Sharing avoids expanding nested defaults at every use.
        let mut defaults = Code::default();
        for (i, member) in def.members.iter().enumerate() {
            if let Some(value) = member.default {
                let mut code = Code::default();
                if let Some(failure) =
                    types.value(&mut b, &mut code, def.pool, value, &member.descriptor)?
                {
                    code.0.clear();
                    failure.emit(&mut b, &mut code, &descriptor_of(name), member)?;
                } else {
                    boxed(&mut b, &mut code, &member.descriptor)?;
                }
                let field = format!("default${i}");
                b.final_field(
                    &field,
                    BOXED,
                    FieldAccessFlags::PRIVATE | FieldAccessFlags::STATIC,
                )?;
                defaults.0.extend(code.0);
                defaults.push(I::Putstatic(b.field_ref(
                    &def.implementation,
                    &field,
                    BOXED,
                )?));
            }
        }
        if !defaults.0.is_empty() {
            defaults.push(I::Return);
            b.method(Flags::STATIC, "<clinit>", "()V", Some((defaults, 0)))?;
        }
        plan.classes.push(b.class);
    }
    let mut table = Builder::final_class(TABLE, OBJECT, &[])?;
    let mut install = Code::default();
    for cf in files {
        let pool = &cf.constant_pool;
        for annotation in declarations(cf) {
            let name = pool.try_get_utf8(annotation.type_index)?.to_rust_string();
            let name = constant_name(&name);
            let Some(def) = types.definitions.get(name).filter(|d| d.runtime) else {
                continue;
            };
            let id = plan.registrations.len();
            let factory = format!("{FACTORY_PREFIX}{id}");
            let owner = cf.class_name()?.to_rust_string();
            let repeated = containers.get(name).cloned();
            let mut add = Code::default();
            table.class_object(&mut add, &descriptor_of(&owner))?;
            table.class_object(&mut add, &descriptor_of(name))?;
            add.push(if def.inherited {
                I::Iconst_1
            } else {
                I::Iconst_0
            });
            if let Some(element) = &repeated {
                table.class_object(&mut add, &descriptor_of(element))?;
            } else {
                add.push(I::Aconst_null);
            }
            let inherited = repeated
                .as_ref()
                .is_some_and(|ty| types.definitions[ty].inherited);
            add.push(if inherited { I::Iconst_1 } else { I::Iconst_0 });
            add.push(I::New(table.class(&factory)?));
            add.push(I::Dup);
            table.call_special(&mut add, &factory, "<init>", "()V")?;
            table.call_static(&mut add, HELPER, "add", "(Ljava/lang/Class;Ljava/lang/Class;ZLjava/lang/Class;ZLbrolga/internal/Annotations$Factory;)V")?;
            add.push(I::Return);
            let method = format!("add{id}");
            table.method(Flags::STATIC, &method, "()V", Some((add, 0)))?;
            table.call_static(&mut install, TABLE, &method, "()V")?;
            plan.classes
                .push(types.factory(&factory, pool, annotation, &owner)?);
            plan.registrations.push(Registration {
                owner,
                annotation: name.to_owned(),
                repeated,
            });
        }
    }
    install.push(I::Return);
    table.method(Flags::STATIC, "install", "()V", Some((install, 0)))?;
    plan.table = Some(table.class);
    Ok(plan)
}

fn number(b: &mut Builder, n: usize) -> Result<I, FrontendError> {
    Ok(if let Ok(short) = i16::try_from(n) {
        I::Sipush(short)
    } else {
        I::Ldc_w(
            b.class
                .constant_pool
                .add_integer(i32::try_from(n).expect("class file array length fits an int"))?,
        )
    })
}

fn boxed(b: &mut Builder, code: &mut Code, desc: &str) -> Result<(), FrontendError> {
    if !is_reference(desc) {
        let wrapper = box_of(desc);
        b.call_static(code, wrapper, "valueOf", &format!("({desc})L{wrapper};"))?;
    }
    Ok(())
}

/// The typed getters copy arrays. The comparison reader uses the interface even for a
/// program's own implementation, whose getters can run arbitrary Java code.
fn implementation(name: &str, def: &Definition) -> Result<Builder, FrontendError> {
    let mut b = Builder::final_class(&def.implementation, BASE, &[name])?;
    // The names and filling of missing slots belong to the interface. A use only
    // generates instructions for the element-value pairs written in the declaration.
    let mut init = Code(vec![I::Aload_0]);
    b.class_object(&mut init, &descriptor_of(name))?;
    init.push(number(&mut b, def.members.len())?);
    init.push(I::Anewarray(b.class("java/lang/String")?));
    for (i, member) in def.members.iter().enumerate() {
        init.push(I::Dup);
        init.push(number(&mut b, i)?);
        init.push(b.text(&member.name)?);
        init.push(I::Aastore);
    }
    init.push(I::Aload_1);
    b.call_special(&mut init, BASE, "<init>", CONSTRUCTOR)?;
    for (i, member) in def.members.iter().enumerate() {
        init.push(I::Aload_1);
        init.push(number(&mut b, i)?);
        init.push(I::Aaload);
        let mut fill = Code(vec![I::Aload_1, number(&mut b, i)?]);
        if member.default.is_some() {
            fill.push(I::Getstatic(b.field_ref(
                &def.implementation,
                &format!("default${i}"),
                BOXED,
            )?));
        } else {
            Failure::Incomplete.emit(&mut b, &mut fill, &descriptor_of(name), member)?;
        }
        fill.push(I::Aastore);
        init.guarded(I::Ifnonnull, fill);
    }
    init.push(I::Return);
    b.method(Flags::PUBLIC, "<init>", NEW_VALUE, Some((init, 2)))?;
    let mut read = Code::default();
    for (i, member) in def.members.iter().enumerate() {
        let desc = &member.descriptor;
        let sig = format!("(){desc}");
        let mut get = Code(vec![I::Aload_0, number(&mut b, i)?]);
        get.push(I::Invokevirtual(b.method_ref(
            BASE,
            "element",
            "(I)Ljava/lang/Object;",
            false,
        )?));
        if is_reference(desc) {
            get.push(I::Checkcast(b.class(constant_name(desc))?));
            if desc.starts_with('[') {
                // Empty arrays are immutable and keep their identity (AnnotationElements).
                get.push(I::Dup);
                get.push(I::Arraylength);
                let copy = Code(vec![
                    I::Invokevirtual(b.method_ref(desc, "clone", "()Ljava/lang/Object;", false)?),
                    I::Checkcast(b.class(desc)?),
                ]);
                get.guarded(I::Ifeq, copy);
            }
        } else {
            let wrapper = box_of(desc);
            get.push(I::Checkcast(b.class(wrapper)?));
            let method = format!("{}Value", primitive_name(desc));
            get.push(I::Invokevirtual(
                b.method_ref(wrapper, &method, &sig, false)?,
            ));
        }
        get.push(returns(desc));
        b.method(Flags::PUBLIC, &member.name, &sig, Some((get, 1)))?;
        read.push(I::Iload_2);
        read.push(number(&mut b, i)?);
        let mut arm = Code(vec![I::Aload_1, I::Checkcast(b.class(name)?)]);
        arm.push(I::Invokeinterface(
            b.method_ref(name, &member.name, &sig, true)?,
            1,
        ));
        boxed(&mut b, &mut arm, desc)?;
        arm.push(I::Areturn);
        read.guarded(I::If_icmpne, arm);
    }
    read.push(I::New(b.class("java/lang/AssertionError")?));
    read.push(I::Dup);
    b.call_special(&mut read, "java/lang/AssertionError", "<init>", "()V")?;
    read.push(I::Athrow);
    b.method(
        Flags::PUBLIC,
        "read",
        "(Ljava/lang/Object;I)Ljava/lang/Object;",
        Some((read, 3)),
    )?;
    Ok(b)
}

struct Types<'a> {
    definitions: BTreeMap<String, Definition<'a>>,
    classes: FxHashSet<&'a str>,
    constants: FxHashMap<&'a str, FxHashSet<&'a str>>,
    set_aside: &'a FxHashSet<String>,
}

/// An element that fails when accessed (AnnotatedElement's binary compatibility rules).
enum Failure {
    Incomplete,
    Mismatch(String),
    Scalar(Code),
    NoType(String),
    NoConstant(String, String),
}

impl Failure {
    fn emit(
        &self,
        b: &mut Builder,
        c: &mut Code,
        annotation: &str,
        member: &Member,
    ) -> Result<(), FrontendError> {
        let (method, args) = match self {
            Self::Incomplete => {
                b.class_object(c, annotation)?;
                c.push(b.text(&member.name)?);
                ("incomplete", "Ljava/lang/Class;Ljava/lang/String;")
            }
            Self::Mismatch(_) | Self::Scalar(_) => {
                b.class_object(c, annotation)?;
                c.push(b.text(&member.name)?);
                b.class_object(c, &member.descriptor)?;
                if let Self::Scalar(value) = self {
                    c.0.extend(value.0.iter().cloned());
                    b.call_static(c, BASE, "found", "(Ljava/lang/Object;)Ljava/lang/String;")?;
                } else if let Self::Mismatch(found) = self {
                    c.push(b.text(found)?);
                }
                (
                    "mismatch",
                    "Ljava/lang/Class;Ljava/lang/String;Ljava/lang/Class;Ljava/lang/String;",
                )
            }
            Self::NoType(name) => {
                c.push(b.text(&name.replace('/', "."))?);
                ("missing", "Ljava/lang/String;")
            }
            Self::NoConstant(desc, name) => {
                b.class_object(c, desc)?;
                c.push(b.text(name)?);
                ("unknown", "Ljava/lang/Class;Ljava/lang/String;")
            }
        };
        b.call_static(
            c,
            BASE,
            method,
            &format!("({args})Ljava/lang/RuntimeException;"),
        )
    }
}

impl Types<'_> {
    fn factory(
        &self,
        name: &str,
        pool: &ConstantPool,
        annotation: &Annotation,
        owner: &str,
    ) -> Result<ClassFile<'static>, FrontendError> {
        let mut b = Builder::final_class(name, FACTORY, &[])?;
        let mut init = Code(vec![I::Aload_0]);
        b.call_special(&mut init, FACTORY, "<init>", "()V")?;
        init.push(I::Return);
        b.method(Flags::PUBLIC, "<init>", "()V", Some((init, 1)))?;
        let mut create = Code::default();
        // The JVM resolves every element type before it creates the annotation.
        let desc = pool.try_get_utf8(annotation.type_index)?.to_rust_string();
        let annotation_name = constant_name(&desc);
        if let Some(missing) = self.missing_element(annotation_name) {
            b.class_object(&mut create, &missing)?;
        } else {
            self.construct(&mut b, &mut create, pool, annotation)?;
            create.push(I::Areturn);
        }
        b.method(Flags::PUBLIC, "create", CREATE, Some((create, 1)))?;
        // The @Repeatable declaration exists even without any uses of the container.
        if pool.try_get_utf8(annotation.type_index)? == "Ljava/lang/annotation/Repeatable;"
            && let Some(container) = self
                .definitions
                .get(owner)
                .and_then(|d| d.container.as_deref())
        {
            let sig = format!("()[L{owner};");
            let unpack = Code(vec![
                I::Aload_1,
                I::Checkcast(b.class(container)?),
                I::Invokeinterface(b.method_ref(container, "value", &sig, true)?, 1),
                I::Areturn,
            ]);
            b.method(
                Flags::PUBLIC,
                "unpack",
                "(Ljava/lang/annotation/Annotation;)[Ljava/lang/annotation/Annotation;",
                Some((unpack, 2)),
            )?;
        }
        Ok(b.class)
    }

    /// The element type the JVM cannot find when it creates an annotation of `annotation`.
    /// JDK classes are left to the library's own missing-class handling.
    fn missing_element(&self, annotation: &str) -> Option<String> {
        self.missing_element_in(annotation, &mut FxHashSet::default())
    }

    fn missing_element_in(&self, annotation: &str, seen: &mut FxHashSet<String>) -> Option<String> {
        if !seen.insert(annotation.to_owned()) {
            return None;
        }
        let def = self.definitions.get(annotation)?;
        for member in &def.members {
            let desc = member.descriptor.as_str();
            let component = desc.trim_start_matches('[');
            if !component.starts_with('L') {
                continue;
            }
            let name = constant_name(desc);
            let class = element_class(name).expect("a reference descriptor names a class");
            if self.classes.contains(class) {
                if let Some(missing) = self.missing_element_in(class, seen) {
                    return Some(missing);
                }
            } else if crate::hierarchy::optional_dependency(class, self.set_aside) {
                return Some(desc.to_owned());
            }
        }
        None
    }

    fn construct(
        &self,
        b: &mut Builder,
        c: &mut Code,
        pool: &ConstantPool,
        annotation: &Annotation,
    ) -> Result<(), FrontendError> {
        let desc = pool.try_get_utf8(annotation.type_index)?.to_rust_string();
        let def = &self.definitions[constant_name(&desc)];
        c.push(I::New(b.class(&def.implementation)?));
        c.push(I::Dup);
        c.push(number(b, def.members.len())?);
        c.push(I::Anewarray(b.class(OBJECT)?));
        for pair in &annotation.elements {
            let name = pool.try_get_utf8(pair.name_index)?.to_str_lossy();
            // Members removed in the current version have no accessor.
            let Some(&i) = def.slots.get(name.as_ref()) else {
                continue;
            };
            let member = &def.members[i];
            c.push(I::Dup);
            c.push(number(b, i)?);
            let mut element = Code::default();
            if let Some(error) =
                self.value(b, &mut element, pool, &pair.value, &member.descriptor)?
            {
                error.emit(b, c, &desc, member)?;
            } else {
                c.0.extend(element.0);
                boxed(b, c, &member.descriptor)?;
            }
            c.push(I::Aastore);
        }
        b.call_special(c, &def.implementation, "<init>", NEW_VALUE)
    }

    /// Each value leaves the declared type on the stack, or its enclosing element is replaced
    /// by a failure. A nested annotation has its own method so nesting does not grow the stack.
    fn value(
        &self,
        b: &mut Builder,
        c: &mut Code,
        pool: &ConstantPool,
        v: &Value,
        desc: &str,
    ) -> Result<Option<Failure>, FrontendError> {
        let target = &mut b.class.constant_pool;
        let mismatch = || Some(Failure::Mismatch(char::from(v.tag()).to_string()));
        match v {
            Value::String { const_value_index } => {
                let utf = target.add(pool.try_get(*const_value_index)?.clone().into_owned())?;
                let load = I::Ldc_w(target.add(Constant::String(utf))?);
                if desc != "Ljava/lang/String;" {
                    return Ok(Some(Failure::Scalar(Code(vec![load]))));
                }
                c.push(load);
            }
            Value::Class { class_info_index } => {
                if desc != "Ljava/lang/Class;" {
                    return Ok(mismatch());
                }
                let ty = pool.try_get_utf8(*class_info_index)?.to_rust_string();
                if ty != "V" && crate::descriptor::parse_field_descriptor(&ty).is_err() {
                    return Ok(mismatch());
                }
                if is_reference(&ty)
                    && let Some(class) = element_class(constant_name(&ty))
                    && !self.classes.contains(class)
                {
                    return Ok(Some(Failure::NoType(class.to_owned())));
                }
                b.class_object(c, &ty)?;
            }
            Value::Enum {
                type_name_index,
                const_name_index,
            } => {
                let name = pool.try_get_utf8(*const_name_index)?.to_rust_string();
                if pool.try_get_utf8(*type_name_index)? != desc {
                    return Ok(mismatch());
                }
                let owner = constant_name(desc);
                if !self.classes.contains(owner) {
                    return Ok(Some(Failure::NoType(owner.to_owned())));
                }
                let Some(constants) = self.constants.get(owner) else {
                    return Ok(mismatch());
                };
                if !constants.contains(name.as_str()) {
                    return Ok(Some(Failure::NoConstant(desc.to_owned(), name)));
                }
                c.push(I::Getstatic(b.field_ref(owner, &name, desc)?));
            }
            Value::Annotation { annotation } => {
                if pool.try_get_utf8(annotation.type_index)? != desc
                    || !self.definitions.contains_key(constant_name(desc))
                {
                    return Ok(mismatch());
                }
                let mut body = Code::default();
                self.construct(b, &mut body, pool, annotation)?;
                body.push(I::Areturn);
                let name = format!("nested{}", b.class.methods.len());
                let owner = b.class.class_name()?.to_rust_string();
                let sig = format!("(){desc}");
                b.method(Flags::STATIC, &name, &sig, Some((body, 0)))?;
                b.call_static(c, &owner, &name, &sig)?;
            }
            Value::Array { values } => {
                let Some(component) = desc.strip_prefix('[') else {
                    return Ok(mismatch());
                };
                c.push(number(b, values.len())?);
                let (make, store) = match component {
                    "Z" => (I::Newarray(ArrayType::Boolean), I::Bastore),
                    "B" => (I::Newarray(ArrayType::Byte), I::Bastore),
                    "C" => (I::Newarray(ArrayType::Char), I::Castore),
                    "S" => (I::Newarray(ArrayType::Short), I::Sastore),
                    "I" => (I::Newarray(ArrayType::Int), I::Iastore),
                    "J" => (I::Newarray(ArrayType::Long), I::Lastore),
                    "F" => (I::Newarray(ArrayType::Float), I::Fastore),
                    "D" => (I::Newarray(ArrayType::Double), I::Dastore),
                    _ => (I::Anewarray(b.class(constant_name(component))?), I::Aastore),
                };
                c.push(make);
                for (i, item) in values.iter().enumerate() {
                    c.push(I::Dup);
                    c.push(number(b, i)?);
                    if let Some(error) = self.value(b, c, pool, item, component)? {
                        return Ok(Some(error));
                    }
                    c.push(store.clone());
                }
            }
            Value::Byte { const_value_index }
            | Value::Char { const_value_index }
            | Value::Short { const_value_index }
            | Value::Int { const_value_index }
            | Value::Long { const_value_index }
            | Value::Boolean { const_value_index }
            | Value::Float { const_value_index }
            | Value::Double { const_value_index } => {
                let value = pool.try_get(*const_value_index)?;
                let index = target.add(value.clone().into_owned())?;
                let load = if matches!(v.tag(), b'D' | b'J') {
                    I::Ldc2_w(index)
                } else {
                    I::Ldc_w(index)
                };
                if desc.as_bytes() != [v.tag()] {
                    let mut actual = Code(vec![load]);
                    boxed(b, &mut actual, &char::from(v.tag()).to_string())?;
                    return Ok(Some(Failure::Scalar(actual)));
                }
                c.push(load);
            }
        }
        Ok(None)
    }
}
