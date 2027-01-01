//! Intraprocedural null checking of original bytecode, before any optimization.
use crate::{
    Finding, FindingKind, FindingLocation, MethodName, ProgramMetadata,
    descriptor::{JvmType, parse_method_descriptor},
    finding::{CodeOffsets, extract_line_table, lookup_source_line},
    null_marks::{CodeStatus, Declared, NullTables, Nullness},
};
use ristretto_classfile::{
    ClassFile, Constant, ConstantPool, Field, Method, MethodAccessFlags,
    attributes::{Attribute, Instruction},
};
use rustc_hash::{FxHashMap, FxHashSet};
use std::collections::{BTreeMap, BTreeSet, VecDeque};

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum State {
    Null,
    NonNull,
    Maybe,
    Unknown,
}
impl State {
    fn join(self, other: Self) -> Self {
        if self == other {
            self
        } else if matches!(self, Self::Null | Self::Maybe)
            || matches!(other, Self::Null | Self::Maybe)
        {
            Self::Maybe
        } else {
            Self::Unknown
        }
    }
    fn bad(self) -> bool {
        matches!(self, Self::Null | Self::Maybe)
    }
}
/// How a field's value was last shown not to be null.
#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord)]
enum Proof {
    Tested,
    Set,
    Either,
}
impl Proof {
    fn join(self, other: Self) -> Self {
        if self == other { self } else { Self::Either }
    }
}
/// What ended that. Where paths differ, the first in this order is named.
#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord)]
enum Cause {
    Call,
    /// The instruction that may initialize a class.
    FirstUse(usize),
    /// The same, for a class whose initialization isn't tracked.
    Use(usize),
    Synchronized,
    /// A read of a `volatile` field.
    Volatile,
    Write,
    Handler,
}
/// What a message can say of a field of one object: how it was shown not to be null, and
/// what has ended that since.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
struct History {
    ended: Option<Cause>,
    proof: Proof,
}
impl History {
    /// Where only one path has ended it, that path alone gives the words.
    fn join(self, other: Self) -> Self {
        match (self.ended, other.ended) {
            (Some(_), None) => self,
            (None, Some(_)) => other,
            (mine, theirs) => Self {
                ended: mine.into_iter().chain(theirs).min(),
                proof: self.proof.join(other.proof),
            },
        }
    }
}
/// By receiver identity, which is 0 for a static field, and field.
type Histories = BTreeMap<(usize, usize), History>;
#[derive(Clone, Debug, PartialEq, Eq)]
struct Value {
    state: State,
    alias: usize,
    origin: Option<usize>,
    levels: Vec<Nullness>,
    predicate: Option<usize>,
    predicate_state: Option<State>,
    pattern_switch: bool,
    constant: Option<bool>,
    boolean: bool,
    /// The result of a library method that declares nothing of it.
    library: bool,
    /// Only for messages: a test or assignment that still holds, or what ended one.
    /// At most one of the two is present.
    proof: Option<Proof>,
    lapse: Option<(Cause, Proof)>,
    parameter: Option<usize>,
    zero: Vec<usize>,
    nonzero: Vec<usize>,
}
impl Value {
    fn unknown() -> Self {
        Self {
            state: State::Unknown,
            alias: 0,
            origin: None,
            levels: vec![],
            predicate: None,
            predicate_state: None,
            pattern_switch: false,
            constant: None,
            boolean: false,
            library: false,
            proof: None,
            lapse: None,
            parameter: None,
            zero: vec![],
            nonzero: vec![],
        }
    }
}
/// A field by the class that declares it, its name and its descriptor.
pub type FieldKey = (String, String, String);

/// The ordinary fields that running some code may write.
#[derive(Clone, Debug, Default, PartialEq, Eq, Hash)]
pub enum Writes {
    /// Nothing is known, so every field.
    #[default]
    All,
    /// Only these, by their numbers in [`CallWrites::fields`], in order.
    Fields(Vec<u32>),
}
impl Writes {
    /// Whether the field with this number may be written. A field without a number always may.
    pub(crate) fn may_write(&self, field: Option<u32>) -> bool {
        match (self, field) {
            (Self::Fields(written), Some(field)) => written.binary_search(&field).is_ok(),
            _ => true,
        }
    }
}

/// What running some code does to the ordinary fields.
#[derive(Clone, Debug, Default, PartialEq, Eq, Hash)]
pub struct Change {
    /// The fields it may store to, so that each may then hold another object.
    pub stored: Writes,
    /// Those it may set to null, among `stored`. A field that isn't one of them, and that was
    /// shown not to be null, still isn't.
    pub nulled: Writes,
}

/// The code of which nothing is known.
static ANYTHING: Change = Change {
    stored: Writes::All,
    nulled: Writes::All,
};

/// The stores whose value can't be null, by the method's symbol and the bytecode offset.
pub type NonNullStores = FxHashMap<String, FxHashSet<u32>>;

/// What the program's stores to fields put there.
#[derive(Default)]
pub struct StoredValues {
    pub nonnull: NonNullStores,
    /// The fields that some store may set to null.
    pub nullable: FxHashSet<FieldKey>,
}

/// What the whole program says of the fields that calls and class initialization write.
/// Whatever it has no entry for writes every field.
#[derive(Default)]
pub struct CallWrites {
    /// The possible receivers from main. Without an entry point every supplied class counts.
    pub instantiated: Option<FxHashSet<String>>,
    /// The fields that have a number.
    pub fields: FxHashMap<FieldKey, u32>,
    /// By the calling method's symbol and the bytecode offset of the instruction, the place in
    /// [`CallWrites::sets`] of what it writes.
    pub calls: FxHashMap<String, FxHashMap<u32, u32>>,
    /// The sets that [`CallWrites::calls`] names, each once.
    pub sets: Vec<Change>,
    /// Whether the program can make a collection that other threads or the garbage collector
    /// change by design.
    pub shared: bool,
    /// By the class whose first use runs or waits for the initialization: for a method that only
    /// `main`'s task runs, and for one that other tasks run too.
    pub initializations: FxHashMap<String, [Change; 2]>,
    /// The methods that a task other than `main`'s can run, by symbol.
    pub run_by_others: FxHashSet<String>,
    /// The fields that no code can set to null: every store to one puts something else there,
    /// and no code but the program's stores to it.
    pub never_nulled: FxHashSet<u32>,
}
impl CallWrites {
    /// The number that stands for what the collections hold, among the fields a call writes.
    pub const COLLECTIONS: u32 = u32::MAX;

    pub(crate) fn call(&self, method: &str, offset: u32) -> &Change {
        self.calls
            .get(method)
            .and_then(|calls| calls.get(&offset))
            .map_or(&ANYTHING, |&set| &self.sets[set as usize])
    }
    pub(crate) fn initialization(&self, method: &str, class: &str) -> &Change {
        let side = usize::from(self.run_by_others.contains(method));
        self.initializations
            .get(class)
            .map_or(&ANYTHING, |changes| &changes[side])
    }
}

/// A cached field whose value a call can end.
struct Mutable {
    /// The first of its two local slots.
    slot: usize,
    /// The ordinary fields this read can return, by number in [`CallWrites::fields`].
    numbers: Vec<Option<u32>>,
    /// Its place in [`Fields::ordinary`], which histories use.
    place: usize,
    /// What its declaration says of the levels of an array.
    levels: Vec<Nullness>,
}

/// The `assert` statements of a method, as `javac` compiles them: it reads a flag of its own,
/// skips the condition and the `throw` when assertions are off, and goes on. The check takes
/// an assertion to be on, so that what it says holds after it. By the instruction that reads
/// the flag, the first one after the statement.
type Asserts = BTreeMap<usize, usize>;

/// The flag `javac` adds for `assert`: of the class itself, or for an interface of a class it
/// makes for this.
fn is_assert_flag(cf: &ClassFile<'_>, field: &Field) -> bool {
    use ristretto_classfile::FieldAccessFlags as Flags;
    let text = |index| cf.constant_pool.try_get_utf8(index).ok();
    text(field.name_index).is_some_and(|name| *name == "$assertionsDisabled")
        && text(field.descriptor_index).is_some_and(|ty| *ty == "Z")
        && field
            .access_flags
            .contains(Flags::STATIC | Flags::FINAL | Flags::SYNTHETIC)
}

/// Whether `javac` puts the flag for `cf`'s assertions in the class `owner`: the class itself,
/// or for an interface a synthetic class of the same top-level class.
fn holds_assert_flag(cf: &ClassFile<'_>, owner: &str, holder: &ClassFile<'_>) -> bool {
    use ristretto_classfile::ClassAccessFlags as Flags;
    let class = cf.class_name().expect("class name").to_rust_string();
    let outermost = |name: &str| {
        let simple = name.rfind('/').map_or(0, |slash| slash + 1);
        name[simple..]
            .find('$')
            .map_or(name.len(), |nested| simple + nested)
    };
    owner == class
        || cf.access_flags.contains(Flags::INTERFACE)
            && holder.access_flags.contains(Flags::SYNTHETIC)
            && owner[..outermost(owner)] == class[..outermost(&class)]
}

/// The [`Asserts`] of `code`, a method of `cf`. One that assigns a field, or a local variable
/// that exists before it, is left as written: what it assigns isn't there when assertions are
/// off.
fn asserts(
    cf: &ClassFile<'_>,
    code: &[Instruction],
    offsets: &CodeOffsets,
    files: &BTreeMap<String, &ClassFile>,
    parameter_slots: usize,
) -> Asserts {
    let mut found = Asserts::new();
    let cp = &cf.constant_pool;
    let stored = |i: &Instruction| crate::collection_facts::stored(i).map(|(slot, _)| slot);
    for (pc, pair) in code.windows(2).enumerate() {
        let [Instruction::Getstatic(index), skip @ Instruction::Ifne(_)] = pair else {
            continue;
        };
        let (owner, name, descriptor) = member(cp, *index);
        if name != "$assertionsDisabled" || descriptor != "Z" {
            continue;
        }
        let flag = files.get(&owner).is_some_and(|holder| {
            holds_assert_flag(cf, &owner, holder)
                && holder
                    .fields
                    .iter()
                    .any(|field| is_assert_flag(holder, field))
        });
        let Some(end) = skip.branch_offsets().next().map(|to| {
            offsets
                .branch_target(pc + 1, to)
                .expect("verified branch target")
        }) else {
            continue;
        };
        if !flag || end <= pc + 2 {
            continue;
        }
        let existing: BTreeSet<usize> = (0..parameter_slots)
            .chain(code[..pc].iter().filter_map(stored))
            .collect();
        let assigns = code[pc + 2..end].iter().any(|i| {
            matches!(i, Instruction::Putfield(_) | Instruction::Putstatic(_))
                || stored(i).is_some_and(|slot| existing.contains(&slot))
        });
        if !assigns {
            found.insert(pc, end);
        }
    }
    found
}

