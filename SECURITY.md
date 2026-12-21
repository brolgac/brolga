# Security

`brolgac` is pre-1.0 software. Do not rely on it where a defect would cost you much. This page says what the project treats as a security defect, how to report one, and what happens next. Decision record [0121](docs/decisions/0121-a-security-defect-in-a-release-is-fixed-forward-and-announced.md) has the reasoning.

## What counts

- A defect in the runtime or the library of a built program that breaks memory safety, discloses addresses, or lets a program that runs with more privilege than its caller be steered by that caller.
- Wrong code, from class files `javac` produced, that makes a built program memory-unsafe.

## What does not

- A crash or a hang of the compiler on a class file or a jar. That is a bug; report it as an ordinary issue. The compiler never executes code from its input and writes only its outputs.
- What a program does once it runs. A program built from class files you do not trust is untrusted code, as it would be on a JVM. Build it and run it in a sandbox.
- A wrong answer that leaves the built program memory-safe, and a documented difference from the JVM. Report these as ordinary issues.

## Reporting

Use "Report a vulnerability" on the repository's Security tab. The report is private. You get an acknowledgement within three days.

## What happens next

- The fix goes into a new release, cut as soon as it has passed the full verification. Only the latest release is supported; older releases get no fix.
- A security advisory on the repository names the affected versions.
- Each affected release stays downloadable, with a notice at the top of its page that says not to use it and names the fixed version.
