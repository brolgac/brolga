# 0146: Cross-device moves pin the source and name recovery paths

- Status: adopted
- Date: 2026-12-15
- Supersedes: [0084](0084-a-failed-replace-keeps-the-target-unlike-the-jvm.md) for signals during a set-aside, a source that changes during a cross-device move, and cross-device recovery limits. The rest of 0084 stands.

## Decision

A cross-device `Files.move` pins the source after the rename reports another file system. Attributes, a link's target and a directory's entries come from that descriptor. A regular file is reopened by name without following links and compared with the pin before it is read. A source that changes before the pin can become the file moved. A source found changed during or after the copy makes the move fail, where the JVM can succeed and delete the replacement.

Recovery attempts to leave the source name holding the original or what another process put there, and the target holding its old file, no file if it had none, or the complete copy. If the source name is empty or cannot be checked, the complete copy is kept and named. A final comparison with a different or unknown source may also keep the copy after the source is restored. Other failures try to remove the copy. When a recovery step leaves a file under a temporary name, the exception or one it suppresses names that path. A failed lookup does not establish where a file is: recovery reports a location from the renames that succeeded. If an undo also fails, the target or source may not be restored.

The short set-aside and recovery windows hold the three handled signals, `SIGHUP`, `SIGINT` and `SIGTERM`, across every OS thread. A hold does not nest and contains no task switch or managed wait. Release delivers a held signal. A no-hook signal handler's decision to exit and the start of a hold exclude each other; that exit claim survives a runtime reset between JIT runs. Future library polls must preserve the no-switch property inside a hold.

## Evidence

- `a_move_across_file_systems_leaves_a_file_saved_over_its_source`, `a_move_whose_source_vanishes_keeps_its_copy`, `a_move_names_no_source_when_it_vanished_and_an_undo_fails` and `a_move_names_the_copy_where_it_is_when_the_old_target_cannot_be_set_aside` check retained files and reported paths. The last two use bounded fault injection. Signal tests cover each of the three handled signals; `a_hold_and_an_exiting_handler_exclude_each_other` checks the exit/hold ordering and reset.
- Delayed syscall and fault-injection probes covered a source replaced during a copy, link and directory substitutions, failed undo steps, and a missing or unreadable source. The final independent recheck compared three incorrect recovery messages before and after the fix with actual directory entries and bytes. The initial claim that four post-copy failures lost the only completed copy was withdrawn: another process had replaced the source, that replacement remained, and the target was old or absent.
- OpenJDK 25 probes showed a regular file replacement can be deleted on a successful move, a link swap-back can copy the replacement link and lose the original, and a directory-to-link substitution can throw after deleting the old target. No OpenJDK source or test body was read.
- `just verify-change` passed all 17 parts on the final implementation and tests, before the record edits (1139 seconds); `just status` and `status.py --check-evidence` passed. An earlier AddressSanitizer run failed because two new tests preloaded an uninstrumented fault library before the sanitizer. The test harness now sets `verify_asan_link_order=0` only for those children; the final sanitizer run passed.

## What is given up

The pin does not cover a replacement made before it is acquired, writes to the source's contents during the copy, or a `Files.copy` name race. A FIFO substituted for the source can block the later reopen. Directory inspection through the pin needs `/proc` mounted. A file system without no-replace rename uses a fallback that can overwrite during undo. An undo or cleanup syscall can itself fail, and a path reported for recovery can exceed `PATH_MAX`. The three handled signals can still interrupt copying outside a hold, leaving a partial copy at a new target or beside an existing one. If source removal fails after the old target was deleted, the old target is lost even if the unchanged source is restored. `SIGKILL`, a crash, power loss and signals outside the three handled ones can leave a partial or temporary copy. No guarantee covers changes to temporary entries or ancestor directories while recovery runs.

## What would reopen it

A supported platform without the Linux descriptor and `/proc` operations, a program that needs the same identity guarantee for `Files.copy`, or a demonstrated source mutation that these checks miss. Real OS threads will require the process-wide hold to be revisited before Java runs concurrently on more than one of them.