#[derive(Default)]
struct Fields<'a> {
    asserts: Asserts,
    /// The places in [`Fields::mutable`] of the fields that a call or a first use in an `assert`
    /// may store to, by the instruction that reads its flag.
    asserted_stores: BTreeMap<usize, Vec<usize>>,
    /// The calls of `get`, `poll` and `peek` that give a value, by instruction.
    proven: BTreeSet<usize>,
    writes: Option<&'a CallWrites>,
    method: String,
    /// The calls that only read a field, by instruction.
    accessors: BTreeMap<usize, FieldKey>,
    /// All fields read by a dispatch, including final fields assigned in constructors.
    alternatives: BTreeMap<FieldKey, BTreeSet<FieldKey>>,
    captures: BTreeMap<FieldKey, usize>,
    receiver: Option<usize>,
    cache: BTreeMap<FieldKey, Vec<usize>>,
    mutable: Vec<Mutable>,
    /// The `volatile` fields, which another thread may change at any time.
    volatile: BTreeSet<FieldKey>,
    /// The cache slots of each ordinary field, in the order that histories number them.
    ordinary: Vec<Vec<usize>>,
    initialized: BTreeMap<String, usize>,
    /// The method's class and those superclasses whose use can't run or wait for code.
    known: BTreeSet<String>,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub(crate) struct Frame {
    locals: Vec<Value>,
    stack: Vec<Value>,
    histories: Histories,
}
impl Value {
    /// A proof holds where both paths have one. A lost proof comes from the paths that lost
    /// it, and is dropped where the other path's value may be null for another reason.
    /// Both values still have their states from before the join.
    fn join_history(&mut self, other: &Self) {
        self.lapse = match (self.lapse, other.lapse) {
            (Some((a, p)), Some((b, q))) => Some((a.min(b), p.join(q))),
            (Some(lapse), None) if !other.state.bad() => Some(lapse),
            (None, Some(lapse)) if !self.state.bad() => Some(lapse),
            _ => None,
        };
        self.proof = self.proof.zip(other.proof).map(|(a, b)| a.join(b));
    }
    /// `boolean`, `byte`, `char` and `short` returns and fields keep only the low bits
    /// (JVMS `ireturn`, `putfield`). For a `boolean` that isn't known to be 0 or 1, a result
    /// of 1 still means that the number wasn't zero; a result of 0 means nothing.
    fn narrow_to(&mut self, ty: &JvmType) {
        match ty {
            JvmType::Boolean if !self.boolean => {
                self.zero.clear();
                if self.constant != Some(false) {
                    self.constant = None;
                }
                self.boolean = true;
                self.alias = 0;
            }
            JvmType::Byte | JvmType::Char | JvmType::Short if !self.boolean => {
                *self = Self::unknown();
            }
            _ => {}
        }
    }
    fn rebase(&mut self, offset: usize) {
        if self.alias != 0 {
            self.alias += offset;
        }
        if let Some(alias) = &mut self.predicate {
            *alias += offset;
        }
        for alias in self.zero.iter_mut().chain(&mut self.nonzero) {
            *alias += offset;
        }
    }
}
impl Fields<'_> {
    fn call_writes(&self, offset: u32) -> &Change {
        self.writes
            .map_or(&ANYTHING, |writes| writes.call(&self.method, offset))
    }
    /// The `assert` that the instruction is in: where its flag is read, and the first
    /// instruction after it.
    fn assert_around(&self, pc: usize) -> Option<(usize, usize)> {
        self.asserts
            .range(..pc)
            .next_back()
            .map(|(&start, &end)| (start, end))
            .filter(|&(_, end)| pc < end)
    }
    /// The instruction is in an `assert`, which may not run.
    fn asserted(&self, pc: usize) -> bool {
        self.assert_around(pc).is_some()
    }
    /// Forgets, on the way from `pc` out of an `assert` to `target`, the fields that running it
    /// may have stored to. With assertions off, they still hold what they held before.
    fn leave_assert(&self, pc: usize, target: usize, frame: &mut Frame) {
        let Some((start, end)) = self.assert_around(pc) else {
            return;
        };
        if target != end {
            return;
        }
        self.record(frame);
        for &place in self.asserted_stores.get(&start).into_iter().flatten() {
            let field = &self.mutable[place];
            for (&(_, of), history) in &mut frame.histories {
                if of == field.place {
                    history.ended.get_or_insert(Cause::Call);
                }
            }
            frame.locals[field.slot] = Value::unknown();
            frame.locals[field.slot + 1] = Value::unknown();
        }
    }
    fn initialize(&self, frame: &mut Frame, owner: &str, pc: usize) {
        if self.known.contains(owner) {
            return;
        }
        let slot = self.initialized.get(owner).copied();
        if !slot.is_some_and(|slot| frame.locals[slot].state == State::NonNull) {
            let cause = if slot.is_some() {
                Cause::FirstUse(pc)
            } else {
                Cause::Use(pc)
            };
            let writes = self.writes.map_or(&ANYTHING, |writes| {
                writes.initialization(&self.method, owner)
            });
            self.invalidate(frame, cause, writes);
            // A first use in an `assert` hasn't happened when assertions are off.
            if let Some(slot) = slot.filter(|_| !self.asserted(pc)) {
                frame.locals[slot].state = State::NonNull;
            }
        }
    }
    /// Notes what the cache holds: a proof that still stands, or a test that found null.
    fn record(&self, frame: &mut Frame) {
        for (field, slots) in self.ordinary.iter().enumerate() {
            for &slot in slots {
                let value = &frame.locals[slot + 1];
                if value.alias == 0 {
                    continue;
                }
                let key = (frame.locals[slot].alias, field);
                if let Some(proof) = value.proof {
                    frame.histories.insert(key, History { ended: None, proof });
                } else if value.state == State::Null {
                    frame.histories.remove(&key);
                }
            }
        }
    }
    /// Forgets what `change` ends of the ordinary fields: everything of one that it may set to
    /// null, and of one that it only stores to everything but that the field isn't null.
    fn invalidate(&self, frame: &mut Frame, cause: Cause, change: &Change) {
        self.record(frame);
        // By place in `ordinary`, whether the field may be set to null.
        let mut nulled = vec![true; self.ordinary.len()];
        for field in &self.mutable {
            nulled[field.place] = field.numbers.iter().any(|&n| {
                !n.is_some_and(|id| self.writes.is_some_and(|w| w.never_nulled.contains(&id)))
                    && change.nulled.may_write(n)
            });
        }
        for (&(_, place), history) in &mut frame.histories {
            if nulled[place] {
                history.ended.get_or_insert(cause);
            }
        }
        for field in &self.mutable {
            // A `volatile` field that another task stores to is found out where it is read.
            let stored = field.numbers.iter().any(|&n| change.stored.may_write(n));
            let value = &frame.locals[field.slot + 1];
            if !nulled[field.place] && !stored {
                continue;
            }
            if !nulled[field.place] && value.alias != 0 && value.state == State::NonNull {
                refresh(frame, field.slot, &field.levels);
            } else {
                frame.locals[field.slot] = Value::unknown();
                frame.locals[field.slot + 1] = Value::unknown();
            }
        }
    }
    /// A write ends what is known about the field for every receiver. Where it can't store null,
    /// the field of another receiver that wasn't null still isn't.
    fn store(&self, frame: &mut Frame, key: &FieldKey, receiver: usize, value: Value) {
        let nonnull = value.state == State::NonNull;
        self.store_into(frame, key, nonnull, Some((receiver, value)));
        // A store to one alternative can end a test of the dispatch but cannot
        // establish its result. The receiver may read a different field.
        for (call, fields) in &self.alternatives {
            if fields.contains(key) {
                self.store_into(frame, call, nonnull, None);
            }
        }
    }
    fn store_into(
        &self,
        frame: &mut Frame,
        key: &FieldKey,
        nonnull: bool,
        known: Option<(usize, Value)>,
    ) {
        let Some(slots) = self.cache.get(key) else {
            return;
        };
        let field = slots
            .first()
            .and_then(|first| self.ordinary.iter().position(|s| s.first() == Some(first)));
        self.record(frame);
        if let Some(field) = field {
            for ((_, of), history) in &mut frame.histories {
                if *of == field && !nonnull {
                    history.ended.get_or_insert(Cause::Write);
                }
            }
            if let Some((receiver, value)) = &known {
                if let Some(proof) = value.proof {
                    frame
                        .histories
                        .insert((*receiver, field), History { ended: None, proof });
                } else {
                    frame.histories.remove(&(*receiver, field));
                }
            }
        }
        let holds = |frame: &Frame, slot: usize| {
            let value = &frame.locals[slot + 1];
            value.alias != 0 && value.state == State::NonNull
        };
        let written = known.and_then(|(receiver, value)| {
            let written = slots
                .iter()
                .copied()
                .find(|&slot| holds(frame, slot) && frame.locals[slot].alias == receiver)
                .or_else(|| slots.iter().copied().find(|&slot| !holds(frame, slot)))
                .or_else(|| slots.first().copied())?;
            // The new identities below are numbered after this value's.
            frame.locals[written] = Value {
                alias: receiver,
                ..Value::unknown()
            };
            frame.locals[written + 1] = value;
            Some(written)
        });
        for &slot in slots.iter().filter(|&&slot| Some(slot) != written) {
            let levels = self
                .mutable
                .iter()
                .find(|m| m.slot == slot)
                .map(|m| &m.levels);
            if let Some(levels) = levels
                && nonnull
                && holds(frame, slot)
            {
                refresh(frame, slot, levels);
            } else {
                frame.locals[slot] = Value::unknown();
                frame.locals[slot + 1] = Value::unknown();
            }
        }
    }
    /// The field's value: the cached one, or else `fresh`, which is then cached.
    fn load(
        &self,
        frame: &mut Frame,
        key: &FieldKey,
        receiver: Option<usize>,
        mut fresh: Value,
    ) -> Value {
        let Some(slots) = self.cache.get(key) else {
            return fresh;
        };
        // A static field has no receiver.
        if let Some(&slot) = slots.iter().find(|&&slot| {
            frame.locals[slot + 1].alias != 0
                && receiver.is_none_or(|r| r != 0 && frame.locals[slot].alias == r)
        }) {
            // The same field may be read through declarations with different marks.
            // An unmarked read proves nothing about a later nullable one.
            let mut cached = frame.locals[slot + 1].clone();
            if cached.state == State::Unknown && !cached.library && fresh.state.bad() {
                cached.state = fresh.state;
                cached.origin = fresh.origin;
            }
            for (depth, level) in fresh.levels.iter().enumerate().skip(1) {
                if *level == Nullness::Nullable {
                    if cached.levels.len() <= depth {
                        cached.levels.resize(depth + 1, Nullness::Unspecified);
                    }
                    cached.levels[depth] = *level;
                }
            }
            return cached;
        }
        // Nothing is said of a receiver without an identity.
        if receiver != Some(0)
            && let Some(field) = slots
                .first()
                .and_then(|first| self.ordinary.iter().position(|s| s.first() == Some(first)))
        {
            fresh.lapse = frame
                .histories
                .get(&(receiver.unwrap_or(0), field))
                .and_then(|h| Some((h.ended?, h.proof)));
        }
        if let Some(&slot) = slots
            .iter()
            .find(|&&slot| frame.locals[slot + 1].alias == 0)
        {
            frame.locals[slot] = Value {
                alias: receiver.unwrap_or(0),
                ..Value::unknown()
            };
            frame.locals[slot + 1] = fresh.clone();
        }
        fresh
    }
}
/// Forgets everything of the field in `slot` but that it isn't null: it may hold another object
/// than before.
fn refresh(frame: &mut Frame, slot: usize, levels: &[Nullness]) {
    let old = &frame.locals[slot + 1];
    let kept = Value {
        levels: levels.to_vec(),
        origin: old.origin,
        proof: old.proof,
        ..frame.fresh(State::NonNull, None)
    };
    frame.locals[slot + 1] = kept;
}
impl Frame {
    fn values(&mut self) -> impl Iterator<Item = &mut Value> {
        self.locals.iter_mut().chain(&mut self.stack)
    }
    fn fresh(&self, state: State, origin: Option<usize>) -> Value {
        Value {
            state,
            origin,
            alias: self
                .locals
                .iter()
                .chain(&self.stack)
                .flat_map(|v| {
                    std::iter::once(v.alias)
                        .chain(v.predicate)
                        .chain(v.zero.iter().copied())
                        .chain(v.nonzero.iter().copied())
                })
                .chain(
                    self.histories
                        .keys()
                        .next_back()
                        .map(|&(receiver, _)| receiver),
                )
                .max()
                .unwrap_or(0)
                + 1,
            ..Value::unknown()
        }
    }
    fn pop(&mut self) -> Value {
        self.stack
            .pop()
            .expect("verified bytecode has its operands")
    }
    /// What a test found. A completed use proves as much, but is no test: see `used`.
    fn narrow(&mut self, alias: usize, state: State) {
        if alias != 0 {
            for v in self.values() {
                if v.alias == alias {
                    v.state = state;
                    v.proof = (state == State::NonNull).then_some(Proof::Tested);
                    v.lapse = None;
                }
            }
        }
    }
    fn used(&mut self, alias: usize) {
        if alias != 0 {
            for v in self.values().filter(|v| v.alias == alias) {
                v.state = State::NonNull;
            }
        }
    }
    fn canonicalize(&mut self) {
        let mut ids = BTreeMap::new();
        for v in self.locals.iter().chain(&self.stack) {
            // A direct instanceof test still needs its consumed reference's identity.
            for alias in std::iter::once(v.alias)
                .chain(v.predicate)
                .chain(v.zero.iter().copied())
                .chain(v.nonzero.iter().copied())
                .filter(|a| *a != 0)
            {
                let next = ids.len() + 1;
                ids.entry(alias).or_insert(next);
            }
        }
        for v in self.values() {
            v.alias = ids.get(&v.alias).copied().unwrap_or(0);
            v.predicate = v.predicate.and_then(|p| ids.get(&p).copied());
            for facts in [&mut v.zero, &mut v.nonzero] {
                *facts = facts.iter().filter_map(|p| ids.get(p).copied()).collect();
                facts.sort_unstable();
                facts.dedup();
            }
            if v.predicate.is_none() {
                v.predicate_state = None;
            }
        }
        // A receiver that no value holds any more can't be asked about again.
        self.histories = std::mem::take(&mut self.histories)
            .into_iter()
            .filter_map(|((receiver, field), history)| {
                let receiver = if receiver == 0 {
                    0
                } else {
                    *ids.get(&receiver)?
                };
                Some(((receiver, field), history))
            })
            .collect();
    }
    fn join(&mut self, other: &Self) -> bool {
        assert_eq!(
            self.stack.len(),
            other.stack.len(),
            "verified stack heights agree"
        );
        let old = self.clone();
        let left: Vec<_> = self.locals.iter().chain(&self.stack).cloned().collect();
        let right: Vec<_> = other.locals.iter().chain(&other.stack).cloned().collect();
        let mut ids = BTreeMap::new();
        let predicates: Vec<_> = self
            .locals
            .iter()
            .chain(&self.stack)
            .zip(other.locals.iter().chain(&other.stack))
            .map(|(v, w)| v.predicate.zip(w.predicate))
            .collect();
        for (v, w) in self.values().zip(other.locals.iter().chain(&other.stack)) {
            let left_bad = v.state.bad();
            let right_bad = w.state.bad();
            v.join_history(w);
            v.library = (v.library || w.library)
                && (v.library || v.state == State::NonNull)
                && (w.library || w.state == State::NonNull);
            v.state = v.state.join(w.state);
            v.origin = if left_bad && !right_bad {
                v.origin
            } else if right_bad && !left_bad {
                w.origin
            } else {
                match (v.origin, w.origin) {
                    (Some(a), Some(b)) => Some(a.min(b)),
                    _ => None,
                }
            };
            if v.levels != w.levels {
                v.levels.clear();
            }
            let pair = (v.alias, w.alias);
            let next = ids.len() + 1;
            v.alias = if pair.0 == 0 || pair.1 == 0 {
                0
            } else {
                *ids.entry(pair).or_insert(next)
            };
            v.pattern_switch &= w.pattern_switch;
            v.boolean &= w.boolean;
            if v.parameter != w.parameter {
                v.parameter = None;
            }
            v.constant = if v.constant == w.constant {
                v.constant
            } else {
                None
            };
            // Boolean predicates are consumed directly by the following conditional branch.
            v.predicate_state = v
                .predicate_state
                .zip(w.predicate_state)
                .map(|(a, b)| a.join(b));
            v.predicate = None;
        }
        for pair in predicates
            .iter()
            .flatten()
            .filter(|(a, b)| *a != 0 && *b != 0)
        {
            let next = ids.len() + 1;
            ids.entry(*pair).or_insert(next);
        }
        for (v, p) in self.values().zip(predicates) {
            v.predicate = p.and_then(|pair| ids.get(&pair).copied());
        }
        // A history survives only where both paths have one for the same object.
        let mine = std::mem::take(&mut self.histories);
        let receivers = std::iter::once(((0, 0), 0)).chain(ids.iter().map(|(&p, &id)| (p, id)));
        for ((a, b), joined) in receivers {
            for (&(_, field), history) in mine.range((a, 0)..=(a, usize::MAX)) {
                if let Some(theirs) = other.histories.get(&(b, field)) {
                    self.histories
                        .insert((joined, field), history.join(*theirs));
                }
            }
        }
        // At most 32 reference implications per outcome and slot. A constant path
        // contributes the non-null identities on that path; other paths must already
        // carry the implication. Joins only intersect these finite sets.
        let nonnull = |values: &[Value]| {
            values
                .iter()
                .filter(|v| v.state == State::NonNull)
                .map(|v| v.alias)
                .collect::<BTreeSet<_>>()
        };
        let left_nonnull = nonnull(&left);
        let right_nonnull = nonnull(&right);
        let proves = |value: &Value, nonnull: &BTreeSet<usize>, alias, nonzero| {
            let truth = value.constant.or(match value.state {
                State::Null => Some(false),
                State::NonNull => Some(true),
                _ => None,
            });
            truth == Some(!nonzero)
                || (truth == Some(nonzero) && nonnull.contains(&alias))
                || (if nonzero { &value.nonzero } else { &value.zero }).contains(&alias)
        };
        for (index, v) in self.values().enumerate() {
            for nonzero in [false, true] {
                let facts = ids
                    .iter()
                    .filter_map(|(&(a, b), &joined)| {
                        (a != 0
                            && b != 0
                            && proves(&left[index], &left_nonnull, a, nonzero)
                            && proves(&right[index], &right_nonnull, b, nonzero))
                        .then_some(joined)
                    })
                    .take(32)
                    .collect();
                if nonzero {
                    v.nonzero = facts;
                } else {
                    v.zero = facts;
                }
            }
        }
        self.canonicalize();
        *self != old
    }
}
#[derive(Clone, Debug, PartialEq, Eq, PartialOrd, Ord)]
pub(crate) enum CaptureKey {
    Method(String, MethodName),
    Fields(String),
}
pub(crate) type CaptureFacts = BTreeMap<CaptureKey, Frame>;

