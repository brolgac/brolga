# 0047: Enum labels in a pattern switch match through the constant table, and only for the enum shape javac writes

- Status: adopted
- Date: 2026-12-07

## Decision

An enum-constant label of a pattern `switch` lifts to `java.enum_label`. The op reads the constant's field when the enum's class record is initialized, or when the runtime finds or builds the enum's constant table (`jrt_enum_label`, shared with `Class.getEnumConstants`). It does not run the class-initialization guard first. A null table after a failed initialization is remembered.

The read is safe only because a table implies stored constants. So an enum named by a label must have the shape `javac` writes, checked on its bytecode in `enum_shape.rs`: a static `values()` that is exactly a clone of one static array field, and a `<clinit>` that stores every constant once before that array. Any other shape is the finding `UnsupportedEnumLabel`. A missing enum or constant is `UnresolvedField`, as for a plain read.

## Evidence

- Fuzz generator 10, seed 1002130: we printed two `NoClassDefFoundError` lines the JVM did not, because a label ran the guard of an enum whose initializer had failed.
- Six probes on OpenJDK 25 fixed the JVM's behaviour; each is a differential fixture (`EnumLabelInConstructor`, `EnumLabelOrder`, `EnumLabelSites`, `EnumLabelVia`, `EnumConstantsNullAfterFailure`, `EnumConstantsNullThenInit`).
- A deep review traced both read paths and every optimizer pass and found them sound for the `javac` shape. It showed that a hand-written enum which publishes its array before a constant would miss a label silently, which is why the shape is checked at input.
- The shape check accepted every enum surveyed: 7 of 7 in the test library, 593 of 593 in the 40 survey jars, 36 of 36 in the corpus, 665 of 665 in JDK 25's `lib/modules`.
- Both label ops have IR verifiers, and codegen checks each label's record and global before emitting any function.

## What is given up

- Enums not written by `javac`, or rewritten by a bytecode tool into another initializer order, cannot be named by a pattern-switch label.
- One JVM behaviour stays different, pinned by `tests/status/EarlySwitch.java`: a `switch` that once tried a label while the enum had no table never matches that enum's labels again on the JVM, even after a later successful initialization. We match them.

## What would reopen it

- A compiler other than `javac` in common use whose enums fail the shape check.
- A real program that depends on the `EarlySwitch` behaviour. The fix is a byte per switch and enum, size S to M.
