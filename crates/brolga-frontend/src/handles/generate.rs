//! The classes of a program's lookups: which members each named class has and who may see
//! them, and the bytecode of the lookup methods, the invoker interfaces and the handles.
//!
//! The rules are those of the `Lookup` documentation and of method resolution (JVMS 5.4.3),
//! with the answers a JVM gives for each case.

use rustc_hash::{FxHashMap, FxHashSet};
use std::collections::{BTreeMap, BTreeSet};

use ristretto_classfile::{
    ClassAccessFlags, ClassFile, ConstantPool, Field, FieldAccessFlags, FieldType, JAVA_25, Method,
    MethodAccessFlags,
    attributes::{Attribute, Instruction},
};

use super::{
    CHOOSER_PREFIX, FIND_STATIC, FIND_VIRTUAL, GENERATED_FIND_DESCRIPTOR, INVOKE, LOOKUP_PREFIX,
    Lookup, Missing, NAMED_CHOOSER_PREFIX, NAMED_LOOKUP_PREFIX, Named, Plan, answered_at_call,
    encoded, invoker_name, missing_members,
};
use crate::{
    FrontendError,
    facts::ClassFacts,
    finding::CodeOffsets,
    frames::is_library_class,
    hierarchy::{ClassInfo, Visibility, builtin_classes},
};

const OBJECT: &str = "java/lang/Object";
const CLASS: &str = "java/lang/Class";
const METHOD_TYPE: &str = "java/lang/invoke/MethodType";
const METHOD_HANDLE: &str = "java/lang/invoke/MethodHandle";
const LOOKUPS: &str = "brolga/internal/Lookups";
const HANDLE_PREFIX: &str = "brolga/internal/Handle$";
const BOUND: &str = "__jrtBound";
const BOUND_DESCRIPTOR: &str = "(Ljava/lang/Object;)Ljava/lang/invoke/MethodHandle;";
/// The stack no generated method goes beyond, besides the arguments it passes on.
const STACK: u16 = 12;

fn class_file_error(e: ristretto_classfile::Error) -> FrontendError {
    FrontendError::from(e)
}

/// A class being generated.
struct Builder {
    class: ClassFile<'static>,
}

/// Instructions being assembled.
#[derive(Default)]
struct Code(Vec<Instruction>);

impl Code {
    fn push(&mut self, instruction: Instruction) {
        self.0.push(instruction);
    }

    /// Runs `body` only if the `boolean` on the stack is true. `body` ends the method.
    fn when(&mut self, body: Code) {
        // The displacement counts from the branch, which is three bytes long.
        let length = CodeOffsets::new(&body.0).byte_offset(body.0.len());
        let displacement = i16::try_from(length + 3).expect("a lookup case is short");
        self.0.push(Instruction::Ifeq(displacement));
        self.0.extend(body.0);
    }

    /// Runs `body` only if the two references on the stack are not one. `body` ends the method.
    fn unless_same(&mut self, body: Code) {
        let length = CodeOffsets::new(&body.0).byte_offset(body.0.len());
        let displacement = i16::try_from(length + 3).expect("a lookup case is short");
        self.0.push(Instruction::If_acmpeq(displacement));
        self.0.extend(body.0);
    }

    /// Runs `body` only if the two references on the stack are one. `body` ends the method.
    fn when_same(&mut self, body: Code) {
        let length = CodeOffsets::new(&body.0).byte_offset(body.0.len());
        let displacement = i16::try_from(length + 3).expect("a lookup case is short");
        self.0.push(Instruction::If_acmpne(displacement));
        self.0.extend(body.0);
    }
}

fn load(descriptor: &str, slot: u16) -> Instruction {
    let slot = u8::try_from(slot).expect("parameters take at most 255 slots");
    match descriptor.as_bytes()[0] {
        b'Z' | b'B' | b'C' | b'S' | b'I' => Instruction::Iload(slot),
        b'J' => Instruction::Lload(slot),
        b'F' => Instruction::Fload(slot),
        b'D' => Instruction::Dload(slot),
        _ => Instruction::Aload(slot),
    }
}

fn returns(descriptor: &str) -> Instruction {
    match descriptor.as_bytes()[0] {
        b'V' => Instruction::Return,
        b'Z' | b'B' | b'C' | b'S' | b'I' => Instruction::Ireturn,
        b'J' => Instruction::Lreturn,
        b'F' => Instruction::Freturn,
        b'D' => Instruction::Dreturn,
        _ => Instruction::Areturn,
    }
}

fn words(descriptor: &str) -> u16 {
    if matches!(descriptor, "J" | "D") {
        2
    } else {
        1
    }
}

fn is_reference(descriptor: &str) -> bool {
    matches!(descriptor.as_bytes()[0], b'L' | b'[')
}

/// The name a class constant has for the reference type `descriptor`.
fn constant_name(descriptor: &str) -> &str {
    descriptor
        .strip_prefix('L')
        .and_then(|d| d.strip_suffix(';'))
        .unwrap_or(descriptor)
}

/// The descriptor of the type whose class constant is `name`.
fn descriptor_of(name: &str) -> String {
    if name.starts_with('[') {
        name.to_owned()
    } else {
        format!("L{name};")
    }
}