/// Lambda captures flow through an acyclic method creation graph. Kahn's traversal
/// leaves cyclic bodies and bodies depending on them unspecified, in linear work.
pub(crate) fn blocked_captures(
    files: &BTreeMap<String, &ClassFile>,
) -> std::collections::BTreeSet<CaptureKey> {
    use std::collections::BTreeSet;
    let mut edges: BTreeMap<CaptureKey, BTreeSet<CaptureKey>> = BTreeMap::new();
    for (owner, cf) in files {
        for m in &cf.methods {
            let cp = &cf.constant_pool;
            let source = CaptureKey::Method(
                owner.clone(),
                MethodName {
                    name: cp
                        .try_get_utf8(m.name_index)
                        .expect("method name")
                        .to_rust_string(),
                    descriptor: cp
                        .try_get_utf8(m.descriptor_index)
                        .expect("descriptor")
                        .to_rust_string(),
                },
            );
            edges.entry(source.clone()).or_default();
            for a in &m.attributes {
                let Attribute::Code { code, .. } = a else {
                    continue;
                };
                for i in code {
                    let Instruction::Invokedynamic(index) = i else {
                        continue;
                    };
                    let Some(Constant::InvokeDynamic {
                        bootstrap_method_attr_index,
                        ..
                    }) = cp.get(*index)
                    else {
                        continue;
                    };
                    for a in &cf.attributes {
                        let Attribute::BootstrapMethods { methods, .. } = a else {
                            continue;
                        };
                        let Some(bootstrap) =
                            methods.get(usize::from(*bootstrap_method_attr_index))
                        else {
                            continue;
                        };
                        let Some(implementation) = bootstrap.arguments.get(1) else {
                            continue;
                        };
                        let Some(Constant::MethodHandle {
                            reference_index, ..
                        }) = cp.get(*implementation)
                        else {
                            continue;
                        };
                        let (c, n, d) = member(cp, *reference_index);
                        if c == *owner && n.starts_with("lambda$") {
                            edges
                                .entry(source.clone())
                                .or_default()
                                .insert(CaptureKey::Method(
                                    c,
                                    MethodName {
                                        name: n,
                                        descriptor: d,
                                    },
                                ));
                        }
                    }
                }
            }
        }
    }
    let targets: Vec<_> = edges.values().flatten().cloned().collect();
    for target in targets {
        edges.entry(target).or_default();
    }
    let mut degree: BTreeMap<_, usize> = edges.keys().map(|k| (k.clone(), 0)).collect();
    for target in edges.values().flatten() {
        *degree.get_mut(target).expect("graph node") += 1;
    }
    let mut queue: VecDeque<_> = degree
        .iter()
        .filter(|(_, n)| **n == 0)
        .map(|(k, _)| k.clone())
        .collect();
    while let Some(key) = queue.pop_front() {
        for target in &edges[&key] {
            let count = degree.get_mut(target).expect("graph target");
            *count -= 1;
            if *count == 0 {
                queue.push_back(target.clone());
            }
        }
        degree.remove(&key);
    }
    degree.into_keys().collect()
}

fn capture(found: &mut CaptureFacts, key: CaptureKey, mut frame: Frame) {
    // Another method's tests and assignments say nothing about its fields here.
    for v in frame.values() {
        v.proof = None;
        v.lapse = None;
    }
    frame.histories.clear();
    frame.canonicalize();
    if let Some(old) = found.get_mut(&key) {
        old.join(&frame);
    } else {
        found.insert(key, frame);
    }
}

// javac's captured locals have final synthetic val$ fields. A unique direct parameter
// store in their constructor identifies the capture without guessing a source declaration.
fn capture_fields(
    cf: &ClassFile<'_>,
    frame: &Frame,
    instruction: &Instruction,
    files: &BTreeMap<String, &ClassFile>,
    found: &mut CaptureFacts,
) {
    let Instruction::Invokespecial(index) = instruction else {
        return;
    };
    let (owner, name, desc) = member(&cf.constant_pool, *index);
    if name != "<init>" {
        return;
    }
    let Some(target) = files.get(&owner) else {
        return;
    };
    if !target
        .attributes
        .iter()
        .any(|a| matches!(a, Attribute::EnclosingMethod { .. }))
    {
        return;
    }
    let cp = &target.constant_pool;
    let Some(constructor) = target.methods.iter().find(|m| {
        cp.try_get_utf8(m.name_index)
            .expect("method name")
            .to_rust_string()
            == name
            && cp
                .try_get_utf8(m.descriptor_index)
                .expect("method descriptor")
                .to_rust_string()
                == desc
    }) else {
        return;
    };
    let Some(code) = constructor.attributes.iter().find_map(|a| {
        if let Attribute::Code { code, .. } = a {
            Some(code)
        } else {
            None
        }
    }) else {
        return;
    };
    let sig = parse_method_descriptor(&desc).expect("constructor descriptor");
    let base = frame.stack.len() - sig.params.iter().map(width).sum::<usize>();
    let mut values = Vec::new();
    for field in &target.fields {
        let n = cp
            .try_get_utf8(field.name_index)
            .expect("field name")
            .to_rust_string();
        let d = cp
            .try_get_utf8(field.descriptor_index)
            .expect("field descriptor")
            .to_rust_string();
        if !field.access_flags.contains(
            ristretto_classfile::FieldAccessFlags::SYNTHETIC
                | ristretto_classfile::FieldAccessFlags::FINAL,
        ) || !n.starts_with("val$")
        {
            continue;
        }
        let mut value = Value::unknown();
        let stores: Vec<_> = code
            .iter()
            .enumerate()
            .filter_map(|(pc, i)| {
                if let Instruction::Putfield(index) = i
                    && member(cp, *index) == (owner.clone(), n.clone(), d.clone())
                {
                    Some(pc)
                } else {
                    None
                }
            })
            .collect();
        if let [pc] = stores.as_slice() {
            let ty = crate::descriptor::parse_field_descriptor(&d).expect("field descriptor");
            let load = pc.checked_sub(1).and_then(|p| code.get(p));
            let slot = match (&ty, load) {
                (JvmType::Reference(_), Some(Instruction::Aload(n)))
                | (JvmType::Boolean, Some(Instruction::Iload(n))) => Some(usize::from(*n)),
                (JvmType::Reference(_), Some(Instruction::Aload_w(n)))
                | (JvmType::Boolean, Some(Instruction::Iload_w(n))) => Some(usize::from(*n)),
                (JvmType::Reference(_), Some(Instruction::Aload_1))
                | (JvmType::Boolean, Some(Instruction::Iload_1)) => Some(1),
                (JvmType::Reference(_), Some(Instruction::Aload_2))
                | (JvmType::Boolean, Some(Instruction::Iload_2)) => Some(2),
                (JvmType::Reference(_), Some(Instruction::Aload_3))
                | (JvmType::Boolean, Some(Instruction::Iload_3)) => Some(3),
                _ => None,
            };
            let offsets = CodeOffsets::new(code);
            let no_entry = code.iter().enumerate().all(|(from, i)| {
                i.branch_offsets().all(|delta| {
                    offsets
                        .branch_target(from, delta)
                        .is_ok_and(|target| target < pc.saturating_sub(2) || target > *pc)
                })
            });
            let no_handler_entry = constructor.attributes.iter().all(|a| {
                let Attribute::Code {
                    exception_table, ..
                } = a
                else {
                    return true;
                };
                exception_table.iter().all(|h| {
                    offsets
                        .index_at(i64::from(h.handler_pc))
                        .is_ok_and(|target| target < pc.saturating_sub(2) || target > *pc)
                })
            });
            let receiver = pc
                .checked_sub(2)
                .and_then(|p| code.get(p))
                .is_some_and(|i| matches!(i, Instruction::Aload_0 | Instruction::Aload(0)));
            let straight = receiver
                && no_entry
                && no_handler_entry
                && code[..*pc].iter().all(|i| {
                    i.branch_offsets().next().is_none()
                        && !matches!(i.code(), 54..=78 | 132 | 169 | 172..=177 | 191 | 196)
                });
            let mut at = 1;
            for param in &sig.params {
                let same_kind = matches!(
                    (&ty, param),
                    (JvmType::Reference(_), JvmType::Reference(_))
                        | (JvmType::Boolean, JvmType::Boolean)
                );
                if straight && Some(at) == slot && same_kind {
                    value = frame.stack[base + at - 1].clone();
                    value.narrow_to(&ty);
                    // Code that runs before the store sees the field's default.
                    let early = code[..*pc]
                        .iter()
                        .any(|i| matches!(i.code(), 178..=179 | 182..=187));
                    if early {
                        value = Value::unknown();
                        if matches!(ty, JvmType::Reference(_)) {
                            value.state = State::Maybe;
                        }
                    }
                }
                at += width(param);
            }
        }
        value.origin = None;
        values.push(value);
    }
    capture(
        found,
        CaptureKey::Fields(owner),
        Frame {
            locals: values,
            stack: vec![],
            histories: Histories::new(),
        },
    );
}

/// `class` and its superclasses are initialized, or being initialized, when its methods run
/// (JLS 12.4.2). A superclass may still be in the hands of another thread: its initializer
/// made an instance of `class` and gave it away. Then a use waits, while that initializer
/// goes on. An initializer that calls nothing and uses no other class can't have done that.
/// Interfaces aren't initialized with their implementations (JLS 12.4.1).
pub(crate) fn initialized_classes(
    class: &str,
    metadata: &ProgramMetadata,
    files: &BTreeMap<String, &ClassFile>,
) -> BTreeSet<String> {
    let quiet = |name: &str| {
        let Some(cf) = files.get(name) else {
            return crate::is_library_class(name);
        };
        cf.methods
            .iter()
            .filter(|m| {
                cf.constant_pool
                    .try_get_utf8(m.name_index)
                    .expect("method name")
                    .to_rust_string()
                    == "<clinit>"
            })
            .flat_map(|m| &m.attributes)
            .all(|a| {
                let Attribute::Code { code, .. } = a else {
                    return true;
                };
                code.iter().all(|i| match i {
                    Instruction::Getstatic(n) | Instruction::Putstatic(n) => {
                        member(&cf.constant_pool, *n).0 == name
                    }
                    _ => !matches!(i.code(), 182..=187),
                })
            })
    };
    let superclass = |name: &str| metadata.get(name).and_then(|c| c.super_name.clone());
    std::iter::once(class.to_owned())
        .chain(
            std::iter::successors(superclass(class), |name| superclass(name)).filter(|n| quiet(n)),
        )
        .collect()
}

/// Shared for all methods and capture passes of one analysis. Cache failures too,
/// so a large receiver hierarchy is walked at most once per method reference.
#[derive(Default)]
pub(crate) struct Accessors {
    plain: FxHashMap<FieldKey, FieldKey>,
    dispatch: FxHashMap<FieldKey, Option<BTreeSet<FieldKey>>>,
}

/// The accessors of the program's classes, by class, name and descriptor, found in one pass.
/// A record's accessor is one.
pub(crate) fn accessors(
    metadata: &ProgramMetadata,
    files: &BTreeMap<String, &ClassFile>,
) -> Accessors {
    let mut found = Accessors::default();
    for (owner, cf) in files {
        let cp = &cf.constant_pool;
        let text = |index| {
            cp.try_get_utf8(index)
                .expect("a method's name and descriptor are text")
                .to_rust_string()
        };
        for method in &cf.methods {
            if method.access_flags.intersects(
                MethodAccessFlags::STATIC
                    | MethodAccessFlags::SYNCHRONIZED
                    | MethodAccessFlags::NATIVE
                    | MethodAccessFlags::ABSTRACT,
            ) {
                continue;
            }
            let Some(code) = method.attributes.iter().find_map(|a| match a {
                Attribute::Code { code, .. } => Some(code),
                _ => None,
            }) else {
                continue;
            };
            let [
                Instruction::Aload_0 | Instruction::Aload(0),
                Instruction::Getfield(index),
                Instruction::Areturn | Instruction::Ireturn,
            ] = code.as_slice()
            else {
                continue;
            };
            let desc = text(method.descriptor_index);
            if !desc.starts_with("()") {
                continue;
            }
            let (c, n, d) = member(cp, *index);
            let Some(field) = metadata.resolve_field(&c, &n, &d) else {
                continue;
            };
            if !field.field.is_volatile {
                found.plain.insert(
                    (owner.clone(), text(method.name_index), desc),
                    (field.declarer.name.clone(), n, d),
                );
            }
        }
    }
    found
}

/// The stores of `class` whose value is a new object or a constant, whatever else the method
/// does, by the method's symbol and the bytecode offset. Nothing may jump to the store, or
/// another value could be on the stack there. A constructor's call leaves the new object there
/// where the method copies each one it makes, and where it isn't the call of `this` or `super`.
/// Bytecode that drops the copy before the call isn't recognized, and no compiler writes it.
pub(crate) fn plain_stores(class: &str, cf: &ClassFile<'_>) -> Vec<(String, u32)> {
    let cp = &cf.constant_pool;
    let text = |index| {
        cp.try_get_utf8(index)
            .expect("a method's name and descriptor are text")
            .to_rust_string()
    };
    let superclass = match cf.super_class {
        0 => String::new(),
        index => cp
            .try_get_class(index)
            .expect("a superclass is a class constant")
            .to_rust_string(),
    };
    let mut found = Vec::new();
    for method in &cf.methods {
        let Some((code, handlers)) = method.attributes.iter().find_map(|a| match a {
            Attribute::Code {
                code,
                exception_table,
                ..
            } => Some((code, exception_table)),
            _ => None,
        }) else {
            continue;
        };
        let offsets = CodeOffsets::new(code);
        let copies = code.iter().enumerate().all(|(pc, instruction)| {
            !matches!(instruction, Instruction::New(_))
                || matches!(
                    code.get(pc + 1),
                    Some(Instruction::Dup | Instruction::Dup_x1)
                )
        });
        let constructor = text(method.name_index) == "<init>";
        let makes = |index| {
            let (owner, name, _) = member(cp, index);
            name == "<init>" && !(constructor && (owner == class || owner == superclass))
        };
        let mut entered = vec![false; code.len()];
        for (pc, instruction) in code.iter().enumerate() {
            for displacement in instruction.branch_offsets() {
                entered[offsets
                    .branch_target(pc, displacement)
                    .expect("verified branch target")] = true;
            }
        }
        for handler in handlers {
            entered[offsets
                .index_at(i64::from(handler.handler_pc))
                .expect("handler target")] = true;
        }
        for (pc, pair) in code.windows(2).enumerate() {
            if !matches!(
                pair[1],
                Instruction::Putfield(_) | Instruction::Putstatic(_)
            ) || entered[pc + 1]
            {
                continue;
            }
            let made = match &pair[0] {
                Instruction::Invokespecial(index) => copies && makes(*index),
                Instruction::Newarray(_)
                | Instruction::Anewarray(_)
                | Instruction::Multianewarray(..) => true,
                Instruction::Ldc(index) => matches!(
                    cp.get(u16::from(*index)),
                    Some(Constant::String(_) | Constant::Class(_))
                ),
                Instruction::Ldc_w(index) => matches!(
                    cp.get(*index),
                    Some(Constant::String(_) | Constant::Class(_))
                ),
                _ => false,
            };
            if made {
                let symbol = crate::mangle_method_symbol(
                    class,
                    &text(method.name_index),
                    &text(method.descriptor_index),
                );
                found.push((symbol, offsets.byte_offset(pc + 1)));
            }
        }
    }
    found
}

