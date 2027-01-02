//! `java`-dialect inlining for small non-recursive static, constructor, and devirtualized calls.
//!
//! The first two rounds go by size: a callee that calls nothing may be larger at a site that
//! runs often ([`Often`]). The third takes only the calls to library methods annotated
//! `@brolga.internal.Inline`, or `@brolga.internal.InlineOften` at a site that runs often,
//! whatever their size and whether or not the call still checks its receiver. It has its own
//! bounds, so those bodies take nothing from the other calls' budget, and it does nothing in a
//! program that compiles no such method. The last takes the small callees that show in the bodies
//! the third copied.
//!
//! After the rounds, `sole_caller` moves methods that have one call into it, past these limits.

use brolga_frontend::{
    BytecodeSite, MethodId, ProgramMetadata, is_library_class,
    java_dialect::{
        InlineRequest, JavaArrayGetOp, JavaArrayLengthOp, JavaArraySetOp, JavaBinOp, JavaBrOp,
        JavaCCallOp, JavaCastProofCheckOp, JavaCatchExceptionOp, JavaCheckCastOp,
        JavaCheckExceptionOp, JavaCheckReceiverOp, JavaClearExceptionOp, JavaCondBrOp,
        JavaConstClassOp, JavaConstDoubleOp, JavaConstFloatOp, JavaConstIntOp, JavaConstLongOp,
        JavaConstNullOp, JavaConstPrimitiveClassOp, JavaConstStringOp, JavaDispatchCheckOp,
        JavaEnumLabelOp, JavaFieldFactCheckOp, JavaFieldValueFactCheckOp, JavaGetFieldOp,
        JavaGetStaticOp, JavaHasClassOp, JavaHeapBaseOp, JavaHeapOnlyOp, JavaICmpOp,
        JavaInitClassCheckOp, JavaInitClassOp, JavaInstanceOfFoldCheckOp, JavaInstanceOfOp,
        JavaInvokeInterfaceOp, JavaInvokeSpecialOp, JavaInvokeStaticOp, JavaInvokeVirtualOp,
        JavaLoadCheckOp, JavaLocalLoadOp, JavaLocalStoreOp, JavaMonitorEnterOp, JavaMonitorExitOp,
        JavaMultiNewArrayOp, JavaNativeLoadOp, JavaNativeStoreOp, JavaNewArrayOp, JavaNewOp,
        JavaNonnullFoldCheckOp, JavaNonnullReturnCheckOp, JavaNullCheckOp, JavaParamFactCheckOp,
        JavaProgramEntryOp, JavaPutFieldOp, JavaPutStaticOp, JavaRefCmpOp, JavaRefType,
        JavaReturnOp, JavaSwitchOp, JavaThrowOp, JavaUnaryOp, JavaUnwindReturnOp, JavaUpcastOp,
        JavaViewLoadOp, JavaViewStoreOp, JavaWalkClaimOp, inline_requested, set_copy_of,
    },
};
use pliron::{
    basic_block::BasicBlock,
    builtin::{
        op_interfaces::{
            BranchOpInterface, OneRegionInterface, OneResultInterface, SingleBlockRegionInterface,
            SymbolOpInterface,
        },
        ops::{FuncOp, ModuleOp},
        type_interfaces::FunctionTypeInterface,
        types::FunctionType,
    },
    context::{Context, Ptr},
    linked_list::{ContainsLinkedList, LinkedList},
    op::Op,
    operation::Operation,
    r#type::{TypeHandle, Typed, TypedHandle},
    value::Value,
};
use rustc_hash::{FxHashMap, FxHashSet};

use crate::opt::{
    CallProvenance, OpProvenance,
    decisions::{DecisionLog, InlineBlocker},
    domtree::DomTree,
    field_facts::FieldFacts,
    func_has_op,
    often::{Often, Sites},
    unwrap_upcast,
};

pub(super) const MAX_CALLEE_OPS: usize = 45;
const MAX_CALLEE_BLOCKS: usize = 8;
/// The callee limits for a method that calls nothing, at a site that runs often.
const MAX_OFTEN_LEAF_OPS: usize = 50;
const MAX_OFTEN_LEAF_BLOCKS: usize = 20;
const MAX_CHECKED_CALLEE_OPS: usize = 16;
const MAX_CALLER_OPS: usize = 400;
/// Copying a loop with calls into a caller not marked as running often stays within this size,
/// unless the caller makes an object for each call.
const MAX_LOOP_CALLER_OPS: usize = MAX_CALLEE_OPS;
const MAX_INLINES_PER_CALLER: usize = 16;
/// The size a caller may reach, and the calls it may take, in the round for requested callees.
pub(super) const MAX_REQUESTED_CALLER_OPS: usize = 4000;
pub(super) const MAX_REQUESTED_INLINES_PER_CALLER: usize = 128;

/// Which calls a round of inlining takes.
#[derive(Clone, Copy, PartialEq, Eq)]
pub(super) enum Round {
    /// Calls to small callees that need no receiver check.
    Direct,
    /// Those, and calls to small leaf methods that do.
    Checked,
    /// Calls to callees that ask to be inlined.
    Requested,
    /// Calls that run often to small callees, in the bodies the round before copied: what such a
    /// body calls on an object of the caller is known only there.
    Exposed,
}

impl Round {
    /// The rounds that add to what the ones before recorded, and have limits of their own.
    pub(super) fn is_late(self) -> bool {
        matches!(self, Self::Requested | Self::Exposed)
    }
}

/// What the round for requested callees did.
#[derive(Default)]
pub(super) struct Asked {
    /// The functions it changed.
    callers: FxHashSet<String>,
    /// The methods its copies come from.
    bodies: FxHashSet<MethodId>,
}

impl Asked {
    pub(super) fn callers(&self) -> &FxHashSet<String> {
        &self.callers
    }
}

pub(super) struct CalleeSummary {
    func: FuncOp,
    op_count: usize,
    /// A static or special call has a compiled target.
    has_direct_call: bool,
    /// The body contains a cycle and a call to another Java method.
    loop_with_calls: bool,
    /// Small enough to inline even when the receiver check must remain, or asked for.
    inline_with_check: bool,
    /// The same at a site that runs often, where the limits for a method that calls nothing hold.
    often_with_check: bool,
    /// The calls the method asks to be inlined at. `None` outside the round for them.
    requested: Option<InlineRequest>,
    /// Why no call to this callee is inlined, or `None` when calls to it can be.
    pub(super) blocker: Option<InlineBlocker>,
    /// The same for a call at a site that runs often.
    often_blocker: Option<InlineBlocker>,
    /// For an inlinable callee, the calls it would inline compiled alone. Like `op_count`, it
    /// describes the body at the start of the round.
    own_inlines: OwnInlines,
}

impl CalleeSummary {
    fn blocker_at(&self, often: bool) -> Option<&InlineBlocker> {
        if often {
            self.often_blocker.as_ref()
        } else {
            self.blocker.as_ref()
        }
    }
}

/// The calls a callee would inline compiled alone.
#[derive(Clone, Copy, Default)]
struct OwnInlines {
    /// Its direct calls to inlinable callees.
    calls: usize,
    /// What inlining those calls adds: each callee's operations with its own calls inlined in
    /// turn, saturating just past the caller limit.
    operations: usize,
}

/// Runs one round of `java`-dialect inlining across all functions in `module`.
/// Returns the number of call sites inlined. Each call to a compiled method left in place is
/// recorded in `log` with the reason.
/// `param_facts` holds the parameter facts when proof checks trap: each inlined call to a callee
/// with one checks the argument it passes, since the callee's entry check goes with the call.
pub fn run_java_inlining(
    ctx: &mut Context,
    module: ModuleOp,
    metadata: &ProgramMetadata,
    provenance: &mut OpProvenance<'_>,
    log: &mut DecisionLog,
    param_facts: Option<&FieldFacts<'_>>,
) -> usize {
    inline_round(
        ctx,
        module,
        metadata,
        provenance,
        log,
        param_facts,
        Round::Direct,
        false,
        &Often::default(),
        &mut Asked::default(),
    )
}

