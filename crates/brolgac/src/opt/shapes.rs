//! Copies of the sort engine for the shapes of composed comparators, chosen by a test at run
//! time.
//!
//! A shape is the class of a lambda object together with the shapes of the lambdas its captures
//! hold: `comparingLong(f).reversed().thenComparingInt(g)` is three comparators and two
//! extractors. Every sort of the library by a comparator ends in one method. Each of its calls
//! goes to a function that tests the comparator against the shapes this program can build, and
//! calls the copy made for the one that matches, or else the method itself. A copy takes the
//! captured objects the test read, makes each dispatch on them a direct call, and inlines what
//! it then calls.
//!
//! The shapes are guesses, read off the places that create comparators. A wrong guess costs a
//! test and a copy that never runs, never a wrong result: a copy runs only for objects whose
//! classes the test has just seen. What the test relies on is that a capture does not change,
//! which [`verify`] checks. When proof checks trap, a copy also reads each capture again where
//! it uses what the test read, and aborts if the two differ.

use std::{
    collections::{BTreeMap, BTreeSet},
    rc::Rc,
};

use brolga_frontend::{
    MethodId, ProgramMetadata, is_library_class,
    java_dialect::{
        CheckedLocation, JavaBrOp, JavaCheckCastOp, JavaCheckExceptionOp, JavaCondBrOp,
        JavaConstIntOp, JavaConstNullOp, JavaGetFieldOp, JavaGetStaticOp, JavaInstanceOfOp,
        JavaInvokeInterfaceOp, JavaInvokeSpecialOp, JavaInvokeStaticOp, JavaInvokeVirtualOp,
        JavaLoadCheckOp, JavaLocalLoadOp, JavaLocalStoreOp, JavaNewOp, JavaNullCheckOp,
        JavaPutFieldOp, JavaRefCmpOp, JavaRefType, JavaReturnOp, JavaUpcastOp, set_copy_of,
    },
    mangle_method_symbol,
};
use pliron::{
    basic_block::BasicBlock,
    builtin::{
        op_interfaces::{
            BranchOpInterface, OneRegionInterface, OneResultInterface, SingleBlockRegionInterface,
            SymbolOpInterface,
        },
        ops::{FuncOp, ModuleOp},
        types::FunctionType,
    },
    context::{Context, Ptr},
    linked_list::{ContainsLinkedList, LinkedList},
    op::{Op, op_cast},
    operation::Operation,
    region::Region,
    r#type::{TypeHandle, Typed, TypedHandle},
    value::Value,
};
use rustc_hash::{FxHashMap, FxHashSet};

use crate::{
    CompilerError,
    opt::{
        OpProvenance, cha,
        check_exception::erase_unreachable_blocks,
        field_facts::{FieldFacts, FieldKey},
        inline, local_promote, locals_end,
        singleton_fields::SingletonFields,
        unwrap_upcast,
    },
};

/// Copies of one method: a program with more composed comparators than this is rare, and each
/// copy is code, and a test before every other sort.
const MAX_COPIES_PER_METHOD: usize = 4;
/// The operations of a copy with what is inlined into it: the limit of an inlining caller.
const MAX_COPY_OPS: usize = 400;
/// Levels of a shape, which bounds the test and how far the creation of a comparator is read.
const MAX_SHAPE_DEPTH: usize = 8;

/// What the pass reads and records.
pub(super) struct Shapes<'a, 'p> {
    pub(super) metadata: &'a ProgramMetadata,
    pub(super) singletons: &'a SingletonFields,
    pub(super) provenance: &'a mut OpProvenance<'p>,
    pub(super) param_facts: Option<&'a FieldFacts<'a>>,
    pub(super) marks_entries: bool,
    /// Classes a test has the pass, but not [`verify`], take for lambda classes.
    pub(super) lookalikes: &'a [&'a str],
    /// A test has the shape test check the class of the comparator alone.
    pub(super) captures_untested: bool,
}

/// What the pass changed.
#[derive(Default)]
pub(super) struct Made {
    pub(super) copies: usize,
    pub(super) devirtualized: usize,
    pub(super) inlined: usize,
    /// The method that creates each composed comparator that got no copy.
    pub(super) dropped: Vec<String>,
    pub(super) captures: Captures,
}

/// A field of a lambda class: declaring class, name and descriptor.
type Field = (String, String, String);

/// What the shape tests rely on: the classes they test for and the captures they read.
#[derive(Debug, Default)]
pub(super) struct Captures {
    classes: BTreeSet<String>,
    fields: BTreeSet<Field>,
}

#[derive(Clone, PartialEq, Eq, PartialOrd, Ord)]
struct Shape {
    class: String,
    captures: BTreeMap<Field, Shape>,
}

impl Shape {
    fn depth(&self) -> usize {
        1 + self.captures.values().map(Self::depth).max().unwrap_or(0)
    }
}

fn field_key(
    metadata: &ProgramMetadata,
    owner: &str,
    name: &str,
    descriptor: &str,
) -> Option<Field> {
    let key = FieldKey::resolve(metadata, owner, name, descriptor, false)?;
    let (class, name, descriptor) = key.parts();
    Some((class.to_owned(), name.to_owned(), descriptor.to_owned()))
}

fn functions(ctx: &Context, module: ModuleOp) -> Vec<(String, FuncOp)> {
    module
        .get_body(ctx, 0)
        .deref(ctx)
        .iter(ctx)
        .filter_map(|op| Operation::get_op::<FuncOp>(op, ctx))
        .map(|func| (func.get_symbol_name(ctx).to_string(), func))
        .collect()
}

fn ops_of(ctx: &Context, func: FuncOp) -> Vec<Ptr<Operation>> {
    let mut ops = Vec::new();
    for bb in func.get_region(ctx).deref(ctx).iter(ctx) {
        ops.extend(bb.deref(ctx).iter(ctx));
    }
    ops
}

/// The descriptor of the method a call op names.
fn call_descriptor(ctx: &Context, op: Ptr<Operation>) -> Option<String> {
    if let Some(call) = Operation::get_op::<JavaInvokeStaticOp>(op, ctx) {
        Some(call.descriptor(ctx))
    } else if let Some(call) = Operation::get_op::<JavaInvokeSpecialOp>(op, ctx) {
        Some(call.descriptor(ctx))
    } else if let Some(call) = Operation::get_op::<JavaInvokeInterfaceOp>(op, ctx) {
        Some(call.descriptor(ctx))
    } else {
        Operation::get_op::<JavaInvokeVirtualOp>(op, ctx).map(|call| call.descriptor(ctx))
    }
}

fn gives_comparator(ctx: &Context, op: Ptr<Operation>) -> bool {
    call_descriptor(ctx, op).is_some_and(|d| d.ends_with(")Ljava/util/Comparator;"))
}

/// `value` behind every upcast and cast, which give the object they take.
fn object(ctx: &Context, mut value: Value) -> Value {
    loop {
        value = unwrap_upcast(ctx, value);
        match value.defining_op() {
            Some(def) if Operation::is_op::<JavaCheckCastOp>(def, ctx) => {
                value = def.deref(ctx).get_operand(0);
            }
            _ => return value,
        }
    }
}

/// The successors of the last op of `bb`, with what each is passed.
fn successors(ctx: &Context, bb: Ptr<BasicBlock>) -> Vec<(Ptr<BasicBlock>, Vec<Value>)> {
    let Some(last) = bb.deref(ctx).get_tail() else {
        return Vec::new();
    };
    let count = last.deref(ctx).get_num_successors();
    if count == 0 {
        return Vec::new();
    }
    let op = Operation::get_op_dyn(last, ctx);
    let branch =
        op_cast::<dyn BranchOpInterface>(op.as_ref()).expect("an op with successors is a branch");
    (0..count)
        .map(|i| {
            (
                last.deref(ctx).get_successor(i),
                branch.successor_operands(ctx, i),
            )
        })
        .collect()
}

