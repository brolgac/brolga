//! Which reads of a collection the null check may take to give a value.
//!
//! `get`, `poll` and `peek` are documented to give null where there is nothing to give. Where a
//! method has just asked the same collection whether there is, and nothing since can have
//! changed it, there is something: the key is in the map after `containsKey` or `putIfAbsent`
//! and on a walk over `keySet()`, and a queue that isn't empty has a head.
//!
//! That is a forward dataflow of its own over one method, where a fact holds only if every path
//! establishes it. It knows a few exact shapes of bytecode. The collection is a field, of `this`
//! or `static`, and a key is a local variable; anything else is refused. A call ends every fact
//! if it may change a collection, and the facts of a field it may write. A fact doesn't begin
//! where the call that asks may itself write the field, or where computing the value of a
//! `putIfAbsent` may write it or change a collection, because the collection asked is then not
//! the one that is read afterwards.
//!
//! A fact says the entry is there, not that it isn't null. That rests on the field's declared
//! type, which must say its contents aren't null.

use crate::{
    finding::CodeOffsets,
    hierarchy::ProgramMetadata,
    null_flow::{CallWrites, Writes, initialized_owner, member},
    null_marks::NullTables,
};
use ristretto_classfile::{
    ClassFile, ConstantPool,
    attributes::{Attribute, ExceptionTableEntry, Instruction},
};
use rustc_hash::FxHashSet;
use std::{
    collections::{BTreeMap, BTreeSet},
    ops::Range,
};

/// The declared types a map's facts are kept for. A program's own collection, and one that
/// other threads or the garbage collector change by design, is none of them.
const MAPS: [&str; 7] = [
    "java/util/Map",
    "java/util/HashMap",
    "java/util/LinkedHashMap",
    "java/util/TreeMap",
    "java/util/SortedMap",
    "java/util/NavigableMap",
    "java/util/SequencedMap",
];
const QUEUES: [&str; 5] = [
    "java/util/Queue",
    "java/util/Deque",
    "java/util/ArrayDeque",
    "java/util/PriorityQueue",
    "java/util/LinkedList",
];

/// Facts beyond this many in one method are not kept, which refuses what rests on them. It is
/// what a set of them fits in.
const MOST_FACTS: usize = 64;

#[derive(Clone, PartialEq, Eq, PartialOrd, Ord, Hash)]
struct Field {
    owner: String,
    name: String,
    descriptor: String,
}

#[derive(Clone, PartialEq, Eq, PartialOrd, Ord)]
enum Fact {
    /// The map in the field has an entry for the key in the local.
    Entry(Field, usize),
    /// The queue in the field isn't empty.
    Some(Field),
    /// The iterator in the local walks the keys of the map in the field.
    Keys(Field, usize),
    /// The key in the local is one that a walk over the map in the field gave.
    Walked(Field, usize),
}

impl Fact {
    fn field(&self) -> &Field {
        match self {
            Self::Entry(field, _)
            | Self::Some(field)
            | Self::Keys(field, _)
            | Self::Walked(field, _) => field,
        }
    }

    fn local(&self) -> Option<usize> {
        match self {
            Self::Entry(_, local) | Self::Keys(_, local) | Self::Walked(_, local) => Some(*local),
            Self::Some(_) => None,
        }
    }
}

/// Where a fact begins.
#[derive(Clone, Copy)]
enum When {
    /// After the instruction, however it leaves.
    After,
    /// Where the branch is taken.
    Taken,
    /// Where it isn't.
    NotTaken,
    /// After the instruction, if this other fact still holds there.
    Given(usize),
}

pub(crate) struct Method<'a> {
    /// Its `assert` statements, which are taken to be on: by the instruction that reads the
    /// flag, the first one after the statement.
    pub(crate) asserts: &'a BTreeMap<usize, usize>,
    pub(crate) cf: &'a ClassFile<'a>,
    pub(crate) symbol: &'a str,
    pub(crate) is_static: bool,
    pub(crate) code: &'a [Instruction],
    pub(crate) handlers: &'a [ExceptionTableEntry],
    /// The classes whose use in this method can't run or wait for code.
    pub(crate) known: &'a BTreeSet<String>,
}