/// A method descriptor's parameter descriptors and return descriptor.
fn split(descriptor: &str) -> (Vec<String>, String) {
    let close = descriptor.find(')').expect("a method descriptor closes");
    let mut rest = &descriptor[1..close];
    let mut parameters = Vec::new();
    while !rest.is_empty() {
        let dimensions = rest.len() - rest.trim_start_matches('[').len();
        let end = if rest[dimensions..].starts_with('L') {
            rest.find(';').expect("a class name ends") + 1
        } else {
            dimensions + 1
        };
        parameters.push(rest[..end].to_owned());
        rest = &rest[end..];
    }
    (parameters, descriptor[close + 1..].to_owned())
}

fn joined(parameters: &[String], result: &str) -> String {
    format!("({}){result}", parameters.concat())
}

impl Builder {
    fn new(
        name: &str,
        superclass: &str,
        interfaces: &[&str],
        access_flags: ClassAccessFlags,
    ) -> Result<Self, FrontendError> {
        let mut cp = ConstantPool::default();
        let this_class = cp.add_class(name).map_err(class_file_error)?;
        let super_class = cp.add_class(superclass).map_err(class_file_error)?;
        let interfaces = interfaces
            .iter()
            .map(|i| cp.add_class(i))
            .collect::<Result<_, _>>()
            .map_err(class_file_error)?;
        Ok(Self {
            class: ClassFile {
                version: JAVA_25,
                constant_pool: cp,
                access_flags,
                this_class,
                super_class,
                interfaces,
                ..ClassFile::default()
            },
        })
    }

    fn final_class(
        name: &str,
        superclass: &str,
        interfaces: &[&str],
    ) -> Result<Self, FrontendError> {
        Self::new(
            name,
            superclass,
            interfaces,
            ClassAccessFlags::PUBLIC | ClassAccessFlags::FINAL | ClassAccessFlags::SUPER,
        )
    }

    fn class(&mut self, name: &str) -> Result<u16, FrontendError> {
        self.class
            .constant_pool
            .add_class(name)
            .map_err(class_file_error)
    }

    /// Pushes the string `text`.
    fn text(&mut self, text: &str) -> Result<Instruction, FrontendError> {
        let index = self
            .class
            .constant_pool
            .add_string(text)
            .map_err(class_file_error)?;
        Ok(Instruction::Ldc_w(index))
    }

    fn method_ref(
        &mut self,
        owner: &str,
        name: &str,
        descriptor: &str,
        interface: bool,
    ) -> Result<u16, FrontendError> {
        let owner = self.class(owner)?;
        let cp = &mut self.class.constant_pool;
        if interface {
            cp.add_interface_method_ref(owner, name, descriptor)
        } else {
            cp.add_method_ref(owner, name, descriptor)
        }
        .map_err(class_file_error)
    }

    fn call_static(
        &mut self,
        code: &mut Code,
        owner: &str,
        name: &str,
        descriptor: &str,
    ) -> Result<(), FrontendError> {
        let method = self.method_ref(owner, name, descriptor, false)?;
        code.push(Instruction::Invokestatic(method));
        Ok(())
    }

    fn call_special(
        &mut self,
        code: &mut Code,
        owner: &str,
        name: &str,
        descriptor: &str,
    ) -> Result<(), FrontendError> {
        let method = self.method_ref(owner, name, descriptor, false)?;
        code.push(Instruction::Invokespecial(method));
        Ok(())
    }

    fn field_ref(
        &mut self,
        owner: &str,
        name: &str,
        descriptor: &str,
    ) -> Result<u16, FrontendError> {
        let owner = self.class(owner)?;
        self.class
            .constant_pool
            .add_field_ref(owner, name, descriptor)
            .map_err(class_file_error)
    }

    /// Pushes the `Class` object of the type `descriptor`.
    fn class_object(&mut self, code: &mut Code, descriptor: &str) -> Result<(), FrontendError> {
        let boxed = match descriptor.as_bytes()[0] {
            b'Z' => "java/lang/Boolean",
            b'B' => "java/lang/Byte",
            b'C' => "java/lang/Character",
            b'S' => "java/lang/Short",
            b'I' => "java/lang/Integer",
            b'J' => "java/lang/Long",
            b'F' => "java/lang/Float",
            b'D' => "java/lang/Double",
            b'V' => "java/lang/Void",
            _ => {
                let class = self.class(constant_name(descriptor))?;
                code.push(Instruction::Ldc_w(class));
                return Ok(());
            }
        };
        let field = self.field_ref(boxed, "TYPE", "Ljava/lang/Class;")?;
        code.push(Instruction::Getstatic(field));
        Ok(())
    }

    /// Pushes the `MethodType` of `descriptor`.
    fn method_type(&mut self, code: &mut Code, descriptor: &str) -> Result<(), FrontendError> {
        let (parameters, result) = split(descriptor);
        self.class_object(code, &result)?;
        code.push(push_small(parameters.len()));
        let class = self.class(CLASS)?;
        code.push(Instruction::Anewarray(class));
        for (i, parameter) in parameters.iter().enumerate() {
            code.push(Instruction::Dup);
            code.push(push_small(i));
            self.class_object(code, parameter)?;
            code.push(Instruction::Aastore);
        }
        self.call_static(
            code,
            METHOD_TYPE,
            "methodType",
            "(Ljava/lang/Class;[Ljava/lang/Class;)Ljava/lang/invoke/MethodType;",
        )
    }

