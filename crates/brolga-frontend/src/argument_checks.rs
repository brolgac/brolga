//! Which parameters of the project's marked methods get a runtime null check, where the project
//! asks for that (`[null-safety] runtime-checks`).
//!
//! A parameter gets a check when its method is checked code, its declaration says that it may
//! not be null, and the method doesn't test it itself before it does anything else. Code annotated
//! `Generated` gets none: a missing `@Nullable` there can't be put right by hand. The methods are
//! read from their bytecode, before any optimization.
//!
//! **Before anything else** is the run of statements at the start of the method, none of them in
//! a `try`, that are each one of these:
//!
//! - `if (p == null) throw …;`, also with `p == null || q == null`, and with further conditions
//!   after the `||`, which end the run;
//! - `Objects.requireNonNull(p)`, with no message, a literal or a lambda as its message: alone,
//!   assigned back to `p`, or stored in a field of `this` or a static field of the class;
//! - the same with a call of a method that does only that: a `static`, `private` or `final`
//!   method of the project whose whole body is such tests and a `return`.
//!
//! A constructor may also do, between them, what `javac` adds or what nobody can see: call
//! `super()` of `Object`, `Record` or `Enum`, and store a parameter, a literal or a new object
//! made by a `java.*` class with no arguments in a field of `this`.

use std::collections::{BTreeMap, BTreeSet};

use ristretto_classfile::{
    ClassFile, Constant, Method, MethodAccessFlags,
    attributes::{Attribute, Instruction},
};

use crate::{
    NullTables, Nullness,
    descriptor::parse_method_descriptor,
    finding::{CodeOffsets, extract_line_table, lookup_source_line},
    mangle_method_symbol,
    null_flow::member,
    null_marks::CodeStatus,
};

/// How many methods that only test are followed into one another.
const HELPER_DEPTH: u8 = 4;

/// One parameter to test on entry.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ArgumentCheck {
    /// The position in the descriptor.
    pub parameter: usize,
    /// The exception's message.
    pub message: String,
}

/// The checks of one method, in the order of its parameters.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct MethodArgumentChecks {
    pub checks: Vec<ArgumentCheck>,
    /// The line of the method's first instruction.
    pub line: Option<u32>,
}

type Files<'a, 'c> = BTreeMap<String, &'a ClassFile<'c>>;

fn text(cf: &ClassFile, index: u16) -> String {
    cf.constant_pool
        .try_get_utf8(index)
        .expect("a member's name and descriptor are text")
        .to_rust_string()
}

fn class_name(cf: &ClassFile) -> String {
    cf.class_name()
        .expect("a class has a name")
        .to_rust_string()
}

fn super_name(cf: &ClassFile) -> Option<String> {
    (cf.super_class != 0).then(|| {
        cf.constant_pool
            .try_get_class(cf.super_class)
            .expect("a superclass is a class")
            .to_rust_string()
    })
}

/// The slot of each parameter of `method`.
fn slots(method: &Method, descriptor: &str) -> Vec<u16> {
    let sig = parse_method_descriptor(descriptor).expect("a method descriptor parses");
    let mut slot = u16::from(!method.access_flags.contains(MethodAccessFlags::STATIC));
    sig.params
        .iter()
        .map(|ty| {
            let at = slot;
            slot += ty.slot_width();
            at
        })
        .collect()
}

/// What an instruction pushed, as far as a test cares.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum Pushed {
    This,
    /// The parameter at this position in the descriptor, unchanged.
    Parameter(usize),
    /// A literal, a lambda, or a new object that nobody else sees.
    Quiet,
}