/// Allow small methods with a receiver check only from the second round on. In the first
/// they can displace calls that expose a lambda for scalar replacement.
/// With `marks_entries`, each inlined call from library code into program code gets a
/// `java.program_entry` (see [`inline_call_site`]).
/// The round for requested callees says in `asked` what it did, and the one after it looks only
/// there.
#[allow(
    clippy::too_many_arguments,
    reason = "The module, what the copied ops are recorded in, and the round's settings."
)]
pub(super) fn inline_round(
    ctx: &mut Context,
    module: ModuleOp,
    metadata: &ProgramMetadata,
    provenance: &mut OpProvenance<'_>,
    log: &mut DecisionLog,
    param_facts: Option<&FieldFacts<'_>>,
    round: Round,
    marks_entries: bool,
    often: &Often,
    asked: &mut Asked,
) -> usize {
    // A late round adds to what the ones before it recorded about the calls they left.
    let late = round.is_late();
    if round == Round::Exposed && asked.callers.is_empty() {
        return 0;
    }
    if !late {
        log.begin_inline();
    }
    let traps = param_facts.is_some();
    let top_ops: Vec<Ptr<Operation>> = module.get_body(ctx, 0).deref(ctx).iter(ctx).collect();
    let mut func_list: Vec<(String, FuncOp)> = Vec::new();
    for op_ptr in top_ops {
        if let Some(func) = Operation::get_op::<FuncOp>(op_ptr, ctx) {
            let sym = func.get_symbol_name(ctx).to_string();
            func_list.push((sym, func));
        }
    }

    // What a late round can take, so that it need not read every body.
    let takes: Option<FxHashSet<String>> = match round {
        Round::Direct | Round::Checked => None,
        Round::Requested => {
            let asking = func_list
                .iter()
                .filter(|(_, func)| inline_requested(ctx, *func).is_some());
            Some(asking.map(|(sym, _)| sym.clone()).collect())
        }
        Round::Exposed => {
            let callers = func_list
                .iter()
                .filter(|(sym, _)| asked.callers.contains(sym));
            let targets = callers.flat_map(|(_, func)| direct_targets(ctx, *func, metadata));
            Some(targets.collect())
        }
    };
    if takes.as_ref().is_some_and(FxHashSet::is_empty) {
        return 0;
    }

    let mut summaries: FxHashMap<String, CalleeSummary> = FxHashMap::default();
    for (sym, func) in &func_list {
        if takes.as_ref().is_some_and(|takes| !takes.contains(sym)) {
            continue;
        }
        summaries.insert(
            sym.clone(),
            summarize_callee(ctx, sym, *func, metadata, traps, round),
        );
    }
    if round == Round::Requested {
        // Code that an earlier round copied keeps the name of the method it came from, so the
        // bodies count with the methods copied into them.
        for (sym, summary) in &summaries {
            asked
                .bodies
                .extend(provenance.func_methods.get(sym).cloned());
            for bb in summary.func.get_region(ctx).deref(ctx).iter(ctx) {
                let ops = bb.deref(ctx);
                let copied = ops.iter(ctx).filter_map(|op| provenance.methods.get(&op));
                asked.bodies.extend(copied.cloned());
            }
        }
    }
    let calls: FxHashMap<String, Vec<String>> = summaries
        .iter()
        // A requested callee's calls are taken after it, within that round's own bounds.
        .filter(|(_, summary)| {
            !late && (summary.blocker.is_none() || summary.often_blocker.is_none())
        })
        .map(|(sym, summary)| {
            let calls = inlinable_calls(
                ctx,
                sym,
                summary.func,
                metadata,
                &summaries,
                often.sites(provenance, sym),
            );
            (sym.clone(), calls)
        })
        .collect();
    // Module order, so which member of a call cycle is counted partly does not depend on hashing.
    let mut expanded = FxHashMap::default();
    for (sym, _) in func_list.iter().filter(|(sym, _)| calls.contains_key(sym)) {
        expanded_ops(
            sym,
            &summaries,
            &calls,
            &mut expanded,
            &mut FxHashSet::default(),
        );
    }
    for (sym, direct) in &calls {
        let summary = summaries
            .get_mut(sym)
            .expect("a summary for every function");
        summary.own_inlines = OwnInlines {
            calls: direct.len(),
            operations: expanded[sym] - summary.op_count,
        };
    }

    let mut inlined_count = 0;

    // A hot-only request cannot cause any inlining in a cold library body.
    let only_often = round == Round::Requested
        && summaries
            .values()
            .all(|s| s.requested == Some(InlineRequest::WhereOften));
    for (caller_sym, caller_func) in func_list {
        if only_often && !often.sites(provenance, &caller_sym).can_run_often() {
            continue;
        }
        let concerned = match round {
            Round::Direct | Round::Checked => true,
            Round::Requested => direct_targets(ctx, caller_func, metadata)
                .iter()
                .any(|target| summaries.contains_key(target)),
            Round::Exposed => asked.callers.contains(&caller_sym),
        };
        if !concerned {
            continue;
        }
        // Each caller changes only on its own turn. Late rounds summarize only some bodies.
        let mut caller_ops = match summaries.get(&caller_sym) {
            Some(summary) if !summary.has_direct_call => continue,
            Some(summary) => summary.op_count,
            None => count_func_ops(ctx, caller_func, traps),
        };
        let mut caller_slots = super::locals_end(ctx, caller_func);
        let mut per_caller_inlines = 0usize;
        let mut resolved = Resolved::default();

        // Loop depths, found the first time the caller has an inlinable call. Each inline gives
        // the blocks it adds the call's depth plus their depth in the callee, so the budget goes
        // to the deepest call first. Without depths every block counts as depth 0.
        let mut depths: Option<Depths> = None;
        // A site in a loop may run often, which needs the depths before the first choice.
        let sites = often.sites(provenance, &caller_sym);
        if sites.needs_depths(ctx, caller_func, metadata) {
            depths = Some(Depths::of(ctx, caller_func));
        }
        let runs_often = |depths: &Option<Depths>, bb| {
            sites.runs_often(depths.as_ref().map_or(0, |d| d.of[&bb]))
        };
        let (max_ops, max_inlines) = if late {
            (MAX_REQUESTED_CALLER_OPS, MAX_REQUESTED_INLINES_PER_CALLER)
        } else {
            (MAX_CALLER_OPS, MAX_INLINES_PER_CALLER)
        };

        while caller_ops < max_ops && per_caller_inlines < max_inlines {
            let site = SiteContext {
                caller_sym: &caller_sym,
                caller_ops,
                caller_slots,
                caller_often: sites.runs_often(0),
                depths: depths.as_ref(),
                metadata,
                summaries: &summaries,
                round,
            };
            let max_depth = depths.as_ref().map_or(0, |d| d.max);
            // The deepest inlinable call, and among those the first in block order.
            let mut best: Option<(u32, Ptr<BasicBlock>, Ptr<Operation>, String)> = None;
            'search: for bb in caller_func.get_region(ctx).deref(ctx).iter(ctx) {
                let depth = depths.as_ref().map_or(0, |d| d.of[&bb]);
                if best.as_ref().is_some_and(|&(found, ..)| found >= depth) {
                    continue;
                }
                let often_here = runs_often(&depths, bb);
                for op_ptr in bb.deref(ctx).iter(ctx) {
                    let copied = |op| {
                        let method = provenance.methods.get(&op);
                        method.is_some_and(|method| asked.bodies.contains(method))
                    };
                    if round == Round::Exposed && !copied(op_ptr) {
                        continue;
                    }
                    match site.decide(ctx, op_ptr, often_here, &mut resolved) {
                        None => {}
                        // The calls of a copied body have no record of their own.
                        Some(Err(_)) if round == Round::Exposed => {}
                        Some(Err(blocker)) => log.inline(op_ptr, blocker),
                        Some(Ok(sym)) => {
                            best = Some((depth, bb, op_ptr, sym));
                            if depth == max_depth {
                                break 'search;
                            }
                            break;
                        }
                    }
                }
            }
            let Some((depth, bb, op_ptr, callee_sym)) = best else {
                break;
            };
            let depths = match &mut depths {
                Some(depths) => depths,
                None => {
                    let found = depths.insert(Depths::of(ctx, caller_func));
                    if found.max > 0 {
                        // The scan above saw every block at depth 0.
                        continue;
                    }
                    found
                }
            };
            let summary = &summaries[&callee_sym];

            let callee = summary.func;
            let slot_offset =
                u16::try_from(caller_slots).expect("`decide` keeps every slot number within `u16`");
            resolved.remove(&op_ptr);
            log.forget_inline(op_ptr);
            let added = inline_call_site(
                ctx,
                caller_func,
                bb,
                op_ptr,
                callee,
                &callee_sym,
                slot_offset,
                provenance,
                param_facts,
                marks_entries,
                None,
            );
            for (block, inner) in added {
                let block_depth = depth + inner;
                depths.max = depths.max.max(block_depth);
                depths.of.insert(block, block_depth);
            }
            caller_ops += summary.op_count;
            caller_slots += super::locals_end(ctx, callee);
            inlined_count += 1;
            per_caller_inlines += 1;
        }

        if round == Round::Requested && per_caller_inlines > 0 {
            asked.callers.insert(caller_sym.clone());
        }

        // The loop above stops at the caller's limits without visiting every call again.
        if log.is_on() && !late {
            let site = SiteContext {
                caller_sym: &caller_sym,
                caller_ops,
                caller_slots,
                caller_often: sites.runs_often(0),
                depths: depths.as_ref(),
                metadata,
                summaries: &summaries,
                round,
            };
            for bb in caller_func.get_region(ctx).deref(ctx).iter(ctx) {
                for op_ptr in bb.deref(ctx).iter(ctx) {
                    match site.decide(ctx, op_ptr, runs_often(&depths, bb), &mut resolved) {
                        None => {}
                        Some(Err(blocker)) => log.inline(op_ptr, blocker),
                        Some(Ok(_)) => {
                            assert!(
                                per_caller_inlines >= MAX_INLINES_PER_CALLER,
                                "an inlinable call is left only at the per-caller limit"
                            );
                            log.inline(
                                op_ptr,
                                InlineBlocker::CallerInlineLimit {
                                    limit: MAX_INLINES_PER_CALLER,
                                },
                            );
                        }
                    }
                }
            }
        }
    }

    inlined_count
}