/// Every store to a field in `class`, by the method's symbol and the bytecode offset, with the
/// field it names by the class that declares it.
pub(crate) fn stores(
    metadata: &ProgramMetadata,
    class: &str,
    cf: &ClassFile<'_>,
) -> Vec<(String, u32, FieldKey)> {
    let cp = &cf.constant_pool;
    let text = |index| {
        cp.try_get_utf8(index)
            .expect("a method's name and descriptor are text")
            .to_rust_string()
    };
    let mut found = Vec::new();
    for method in &cf.methods {
        let Some(code) = method.attributes.iter().find_map(|a| match a {
            Attribute::Code { code, .. } => Some(code),
            _ => None,
        }) else {
            continue;
        };
        let offsets = CodeOffsets::new(code);
        for (pc, instruction) in code.iter().enumerate() {
            let (Instruction::Putfield(index) | Instruction::Putstatic(index)) = instruction else {
                continue;
            };
            let (owner, name, descriptor) = member(cp, *index);
            let owner =
                declaring_owner(metadata, &owner, &name, &descriptor, true).unwrap_or(owner);
            let symbol = crate::mangle_method_symbol(
                class,
                &text(method.name_index),
                &text(method.descriptor_index),
            );
            found.push((symbol, offsets.byte_offset(pc), (owner, name, descriptor)));
        }
    }
    found
}

/// Whether checking `method` can say anything of what another method captures: it makes a lambda,
/// or an instance of a local or anonymous class. These are what [`check`] takes captures from.
pub(crate) fn can_capture(
    cf: &ClassFile<'_>,
    method: &Method,
    files: &BTreeMap<String, &ClassFile>,
) -> bool {
    let local = |owner: &str| {
        files.get(owner).is_some_and(|target| {
            target
                .attributes
                .iter()
                .any(|a| matches!(a, Attribute::EnclosingMethod { .. }))
        })
    };
    code_of(method).any(|instruction| match instruction {
        Instruction::Invokedynamic(_) => true,
        Instruction::Invokespecial(index) => {
            let (owner, name, _) = member(&cf.constant_pool, *index);
            name == "<init>" && local(&owner)
        }
        _ => false,
    })
}

/// Whether `method` stores a reference to a field.
pub(crate) fn stores_a_reference(cf: &ClassFile<'_>, method: &Method) -> bool {
    code_of(method).any(|instruction| match instruction {
        Instruction::Putfield(index) | Instruction::Putstatic(index) => {
            member(&cf.constant_pool, *index).2.starts_with(['L', '['])
        }
        _ => false,
    })
}

fn code_of(method: &Method) -> impl Iterator<Item = &Instruction> {
    method
        .attributes
        .iter()
        .filter_map(|a| match a {
            Attribute::Code { code, .. } => Some(code),
            _ => None,
        })
        .flatten()
}

/// A call reads the field itself if every implementation reads that field. Otherwise
/// cache by the method reference (a method descriptor cannot be a field descriptor),
/// and expire the result on a write to any field that an implementation reads.
fn accessed_field(
    metadata: &ProgramMetadata,
    accessors: &mut Accessors,
    writes: &CallWrites,
    alternatives: &mut BTreeMap<FieldKey, BTreeSet<FieldKey>>,
    key: FieldKey,
    special: bool,
) -> Option<FieldKey> {
    let (class, name, desc) = &key;
    if !desc.starts_with("()") {
        return None;
    }
    let field = |owner: &str| {
        accessors
            .plain
            .get(&(owner.to_owned(), name.clone(), desc.clone()))
            .cloned()
    };
    // A super call selects a single method even when a virtual call would not.
    if special {
        return field(
            &metadata
                .special_call_target(class, name, desc)?
                .declarer
                .name,
        );
    }
    let fields = accessors
        .dispatch
        .entry(key.clone())
        .or_insert_with(|| {
            let resolved = metadata.resolve_method(class, name, desc)?;
            let owner = &resolved.declarer.name;
            if resolved.method.is_final
                || !resolved.method.is_virtual()
                || metadata.get(class)?.is_final
            {
                return Some(BTreeSet::from([field(owner)?]));
            }
            // Bound the work at each subsequent call or store. Beyond this many
            // distinct fields the result is fresh, like any other method's.
            const MAX_FIELDS: usize = 16;
            let mut fields = BTreeSet::new();
            for receiver in metadata.concrete_subtypes(class) {
                if writes
                    .instantiated
                    .as_ref()
                    .is_some_and(|set| !set.contains(&receiver.name))
                {
                    continue;
                }
                let target = metadata.select_override(&receiver.name, owner, name, desc)?;
                fields.insert(field(&target.declarer.name)?);
                if fields.len() > MAX_FIELDS {
                    return None;
                }
            }
            Some(fields)
        })
        .as_ref()?;
    if fields.len() <= 1 {
        return fields.first().cloned();
    }
    alternatives
        .entry(key.clone())
        .or_insert_with(|| fields.clone());
    Some(key)
}

fn state(d: Option<&Declared>) -> State {
    match d.map(Declared::nullness) {
        Some(Nullness::NonNull) => State::NonNull,
        Some(Nullness::Nullable) => State::Maybe,
        _ => State::Unknown,
    }
}
pub(crate) fn member(cp: &ConstantPool<'_>, index: u16) -> (String, String, String) {
    let (class, nat) = match cp.get(index).expect("member constant exists") {
        Constant::MethodRef {
            class_index,
            name_and_type_index,
        }
        | Constant::InterfaceMethodRef {
            class_index,
            name_and_type_index,
        }
        | Constant::FieldRef {
            class_index,
            name_and_type_index,
        } => (*class_index, *name_and_type_index),
        _ => panic!("member reference constant"),
    };
    let (n, d) = cp
        .try_get_name_and_type(nat)
        .expect("member has a name and descriptor");
    (
        cp.try_get_class(class)
            .expect("member has an owner")
            .to_rust_string(),
        cp.try_get_utf8(*n).expect("member name").to_rust_string(),
        cp.try_get_utf8(*d)
            .expect("member descriptor")
            .to_rust_string(),
    )
}

/// Nullable JDK results. The documentation quotations are verbatim from nullable-docs.md.
fn library_result(
    metadata: &ProgramMetadata,
    class: &str,
    name: &str,
    desc: &str,
) -> Option<&'static str> {
    let entries = [
        (
            "java/net/URI",
            "getPath",
            "()Ljava/lang/String;",
            "The decoded path component of this URI, or null if the path is undefined",
        ),
        (
            "java/util/Map",
            "get",
            "(Ljava/lang/Object;)Ljava/lang/Object;",
            "Returns the value to which the specified key is mapped, or null if this map contains no mapping for the key.",
        ),
        (
            "java/util/Queue",
            "poll",
            "()Ljava/lang/Object;",
            "Retrieves and removes the head of this queue, or returns null if this queue is empty.",
        ),
        (
            "java/util/Queue",
            "peek",
            "()Ljava/lang/Object;",
            "Retrieves, but does not remove, the head of this queue, or returns null if this queue is empty.",
        ),
        (
            "java/util/Deque",
            "pollFirst",
            "()Ljava/lang/Object;",
            "Retrieves and removes the first element of this deque, or returns null if this deque is empty.",
        ),
        (
            "java/util/Deque",
            "pollLast",
            "()Ljava/lang/Object;",
            "Retrieves and removes the last element of this deque, or returns null if this deque is empty.",
        ),
        (
            "java/util/Deque",
            "peekFirst",
            "()Ljava/lang/Object;",
            "Retrieves, but does not remove, the first element of this deque, or returns null if this deque is empty.",
        ),
        (
            "java/util/Deque",
            "peekLast",
            "()Ljava/lang/Object;",
            "Retrieves, but does not remove, the last element of this deque, or returns null if this deque is empty.",
        ),
        (
            "java/lang/System",
            "getProperty",
            "(Ljava/lang/String;)Ljava/lang/String;",
            "the string value of the system property, or null if there is no property with that key.",
        ),
        (
            "java/lang/System",
            "getenv",
            "(Ljava/lang/String;)Ljava/lang/String;",
            "the string value of the variable, or null if the variable is not defined in the system environment",
        ),
        (
            "java/io/BufferedReader",
            "readLine",
            "()Ljava/lang/String;",
            "A String containing the contents of the line, not including any line-termination characters, or null if the end of the stream has been reached without reading any characters",
        ),
        (
            "java/lang/Class",
            "getResourceAsStream",
            "(Ljava/lang/String;)Ljava/io/InputStream;",
            "A InputStream object; null if no resource with this name is found, or the resource is in a package that is not open to at least the caller module.",
        ),
        (
            "java/lang/Throwable",
            "getMessage",
            "()Ljava/lang/String;",
            "the detail message string of this Throwable instance (which may be null).",
        ),
        (
            "java/lang/Throwable",
            "getCause",
            "()Ljava/lang/Throwable;",
            "the cause of this throwable or null if the cause is nonexistent or unknown.",
        ),
    ];
    let resolved;
    let class = if crate::is_library_class(class) {
        class
    } else {
        resolved = declaring_owner(metadata, class, name, desc, false);
        let inherited = resolved.as_deref()?;
        if !crate::is_library_class(inherited) {
            return None;
        }
        inherited
    };
    entries.into_iter().find_map(|(owner, n, d, quote)| {
        if n != name || !metadata.is_subtype(class, owner) {
            return None;
        }
        let signature_matches = d == desc
            || (d.split_once(')').map(|p| p.0) == desc.split_once(')').map(|p| p.0)
                && match (
                    parse_method_descriptor(desc)
                        .expect("call descriptor")
                        .return_type,
                    parse_method_descriptor(d)
                        .expect("seed descriptor")
                        .return_type,
                ) {
                    (Some(JvmType::Reference(actual)), Some(JvmType::Reference(expected))) => {
                        metadata.is_subtype(&actual, &expected)
                    }
                    _ => false,
                });
        signature_matches.then_some(quote)
    })
}
fn declaring_owner(
    metadata: &ProgramMetadata,
    class: &str,
    name: &str,
    desc: &str,
    field: bool,
) -> Option<String> {
    if field {
        metadata
            .resolve_field(class, name, desc)
            .map(|resolved| resolved.declarer.name.clone())
    } else {
        metadata
            .resolve_method(class, name, desc)
            .map(|resolved| resolved.declarer.name.clone())
    }
}

fn local_arrays(frame: &mut Frame, pc: u32, declarations: &[crate::null_marks::LocalArray]) {
    for d in declarations {
        if pc < d.start || pc >= d.end {
            continue;
        }
        let Some(value) = frame.locals.get_mut(d.slot) else {
            continue;
        };
        let Some(levels) = &d.levels else {
            value.levels.clear();
            continue;
        };
        for (depth, level) in levels.iter().enumerate().skip(1) {
            if let Some(level) = level {
                if value.levels.len() <= depth {
                    value.levels.resize(depth + 1, Nullness::Unspecified);
                }
                value.levels[depth] = *level;
            }
        }
    }
}

