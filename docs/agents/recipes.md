# Recipes

Steps for two changes that have several parts. The other Rust conventions are in [`AGENTS.md`](../../AGENTS.md).

**Adding a runtime entry point** (`crates/brolga-rt`)

- An entry point is an `extern "C" fn` named `jrt_…` with `#[unsafe(no_mangle)]`. It is `unsafe`, with a `# Safety` section in its doc comment, only when the caller must uphold something. Many are safe.
- List it in `runtime_fn_specs()` (`lib.rs`) with whether it may throw. Codegen and the JIT take its signature from there.
- One that may throw opens with `enter_runtime_entry!`. The test `runtime_entry_guards_match_specs` fails when the list and the guards disagree.
- A debug build checks each exception the runtime throws against the `throws` field of the entry points active on the stack. A call from the runtime back into Java code is made while a guard from `pause_runtime_entry()` is held (`let _pause = pause_runtime_entry();`), so the callee's throws are not charged to the entry that called it (`throw_guard.rs`).

**Rules the runtime checks itself** (`crates/brolga-rt`)

- A read of the environment outside `privilege.rs`, `host.rs` and `locale.rs` goes through `privilege::own_variable`. A test scans the sources for any other read.
- A write into a Java object's field from the runtime goes through `runtime_writes::write_field`, and the field is listed in `RUNTIME_WRITTEN_FIELDS`. A class whose objects the runtime creates without running a constructor is listed in `RUNTIME_CLASSES`. Debug builds assert both, because the compiler proves nothing about what these lists name.
- A pointer into an object leads to a payload, and only the system streams hand the runtime a static field's address to write. Tests in `runtime_writes.rs` scan for both, because the optimizer takes the class a field holds from the stores it sees (`opt/exact_fields.rs`).
- No call to `libc::dup2` or `dup3`. A test in `shutdown.rs` scans for them.
- The link name in `gc_alloc_symbol!` (`gc.rs`) changes whenever `GcHeader` or `GcFastAllocState` changes, so a program built for one layout does not link against a runtime of another.
- No path from a failed check to a pending exception, and no collection, depends on the Rust allocator granting memory (decision 0033).

**Adding a dialect op**

- A `java` op that appears in a method body implements `LowerToJrt`. A `jrt` op in a method body implements `EmitCranelift`. Ops that live at module scope are handled by the module walk instead.
- Every `java` op is classified once as throwing, not throwing, or depending on its operands (`may_throw_ops!` in `java_dialect.rs`), and once for the load eliminator (`effect_free_ops!` in `opt/load_elim.rs`). A test in each file fails for an op that is missing or listed twice.
