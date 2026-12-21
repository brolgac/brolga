# 0040: Scalar replacement through a real join is not built

- Status: declined
- Date: 2026-12-06

## Decision

An allocation that meets another value at a block with two or more incoming edges still escapes. Two ways to remove it were measured and neither is built: joining field values when every incoming value is a fresh allocation or a constant singleton of the class, and copying a small continuation once per incoming edge.

## Evidence

A census at the point where scalar replacement records a join as the escaping use, over the gateway and the 164 compiling corpus programs; nothing was built.

- Gateway: 67 joined groups of allocations, 5 of them `Optional`. `Optional.EMPTY` passes the constant-singleton test, but every `Optional` group escapes again after its join: passed to `Optional.filter`, which is not inlined, returned from `keyFor`, or inside `Optional.of`'s own out-of-line copy. Either option removes 0 of the gateway's `Optional` allocations.
- Joining field values with a constant singleton: 5 sites in 3 of 164 programs. No other constant singleton qualifies anywhere; `BigInteger.MINUS_ONE` fails because a field holds an array.
- Copying the continuation: 56 sites in 14 programs for 966 copied operations, or 50 sites for 305 operations under a 32-operation limit. 30 of the 56 are boxing-cache joins. One benchmark is touched, DeltaBlue, at 2 sites. How often those sites run was not measured.
- Identity was checked per group through the walk's list of allowed uses. 11 identity uses were found; the real ones are `==` on boxed values in two corpus programs, and both options decline them.

## Given up

- The 56 corpus sites, 30 of them boxed values that meet a cache read.
- `Optional` allocations at a join stay until the calls after the join are inlined.

## What would reopen it

- The gateway's `Optional` groups stop escaping after their join, because `Optional.filter` and `Optional.or` at `keyFor` become inlined. The census then needs rerunning: the first option may remove them.
- A measured program whose hot path allocates at a boxing-cache join. Then copying under a small limit is the candidate, with dynamic counts first.