#[allow(
    clippy::too_many_arguments,
    reason = "method checking shares immutable program facts and a capture output"
)]
pub(crate) fn check(
    cf: &ClassFile<'_>,
    method: &Method,
    tables: &NullTables,
    metadata: &ProgramMetadata,
    files: &BTreeMap<String, &ClassFile>,
    captures: &CaptureFacts,
    found: &mut CaptureFacts,
    helpers: &Helpers,
    writes: &CallWrites,
    collections: &crate::collection_facts::Collections,
    accessors: &mut Accessors,
    missing: Option<&FxHashSet<u32>>,
    mut nonnull_stores: Option<&mut FxHashSet<u32>>,
) -> Vec<Finding> {
    let cp = &cf.constant_pool;
    let class = cf.class_name().expect("class name").to_rust_string();
    let name = cp
        .try_get_utf8(method.name_index)
        .expect("method name")
        .to_rust_string();
    let desc = cp
        .try_get_utf8(method.descriptor_index)
        .expect("method descriptor")
        .to_rust_string();
    let Some(decl) = tables.classes.get(&class).and_then(|c| {
        c.methods.get(&MethodName {
            name: name.clone(),
            descriptor: desc.clone(),
        })
    }) else {
        return vec![];
    };
    if !decl.counted || decl.code != CodeStatus::Checked {
        return vec![];
    }
    let Some((code, handlers, attrs, max_locals)) = method.attributes.iter().find_map(|a| {
        if let Attribute::Code {
            code,
            exception_table,
            attributes,
            max_locals,
            ..
        } = a
        {
            Some((code, exception_table, attributes, *max_locals))
        } else {
            None
        }
    }) else {
        return vec![];
    };
    // Bound retained block frames and the quadratic relational join in each frame.
    // Oversized methods supply neither findings nor capture facts.
    if code.is_empty() || code.len() > 4096 || max_locals > 128 {
        return vec![];
    }
    let locals = crate::null_marks::local_arrays(cf, attrs, files);
    let offsets = CodeOffsets::new(code);
    // A failed resolution still reaches handlers. A null cast or type test can continue.
    let stops = |pc: usize| {
        missing.is_some_and(|sites| sites.contains(&offsets.byte_offset(pc)))
            && !matches!(
                code[pc],
                Instruction::Checkcast(_) | Instruction::Instanceof(_)
            )
    };
    let lines =
        extract_line_table(attrs, &method.attributes, &offsets).expect("verified line table");
    let line = |pc| lookup_source_line(&lines, pc);
    let mut frame = Frame {
        locals: vec![Value::unknown(); usize::from(max_locals)],
        stack: vec![],
        histories: Histories::new(),
    };
    let signature = parse_method_descriptor(&desc).expect("method descriptor parses");
    let mut slot = 0;
    if !method.access_flags.contains(MethodAccessFlags::STATIC) {
        frame.locals[0] = frame.fresh(State::NonNull, None);
        slot = 1;
    }
    let captured = captures.get(&CaptureKey::Method(
        class.clone(),
        MethodName {
            name: name.clone(),
            descriptor: desc.clone(),
        },
    ));
    for (index, (ty, d)) in signature.params.iter().zip(&decl.parameters).enumerate() {
        let mut v = frame.fresh(state(d.as_ref()), None);
        if let Some(d) = d {
            v.levels = d.levels.clone();
        }
        if let Some(c) = captured.and_then(|f| f.locals.get(index)) {
            v = c.clone();
            v.origin = None;
            v.rebase(usize::from(max_locals) + 1);
        }
        v.parameter = Some(index);
        frame.locals[slot] = v;
        slot += width(ty);
    }
    let mut alternatives = BTreeMap::new();
    let mut field_slots = Fields {
        writes: Some(writes),
        method: crate::mangle_method_symbol(&class, &name, &desc),
        accessors: code
            .iter()
            .enumerate()
            .filter_map(|(pc, i)| {
                let index = match i {
                    Instruction::Invokevirtual(index)
                    | Instruction::Invokeinterface(index, _)
                    | Instruction::Invokespecial(index) => *index,
                    _ => return None,
                };
                Some((
                    pc,
                    accessed_field(
                        metadata,
                        accessors,
                        writes,
                        &mut alternatives,
                        member(cp, index),
                        matches!(i, Instruction::Invokespecial(_)),
                    )?,
                ))
            })
            .collect(),
        alternatives,
        known: initialized_classes(&class, metadata, files),
        asserts: asserts(cf, code, &offsets, files, slot),
        ..Fields::default()
    };
    // The reads of a collection that give a value, because the method asked first.
    field_slots.proven = crate::collection_facts::proven(
        &crate::collection_facts::Method {
            cf,
            symbol: &crate::mangle_method_symbol(&class, &name, &desc),
            is_static: method.access_flags.contains(MethodAccessFlags::STATIC),
            code,
            handlers,
            known: &initialized_classes(&class, metadata, files),
            asserts: &field_slots.asserts,
        },
        metadata,
        tables,
        writes,
        collections,
    );
    if !method.access_flags.contains(MethodAccessFlags::STATIC)
        && let Some(fields) = captures.get(&CaptureKey::Fields(class.clone()))
    {
        let capture_offset = frame.fresh(State::Unknown, None).alias;
        let mut values = fields.locals.iter();
        for field in &cf.fields {
            let n = cp
                .try_get_utf8(field.name_index)
                .expect("field name")
                .to_rust_string();
            let d = cp
                .try_get_utf8(field.descriptor_index)
                .expect("field descriptor")
                .to_rust_string();
            if !field.access_flags.contains(
                ristretto_classfile::FieldAccessFlags::SYNTHETIC
                    | ristretto_classfile::FieldAccessFlags::FINAL,
            ) || !n.starts_with("val$")
            {
                continue;
            }
            let mut v = values.next().expect("capture fields agree").clone();
            v.rebase(capture_offset);
            // A test of the captured variable needs an identity to narrow.
            if v.alias == 0 && v.state == State::Maybe {
                v.alias = frame.fresh(State::Unknown, None).alias;
            }
            field_slots
                .captures
                .insert((class.clone(), n, d), frame.locals.len());
            frame.locals.push(v);
        }
    }
    if !method.access_flags.contains(MethodAccessFlags::STATIC) {
        field_slots.receiver = Some(frame.locals.len());
        frame.locals.push(frame.locals[0].clone());
    }
    // A bounded cache per field and entry/local receiver slot. Values and receiver
    // identities participate in joins exactly like other hidden locals.
    let receiver_slots = usize::from(max_locals);
    let mut mutable = Vec::new();
    // The fields the method reads itself first, and then what its accessors read, which have
    // their own room for 64 pairs of slots, so that they take none from the fields. An
    // accessor that is called in one place alone has nothing to be remembered for.
    let fields = code.iter().filter_map(|i| match i {
        Instruction::Getfield(index) => Some((member(cp, *index), receiver_slots.min(4), false)),
        Instruction::Getstatic(index) => Some((member(cp, *index), 1, false)),
        _ => None,
    });
    let mut calls: BTreeMap<&FieldKey, usize> = BTreeMap::new();
    for key in field_slots.accessors.values() {
        *calls.entry(key).or_default() += 1;
    }
    let accessed = field_slots
        .accessors
        .values()
        .filter(|key| calls[key] > 1)
        .map(|key| (key.clone(), receiver_slots.min(4), true))
        .collect::<Vec<_>>();
    let mut limit = usize::from(max_locals) + 66;
    let mut own = true;
    for ((c, n, d), count, accessor) in fields.chain(accessed) {
        if accessor && own {
            own = false;
            limit = frame.locals.len() + 128;
        }
        let (is_final, is_volatile) = metadata
            .resolve_field(&c, &n, &d)
            .map_or((false, false), |r| (r.field.is_final, r.field.is_volatile));
        let c = declaring_owner(metadata, &c, &n, &d, true).unwrap_or(c);
        let key = (c, n, d);
        if is_volatile {
            field_slots.volatile.insert(key.clone());
        }
        let numbers = match field_slots.alternatives.get(&key) {
            // A constructor's direct store can change a final field, but a
            // later call cannot. Only ordinary fields need write numbers.
            Some(fields) => fields
                .iter()
                .filter(|(c, n, d)| {
                    !metadata
                        .resolve_field(c, n, d)
                        .expect("resolved accessor field")
                        .field
                        .is_final
                })
                .map(|k| writes.fields.get(k).copied())
                .collect::<Vec<_>>(),
            None if is_final => Vec::new(),
            None => vec![writes.fields.get(&key).copied()],
        };
        let levels = tables
            .classes
            .get(&key.0)
            .and_then(|class| class.fields.get(&(key.1.clone(), key.2.clone())))
            .and_then(Option::as_ref)
            .map_or_else(Vec::new, |declared| declared.levels.clone());
        let slots = field_slots.cache.entry(key).or_default();
        while slots.len() < count && frame.locals.len() < limit {
            let slot = frame.locals.len();
            frame.locals.extend([Value::unknown(), Value::unknown()]);
            slots.push(slot);
            if !numbers.is_empty() {
                mutable.push(Mutable {
                    slot,
                    numbers: numbers.clone(),
                    place: 0,
                    levels: levels.clone(),
                });
            }
        }
    }
    field_slots.ordinary = field_slots
        .cache
        .values()
        .filter(|slots| {
            slots
                .first()
                .is_some_and(|s| mutable.iter().any(|m| m.slot == *s))
        })
        .cloned()
        .collect();
    for field in &mut mutable {
        field.place = field_slots
            .ordinary
            .iter()
            .position(|slots| slots.contains(&field.slot))
            .expect("a mutable slot belongs to an ordinary field");
    }
    field_slots.mutable = mutable;
    field_slots.asserted_stores = field_slots
        .asserts
        .iter()
        .map(|(&start, &end)| {
            let stored: Vec<&Writes> = (start + 2..end)
                .flat_map(|pc| {
                    let call = matches!(code[pc].code(), 182..=186)
                        .then(|| field_slots.call_writes(offsets.byte_offset(pc)));
                    let first_use = initialized_owner(&code[pc], cp, metadata)
                        .filter(|owner| !field_slots.known.contains(owner))
                        .map(|owner| writes.initialization(&field_slots.method, &owner));
                    call.into_iter().chain(first_use)
                })
                .map(|change| &change.stored)
                .collect();
            let places = (0..field_slots.mutable.len())
                .filter(|&place| {
                    field_slots.mutable[place]
                        .numbers
                        .iter()
                        .any(|&number| stored.iter().any(|writes| writes.may_write(number)))
                })
                .collect();
            (start, places)
        })
        .collect();

    for instruction in code {
        if let Some(owner) = initialized_owner(instruction, cp, metadata)
            && !field_slots.known.contains(&owner)
            && field_slots.initialized.len() < 32
            && !field_slots.initialized.contains_key(&owner)
        {
            field_slots
                .initialized
                .insert(owner.clone(), frame.locals.len());
            frame.locals.push(Value::unknown());
        }
    }
    let mut starts = vec![false; code.len()];
    starts[0] = true;
    for (pc, instruction) in code.iter().enumerate() {
        let branches: Vec<_> = instruction.branch_offsets().collect();
        for displacement in &branches {
            starts[offsets
                .branch_target(pc, *displacement)
                .expect("verified target")] = true;
        }
        if !branches.is_empty() && pc + 1 < code.len() {
            starts[pc + 1] = true;
        }
    }
    for h in handlers {
        starts[offsets
            .index_at(i64::from(h.handler_pc))
            .expect("handler target")] = true;
    }
    let mut before = vec![None; code.len()];
    before[0] = Some(frame);
    // The earliest block goes first, so that in code without loops every path into a block
    // is known before the block is passed on: what a branch proves isn't monotonic.
    let mut queue = BTreeSet::from([0]);
    // Each entry has finitely many slots. States ascend at most twice; alias equivalences and
    // array declarations can only be lost. Constants lose their value once; each outcome
    // keeps at most 32 implications, intersected at joins (constant paths contribute
    // implicit implications). Field cache slots use the same lattice as locals.
    // An origin can rise once when a good state meets
    // a bad one; before and after that it decreases to the least instruction or None.
    // A value's proof or lapse only widens, names an earlier cause, or is dropped.
    // Histories, at most one for each cached field and held receiver, do the same.
    // Thus at most O(slots² + slots * instructions) strict changes per entry reach a fixed point.
    while let Some(mut pc) = queue.pop_first() {
        let mut input = before[pc].as_ref().expect("queued entry exists").clone();
        loop {
            local_arrays(&mut input, offsets.byte_offset(pc), &locals);
            for h in handlers {
                let off = offsets.byte_offset(pc);
                if can_throw(&code[pc])
                    && off >= u32::from(h.range_pc.start)
                    && off < u32::from(h.range_pc.end)
                {
                    let mut caught = input.clone();
                    field_slots.invalidate(&mut caught, Cause::Handler, &ANYTHING);
                    caught.stack.clear();
                    let v = caught.fresh(State::NonNull, None);
                    caught.stack.push(v);
                    propagate(
                        offsets
                            .index_at(i64::from(h.handler_pc))
                            .expect("handler offset"),
                        caught,
                        &mut before,
                        &mut queue,
                    );
                }
            }
            if stops(pc) {
                break;
            }
            let mut edges = step(
                pc,
                input,
                code,
                cp,
                &offsets,
                tables,
                metadata,
                decl.returns.as_ref(),
                &field_slots,
                helpers,
                &mut |_, _, _| {},
            );
            if edges.len() == 1 && edges[0].0 == pc + 1 && !starts[pc + 1] {
                (pc, input) = edges.pop().expect("single successor");
                continue;
            }
            for (target, mut frame) in edges {
                field_slots.record(&mut frame);
                propagate(target, frame, &mut before, &mut queue);
            }
            break;
        }
    }
    // Replay one block at a time; no instruction inside a block retains a frame.
    let offsets_ref = &offsets;
    let locals_ref = &locals;
    let starts_ref = &starts;
    let field_slots_ref = &field_slots;
    let replay = || {
        before.iter().enumerate().flat_map(|(start, entry)| {
            let mut current = entry.clone().map(|frame| (start, frame));
            std::iter::from_fn(move || {
                let (pc, mut input) = current.take()?;
                if stops(pc) {
                    return None;
                }
                local_arrays(&mut input, offsets_ref.byte_offset(pc), locals_ref);
                let mut edges = step(
                    pc,
                    input.clone(),
                    code,
                    cp,
                    offsets_ref,
                    tables,
                    metadata,
                    decl.returns.as_ref(),
                    field_slots_ref,
                    helpers,
                    &mut |_, _, _| {},
                );
                if edges.len() == 1 && edges[0].0 == pc + 1 && !starts_ref[pc + 1] {
                    current = edges.pop();
                }
                Some((pc, input))
            })
        })
    };
    for (pc, frame) in replay() {
        capture_fields(cf, &frame, &code[pc], files, found);
        let input = Some(&frame);
        let (Some(frame), Instruction::Invokedynamic(index)) = (input, &code[pc]) else {
            continue;
        };
        let Some(Constant::InvokeDynamic {
            bootstrap_method_attr_index,
            name_and_type_index,
        }) = cp.get(*index)
        else {
            continue;
        };
        let Some(bootstrap) = cf.attributes.iter().find_map(|a| {
            if let Attribute::BootstrapMethods { methods, .. } = a {
                methods.get(usize::from(*bootstrap_method_attr_index))
            } else {
                None
            }
        }) else {
            continue;
        };
        let Some(&implementation) = bootstrap.arguments.get(1) else {
            continue;
        };
        let Some(Constant::MethodHandle {
            reference_index, ..
        }) = cp.get(implementation)
        else {
            continue;
        };
        let (owner, n, d) = member(cp, *reference_index);
        if owner != class
            || !n.starts_with("lambda$")
            || !cf.methods.iter().any(|m| {
                m.access_flags.contains(MethodAccessFlags::SYNTHETIC)
                    && cp
                        .try_get_utf8(m.name_index)
                        .expect("method name")
                        .to_rust_string()
                        == n
                    && cp
                        .try_get_utf8(m.descriptor_index)
                        .expect("method descriptor")
                        .to_rust_string()
                        == d
            })
        {
            continue;
        }
        let (_, descriptor) = cp
            .try_get_name_and_type(*name_and_type_index)
            .expect("lambda site descriptor");
        let sig = parse_method_descriptor(
            &cp.try_get_utf8(*descriptor)
                .expect("lambda descriptor")
                .to_rust_string(),
        )
        .expect("lambda descriptor parses");
        let slots: usize = sig.params.iter().map(width).sum();
        let mut cursor = frame.stack.len() - slots;
        let mut values = Vec::new();
        for ty in &sig.params {
            // The lambda's class keeps it in a field, which narrows it.
            let mut value = frame.stack[cursor].clone();
            value.narrow_to(ty);
            values.push(value);
            cursor += width(ty);
        }
        let is_static = metadata
            .get(&owner)
            .and_then(|c| c.methods.iter().find(|m| m.name == n && m.descriptor == d))
            .is_some_and(|m| m.is_static);
        if !is_static && !values.is_empty() {
            values.remove(0);
        }
        capture(
            found,
            CaptureKey::Method(
                owner,
                MethodName {
                    name: n,
                    descriptor: d,
                },
            ),
            Frame {
                locals: values,
                stack: vec![],
                histories: Histories::new(),
            },
        );
    }
    let mut findings = vec![];
    for (pc, mut input) in replay() {
        local_arrays(&mut input, offsets.byte_offset(pc), &locals);
        if let Some(stores) = nonnull_stores.as_deref_mut()
            && matches!(
                code[pc],
                Instruction::Putfield(_) | Instruction::Putstatic(_)
            )
            && input
                .stack
                .last()
                .is_some_and(|v| v.state == State::NonNull)
        {
            stores.insert(offsets.byte_offset(pc));
        }
        step(
            pc,
            input,
            code,
            cp,
            &offsets,
            tables,
            metadata,
            decl.returns.as_ref(),
            &field_slots,
            helpers,
            &mut |deref, use_, v| {
                if !v.state.bad() {
                    return;
                }
                let mut origin = match v.origin {
                    Some(p) => format!(
                        "{}{}",
                        origin_text(&code[p], cp, metadata),
                        line(p).map(|l| format!(" (line {l})")).unwrap_or_default()
                    ),
                    None => v
                        .parameter
                        .map(|index| {
                            let named = method
                                .attributes
                                .iter()
                                .find_map(|a| {
                                    if let Attribute::MethodParameters { parameters, .. } = a {
                                        parameters
                                            .get(index)
                                            .filter(|p| p.name_index != 0)
                                            .and_then(|p| cp.try_get_utf8(p.name_index).ok())
                                            .map(|n| n.to_rust_string())
                                    } else {
                                        None
                                    }
                                })
                                .or_else(|| {
                                    let slot = usize::from(
                                        !method.access_flags.contains(MethodAccessFlags::STATIC),
                                    ) + signature.params[..index]
                                        .iter()
                                        .map(width)
                                        .sum::<usize>();
                                    attrs.iter().find_map(|a| {
                                        if let Attribute::LocalVariableTable { variables, .. } = a {
                                            variables
                                                .iter()
                                                .find(|v| {
                                                    v.start_pc == 0 && usize::from(v.index) == slot
                                                })
                                                .and_then(|v| cp.try_get_utf8(v.name_index).ok())
                                                .map(|n| n.to_rust_string())
                                        } else {
                                            None
                                        }
                                    })
                                });
                            named
                                .map(|n| format!("parameter `{n}`"))
                                .unwrap_or_else(|| format!("parameter {}", index + 1))
                        })
                        .unwrap_or_else(|| "a value merged from several paths".to_owned()),
                };
                if let Some((cause, proof)) = v.lapse {
                    origin.push_str(&lapse_text(cause, proof, code, cp, metadata));
                }
                let kind = if deref {
                    FindingKind::NullDereference {
                        use_site: use_,
                        origin,
                    }
                } else {
                    FindingKind::NullForNonNull {
                        use_site: use_,
                        origin,
                    }
                };
                findings.push(Finding::contract(
                    kind,
                    FindingLocation {
                        class: class.clone(),
                        method_name: name.clone(),
                        method_descriptor: desc.clone(),
                        bytecode_offset: Some(offsets.byte_offset(pc)),
                        line: line(pc),
                    },
                ));
            },
        );
    }
    // Generated code is read like any other, for what it stores and captures.
    if decl.generated {
        findings.clear();
    }
    findings
}
// JVMS 6.5 instruction descriptions: constants without pool resolution, local
// access, stack manipulation, non-dividing arithmetic, conversions, comparisons,
// and branches have no run-time exceptions. Pool resolution (JVMS 5.4.3)
// and every other instruction conservatively contribute their pre-state.
fn can_throw(i: &Instruction) -> bool {
    !matches!(i.code(), 0..=17 | 21..=45 | 54..=78 | 87..=107 | 110..=111 | 114..=115 | 116..=171 | 196 | 198..=201)
}