fn loaded(instruction: &Instruction) -> Option<u16> {
    use Instruction as I;
    Some(match instruction {
        I::Aload_0 | I::Iload_0 | I::Lload_0 | I::Fload_0 | I::Dload_0 => 0,
        I::Aload_1 | I::Iload_1 | I::Lload_1 | I::Fload_1 | I::Dload_1 => 1,
        I::Aload_2 | I::Iload_2 | I::Lload_2 | I::Fload_2 | I::Dload_2 => 2,
        I::Aload_3 | I::Iload_3 | I::Lload_3 | I::Fload_3 | I::Dload_3 => 3,
        I::Aload(s) | I::Iload(s) | I::Lload(s) | I::Fload(s) | I::Dload(s) => u16::from(*s),
        I::Aload_w(s) | I::Iload_w(s) | I::Lload_w(s) | I::Fload_w(s) | I::Dload_w(s) => *s,
        _ => return None,
    })
}

fn stored_reference(instruction: &Instruction) -> Option<u16> {
    use Instruction as I;
    Some(match instruction {
        I::Astore_0 => 0,
        I::Astore_1 => 1,
        I::Astore_2 => 2,
        I::Astore_3 => 3,
        I::Astore(s) => u16::from(*s),
        I::Astore_w(s) => *s,
        _ => return None,
    })
}

fn literal(instruction: &Instruction) -> bool {
    use Instruction as I;
    matches!(
        instruction,
        I::Aconst_null
            | I::Iconst_m1
            | I::Iconst_0
            | I::Iconst_1
            | I::Iconst_2
            | I::Iconst_3
            | I::Iconst_4
            | I::Iconst_5
            | I::Lconst_0
            | I::Lconst_1
            | I::Fconst_0
            | I::Fconst_1
            | I::Fconst_2
            | I::Dconst_0
            | I::Dconst_1
            | I::Bipush(_)
            | I::Sipush(_)
            | I::Ldc(_)
            | I::Ldc_w(_)
            | I::Ldc2_w(_)
    )
}

/// One method's code, being read for the tests at its start.
struct Reader<'r, 'a, 'c> {
    files: &'r Files<'a, 'c>,
    cf: &'a ClassFile<'c>,
    code: &'a [Instruction],
    offsets: CodeOffsets,
    /// The byte ranges that a handler covers.
    covered: Vec<(u32, u32)>,
    /// The parameter position of each slot that holds one.
    parameters: BTreeMap<u16, usize>,
    constructor: bool,
    instance: bool,
}

/// What the start of a method tests.
struct Start {
    tested: BTreeSet<usize>,
    /// The first instruction after the tests.
    end: usize,
}

