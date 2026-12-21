# Planted faults

Each patch breaks one scheduler, optimizer or library rule that threaded programs depend on. They
show that the threaded generator (`brolga-fuzz run --threads`) finds that kind of fault. A fault
counts as found at the first failing seed, and the bound is three times its estimate.

Apply one to a throwaway checkout with its own build folder, never to a working tree:

    git apply crates/brolga-fuzz/src/faults/<name>.patch
    cargo build --release -p brolgac -p brolga-rt -p brolga-fuzz
    target/release/brolgac --build-stdlib target/fault-stdlib
    target/release/brolga-fuzz run --threads --brolgac target/release/brolgac \
        --stdlib target/fault-stdlib --from 0 --seeds 256 --out <folder>

A test (`fault_patches_apply_to_the_tree`) fails when a patch no longer applies.

| Patch | Breaks |
| --- | --- |
| `latch-count-down-no-wake` | `CountDownLatch.countDown` does not wake the first waiter |
| `wait-queue-no-chain` | a waiter that leaves a `WaitQueue` does not ready the next shared waiter |
| `notify-all-head-only` | `notifyAll` wakes only the first waiter |
| `blocking-queue-no-admit` | a take from a blocking queue does not admit a blocked adder |
| `inflate-drops-levels` | inflating a contended thin lock keeps one entry level |
| `wait-restores-depth-one` | a wake from `wait` restores one entry level |
| `class-init-last-waiter-not-woken` | the end of a class initializer leaves the last waiter parked |
| `parked-stack-not-a-root` | the collector skips some parked tasks' stacks |
| `load-elim-across-monitorenter` | load elimination keeps a field across a contended `monitorenter` |
| `cow-add-if-absent-no-recheck` | `CopyOnWriteArrayList.addIfAbsent` skips its recheck, so contended adds duplicate |