#[derive(Clone, Debug, Default)]
pub(crate) struct Helper {
    normal: Vec<(usize, bool)>,
    yes: Vec<(usize, bool)>,
    no: Vec<(usize, bool)>,
}
pub(crate) type Helpers = BTreeMap<(String, String, String), Helper>;

/// One bottom-up pass over direct input calls. Cycles and their dependants have no
/// summary. Bodies above 256 instructions are omitted, bounding each analysis.
pub(crate) fn helpers(
    files: &BTreeMap<String, &ClassFile>,
    metadata: &ProgramMetadata,
    checked: &dyn Fn(&str, &str, &str) -> bool,
) -> Helpers {
    // Summaries use only bytecode facts, never declarations of called results or fields.
    let tables = NullTables::default();
    let mut pending = BTreeMap::new();
    for (owner, cf) in files {
        for method in &cf.methods {
            if !(method.access_flags.intersects(
                MethodAccessFlags::STATIC | MethodAccessFlags::PRIVATE | MethodAccessFlags::FINAL,
            ) || metadata.get(owner).is_some_and(|c| c.is_final))
            {
                continue;
            }
            let cp = &cf.constant_pool;
            let name = cp
                .try_get_utf8(method.name_index)
                .expect("method name")
                .to_rust_string();
            let desc = cp
                .try_get_utf8(method.descriptor_index)
                .expect("method descriptor")
                .to_rust_string();
            if !checked(owner, &name, &desc) {
                continue;
            }
            let Some((code, handlers, max_locals)) = method.attributes.iter().find_map(|a| {
                if let Attribute::Code {
                    code,
                    exception_table,
                    max_locals,
                    ..
                } = a
                {
                    Some((code, exception_table, *max_locals))
                } else {
                    None
                }
            }) else {
                continue;
            };
            if code.is_empty() || code.len() > 256 || max_locals > 64 {
                continue;
            }
            pending.insert(
                (owner.clone(), name, desc),
                (*cf, code, handlers, max_locals, method),
            );
        }
    }
    let keys: std::collections::BTreeSet<_> = pending.keys().cloned().collect();
    let deps: BTreeMap<_, std::collections::BTreeSet<_>> = pending
        .iter()
        .map(|(key, (cf, code, ..))| {
            let dependencies = code
                .iter()
                .filter_map(|i| match i {
                    Instruction::Invokevirtual(n)
                    | Instruction::Invokespecial(n)
                    | Instruction::Invokestatic(n)
                    | Instruction::Invokeinterface(n, _) => {
                        let (c, n, d) = member(&cf.constant_pool, *n);
                        let c = declaring_owner(metadata, &c, &n, &d, false).unwrap_or(c);
                        let key = (c, n, d);
                        keys.contains(&key).then_some(key)
                    }
                    _ => None,
                })
                .collect();
            (key.clone(), dependencies)
        })
        .collect();
    let mut remaining: BTreeMap<_, usize> =
        deps.iter().map(|(k, d)| (k.clone(), d.len())).collect();
    let mut users: BTreeMap<_, Vec<_>> = BTreeMap::new();
    for (key, ds) in &deps {
        for d in ds {
            users.entry(d.clone()).or_default().push(key.clone());
        }
    }
    let mut queue: VecDeque<_> = remaining
        .iter()
        .filter(|(_, n)| **n == 0)
        .map(|(k, _)| k.clone())
        .collect();
    let mut result = Helpers::new();
    while let Some(key) = queue.pop_front() {
        let (cf, code, handlers, max_locals, method) = pending.remove(&key).expect("queued method");
        let sig = parse_method_descriptor(&key.2).expect("descriptor");
        let mut frame = Frame {
            locals: vec![Value::unknown(); usize::from(max_locals)],
            stack: vec![],
            histories: Histories::new(),
        };
        let mut slot = 0;
        if !method.access_flags.contains(MethodAccessFlags::STATIC) {
            frame.locals[0] = frame.fresh(State::NonNull, None);
            slot = 1;
        }
        let mut params = vec![];
        for (index, ty) in sig.params.iter().enumerate() {
            let reference = matches!(ty, JvmType::Reference(_));
            let boolean = matches!(ty, JvmType::Boolean);
            frame.locals[slot] = frame.fresh(
                if reference {
                    State::Maybe
                } else {
                    State::Unknown
                },
                None,
            );
            if reference || boolean {
                params.push((index, slot, boolean));
            }
            slot += width(ty);
        }
        for (_, slot, _) in &mut params {
            frame.locals.push(frame.locals[*slot].clone());
            *slot = frame.locals.len() - 1;
        }
        let offsets = CodeOffsets::new(code);
        let fields = Fields {
            asserts: asserts(cf, code, &offsets, files, slot),
            ..Fields::default()
        };
        let mut before = vec![None; code.len()];
        before[0] = Some(frame);
        let mut work = BTreeSet::from([0]);
        while let Some(pc) = work.pop_first() {
            let frame = before[pc].as_ref().expect("queued frame").clone();
            for h in handlers {
                let off = offsets.byte_offset(pc);
                if can_throw(&code[pc])
                    && off >= u32::from(h.range_pc.start)
                    && off < u32::from(h.range_pc.end)
                {
                    let mut caught = frame.clone();
                    caught.stack.clear();
                    let exception = caught.fresh(State::NonNull, None);
                    caught.stack.push(exception);
                    propagate(
                        offsets.index_at(i64::from(h.handler_pc)).expect("handler"),
                        caught,
                        &mut before,
                        &mut work,
                    );
                }
            }
            for (target, edge) in step(
                pc,
                frame,
                code,
                &cf.constant_pool,
                &offsets,
                &tables,
                metadata,
                None,
                &fields,
                &result,
                &mut |_, _, _| {},
            ) {
                propagate(target, edge, &mut before, &mut work);
            }
        }
        let mut normal: Option<std::collections::BTreeSet<_>> = None;
        let mut yes = None;
        let mut no: Option<std::collections::BTreeSet<(usize, bool)>> = None;
        for (pc, frame) in before
            .iter()
            .enumerate()
            .filter_map(|(pc, f)| f.as_ref().map(|f| (pc, f)))
        {
            if !matches!(code[pc].code(), 172..=177) {
                continue;
            }
            let facts: std::collections::BTreeSet<_> = params
                .iter()
                .filter_map(|&(index, slot, boolean)| {
                    let v = &frame.locals[slot];
                    (if boolean {
                        v.constant == Some(true)
                    } else {
                        v.state == State::NonNull
                    })
                    .then_some((index, boolean))
                })
                .collect();
            let merge = |dst: &mut Option<std::collections::BTreeSet<_>>, extra: bool| {
                let mut facts = facts.clone();
                if extra && let Some(v) = frame.stack.last() {
                    for &(index, slot, boolean) in &params {
                        if boolean && v.alias != 0 && v.alias == frame.locals[slot].alias {
                            facts.insert((index, true));
                        }
                    }
                    let implications = if extra { &v.nonzero } else { &v.zero };
                    for &(index, slot, boolean) in &params {
                        if !boolean && implications.contains(&frame.locals[slot].alias) {
                            facts.insert((index, false));
                        }
                    }
                }
                if let Some(old) = dst {
                    old.retain(|f| facts.contains(f));
                } else {
                    *dst = Some(facts);
                }
            };
            merge(&mut normal, false);
            if code[pc].code() == 172 {
                let v = frame.stack.last().expect("return operand");
                if v.constant != Some(false) {
                    merge(&mut yes, true);
                }
                // Only a number known to be 0 or 1 says anything when the result is false.
                if !v.boolean || v.constant != Some(true) {
                    let mut fs = facts.clone();
                    for &(index, slot, boolean) in &params {
                        if v.boolean && !boolean && v.zero.contains(&frame.locals[slot].alias) {
                            fs.insert((index, false));
                        }
                    }
                    if let Some(old) = &mut no {
                        old.retain(|f| fs.contains(f));
                    } else {
                        no = Some(fs);
                    }
                }
            }
        }
        result.insert(
            key.clone(),
            Helper {
                normal: normal.unwrap_or_default().into_iter().collect(),
                yes: yes.unwrap_or_default().into_iter().collect(),
                no: no.unwrap_or_default().into_iter().collect(),
            },
        );
        if let Some(callers) = users.get(&key) {
            for caller in callers {
                let count = remaining.get_mut(caller).expect("known caller");
                *count -= 1;
                if *count == 0 {
                    queue.push_back(caller.clone());
                }
            }
        }
    }
    result
}

fn propagate(
    pc: usize,
    mut frame: Frame,
    before: &mut [Option<Frame>],
    queue: &mut BTreeSet<usize>,
) {
    frame.canonicalize();
    let changed = match &mut before[pc] {
        Some(old) => old.join(&frame),
        entry @ None => {
            *entry = Some(frame);
            true
        }
    };
    if changed {
        queue.insert(pc);
    }
}
fn lapse_text(
    cause: Cause,
    proof: Proof,
    code: &[Instruction],
    cp: &ConstantPool<'_>,
    metadata: &ProgramMetadata,
) -> String {
    let class = |pc: usize| {
        initialized_owner(&code[pc], cp, metadata)
            .expect("the instruction initializes a class")
            .replace('/', ".")
    };
    let cause = match cause {
        Cause::Call => "a call".into(),
        Cause::FirstUse(pc) => format!("the first use of class {}", class(pc)),
        Cause::Use(pc) => format!("a use of class {}", class(pc)),
        Cause::Synchronized => "a `synchronized` block".into(),
        Cause::Volatile => "a read of a `volatile` field".into(),
        Cause::Write => "a write to the field through another reference".into(),
        Cause::Handler => "the code before a `catch` block".into(),
    };
    let proof = match proof {
        Proof::Tested => "its null test",
        Proof::Set => "it was set",
        Proof::Either => "it was tested or set",
    };
    format!(" ({cause} may have changed the field after {proof})")
}

/// The class whose initialization `i` can start.
pub(crate) fn initialized_owner(
    i: &Instruction,
    cp: &ConstantPool<'_>,
    metadata: &ProgramMetadata,
) -> Option<String> {
    match i {
        Instruction::Getstatic(i) | Instruction::Putstatic(i) => {
            let (owner, name, desc) = member(cp, *i);
            Some(declaring_owner(metadata, &owner, &name, &desc, true).unwrap_or(owner))
        }
        Instruction::Invokestatic(i) => {
            let (owner, name, desc) = member(cp, *i);
            Some(declaring_owner(metadata, &owner, &name, &desc, false).unwrap_or(owner))
        }
        Instruction::New(i) => Some(
            cp.try_get_class(*i)
                .expect("class constant")
                .to_rust_string(),
        ),
        _ => None,
    }
}

fn certainty(v: &Value) -> &'static str {
    if v.state == State::Null {
        "is null"
    } else {
        "may be null"
    }
}

fn width(t: &JvmType) -> usize {
    if matches!(t, JvmType::Long | JvmType::Double) {
        2
    } else {
        1
    }
}

fn method_text(c: &str, n: &str, d: &str) -> String {
    let shown = crate::shown(c, n, d);
    let params = crate::descriptor::parse_method_descriptor(&shown.descriptor)
        .expect("method descriptor parses")
        .params;
    let suffix = format!(
        "({})",
        params
            .iter()
            .map(|t| match t {
                JvmType::Reference(r) if r.starts_with('[') => crate::null_messages::type_text(r),
                JvmType::Reference(r) => crate::null_messages::type_text(&format!("L{r};")),
                other => format!("{other:?}").to_lowercase(),
            })
            .collect::<Vec<_>>()
            .join(", ")
    );
    shown.member(&shown.owner.replace('/', "."), &suffix)
}