/// What each call op of one caller resolves to, which inlining that caller does not change.
/// An inlined call's entry is removed with its op.
type Resolved = FxHashMap<Ptr<Operation>, Option<Result<String, InlineBlocker>>>;

/// The loop depth of every block of one caller, and the greatest.
struct Depths {
    of: FxHashMap<Ptr<BasicBlock>, u32>,
    max: u32,
}

impl Depths {
    fn of(ctx: &Context, func: FuncOp) -> Self {
        let mut of = DomTree::build(ctx, func).loop_depths();
        for bb in func.get_region(ctx).deref(ctx).iter(ctx) {
            of.entry(bb).or_insert(0);
        }
        let max = of.values().copied().max().unwrap_or(0);
        Self { of, max }
    }
}

/// What one inlining scan of a caller knows.
struct SiteContext<'a> {
    caller_sym: &'a str,
    caller_ops: usize,
    /// One past the caller's highest local slot.
    caller_slots: usize,
    caller_often: bool,
    /// `None` until the caller has an inlinable call: every block counts as depth 0 till then.
    depths: Option<&'a Depths>,
    metadata: &'a ProgramMetadata,
    summaries: &'a FxHashMap<String, CalleeSummary>,
    round: Round,
}

impl SiteContext<'_> {
    /// Whether the caller makes an object for every call `op`, as far as loops tell. With the
    /// callee's body in the caller, that object may need no memory. An object made once before a
    /// loop of calls gains nothing.
    fn receiver_is_new(&self, ctx: &Context, op: Ptr<Operation>) -> bool {
        if Operation::is_op::<JavaInvokeStaticOp>(op, ctx) {
            return false;
        }
        let depth = |op: Ptr<Operation>| {
            let bb = op.deref(ctx).get_parent_block().expect("an op in a block");
            self.depths.map_or(0, |depths| depths.of[&bb])
        };
        unwrap_upcast(ctx, op.deref(ctx).get_operand(0))
            .defining_op()
            .is_some_and(|def| Operation::is_op::<JavaNewOp>(def, ctx) && depth(def) >= depth(op))
    }

    /// The callee to inline at `op`, why it cannot be inlined, or `None` when the op is
    /// not a call to a compiled method. `often` says that the site runs often.
    fn decide(
        &self,
        ctx: &Context,
        op: Ptr<Operation>,
        often: bool,
        resolved: &mut Resolved,
    ) -> Option<Result<String, InlineBlocker>> {
        if !is_direct_call(ctx, op) {
            return None;
        }
        let target = resolved
            .entry(op)
            .or_insert_with(|| {
                resolve_inlinable_target(ctx, op, self.metadata, self.summaries, often)
            })
            .clone()?;
        // The requested round says nothing about other calls: the round before has.
        if self.round.is_late() {
            let sym = target.as_ref().ok()?;
            let asked = match self.summaries.get(sym)?.requested {
                Some(InlineRequest::Everywhere) => true,
                Some(InlineRequest::WhereOften) => often,
                None => self.round == Round::Exposed && often,
            };
            if !asked {
                return None;
            }
        }
        let callee_sym = match target {
            Ok(sym) => sym,
            Err(blocker) => return Some(Err(blocker)),
        };
        // Never inline at a call site immediately guarded by a local exception check.
        if is_in_try(ctx, op) {
            return Some(Err(InlineBlocker::InsideTryBlock));
        }
        if callee_sym == self.caller_sym {
            return Some(Err(InlineBlocker::Recursive));
        }
        let summary = self.summaries.get(&callee_sym)?;
        if let Some(blocker) = summary.blocker_at(often) {
            return Some(Err(blocker.clone()));
        }
        if self.round.is_late() {
            let fits = self.caller_ops + summary.op_count <= MAX_REQUESTED_CALLER_OPS
                && self.caller_slots + super::locals_end(ctx, summary.func)
                    <= usize::from(u16::MAX);
            return fits.then_some(Ok(callee_sym));
        }
        let caller_limit =
            if summary.loop_with_calls && !self.caller_often && !self.receiver_is_new(ctx, op) {
                MAX_LOOP_CALLER_OPS
            } else {
                MAX_CALLER_OPS
            };
        if self.caller_ops + summary.op_count > caller_limit {
            return Some(Err(InlineBlocker::CallerTooLarge {
                caller_operations: self.caller_ops,
                callee_operations: summary.op_count,
                limit: caller_limit,
            }));
        }
        // The callee's slots move above the caller's, and slot numbers are `u16`.
        if self.caller_slots + super::locals_end(ctx, summary.func) > usize::from(u16::MAX) {
            return Some(Err(InlineBlocker::OutOfLocalSlots));
        }
        // A callee's size is its body before its own inlining. Its inlinable calls come along
        // with its copy, and once the caller's budget is spent they stay calls, which the callee
        // compiled alone would have inlined.
        let own = summary.own_inlines;
        let after = self.caller_ops + summary.op_count;
        if own.calls > 0 && after + own.operations > MAX_CALLER_OPS {
            return Some(Err(InlineBlocker::WouldStrandCalleeCalls {
                caller_operations: self.caller_ops,
                callee_operations: summary.op_count,
                stranded_calls: own.calls,
                stranded_operations: own.operations,
                limit: MAX_CALLER_OPS,
            }));
        }
        Some(Ok(callee_sym))
    }
}

/// The compiled methods that the static and special calls of `func` run.
fn direct_targets(ctx: &Context, func: FuncOp, metadata: &ProgramMetadata) -> Vec<String> {
    let mut targets = Vec::new();
    for bb in func.get_region(ctx).deref(ctx).iter(ctx) {
        let ops = bb.deref(ctx);
        targets.extend(
            ops.iter(ctx)
                .filter_map(|op| call_target(ctx, op, metadata)),
        );
    }
    targets
}

/// Whether `op` is a static or special call, the only ops the inliner considers.
pub(super) fn is_direct_call(ctx: &Context, op: Ptr<Operation>) -> bool {
    Operation::is_op::<JavaInvokeStaticOp>(op, ctx)
        || Operation::is_op::<JavaInvokeSpecialOp>(op, ctx)
}

/// Whether a local exception check guards `op`.
pub(super) fn is_in_try(ctx: &Context, op: Ptr<Operation>) -> bool {
    op.deref(ctx)
        .get_next()
        .is_some_and(|next| Operation::is_op::<JavaCheckExceptionOp>(next, ctx))
}

/// The inlinable callees `func`, named `sym`, calls directly, once per call. `sites` says which
/// of its call sites run often, as when `func` is compiled alone.
fn inlinable_calls(
    ctx: &Context,
    sym: &str,
    func: FuncOp,
    metadata: &ProgramMetadata,
    summaries: &FxHashMap<String, CalleeSummary>,
    sites: Sites,
) -> Vec<String> {
    let mut calls = Vec::new();
    let depths = sites
        .needs_depths(ctx, func, metadata)
        .then(|| Depths::of(ctx, func));
    for bb in func.get_region(ctx).deref(ctx).iter(ctx) {
        let often = sites.runs_often(depths.as_ref().map_or(0, |d| d.of[&bb]));
        for op_ptr in bb.deref(ctx).iter(ctx) {
            let Some(Ok(target)) =
                resolve_inlinable_target(ctx, op_ptr, metadata, summaries, often)
            else {
                continue;
            };
            if is_in_try(ctx, op_ptr)
                || target == sym
                || summaries[&target].blocker_at(often).is_some()
            {
                continue;
            }
            calls.push(target);
        }
    }
    calls
}

/// The operations of `sym` with every inlinable call inlined in turn, saturating just past the
/// caller limit. Each function is computed once; a call back into a function still being
/// computed adds nothing, so mutual recursion ends.
fn expanded_ops(
    sym: &str,
    summaries: &FxHashMap<String, CalleeSummary>,
    calls: &FxHashMap<String, Vec<String>>,
    expanded: &mut FxHashMap<String, usize>,
    on_path: &mut FxHashSet<String>,
) -> usize {
    if let Some(&ops) = expanded.get(sym) {
        return ops;
    }
    if !on_path.insert(sym.to_owned()) {
        return 0;
    }
    let mut ops = summaries[sym].op_count;
    for callee in &calls[sym] {
        if ops > MAX_CALLER_OPS {
            break;
        }
        ops += expanded_ops(callee, summaries, calls, expanded, on_path);
    }
    let ops = ops.min(MAX_CALLER_OPS + 1);
    on_path.remove(sym);
    expanded.insert(sym.to_owned(), ops);
    ops
}