/// What the reading of one function's creations needs.
struct Body {
    params: Vec<Value>,
    /// The `java.put_field`s on each object.
    stores: FxHashMap<Value, Vec<Ptr<Operation>>>,
    /// The constructor call on each object, where one is left.
    constructors: FxHashMap<Value, Ptr<Operation>>,
    /// What each block argument is passed, along each edge.
    passed: FxHashMap<Value, Vec<Value>>,
    /// The ops that use each object.
    uses: FxHashMap<Value, Vec<Ptr<Operation>>>,
}

impl Body {
    fn of(ctx: &Context, func: FuncOp) -> Self {
        let mut body = Self {
            params: func.get_entry_block(ctx).deref(ctx).arguments().collect(),
            stores: FxHashMap::default(),
            constructors: FxHashMap::default(),
            passed: FxHashMap::default(),
            uses: FxHashMap::default(),
        };
        for bb in func.get_region(ctx).deref(ctx).iter(ctx) {
            for op in bb.deref(ctx).iter(ctx) {
                let operands: Vec<Value> = op.deref(ctx).operands().collect();
                for &operand in &operands {
                    body.uses.entry(object(ctx, operand)).or_default().push(op);
                }
                if Operation::is_op::<JavaPutFieldOp>(op, ctx) {
                    let target = object(ctx, operands[0]);
                    body.stores.entry(target).or_default().push(op);
                } else if let Some(call) = Operation::get_op::<JavaInvokeSpecialOp>(op, ctx)
                    && call.name(ctx) == "<init>"
                    && let Some(&target) = operands.first()
                {
                    body.constructors.insert(object(ctx, target), op);
                }
            }
            for (successor, values) in successors(ctx, bb) {
                let params: Vec<Value> = successor.deref(ctx).arguments().collect();
                for (param, value) in params.into_iter().zip(values) {
                    body.passed.entry(param).or_default().push(value);
                }
            }
        }
        body
    }
}

/// Whether the pass takes `class` for one the compiler made.
fn is_lambda(metadata: &ProgramMetadata, lookalikes: &[&str], class: &str) -> bool {
    metadata.is_lambda_class(class) || lookalikes.contains(&class)
}

/// Reads the shapes of the comparators a program creates, following each value to what defines
/// it and into the factories and constructors it calls.
struct Reader<'a> {
    metadata: &'a ProgramMetadata,
    lookalikes: &'a [&'a str],
    singletons: &'a SingletonFields,
    funcs: &'a FxHashMap<String, FuncOp>,
    /// Captures that [`unfixed_captures`] finds can change.
    unfixed: &'a BTreeMap<Field, &'static str>,
    bodies: FxHashMap<String, Rc<Body>>,
    /// What each method returns for the shapes of its arguments.
    returns: BTreeMap<(String, Vec<Option<Shape>>), Option<Shape>>,
}

impl Reader<'_> {
    fn is_lambda(&self, class: &str) -> bool {
        is_lambda(self.metadata, self.lookalikes, class)
    }

    fn body(&mut self, ctx: &Context, sym: &str) -> Rc<Body> {
        let func = self.funcs[sym];
        Rc::clone(
            self.bodies
                .entry(sym.to_owned())
                .or_insert_with(|| Rc::new(Body::of(ctx, func))),
        )
    }

    /// The shape of `value` of function `sym`, whose parameters have `params`, looking at most
    /// `levels` creations and calls deep.
    fn shape(
        &mut self,
        ctx: &Context,
        sym: &str,
        value: Value,
        params: &[Option<Shape>],
        levels: usize,
    ) -> Option<Shape> {
        if levels == 0 {
            return None;
        }
        let body = self.body(ctx, sym);
        let mut value = object(ctx, value);
        // Through block arguments that one edge passes, as an inlined return leaves them. The
        // bound ends a cycle of blocks that nothing reaches.
        for _ in 0..MAX_SHAPE_DEPTH {
            let Some(&[only]) = body.passed.get(&value).map(Vec::as_slice) else {
                break;
            };
            value = object(ctx, only);
        }
        if let Some(index) = body.params.iter().position(|&p| p == value) {
            return params.get(index).cloned().flatten();
        }
        let def = value.defining_op()?;
        if let Some(new) = Operation::get_op::<JavaNewOp>(def, ctx) {
            let class = new.class_name(ctx);
            self.is_lambda(&class)
                .then(|| self.created(ctx, sym, value, class, params, levels))
        } else if let Some(get) = Operation::get_op::<JavaGetStaticOp>(def, ctx) {
            let class = self.singletons.class_of(ctx, self.metadata, get)?;
            self.is_lambda(class).then(|| Shape {
                class: class.to_owned(),
                captures: BTreeMap::new(),
            })
        } else {
            self.returned(ctx, sym, def, params, levels)
        }
    }

    /// The shape of the lambda `value` creates.
    fn created(
        &mut self,
        ctx: &Context,
        sym: &str,
        value: Value,
        class: String,
        params: &[Option<Shape>],
        levels: usize,
    ) -> Shape {
        let body = self.body(ctx, sym);
        let mut captures = BTreeMap::new();
        for &put in body.stores.get(&value).into_iter().flatten() {
            let stored = put.deref(ctx).get_operand(1);
            if let Some((field, shape)) = self.capture(ctx, sym, put, stored, params, levels) {
                captures.insert(field, shape);
            }
        }
        if let Some(&call) = body.constructors.get(&value)
            && let Some(init) = inline::call_target(ctx, call, self.metadata)
            && self.funcs.contains_key(&init)
        {
            let operands: Vec<Value> = call.deref(ctx).operands().collect();
            let args: Vec<Option<Shape>> = operands
                .into_iter()
                .enumerate()
                .map(|(i, v)| {
                    (i > 0)
                        .then(|| self.shape(ctx, sym, v, params, levels - 1))
                        .flatten()
                })
                .collect();
            let constructor = self.body(ctx, &init);
            let this = constructor.params.first().copied();
            for &put in this
                .and_then(|this| constructor.stores.get(&this))
                .into_iter()
                .flatten()
            {
                let stored = put.deref(ctx).get_operand(1);
                // The constructor's parameter already has the argument's shape, so the store
                // is no level of its own.
                if let Some((field, shape)) =
                    self.capture(ctx, &init, put, stored, &args, levels + 1)
                {
                    captures.insert(field, shape);
                }
            }
        }
        Shape { class, captures }
    }

    /// The field the store `put` writes and the shape it gives it, when both are known.
    fn capture(
        &mut self,
        ctx: &Context,
        sym: &str,
        put: Ptr<Operation>,
        stored: Value,
        params: &[Option<Shape>],
        levels: usize,
    ) -> Option<(Field, Shape)> {
        let op = Operation::get_op::<JavaPutFieldOp>(put, ctx)?;
        let field = field_key(
            self.metadata,
            &op.owner(ctx),
            &op.name(ctx),
            &op.descriptor(ctx),
        )?;
        if !self.is_lambda(&field.0) || self.unfixed.contains_key(&field) {
            return None;
        }
        let shape = self.shape(ctx, sym, stored, params, levels - 1)?;
        Some((field, shape))
    }

    /// The shape every return of the method the call `op` selects gives.
    fn returned(
        &mut self,
        ctx: &Context,
        sym: &str,
        op: Ptr<Operation>,
        params: &[Option<Shape>],
        levels: usize,
    ) -> Option<Shape> {
        if !gives_comparator(ctx, op) {
            return None;
        }
        let operands: Vec<Value> = op.deref(ctx).operands().collect();
        let args: Vec<Option<Shape>> = operands
            .into_iter()
            .map(|v| self.shape(ctx, sym, v, params, levels - 1))
            .collect();
        let callee = if inline::is_direct_call(ctx, op) {
            inline::call_target(ctx, op, self.metadata)?
        } else {
            let receiver = args.first()?.as_ref()?;
            cha::target_for_class(ctx, op, &receiver.class, self.metadata)?
        };
        let &func = self.funcs.get(&callee)?;
        let key = (callee, args);
        if let Some(known) = self.returns.get(&key) {
            return known.clone();
        }
        self.returns.insert(key.clone(), None);
        let mut returned: Option<Option<Shape>> = None;
        for op in ops_of(ctx, func) {
            if !Operation::is_op::<JavaReturnOp>(op, ctx) || op.deref(ctx).get_num_operands() != 1 {
                continue;
            }
            let value = op.deref(ctx).get_operand(0);
            let shape = self.shape(ctx, &key.0, value, &key.1, levels - 1);
            returned = Some(match returned {
                None => shape,
                Some(before) => before.filter(|before| Some(before) == shape.as_ref()),
            });
        }
        let returned = returned.flatten();
        self.returns.insert(key, returned.clone());
        returned
    }

    fn is_comparator_lambda(&self, class: &str) -> bool {
        self.is_lambda(class) && self.metadata.is_subtype(class, "java/util/Comparator")
    }

    /// Whether `value` of function `sym` goes anywhere but into another comparator.
    fn is_kept(&mut self, ctx: &Context, sym: &str, value: Value, seen: &mut Vec<Value>) -> bool {
        if seen.contains(&value) {
            return false;
        }
        seen.push(value);
        let body = self.body(ctx, sym);
        body.uses.get(&value).into_iter().flatten().any(|&op| {
            if !inline::counts_as_work(ctx, op, true)
                || Operation::is_op::<JavaCheckExceptionOp>(op, ctx)
                // What these give is the object itself, whose uses are listed under it.
                || Operation::is_op::<JavaUpcastOp>(op, ctx)
                || Operation::is_op::<JavaCheckCastOp>(op, ctx)
            {
                return false;
            }
            if op.deref(ctx).get_num_successors() > 0 {
                let bb = op
                    .deref(ctx)
                    .get_parent_block()
                    .expect("a use is in a block");
                return successors(ctx, bb).into_iter().any(|(successor, values)| {
                    let params: Vec<Value> = successor.deref(ctx).arguments().collect();
                    params
                        .into_iter()
                        .zip(values)
                        .filter(|&(_, v)| object(ctx, v) == value)
                        .any(|(param, _)| self.is_kept(ctx, sym, param, seen))
                });
            }
            if Operation::is_op::<JavaPutFieldOp>(op, ctx) {
                let target = object(ctx, op.deref(ctx).get_operand(0));
                let into_comparator = target
                    .defining_op()
                    .and_then(|def| Operation::get_op::<JavaNewOp>(def, ctx))
                    .is_some_and(|new| self.is_comparator_lambda(&new.class_name(ctx)));
                return target != value && !into_comparator;
            }
            if let Some(call) = Operation::get_op::<JavaInvokeSpecialOp>(op, ctx)
                && call.name(ctx) == "<init>"
                && self.is_comparator_lambda(&call.owner(ctx))
            {
                return false;
            }
            !gives_comparator(ctx, op)
        })
    }
}

