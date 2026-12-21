# 0162: Stacks are mapped early when the address space is limited

- Status: adopted
- Date: 2026-12-19

## Decision

When the process has an address-space limit (`RLIMIT_AS`, `ulimit -v`):

- The runtime maps `main`'s stack at startup, down to the lowest page the armed stack limit needs.
- It reserves one stack for the shutdown dispatcher and one for each registered hook, as the hooks register. A reservation the system refuses does not fail the registration. The hook's start tries again, and a refusal there ends the process with a report and status 134, as before.
- A program whose stack does not fit under the limit ends before `main` with a message and status 1.

Without such a limit nothing is mapped early.

## Context

Issue 365. `main` runs on the process's own stack, which the kernel grows as calls reach it. Once the heap had taken the whole limit, a deep call ended the process with `SIGSEGV` and no hook ran, where the JVM throws `StackOverflowError`. Decision 0106 let 0.0.6 ship with it and no later release.

## Options

| Option | Why, or why not |
| --- | --- |
| Map the stacks early, only under a limit | Chosen. Every other program pays one system call and the code |
| Map the stacks early in every program | 1.2 MB more mapped address space in each process, for a failure only a limited process can meet |
| Run `main` on a mapped stack of its own, as tasks do | Larger, and it changes every program |
| A signal handler on its own stack that reports the fault | The program still ends, where the JVM goes on |

## Evidence

- The fixture `DeepWhenFull` under `ulimit -v 307200`, with one hook and with two, on x86-64 Linux: 24 of 24 runs end with status 139 on `main` at `5343d748`, and 24 of 24 print what the JVM prints and end with status 0 with the change. With two hooks it also passes at seven limits from 40,000 to 4,000,000 KB.
- The test fails when the early mapping, the dispatcher's stack or the second hook's stack is taken out.
- 70 combinations of `ulimit -s` (128 KB to unlimited), `ulimit -v` (6 GB and unlimited) and stack size (64 KB to 3 GB) give the same result before and after. The free address space below the stack was at least 97 GB in each, so no mapping stood in the way of the growth.
- Hello grows by 560 bytes of `.text`, from 565,572 to 566,132. The file size and the start time (1.2 ms, 30 runs on one core) are unchanged.

The stack pointer moves to the lowest page for one store, because older x86 kernels refused an access more than about 64 KB below it. Every signal that can be blocked is blocked during the move, since a handler would put its frame below the mapped page.

## What is given up

- 560 bytes in every program.
- The check that the stack fits looks for free address space of that size, and not at the addresses below the stack. A mapping placed there by something outside the program would still end it with `SIGSEGV`, at startup.
- A kernel set to strict overcommit (`vm.overcommit_memory=2`) can refuse stack growth with no address-space limit set. This change does not cover that.

## What would reopen it

A system where a mapping lies in the way of the stack's growth, or a target that runs programs under strict overcommit.