pub(super) fn summarize_callee(
    ctx: &Context,
    sym: &str,
    func: FuncOp,
    metadata: &ProgramMetadata,
    traps: bool,
    round: Round,
) -> CalleeSummary {
    let requested = inline_requested(ctx, func).filter(|_| round == Round::Requested);
    let blocks: Vec<Ptr<BasicBlock>> = func.get_region(ctx).deref(ctx).iter(ctx).collect();
    let block_count = blocks.len();
    let mut op_count = 0usize;
    let mut has_direct_call = false;
    let mut is_self_recursive = false;
    let mut calls_nothing = true;
    // An entry branch and one block of work. Exclude wrappers whose bodies
    // could grow during this round as their own calls are inlined.
    let mut checked_leaf = round != Round::Direct && block_count <= 2;

    for bb in blocks {
        for op_ptr in bb.deref(ctx).iter(ctx) {
            op_count += usize::from(counts_as_work(ctx, op_ptr, traps));
            if let Some(target) = call_target(ctx, op_ptr, metadata) {
                has_direct_call = true;
                is_self_recursive |= target == sym;
                checked_leaf = false;
                calls_nothing = false;
            } else if Operation::is_op::<JavaInvokeVirtualOp>(op_ptr, ctx)
                || Operation::is_op::<JavaInvokeInterfaceOp>(op_ptr, ctx)
            {
                checked_leaf = false;
                calls_nothing = false;
            }
        }
    }

    // Why the callee is over `max_ops` or `max_blocks`, if it is.
    let oversize = |max_ops: usize, max_blocks: usize| {
        if op_count > max_ops {
            Some(InlineBlocker::CalleeTooLarge {
                operations: op_count,
                limit: max_ops,
            })
        } else {
            (block_count > max_blocks).then_some(InlineBlocker::CalleeTooManyBlocks {
                blocks: block_count,
                limit: max_blocks,
            })
        }
    };
    let size_blocker = oversize(MAX_CALLEE_OPS, MAX_CALLEE_BLOCKS);
    let blocker = if let Some(never) = never_inlined(ctx, sym, func, metadata) {
        Some(never)
    } else if is_self_recursive {
        Some(InlineBlocker::Recursive)
    } else if requested.is_some() {
        None
    } else {
        size_blocker.clone()
    };
    let often_blocker = if calls_nothing && blocker.is_some() && blocker == size_blocker {
        oversize(MAX_OFTEN_LEAF_OPS, MAX_OFTEN_LEAF_BLOCKS)
    } else {
        blocker.clone()
    };

    let loop_with_calls = !calls_nothing && blocker.is_none() && {
        let dom = DomTree::build(ctx, func);
        dom.rpo.iter().any(|&bb| dom.closes_cycle(bb))
    };
    CalleeSummary {
        func,
        op_count,
        has_direct_call,
        loop_with_calls,
        inline_with_check: requested.is_some()
            || (checked_leaf && op_count <= MAX_CHECKED_CALLEE_OPS),
        often_with_check: round != Round::Direct && calls_nothing && often_blocker.is_none(),
        requested,
        blocker,
        often_blocker,
        own_inlines: OwnInlines::default(),
    }
}

/// Whether `op` is a call that stays a call whatever it resolves to: a runtime intrinsic, or a
/// constructor of `Object`, `Record` or a builtin exception on a receiver that is not null.
/// With [`never_inlined`], what every inliner leaves alone.
pub(super) fn is_never_inlined_call(
    ctx: &Context,
    op: Ptr<Operation>,
    metadata: &ProgramMetadata,
) -> bool {
    if let Some(st) = Operation::get_op::<JavaInvokeStaticOp>(op, ctx) {
        let (owner, name, desc) = (st.owner(ctx), st.name(ctx), st.descriptor(ctx));
        crate::lowering::resolve_static_runtime_intrinsic(&owner, &name, &desc).is_some()
    } else if let Some(sp) = Operation::get_op::<JavaInvokeSpecialOp>(op, ctx)
        && !sp.checks_receiver_null(ctx)
        && sp.name(ctx) == "<init>"
    {
        let owner = sp.owner(ctx);
        (owner == "java/lang/Object" || owner == "java/lang/Record") && sp.descriptor(ctx) == "()V"
            || metadata.is_builtin_exception(&owner)
    } else {
        false
    }
}

/// Why the body of `func`, named `sym`, is never inlined, whatever its size and whoever calls
/// it. With [`is_never_inlined_call`], what every inliner leaves alone.
///
/// A callee may throw: its `throw` and `unwind_return` become the caller's, which exits the
/// caller with the same pending exception the call would have returned with. Each inliner
/// refuses a call inside a `try` itself. A callee with its own handler is not inlined.
pub(super) fn never_inlined(
    ctx: &Context,
    sym: &str,
    func: FuncOp,
    metadata: &ProgramMetadata,
) -> Option<InlineBlocker> {
    if sym == metadata.entry_symbol || metadata.clinit_symbols.iter().any(|c| c == sym) {
        Some(InlineBlocker::SpecialCallee)
    } else if has_exception_handler(ctx, func) {
        Some(InlineBlocker::CalleeHasExceptionFlow)
    } else if !returns(ctx, func) {
        // Inlined, it would leave the code after the call with no predecessor.
        Some(InlineBlocker::CalleeNeverReturns)
    } else {
        None
    }
}

fn has_exception_handler(ctx: &Context, func: FuncOp) -> bool {
    func_has_op(ctx, func, |op| {
        Operation::is_op::<JavaCheckExceptionOp>(op, ctx)
            || Operation::is_op::<JavaCatchExceptionOp>(op, ctx)
            || Operation::is_op::<JavaClearExceptionOp>(op, ctx)
    })
}

fn returns(ctx: &Context, func: FuncOp) -> bool {
    func_has_op(ctx, func, |op| Operation::is_op::<JavaReturnOp>(op, ctx))
}

/// The compiled method a call invokes, or why the inliner never takes the call. `None` when the
/// op is not a call the inliner considers.
fn resolve_inlinable_target(
    ctx: &Context,
    op_ptr: Ptr<Operation>,
    metadata: &ProgramMetadata,
    summaries: &FxHashMap<String, CalleeSummary>,
    often: bool,
) -> Option<Result<String, InlineBlocker>> {
    if is_never_inlined_call(ctx, op_ptr, metadata) {
        return None;
    }
    if let Some(sp) = Operation::get_op::<JavaInvokeSpecialOp>(op_ptr, ctx)
        && sp.checks_receiver_null(ctx)
    {
        let sym = call_target(ctx, op_ptr, metadata)?;
        let summary = summaries.get(&sym)?;
        return Some(
            if summary.inline_with_check || often && summary.often_with_check {
                Ok(sym)
            } else {
                Err(InlineBlocker::ReceiverMayBeNull)
            },
        );
    }
    call_target(ctx, op_ptr, metadata)
        .filter(|sym| summaries.contains_key(sym))
        .map(Ok)
}

/// Symbol of the compiled method a static or special call invokes, through the shared resolver.
pub(super) fn call_target(
    ctx: &Context,
    op_ptr: Ptr<Operation>,
    metadata: &ProgramMetadata,
) -> Option<String> {
    if let Some(copy) = call_copy(ctx, op_ptr) {
        return Some(copy);
    }
    let target = if let Some(st) = Operation::get_op::<JavaInvokeStaticOp>(op_ptr, ctx) {
        metadata.static_call_target(&st.owner(ctx), &st.name(ctx), &st.descriptor(ctx))
    } else if let Some(sp) = Operation::get_op::<JavaInvokeSpecialOp>(op_ptr, ctx) {
        metadata.special_call_target(&sp.owner(ctx), &sp.name(ctx), &sp.descriptor(ctx))
    } else {
        None
    }?;
    (!target.method.is_runtime).then(|| target.method.symbol.clone())
}

/// The copy a static call names, if it has one.
pub(crate) fn call_copy(ctx: &Context, op: Ptr<Operation>) -> Option<String> {
    Operation::get_op::<JavaInvokeStaticOp>(op, ctx)?.copy(ctx)
}

/// Whether [`copy_func`] and [`inline_call_site`] can copy the body of `func`: it has no
/// exception handler, and it returns.
pub(super) fn can_copy(ctx: &Context, func: FuncOp) -> bool {
    !has_exception_handler(ctx, func) && returns(ctx, func)
}

