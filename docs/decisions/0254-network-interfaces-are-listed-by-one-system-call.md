# 0254: Network interfaces are listed by one system call

- Status: adopted
- Date: 2026-12-28
- Issue: #163

## Decision

`NetworkInterface` and `InterfaceAddress` are written here, because TeaVM has neither. The runtime asks the system once with `getifaddrs` and hands over the whole list. The rules above it, such as grouping, order, aliases and scopes, are Java.

As on the JVM on Linux, only an interface with an address is listed. `isUp`, `getMTU` and the like ask the system again each time, so they see a change.

`InetAddress.isReachable` connects to TCP port 7. An answer or a refusal counts as reachable. It never sends an ICMP echo request, also where the program may. The documentation calls ICMP typical where the program has the privilege, and a connection to port 7 where it doesn't.

## Evidence

- `tests/probes/ManyInterfaces.java`, a program that prints every member for every interface and tries both forms of `isReachable`, gave the same 144 lines as the JVM on a machine with three interfaces, one of them down. On a machine with five, 229 lines were the same except for the order of two IPv6 addresses of one network card. The documentation leaves that order open.
- The tests put a library in front of the system that plays a machine with aliases, tunnels and interfaces that come and go (`interfaces.c`). It answers both the JVM and the compiled program.
- Hello World and an HTTP server keep their file size.

## What is given up

- A host that answers only ICMP echo requests is reported as unreachable, also when the program runs as root.
- A program on a machine with thousands of interfaces reads the whole list for each question.

## What would reopen it

A program that needs an interface without an address, or one that runs as root and depends on ICMP. macOS hasn't been run; what the JVM lists there may ask for other rules.
