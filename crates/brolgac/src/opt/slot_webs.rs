//! Separates disjoint lives of reference locals before single-definition promotion.
//!
//! A load is joined with the last store in its block, or with a demanded block entry. Each
//! demanded entry is joined with its predecessors' exits once, including back edges. Dead
//! entries join nothing. Union-find therefore connects exactly the definitions a load can see.
//! Slots with wide accesses, including an overlapping upper word, are left alone.
//!
//! The matrix of blocks and edges times candidate slots is limited to four times the number
//! of operations. Beyond that allowance the function stays unchanged. Every entry is visited
//! once; union-find walks only its finite parent forest. Verification uses a separate forward
//! lattice: an incoming last-writer tag changes at most twice, and each edge carries each tag
//! at most twice. These bounds keep both analyses near linear in the function's size.

use brolga_frontend::java_dialect::{JavaLocalLoadOp, JavaLocalStoreOp, JavaRefType};
use pliron::{
    builtin::{
        attributes::IntegerAttr,
        op_interfaces::{OneRegionInterface, OneResultInterface},
        ops::FuncOp,
        types::{FP64Type, IntegerType, Signedness},
    },
    context::{Context, Ptr},
    linked_list::ContainsLinkedList,
    operation::Operation,
    r#type::Typed,
    utils::apint::{APInt, bw},
};
use rustc_hash::{FxHashMap, FxHashSet};

use super::{domtree::Cfg, locals_end};

#[derive(Default)]
struct Slot {
    stores: usize,
    reference: bool,
}

struct Forest(Vec<(usize, usize)>);

impl Forest {
    fn new(count: usize) -> Self {
        Self((0..count).map(|n| (n, 1)).collect())
    }

    fn add(&mut self) -> usize {
        let n = self.0.len();
        self.0.push((n, 1));
        n
    }

    fn root(&mut self, mut n: usize) -> usize {
        while self.0[n].0 != n {
            self.0[n].0 = self.0[self.0[n].0].0;
            n = self.0[n].0;
        }
        n
    }

    fn join(&mut self, a: usize, b: usize) {
        let (mut a, mut b) = (self.root(a), self.root(b));
        if a == b {
            return;
        }
        if (self.0[a].1, b) < (self.0[b].1, a) {
            std::mem::swap(&mut a, &mut b);
        }
        self.0[b].0 = a;
        self.0[a].1 += self.0[b].1;
    }
}

#[derive(Clone, Copy)]
struct Event {
    op: Ptr<Operation>,
    original: usize,
    block: usize,
    store: bool,
    node: usize,
}