/// A new function `name` with the body and attributes of `func`, whose ops stand for the same
/// method, lines and frames. It takes parameters of the types `extra` after those of `func`,
/// which the body does not use. [`can_copy`] must hold.
pub(super) fn copy_func(
    ctx: &mut Context,
    module: ModuleOp,
    func: FuncOp,
    name: &str,
    extra: &[TypeHandle],
    provenance: &mut OpProvenance<'_>,
) -> FuncOp {
    let ty = TypedHandle::<FunctionType>::from_handle(func.get_type(ctx), ctx)
        .expect("a function has a function type");
    let (mut params, results) = {
        let ty = ty.deref(ctx);
        (ty.arg_types().clone(), ty.res_types().clone())
    };
    params.extend_from_slice(extra);
    let ty = FunctionType::get(ctx, params, results);
    let copy = FuncOp::new(
        ctx,
        name.try_into().expect("a symbol with a suffix is a symbol"),
        ty,
    );
    let original = func.get_symbol_name(ctx).to_string();
    let attributes = func.get_operation().deref(ctx).attributes.clone();
    let symbol_name = copy.get_symbol_name(ctx);
    let type_attr = copy
        .get_attr_builtin_func_type(ctx)
        .expect("a new function has a type")
        .clone();
    copy.get_operation().deref_mut(ctx).attributes = attributes;
    copy.set_symbol_name(ctx, symbol_name);
    copy.set_attr_builtin_func_type(ctx, type_attr);
    set_copy_of(ctx, copy, &original);

    let dom = DomTree::build(ctx, func);
    let entry = copy.get_entry_block(ctx);
    let mut bb_map: FxHashMap<Ptr<BasicBlock>, Ptr<BasicBlock>> = FxHashMap::default();
    let mut val_map: FxHashMap<Value, Value> = FxHashMap::default();
    let mut anchor = entry;
    for (index, &src) in dom.rpo.iter().enumerate() {
        let args: Vec<Value> = src.deref(ctx).arguments().collect();
        let dst = if index == 0 {
            entry
        } else {
            let tys = args.iter().map(|v| v.get_type(ctx)).collect();
            let dst = BasicBlock::new(ctx, None, tys);
            dst.insert_after(ctx, anchor);
            anchor = dst;
            dst
        };
        let copied: Vec<Value> = dst.deref(ctx).arguments().collect();
        val_map.extend(args.into_iter().zip(copied));
        bb_map.insert(src, dst);
    }
    for &src in &dom.rpo {
        let dst = bb_map[&src];
        let ops: Vec<Ptr<Operation>> = src.deref(ctx).iter(ctx).collect();
        for op in ops {
            let new = if Operation::is_op::<JavaReturnOp>(op, ctx) {
                let value = (op.deref(ctx).get_num_operands() == 1)
                    .then(|| map_val(ctx, op.deref(ctx).get_operand(0), &val_map));
                let ret = JavaReturnOp::new(ctx, value).get_operation();
                ret.insert_at_back(dst, ctx);
                ret
            } else {
                clone_java_op(ctx, op, dst, &mut val_map, &bb_map, 0)
            };
            provenance.replace(op, new);
        }
    }
    let method = provenance.func_methods[&original].clone();
    provenance.func_methods.insert(name.to_owned(), method);
    if provenance.frames.synthesized.contains(&original) {
        provenance.frames.synthesized.insert(name.to_owned());
    }
    if let Some(&site) = provenance.frames.adapters.get(&original) {
        provenance.frames.adapters.insert(name.to_owned(), site);
    }
    module.append_operation(ctx, copy.get_operation(), 0);
    copy
}

pub(super) fn count_func_ops(ctx: &Context, func: FuncOp, traps: bool) -> usize {
    let mut total = 0;
    for bb in func.get_region(ctx).deref(ctx).iter(ctx) {
        total += bb
            .deref(ctx)
            .iter(ctx)
            .filter(|&op| counts_as_work(ctx, op, traps))
            .count();
    }
    total
}

/// Whether `op` counts toward the size limits. A dispatch, return, fold or fact check does not,
/// so the inliner decides the same with or without the marks, and with or without proof checks.
/// Nor does a program entry, so a program that can register a hook inlines the same calls.
/// Nor does a receiver check, which is part of the call after it.
/// Fact checks exist only when `traps` is set, so other builds skip testing for them.
pub(super) fn counts_as_work(ctx: &Context, op: Ptr<Operation>, traps: bool) -> bool {
    !Operation::is_op::<JavaDispatchCheckOp>(op, ctx)
        && !Operation::is_op::<JavaProgramEntryOp>(op, ctx)
        && !Operation::is_op::<JavaCheckReceiverOp>(op, ctx)
        && !Operation::is_op::<JavaNonnullReturnCheckOp>(op, ctx)
        && !Operation::is_op::<JavaNonnullFoldCheckOp>(op, ctx)
        && !Operation::is_op::<JavaCastProofCheckOp>(op, ctx)
        && !Operation::is_op::<JavaInstanceOfFoldCheckOp>(op, ctx)
        && !Operation::is_op::<JavaInitClassCheckOp>(op, ctx)
        && !Operation::is_op::<JavaWalkClaimOp>(op, ctx)
        && !Operation::is_op::<JavaLoadCheckOp>(op, ctx)
        && !(traps
            && (Operation::is_op::<JavaParamFactCheckOp>(op, ctx)
                || Operation::is_op::<JavaFieldFactCheckOp>(op, ctx)
                || Operation::is_op::<JavaFieldValueFactCheckOp>(op, ctx)))
}

