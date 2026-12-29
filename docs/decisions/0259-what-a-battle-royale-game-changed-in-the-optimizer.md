# 0259: What a battle royale game changed in the optimizer, and what was dropped

- Status: adopted
- Date: 2026-12-28
- Issue: #1075, extends 0116 and 0213

## Decision

The simulation of a real game ran slower here than on OpenJDK. Its profile led to three changes in the optimizer. Each was measured alone.

1. **Larger methods are inlined at calls where the object could be null.** Inlining replaces a call with a copy of the method's body, which saves the call. When the object could be null, the null check stays in front of the copy.
   - Until now, such a call was inlined only when the method was tiny: at most 16 operations in 2 blocks (0116).
   - The limit is now 50 operations in 20 blocks, if the call runs often, for example in a loop, and the method makes no calls itself. Calls whose object can't be null already had this limit (0213).
   - All other calls keep the limit of 0116.
2. **A chain of field reads moves out of a loop as a whole.** When a loop reads `this.items.array` and nothing in the loop changes `items` or `array`, both are read once, before the loop. Until now only `this.items` moved, and `.array` was read again in every round.
   - Each read has to be safe to move by itself: nothing in the loop writes the field, the object isn't null, its class is initialized, and the read isn't inside a `try` that could catch its exception.
   - Some reads are safe only because the object is known to have a certain class. They move only if that is already known before the loop. A build with proof checks tests it there.
3. **A cast to a class without subclasses needs one memory access less.** Every object points to its class. The generated code now compares that pointer with the class it wants. Until now it followed the pointer and compared a number stored in the class.

One rule became stricter. **A small method that has a loop with calls in it is inlined less often.** A caller that isn't known to run often takes it only while the caller stays under 45 operations. The reason is that every method has a limit on how much can be inlined into it. The loop used up that limit, so the calls inside the loop, which run most often, could no longer be inlined.

## Measured

The game simulates 1,300 seconds without graphics, on one core. Its result equals OpenJDK's after every change.

| Change | Instructions of the game |
| --- | ---: |
| 1. larger methods where the object could be null | 20% fewer |
| 2. chains of field reads | 3.4% fewer |
| 3. casts to a class without subclasses | 0.2% more, but 2.4% to 3.3% fewer cycles in the two quieter of three rounds |

- A loop over a list of boxes (`tests/benchmarks/Overlaps.java`) takes 65% fewer instructions for each box, from 87.8 to 30.5 with 1,000 boxes. That comes from the stricter rule for methods with a loop.
- Compiling takes 0.4% to 1.0% fewer instructions: hello world 1.0%, snakeyaml 0.4%, exp4j 0.5% and nbody 1.0%. The stricter rule for methods with a loop saves more work than the other changes add.

## Dropped

| Variant | Result |
| --- | --- |
| the limit of 45 operations for every caller of a small method with a loop, also for callers that run often | the game takes 1.4% more instructions |
| a limit of 200 operations instead of 45 | the calls in the loop over boxes still aren't inlined |
| the inliner also looks at the calls inside a method before it decides | no effect on the game or the loop over boxes |
| the compiler skips a branch whose result is already known from the branch before it | the game takes 0.1% fewer instructions, and hello world takes 0.6% more to compile |

## What is given up

- A small method with a loop is called in more places instead of being inlined. That costs one call each time the whole loop runs.
- Programs can get larger, because larger methods are copied to where they are called.
- A cast takes more bytes of code, because the address of a class is longer than its number.

## What would reopen it

- A program that gets slower because a small method with a loop is no longer inlined.
- A program that takes much longer to compile because of the larger limit in change 1.