pub(super) struct Certificate {
    slots: Vec<u16>,
    events: Vec<Event>,
    blocks: Vec<pliron::context::Ptr<pliron::basic_block::BasicBlock>>,
    old_end: usize,
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum Last {
    Unreachable,
    Unwritten,
    Slot(u16),
    Conflict,
}

impl Last {
    fn meet(self, other: Self) -> Self {
        if self == Self::Unreachable {
            other
        } else if other == Self::Unreachable || self == other {
            self
        } else {
            Self::Conflict
        }
    }
}

fn slot(ctx: &Context, op: Ptr<Operation>) -> u16 {
    if let Some(load) = Operation::get_op::<JavaLocalLoadOp>(op, ctx) {
        load.slot(ctx)
    } else {
        Operation::get_op::<JavaLocalStoreOp>(op, ctx)
            .expect("an event is a local load or store")
            .slot(ctx)
    }
}

/// Whether a local load or store moves a `long` or a `double`, which also fills the next slot.
fn is_wide(ctx: &Context, op: Ptr<Operation>) -> bool {
    let value = if Operation::is_op::<JavaLocalLoadOp>(op, ctx) {
        op.deref(ctx).get_result(0)
    } else {
        op.deref(ctx).get_operand(0)
    };
    let ty = value.get_type(ctx);
    let ty = ty.deref(ctx);
    ty.is::<FP64Type>()
        || ty
            .downcast_ref::<IntegerType>()
            .is_some_and(|t| t.width() == 64)
}

fn rename(ctx: &mut Context, op: Ptr<Operation>, slot: u16) {
    let ty = IntegerType::get(ctx, 32, Signedness::Unsigned);
    let attr = IntegerAttr::new(ty, APInt::from_u32(u32::from(slot), bw(32)));
    if let Some(load) = Operation::get_op::<JavaLocalLoadOp>(op, ctx) {
        load.set_attr_java_local_load_slot(ctx, attr);
    } else {
        Operation::get_op::<JavaLocalStoreOp>(op, ctx)
            .expect("an event is a local load or store")
            .set_attr_java_local_store_slot(ctx, attr);
    }
}

impl Certificate {
    /// Independently checks the original slot's last writer, using the actual renamed ops.
    /// Equality of the tags also proves initialization of the web on every incoming path.
    fn verify(&self, ctx: &Context) -> Result<(), String> {
        let width = self.slots.len();
        let cells = width * self.blocks.len();
        let mut incoming = vec![Last::Unreachable; cells];
        let mut outgoing = incoming.clone();
        let mut written = vec![false; cells];
        let mut owners = FxHashMap::default();
        let originals: FxHashSet<_> = self.slots.iter().copied().collect();
        let events: FxHashMap<_, _> = self.events.iter().map(|e| (e.op, e)).collect();
        let mut ordered = Vec::with_capacity(self.events.len());
        for (b, block) in self.blocks.iter().enumerate() {
            for op in block.deref(ctx).iter(ctx) {
                let store = Operation::is_op::<JavaLocalStoreOp>(op, ctx);
                if !store && !Operation::is_op::<JavaLocalLoadOp>(op, ctx) {
                    continue;
                }
                let actual = slot(ctx, op);
                if is_wide(ctx, op)
                    && (events.contains_key(&op)
                        || originals.contains(&actual)
                        || actual
                            .checked_add(1)
                            .is_some_and(|upper| originals.contains(&upper)))
                {
                    return Err("a wide access overlaps a split slot".into());
                }
                if let Some(e) = events.get(&op) {
                    if e.block != b || e.store != store {
                        return Err("a web event moved or changed kind".into());
                    }
                    ordered.push(**e);
                } else if originals.contains(&actual) || usize::from(actual) >= self.old_end {
                    return Err("a local operation is missing from the web certificate".into());
                }
            }
        }
        if events.len() != self.events.len() || ordered.len() != self.events.len() {
            return Err("the web certificate has duplicate or missing operations".into());
        }
        for e in &ordered {
            let actual = slot(ctx, e.op);
            if usize::from(actual) < self.old_end && actual != self.slots[e.original] {
                return Err("a web overlaps another original slot".into());
            }
            if owners
                .insert(actual, e.original)
                .is_some_and(|old| old != e.original)
            {
                return Err("webs of different original slots overlap".into());
            }
            if e.store {
                let cell = e.block * width + e.original;
                written[cell] = true;
                outgoing[cell] = Last::Slot(actual);
            }
        }
        let index: FxHashMap<_, _> = self
            .blocks
            .iter()
            .enumerate()
            .map(|(i, &b)| (b, i))
            .collect();
        let mut successors = vec![Vec::new(); self.blocks.len()];
        for (b, block) in self.blocks.iter().enumerate() {
            for pred in block.preds(ctx) {
                // Unreachable predecessors do not contribute a path from the entry.
                if let Some(&p) = index.get(&pred) {
                    successors[p].push(b);
                }
            }
        }
        for s in 0..width {
            incoming[s] = Last::Unwritten;
            if !written[s] {
                outgoing[s] = Last::Unwritten;
            }
        }
        let mut work: Vec<_> = (0..cells)
            .filter(|&c| outgoing[c] != Last::Unreachable)
            .collect();
        let mut queued: Vec<_> = outgoing.iter().map(|s| *s != Last::Unreachable).collect();
        while let Some(cell) = work.pop() {
            queued[cell] = false;
            let (b, s) = (cell / width, cell % width);
            for &next in &successors[b] {
                let next = next * width + s;
                let value = incoming[next].meet(outgoing[cell]);
                if value != incoming[next] {
                    incoming[next] = value;
                    if !written[next] {
                        outgoing[next] = value;
                        if !queued[next] {
                            work.push(next);
                            queued[next] = true;
                        }
                    }
                }
            }
        }
        let mut current = incoming;
        for e in &ordered {
            let cell = e.block * width + e.original;
            let actual = slot(ctx, e.op);
            if e.store {
                current[cell] = Last::Slot(actual);
            } else if current[cell] != Last::Slot(actual) {
                return Err(format!(
                    "local load of web {actual} can see another writer or no writer"
                ));
            }
        }
        Ok(())
    }
}

/// Splits only slots with reference reads and several stores. A web keeps the old number when
/// it is the first one encountered; later webs get fresh numbers in operation order.
pub(super) fn split(ctx: &mut Context, func: FuncOp) -> Option<Certificate> {
    let mut slots: FxHashMap<u16, Slot> = FxHashMap::default();
    let mut wide = FxHashSet::default();
    let mut operations = 0usize;
    for bb in func.get_region(ctx).deref(ctx).iter(ctx) {
        for op in bb.deref(ctx).iter(ctx) {
            operations += 1;
            let s = if let Some(load) = Operation::get_op::<JavaLocalLoadOp>(op, ctx) {
                let s = load.slot(ctx);
                let ty = load.get_result(ctx).get_type(ctx);
                slots.entry(s).or_default().reference |= ty.deref(ctx).is::<JavaRefType>();
                s
            } else if let Some(store) = Operation::get_op::<JavaLocalStoreOp>(op, ctx) {
                let s = store.slot(ctx);
                slots.entry(s).or_default().stores += 1;
                s
            } else {
                continue;
            };
            if is_wide(ctx, op) {
                wide.insert(s);
            }
        }
    }
    let mut selected: Vec<_> = slots
        .into_iter()
        .filter_map(|(s, info)| {
            (info.reference
                && info.stores > 1
                && !wide.contains(&s)
                && s.checked_sub(1).is_none_or(|p| !wide.contains(&p)))
            .then_some(s)
        })
        .collect();
    selected.sort_unstable();
    if selected.is_empty() {
        return None;
    }
    let blocks: Vec<_> = Cfg::of(ctx, func).rpo().collect();
    let width = selected.len();
    let index: FxHashMap<_, _> = blocks.iter().enumerate().map(|(n, &b)| (b, n)).collect();
    let mut predecessors = vec![Vec::new(); blocks.len()];
    let mut edges = 0usize;
    for (b, block) in blocks.iter().enumerate() {
        if let Some(last) = block.deref(ctx).get_tail() {
            for next in last.deref(ctx).successors() {
                predecessors[index[&next]].push(b);
                edges += 1;
            }
        }
    }
    if (blocks.len() + edges).saturating_mul(width) > operations.saturating_mul(4) {
        return None;
    }
    let candidates: FxHashMap<_, _> = selected.iter().enumerate().map(|(i, &s)| (s, i)).collect();
    let cells = width * blocks.len();
    let mut forest = Forest::new(cells);
    let mut exits: Vec<_> = (0..cells).collect();
    let mut events = Vec::new();
    let mut demanded = vec![false; cells];
    let mut work = Vec::new();
    for (b, &bb) in blocks.iter().enumerate() {
        for op in bb.deref(ctx).iter(ctx) {
            let store = Operation::is_op::<JavaLocalStoreOp>(op, ctx);
            if !store && !Operation::is_op::<JavaLocalLoadOp>(op, ctx) {
                continue;
            }
            let Some(&s) = candidates.get(&slot(ctx, op)) else {
                continue;
            };
            let cell = b * width + s;
            if store {
                exits[cell] = forest.add();
            } else if exits[cell] < cells && !demanded[exits[cell]] {
                demanded[exits[cell]] = true;
                work.push(exits[cell]);
            }
            events.push(Event {
                op,
                original: s,
                block: b,
                store,
                node: exits[cell],
            });
        }
    }
    while let Some(cell) = work.pop() {
        let (b, s) = (cell / width, cell % width);
        for &pred in &predecessors[b] {
            let exit = exits[pred * width + s];
            forest.join(cell, exit);
            if exit < cells && !demanded[exit] {
                demanded[exit] = true;
                work.push(exit);
            }
        }
    }
    let old_end = locals_end(ctx, func);
    let mut next = old_end;
    let mut first = vec![true; width];
    let mut numbers = FxHashMap::default();
    let mut plan = Vec::new();
    for e in &events {
        let root = forest.root(e.node);
        let number = *numbers.entry(root).or_insert_with(|| {
            if first[e.original] {
                first[e.original] = false;
                usize::from(selected[e.original])
            } else {
                let n = next;
                next += 1;
                n
            }
        });
        let Ok(number) = u16::try_from(number) else {
            return None;
        };
        plan.push((e.op, number));
    }
    if plan.iter().all(|&(op, n)| slot(ctx, op) == n) {
        return None;
    }
    for &(op, n) in &plan {
        rename(ctx, op, n);
    }
    let certificate = Certificate {
        slots: selected,
        events,
        blocks,
        old_end,
    };
    certificate
        .verify(ctx)
        .unwrap_or_else(|error| panic!("slot-web IR verification failed: {error}"));
    Some(certificate)
}

#[cfg(test)]
mod tests {
    use super::*;
    use brolga_frontend::java_dialect::{
        JavaBrOp, JavaCondBrOp, JavaConstIntOp, JavaConstLongOp, JavaNewOp, JavaRefType,
        JavaReturnOp,
    };
    use pliron::{
        basic_block::BasicBlock, builtin::types::FunctionType, op::Op, r#type::TypeHandle,
    };