#[allow(
    clippy::too_many_arguments,
    reason = "The call site, the callee, and what the copied ops are recorded in."
)]
pub(super) fn inline_call_site(
    ctx: &mut Context,
    caller_func: FuncOp,
    call_bb: Ptr<BasicBlock>,
    call_op: Ptr<Operation>,
    callee_func: FuncOp,
    callee_sym: &str,
    slot_offset: u16,
    provenance: &mut OpProvenance<'_>,
    param_facts: Option<&FieldFacts<'_>>,
    marks_entries: bool,
    mut copies_records: Option<&mut DecisionLog>,
) -> Vec<(Ptr<BasicBlock>, u32)> {
    let caller_region = caller_func.get_region(ctx);
    let returns_nonnull = crate::opt::null_check::returns_nonnull(ctx, callee_func);

    let call_args: Vec<Value> = call_op.deref(ctx).operands().collect();
    let call_res_ty = if call_op.deref(ctx).get_num_results() > 0 {
        Some(call_op.deref(ctx).get_result(0).get_type(ctx))
    } else {
        None
    };

    // Split `call_bb` after `call_op` into `call_bb` (prefix) and `cont_bb` (suffix).
    let cont_arg_tys = call_res_ty.into_iter().collect();
    let cont_bb = BasicBlock::new(ctx, None, cont_arg_tys);

    let ops_in_bb: Vec<Ptr<Operation>> = call_bb.deref(ctx).iter(ctx).collect();
    let call_pos = ops_in_bb
        .iter()
        .position(|&p| p == call_op)
        .expect("call_op must exist in call_bb");
    for &tail_op in &ops_in_bb[call_pos + 1..] {
        tail_op.unlink(ctx);
        tail_op.insert_at_back(cont_bb, ctx);
    }

    if call_res_ty.is_some() {
        let old_res = call_op.deref(ctx).get_result(0);
        let cont_arg = cont_bb.deref(ctx).get_argument(0);
        old_res.replace_all_uses_with(ctx, &cont_arg);
    }

    // Clone callee blocks into caller_region in RPO order right after `call_bb`, followed by `cont_bb`.
    let callee_dom = DomTree::build(ctx, callee_func);
    let callee_depths = callee_dom.loop_depths();
    let callee_blocks: &[Ptr<BasicBlock>] = &callee_dom.rpo;
    assert!(!callee_blocks.is_empty(), "callee must have an entry block");

    let mut bb_map: FxHashMap<Ptr<BasicBlock>, Ptr<BasicBlock>> = FxHashMap::default();
    let mut val_map: FxHashMap<Value, Value> = FxHashMap::default();
    let mut insert_anchor = call_bb;

    for (b_idx, &src_bb) in callee_blocks.iter().enumerate() {
        if b_idx == 0 {
            let dst_bb = BasicBlock::new(ctx, None, vec![]);
            dst_bb.insert_after(ctx, insert_anchor);
            insert_anchor = dst_bb;
            let callee_params: Vec<Value> = src_bb.deref(ctx).arguments().collect();
            assert_eq!(
                callee_params.len(),
                call_args.len(),
                "callee parameter count must match call operand count"
            );
            for (param, arg) in callee_params.into_iter().zip(&call_args) {
                let param_ty = param.get_type(ctx);
                let mapped = if arg.get_type(ctx) != param_ty
                    && arg.get_type(ctx).deref(ctx).is::<JavaRefType>()
                    && param_ty.deref(ctx).is::<JavaRefType>()
                {
                    let up = JavaUpcastOp::new(ctx, *arg, param_ty);
                    up.get_operation().insert_at_back(dst_bb, ctx);
                    up.get_result(ctx)
                } else {
                    *arg
                };
                val_map.insert(param, mapped);
            }
            if let Some(special) = Operation::get_op::<JavaInvokeSpecialOp>(call_op, ctx)
                && special.receiver_proven_nonnull(ctx)
            {
                let check = JavaNonnullFoldCheckOp::for_receiver(ctx, call_args[0]);
                check.get_operation().insert_at_back(dst_bb, ctx);
                provenance.replace(call_op, check.get_operation());
            }
            for &index in param_facts.map_or(&[][..], |f| f.nonnull_params(callee_sym)) {
                if !call_args[index]
                    .get_type(ctx)
                    .deref(ctx)
                    .is::<JavaRefType>()
                {
                    continue;
                }
                let check = JavaParamFactCheckOp::new(
                    ctx,
                    call_args[index],
                    format!("parameter {index} of {callee_sym}"),
                );
                check.get_operation().insert_at_back(dst_bb, ctx);
                provenance.replace(call_op, check.get_operation());
            }
            bb_map.insert(src_bb, dst_bb);
        } else {
            let arg_tys: Vec<_> = src_bb
                .deref(ctx)
                .arguments()
                .map(|v| v.get_type(ctx))
                .collect();
            let dst_bb = BasicBlock::new(ctx, None, arg_tys);
            dst_bb.insert_after(ctx, insert_anchor);
            insert_anchor = dst_bb;
            let src_args: Vec<Value> = src_bb.deref(ctx).arguments().collect();
            let dst_args: Vec<Value> = dst_bb.deref(ctx).arguments().collect();
            for (s, d) in src_args.into_iter().zip(dst_args) {
                val_map.insert(s, d);
            }
            bb_map.insert(src_bb, dst_bb);
        }
    }
    cont_bb.insert_after(ctx, insert_anchor);
    let _ = caller_region;

    if let Some(sp) = Operation::get_op::<JavaInvokeSpecialOp>(call_op, ctx)
        && sp.checks_receiver_null(ctx)
    {
        // The receiver check belongs to the caller, before any part of the callee.
        let check = JavaNullCheckOp::new(ctx, call_args[0]);
        check.get_operation().insert_at_back(call_bb, ctx);
        provenance.replace(call_op, check.get_operation());
    }
    let caller_sym = caller_func.get_symbol_name(ctx).to_string();
    let call = provenance.call(call_op, &caller_sym);
    if marks_entries {
        mark_program_entry(ctx, call_bb, callee_func, callee_sym, &call, provenance);
    }
    let callee_entry_dst = bb_map[&callee_blocks[0]];
    let jump_in = JavaBrOp::new(ctx, callee_entry_dst, vec![]);
    jump_in.get_operation().insert_at_back(call_bb, ctx);
    Operation::erase(call_op, ctx);

    for &src_bb in callee_blocks {
        let dst_bb = bb_map[&src_bb];
        let src_ops: Vec<Ptr<Operation>> = src_bb.deref(ctx).iter(ctx).collect();
        for src_op in src_ops {
            if Operation::is_op::<JavaReturnOp>(src_op, ctx) {
                let ret_args = if src_op.deref(ctx).get_num_operands() == 1 {
                    let raw = map_val(ctx, src_op.deref(ctx).get_operand(0), &val_map);
                    if returns_nonnull {
                        let check = JavaNonnullReturnCheckOp::new(ctx, raw, callee_sym.to_owned());
                        check.get_operation().insert_at_back(dst_bb, ctx);
                        provenance.copy_from(src_op, callee_sym, check.get_operation(), &call);
                    }
                    if let Some(expected_ty) = call_res_ty {
                        if raw.get_type(ctx) != expected_ty
                            && raw.get_type(ctx).deref(ctx).is::<JavaRefType>()
                            && expected_ty.deref(ctx).is::<JavaRefType>()
                        {
                            let up = JavaUpcastOp::new(ctx, raw, expected_ty);
                            up.get_operation().insert_at_back(dst_bb, ctx);
                            vec![up.get_result(ctx)]
                        } else {
                            vec![raw]
                        }
                    } else {
                        vec![]
                    }
                } else {
                    vec![]
                };
                let br = JavaBrOp::new(ctx, cont_bb, ret_args);
                br.get_operation().insert_at_back(dst_bb, ctx);
                continue;
            }

            let copy = clone_java_op(ctx, src_op, dst_bb, &mut val_map, &bb_map, slot_offset);
            provenance.copy_from(src_op, callee_sym, copy, &call);
            if let Some(log) = copies_records.as_deref_mut() {
                log.copy_call(src_op, copy);
            }
        }
    }

    // The blocks added to the caller, each with its loop depth inside the callee.
    bb_map
        .iter()
        .map(|(src, &dst)| (dst, callee_depths[src]))
        .chain([(cont_bb, 0)])
        .collect()
}

/// Puts a `java.program_entry` at the back of `call_bb` when `call` enters program code from
/// library code, or from a function with no frame of its own, whose callers are unknown. It goes
/// before the jump into the callee, in the caller's block, so it stays whatever the optimizer
/// leaves of the callee, and it runs once each time the callee is entered. It stands in the
/// callee's frame at the callee's first line.
///
/// An adapter that a program created for a lambda or method reference is entered the same way,
/// though it has no frame. Its entry stands in the method that created it, at the line of the
/// site. It is marked even when the adapter holds an entry of its own, because an entry inside
/// the body can sit on one path only, and this one stands in the caller's block on every path
/// into the body.
fn mark_program_entry(
    ctx: &mut Context,
    call_bb: Ptr<BasicBlock>,
    callee_func: FuncOp,
    callee_sym: &str,
    call: &CallProvenance,
    provenance: &mut OpProvenance<'_>,
) {
    let chains = &provenance.frames.chains;
    let from_library = call
        .chain
        .is_none_or(|chain| is_library_class(&chains.method(chains.get(chain).method).class));
    let callee = &provenance.func_methods[callee_sym];
    let adapter = provenance.frames.adapters.get(callee_sym).copied();
    if !from_library
        || (adapter.is_none() && provenance.frames.synthesized.contains(callee_sym))
        || is_library_class(&callee.class)
    {
        return;
    }
    let callee = callee.clone();
    let first_line = adapter.unwrap_or_else(|| {
        callee_func
            .get_region(ctx)
            .deref(ctx)
            .iter(ctx)
            .flat_map(|bb| bb.deref(ctx).iter(ctx).collect::<Vec<_>>())
            .filter(|op| !provenance.methods.contains_key(op))
            .find_map(|op| provenance.locations.get(&op).copied())
            .unwrap_or(BytecodeSite {
                bytecode_offset: 0,
                line: None,
            })
    });
    let entry = JavaProgramEntryOp::new(ctx).get_operation();
    entry.insert_at_back(call_bb, ctx);
    provenance.locations.insert(entry, first_line);
    provenance.methods.insert(entry, callee);
    if let Some(chain) = call.chain {
        provenance.frames.callers.insert(entry, chain);
    }
}

fn map_val(ctx: &Context, v: Value, val_map: &FxHashMap<Value, Value>) -> Value {
    *val_map.get(&v).unwrap_or_else(|| {
        panic!(
            "callee SSA value missing in val_map during inlining (type {:?})",
            v.get_type(ctx)
        )
    })
}