/// Whether a path from after one of `from`, or from the head of one of `blocks`, comes to one
/// of `to` without running `stop` on the way. Each block is scanned from its head once.
fn reaches(
    ctx: &Context,
    from: &[Ptr<Operation>],
    to: &[Ptr<Operation>],
    stop: Option<Ptr<Operation>>,
) -> bool {
    let mut pending: Vec<Ptr<BasicBlock>> = Vec::new();
    let mut seen: FxHashSet<Ptr<BasicBlock>> = FxHashSet::default();
    let scan = |mut next: Option<Ptr<Operation>>,
                bb: Ptr<BasicBlock>,
                pending: &mut Vec<Ptr<BasicBlock>>| {
        while let Some(op) = next {
            if to.contains(&op) {
                return true;
            }
            if Some(op) == stop {
                return false;
            }
            next = op.deref(ctx).get_next();
        }
        pending.extend(
            successors(ctx, bb)
                .into_iter()
                .map(|(successor, _)| successor),
        );
        false
    };
    for &op in from {
        let bb = op
            .deref(ctx)
            .get_parent_block()
            .expect("an op is in a block");
        if scan(op.deref(ctx).get_next(), bb, &mut pending) {
            return true;
        }
    }
    while let Some(bb) = pending.pop() {
        if seen.insert(bb) && scan(bb.deref(ctx).get_head(), bb, &mut pending) {
            return true;
        }
    }
    false
}

/// An op that writes captures of a lambda object: a store of one, or a constructor call, which
/// writes them all.
struct Write {
    op: Ptr<Operation>,
    fields: Vec<Field>,
}

/// The ops that let something see `object` of `body`, or the object under the names that
/// branches give it.
fn sightings(ctx: &Context, body: &Body, object_value: Value) -> Vec<Ptr<Operation>> {
    let mut names = vec![object_value];
    let mut seen = Vec::new();
    let mut next = 0;
    // Each turn takes one name, and a function has finitely many values.
    while next < names.len() {
        let name = names[next];
        next += 1;
        for &op in body.uses.get(&name).into_iter().flatten() {
            if op.deref(ctx).get_num_successors() > 0 {
                let bb = op
                    .deref(ctx)
                    .get_parent_block()
                    .expect("a use is in a block");
                for (successor, values) in successors(ctx, bb) {
                    let params: Vec<Value> = successor.deref(ctx).arguments().collect();
                    for (param, value) in params.into_iter().zip(values) {
                        if object(ctx, value) == name && !names.contains(&param) {
                            names.push(param);
                        }
                    }
                }
                continue;
            }
            let receives = object(ctx, op.deref(ctx).get_operand(0)) == name;
            let initializes = receives
                && (Operation::is_op::<JavaPutFieldOp>(op, ctx)
                    && object(ctx, op.deref(ctx).get_operand(1)) != name
                    || Operation::get_op::<JavaInvokeSpecialOp>(op, ctx)
                        .is_some_and(|call| call.name(ctx) == "<init>"));
            let harmless = initializes
                || !inline::counts_as_work(ctx, op, true)
                || Operation::is_op::<JavaNullCheckOp>(op, ctx)
                // What these give is the object itself, whose uses are listed under it.
                || Operation::is_op::<JavaUpcastOp>(op, ctx)
                || Operation::is_op::<JavaCheckCastOp>(op, ctx);
            if !harmless {
                seen.push(op);
            }
        }
    }
    seen
}

const STORED_AGAIN: &str = "is stored more than once";
const STORED_LATE: &str = "is stored after its object can be seen";

/// Why the `writes` of one object of `body`, created by `value`'s definition or else received
/// as `this`, leave a capture that can be seen to change.
fn late_writes(
    ctx: &Context,
    func: FuncOp,
    body: &Body,
    value: Value,
    writes: &[Write],
) -> Vec<(Field, &'static str)> {
    let created = value.defining_op();
    let sightings = sightings(ctx, body, value);
    if let Some(found) = straight_writes(ctx, func, created, &sightings, writes) {
        return found;
    }
    let mut found = Vec::new();
    for write in writes {
        for field in &write.fields {
            let same: Vec<Ptr<Operation>> = writes
                .iter()
                .filter(|other| other.fields.contains(field))
                .map(|other| other.op)
                .collect();
            if reaches(ctx, &[write.op], &same, created) {
                found.push((field.clone(), STORED_AGAIN));
            }
        }
    }
    let ops: Vec<Ptr<Operation>> = writes.iter().map(|w| w.op).collect();
    if reaches(ctx, &sightings, &ops, created) {
        for write in writes {
            found.extend(write.fields.iter().map(|f| (f.clone(), STORED_LATE)));
        }
    }
    found
}

