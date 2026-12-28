# 0258: A cast or `instanceof` against an interface reads the slot that a call reads

- Status: adopted (extends 0132)
- Date: 2026-12-28
- Issue: #1059

## Decision

- A test against an interface reads the entry at that interface's slot in the object's interface table and compares the id, as an interface call does (0132). Nothing is proven, and every build emits the same code. A failed cast calls the runtime, which throws what the JVM throws.
- An interface without a slot is in no table that the program holds, so no object passes.
- `Class` objects have a table of the runtime's own when the program needs no other. It holds `Serializable` at a fixed place that the program's numbering doesn't know. So a test against `Serializable` also compares the object's class with `Class` in such a program.

## Evidence

- A game with a fixed seed runs 4.07% fewer instructions, with the same final state. Compiling Hello World takes 0.05% more.
- The tables stay as they are, so no data is added.
- Fixture `InterfaceMembership` tests every kind of object against many interfaces, and `ClassMembershipOnly` forces another interface into the place of `Serializable`. A planted wrong answer for arrays and a left-out `Class` case were both noticed. 1,856 random programs matched.

## What was declined

- **A bit set for each interface.** It would need new tables and a number for each class. The slot needs neither.
- **Letting a branch skip a test whose result is known from where it comes.** It saved 0.10% on the game and cost 0.6% when compiling Hello World, so it was dropped.

## What is given up

- A test is several instructions where one call stood. In the measured game the binary still got 4.6 KB smaller, and Hello World kept its size.

## What would reopen it

- A program whose interface tests are a visible share of its binary.
- For the skipped tests: a program that gains more than it costs to compile.