fn origin_text(i: &Instruction, cp: &ConstantPool<'_>, metadata: &ProgramMetadata) -> String {
    match i {
        Instruction::Invokevirtual(n)
        | Instruction::Invokeinterface(n, _)
        | Instruction::Invokespecial(n)
        | Instruction::Invokestatic(n) => {
            let (c, n, d) = member(cp, *n);
            format!(
                "the result of {}{}",
                method_text(&c, &n, &d),
                library_result(metadata, &c, &n, &d)
                    .map(|q| format!(", documented as \"{q}\""))
                    .unwrap_or_default()
            )
        }
        Instruction::Aconst_null => "a null literal".into(),
        Instruction::Aaload => "an array element declared @Nullable".into(),
        Instruction::Getfield(n) | Instruction::Getstatic(n) => {
            let (c, n, _) = member(cp, *n);
            if let Some(variable) = n.strip_prefix("val$") {
                format!("captured variable `{variable}`")
            } else {
                format!("the nullable field {}.{n}", c.replace('/', "."))
            }
        }
        _ => "a nullable value".into(),
    }
}
pub(crate) fn method_decl<'a>(
    tables: &'a NullTables,
    metadata: &ProgramMetadata,
    class: &str,
    name: &str,
    desc: &str,
) -> Option<&'a crate::null_marks::MethodNullness> {
    let resolved = metadata.resolve_method(class, name, desc)?;
    tables
        .classes
        .get(&resolved.declarer.name)?
        .methods
        .get(&MethodName {
            name: name.into(),
            descriptor: desc.into(),
        })
}
#[allow(
    clippy::too_many_arguments,
    reason = "bytecode transfer shares one immutable method context"
)]
fn step(
    pc: usize,
    f: Frame,
    code: &[Instruction],
    cp: &ConstantPool<'_>,
    offsets: &CodeOffsets,
    tables: &NullTables,
    metadata: &ProgramMetadata,
    returns: Option<&Declared>,
    field_slots: &Fields<'_>,
    helpers: &Helpers,
    sink: &mut impl FnMut(bool, String, &Value),
) -> Vec<(usize, Frame)> {
    let mut edges = transfer(
        pc,
        f,
        code,
        cp,
        offsets,
        tables,
        metadata,
        returns,
        field_slots,
        helpers,
        sink,
    );
    for (target, frame) in &mut edges {
        field_slots.leave_assert(pc, *target, frame);
    }
    edges
}
#[allow(
    clippy::too_many_arguments,
    reason = "bytecode transfer shares one immutable method context"
)]
fn transfer(
    pc: usize,
    mut f: Frame,
    code: &[Instruction],
    cp: &ConstantPool<'_>,
    offsets: &CodeOffsets,
    tables: &NullTables,
    metadata: &ProgramMetadata,
    returns: Option<&Declared>,
    field_slots: &Fields<'_>,
    helpers: &Helpers,
    sink: &mut impl FnMut(bool, String, &Value),
) -> Vec<(usize, Frame)> {
    let i = &code[pc];
    let op = i.code();
    let deref =
        |f: &mut Frame, v: &Value, use_: String, sink: &mut dyn FnMut(bool, String, &Value)| {
            let description = if op == 191 {
                format!("The thrown exception {}.", certainty(v))
            } else {
                format!("{use_} on a value that {}.", certainty(v))
            };
            sink(true, description, v);
            f.used(v.alias);
        };
    let mut branch: Option<(usize, State, State)> = None;
    let mut tested_state = None;
    let mut boolean_test = None;
    match op {
        0 => {}
        1 => {
            let v = f.fresh(State::Null, Some(pc));
            f.stack.push(v);
        }
        2..=8 | 16 | 17 => {
            let mut v = Value::unknown();
            v.constant = Some(!matches!(
                i,
                Instruction::Iconst_0 | Instruction::Bipush(0) | Instruction::Sipush(0)
            ));
            v.boolean = matches!(
                i,
                Instruction::Iconst_0
                    | Instruction::Iconst_1
                    | Instruction::Bipush(0 | 1)
                    | Instruction::Sipush(0 | 1)
            );
            f.stack.push(v);
        }
        18..=20 => {
            let index = match i {
                Instruction::Ldc(n) => u16::from(*n),
                Instruction::Ldc_w(n) | Instruction::Ldc2_w(n) => *n,
                _ => unreachable!(),
            };
            let constant = cp.get(index).expect("constant exists");
            let s = if matches!(constant, Constant::String(_) | Constant::Class(_)) {
                State::NonNull
            } else {
                State::Unknown
            };
            let v = f.fresh(s, Some(pc));
            f.stack.push(v);
            if op == 20 {
                f.stack.push(Value::unknown());
            }
        }
        21..=45 => {
            let (slot, count) = match i {
                Instruction::Iload(n) | Instruction::Fload(n) | Instruction::Aload(n) => {
                    (usize::from(*n), 1)
                }
                Instruction::Lload(n) | Instruction::Dload(n) => (usize::from(*n), 2),
                _ => {
                    let base = usize::from(op - 26);
                    (base % 4, if matches!(op,30..=33|38..=41) { 2 } else { 1 })
                }
            };
            for n in slot..slot + count {
                f.stack.push(f.locals[n].clone());
            }
        }
        46..=53 => {
            f.pop();
            let array = f.pop();
            deref(&mut f, &array, "an array element is read".into(), sink);
            let mut v = f.fresh(State::Unknown, Some(pc));
            if op == 50 && array.levels.len() > 1 {
                v.levels = array.levels[1..].to_vec();
                v.state = match v.levels[0] {
                    Nullness::NonNull => State::NonNull,
                    Nullness::Nullable => State::Maybe,
                    Nullness::Unspecified => State::Unknown,
                };
            }
            f.stack.push(v);
            if op == 47 || op == 49 {
                f.stack.push(Value::unknown());
            }
        }
        54..=78 => {
            let (slot, count) = match i {
                Instruction::Istore(n) | Instruction::Fstore(n) | Instruction::Astore(n) => {
                    (usize::from(*n), 1)
                }
                Instruction::Lstore(n) | Instruction::Dstore(n) => (usize::from(*n), 2),
                _ => {
                    let base = usize::from(op - 59);
                    (base % 4, if matches!(op,63..=66|71..=74) { 2 } else { 1 })
                }
            };
            for n in (slot..slot + count).rev() {
                let v = f.pop();
                f.locals[n] = v;
            }
        }
        79..=86 => {
            let count = if op == 80 || op == 82 { 2 } else { 1 };
            for _ in 0..count {
                f.pop();
            }
            f.pop();
            let array = f.pop();
            deref(&mut f, &array, "an array element is stored".into(), sink);
        }
        87 => {
            f.pop();
        }
        88 => {
            f.pop();
            f.pop();
        }
        89..=94 => {
            let take = if op <= 91 { 1 } else { 2 };
            let below = match op {
                89 | 92 => 0,
                90 | 93 => 1,
                _ => 2,
            };
            let len = f.stack.len();
            let copied = f.stack[len - take..].to_vec();
            f.stack
                .splice(len - take - below..len - take - below, copied);
        }
        95 => {
            let len = f.stack.len();
            f.stack.swap(len - 1, len - 2);
        }
        153..=158 => {
            let v = f.pop();
            if matches!(op, 153 | 154) {
                boolean_test = Some(v.clone());
            }
            if let Some(alias) = v.predicate
                && !v.pattern_switch
                && matches!(op, 153 | 154)
            {
                tested_state = v.predicate_state;
                branch = Some((
                    alias,
                    if op == 154 {
                        State::NonNull
                    } else {
                        State::Unknown
                    },
                    if op == 153 {
                        State::NonNull
                    } else {
                        State::Unknown
                    },
                ));
            }
        }
        159..=166 => {
            let b = f.pop();
            let a = f.pop();
            if matches!(op, 165 | 166) {
                let tested = if a.state == State::Null {
                    Some(b)
                } else if b.state == State::Null {
                    Some(a)
                } else {
                    None
                };
                if let Some(v) = tested {
                    tested_state = Some(v.state);
                    branch = Some((
                        v.alias,
                        if op == 165 {
                            State::Null
                        } else {
                            State::NonNull
                        },
                        if op == 165 {
                            State::NonNull
                        } else {
                            State::Null
                        },
                    ));
                }
            }
        }
        126 | 128 | 130 => {
            let b = f.pop();
            let a = f.pop();
            let mut v = Value::unknown();
            if a.boolean && b.boolean {
                v.boolean = true;
                for outcome in [false, true] {
                    let mut possible = vec![];
                    for av in [false, true] {
                        for bv in [false, true] {
                            let result = match op {
                                126 => av & bv,
                                128 => av | bv,
                                _ => av ^ bv,
                            };
                            if result == outcome
                                && a.constant.is_none_or(|c| c == av)
                                && b.constant.is_none_or(|c| c == bv)
                            {
                                let mut facts = if av {
                                    a.nonzero.clone()
                                } else {
                                    a.zero.clone()
                                };
                                facts.extend(if bv { &b.nonzero } else { &b.zero });
                                possible.push(facts);
                            }
                        }
                    }
                    if let Some(first) = possible.first() {
                        let mut facts: Vec<_> = first
                            .iter()
                            .copied()
                            .filter(|id| possible.iter().all(|p| p.contains(id)))
                            .collect();
                        facts.sort_unstable();
                        facts.dedup();
                        facts.truncate(32);
                        if outcome {
                            v.nonzero = facts;
                        } else {
                            v.zero = facts;
                        }
                    }
                }
                v.constant = a.constant.zip(b.constant).map(|(a, b)| match op {
                    126 => a & b,
                    128 => a | b,
                    _ => a ^ b,
                });
            } else if op != 126 && b.constant == Some(false) {
                v = a;
            } else if op != 126 && a.constant == Some(false) {
                v = b;
            } else if op == 126 {
                v.nonzero = a.nonzero.iter().chain(&b.nonzero).copied().collect();
                v.nonzero.sort_unstable();
                v.nonzero.dedup();
                v.nonzero.truncate(32);
            } else if op == 128 {
                v.zero = a.zero.iter().chain(&b.zero).copied().collect();
                v.nonzero = a
                    .nonzero
                    .iter()
                    .copied()
                    .filter(|id| b.nonzero.contains(id))
                    .collect();
                v.zero.sort_unstable();
                v.zero.dedup();
                v.zero.truncate(32);
            }
            f.stack.push(v);
        }
        132 => {
            if let Instruction::Iinc(slot, _) = i {
                f.locals[usize::from(*slot)] = Value::unknown();
            }
        }
        167 | 200 => {}
        170 | 171 => {
            let tested = f.pop();
            if let Some(alias) = tested.predicate {
                let (default, cases): (i32, Vec<(i32, i32)>) = match i {
                    Instruction::Tableswitch(t) => (
                        t.default,
                        t.offsets
                            .iter()
                            .enumerate()
                            .map(|(n, d)| (t.low + i32::try_from(n).expect("switch size fits"), *d))
                            .collect(),
                    ),
                    Instruction::Lookupswitch(t) => {
                        (t.default, t.pairs.iter().map(|(n, d)| (*n, *d)).collect())
                    }
                    _ => unreachable!(),
                };
                let known = tested.predicate_state;
                let separate_null = cases.iter().any(|(key, _)| *key == -1);
                let mut edges = vec![];
                if !separate_null || known != Some(State::Null) {
                    let mut edge = f.clone();
                    if separate_null {
                        edge.narrow(alias, State::NonNull);
                    }
                    edges.push((
                        offsets.branch_target(pc, default).expect("switch default"),
                        edge,
                    ));
                }
                for (key, displacement) in cases {
                    let known = tested.predicate_state.or_else(|| {
                        f.locals
                            .iter()
                            .chain(&f.stack)
                            .find(|v| v.alias == alias && alias != 0)
                            .map(|v| v.state)
                    });
                    if matches!((known, key), (Some(State::NonNull), -1))
                        || (known == Some(State::Null) && key != -1)
                    {
                        continue;
                    }
                    let mut edge = f.clone();
                    edge.narrow(
                        alias,
                        if key == -1 {
                            State::Null
                        } else {
                            State::NonNull
                        },
                    );
                    edges.push((
                        offsets
                            .branch_target(pc, displacement)
                            .expect("switch case"),
                        edge,
                    ));
                }
                return edges;
            }
        }
        172..=177 => {
            if op != 177 {
                let v = f.pop();
                if op == 176 && state(returns) == State::NonNull {
                    sink(
                        false,
                        format!(
                            "The return value {}, and the result doesn't accept null.",
                            certainty(&v)
                        ),
                        &v,
                    );
                }
            }
            return vec![];
        }
        178 if field_slots.asserts.contains_key(&pc) => {
            // The flag of an `assert`: assertions are on.
            let mut v = Value::unknown();
            v.constant = Some(false);
            v.boolean = true;
            f.stack.push(v);
        }
        178..=181 => {
            let n = match i {
                Instruction::Getstatic(n)
                | Instruction::Putstatic(n)
                | Instruction::Getfield(n)
                | Instruction::Putfield(n) => *n,
                _ => unreachable!(),
            };
            let (c, n, d) = member(cp, n);
            let owner = declaring_owner(metadata, &c, &n, &d, true).unwrap_or_else(|| c.clone());
            if matches!(op, 178 | 179) {
                field_slots.initialize(&mut f, &owner, pc);
            }
            // What another thread wrote before it wrote a `volatile` field is seen from here on.
            if matches!(op, 178 | 180)
                && metadata
                    .resolve_field(&c, &n, &d)
                    .is_none_or(|field| field.field.is_volatile)
            {
                let writes = field_slots.call_writes(offsets.byte_offset(pc));
                field_slots.invalidate(&mut f, Cause::Volatile, writes);
            }
            let declared = tables
                .classes
                .get(&owner)
                .and_then(|c| c.fields.get(&(n.clone(), d.clone())))
                .and_then(Option::as_ref);
            let ty = crate::descriptor::parse_field_descriptor(&d).expect("field descriptor");
            let mut stored = None;
            if op == 179 || op == 181 {
                let v = f.pop();
                if width(&ty) == 2 {
                    f.pop();
                }
                if state(declared) == State::NonNull {
                    sink(
                        false,
                        format!(
                            "The value assigned to `{}.{n}` {}, and the field doesn't accept null.",
                            c.replace('/', "."),
                            certainty(&v)
                        ),
                        &v,
                    );
                }
                let mut v = v;
                v.proof = (v.state == State::NonNull).then_some(Proof::Set);
                v.lapse = None;
                v.narrow_to(&ty);
                if matches!(ty, JvmType::Boolean) && v.alias == 0 {
                    // A test of the field is remembered through the value's identity, which
                    // must differ from every one the value's own facts mention.
                    f.stack.push(v.clone());
                    v.alias = f.fresh(State::Unknown, None).alias;
                    f.pop();
                }
                // A field that was just given a library method's result is treated as a
                // local variable with that result would be.
                if v.state == State::Unknown && !v.library {
                    v.state = state(declared);
                }
                if let Some(d) = declared {
                    v.levels = d.levels.clone();
                }
                stored = Some(v);
            }
            let mut receiver_alias = 0;
            let mut own_capture = None;
            if op == 180 || op == 181 {
                let v = f.pop();
                receiver_alias = v.alias;
                if v.alias != 0
                    && field_slots
                        .receiver
                        .is_some_and(|slot| v.alias == f.locals[slot].alias)
                {
                    own_capture = field_slots
                        .captures
                        .get(&(c.clone(), n.clone(), d.clone()))
                        .copied();
                }
                deref(
                    &mut f,
                    &v,
                    format!("field {}.{n} is accessed", c.replace('/', ".")),
                    sink,
                );
            }
            let key = (owner.clone(), n.clone(), d.clone());
            if let Some(v) = stored {
                field_slots.store(&mut f, &key, receiver_alias, v);
            }
            if op == 178 || op == 180 {
                let mut v = f.fresh(state(declared), Some(pc));
                if let Some(d) = declared {
                    v.levels = d.levels.clone();
                }
                if let Some(slot) = own_capture {
                    v = f.locals[slot].clone();
                    v.origin = Some(pc);
                }
                if own_capture.is_none() {
                    // A field read from the JVM's heap was narrowed when it was written.
                    v.boolean = matches!(ty, JvmType::Boolean);
                    v = field_slots.load(&mut f, &key, (op == 180).then_some(receiver_alias), v);
                    // A `volatile` flag still proves what its value says, but no branch
                    // on it is taken to be decided: that would hide the code after a
                    // wait for another thread. A known value also links the outcome it
                    // rules out to every reference, so those links go with it.
                    if matches!(ty, JvmType::Boolean)
                        && field_slots.volatile.contains(&key)
                        && let Some(known) = v.constant.take()
                    {
                        if known {
                            v.zero.clear();
                        } else {
                            v.nonzero.clear();
                        }
                    }
                }
                f.stack.push(v);
                if width(&ty) == 2 {
                    f.stack.push(Value::unknown());
                }
            }
        }
        182..=186 => {
            let (c, n, d) = match i {
                Instruction::Invokevirtual(i)
                | Instruction::Invokespecial(i)
                | Instruction::Invokestatic(i)
                | Instruction::Invokeinterface(i, _) => member(cp, *i),
                Instruction::Invokedynamic(idx) => {
                    let Constant::InvokeDynamic {
                        name_and_type_index,
                        ..
                    } = cp.get(*idx).expect("dynamic call")
                    else {
                        unreachable!()
                    };
                    let (n, d) = cp
                        .try_get_name_and_type(*name_and_type_index)
                        .expect("dynamic descriptor");
                    (
                        String::new(),
                        cp.try_get_utf8(*n).expect("dynamic name").to_rust_string(),
                        cp.try_get_utf8(*d).expect("dynamic type").to_rust_string(),
                    )
                }
                _ => unreachable!(),
            };
            let sig = parse_method_descriptor(&d).expect("call descriptor");
            let declaration = method_decl(tables, metadata, &c, &n, &d);
            // Guava's tests for null, which are told by name: its classes may not be there.
            let guava_test = op == 184
                && matches!(
                    (c.as_str(), n.as_str()),
                    ("com/google/common/base/Preconditions", "checkNotNull")
                        | ("com/google/common/base/Verify", "verifyNotNull")
                )
                && d.starts_with("(Ljava/lang/Object;")
                && d.ends_with(")Ljava/lang/Object;");
            let mut args = vec![];
            for (index, ty) in sig.params.iter().enumerate().rev() {
                let v = f.pop();
                if width(ty) == 2 {
                    f.pop();
                }
                if !(guava_test && index == 0)
                    && declaration
                        .and_then(|d| d.parameters.get(index))
                        .and_then(Option::as_ref)
                        .is_some_and(|d| d.nullness() == Nullness::NonNull)
                {
                    sink(
                        false,
                        format!(
                            "Argument {} of `{}` {}, and the parameter doesn't accept null.",
                            index + 1,
                            method_text(&c, &n, &d),
                            certainty(&v)
                        ),
                        &v,
                    );
                }
                args.push(v);
            }
            let mut receiver_alias = 0;
            if op != 184 && op != 186 {
                let v = f.pop();
                receiver_alias = v.alias;
                deref(
                    &mut f,
                    &v,
                    format!("{} is called", method_text(&c, &n, &d)),
                    sink,
                );
            }
            if !(guava_test
                || c == "java/util/Objects"
                    && matches!(n.as_str(), "requireNonNull" | "isNull" | "nonNull")
                    && !d.contains("function/"))
            {
                let writes = field_slots.call_writes(offsets.byte_offset(pc));
                field_slots.invalidate(&mut f, Cause::Call, writes);
                if op == 184 {
                    let owner =
                        declaring_owner(metadata, &c, &n, &d, false).unwrap_or_else(|| c.clone());
                    field_slots.initialize(&mut f, &owner, pc);
                }
            }
            let helper_owner =
                declaring_owner(metadata, &c, &n, &d, false).unwrap_or_else(|| c.clone());
            let helper_owner_of_call = helper_owner.clone();
            // `requireNonNull` and its neighbours ran nothing, if they returned.
            if op == 184
                && let Some(&slot) = field_slots.initialized.get(&helper_owner)
            {
                f.locals[slot].state = State::NonNull;
            }
            let helper = helpers.get(&(helper_owner, n.clone(), d.clone()));
            if let Some(h) = helper {
                for &(index, boolean) in &h.normal {
                    if let Some(arg) = args.get(args.len() - 1 - index) {
                        if (boolean && arg.constant == Some(false))
                            || (!boolean && arg.state == State::Null)
                        {
                            return vec![];
                        }
                        if boolean {
                            for &alias in &arg.nonzero {
                                f.narrow(alias, State::NonNull);
                            }
                            if let Some(alias) = arg.predicate {
                                f.narrow(alias, State::NonNull);
                            }
                            for v in f.values().filter(|v| v.alias != 0 && v.alias == arg.alias) {
                                v.constant = Some(true);
                            }
                        } else {
                            f.narrow(arg.alias, State::NonNull);
                        }
                    }
                }
            }
            let required = c == "java/util/Objects" && n == "requireNonNull" || guava_test;
            // The first argument is the last one popped.
            if required && let Some(v) = args.last() {
                f.narrow(v.alias, State::NonNull);
            }
            if let Some(ty) = &sig.return_type {
                let declared = declaration.and_then(|d| d.returns.as_ref());
                let s = if required || (op == 186 && matches!(ty, JvmType::Reference(_))) {
                    State::NonNull
                } else if !field_slots.proven.contains(&pc)
                    && library_result(metadata, &c, &n, &d).is_some()
                {
                    State::Maybe
                } else if declared
                    .is_some_and(|d| d.variable && d.levels.len() == 1 && !d.root_explicit)
                {
                    State::Unknown
                } else {
                    state(declared)
                };
                let mut v = if required {
                    args.last().expect("requireNonNull argument").clone()
                } else {
                    f.fresh(s, Some(pc))
                };
                v.state = s;
                if !required {
                    v.library =
                        s == State::Unknown && crate::is_library_class(&helper_owner_of_call);
                }
                // `ireturn` narrows a `boolean` method's result to 0 or 1.
                v.boolean = matches!(ty, JvmType::Boolean);
                if op == 186 && matches!(n.as_str(), "typeSwitch" | "enumSwitch") {
                    v.predicate = args.last().map(|v| v.alias);
                    v.predicate_state = args.last().map(|v| v.state);
                    v.pattern_switch = true;
                }
                // A test gives back its argument, with what is known of an array's elements.
                if let Some(d) = declared.filter(|_| !guava_test) {
                    v.levels = d.levels.clone();
                }
                if let Some(h) = helper {
                    for (requirements, nonzero) in [(&h.yes, true), (&h.no, false)] {
                        for &(index, boolean) in requirements {
                            if let Some(arg) = args.get(args.len() - 1 - index) {
                                let facts = if boolean {
                                    arg.nonzero.clone()
                                } else {
                                    vec![arg.alias]
                                };
                                if nonzero {
                                    v.nonzero.extend(facts);
                                } else {
                                    v.zero.extend(facts);
                                }
                            }
                        }
                    }
                }
                if op == 184
                    && c == "java/util/Objects"
                    && d == "(Ljava/lang/Object;)Z"
                    && matches!(n.as_str(), "isNull" | "nonNull")
                    && let Some(arg) = args.last().filter(|a| a.alias != 0)
                {
                    if n == "isNull" {
                        v.zero.push(arg.alias);
                    } else {
                        v.nonzero.push(arg.alias);
                    }
                }
                if ((c == "java/lang/Class" && n == "isInstance") || (op != 184 && n == "equals"))
                    && d == "(Ljava/lang/Object;)Z"
                    && let Some(arg) = args.last().filter(|a| a.alias != 0)
                {
                    v.nonzero.push(arg.alias);
                }
                for facts in [&mut v.zero, &mut v.nonzero] {
                    facts.retain(|a| *a != 0);
                    facts.sort_unstable();
                    facts.dedup();
                    facts.truncate(32);
                }
                if let Some(key) = field_slots.accessors.get(&pc) {
                    v = field_slots.load(&mut f, key, Some(receiver_alias), v);
                }
                f.stack.push(v);
                if width(ty) == 2 {
                    f.stack.push(Value::unknown());
                }
            }
        }
        187 => {
            let Instruction::New(index) = i else {
                unreachable!()
            };
            let owner = cp
                .try_get_class(*index)
                .expect("class constant")
                .to_rust_string();
            field_slots.initialize(&mut f, &owner, pc);
            let v = f.fresh(State::NonNull, Some(pc));
            f.stack.push(v);
        }
        188 | 189 | 197 => {
            let dimensions = if let Instruction::Multianewarray(_, d) = i {
                usize::from(*d)
            } else {
                1
            };
            for _ in 0..dimensions {
                f.pop();
            }
            let v = f.fresh(State::NonNull, Some(pc));
            f.stack.push(v);
        }
        190 => {
            let v = f.pop();
            deref(&mut f, &v, "array length is read".into(), sink);
            f.stack.push(Value::unknown());
        }
        191 => {
            let v = f.pop();
            deref(&mut f, &v, "a value is thrown".into(), sink);
            return vec![];
        }
        192 => {}
        193 => {
            let v = f.pop();
            let mut result = Value::unknown();
            result.boolean = true;
            result.nonzero.push(v.alias);
            result.predicate = Some(v.alias);
            result.predicate_state = Some(v.state);
            f.stack.push(result);
        }
        194 | 195 => {
            if op == 194 {
                field_slots.invalidate(&mut f, Cause::Synchronized, &ANYTHING);
            }
            let v = f.pop();
            deref(&mut f, &v, "a synchronized lock is used".into(), sink);
        }
        198 | 199 => {
            let v = f.pop();
            boolean_test = Some(v.clone());
            tested_state = Some(v.state);
            branch = Some((
                v.alias,
                if op == 198 {
                    State::Null
                } else {
                    State::NonNull
                },
                if op == 198 {
                    State::NonNull
                } else {
                    State::Null
                },
            ));
        }
        196 => match i {
            Instruction::Aload_w(n) | Instruction::Iload_w(n) | Instruction::Fload_w(n) => {
                f.stack.push(f.locals[usize::from(*n)].clone())
            }
            Instruction::Lload_w(n) | Instruction::Dload_w(n) => {
                f.stack.push(f.locals[usize::from(*n)].clone());
                f.stack.push(Value::unknown());
            }
            Instruction::Astore_w(n) | Instruction::Istore_w(n) | Instruction::Fstore_w(n) => {
                let v = f.pop();
                f.locals[usize::from(*n)] = v;
            }
            Instruction::Lstore_w(n) | Instruction::Dstore_w(n) => {
                f.pop();
                let v = f.pop();
                f.locals[usize::from(*n)] = v;
            }
            Instruction::Iinc_w(slot, _) => {
                f.locals[usize::from(*slot)] = Value::unknown();
            }
            _ => return vec![],
        },
        _ => {
            let (popped, pushed) = i
                .stack_effect(cp)
                .expect("the lifter verified the instruction's stack effect");
            for _ in 0..popped {
                f.pop();
            }
            f.stack
                .extend(std::iter::repeat_n(Value::unknown(), usize::from(pushed)));
        }
    }
    let targets: Vec<_> = i
        .branch_offsets()
        .map(|d| {
            offsets
                .branch_target(pc, d)
                .expect("verified branch target")
        })
        .collect();
    let mut edges = vec![];
    let possible = |alias, wanted| {
        let known = tested_state.or_else(|| {
            f.locals
                .iter()
                .chain(&f.stack)
                .find(|v| v.alias == alias && alias != 0)
                .map(|v| v.state)
        });
        !matches!(
            (known, wanted),
            (Some(State::Null), State::NonNull) | (Some(State::NonNull), State::Null)
        )
    };
    let apply_boolean = |edge: &mut Frame, outcome: bool| {
        if let Some(v) = &boolean_test {
            if matches!(op, 153 | 154) {
                for copy in edge.values().filter(|w| v.alias != 0 && w.alias == v.alias) {
                    copy.constant = Some(outcome);
                }
            }
            for &alias in if outcome { &v.nonzero } else { &v.zero } {
                edge.narrow(alias, State::NonNull);
            }
        }
    };
    let taken = matches!(op, 154 | 199);
    for target in targets {
        if boolean_test
            .as_ref()
            .and_then(|v| v.constant)
            .is_some_and(|v| v != taken)
        {
            continue;
        }
        if let Some((alias, t, _)) = branch
            && !possible(alias, t)
        {
            continue;
        }
        let mut edge = f.clone();
        if let Some((alias, t, _)) = branch
            && t != State::Unknown
        {
            edge.narrow(alias, t);
        }
        apply_boolean(&mut edge, taken);
        edges.push((target, edge));
    }
    if !boolean_test
        .as_ref()
        .and_then(|v| v.constant)
        .is_some_and(|v| v == taken)
        && !matches!(op, 167 | 170 | 171 | 200)
        && pc + 1 < code.len()
        && branch.is_none_or(|(alias, _, s)| possible(alias, s))
    {
        if let Some((alias, _, s)) = branch
            && s != State::Unknown
        {
            f.narrow(alias, s);
        }
        apply_boolean(&mut f, !taken);
        edges.push((pc + 1, f));
    }
    edges
}

#[cfg(test)]
mod tests {
    #[test]
    fn a_fresh_reference_never_reuses_a_consumed_predicates_identity() {
        let mut frame = super::Frame {
            locals: vec![],
            stack: vec![super::Value {
                predicate: Some(7),
                predicate_state: Some(super::State::Null),
                ..super::Value::unknown()
            }],
            histories: super::Histories::new(),
        };
        frame.canonicalize();
        let fresh = frame.fresh(super::State::NonNull, None);
        assert_ne!(Some(fresh.alias), frame.stack[0].predicate);
    }

    #[test]
    fn diagnostic_types_keep_leading_letters_and_array_dimensions() {
        assert_eq!(
            super::method_text("Owner", "take", "(LLine;[LLine;[[I)V"),
            "Owner.take(Line, Line[], int[][])"
        );
    }
}