impl<'a, 'c> Reader<'_, 'a, 'c> {
    fn covered(&self, pc: usize) -> bool {
        let at = self.offsets.byte_offset(pc);
        self.covered
            .iter()
            .any(|&(start, end)| at >= start && at < end)
    }

    fn target(&self, pc: usize) -> Option<usize> {
        let displacement = self.code[pc].branch_offsets().next()?;
        self.offsets.branch_target(pc, displacement).ok()
    }

    /// Whether the code from `pc` runs straight to an `athrow`, and where that ends.
    fn throws(&self, pc: usize) -> Option<usize> {
        let mut at = pc;
        while at < self.code.len() {
            match &self.code[at] {
                Instruction::Athrow => return Some(at + 1),
                i if i.branch_offsets().next().is_some() => return None,
                Instruction::Return
                | Instruction::Ireturn
                | Instruction::Lreturn
                | Instruction::Freturn
                | Instruction::Dreturn
                | Instruction::Areturn => return None,
                _ => at += 1,
            }
        }
        None
    }

    /// `if (p == null || …) throw …`, from `pc`: the parameters it tests first, and where the
    /// run goes on, `None` where the statement does something else after them.
    fn if_throws(&self, pc: usize) -> Option<(Vec<usize>, Option<usize>)> {
        let mut tested = Vec::new();
        let mut thrown = None;
        let mut at = pc;
        // Each turn moves past two instructions.
        while at + 1 < self.code.len() && !self.covered(at) {
            let Some(&parameter) = loaded(&self.code[at]).and_then(|s| self.parameters.get(&s))
            else {
                break;
            };
            match self.code[at + 1] {
                // `p == null ||`: on to the next condition, or to the throw.
                Instruction::Ifnull(_) => {
                    let to = self.target(at + 1)?;
                    if thrown.is_some_and(|t| t != to) {
                        break;
                    }
                    thrown = Some(to);
                    tested.push(parameter);
                    at += 2;
                }
                // The last condition: past the throw when the value is there.
                Instruction::Ifnonnull(_) => {
                    let past = self.target(at + 1)?;
                    let start = at + 2;
                    if thrown.is_none_or(|t| t == start) && self.throws(start) == Some(past) {
                        tested.push(parameter);
                        return Some((tested, Some(past)));
                    }
                    break;
                }
                _ => break,
            }
        }
        // Other conditions follow, the last of which jumps past the throw: these were still
        // tested first.
        let thrown = thrown?;
        let past = self.throws(thrown)?;
        let last = thrown.checked_sub(1)?;
        (last > at && self.target(last) == Some(past)).then_some((tested, None))
    }

    /// The method of the project that the call at `pc` runs, if it is one that can't be
    /// overridden.
    fn callee(&self, pc: usize) -> Option<(&'a ClassFile<'c>, &'a Method, String)> {
        let (index, kind) = match self.code[pc] {
            Instruction::Invokestatic(i) => (i, 0),
            Instruction::Invokespecial(i) => (i, 1),
            Instruction::Invokevirtual(i) => (i, 2),
            _ => return None,
        };
        let (owner, name, descriptor) = member(&self.cf.constant_pool, index);
        if name.starts_with('<') {
            return None;
        }
        let cf = *self.files.get(&owner)?;
        let method = cf.methods.iter().find(|m| {
            text(cf, m.name_index) == name && text(cf, m.descriptor_index) == descriptor
        })?;
        let flags = method.access_flags;
        let fixed = match kind {
            0 => flags.contains(MethodAccessFlags::STATIC),
            _ => {
                !flags.contains(MethodAccessFlags::STATIC)
                    && (flags.intersects(MethodAccessFlags::PRIVATE | MethodAccessFlags::FINAL)
                        || cf
                            .access_flags
                            .contains(ristretto_classfile::ClassAccessFlags::FINAL))
            }
        };
        fixed.then_some((cf, method, descriptor))
    }

    /// A statement that calls a test, from `pc`: the parameters it tests and where the next
    /// statement starts.
    fn call_throws(&self, pc: usize, depth: u8) -> Option<(Vec<usize>, usize)> {
        let mut stack = Vec::new();
        let mut at = pc;
        loop {
            if at >= self.code.len() || self.covered(at) {
                return None;
            }
            let instruction = &self.code[at];
            if let Some(slot) = loaded(instruction) {
                stack.push(if self.instance && slot == 0 {
                    Pushed::This
                } else {
                    Pushed::Parameter(*self.parameters.get(&slot)?)
                });
            } else if literal(instruction) {
                stack.push(Pushed::Quiet);
            } else if let Instruction::Invokedynamic(index) = instruction {
                let taken = self.lambda_captures(*index)?;
                stack.truncate(stack.len().checked_sub(taken)?);
                stack.push(Pushed::Quiet);
            } else {
                break;
            }
            at += 1;
        }
        let (tested, returns) = self.tests_of_call(at, &mut stack, depth)?;
        if tested.is_empty() {
            return None;
        }
        at += 1;
        let this = match stack.as_slice() {
            [] => false,
            [Pushed::This] => true,
            _ => return None,
        };
        if !returns {
            return (!this).then_some((tested, at));
        }
        if matches!(self.code.get(at), Some(Instruction::Checkcast(_))) {
            at += 1;
        }
        let next = self.code.get(at)?;
        match next {
            Instruction::Pop if !this => {}
            Instruction::Putfield(i) if this && self.own_field(*i) => {}
            Instruction::Putstatic(i) if !this && self.own_field(*i) => {}
            _ => {
                let slot = stored_reference(next).filter(|_| !this)?;
                // Back into the parameter it came from, which stays non-null.
                if tested.first() != self.parameters.get(&slot) {
                    return None;
                }
            }
        }
        Some((tested, at + 1))
    }

    fn own_field(&self, index: u16) -> bool {
        member(&self.cf.constant_pool, index).0 == class_name(self.cf)
    }

    /// The parameters that the call at `pc` tests, given what is on `stack`, from which its
    /// operands are taken, and whether it returns a value.
    fn tests_of_call(
        &self,
        pc: usize,
        stack: &mut Vec<Pushed>,
        depth: u8,
    ) -> Option<(Vec<usize>, bool)> {
        let index = match self.code.get(pc)? {
            Instruction::Invokestatic(i)
            | Instruction::Invokespecial(i)
            | Instruction::Invokevirtual(i) => *i,
            _ => return None,
        };
        let (owner, name, descriptor) = member(&self.cf.constant_pool, index);
        let sig = parse_method_descriptor(&descriptor).expect("a method descriptor parses");
        let is_static = matches!(self.code[pc], Instruction::Invokestatic(_));
        let arguments = stack.split_off(stack.len().checked_sub(sig.params.len())?);
        if !is_static && stack.pop() != Some(Pushed::This) {
            return None;
        }
        let returns = sig.return_type.is_some();
        if is_static && owner == "java/util/Objects" && name == "requireNonNull" {
            return match arguments.as_slice() {
                [Pushed::Parameter(p)] => Some((vec![*p], true)),
                [Pushed::Parameter(p), Pushed::Quiet] => Some((vec![*p], true)),
                _ => None,
            };
        }
        if depth >= HELPER_DEPTH {
            return None;
        }
        let (cf, method, descriptor) = self.callee(pc)?;
        let helper = Reader::new(self.files, cf, method, &descriptor)?;
        let tested = helper.only_tests(depth + 1)?;
        let mapped = tested
            .iter()
            .filter_map(|&p| match arguments.get(p) {
                Some(Pushed::Parameter(mine)) => Some(*mine),
                _ => None,
            })
            .collect();
        Some((mapped, returns))
    }

    /// How many values the lambda at constant `index` captures, `None` where the instruction
    /// makes no lambda.
    fn lambda_captures(&self, index: u16) -> Option<usize> {
        let Some(Constant::InvokeDynamic {
            bootstrap_method_attr_index,
            name_and_type_index,
        }) = self.cf.constant_pool.get(index)
        else {
            return None;
        };
        let bootstrap = self.cf.attributes.iter().find_map(|a| match a {
            Attribute::BootstrapMethods { methods, .. } => {
                methods.get(usize::from(*bootstrap_method_attr_index))
            }
            _ => None,
        })?;
        let (_, &handle) = self
            .cf
            .constant_pool
            .try_get_method_handle(bootstrap.bootstrap_method_ref)
            .ok()?;
        if member(&self.cf.constant_pool, handle).0 != "java/lang/invoke/LambdaMetafactory" {
            return None;
        }
        let (_, descriptor) = self
            .cf
            .constant_pool
            .try_get_name_and_type(*name_and_type_index)
            .ok()?;
        let descriptor = text(self.cf, *descriptor);
        Some(
            parse_method_descriptor(&descriptor)
                .expect("a method descriptor parses")
                .params
                .len(),
        )
    }

    /// What a constructor does that nobody can see, from `pc`: where the next statement
    /// starts.
    fn unseen(&self, pc: usize) -> Option<usize> {
        if !self.constructor || self.covered(pc) || loaded(self.code.get(pc)?) != Some(0) {
            return None;
        }
        // `super()` of a class whose constructor does nothing that can be seen.
        let mut at = pc + 1;
        while let Some(i) = self.code.get(at)
            && (loaded(i).is_some() || literal(i))
        {
            at += 1;
        }
        if let Some(Instruction::Invokespecial(i)) = self.code.get(at) {
            let (owner, name, _) = member(&self.cf.constant_pool, *i);
            let inert = matches!(
                owner.as_str(),
                "java/lang/Object" | "java/lang/Record" | "java/lang/Enum"
            );
            return (inert && name == "<init>" && super_name(self.cf) == Some(owner))
                .then_some(at + 1);
        }
        // A store to a field of `this`.
        let mut at = pc + 1;
        let value = self.code.get(at)?;
        if loaded(value).is_some_and(|s| self.parameters.contains_key(&s)) || literal(value) {
            at += 1;
        } else if let Instruction::New(class) = value {
            let class = self
                .cf
                .constant_pool
                .try_get_class(*class)
                .ok()?
                .to_rust_string();
            let Instruction::Dup = self.code.get(at + 1)? else {
                return None;
            };
            let Instruction::Invokespecial(i) = self.code.get(at + 2)? else {
                return None;
            };
            let (_, _, descriptor) = member(&self.cf.constant_pool, *i);
            if !class.starts_with("java/") || descriptor != "()V" {
                return None;
            }
            at += 3;
        } else {
            return None;
        }
        match self.code.get(at)? {
            Instruction::Putfield(i) if self.own_field(*i) => Some(at + 1),
            _ => None,
        }
    }

    fn start(&self, depth: u8) -> Start {
        let mut start = Start {
            tested: BTreeSet::new(),
            end: 0,
        };
        let mut pc = 0;
        // Each turn moves forward.
        while pc < self.code.len() {
            if let Some((tested, next)) = self.if_throws(pc) {
                start.tested.extend(tested);
                match next {
                    Some(next) if next > pc => (pc, start.end) = (next, next),
                    _ => break,
                }
            } else if let Some((tested, next)) = self.call_throws(pc, depth) {
                start.tested.extend(tested);
                (pc, start.end) = (next, next);
            } else if let Some(next) = self.unseen(pc) {
                pc = next;
            } else {
                break;
            }
        }
        start
    }

    /// The parameters tested by a method whose whole body is tests and a `return`.
    fn only_tests(&self, depth: u8) -> Option<BTreeSet<usize>> {
        let start = self.start(depth);
        let mut rest = &self.code[start.end..];
        // `return p;` of a parameter that was tested.
        if let [load, Instruction::Areturn] = rest
            && loaded(load)
                .and_then(|s| self.parameters.get(&s))
                .is_some_and(|p| start.tested.contains(p))
        {
            rest = &[];
        } else if let [Instruction::Return] = rest {
            rest = &[];
        }
        (rest.is_empty() && !start.tested.is_empty()).then_some(start.tested)
    }
}