fn clone_java_op(
    ctx: &mut Context,
    src_op: Ptr<Operation>,
    dst_bb: Ptr<BasicBlock>,
    val_map: &mut FxHashMap<Value, Value>,
    bb_map: &FxHashMap<Ptr<BasicBlock>, Ptr<BasicBlock>>,
    slot_offset: u16,
) -> Ptr<Operation> {
    let opds: Vec<Value> = src_op
        .deref(ctx)
        .operands()
        .map(|v| map_val(ctx, v, val_map))
        .collect();
    let res_ty = if src_op.deref(ctx).get_num_results() > 0 {
        Some(src_op.deref(ctx).get_result(0).get_type(ctx))
    } else {
        None
    };
    let declared_type = || res_ty.expect("an op of this kind has a result");

    let new_op_ptr: Ptr<Operation> = if let Some(op) =
        Operation::get_op::<JavaConstIntOp>(src_op, ctx)
    {
        JavaConstIntOp::new(ctx, op.value(ctx)).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaConstLongOp>(src_op, ctx) {
        JavaConstLongOp::new(ctx, op.value(ctx)).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaConstFloatOp>(src_op, ctx) {
        let bits = op.bits(ctx);
        JavaConstFloatOp::new(ctx, f32::from_bits(bits)).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaConstDoubleOp>(src_op, ctx) {
        let bits = op.bits(ctx);
        JavaConstDoubleOp::new(ctx, f64::from_bits(bits)).get_operation()
    } else if Operation::is_op::<JavaConstNullOp>(src_op, ctx) {
        JavaConstNullOp::new(ctx).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaConstStringOp>(src_op, ctx) {
        JavaConstStringOp::new(ctx, op.units(ctx)).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaConstClassOp>(src_op, ctx) {
        JavaConstClassOp::new(ctx, op.class_name(ctx)).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaConstPrimitiveClassOp>(src_op, ctx) {
        JavaConstPrimitiveClassOp::new(ctx, op.descriptor(ctx)).get_operation()
    } else if Operation::is_op::<JavaUpcastOp>(src_op, ctx) {
        JavaUpcastOp::new(ctx, opds[0], declared_type()).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaLocalLoadOp>(src_op, ctx) {
        JavaLocalLoadOp::new(ctx, op.slot(ctx) + slot_offset, declared_type()).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaLocalStoreOp>(src_op, ctx) {
        JavaLocalStoreOp::new(ctx, op.slot(ctx) + slot_offset, opds[0]).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaBinOp>(src_op, ctx) {
        JavaBinOp::new(ctx, op.kind(ctx), opds[0], opds[1], declared_type()).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaUnaryOp>(src_op, ctx) {
        JavaUnaryOp::new(ctx, op.kind(ctx), opds[0], declared_type()).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaViewLoadOp>(src_op, ctx) {
        let (kind, order) = (op.elem_kind(ctx), op.order(ctx));
        let bound = op.bound(ctx);
        JavaViewLoadOp::new(ctx, kind, order, bound, opds[0], opds[1], declared_type())
            .get_operation()
    } else if let Some(op) = Operation::get_op::<JavaViewStoreOp>(src_op, ctx) {
        let (kind, order) = (op.elem_kind(ctx), op.order(ctx));
        let bound = op.bound(ctx);
        JavaViewStoreOp::new(ctx, kind, order, bound, opds[0], opds[1], opds[2]).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaNativeLoadOp>(src_op, ctx) {
        JavaNativeLoadOp::new(ctx, op.kind(ctx), opds[0], opds[1], declared_type()).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaNativeStoreOp>(src_op, ctx) {
        JavaNativeStoreOp::new(ctx, op.kind(ctx), opds[0], opds[1], opds[2]).get_operation()
    } else if Operation::is_op::<JavaHeapBaseOp>(src_op, ctx) {
        JavaHeapBaseOp::new(ctx, opds[0], declared_type()).get_operation()
    } else if Operation::is_op::<JavaHeapOnlyOp>(src_op, ctx) {
        JavaHeapOnlyOp::new(ctx, opds[0], declared_type()).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaCCallOp>(src_op, ctx) {
        JavaCCallOp::new(ctx, &op.signature(ctx), opds[0], opds[1..].to_vec(), res_ty)
            .get_operation()
    } else if let Some(op) = Operation::get_op::<JavaICmpOp>(src_op, ctx) {
        let cloned = JavaICmpOp::new(ctx, op.pred(ctx), opds[0], opds[1]);
        if let Some(expected) = op.folded_value(ctx) {
            cloned.set_folded_value(ctx, expected);
        }
        cloned.get_operation()
    } else if let Some(op) = Operation::get_op::<JavaRefCmpOp>(src_op, ctx) {
        JavaRefCmpOp::new(ctx, op.pred(ctx), opds[0], opds[1]).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaNewOp>(src_op, ctx) {
        JavaNewOp::new(ctx, op.class_name(ctx)).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaInitClassOp>(src_op, ctx) {
        JavaInitClassOp::new(ctx, op.class_name(ctx)).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaEnumLabelOp>(src_op, ctx) {
        JavaEnumLabelOp::new(ctx, op.class_name(ctx), op.name(ctx)).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaGetFieldOp>(src_op, ctx) {
        let nonnull = op.is_nonnull(ctx);
        let value_nonnull = op.is_value_nonnull(ctx);
        let cloned = JavaGetFieldOp::new(
            ctx,
            opds[0],
            op.owner(ctx),
            op.name(ctx),
            op.descriptor(ctx),
            declared_type(),
        );
        if nonnull {
            cloned.set_nonnull(ctx, true);
        }
        if value_nonnull {
            cloned.set_value_nonnull(ctx);
        }
        cloned.get_operation()
    } else if let Some(op) = Operation::get_op::<JavaPutFieldOp>(src_op, ctx) {
        let nonnull = op.is_nonnull(ctx);
        let cloned = JavaPutFieldOp::new(
            ctx,
            opds[0],
            opds[1],
            op.owner(ctx),
            op.name(ctx),
            op.descriptor(ctx),
        );
        if nonnull {
            cloned.set_nonnull(ctx, true);
        }
        cloned.get_operation()
    } else if let Some(op) = Operation::get_op::<JavaGetStaticOp>(src_op, ctx) {
        let nonnull = op.is_nonnull(ctx);
        let cloned = JavaGetStaticOp::new(
            ctx,
            op.owner(ctx),
            op.name(ctx),
            op.descriptor(ctx),
            declared_type(),
        );
        if nonnull {
            cloned.set_nonnull(ctx, true);
        }
        cloned.get_operation()
    } else if let Some(op) = Operation::get_op::<JavaPutStaticOp>(src_op, ctx) {
        JavaPutStaticOp::new(
            ctx,
            op.owner(ctx),
            op.name(ctx),
            op.descriptor(ctx),
            opds[0],
        )
        .get_operation()
    } else if let Some(op) = Operation::get_op::<JavaHasClassOp>(src_op, ctx) {
        JavaHasClassOp::new(ctx, opds[0], op.class(ctx)).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaInstanceOfOp>(src_op, ctx) {
        JavaInstanceOfOp::new(ctx, opds[0], op.target(ctx)).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaCheckCastOp>(src_op, ctx) {
        JavaCheckCastOp::new(ctx, opds[0], op.target(ctx)).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaCheckReceiverOp>(src_op, ctx) {
        JavaCheckReceiverOp::new(ctx, opds[0], op.interface(ctx), op.rule(ctx)).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaNewArrayOp>(src_op, ctx) {
        let desc = declared_type()
            .deref(ctx)
            .downcast_ref::<JavaRefType>()
            .expect("new_array result must be JavaRefType")
            .descriptor()
            .to_owned();
        JavaNewArrayOp::new(ctx, op.elem_kind(ctx), opds[0], desc).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaArrayLengthOp>(src_op, ctx) {
        let nonnull = op.is_nonnull(ctx);
        let cloned = JavaArrayLengthOp::new(ctx, opds[0]);
        if nonnull {
            cloned.set_nonnull(ctx, true);
        }
        cloned.get_operation()
    } else if let Some(op) = Operation::get_op::<JavaArrayGetOp>(src_op, ctx) {
        let nonnull = op.is_nonnull(ctx);
        let inbounds = op.is_inbounds(ctx);
        let cloned = JavaArrayGetOp::new(ctx, op.elem_kind(ctx), opds[0], opds[1], declared_type());
        if nonnull {
            cloned.set_nonnull(ctx, true);
        }
        if inbounds {
            cloned.set_inbounds(ctx, true);
        }
        cloned.get_operation()
    } else if let Some(op) = Operation::get_op::<JavaArraySetOp>(src_op, ctx) {
        let nonnull = op.is_nonnull(ctx);
        let inbounds = op.is_inbounds(ctx);
        let store_safe = op.is_store_safe(ctx);
        let cloned = JavaArraySetOp::new(ctx, op.elem_kind(ctx), opds[0], opds[1], opds[2]);
        if nonnull {
            cloned.set_nonnull(ctx, true);
        }
        if inbounds {
            cloned.set_inbounds(ctx, true);
        }
        if store_safe {
            cloned.set_store_safe(ctx, true);
        }
        cloned.get_operation()
    } else if let Some(op) = Operation::get_op::<JavaInvokeStaticOp>(src_op, ctx) {
        let cloned = JavaInvokeStaticOp::new(
            ctx,
            op.owner(ctx),
            op.name(ctx),
            op.descriptor(ctx),
            opds,
            res_ty,
        );
        if let Some(copy) = op.copy(ctx) {
            cloned.set_copy(ctx, copy);
        }
        cloned.get_operation()
    } else if let Some(op) = Operation::get_op::<JavaInvokeSpecialOp>(src_op, ctx) {
        let check_null = op.checks_receiver_null(ctx);
        let proven = op.receiver_proven_nonnull(ctx);
        let cloned = JavaInvokeSpecialOp::new(
            ctx,
            op.owner(ctx),
            op.name(ctx),
            op.descriptor(ctx),
            opds,
            res_ty,
        );
        if check_null {
            cloned.set_check_receiver_null(ctx, true);
        } else if proven {
            cloned.set_receiver_proven_nonnull(ctx);
        }
        if let Some(interface) = op.receiver_interface(ctx) {
            cloned.set_receiver_interface(ctx, interface);
        }
        cloned.get_operation()
    } else if let Some(op) = Operation::get_op::<JavaInvokeVirtualOp>(src_op, ctx) {
        let nonnull = op.is_nonnull(ctx);
        let cloned = JavaInvokeVirtualOp::new(
            ctx,
            op.owner(ctx),
            op.name(ctx),
            op.descriptor(ctx),
            opds,
            res_ty,
        );
        if nonnull {
            cloned.set_nonnull(ctx, true);
        }
        cloned.get_operation()
    } else if let Some(op) = Operation::get_op::<JavaInvokeInterfaceOp>(src_op, ctx) {
        let nonnull = op.is_nonnull(ctx);
        let cloned = JavaInvokeInterfaceOp::new(
            ctx,
            op.owner(ctx),
            op.name(ctx),
            op.descriptor(ctx),
            opds,
            res_ty,
        );
        if nonnull {
            cloned.set_nonnull(ctx, true);
        }
        cloned.get_operation()
    } else if let Some(op) = Operation::get_op::<JavaMultiNewArrayOp>(src_op, ctx) {
        JavaMultiNewArrayOp::new(ctx, opds, op.descriptor(ctx)).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaDispatchCheckOp>(src_op, ctx) {
        JavaDispatchCheckOp::new(ctx, opds[0], op.call(ctx)).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaNonnullReturnCheckOp>(src_op, ctx) {
        JavaNonnullReturnCheckOp::new(ctx, opds[0], op.method(ctx)).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaNonnullFoldCheckOp>(src_op, ctx) {
        op.copy_on(ctx, opds[0]).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaParamFactCheckOp>(src_op, ctx) {
        JavaParamFactCheckOp::new(ctx, opds[0], op.param(ctx)).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaFieldFactCheckOp>(src_op, ctx) {
        JavaFieldFactCheckOp::new(
            ctx,
            opds[0],
            op.owner(ctx),
            op.name(ctx),
            op.descriptor(ctx),
        )
        .get_operation()
    } else if let Some(op) = Operation::get_op::<JavaFieldValueFactCheckOp>(src_op, ctx) {
        JavaFieldValueFactCheckOp::new(ctx, opds[0], op.field(ctx)).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaCastProofCheckOp>(src_op, ctx) {
        JavaCastProofCheckOp::new(ctx, opds[0], op.target(ctx)).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaInstanceOfFoldCheckOp>(src_op, ctx) {
        JavaInstanceOfFoldCheckOp::new(ctx, opds[0], op.target(ctx), op.expected(ctx))
            .get_operation()
    } else if let Some(op) = Operation::get_op::<JavaInitClassCheckOp>(src_op, ctx) {
        JavaInitClassCheckOp::new(ctx, op.class_name(ctx)).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaWalkClaimOp>(src_op, ctx) {
        JavaWalkClaimOp::new(ctx, &op.one_started(ctx)).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaNullCheckOp>(src_op, ctx) {
        let nonnull = op.is_nonnull(ctx);
        let cloned = JavaNullCheckOp::new(ctx, opds[0]);
        if nonnull {
            cloned.set_nonnull(ctx, true);
        }
        cloned.get_operation()
    } else if Operation::is_op::<JavaProgramEntryOp>(src_op, ctx) {
        JavaProgramEntryOp::new(ctx).get_operation()
    } else if Operation::is_op::<JavaMonitorEnterOp>(src_op, ctx) {
        JavaMonitorEnterOp::new(ctx, opds[0]).get_operation()
    } else if Operation::is_op::<JavaMonitorExitOp>(src_op, ctx) {
        JavaMonitorExitOp::new(ctx, opds[0]).get_operation()
    } else if Operation::is_op::<JavaThrowOp>(src_op, ctx) {
        let throw = JavaThrowOp::new(ctx, opds[0]);
        if Operation::get_op::<JavaThrowOp>(src_op, ctx).is_some_and(|op| op.is_nonnull(ctx)) {
            throw.set_nonnull(ctx);
        }
        throw.get_operation()
    } else if Operation::is_op::<JavaUnwindReturnOp>(src_op, ctx) {
        JavaUnwindReturnOp::new(ctx).get_operation()
    } else if Operation::is_op::<JavaBrOp>(src_op, ctx) {
        let target = bb_map[&src_op.deref(ctx).get_successor(0)];
        JavaBrOp::new(ctx, target, opds).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaCondBrOp>(src_op, ctx) {
        let cond = opds[0];
        let true_bb = bb_map[&src_op.deref(ctx).get_successor(0)];
        let false_bb = bb_map[&src_op.deref(ctx).get_successor(1)];
        let true_args: Vec<Value> = op
            .successor_operands(ctx, 0)
            .into_iter()
            .map(|v| map_val(ctx, v, val_map))
            .collect();
        let false_args: Vec<Value> = op
            .successor_operands(ctx, 1)
            .into_iter()
            .map(|v| map_val(ctx, v, val_map))
            .collect();
        JavaCondBrOp::new(ctx, cond, true_bb, true_args, false_bb, false_args).get_operation()
    } else if let Some(op) = Operation::get_op::<JavaSwitchOp>(src_op, ctx) {
        let key = opds[0];
        let case_keys = op.case_keys(ctx);
        let succs: Vec<Ptr<BasicBlock>> = src_op.deref(ctx).successors().collect();
        let default_bb = bb_map[&succs[0]];
        let cases: Vec<(i32, Ptr<BasicBlock>)> = case_keys
            .into_iter()
            .zip(succs.into_iter().skip(1))
            .map(|(k, b)| (k, bb_map[&b]))
            .collect();
        let stack_args: Vec<Value> = op
            .successor_operands(ctx, 0)
            .into_iter()
            .map(|v| map_val(ctx, v, val_map))
            .collect();
        JavaSwitchOp::new(ctx, key, default_bb, cases, stack_args).get_operation()
    } else {
        panic!(
            "unexpected op in inlinable callee: {}",
            Operation::get_opid(src_op, ctx)
        );
    };

    new_op_ptr.insert_at_back(dst_bb, ctx);
    if res_ty.is_some() {
        let old_res = src_op.deref(ctx).get_result(0);
        let new_res = new_op_ptr.deref(ctx).get_result(0);
        val_map.insert(old_res, new_res);
    }
    new_op_ptr
}

#[cfg(test)]
mod tests {
    use brolga_frontend::{Frame, MethodId, java_dialect::JavaBrOp};
    use pliron::{builtin::types::FunctionType, linked_list::ContainsLinkedList};

    use super::*;

    /// An adapter function whose body holds a program entry in a block that only some path would
    /// reach, called from `call_bb`, which is returned with the entries it ends up holding.
    fn entries_at_call_of_adapter_made_in(
        host_class: &str,
        caller_chain: bool,
    ) -> Vec<BytecodeSite> {
        let ctx = &mut Context::new();
        let fn_ty = FunctionType::get(ctx, vec![], vec![]);
        let callee = FuncOp::new(ctx, "adapter".try_into().expect("a valid name"), fn_ty);
        let head = callee.get_entry_block(ctx);
        let inner = BasicBlock::new(ctx, None, vec![]);
        inner.insert_at_back(callee.get_region(ctx), ctx);
        JavaBrOp::new(ctx, inner, vec![])
            .get_operation()
            .insert_at_back(head, ctx);
        JavaProgramEntryOp::new(ctx)
            .get_operation()
            .insert_at_back(inner, ctx);
        let call_bb = BasicBlock::new(ctx, None, vec![]);

        let host = MethodId {
            class: host_class.to_owned(),
            name: "main".to_owned(),
            descriptor: "()V".to_owned(),
        };
        let mut locations = FxHashMap::default();
        let mut methods = FxHashMap::default();
        let mut func_methods = FxHashMap::from_iter([("adapter".to_owned(), host.clone())]);
        let mut frames = brolga_frontend::OpFrames::default();
        frames.synthesized.insert("adapter".to_owned());
        frames.adapters.insert(
            "adapter".to_owned(),
            BytecodeSite {
                bytecode_offset: 3,
                line: Some(9),
            },
        );
        let caller = frames.chains.method_index(&MethodId {
            class: "Caller".to_owned(),
            name: "run".to_owned(),
            descriptor: "()V".to_owned(),
        });
        let chain = caller_chain.then(|| {
            frames.chains.intern(Frame {
                method: caller,
                line: Some(1),
                caller: None,
                message: None,
            })
        });
        let mut provenance = OpProvenance {
            locations: &mut locations,
            methods: &mut methods,
            func_methods: &mut func_methods,
            frames: &mut frames,
        };
        let call = CallProvenance {
            site: None,
            method: host,
            callers: None,
            chain,
        };
        mark_program_entry(ctx, call_bb, callee, "adapter", &call, &mut provenance);
        call_bb
            .deref(ctx)
            .iter(ctx)
            .map(|op| {
                assert!(Operation::is_op::<JavaProgramEntryOp>(op, ctx));
                locations[&op]
            })
            .collect()
    }

    /// An entry inside the adapter's body may sit on one path only, so the call into a program
    /// adapter from a function with no frame gets its own, at the site that made the adapter.
    #[test]
    fn a_program_adapter_gets_an_entry_at_its_call_whatever_its_body_holds() {
        let entries = entries_at_call_of_adapter_made_in("Host", false);
        assert_eq!(entries.len(), 1);
        assert_eq!(entries[0].line, Some(9));
    }

    /// A call from program code is polled by the program's own frame, and an adapter a library
    /// made is library code, so neither gets an entry.
    #[test]
    fn a_call_from_program_code_or_into_a_library_adapter_gets_no_entry() {
        assert!(entries_at_call_of_adapter_made_in("Host", true).is_empty());
        assert!(entries_at_call_of_adapter_made_in("java/util/Host", false).is_empty());
    }
}