    fn function(ctx: &mut Context) -> FuncOp {
        let reference: TypeHandle = JavaRefType::get(ctx, "java/lang/Object".to_owned()).into();
        let int: TypeHandle = IntegerType::get(ctx, 32, Signedness::Signed).into();
        let ty = FunctionType::get(ctx, vec![int], vec![reference]);
        FuncOp::new(ctx, "webs".try_into().expect("a symbol"), ty)
    }

    fn store(ctx: &mut Context, block: Ptr<BasicBlock>, slot: u16) -> Ptr<Operation> {
        let value = JavaNewOp::new(ctx, "java/lang/Object");
        value.get_operation().insert_at_back(block, ctx);
        let store = JavaLocalStoreOp::new(ctx, slot, value.get_result(ctx));
        store.get_operation().insert_at_back(block, ctx);
        store.get_operation()
    }

    fn load(ctx: &mut Context, block: Ptr<BasicBlock>, slot: u16) -> Ptr<Operation> {
        let ty = JavaRefType::get(ctx, "java/lang/Object".to_owned()).into();
        let load = JavaLocalLoadOp::new(ctx, slot, ty);
        load.get_operation().insert_at_back(block, ctx);
        load.get_operation()
    }

    fn straight(ctx: &mut Context) -> (FuncOp, Ptr<Operation>, Ptr<Operation>) {
        let func = function(ctx);
        let entry = func.get_entry_block(ctx);
        store(ctx, entry, 0);
        load(ctx, entry, 0);
        let second_store = store(ctx, entry, 0);
        let second_load = load(ctx, entry, 0);
        let result = second_load.deref(ctx).get_result(0);
        JavaReturnOp::new(ctx, Some(result))
            .get_operation()
            .insert_at_back(entry, ctx);
        (func, second_store, second_load)
    }