    fn field(&mut self, name: &str, descriptor: &str) -> Result<(), FrontendError> {
        let cp = &mut self.class.constant_pool;
        let name_index = cp.add_utf8(name).map_err(class_file_error)?;
        let descriptor_index = cp.add_utf8(descriptor).map_err(class_file_error)?;
        let field_type = FieldType::parse(descriptor).map_err(class_file_error)?;
        self.class.fields.push(Field {
            access_flags: FieldAccessFlags::PRIVATE | FieldAccessFlags::FINAL,
            name_index,
            descriptor_index,
            field_type,
            attributes: Vec::new(),
        });
        Ok(())
    }

    /// Declares a method, with `code` and its local count unless it is abstract.
    fn method(
        &mut self,
        access_flags: MethodAccessFlags,
        name: &str,
        descriptor: &str,
        body: Option<(Code, u16)>,
    ) -> Result<(), FrontendError> {
        let cp = &mut self.class.constant_pool;
        let name_index = cp.add_utf8(name).map_err(class_file_error)?;
        let descriptor_index = cp.add_utf8(descriptor).map_err(class_file_error)?;
        let attributes = match body {
            Some((code, max_locals)) => vec![Attribute::Code {
                name_index: cp.add_utf8("Code").map_err(class_file_error)?,
                max_stack: STACK + max_locals,
                max_locals,
                code: code.0,
                exception_table: Vec::new(),
                attributes: Vec::new(),
            }],
            None => Vec::new(),
        };
        self.class.methods.push(Method {
            access_flags,
            name_index,
            descriptor_index,
            attributes,
        });
        Ok(())
    }
}

fn push_small(value: usize) -> Instruction {
    match value {
        0 => Instruction::Iconst_0,
        1 => Instruction::Iconst_1,
        2 => Instruction::Iconst_2,
        3 => Instruction::Iconst_3,
        4 => Instruction::Iconst_4,
        5 => Instruction::Iconst_5,
        v => Instruction::Sipush(i16::try_from(v).expect("at most 255 parameters")),
    }
}

/// How a handle calls its target.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum Invoke {
    Static,
    /// A static method of an interface.
    StaticInterface,
    Virtual,
    Interface,
}

impl Invoke {
    fn is_static(self) -> bool {
        matches!(self, Self::Static | Self::StaticInterface)
    }
}

/// A method that a lookup on one class can find.
#[derive(Debug, Clone)]
struct Member {
    name: String,
    descriptor: String,
    /// The class that declares it, which access control reads.
    declarer: String,
    visibility: Visibility,
    invoke: Invoke,
    /// The class the call instruction names.
    owner: String,
}

/// Every loaded class, by name.
struct Classes<'a> {
    loaded: FxHashMap<&'a str, &'a ClassInfo>,
    builtin: FxHashMap<String, ClassInfo>,
    /// The nest host of each program class that names one.
    nest_hosts: FxHashMap<String, String>,
}

fn package(class: &str) -> &str {
    let class = class.trim_start_matches('[');
    class.rsplit_once('/').map_or("", |(package, _)| package)
}