/// [`late_writes`] where every write follows the object's creation in its block, as a
/// constructor and an inlined one leave them. Every path to such a write passes the creation,
/// so the block alone decides, and a method that creates many objects stays linear. `None`
/// for any other layout.
fn straight_writes(
    ctx: &Context,
    func: FuncOp,
    created: Option<Ptr<Operation>>,
    sightings: &[Ptr<Operation>],
    writes: &[Write],
) -> Option<Vec<(Field, &'static str)>> {
    let mut next = match created {
        Some(def) => def.deref(ctx).get_next(),
        None => func.get_entry_block(ctx).deref(ctx).get_head(),
    };
    let sightings: FxHashSet<Ptr<Operation>> = sightings.iter().copied().collect();
    let by_op: FxHashMap<Ptr<Operation>, &Write> = writes.iter().map(|w| (w.op, w)).collect();
    let mut left = by_op.len();
    let mut seen = false;
    let mut written: BTreeSet<&Field> = BTreeSet::new();
    let mut found = Vec::new();
    while left > 0 {
        let op = next?;
        if let Some(write) = by_op.get(&op) {
            left -= 1;
            for field in &write.fields {
                if seen {
                    found.push((field.clone(), STORED_LATE));
                }
                if !written.insert(field) {
                    found.push((field.clone(), STORED_AGAIN));
                }
            }
        }
        seen |= sightings.contains(&op);
        next = op.deref(ctx).get_next();
    }
    Some(found)
}

/// The captures of lambda classes that can be seen to change, each with why. A capture is fixed
/// when every write of it is on an object its function has just created, or on `this` in the
/// class's constructor, happens once, and comes before anything else can see the object.
fn unfixed_captures(
    ctx: &Context,
    funcs: &[(String, FuncOp)],
    metadata: &ProgramMetadata,
) -> BTreeMap<Field, &'static str> {
    let mut unfixed = BTreeMap::new();
    for (sym, func) in funcs {
        let entry = func.get_entry_block(ctx);
        let this =
            (entry.deref(ctx).get_num_arguments() > 0).then(|| entry.deref(ctx).get_argument(0));
        let created_as = |ctx: &Context, value: Value, class: &str| {
            value
                .defining_op()
                .and_then(|def| Operation::get_op::<JavaNewOp>(def, ctx))
                .is_some_and(|new| new.class_name(ctx) == class)
        };
        // In the order of their first writes, so that the reason given is the same each time.
        let mut objects: Vec<(Value, Vec<Write>)> = Vec::new();
        let mut index: FxHashMap<Value, usize> = FxHashMap::default();
        let mut record = |value: Value, write: Write| {
            let at = *index.entry(value).or_insert_with(|| {
                objects.push((value, Vec::new()));
                objects.len() - 1
            });
            objects[at].1.push(write);
        };
        for op in ops_of(ctx, *func) {
            if let Some(put) = Operation::get_op::<JavaPutFieldOp>(op, ctx) {
                let owner = put.owner(ctx);
                let Some(field) = field_key(metadata, &owner, &put.name(ctx), &put.descriptor(ctx))
                else {
                    continue;
                };
                if !metadata.is_lambda_class(&field.0) {
                    continue;
                }
                let target = object(ctx, op.deref(ctx).get_operand(0));
                let constructs = this == Some(target)
                    && metadata.get(&field.0).is_some_and(|class| {
                        class
                            .methods
                            .iter()
                            .any(|m| m.name == "<init>" && m.symbol == *sym)
                    });
                if constructs || created_as(ctx, target, &field.0) {
                    record(
                        target,
                        Write {
                            op,
                            fields: vec![field],
                        },
                    );
                } else {
                    unfixed.insert(field, "is stored outside its constructor");
                }
            } else if let Some(call) = Operation::get_op::<JavaInvokeSpecialOp>(op, ctx)
                && call.name(ctx) == "<init>"
                && metadata.is_lambda_class(&call.owner(ctx))
            {
                let owner = call.owner(ctx);
                let fields: Vec<Field> = metadata
                    .get(&owner)
                    .into_iter()
                    .flat_map(|class| &class.instance_fields)
                    .map(|f| (owner.clone(), f.name.clone(), f.descriptor.clone()))
                    .collect();
                let target = object(ctx, op.deref(ctx).get_operand(0));
                if created_as(ctx, target, &owner) {
                    record(target, Write { op, fields });
                } else {
                    for field in fields {
                        unfixed.insert(field, "is constructed again");
                    }
                }
            }
        }
        if objects.is_empty() {
            continue;
        }
        let body = Body::of(ctx, *func);
        for (value, writes) in objects {
            unfixed.extend(late_writes(ctx, *func, &body, value, &writes));
        }
    }
    unfixed
}

/// Checks what the copies rely on. Each class a shape test names is one the compiler made, is
/// final and has no subclass, so that the test says which methods an object runs. Each capture
/// a test reads is fixed, so that the object it read is the one the capture holds for good.
pub(super) fn verify(
    ctx: &Context,
    module: ModuleOp,
    metadata: &ProgramMetadata,
    captures: &Captures,
) -> Result<(), CompilerError> {
    if captures.classes.is_empty() {
        return Ok(());
    }
    verify_calls(ctx, module)?;
    let fail = |message: String| Err(CompilerError::Verification(message));
    for class in &captures.classes {
        if !metadata.is_lambda_class(class) {
            return fail(format!(
                "a shape test names `{class}`, which the compiler did not make"
            ));
        }
        if !metadata.get(class).is_some_and(|info| info.is_final) {
            return fail(format!("a shape test names `{class}`, which is not final"));
        }
        if metadata
            .classes
            .iter()
            .any(|info| info.super_name.as_ref() == Some(class))
        {
            return fail(format!(
                "a shape test names `{class}`, which has a subclass"
            ));
        }
    }
    let unfixed = unfixed_captures(ctx, &functions(ctx, module), metadata);
    for field in &captures.fields {
        if let Some(why) = unfixed.get(field) {
            let (class, name, _) = field;
            return fail(format!("a shape test reads `{class}.{name}`, which {why}"));
        }
    }
    Ok(())
}

/// Checks that each call that names another function passes what it takes.
fn verify_calls(ctx: &Context, module: ModuleOp) -> Result<(), CompilerError> {
    let funcs: FxHashMap<String, FuncOp> = functions(ctx, module).into_iter().collect();
    let mut broken = BTreeSet::new();
    for (sym, func) in &funcs {
        for op in ops_of(ctx, *func) {
            let Some(copy) = inline::call_copy(ctx, op) else {
                continue;
            };
            let fits = funcs.get(&copy).is_some_and(|target| {
                let entry = target.get_entry_block(ctx).deref(ctx);
                entry.get_num_arguments() == op.deref(ctx).get_num_operands()
            });
            if !fits {
                broken.insert(format!(
                    "`{sym}` calls `{copy}`, which does not take its call"
                ));
            }
        }
    }
    match broken.into_iter().next() {
        None => Ok(()),
        Some(message) => Err(CompilerError::Verification(message)),
    }
}