fn load(i: &Instruction) -> Option<usize> {
    match i {
        Instruction::Aload(n) => Some(usize::from(*n)),
        Instruction::Aload_w(n) => Some(usize::from(*n)),
        Instruction::Aload_0 => Some(0),
        Instruction::Aload_1 => Some(1),
        Instruction::Aload_2 => Some(2),
        Instruction::Aload_3 => Some(3),
        _ => None,
    }
}

pub(crate) fn stored(i: &Instruction) -> Option<(usize, usize)> {
    let one = |n: usize| Some((n, 1));
    match i {
        Instruction::Istore(n) | Instruction::Fstore(n) | Instruction::Astore(n) => {
            one(usize::from(*n))
        }
        Instruction::Lstore(n) | Instruction::Dstore(n) => Some((usize::from(*n), 2)),
        Instruction::Istore_w(n) | Instruction::Fstore_w(n) | Instruction::Astore_w(n) => {
            one(usize::from(*n))
        }
        Instruction::Lstore_w(n) | Instruction::Dstore_w(n) => Some((usize::from(*n), 2)),
        Instruction::Istore_0 | Instruction::Fstore_0 | Instruction::Astore_0 => one(0),
        Instruction::Istore_1 | Instruction::Fstore_1 | Instruction::Astore_1 => one(1),
        Instruction::Istore_2 | Instruction::Fstore_2 | Instruction::Astore_2 => one(2),
        Instruction::Istore_3 | Instruction::Fstore_3 | Instruction::Astore_3 => one(3),
        Instruction::Lstore_0 | Instruction::Dstore_0 => Some((0, 2)),
        Instruction::Lstore_1 | Instruction::Dstore_1 => Some((1, 2)),
        Instruction::Lstore_2 | Instruction::Dstore_2 => Some((2, 2)),
        Instruction::Lstore_3 | Instruction::Dstore_3 => Some((3, 2)),
        _ => None,
    }
}

struct Call {
    owner: String,
    name: String,
    descriptor: String,
}

fn called(cp: &ConstantPool<'_>, i: &Instruction) -> Option<Call> {
    let index = match i {
        Instruction::Invokevirtual(n)
        | Instruction::Invokeinterface(n, _)
        | Instruction::Invokespecial(n)
        | Instruction::Invokestatic(n) => *n,
        _ => return None,
    };
    let (owner, name, descriptor) = member(cp, index);
    Some(Call {
        owner,
        name,
        descriptor,
    })
}

struct Shapes<'a> {
    method: &'a Method<'a>,
    metadata: &'a ProgramMetadata,
    tables: &'a NullTables,
    collections: &'a Collections,
    /// The instructions that a branch or a handler can enter at.
    entered: Vec<bool>,
}