impl Classes<'_> {
    fn get(&self, name: &str) -> Option<&ClassInfo> {
        self.loaded
            .get(name)
            .copied()
            .or_else(|| self.builtin.get(name))
    }

    fn nest<'b>(&'b self, class: &'b str) -> &'b str {
        self.nest_hosts.get(class).map_or(class, String::as_str)
    }

    fn is_subclass(&self, class: &str, of: &str) -> bool {
        let mut current = Some(class);
        while let Some(name) = current {
            if name == of {
                return true;
            }
            current = self.get(name).and_then(|info| info.super_name.as_deref());
        }
        false
    }

    /// Every interface of `class` and of its superclasses, nearer ones first.
    fn interfaces(&self, class: &str) -> Vec<String> {
        let mut queue = Vec::new();
        let mut seen = FxHashSet::default();
        let mut current = Some(class.to_owned());
        while let Some(name) = current {
            let Some(info) = self.get(&name) else { break };
            queue.extend(info.interfaces.iter().cloned());
            current = info.super_name.clone();
        }
        let mut at = 0;
        let mut found = Vec::new();
        while at < queue.len() {
            let name = queue[at].clone();
            at += 1;
            if !seen.insert(name.clone()) {
                continue;
            }
            if let Some(info) = self.get(&name) {
                queue.extend(info.interfaces.iter().cloned());
            }
            found.push(name);
        }
        found
    }

    /// The classes and interfaces a method of `class` is searched in, in order.
    fn search_order(&self, class: &str) -> Vec<String> {
        if class.starts_with('[') {
            return vec![OBJECT.to_owned()];
        }
        let is_interface = self.get(class).is_some_and(|info| info.is_interface);
        let mut order = Vec::new();
        if is_interface {
            order.push(class.to_owned());
            order.push(OBJECT.to_owned());
        } else {
            let mut current = Some(class.to_owned());
            while let Some(name) = current {
                current = self.get(&name).and_then(|info| info.super_name.clone());
                order.push(name);
            }
        }
        order.extend(self.interfaces(class));
        order
    }

    /// The methods a lookup on `class` can find, one for each name and descriptor.
    fn members(&self, class: &str) -> Vec<Member> {
        let mut members: Vec<Member> = Vec::new();
        let mut seen: FxHashSet<(String, String)> = FxHashSet::default();
        let is_interface = self.get(class).is_some_and(|info| info.is_interface);
        let mut add = |member: Member| {
            if seen.insert((member.name.clone(), member.descriptor.clone())) {
                members.push(member);
            }
        };
        if class.starts_with('[') {
            add(Member {
                name: "clone".to_owned(),
                descriptor: "()Ljava/lang/Object;".to_owned(),
                declarer: OBJECT.to_owned(),
                visibility: Visibility::Public,
                invoke: Invoke::Virtual,
                owner: class.to_owned(),
            });
        }
        for declarer in self.search_order(class) {
            let Some(info) = self.get(&declarer) else {
                continue;
            };
            // A static or private method of an interface is found on that interface alone.
            let inherited_interface = info.is_interface && declarer != class;
            for method in &info.methods {
                let library = is_library_class(&declarer);
                // The JDK has none of the library's private and `__jrt` methods.
                if method.name.starts_with('<')
                    || (inherited_interface
                        && (method.is_static || method.visibility == Visibility::Private))
                    || (library
                        && (method.name.starts_with("__jrt")
                            || !matches!(
                                method.visibility,
                                Visibility::Public | Visibility::Protected
                            )))
                {
                    continue;
                }
                let invoke = match (method.is_static, info.is_interface) {
                    (true, false) => Invoke::Static,
                    (true, true) => Invoke::StaticInterface,
                    (false, _) if is_interface && declarer != OBJECT => Invoke::Interface,
                    (false, _) => Invoke::Virtual,
                };
                let owner = if method.is_static || method.visibility == Visibility::Private {
                    declarer.clone()
                } else if (is_interface || class.starts_with('[')) && declarer == OBJECT {
                    OBJECT.to_owned()
                } else {
                    class.to_owned()
                };
                // A private method of an interface is called as one.
                let invoke = if method.visibility == Visibility::Private
                    && !method.is_static
                    && info.is_interface
                {
                    Invoke::Interface
                } else {
                    invoke
                };
                add(Member {
                    name: method.name.clone(),
                    descriptor: method.descriptor.clone(),
                    declarer: declarer.clone(),
                    visibility: method.visibility,
                    invoke,
                    owner,
                });
            }
        }
        if self.search_order(class).iter().any(|c| c == OBJECT) {
            add(Member {
                name: "getClass".to_owned(),
                descriptor: "()Ljava/lang/Class;".to_owned(),
                declarer: OBJECT.to_owned(),
                visibility: Visibility::Public,
                invoke: Invoke::Virtual,
                owner: OBJECT.to_owned(),
            });
        }
        members
    }

    /// The JDK members that a lookup on `class` would find and this library lacks.
    fn missing(&self, class: &str) -> Vec<(String, Missing)> {
        let mut missing = Vec::new();
        let mut seen = FxHashSet::default();
        // An interface and an array have none of `Object`'s protected methods.
        let no_protected =
            class.starts_with('[') || self.get(class).is_some_and(|i| i.is_interface);
        for declarer in self.search_order(class) {
            let inherited_interface =
                declarer != class && self.get(&declarer).is_some_and(|info| info.is_interface);
            for &member in missing_members(&declarer) {
                if (inherited_interface && member.is_static)
                    || (no_protected && declarer == OBJECT && member.is_protected)
                    || !seen.insert((member.name, member.descriptor))
                {
                    continue;
                }
                missing.push((declarer.clone(), member));
            }
        }
        missing
    }

    /// Whether a lookup of `lookup` may name `class` at all.
    fn class_accessible(&self, class: &str, lookup: &str) -> bool {
        let element = class.trim_start_matches('[');
        let element = element
            .strip_prefix('L')
            .and_then(|e| e.strip_suffix(';'))
            .filter(|_| class.starts_with('['))
            .unwrap_or(element);
        match self.get(element) {
            Some(info) => info.is_public || package(element) == package(lookup),
            None => true,
        }
    }

    /// The receiver type of the handle that a lookup of `lookup` gets for `member` of `class`,
    /// or `None` when it may not have one.
    fn receiver(&self, class: &str, member: &Member, lookup: &str) -> Option<String> {
        let same_package = package(lookup) == package(&member.declarer);
        let allowed = match member.visibility {
            Visibility::Public => true,
            Visibility::Private => self.nest(lookup) == self.nest(&member.declarer),
            Visibility::Package => same_package,
            Visibility::Protected => {
                if !same_package
                    && !member.invoke.is_static()
                    && self.is_subclass(lookup, &member.declarer)
                    && !self.is_subclass(class, lookup)
                    && self.is_subclass(lookup, class)
                {
                    // The receiver is narrowed to the class that looked up.
                    return Some(lookup.to_owned());
                }
                same_package
                    || (self.is_subclass(lookup, &member.declarer)
                        && (member.invoke.is_static() || self.is_subclass(class, lookup)))
            }
        };
        allowed.then(|| class.to_owned())
    }
}

struct Generator<'a> {
    classes: Classes<'a>,
    /// The descriptor of every `invokeExact`.
    called: &'a BTreeSet<String>,
    lookup_classes: &'a BTreeSet<String>,
    generated: Vec<ClassFile<'static>>,
    handles: usize,
    /// The number of the first handle class of each target generated so far.
    made: FxHashMap<TargetKey, usize>,
}

/// What the handle classes of a target follow from: the class its call names, its name and
/// descriptor, how it is called, and the handle's parameter types.
type TargetKey = (String, String, String, bool, Vec<String>);

/// The target of one handle: the member, with the parameter types of its handle.
struct Target<'a> {
    member: &'a Member,
    parameters: Vec<String>,
    result: String,
}