/// The composed comparators the program's own methods create and keep, each with the method
/// that creates it. What the library creates for the program is read from the program's calls;
/// read inside the library, its captures are its parameters and the shape is half known.
fn candidates(
    ctx: &Context,
    funcs: &[(String, FuncOp)],
    reader: &mut Reader<'_>,
    func_methods: &FxHashMap<String, MethodId>,
) -> Vec<(Shape, String)> {
    let mut found: Vec<(Shape, String)> = Vec::new();
    let mut known: BTreeSet<Shape> = BTreeSet::new();
    let program = funcs
        .iter()
        .filter(|(sym, _)| !is_library_class(&func_methods[sym].class));
    for (sym, func) in program {
        for op in ops_of(ctx, *func) {
            let creates = Operation::get_op::<JavaNewOp>(op, ctx)
                .is_some_and(|new| reader.is_lambda(&new.class_name(ctx)))
                || gives_comparator(ctx, op);
            if !creates || op.deref(ctx).get_num_results() != 1 {
                continue;
            }
            let value = op.deref(ctx).get_result(0);
            // One level more than a shape may have, so that a deeper one is seen as such.
            let Some(shape) = reader.shape(ctx, sym, value, &[], MAX_SHAPE_DEPTH + 1) else {
                continue;
            };
            let composed = !shape.captures.is_empty() && reader.is_comparator_lambda(&shape.class);
            if composed
                && !known.contains(&shape)
                && reader.is_kept(ctx, sym, value, &mut Vec::new())
            {
                known.insert(shape.clone());
                let method = &func_methods[sym];
                found.push((shape, format!("{}.{}", method.class, method.name)));
            }
        }
    }
    found
}

/// One object a shape test reads: the capture `field` of the object `from`, where 0 is the
/// comparator and `n + 1` the object of read `n`.
struct Read<'s> {
    from: usize,
    field: &'s Field,
    class: &'s str,
}

/// The objects of `shape` below the comparator, each after the one that holds it.
fn reads(shape: &Shape) -> Vec<Read<'_>> {
    let mut reads = Vec::new();
    let mut pending = vec![(0, shape)];
    let mut next = 0;
    while next < pending.len() {
        let (from, holder) = pending[next];
        next += 1;
        for (field, held) in &holder.captures {
            reads.push(Read {
                from,
                field,
                class: &held.class,
            });
            pending.push((reads.len(), held));
        }
    }
    reads
}

/// A shape as the test sees it: its copy, and its class checks in the order of the copy's
/// parameters, the comparator's first and then each of [`reads`].
struct Candidate<'s> {
    checks: Vec<(Option<(usize, &'s Field)>, &'s str)>,
    copy: &'s str,
}

/// What every branch of a shape test shares.
struct Test<'t> {
    engine: &'t str,
    params: Vec<Value>,
    region: Ptr<Region>,
    mismatch: Ptr<BasicBlock>,
}

/// The declared type of a capture.
fn field_type(ctx: &mut Context, (_, _, descriptor): &Field) -> TypeHandle {
    let class = descriptor
        .strip_prefix('L')
        .and_then(|d| d.strip_suffix(';'))
        .expect("a capture with a shape has a class type");
    JavaRefType::get(ctx, class.to_owned()).into()
}

/// The engine stores to the local that holds its comparator only to replace a null one. A
/// copy's comparator is never null, so this leaves the parameter wherever the local was read.
fn settle_comparator(ctx: &mut Context, func: FuncOp, provenance: &mut OpProvenance<'_>) {
    let param = func.get_entry_block(ctx).deref(ctx).get_argument(1);
    let Some(slot) = ops_of(ctx, func).into_iter().find_map(|op| {
        let store = Operation::get_op::<JavaLocalStoreOp>(op, ctx)?;
        (object(ctx, op.deref(ctx).get_operand(0)) == param).then(|| store.slot(ctx))
    }) else {
        return;
    };
    let is_comparator = |ctx: &Context, value: Value| {
        let value = object(ctx, value);
        value == param
            || value
                .defining_op()
                .and_then(|def| Operation::get_op::<JavaLocalLoadOp>(def, ctx))
                .is_some_and(|load| load.slot(ctx) == slot)
    };
    let is_null = |ctx: &Context, value: Value| {
        object(ctx, value)
            .defining_op()
            .is_some_and(|def| Operation::is_op::<JavaConstNullOp>(def, ctx))
    };
    for op in ops_of(ctx, func) {
        if !Operation::is_op::<JavaCondBrOp>(op, ctx) {
            continue;
        }
        let condition = op.deref(ctx).get_operand(0);
        let Some(def) = condition.defining_op() else {
            continue;
        };
        let taken = if let Some(constant) = Operation::get_op::<JavaConstIntOp>(def, ctx) {
            constant.value(ctx) != 0
        } else if let Some(compare) = Operation::get_op::<JavaRefCmpOp>(def, ctx) {
            let (a, b) = {
                let def = def.deref(ctx);
                (def.get_operand(0), def.get_operand(1))
            };
            if !(is_null(ctx, a) && is_comparator(ctx, b)
                || is_null(ctx, b) && is_comparator(ctx, a))
            {
                continue;
            }
            compare.pred(ctx).as_str() == "ne"
        } else {
            continue;
        };
        let index = usize::from(!taken);
        let target = op.deref(ctx).get_successor(index);
        let bb = op
            .deref(ctx)
            .get_parent_block()
            .expect("a branch is in a block");
        let passed = successors(ctx, bb).swap_remove(index).1;
        let br = JavaBrOp::new(ctx, target, passed).get_operation();
        br.insert_before(ctx, op);
        provenance.replace(op, br);
        Operation::erase(op, ctx);
    }
    erase_unreachable_blocks(ctx, func);
    let mut loads = Vec::new();
    for op in ops_of(ctx, func) {
        if let Some(store) = Operation::get_op::<JavaLocalStoreOp>(op, ctx)
            && store.slot(ctx) == slot
        {
            assert!(
                object(ctx, op.deref(ctx).get_operand(0)) == param,
                "the sort engine stores another comparator only in place of a null one"
            );
            Operation::erase(op, ctx);
        } else if let Some(load) = Operation::get_op::<JavaLocalLoadOp>(op, ctx)
            && load.slot(ctx) == slot
        {
            loads.push(op);
        }
    }
    for load in loads {
        let result = load.deref(ctx).get_result(0);
        let ty = result.get_type(ctx);
        let replacement = if param.get_type(ctx) == ty {
            param
        } else {
            let upcast = JavaUpcastOp::new(ctx, param, ty);
            upcast.get_operation().insert_before(ctx, load);
            provenance.replace(load, upcast.get_operation());
            upcast.get_result(ctx)
        };
        result.replace_all_uses_with(ctx, &replacement);
        Operation::erase(load, ctx);
    }
}

struct Pass<'a, 'p> {
    input: Shapes<'a, 'p>,
    module: ModuleOp,
    funcs: FxHashMap<String, FuncOp>,
    defined: FxHashSet<String>,
    made: Made,
}

