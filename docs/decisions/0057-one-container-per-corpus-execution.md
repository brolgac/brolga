# 0057: The corpus runner keeps one container per execution

- Status: declined
- Date: 2026-12-07

## Decision

`scripts/corpus_run.py` keeps starting a fresh container for every execution of a corpus program: each JVM run and each native run, repeats included. Running a program's executions inside one shared container was considered and declined.

## Why it was considered

Each container start writes about 6.7 MB to the build machine's boot drive (measured: 20 no-op containers with the runner's flags wrote 134 MB, against 9 MB in 20 idle seconds). A corpus run implies 660 starts over 166 programs, about 4.4 GB per `just verify`, and that drive is rated for 80 TB written in total.

## Evidence for declining

Probed on the build machine with the runner's pinned image and flags, executing no corpus code:

- Files one process wrote in `/tmp` and `/dev/shm` were visible to the next process in the same container. A second execution would see the first's leftovers, which can change its output; cleaning `/tmp` alone leaves `/dev/shm` and any descendants.
- Giving each execution its own environment inside the container needs nested user, mount and PID namespaces. `unshare --user --map-root-user --mount --pid --fork` is refused under the runner's flags (default seccomp profile, all capabilities dropped), and loosening those flags is what the sandbox rule forbids.
- Today each execution has its own Docker connection, its own captured streams and exit status, and a deadline that kills exactly that container. In a shared container, one failure can cut off the output or status of a completed execution, or be attributed to the wrong one.

No bounded change was found that keeps results identical and attribution exact.

## What is given up

About 4.4 GB of boot-drive writes per verify on a machine where Docker's data is on the boot drive.

## What would reopen it

- A measured reason the host-side fixes are not enough: moving Docker's data folder to a drive rated for the writes, or finding which part of a container start causes them (the log service was charged most of it; not yet traced with root).
- A sandbox that gives each execution a fresh private filesystem without a new container.