impl Shapes<'_> {
    /// Whether control reaches each instruction after `first` up to `last` only from the one
    /// before it.
    fn straight(&self, first: usize, last: usize) -> bool {
        (first + 1..=last).all(|pc| !self.entered[pc])
    }

    /// The field whose value the instructions ending before `end` push, and where they begin.
    fn receiver(&self, end: usize, owner: &str) -> Option<(Field, usize)> {
        let cp = &self.method.cf.constant_pool;
        let at = end.checked_sub(1)?;
        let (index, first) = match self.method.code[at] {
            Instruction::Getstatic(n) => (n, at),
            Instruction::Getfield(n) => {
                let first = at.checked_sub(1)?;
                (!self.method.is_static && load(&self.method.code[first]) == Some(0))
                    .then_some((n, first))?
            }
            _ => return None,
        };
        let (class, name, descriptor) = member(cp, index);
        let field = self.metadata.resolve_field(&class, &name, &descriptor)?;
        let declarer = field.declarer.name.clone();
        let declared = descriptor.strip_prefix('L')?.strip_suffix(';')?;
        let holds = self.tables.classes.get(&declarer).is_some_and(|c| {
            c.contents_not_null
                .contains(&(name.clone(), descriptor.clone()))
        });
        let field = Field {
            owner: declarer,
            name,
            descriptor: descriptor.clone(),
        };
        (holds
            && self.collections.known(self.metadata, &field, declared)
            // The call names the field's type or one that it extends.
            && (owner == declared || MAPS.contains(&owner) || QUEUES.contains(&owner)))
        .then_some((field, first))
    }

    /// The receiver and the key of the call at `pc`, which takes one key.
    fn keyed(&self, pc: usize, owner: &str) -> Option<(Field, usize, usize)> {
        let at = pc.checked_sub(1)?;
        let key = load(&self.method.code[at])?;
        let (field, first) = self.receiver(at, owner)?;
        Some((field, key, first))
    }

    /// Where the instructions ending before `end` that push a value which isn't null begin: a
    /// constant, or a new object.
    fn value(&self, end: usize) -> Option<usize> {
        let code = self.method.code;
        let cp = &self.method.cf.constant_pool;
        let at = end.checked_sub(1)?;
        if matches!(code[at], Instruction::Ldc(_) | Instruction::Ldc_w(_)) {
            return Some(at);
        }
        let call = called(cp, &code[at])?;
        if !matches!(code[at], Instruction::Invokespecial(_)) || call.name != "<init>" {
            return None;
        }
        // Back over the arguments, which are loads and constants, to `new` and `dup`.
        let mut first = at;
        loop {
            first = first.checked_sub(1)?;
            match code[first] {
                Instruction::Dup => break,
                Instruction::Ldc(_)
                | Instruction::Ldc_w(_)
                | Instruction::Iconst_0
                | Instruction::Iconst_1
                | Instruction::Iconst_2
                | Instruction::Iconst_3
                | Instruction::Iconst_4
                | Instruction::Iconst_5
                | Instruction::Bipush(_)
                | Instruction::Sipush(_)
                | Instruction::Iload(_)
                | Instruction::Iload_0
                | Instruction::Iload_1
                | Instruction::Iload_2
                | Instruction::Iload_3 => {}
                ref i if load(i).is_some() => {}
                _ => return None,
            }
        }
        let new = first.checked_sub(1)?;
        matches!(code[new], Instruction::New(_)).then_some(new)
    }
}

/// What the program's classes say of the collections in its fields.
pub(crate) struct Collections {
    /// The declared types of [`MAPS`] and [`QUEUES`] that no class of the program extends or
    /// implements.
    unextended: FxHashSet<String>,
    /// Whether the program can make a collection that other threads or the garbage collector
    /// change by design, which a field declared as an interface could then hold.
    shared: bool,
    /// The fields to which only a new collection of the library's, of one of [`MAPS`] or
    /// [`QUEUES`], or one that `Map.of` and its like give, is ever stored.
    fresh: FxHashSet<Field>,
}

impl Collections {
    /// Whether the field `field`, declared as `declared`, holds only collections whose methods
    /// are known: by what is stored in it, or else by what the program has that could be.
    fn known(&self, metadata: &ProgramMetadata, field: &Field, declared: &str) -> bool {
        let listed = MAPS.contains(&declared) || QUEUES.contains(&declared);
        listed
            && (self.fresh.contains(field)
                || (self.unextended.contains(declared)
                    && (!self.shared || !metadata.get(declared).is_some_and(|c| c.is_interface))))
    }
}