    #[test]
    fn disjoint_reference_lives_get_distinct_slots_and_verify() {
        let ctx = &mut Context::new();
        let (func, second_store, second_load) = straight(ctx);
        let cert = split(ctx, func).unwrap();
        assert_ne!(slot(ctx, second_load), 0);
        assert_eq!(slot(ctx, second_store), slot(ctx, second_load));
        cert.verify(ctx).unwrap();
    }

    #[test]
    fn an_initialized_but_stale_web_is_rejected() {
        let ctx = &mut Context::new();
        let (func, _, second_load) = straight(ctx);
        let cert = split(ctx, func).unwrap();
        rename(ctx, second_load, 0);
        assert!(cert.verify(ctx).unwrap_err().contains("another writer"));
    }

    #[test]
    fn a_store_assigned_to_the_wrong_web_is_rejected() {
        let ctx = &mut Context::new();
        let (func, second_store, _) = straight(ctx);
        let cert = split(ctx, func).unwrap();
        rename(ctx, second_store, 0);
        assert!(cert.verify(ctx).is_err());
    }

    #[test]
    fn reaching_stores_from_both_conditional_edges_share_a_web() {
        let ctx = &mut Context::new();
        let func = function(ctx);
        let entry = func.get_entry_block(ctx);
        let region = func.get_region(ctx);
        let left = BasicBlock::new(ctx, None, vec![]);
        let right = BasicBlock::new(ctx, None, vec![]);
        let join = BasicBlock::new(ctx, None, vec![]);
        for block in [left, right, join] {
            block.insert_at_back(region, ctx);
        }
        store(ctx, entry, 0);
        let cond = entry.deref(ctx).get_argument(0);
        JavaCondBrOp::new(ctx, cond, left, vec![], right, vec![])
            .get_operation()
            .insert_at_back(entry, ctx);
        let a = store(ctx, left, 0);
        JavaBrOp::new(ctx, join, vec![])
            .get_operation()
            .insert_at_back(left, ctx);
        let b = store(ctx, right, 0);
        JavaBrOp::new(ctx, join, vec![])
            .get_operation()
            .insert_at_back(right, ctx);
        let read = load(ctx, join, 0);
        let result = read.deref(ctx).get_result(0);
        JavaReturnOp::new(ctx, Some(result))
            .get_operation()
            .insert_at_back(join, ctx);
        let cert = split(ctx, func).unwrap();
        assert_eq!(slot(ctx, a), slot(ctx, b));
        assert_eq!(slot(ctx, a), slot(ctx, read));
        rename(ctx, b, 0);
        assert!(
            cert.verify(ctx).is_err(),
            "a missing incoming writer must fail"
        );
    }