impl Target<'_> {
    fn type_after(&self, bound: usize) -> String {
        joined(&self.parameters[bound..], &self.result)
    }
}

impl Generator<'_> {
    /// Generates the handle classes of `target`, and returns the instructions that leave a new
    /// unbound handle on the stack of the lookup method `builder` builds.
    fn handle(
        &mut self,
        builder: &mut Builder,
        code: &mut Code,
        target: &Target<'_>,
    ) -> Result<(), FrontendError> {
        let bindable = target
            .parameters
            .iter()
            .take_while(|p| is_reference(p))
            .count();
        // The number of bound values that the last handle with code holds.
        let last = (0..=bindable)
            .rev()
            .find(|&bound| self.called.contains(&target.type_after(bound)));
        let Some(last) = last else {
            builder.method_type(code, &target.type_after(0))?;
            return builder.call_static(
                code,
                METHOD_HANDLE,
                "__jrtTyped",
                "(Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/MethodHandle;",
            );
        };
        let member = target.member;
        let key = (
            member.owner.clone(),
            member.name.clone(),
            member.descriptor.clone(),
            member.invoke.is_static(),
            target.parameters.clone(),
        );
        let first = if let Some(&first) = self.made.get(&key) {
            first
        } else {
            let first = self.handles;
            self.handles += last + 1;
            for bound in 0..=last {
                let name = format!("{HANDLE_PREFIX}{}", first + bound);
                let next = (bound < last).then(|| format!("{HANDLE_PREFIX}{}", first + bound + 1));
                let class = self.handle_class(&name, next.as_deref(), bound, target)?;
                self.generated.push(class);
            }
            self.made.insert(key, first);
            first
        };
        let name = format!("{HANDLE_PREFIX}{first}");
        let class = builder.class(&name)?;
        code.push(Instruction::New(class));
        code.push(Instruction::Dup);
        builder.call_special(code, &name, "<init>", "()V")
    }

    /// The class `name` of the handle of `target` with `bound` leading values held, which
    /// `bindTo` turns into one of the class `next`.
    fn handle_class(
        &self,
        name: &str,
        next: Option<&str>,
        bound: usize,
        target: &Target<'_>,
    ) -> Result<ClassFile<'static>, FrontendError> {
        let descriptor = target.type_after(bound);
        let invokable = self.called.contains(&descriptor);
        let invoker = invoker_name(&descriptor);
        let interfaces: &[&str] = if invokable { &[&invoker] } else { &[] };
        let mut builder = Builder::final_class(name, METHOD_HANDLE, interfaces)?;
        let held = &target.parameters[..bound];
        for (i, ty) in held.iter().enumerate() {
            builder.field(&format!("v{i}"), ty)?;
        }

        // <init>(held values): the type to the superclass, and the values to the fields.
        let mut code = Code::default();
        code.push(Instruction::Aload_0);
        builder.method_type(&mut code, &descriptor)?;
        builder.call_special(
            &mut code,
            METHOD_HANDLE,
            "<init>",
            "(Ljava/lang/invoke/MethodType;)V",
        )?;
        let mut slot = 1;
        for (i, ty) in held.iter().enumerate() {
            code.push(Instruction::Aload_0);
            code.push(load(ty, slot));
            let field = builder.field_ref(name, &format!("v{i}"), ty)?;
            code.push(Instruction::Putfield(field));
            slot += words(ty);
        }
        code.push(Instruction::Return);
        builder.method(
            MethodAccessFlags::PUBLIC,
            "<init>",
            &joined(held, "V"),
            Some((code, slot)),
        )?;

        if invokable {
            let (code, locals) = self.invoke_body(&mut builder, name, bound, target)?;
            builder.method(
                MethodAccessFlags::PUBLIC,
                INVOKE,
                &descriptor,
                Some((code, locals)),
            )?;
        }

        if let Some(next) = next {
            let mut code = Code::default();
            let class = builder.class(next)?;
            code.push(Instruction::New(class));
            code.push(Instruction::Dup);
            for (i, ty) in held.iter().enumerate() {
                code.push(Instruction::Aload_0);
                let field = builder.field_ref(name, &format!("v{i}"), ty)?;
                code.push(Instruction::Getfield(field));
            }
            code.push(Instruction::Aload_1);
            // `bindTo` has checked the value; this gives it its type.
            let cast = builder.class(constant_name(&target.parameters[bound]))?;
            code.push(Instruction::Checkcast(cast));
            builder.call_special(
                &mut code,
                next,
                "<init>",
                &joined(&target.parameters[..=bound], "V"),
            )?;
            code.push(Instruction::Areturn);
            builder.method(
                MethodAccessFlags::PROTECTED,
                BOUND,
                BOUND_DESCRIPTOR,
                Some((code, 2)),
            )?;
        }
        Ok(builder.class)
    }

    fn invoke_body(
        &self,
        builder: &mut Builder,
        name: &str,
        bound: usize,
        target: &Target<'_>,
    ) -> Result<(Code, u16), FrontendError> {
        let member = target.member;
        let mut code = Code::default();
        let mut slot = 1;
        for (i, ty) in target.parameters.iter().enumerate() {
            if i < bound {
                code.push(Instruction::Aload_0);
                let field = builder.field_ref(name, &format!("v{i}"), ty)?;
                code.push(Instruction::Getfield(field));
            } else {
                code.push(load(ty, slot));
                slot += words(ty);
            }
            // The receiver of an instance method: null throws here, with no message.
            if i == 0 && !member.invoke.is_static() {
                builder.call_static(
                    &mut code,
                    LOOKUPS,
                    "receiver",
                    "(Ljava/lang/Object;)Ljava/lang/Object;",
                )?;
                let class = builder.class(constant_name(ty))?;
                code.push(Instruction::Checkcast(class));
            }
        }
        let interface = matches!(member.invoke, Invoke::Interface | Invoke::StaticInterface);
        let method =
            builder.method_ref(&member.owner, &member.name, &member.descriptor, interface)?;
        code.push(match member.invoke {
            Invoke::Static | Invoke::StaticInterface => Instruction::Invokestatic(method),
            Invoke::Virtual => Instruction::Invokevirtual(method),
            Invoke::Interface => {
                let count = 1 + split(&member.descriptor)
                    .0
                    .iter()
                    .map(|p| words(p))
                    .sum::<u16>();
                Instruction::Invokeinterface(
                    method,
                    u8::try_from(count).expect("parameters take at most 255 slots"),
                )
            }
        });
        code.push(returns(&target.result));
        Ok((code, slot))
    }

    /// Throws what `method` of the glue class returns for the lookup in locals 1 to 3.
    fn throw(builder: &mut Builder, method: &str, reference: &str) -> Result<Code, FrontendError> {
        let mut code = Code::default();
        code.push(Instruction::Aload_1);
        code.push(Instruction::Aload_2);
        code.push(Instruction::Aload_3);
        code.push(builder.text(reference)?);
        builder.call_static(
            &mut code,
            LOOKUPS,
            method,
            "(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/String;)\
             Ljava/lang/Throwable;",
        )?;
        code.push(Instruction::Athrow);
        Ok(code)
    }

    /// Runs `body` if local 0, the lookup, is of the class `lookup`.
    fn when_lookup(
        builder: &mut Builder,
        code: &mut Code,
        lookup: &str,
        body: Code,
    ) -> Result<(), FrontendError> {
        code.push(Instruction::Aload_0);
        let method =
            builder.method_ref(super::LOOKUP, "lookupClass", "()Ljava/lang/Class;", false)?;
        code.push(Instruction::Invokevirtual(method));
        let class = builder.class(lookup)?;
        code.push(Instruction::Ldc_w(class));
        code.when_same(body);
        Ok(())
    }

    /// Ends with an `Error` unless the name in local 2, and the type in local 3 if `named` has
    /// one, are those that the class was generated for.
    fn check_named(
        builder: &mut Builder,
        code: &mut Code,
        named: &Named,
    ) -> Result<(), FrontendError> {
        code.push(Instruction::Aload_2);
        code.push(Instruction::Aload_3);
        code.push(builder.text(&named.name)?);
        code.push(match &named.descriptor {
            Some(descriptor) => builder.text(descriptor)?,
            None => Instruction::Aconst_null,
        });
        builder.call_static(
            code,
            LOOKUPS,
            "planned",
            "(Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/String;Ljava/lang/String;)V",
        )
    }

    /// The `findStatic` or `findVirtual` method of `class`, for the members that `named` may
    /// mean.
    fn find(
        &mut self,
        builder: &mut Builder,
        class: &str,
        named: Option<&Named>,
        is_static: bool,
    ) -> Result<Code, FrontendError> {
        let wanted = |name: &str, descriptor: &str| {
            named.is_none_or(|named| {
                named.name == name && named.descriptor.as_ref().is_none_or(|d| d == descriptor)
            })
        };
        let is_interface = self
            .classes
            .get(class)
            .is_some_and(|info| info.is_interface);
        let reference = if is_static {
            "invokeStatic"
        } else if is_interface {
            "invokeInterface"
        } else {
            "invokeVirtual"
        };
        let mut code = Code::default();
        if let Some(named) = named {
            Self::check_named(builder, &mut code, named)?;
        }
        // The key, the name and descriptor, is checked and built by the glue, into local 4.
        for slot in [
            Instruction::Aload_0,
            Instruction::Aload_1,
            Instruction::Aload_2,
            Instruction::Aload_3,
        ] {
            code.push(slot);
        }
        builder.call_static(
            &mut code,
            LOOKUPS,
            "key",
            "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/Class;Ljava/lang/String;\
             Ljava/lang/invoke/MethodType;)Ljava/lang/String;",
        )?;
        code.push(Instruction::Astore(4));

        // The class that the compiler found the call to name is the only one answered here.
        code.push(Instruction::Aload_1);
        let constant = builder.class(class)?;
        code.push(Instruction::Ldc_w(constant));
        let mut other = Code::default();
        other.push(Instruction::Aload_1);
        builder.call_static(
            &mut other,
            LOOKUPS,
            "unnamed",
            "(Ljava/lang/Class;)Ljava/lang/Throwable;",
        )?;
        other.push(Instruction::Athrow);
        code.unless_same(other);

        let lookup_classes = self.lookup_classes;
        for lookup in lookup_classes {
            if !self.classes.class_accessible(class, lookup) {
                let mut body = Code::default();
                body.push(Instruction::Aload_1);
                body.push(Instruction::Aload_0);
                builder.call_static(
                    &mut body,
                    LOOKUPS,
                    "hidden",
                    "(Ljava/lang/Class;Ljava/lang/invoke/MethodHandles$Lookup;)Ljava/lang/Throwable;",
                )?;
                body.push(Instruction::Athrow);
                Self::when_lookup(builder, &mut code, lookup, body)?;
            }
        }

        let equals = |builder: &mut Builder,
                      code: &mut Code,
                      name: &str,
                      descriptor: &str|
         -> Result<(), FrontendError> {
            code.push(Instruction::Aload(4));
            code.push(builder.text(&format!("{name}.{descriptor}"))?);
            let method =
                builder.method_ref("java/lang/String", "equals", "(Ljava/lang/Object;)Z", false)?;
            code.push(Instruction::Invokevirtual(method));
            Ok(())
        };

        let members = self.classes.members(class);
        for member in members.iter().filter(|m| wanted(&m.name, &m.descriptor)) {
            let mut case = Code::default();
            if member.invoke.is_static() != is_static {
                case = Self::throw(builder, "refused", reference)?;
            } else if answered_at_call(&member.declarer, &member.name).is_some() {
                // A handle would run it for the generated class and not for its caller.
                case = Self::throw(builder, "lacking", &member.declarer.replace('/', "."))?;
            } else {
                // The handles this member gives, by receiver type, with who gets each.
                let mut receivers: Vec<(String, Vec<&str>)> = Vec::new();
                for lookup in lookup_classes {
                    let Some(receiver) = self.classes.receiver(class, member, lookup) else {
                        continue;
                    };
                    match receivers.iter_mut().find(|(r, _)| *r == receiver) {
                        Some((_, lookups)) => lookups.push(lookup),
                        None => receivers.push((receiver, vec![lookup])),
                    }
                }
                let everyone = receivers.len() == 1 && receivers[0].1.len() == lookup_classes.len();
                for (receiver, lookups) in receivers {
                    let (mut parameters, result) = split(&member.descriptor);
                    if !member.invoke.is_static() {
                        parameters.insert(0, descriptor_of(&receiver));
                    }
                    let target = Target {
                        member,
                        parameters,
                        result,
                    };
                    let mut made = Code::default();
                    self.handle(builder, &mut made, &target)?;
                    made.push(Instruction::Areturn);
                    if everyone {
                        case.0.extend(made.0);
                        continue;
                    }
                    // One `new` for all who get it.
                    let count = lookups.len();
                    for (i, lookup) in lookups.into_iter().enumerate() {
                        let body = if i + 1 == count {
                            std::mem::take(&mut made)
                        } else {
                            Code(made.0.clone())
                        };
                        Self::when_lookup(builder, &mut case, lookup, body)?;
                    }
                }
                if !everyone {
                    case.0.extend(Self::throw(builder, "refused", reference)?.0);
                }
            }
            equals(builder, &mut code, &member.name, &member.descriptor)?;
            code.when(case);
        }

        for (declarer, member) in self.classes.missing(class) {
            if !wanted(member.name, member.descriptor)
                || members
                    .iter()
                    .any(|m| m.name == member.name && m.descriptor == member.descriptor)
            {
                continue;
            }
            let case = if member.is_static != is_static {
                Self::throw(builder, "refused", reference)?
            } else if member.is_protected {
                self.lacking_protected(builder, class, &declarer, member, reference)?
            } else {
                Self::throw(builder, "lacking", &declarer.replace('/', "."))?
            };
            equals(builder, &mut code, member.name, member.descriptor)?;
            code.when(case);
        }
        code.0.extend(Self::throw(builder, "absent", reference)?.0);
        Ok(code)
    }

    /// What a lookup on `class` of a protected JDK method that the library lacks throws: the
    /// error that names the method to a lookup class that may have it, and a refusal to others.
    fn lacking_protected(
        &self,
        builder: &mut Builder,
        class: &str,
        declarer: &str,
        member: Missing,
        reference: &str,
    ) -> Result<Code, FrontendError> {
        let member = Member {
            name: member.name.to_owned(),
            descriptor: member.descriptor.to_owned(),
            declarer: declarer.to_owned(),
            visibility: Visibility::Protected,
            invoke: if member.is_static {
                Invoke::Static
            } else {
                Invoke::Virtual
            },
            owner: declarer.to_owned(),
        };
        let mut code = Code::default();
        for lookup in self.lookup_classes {
            if self.classes.receiver(class, &member, lookup).is_some() {
                let body = Self::throw(builder, "lacking", &declarer.replace('/', "."))?;
                Self::when_lookup(builder, &mut code, lookup, body)?;
            }
        }
        code.0.extend(Self::throw(builder, "refused", reference)?.0);
        Ok(code)
    }

    /// The class `name` with the lookups of `class` for what `named` may mean.
    fn lookup_class(
        &mut self,
        name: &str,
        class: &str,
        named: Option<&Named>,
    ) -> Result<(), FrontendError> {
        let mut builder = Builder::final_class(name, OBJECT, &[])?;
        for (find, is_static) in [(FIND_STATIC, true), (FIND_VIRTUAL, false)] {
            let code = self.find(&mut builder, class, named, is_static)?;
            builder.method(
                MethodAccessFlags::PUBLIC | MethodAccessFlags::STATIC,
                find,
                GENERATED_FIND_DESCRIPTOR,
                Some((code, 5)),
            )?;
        }
        self.generated.push(builder.class);
        Ok(())
    }

    /// The class `name` whose lookups go to the one of `lookups`, each a class and the class
    /// with its lookups, that the call passes.
    fn chooser_class(
        &mut self,
        name: &str,
        lookups: &[(&str, String)],
    ) -> Result<(), FrontendError> {
        let mut builder = Builder::final_class(name, OBJECT, &[])?;
        for find in [FIND_STATIC, FIND_VIRTUAL] {
            let mut code = Code::default();
            for (class, lookup) in lookups {
                let mut body = Code::default();
                for slot in [
                    Instruction::Aload_0,
                    Instruction::Aload_1,
                    Instruction::Aload_2,
                    Instruction::Aload_3,
                ] {
                    body.push(slot);
                }
                builder.call_static(&mut body, lookup, find, GENERATED_FIND_DESCRIPTOR)?;
                body.push(Instruction::Areturn);
                code.push(Instruction::Aload_1);
                let constant = builder.class(class)?;
                code.push(Instruction::Ldc_w(constant));
                code.when_same(body);
            }
            code.push(Instruction::Aload_1);
            builder.call_static(
                &mut code,
                LOOKUPS,
                "unnamed",
                "(Ljava/lang/Class;)Ljava/lang/Throwable;",
            )?;
            code.push(Instruction::Athrow);
            builder.method(
                MethodAccessFlags::PUBLIC | MethodAccessFlags::STATIC,
                find,
                GENERATED_FIND_DESCRIPTOR,
                Some((code, 4)),
            )?;
        }
        self.generated.push(builder.class);
        Ok(())
    }
}

