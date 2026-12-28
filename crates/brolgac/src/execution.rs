//! How compiled programs execute, for the passes that rely on it. Each fact is an enum with one
//! variant. A pass that relies on a fact matches on it, so adding a variant stops every such pass
//! from compiling until it handles the new case.

/// When class initializers run.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ClassInit {
    /// Each class is initialized at its first use (JLS 12.4.1): a `java.init_class` guard
    /// precedes every `new`, static field access and static call whose class needs it, unless
    /// the class is known to have started initializing there. A guard can run arbitrary code.
    /// Classes whose initializer is proven unobservable, and the runtime's own classes, are
    /// initialized by the C-ABI `main` before the entry class (see `class_init`).
    FirstUse,
}

pub const CLASS_INIT: ClassInit = ClassInit::FirstUse;

/// How many threads run Java code. Each program has one value, which reachability decides
/// before anything is pruned or optimized (`Reachability::java_threads`).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum JavaThreads {
    /// One thread runs Java code, because `brolga-rt` keeps the allocator and the pending
    /// exception process-wide. No other thread writes a field or an array element, and no
    /// monitor is ever contended. A program is `One` when it cannot start a task or register a
    /// shutdown hook.
    #[default]
    One,
    /// One OS thread runs Java code as tasks that switch only inside calls to the runtime's
    /// blocking entries, at `monitorenter`, and at a signal poll (`java.poll_signal`) once a
    /// signal has arrived. Another task can write a field or an array element during any call
    /// or poll that can switch, and a monitor can be contended. A program is `Cooperative`
    /// when reachability reaches the task runner, which every program that can start a task or
    /// register a shutdown hook does.
    Cooperative,
}

/// What happens when an allocation finds no memory.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum AllocationFailure {
    /// The allocation throws `OutOfMemoryError` when it would pass the maximum heap or the
    /// system allocator fails, leaving the heap unchanged. The limits are armed after the pure
    /// initializers run, so an allocation in one of those throws only when the system allocator
    /// fails, and the process then ends before any other Java code runs. The runtime builds
    /// errors, `Class` objects and string literals from a reserve that ignores the maximum.
    Throws,
}

pub const ALLOCATION_FAILURE: AllocationFailure = AllocationFailure::Throws;