impl Pass<'_, '_> {
    /// The copy of the engine for `shape`, which takes the objects of `reads` after the
    /// engine's parameters.
    fn copy(
        &mut self,
        ctx: &mut Context,
        engine: &str,
        number: usize,
        shape: &Shape,
        reads: &[Read<'_>],
    ) -> String {
        let name = format!("{engine}__shape{number}");
        let types: Vec<TypeHandle> = reads.iter().map(|r| field_type(ctx, r.field)).collect();
        let original = self.funcs[engine];
        let copy = inline::copy_func(
            ctx,
            self.module,
            original,
            &name,
            &types,
            self.input.provenance,
        );
        settle_comparator(ctx, copy, self.input.provenance);

        // Each value that is one of the objects the test has checked.
        let args: Vec<Value> = copy.get_entry_block(ctx).deref(ctx).arguments().collect();
        let engine_params = args.len() - reads.len();
        let classes: Vec<&str> = std::iter::once(shape.class.as_str())
            .chain(reads.iter().map(|r| r.class))
            .collect();
        let mut checked: FxHashMap<Value, usize> = FxHashMap::default();
        checked.insert(args[1], 0);
        for (i, &arg) in args[engine_params..].iter().enumerate() {
            checked.insert(arg, i + 1);
        }
        let traps = self.input.param_facts.is_some();
        let mut done: FxHashSet<Ptr<Operation>> = FxHashSet::default();
        // Each turn takes one op for good, and `MAX_COPY_OPS` bounds what inlining adds.
        'ops: loop {
            for op in ops_of(ctx, copy) {
                if done.contains(&op) || op.deref(ctx).get_num_operands() == 0 {
                    continue;
                }
                let first = object(ctx, op.deref(ctx).get_operand(0));
                if let Some(&node) = checked.get(&first) {
                    if let Some(get) = Operation::get_op::<JavaGetFieldOp>(op, ctx) {
                        let field = field_key(
                            self.input.metadata,
                            &get.owner(ctx),
                            &get.name(ctx),
                            &get.descriptor(ctx),
                        );
                        let held = reads
                            .iter()
                            .position(|r| r.from == node && Some(r.field) == field.as_ref());
                        if let Some(held) = held {
                            let value = args[engine_params + held];
                            let result = op.deref(ctx).get_result(0);
                            if traps {
                                // Reads the capture again, where the copy uses what the test
                                // read of it.
                                let location = CheckedLocation::Field {
                                    owner: get.owner(ctx),
                                    name: get.name(ctx),
                                    descriptor: get.descriptor(ctx),
                                };
                                let holder = op.deref(ctx).get_operand(0);
                                let check =
                                    JavaLoadCheckOp::new(ctx, location, vec![value, holder])
                                        .get_operation();
                                check.insert_before(ctx, op);
                                self.input.provenance.replace(op, check);
                            }
                            result.replace_all_uses_with(ctx, &value);
                            Operation::erase(op, ctx);
                            continue 'ops;
                        }
                        continue;
                    }
                    if Operation::is_op::<JavaInvokeVirtualOp>(op, ctx)
                        || Operation::is_op::<JavaInvokeInterfaceOp>(op, ctx)
                    {
                        if cha::devirtualize_for_class(
                            ctx,
                            op,
                            classes[node],
                            true,
                            self.input.metadata,
                            &self.defined,
                            self.input.provenance,
                        )
                        .is_some()
                        {
                            self.made.devirtualized += 1;
                            continue 'ops;
                        }
                        continue;
                    }
                }
                if inline::is_direct_call(ctx, op)
                    && op
                        .deref(ctx)
                        .operands()
                        .any(|v| checked.contains_key(&object(ctx, v)))
                {
                    done.insert(op);
                    if self.inline(ctx, copy, op) {
                        continue 'ops;
                    }
                }
            }
            break;
        }
        local_promote::promote_locals_in_func(ctx, copy, self.input.metadata);
        self.funcs.insert(name.clone(), copy);
        self.made.copies += 1;
        name
    }

    /// Inlines the direct call `op` of `func`, if its callee can be copied and fits.
    fn inline(&mut self, ctx: &mut Context, func: FuncOp, op: Ptr<Operation>) -> bool {
        let traps = self.input.param_facts.is_some();
        let Some(callee) = inline::call_target(ctx, op, self.input.metadata) else {
            return false;
        };
        let Some(&body) = self.funcs.get(&callee) else {
            return false;
        };
        let slot = locals_end(ctx, func);
        if body == func
            || inline::is_in_try(ctx, op)
            || inline::is_never_inlined_call(ctx, op, self.input.metadata)
            || inline::never_inlined(ctx, &callee, body, self.input.metadata).is_some()
            || inline::count_func_ops(ctx, func, traps) + inline::count_func_ops(ctx, body, traps)
                > MAX_COPY_OPS
            || slot + locals_end(ctx, body) > usize::from(u16::MAX)
        {
            return false;
        }
        let bb = op
            .deref(ctx)
            .get_parent_block()
            .expect("a call is in a block");
        inline::inline_call_site(
            ctx,
            func,
            bb,
            op,
            body,
            &callee,
            u16::try_from(slot).expect("checked against the slot limit"),
            self.input.provenance,
            self.input.param_facts,
            self.input.marks_entries,
            None,
        );
        self.made.inlined += 1;
        true
    }

    /// The function every call of the engine goes to: it tests the comparator against each
    /// shape, and calls that shape's copy or else the engine. It has no frame of its own.
    fn test(&mut self, ctx: &mut Context, engine: &str, copies: &[(Shape, String)]) -> String {
        let name = format!("{engine}__shapes");
        let original = self.funcs[engine];
        let ty = TypedHandle::<FunctionType>::from_handle(original.get_type(ctx), ctx)
            .expect("a function has a function type");
        let func = FuncOp::new(
            ctx,
            name.as_str()
                .try_into()
                .expect("a symbol with a suffix is a symbol"),
            ty,
        );
        set_copy_of(ctx, func, engine);
        let method = self.input.provenance.func_methods[engine].clone();
        self.input
            .provenance
            .func_methods
            .insert(name.clone(), method);
        self.input
            .provenance
            .frames
            .synthesized
            .insert(name.clone());

        let entry = func.get_entry_block(ctx);
        let region = func.get_region(ctx);
        let mismatch = BasicBlock::new(ctx, None, vec![]);
        mismatch.insert_at_back(region, ctx);
        let test = Test {
            engine,
            params: entry.deref(ctx).arguments().collect(),
            region,
            mismatch,
        };
        let candidates: Vec<Candidate<'_>> = copies
            .iter()
            .map(|(shape, copy)| Candidate {
                checks: std::iter::once((None, shape.class.as_str()))
                    .chain(
                        reads(shape)
                            .into_iter()
                            .map(|r| (Some((r.from, r.field)), r.class)),
                    )
                    .collect(),
                copy,
            })
            .collect();
        let candidates: Vec<&Candidate<'_>> = candidates.iter().collect();
        self.branch(ctx, &test, entry, &candidates, &[]);
        self.call(ctx, mismatch, engine, None, test.params.clone());
        self.module.append_operation(ctx, func.get_operation(), 0);
        self.funcs.insert(name.clone(), func);
        name
    }