/// Reads [`Collections`] off the program's classes, which `files` holds. `generated` holds the
/// classes made for method handles, `VarHandle`s and field updaters: a field that one of them
/// stores to is stored to by code of which nothing is known. `shared` is
/// [`CallWrites::shared`].
pub(crate) fn collections(
    metadata: &ProgramMetadata,
    files: &BTreeMap<String, &ClassFile>,
    generated: &[&ClassFile],
    shared: bool,
) -> Collections {
    let unextended: FxHashSet<String> = MAPS
        .iter()
        .chain(&QUEUES)
        .filter(|&&declared| {
            metadata.get(declared).is_some()
                && !files.keys().any(|own| metadata.is_subtype(own, declared))
        })
        .map(|&declared| declared.to_owned())
        .collect();
    let mut fresh = FxHashSet::default();
    let mut other = FxHashSet::default();
    for (cf, given) in files
        .values()
        .map(|cf| (cf, true))
        .chain(generated.iter().map(|cf| (cf, false)))
    {
        let cp = &cf.constant_pool;
        for attribute in cf.methods.iter().flat_map(|m| &m.attributes) {
            let Attribute::Code { code, .. } = attribute else {
                continue;
            };
            let offsets = CodeOffsets::new(code);
            let entered: FxHashSet<usize> = code
                .iter()
                .enumerate()
                .flat_map(|(pc, i)| i.branch_offsets().map(move |d| (pc, d)))
                .map(|(pc, d)| {
                    offsets
                        .branch_target(pc, d)
                        .expect("verified branch target")
                })
                .collect();
            for (pc, instruction) in code.iter().enumerate() {
                let (Instruction::Putfield(index) | Instruction::Putstatic(index)) = instruction
                else {
                    continue;
                };
                let (class, name, descriptor) = member(cp, *index);
                let Some(field) = metadata.resolve_field(&class, &name, &descriptor) else {
                    continue;
                };
                let field = Field {
                    owner: field.declarer.name.clone(),
                    name,
                    descriptor,
                };
                // What the instruction before made, where nothing else leads here.
                let made = pc.checked_sub(1).filter(|_| !entered.contains(&pc));
                let new = made
                    .and_then(|at| called(cp, &code[at]).map(|call| (at, call)))
                    .is_some_and(|(at, call)| match code[at] {
                        Instruction::Invokespecial(_) => {
                            let owner = call.owner.as_str();
                            call.name == "<init>"
                                && (MAPS.contains(&owner) || QUEUES.contains(&owner))
                        }
                        Instruction::Invokestatic(_) => {
                            call.owner == "java/util/Map"
                                && matches!(call.name.as_str(), "of" | "ofEntries" | "copyOf")
                        }
                        _ => false,
                    });
                if new && given {
                    fresh.insert(field);
                } else {
                    other.insert(field);
                }
            }
        }
    }
    fresh.retain(|field| !other.contains(field));
    Collections {
        unextended,
        shared,
        fresh,
    }
}

/// The walks that the iterator in `local` may be on. Which of them it is on where an
/// instruction uses it is the one whose fact holds there, because a store to the local ends the
/// fact of the walk before.
fn walks(facts: &[Fact], local: usize) -> Vec<usize> {
    facts
        .iter()
        .enumerate()
        .filter(|(_, f)| matches!(f, Fact::Keys(_, l) if *l == local))
        .map(|(number, _)| number)
        .collect()
}

fn number(facts: &mut Vec<Fact>, fact: Fact) -> Option<usize> {
    facts.iter().position(|f| *f == fact).or_else(|| {
        (facts.len() < MOST_FACTS).then(|| {
            facts.push(fact);
            facts.len() - 1
        })
    })
}