fn lookup_name(class: &str) -> String {
    format!("{LOOKUP_PREFIX}{}", encoded(class))
}

fn invoker_class(descriptor: &str) -> Result<ClassFile<'static>, FrontendError> {
    let mut builder = Builder::new(
        &invoker_name(descriptor),
        OBJECT,
        &[],
        ClassAccessFlags::PUBLIC | ClassAccessFlags::INTERFACE | ClassAccessFlags::ABSTRACT,
    )?;
    builder.method(
        MethodAccessFlags::PUBLIC | MethodAccessFlags::ABSTRACT,
        INVOKE,
        descriptor,
        None,
    )?;
    Ok(builder.class)
}

/// The nest host that `cf` names, if it names one.
fn nest_host(cf: &ClassFile) -> Result<Option<(String, String)>, FrontendError> {
    let cp = &cf.constant_pool;
    for attribute in &cf.attributes {
        if let Attribute::NestHost {
            host_class_index, ..
        } = attribute
        {
            return Ok(Some((
                cf.class_name()?.to_rust_string(),
                cp.try_get_class(*host_class_index)?.to_rust_string(),
            )));
        }
    }
    Ok(None)
}

/// Generates the classes of `lookups`, the answered sites in order.
pub(super) fn generate(
    program: &[&ClassFile],
    facts: &[ClassFacts],
    called: &BTreeSet<String>,
    lookup_classes: &BTreeSet<String>,
    lookups: Vec<Lookup>,
) -> Result<Plan, FrontendError> {
    let mut nest_hosts = FxHashMap::default();
    for cf in program {
        nest_hosts.extend(nest_host(cf)?);
    }
    let mut generator = Generator {
        classes: Classes {
            loaded: facts
                .iter()
                .map(|class| (class.info.name.as_str(), &class.info))
                .collect(),
            builtin: builtin_classes(),
            nest_hosts,
        },
        called,
        lookup_classes,
        generated: Vec::new(),
        handles: 0,
        made: FxHashMap::default(),
    };
    for descriptor in called {
        generator.generated.push(invoker_class(descriptor)?);
    }
    // The lookups of one class for one `Named`, shared by every site that wants them.
    let wanted: BTreeSet<(&str, Option<&Named>)> = lookups
        .iter()
        .flat_map(|lookup| {
            let named = lookup.named.as_ref();
            lookup.classes.iter().map(move |c| (c.as_str(), named))
        })
        .collect();
    let mut names = BTreeMap::new();
    let mut narrowed = 0;
    for (class, named) in wanted {
        let name = if named.is_some() {
            narrowed += 1;
            format!("{NAMED_LOOKUP_PREFIX}{}", narrowed - 1)
        } else {
            lookup_name(class)
        };
        generator.lookup_class(&name, class, named)?;
        names.insert((class, named), name);
    }
    let mut plan = Plan::default();
    let mut choosers = BTreeMap::new();
    let (mut any, mut narrowed) = (0, 0);
    for lookup in &lookups {
        let named = lookup.named.as_ref();
        let of = |class: &str| names[&(class, named)].clone();
        let owner = if let (1, Some(class)) = (lookup.classes.len(), lookup.classes.first()) {
            of(class)
        } else if let Some(chooser) = choosers.get(&(&lookup.classes, named)) {
            String::clone(chooser)
        } else {
            let (prefix, count) = if named.is_some() {
                (NAMED_CHOOSER_PREFIX, &mut narrowed)
            } else {
                (CHOOSER_PREFIX, &mut any)
            };
            let chooser = format!("{prefix}{count}");
            *count += 1;
            let targets: Vec<_> = lookup
                .classes
                .iter()
                .map(|class| (class.as_str(), of(class)))
                .collect();
            generator.chooser_class(&chooser, &targets)?;
            choosers.insert((&lookup.classes, named), chooser.clone());
            chooser
        };
        plan.sites.insert(lookup.site.clone(), owner);
    }
    plan.classes = generator.generated;
    Ok(plan)
}