    /// Ends `block` with the rest of the test for `candidates`, which agree on the checks that
    /// gave `values`. A capture is read once for all the candidates that have come the same
    /// way, however they differ below it.
    fn branch(
        &mut self,
        ctx: &mut Context,
        test: &Test<'_>,
        mut block: Ptr<BasicBlock>,
        candidates: &[&Candidate<'_>],
        values: &[Value],
    ) {
        let depth = values.len();
        // One with no check left holds, and is taken once those that ask for more have failed.
        let (holds, mut open): (Vec<&Candidate<'_>>, Vec<&Candidate<'_>>) =
            candidates.iter().partition(|c| c.checks.len() == depth);
        while let Some(first) = open.first() {
            let key = first.checks[depth].0;
            let (mut group, others): (Vec<&Candidate<'_>>, Vec<&Candidate<'_>>) =
                open.iter().partition(|c| c.checks[depth].0 == key);
            open = others;
            let next = if open.is_empty() && holds.is_empty() {
                test.mismatch
            } else {
                let next = BasicBlock::new(ctx, None, vec![]);
                next.insert_at_back(test.region, ctx);
                next
            };
            let value = match key {
                None => test.params[1],
                Some((from, field)) => {
                    let cast = JavaCheckCastOp::new(ctx, values[from], group[0].checks[from].1);
                    cast.get_operation().insert_at_back(block, ctx);
                    let holder = cast.get_operation().deref(ctx).get_result(0);
                    let (owner, name, descriptor) = field.clone();
                    let ty = field_type(ctx, field);
                    let get = JavaGetFieldOp::new(ctx, holder, owner, name, descriptor, ty);
                    get.set_nonnull(ctx, true);
                    get.get_operation().insert_at_back(block, ctx);
                    self.made.captures.fields.insert(field.clone());
                    get.get_operation().deref(ctx).get_result(0)
                }
            };
            let mut values = values.to_vec();
            values.push(value);
            while let Some(first) = group.first() {
                let class = first.checks[depth].1;
                let (same, others): (Vec<&Candidate<'_>>, Vec<&Candidate<'_>>) =
                    group.iter().partition(|c| c.checks[depth].1 == class);
                group = others;
                let other = if group.is_empty() {
                    next
                } else {
                    let other = BasicBlock::new(ctx, None, vec![]);
                    other.insert_at_back(test.region, ctx);
                    other
                };
                self.made.captures.classes.insert(class.to_owned());
                let tested = depth == 0 || !self.input.captures_untested;
                let matched = require(ctx, block, other, value, class, tested);
                self.branch(ctx, test, matched, &same, &values);
                block = other;
            }
        }
        if let Some(candidate) = holds.first() {
            let mut args = test.params.clone();
            args.extend_from_slice(&values[1..]);
            self.call(
                ctx,
                block,
                test.engine,
                Some(candidate.copy.to_owned()),
                args,
            );
        }
    }

    /// Ends `block` with a call of the engine, or of its copy `copy`, and a return.
    fn call(
        &mut self,
        ctx: &mut Context,
        block: Ptr<BasicBlock>,
        engine: &str,
        copy: Option<String>,
        args: Vec<Value>,
    ) {
        let method = &self.input.provenance.func_methods[engine];
        let call = JavaInvokeStaticOp::new(
            ctx,
            method.class.clone(),
            method.name.clone(),
            method.descriptor.clone(),
            args,
            None,
        );
        if let Some(copy) = copy {
            call.set_copy(ctx, copy);
        }
        call.get_operation().insert_at_back(block, ctx);
        JavaReturnOp::new(ctx, None)
            .get_operation()
            .insert_at_back(block, ctx);
    }
}

/// Ends `block` with a branch to `mismatch` unless `value` is an object of the lambda class
/// `class`, which has no subclass, and returns the block it goes on in. Not `tested`, the
/// branch always goes on, as a test's wrong pass would.
fn require(
    ctx: &mut Context,
    block: Ptr<BasicBlock>,
    mismatch: Ptr<BasicBlock>,
    value: Value,
    class: &str,
    tested: bool,
) -> Ptr<BasicBlock> {
    let is = if tested {
        JavaInstanceOfOp::new(ctx, value, class).get_operation()
    } else {
        JavaConstIntOp::new(ctx, 1).get_operation()
    };
    is.insert_at_back(block, ctx);
    let holds = BasicBlock::new(ctx, None, vec![]);
    holds.insert_after(ctx, block);
    let condition = is.deref(ctx).get_result(0);
    JavaCondBrOp::new(ctx, condition, holds, vec![], mismatch, vec![])
        .get_operation()
        .insert_at_back(block, ctx);
    holds
}

/// Runs the pass. A program that sorts by no comparator, or creates no composed one, is left as
/// it is.
pub(super) fn run(ctx: &mut Context, module: ModuleOp, input: Shapes<'_, '_>) -> Made {
    let engine = mangle_method_symbol(
        "java/util/Arrays",
        "sort",
        "([Ljava/lang/Object;Ljava/util/Comparator;)V",
    );
    let funcs = functions(ctx, module);
    let by_symbol: FxHashMap<String, FuncOp> = funcs.iter().cloned().collect();
    let Some(&body) = by_symbol.get(&engine) else {
        return Made::default();
    };
    if !inline::can_copy(ctx, body) {
        return Made::default();
    }
    let mut calls = Vec::new();
    // Whether anything creates a comparator that holds a capture. Without one there is no shape
    // to look for.
    let mut composes = false;
    for &(_, func) in &funcs {
        for op in ops_of(ctx, func) {
            if Operation::is_op::<JavaInvokeStaticOp>(op, ctx) {
                if inline::call_target(ctx, op, input.metadata).as_deref() == Some(engine.as_str())
                {
                    calls.push(op);
                }
            } else if !composes && let Some(new) = Operation::get_op::<JavaNewOp>(op, ctx) {
                let class = new.class_name(ctx);
                composes = is_lambda(input.metadata, input.lookalikes, &class)
                    && input.metadata.is_subtype(&class, "java/util/Comparator")
                    && input
                        .metadata
                        .get(&class)
                        .is_some_and(|info| !info.instance_fields.is_empty());
            }
        }
    }
    if calls.is_empty() || !composes {
        return Made::default();
    }
    let unfixed = unfixed_captures(ctx, &funcs, input.metadata);
    let mut reader = Reader {
        metadata: input.metadata,
        lookalikes: input.lookalikes,
        singletons: input.singletons,
        funcs: &by_symbol,
        unfixed: &unfixed,
        bodies: FxHashMap::default(),
        returns: BTreeMap::new(),
    };
    let found = candidates(ctx, &funcs, &mut reader, input.provenance.func_methods);
    let mut made = Made::default();
    let mut kept = Vec::new();
    for (shape, creator) in found {
        if kept.len() < MAX_COPIES_PER_METHOD && shape.depth() <= MAX_SHAPE_DEPTH {
            kept.push(shape);
        } else {
            made.dropped.push(creator);
        }
    }
    if kept.is_empty() {
        return made;
    }
    let mut pass = Pass {
        module,
        defined: funcs.iter().map(|(sym, _)| sym.clone()).collect(),
        funcs: by_symbol,
        input,
        made,
    };
    let copies: Vec<(Shape, String)> = kept
        .into_iter()
        .enumerate()
        .map(|(number, shape)| {
            let name = pass.copy(ctx, &engine, number, &shape, &reads(&shape));
            (shape, name)
        })
        .collect();
    let test = pass.test(ctx, &engine, &copies);
    for call in calls {
        Operation::get_op::<JavaInvokeStaticOp>(call, ctx)
            .expect("a static call was collected")
            .set_copy(ctx, test.clone());
    }
    pass.made
}

#[cfg(test)]
mod tests {
    use super::*;
    use brolga_frontend::{
        BytecodeSite, ClassInfo, ClassOrigin, DeclaredNames, descriptor::MethodSignature,
        hierarchy::build_program_metadata, indy::SynthesizedLambda,
    };
    use pliron::op::verify_op;
    use ristretto_classfile::ReferenceKind;

    const LAMBDA: &str = "Main$$Lambda$0";
    const HELD: &str = "Ljava/lang/Object;";

    /// A program with one class the compiler made, which captures one object.
    fn metadata() -> ProgramMetadata {
        let signature = MethodSignature {
            params: Vec::new(),
            return_type: None,
        };
        let held = brolga_frontend::descriptor::parse_field_descriptor(HELD).unwrap();
        let lambda = SynthesizedLambda {
            class_name: LAMBDA.to_owned(),
            host_method: MethodId {
                class: "Main".to_owned(),
                name: "main".to_owned(),
                descriptor: "()V".to_owned(),
            },
            site: BytecodeSite {
                bytecode_offset: 0,
                line: None,
            },
            functional_interface: "java/lang/Runnable".to_owned(),
            marker_interfaces: Vec::new(),
            sam_name: "run".to_owned(),
            sam_descriptor: "()V".to_owned(),
            sam_sig: signature.clone(),
            bridges: Vec::new(),
            instantiated_sig: signature.clone(),
            captured_types: vec![(HELD.to_owned(), held)],
            init_descriptor: format!("({HELD})V"),
            impl_kind: ReferenceKind::InvokeStatic,
            impl_owner: "Main".to_owned(),
            impl_name: "body".to_owned(),
            impl_descriptor: format!("({HELD})V"),
            impl_sig: signature,
        };
        build_program_metadata(Vec::new(), &[lambda], Some("Main")).unwrap()
    }