impl<'r, 'a, 'c> Reader<'r, 'a, 'c> {
    fn new(
        files: &'r Files<'a, 'c>,
        cf: &'a ClassFile<'c>,
        method: &'a Method,
        descriptor: &str,
    ) -> Option<Self> {
        let (code, handlers) = method.attributes.iter().find_map(|a| match a {
            Attribute::Code {
                code,
                exception_table,
                ..
            } => Some((code.as_slice(), exception_table)),
            _ => None,
        })?;
        Some(Reader {
            files,
            cf,
            code,
            offsets: CodeOffsets::new(code),
            covered: handlers
                .iter()
                .map(|h| (u32::from(h.range_pc.start), u32::from(h.range_pc.end)))
                .collect(),
            parameters: slots(method, descriptor)
                .into_iter()
                .enumerate()
                .map(|(position, slot)| (slot, position))
                .collect(),
            constructor: text(cf, method.name_index) == "<init>",
            instance: !method.access_flags.contains(MethodAccessFlags::STATIC),
        })
    }
}

/// The name of the parameter at `position`, from `MethodParameters` or else the local variable
/// table.
fn parameter_name(
    cf: &ClassFile,
    method: &Method,
    position: usize,
    count: usize,
    slot: u16,
) -> Option<String> {
    let listed = method.attributes.iter().find_map(|a| match a {
        Attribute::MethodParameters { parameters, .. } if parameters.len() == count => {
            Some(parameters[position].name_index)
        }
        _ => None,
    });
    if let Some(index) = listed.filter(|&i| i != 0) {
        return Some(text(cf, index));
    }
    method.attributes.iter().find_map(|a| {
        let Attribute::Code { attributes, .. } = a else {
            return None;
        };
        attributes.iter().find_map(|a| match a {
            Attribute::LocalVariableTable { variables, .. } => variables
                .iter()
                .find(|v| v.start_pc == 0 && v.index == slot)
                .map(|v| text(cf, v.name_index)),
            _ => None,
        })
    })
}