/// The instructions of `method`, among its calls of `get`, `poll` and `peek`, that give a value.
pub(crate) fn proven(
    method: &Method<'_>,
    metadata: &ProgramMetadata,
    tables: &NullTables,
    writes: &CallWrites,
    collections: &Collections,
) -> BTreeSet<usize> {
    let code = method.code;
    let cp = &method.cf.constant_pool;
    // `this` is what `aload_0` reads only where nothing replaces it.
    if !method.is_static && code.iter().any(|i| stored(i).is_some_and(|(n, _)| n == 0)) {
        return BTreeSet::new();
    }
    let reads = code
        .iter()
        .any(|i| called(cp, i).is_some_and(|c| matches!(c.name.as_str(), "get" | "poll" | "peek")));
    if !reads {
        return BTreeSet::new();
    }
    let offsets = CodeOffsets::new(code);
    let offsets = &offsets;
    let targets = move |pc: usize| {
        code[pc].branch_offsets().map(move |displacement| {
            offsets
                .branch_target(pc, displacement)
                .expect("verified branch target")
        })
    };
    let handled: Vec<usize> = method
        .handlers
        .iter()
        .map(|handler| {
            offsets
                .index_at(i64::from(handler.handler_pc))
                .expect("handler target")
        })
        .collect();
    let successors: Vec<Vec<usize>> = code
        .iter()
        .enumerate()
        .map(|(pc, instruction)| {
            let op = instruction.code();
            if matches!(op, 172..=177 | 191) {
                return Vec::new();
            }
            // The jump over an `assert` that is off.
            if pc > 0 && method.asserts.contains_key(&(pc - 1)) {
                return vec![pc + 1];
            }
            let falls = !matches!(op, 167 | 170 | 171 | 200);
            falls
                .then_some(pc + 1)
                .into_iter()
                .chain(targets(pc))
                .collect()
        })
        .collect();
    let mut entered = vec![false; code.len()];
    for to in (0..code.len())
        .flat_map(targets)
        .chain(handled.iter().copied())
    {
        entered[to] = true;
    }
    let shapes = Shapes {
        method,
        metadata,
        tables,
        collections,
        entered,
    };

    let mut facts: Vec<Fact> = Vec::new();
    let mut begins: BTreeMap<usize, Vec<(usize, When)>> = BTreeMap::new();
    // What a fact's beginning rests on: the instruction, the fact, the calls that must not
    // write its field, and the instructions that must end nothing of it.
    let mut asked: Vec<(usize, usize, Range<usize>, Range<usize>)> = Vec::new();
    // Calls that only read what a walk is over, by the facts that show they are on it.
    let mut reading: BTreeMap<usize, Vec<usize>> = BTreeMap::new();
    // The reads and the facts of which each needs one.
    let mut needs: Vec<(usize, u64)> = Vec::new();
    for (pc, instruction) in code.iter().enumerate() {
        let Some(call) = called(cp, instruction) else {
            continue;
        };
        let owner = call.owner.as_str();
        let map = MAPS.contains(&owner);
        let queue = QUEUES.contains(&owner);
        let branch = |wanted: fn(&Instruction) -> bool| {
            code.get(pc + 1).filter(|i| wanted(i)).map(|_| pc + 1)
        };
        let ifeq = branch(|i| matches!(i, Instruction::Ifeq(_)));
        let ifne = branch(|i| matches!(i, Instruction::Ifne(_)));
        match (call.name.as_str(), call.descriptor.as_str()) {
            ("containsKey", "(Ljava/lang/Object;)Z") if map => {
                let Some((field, key, first)) = shapes.keyed(pc, owner) else {
                    continue;
                };
                let Some((at, when)) = ifeq
                    .map(|at| (at, When::NotTaken))
                    .or_else(|| ifne.map(|at| (at, When::Taken)))
                else {
                    continue;
                };
                if shapes.straight(first, at)
                    && let Some(fact) = number(&mut facts, Fact::Entry(field, key))
                {
                    begins.entry(at).or_default().push((fact, when));
                    asked.push((at, fact, pc..pc + 1, pc..pc));
                }
            }
            ("isEmpty", "()Z") if queue => {
                let Some((field, first)) = shapes.receiver(pc, owner) else {
                    continue;
                };
                let Some((at, when)) = ifne
                    .map(|at| (at, When::NotTaken))
                    .or_else(|| ifeq.map(|at| (at, When::Taken)))
                else {
                    continue;
                };
                if shapes.straight(first, at)
                    && let Some(fact) = number(&mut facts, Fact::Some(field))
                {
                    begins.entry(at).or_default().push((fact, when));
                    asked.push((at, fact, pc..pc + 1, pc..pc));
                }
            }
            ("putIfAbsent", "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;") if map => {
                let Some(value) = shapes.value(pc) else {
                    continue;
                };
                let Some((field, key, first)) = shapes.keyed(value, owner) else {
                    continue;
                };
                // What an `assert` puts isn't there when assertions are off.
                let asserted = method
                    .asserts
                    .range(..pc)
                    .next_back()
                    .is_some_and(|(_, &end)| pc < end);
                if !asserted
                    && shapes.straight(first, pc)
                    && let Some(fact) = number(&mut facts, Fact::Entry(field, key))
                {
                    begins.entry(pc).or_default().push((fact, When::After));
                    asked.push((pc, fact, pc..pc + 1, value..pc));
                }
            }
            // `R.keySet().iterator()` stored, then `key = (K) it.next()` stored.
            ("keySet", "()Ljava/util/Set;") if map => {
                let Some((field, first)) = shapes.receiver(pc, owner) else {
                    continue;
                };
                let iterator = code.get(pc + 1).and_then(|i| called(cp, i));
                let Some((local, 1)) = code.get(pc + 2).and_then(stored) else {
                    continue;
                };
                if iterator.is_some_and(|c| c.name == "iterator")
                    && shapes.straight(first, pc + 2)
                    && let Some(fact) = number(&mut facts, Fact::Keys(field, local))
                {
                    begins.entry(pc + 2).or_default().push((fact, When::After));
                    asked.push((pc + 2, fact, pc..pc + 2, pc..pc));
                }
            }
            ("hasNext", "()Z") if owner == "java/util/Iterator" => {
                let Some(iterator) = pc.checked_sub(1).and_then(|at| load(&code[at])) else {
                    continue;
                };
                if shapes.straight(pc - 1, pc) {
                    reading.insert(pc, walks(&facts, iterator));
                }
            }
            ("next", "()Ljava/lang/Object;") if owner == "java/util/Iterator" => {
                let Some(iterator) = pc.checked_sub(1).and_then(|at| load(&code[at])) else {
                    continue;
                };
                let cast = matches!(code.get(pc + 1), Some(Instruction::Checkcast(_)));
                let at = pc + if cast { 2 } else { 1 };
                let Some((key, 1)) = code.get(at).and_then(stored) else {
                    continue;
                };
                if !shapes.straight(pc - 1, at) {
                    continue;
                }
                let walks = walks(&facts, iterator);
                for &walk in &walks {
                    let entry = Fact::Walked(facts[walk].field().clone(), key);
                    if let Some(entry) = number(&mut facts, entry) {
                        begins
                            .entry(at)
                            .or_default()
                            .push((entry, When::Given(walk)));
                    }
                }
                reading.insert(pc, walks);
            }
            ("get", "(Ljava/lang/Object;)Ljava/lang/Object;") if map => {
                if let Some((field, key, first)) = shapes.keyed(pc, owner)
                    && shapes.straight(first, pc)
                    && let Some(fact) = number(&mut facts, Fact::Entry(field.clone(), key))
                {
                    // On a walk, the read of the key it gave ends nothing that the next
                    // round rests on.
                    let walked = facts
                        .iter()
                        .position(|f| *f == Fact::Walked(field.clone(), key));
                    needs.push((pc, 1 << fact | walked.map_or(0, |walked| 1 << walked)));
                    reading.insert(pc, walked.into_iter().collect());
                }
            }
            ("poll" | "peek", "()Ljava/lang/Object;") if queue => {
                if let Some((field, first)) = shapes.receiver(pc, owner)
                    && shapes.straight(first, pc)
                    && let Some(fact) = number(&mut facts, Fact::Some(field))
                {
                    needs.push((pc, 1 << fact));
                }
            }
            _ => {}
        }
    }
    if needs.is_empty() {
        return BTreeSet::new();
    }

    // What each instruction ends.
    let writes_field = |fact: &Fact, written: &Writes| {
        let field = fact.field();
        let number = writes
            .fields
            .get(&(
                field.owner.clone(),
                field.name.clone(),
                field.descriptor.clone(),
            ))
            .copied();
        // A `final` field has no number and is never written.
        number.is_some_and(|n| written.may_write(Some(n)))
    };
    let lasting = |fact: &Fact, written: &Writes| {
        !written.may_write(Some(CallWrites::COLLECTIONS)) && !writes_field(fact, written)
    };
    let mask = |keep: &dyn Fn(&Fact) -> bool| {
        facts
            .iter()
            .enumerate()
            .filter(|(_, f)| keep(f))
            .fold(0u64, |mask, (i, _)| mask | 1 << i)
    };
    let kept: Vec<u64> = code
        .iter()
        .enumerate()
        .map(|(pc, instruction)| {
            let mut keep = !0;
            if let Some((local, width)) = stored(instruction) {
                keep &= mask(&|f| f.local().is_none_or(|l| l < local || l >= local + width));
            }
            let offset = offsets.byte_offset(pc);
            match instruction {
                Instruction::Monitorenter => keep = 0,
                Instruction::Putfield(n) | Instruction::Putstatic(n) => {
                    let (_, name, descriptor) = member(cp, *n);
                    keep &= mask(&|f| f.field().name != name || f.field().descriptor != descriptor);
                }
                _ => {}
            }
            // A call, and a read of a `volatile` field, may end what other code changes.
            let reads_volatile = matches!(
                instruction,
                Instruction::Getfield(n) | Instruction::Getstatic(n)
                    if {
                        let (c, n, d) = member(cp, *n);
                        metadata
                            .resolve_field(&c, &n, &d)
                            .is_none_or(|field| field.field.is_volatile)
                    }
            );
            if reads_volatile || matches!(instruction.code(), 182..=186) {
                let written = &writes.call(method.symbol, offset).stored;
                keep &= mask(&|f| lasting(f, written));
            }
            if let Some(owner) = initialized_owner(instruction, cp, metadata)
                && !method.known.contains(&owner)
            {
                let written = &writes.initialization(method.symbol, &owner).stored;
                keep &= mask(&|f| lasting(f, written));
            }
            keep
        })
        .collect();

    // What an `assert` ends doesn't hold after it, also where the `assert` asks again: with
    // assertions off, what changed the collection hasn't happened. The asking itself is no change.
    let asking: BTreeSet<usize> = asked
        .iter()
        .flat_map(|(_, _, calls, _)| calls.clone())
        .collect();
    let outlasting: BTreeMap<usize, (usize, u64)> = method
        .asserts
        .iter()
        .map(|(&start, &end)| {
            let inside = (start + 2..end).filter(|pc| !asking.contains(pc));
            (start, (end, inside.fold(!0, |mask, pc| mask & kept[pc])))
        })
        .collect();

    for (at, fact, calls, ending) in asked {
        let writing = calls
            .into_iter()
            .filter(|&pc| matches!(code[pc].code(), 182..=186))
            .any(|pc| {
                let written = &writes.call(method.symbol, offsets.byte_offset(pc)).stored;
                writes_field(&facts[fact], written)
            });
        if writing || ending.into_iter().any(|pc| kept[pc] & (1 << fact) == 0) {
            begins
                .entry(at)
                .or_default()
                .retain(|&(begun, _)| begun != fact);
        }
    }

    // Each instruction's facts only shrink from the first set that reaches it.
    let mut before: Vec<Option<u64>> = vec![None; code.len()];
    let mut work = Vec::new();
    for &at in std::iter::once(&0).chain(&handled) {
        before[at] = Some(0);
        work.push(at);
    }
    while let Some(pc) = work.pop() {
        let held = before[pc].expect("queued instructions were reached");
        let mut spared = 0;
        for &walk in reading.get(&pc).into_iter().flatten() {
            if held & (1 << walk) != 0 {
                let written = &writes.call(method.symbol, offsets.byte_offset(pc)).stored;
                let map = facts[walk].field();
                spared |= mask(&|f| f.field() == map && !writes_field(f, written));
            }
        }
        let after = held & (kept[pc] | spared);
        let target = targets(pc).next();
        for &to in &successors[pc] {
            let mut out = after;
            let left = outlasting
                .range(..pc)
                .next_back()
                .filter(|(_, (end, _))| pc < *end && to == *end)
                .map_or(!0, |(_, &(_, outlasting))| outlasting);
            for &(fact, when) in begins.get(&pc).into_iter().flatten() {
                // A branch to the next instruction says nothing.
                let holds = match when {
                    When::After => true,
                    When::Taken => target == Some(to) && to != pc + 1,
                    When::NotTaken => target != Some(to),
                    When::Given(needed) => after & (1 << needed) != 0,
                };
                if holds {
                    out |= 1 << fact;
                }
            }
            out &= left;
            let joined = before[to].map_or(out, |old| old & out);
            if before[to] != Some(joined) {
                before[to] = Some(joined);
                work.push(to);
            }
        }
    }
    needs
        .into_iter()
        .filter(|&(pc, any)| before[pc].is_some_and(|held| held & any != 0))
        .map(|(pc, _)| pc)
        .collect()
}
