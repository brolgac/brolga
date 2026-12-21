# 0161: One hook class serves every service the library loads itself

- Status: adopted
- Date: 2026-12-19

## Decision

The hook class of decision 0061 now serves any service that the library loads without a `ServiceLoader` call in the program. It is renamed from `TimeProviders` to `ClassPathProviders`, and `ListedTimeProviders` to `ListedProviders`. `PROVIDER_HOOKS` in `crates/brolga-frontend/src/services.rs` lists its methods. The third service is `java.nio.file.spi.FileTypeDetector`, which `Files.probeContentType` asks first.

It stays the only library class the compiler replaces. A new service adds a hook to it and no second class.

This supersedes decision 0061 where that record limits the hook to `java.time`. Its other rules hold.

## Context

Issue 475. A listed detector was ignored without a message. Decision 0061 named a second library service as the reason to generalize the hook.

## Evidence

Probes on OpenJDK 25, 2026-12-19, which the test `file_type_detectors_match_java_cp` repeats:

- The detectors are made once, at the first probe, and asked in class path order before the host's table.
- A detector's answer is returned as it is, with its case and parameters.
- An exception from a detector ends the probe.
- A listed class that is missing fails the first probe with `ServiceConfigurationError` and every later one with `NoClassDefFoundError`.

## What is given up

- Every class path compile reads one more service file.
- When the class path lists one of the three services, the service table holds all three.

## What would reopen it

- A service that the library must load and that a method of this class cannot express.