/// Whether `method` overrides `Object.equals`, whose documentation asks that `x.equals(null)`
/// returns false.
fn overrides_equals(method: &Method, name: &str, descriptor: &str) -> bool {
    name == "equals"
        && descriptor == "(Ljava/lang/Object;)Z"
        && !method.access_flags.contains(MethodAccessFlags::STATIC)
}

/// Whether the method is the `valueOf(String)` that `javac` gives every enum, which has its own
/// message for a null name.
fn enum_value_of(cf: &ClassFile, method: &Method, name: &str, descriptor: &str) -> bool {
    cf.access_flags
        .contains(ristretto_classfile::ClassAccessFlags::ENUM)
        && method.access_flags.contains(MethodAccessFlags::STATIC)
        && name == "valueOf"
        && descriptor == format!("(Ljava/lang/String;)L{};", class_name(cf))
}

/// The checks of the methods in `files`, the program's class files, by symbol. `reached` says
/// which methods the build compiles.
pub(crate) fn plan(
    files: &Files,
    tables: &NullTables,
    reached: &dyn Fn(&str) -> bool,
) -> BTreeMap<String, MethodArgumentChecks> {
    let mut plan = BTreeMap::new();
    for (class, cf) in files {
        let Some(info) = tables.classes.get(class) else {
            continue;
        };
        for method in &cf.methods {
            let name = text(cf, method.name_index);
            let descriptor = text(cf, method.descriptor_index);
            let id = crate::MethodName {
                name: name.clone(),
                descriptor: descriptor.clone(),
            };
            let Some(declared) = info.methods.get(&id) else {
                continue;
            };
            if declared.code != CodeStatus::Checked
                || declared.generated
                || overrides_equals(method, &name, &descriptor)
                || enum_value_of(cf, method, &name, &descriptor)
            {
                continue;
            }
            let non_null: Vec<usize> = declared
                .parameters
                .iter()
                .enumerate()
                .filter(|(_, p)| {
                    p.as_ref()
                        .is_some_and(|d| d.nullness() == Nullness::NonNull)
                })
                .map(|(position, _)| position)
                .collect();
            let symbol = mangle_method_symbol(class, &name, &descriptor);
            if non_null.is_empty() || !reached(&symbol) {
                continue;
            }
            let Some(reader) = Reader::new(files, cf, method, &descriptor) else {
                continue;
            };
            let tested = reader.start(0).tested;
            let count = parse_method_descriptor(&descriptor)
                .expect("a method descriptor parses")
                .params
                .len();
            let slots = slots(method, &descriptor);
            let checks: Vec<ArgumentCheck> = non_null
                .into_iter()
                .filter(|p| !tested.contains(p))
                .map(|position| ArgumentCheck {
                    parameter: position,
                    message: parameter_name(cf, method, position, count, slots[position])
                        .unwrap_or_else(|| {
                            let declared = info.positions[&id][position]
                                .expect("a parameter declared non-null is written in the source");
                            format!("parameter {}", declared + 1)
                        }),
                })
                .collect();
            if checks.is_empty() {
                continue;
            }
            let line = method.attributes.iter().find_map(|a| match a {
                Attribute::Code { attributes, .. } => {
                    let lines = extract_line_table(attributes, &method.attributes, &reader.offsets)
                        .expect("a lifted method's line table reads");
                    lookup_source_line(&lines, 0)
                }
                _ => None,
            });
            plan.insert(symbol, MethodArgumentChecks { checks, line });
        }
    }
    plan
}
