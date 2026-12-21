# 0136: The 0.1 scope includes threads and `java.util.concurrent`

- Status: adopted; superseded in part by 0153 (the field updater line)
- Date: 2026-12-14
- Supersedes: the "Out of scope" row of 0060, for threads and `java.util.concurrent` only

## Decision

- The demand report counts `java.util.concurrent` with its subpackages, `Thread`, `ThreadGroup` and `wait`, `notify` and `notifyAll` in 0.1 scope.
- Reflection, `java.lang.invoke`, networking and the foreign function API stay out, as 0060 says.
- The three atomic field updater classes stay counted. They find a field by name at run time, which is reflection, so they will read as missing until a decision moves them.
- Parallel execution of Java code is a separate matter and stays with decision 0090.

## Why

Threads, locks, executors and futures shipped in 0.0.5. With the package left out, the headline figure described less than what a program may use.

## Evidence

With the library unchanged, the 0.1-scope figures moved as below (`just demand-coverage`, 40 libraries, measured on a build host at `8cf7d96`).

| Figure | Before | After |
| --- | --- | --- |
| Reference sites that resolve | 99.0% (205,536 of 207,421) | 98.9% (208,217 of 210,492) |
| Classes missing nothing | 97.2% | 96.6% |
| Distinct members present | 88.4% (3,684 of 4,167) | 85.4% (3,870 of 4,527) |
| Complete libraries | 6 of 40 | 5 of 40 |

`Thread`, `ThreadGroup` and the monitor methods account for 12 of the missing members and 22 of the missing sites. The library that stopped being complete is vavr, which calls `ForkJoinPool.commonPool` and `ForkJoinPool.managedBlock`.

## What is given up

The 0.1-scope columns before and after this change cannot be compared. The history row for `8cf7d96` carries a note that says so.

## What would reopen it

A part of the package being declined, which would then get its own rule in `tests/status/demand-scope.toml` and its own record.
