# 0285: A text constant is loaded where it is used

- Status: adopted
- Date: 2027-01-01
- Issue: #1286

## Decision

The code for a text constant such as `"x"` is one load from a slot that is filled when the program starts (decision 0248). Two things about that load changed:

- **The collector's stack maps leave the constant out.** The intern table keeps every text constant for as long as the program runs, and the collector never moves an object. So nobody has to note where a constant is in use.
- **Cranelift may move the load or leave it out.** The slot never changes once Java code runs, so it doesn't matter when it's read.

Before, `Objects.requireNonNull(x, "x")` loaded its message and wrote it to the stack before it tested `x`. The write was for the collector, because throwing allocates an exception. It stayed even where the compiler had proven that `x` isn't null. Now only the branch that throws loads the message, and a proven check leaves nothing behind.

Every other reference is tracked as before. So is a constant once it joins with another value, as in `b ? "x" : s`.

## Measured

Linux x86-64, i9-13900HX, one core. A loop of 50 million calls to a method that checks its parameter.

| The method has | Change in instructions | Change in cycles |
| --- | ---: | ---: |
| one check | −5.3% | −0.6% |
| the same check three times | −9.6% | −2.1% |
| a check, and calls a method with the same check | −15.4% | −18.6% |

**Whole programs don't get faster in a measurable way.** 27 benchmarks were compared, and the seven with the largest differences stayed within 0.5% when they were measured again. Some programs get smaller: snakeyaml by 12 KB and exp4j by 4 KB. Compiling takes 0.1% to 0.2% fewer instructions.

## What was tried and not taken

Each of the two changes alone. With only the first, a check that passes still loads the message. With only the second, it still writes it to the stack. Each alone also made one or two of the three loops slower.

## What would reopen it

- A collector that moves objects, or text constants that can be freed. Then the stack maps need the constants again.
- Slots that are filled when first used and not at start.