    fn captures(class: &str) -> Captures {
        Captures {
            classes: BTreeSet::from([class.to_owned()]),
            fields: BTreeSet::from([(class.to_owned(), "cap$0".to_owned(), HELD.to_owned())]),
        }
    }

    /// What a step of the function under test does with the object it created.
    #[derive(Clone, Copy)]
    enum Step {
        Store,
        /// A store of the capture on the object the function was passed.
        StoreOnOther,
        /// A call of the lambda class's constructor on the object.
        Construct,
        /// A call of the constructor on the object the function was passed.
        ConstructOther,
        Show,
        NextBlock,
        LoopBlock,
    }

    /// A module whose one function creates a lambda object and then takes `steps`.
    fn module_of(ctx: &mut Context, steps: &[Step]) -> ModuleOp {
        let module = ModuleOp::new(ctx, "test".try_into().unwrap());
        let object_ty: TypeHandle = JavaRefType::get(ctx, "java/lang/Object".to_owned()).into();
        let ty = FunctionType::get(ctx, vec![object_ty], vec![]);
        let func = FuncOp::new(ctx, "maker".try_into().unwrap(), ty);
        module.append_operation(ctx, func.get_operation(), 0);
        let region = func.get_region(ctx);
        let mut block = func.get_entry_block(ctx);
        let held = block.deref(ctx).get_argument(0);
        let new = JavaNewOp::new(ctx, LAMBDA);
        new.get_operation().insert_at_back(block, ctx);
        let created = new.get_result(ctx);
        let mut loops = false;
        for &step in steps {
            match step {
                Step::Store => JavaPutFieldOp::new(
                    ctx,
                    created,
                    held,
                    LAMBDA.to_owned(),
                    "cap$0".to_owned(),
                    HELD.to_owned(),
                )
                .get_operation()
                .insert_at_back(block, ctx),
                Step::StoreOnOther => JavaPutFieldOp::new(
                    ctx,
                    held,
                    held,
                    LAMBDA.to_owned(),
                    "cap$0".to_owned(),
                    HELD.to_owned(),
                )
                .get_operation()
                .insert_at_back(block, ctx),
                Step::Construct | Step::ConstructOther => {
                    let receiver = if matches!(step, Step::Construct) {
                        created
                    } else {
                        held
                    };
                    JavaInvokeSpecialOp::new(
                        ctx,
                        LAMBDA.to_owned(),
                        "<init>".to_owned(),
                        format!("({HELD})V"),
                        vec![receiver, held],
                        None,
                    )
                    .get_operation()
                    .insert_at_back(block, ctx);
                }
                Step::Show => JavaInvokeStaticOp::new(
                    ctx,
                    "Main".to_owned(),
                    "keep".to_owned(),
                    format!("({HELD})V"),
                    vec![created],
                    None,
                )
                .get_operation()
                .insert_at_back(block, ctx),
                Step::NextBlock | Step::LoopBlock => {
                    let next = BasicBlock::new(ctx, None, vec![]);
                    next.insert_at_back(region, ctx);
                    JavaBrOp::new(ctx, next, vec![])
                        .get_operation()
                        .insert_at_back(block, ctx);
                    block = next;
                    loops |= matches!(step, Step::LoopBlock);
                }
            }
        }
        if loops {
            JavaBrOp::new(ctx, block, vec![])
                .get_operation()
                .insert_at_back(block, ctx);
        } else {
            JavaReturnOp::new(ctx, None)
                .get_operation()
                .insert_at_back(block, ctx);
        }
        verify_op(&module, ctx).unwrap();
        module
    }

    fn refusal(steps: &[Step], metadata: &ProgramMetadata, captures: &Captures) -> Option<String> {
        let ctx = &mut Context::new();
        let module = module_of(ctx, steps);
        verify(ctx, module, metadata, captures)
            .err()
            .map(|error| error.to_string())
    }

    fn refused(steps: &[Step], why: &str) {
        let message = refusal(steps, &metadata(), &captures(LAMBDA));
        assert!(
            message.as_deref().is_some_and(|m| m.contains(why)),
            "expected `{why}`, got {message:?}"
        );
    }

    #[test]
    fn a_capture_stored_once_before_its_object_is_seen_is_accepted() {
        use Step::{NextBlock, Show, Store};
        let metadata = metadata();
        let captures = captures(LAMBDA);
        for steps in [&[Store, Show][..], &[NextBlock, Store, NextBlock, Show]] {
            assert_eq!(refusal(steps, &metadata, &captures), None);
        }
    }

    #[test]
    fn a_constructor_call_writes_every_capture() {
        use Step::{Construct, NextBlock, Show, Store};
        let metadata = metadata();
        let captures = captures(LAMBDA);
        for steps in [&[Construct, Show][..], &[NextBlock, Construct, Show]] {
            assert_eq!(refusal(steps, &metadata, &captures), None);
        }
        refused(&[Construct, Store], STORED_AGAIN);
        refused(&[Store, NextBlock, Construct], STORED_AGAIN);
        refused(&[Show, Construct], STORED_LATE);
    }

    #[test]
    fn a_write_on_an_object_the_function_did_not_create_is_refused() {
        use Step::{ConstructOther, Store, StoreOnOther};
        refused(&[Store, StoreOnOther], "is stored outside its constructor");
        refused(&[Store, ConstructOther], "is constructed again");
    }

    #[test]
    fn a_second_store_of_a_capture_is_refused() {
        use Step::{LoopBlock, NextBlock, Store};
        refused(&[Store, Store], STORED_AGAIN);
        refused(&[Store, NextBlock, Store], STORED_AGAIN);
        refused(&[LoopBlock, Store], STORED_AGAIN);
    }

    #[test]
    fn a_store_after_the_object_got_out_is_refused() {
        use Step::{NextBlock, Show, Store};
        refused(&[Show, Store], STORED_LATE);
        refused(&[Show, NextBlock, Store], STORED_LATE);
        refused(&[NextBlock, Show, NextBlock, Store], STORED_LATE);
    }

    #[test]
    fn a_subclass_of_a_tested_class_is_refused() {
        let mut metadata = metadata();
        let index = metadata.classes.len();
        metadata.classes.push(ClassInfo {
            name: "Child".to_owned(),
            super_name: Some(LAMBDA.to_owned()),
            interfaces: Vec::new(),
            is_interface: false,
            is_abstract: false,
            is_final: true,
            is_synthetic: false,
            is_public: true,
            declared_names: DeclaredNames::top_level("Child"),
            modifiers: 0,
            origin: ClassOrigin::User,
            instance_fields: Vec::new(),
            static_fields: Vec::new(),
            methods: Vec::new(),
            clinit_symbol: None,
            enum_info: None,
        });
        metadata.class_index.insert("Child".to_owned(), index);
        let message = refusal(&[Step::Store], &metadata, &captures(LAMBDA)).unwrap();
        assert!(message.contains("has a subclass"), "{message}");
    }

    #[test]
    fn a_class_the_compiler_did_not_make_is_refused_whatever_its_name() {
        let message = refusal(&[], &metadata(), &captures("Main$$Lambda$Holder")).unwrap();
        assert!(message.contains("did not make"), "{message}");
    }
}