    #[test]
    fn a_path_without_a_store_fails_the_ir_check() {
        let ctx = &mut Context::new();
        let (func, _, read) = straight(ctx);
        let mut cert = split(ctx, func).unwrap();
        // A planted missing store models a split that forgot a definition.
        cert.events.retain(|e| !e.store);
        assert!(cert.verify(ctx).is_err());
        assert_ne!(slot(ctx, read), 0);
    }

    #[test]
    fn an_omitted_load_fails_the_ir_check() {
        let ctx = &mut Context::new();
        let (func, _, read) = straight(ctx);
        let mut cert = split(ctx, func).unwrap();
        cert.events.retain(|e| e.op != read);
        assert!(cert.verify(ctx).unwrap_err().contains("missing"));
    }

    #[test]
    fn a_wide_store_below_a_split_slot_fails_the_ir_check() {
        let ctx = &mut Context::new();
        let func = function(ctx);
        let entry = func.get_entry_block(ctx);
        for _ in 0..2 {
            store(ctx, entry, 1);
            load(ctx, entry, 1);
        }
        let cert = split(ctx, func).unwrap();
        // The upper word of this store is slot 1.
        let wide = JavaConstLongOp::new(ctx, 7);
        wide.get_operation().insert_at_back(entry, ctx);
        JavaLocalStoreOp::new(ctx, 0, wide.get_result(ctx))
            .get_operation()
            .insert_at_back(entry, ctx);
        assert!(cert.verify(ctx).unwrap_err().contains("wide"));
    }

    #[test]
    fn primitive_slots_without_reference_uses_are_left_alone() {
        let ctx = &mut Context::new();
        let func = function(ctx);
        let entry = func.get_entry_block(ctx);
        for value in [1, 2] {
            let c = JavaConstIntOp::new(ctx, value);
            c.get_operation().insert_at_back(entry, ctx);
            JavaLocalStoreOp::new(ctx, 0, c.get_result(ctx))
                .get_operation()
                .insert_at_back(entry, ctx);
        }
        let ty = IntegerType::get(ctx, 32, Signedness::Signed).into();
        JavaLocalLoadOp::new(ctx, 0, ty)
            .get_operation()
            .insert_at_back(entry, ctx);
        assert!(split(ctx, func).is_none());
    }

    #[test]
    fn wide_accesses_exclude_their_slot_and_the_upper_word() {
        for reference in [0, 1] {
            let ctx = &mut Context::new();
            let func = function(ctx);
            let entry = func.get_entry_block(ctx);
            let wide = JavaConstLongOp::new(ctx, 7);
            wide.get_operation().insert_at_back(entry, ctx);
            JavaLocalStoreOp::new(ctx, 0, wide.get_result(ctx))
                .get_operation()
                .insert_at_back(entry, ctx);
            for _ in 0..2 {
                store(ctx, entry, reference);
                load(ctx, entry, reference);
            }
            assert!(split(ctx, func).is_none());
        }
    }
}
