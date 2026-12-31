# 0277: A hash map is searched inside the loop that asks it

- Status: adopted
- Date: 2026-12-31
- Issue: #1218

## Decision

`HashMap.get` and the methods it uses are copied into callers where the call runs often (decision 0213). There the compiler knows the class of the key, so it can use that class's `hashCode` and `equals` directly. Before, one shared copy of `get` served the whole program and had to look both methods up for every key.

Four things changed for this:

- **A second annotation for library methods.** `@brolga.internal.InlineOften` asks for what `@Inline` does (decision 0176), but only at calls that run often.
- **A call uses the class its object is declared with.** A copied body calls `Object.hashCode` on something the caller holds as an `Integer`. Only class types count. The JVM's verifier enforces those and doesn't enforce interface types (decision 0104).
- **One more round of inlining.** After the copies are made, small methods that they call are copied too, such as `Integer.equals`. The round looks only at the copied code.
- **Later passes look only at changed methods.** After the last two rounds, the cleanup passes skip every method that these rounds left alone.

## Measured

i9-13900HX. The numbers are instructions, which don't vary between runs.

| Lookups in a loop | Before | After | Change |
| --- | ---: | ---: | ---: |
| `Integer` keys | 4,239 M | 2,501 M | −41% |
| `Long` keys | 4,390 M | 2,652 M | −40% |
| a record as key | 7,217 M | 3,183 M | −56% |
| `String` keys | 5,491 M | 4,771 M | −13% |
| `containsKey`, three of four keys missing | 5,507 M | 3,494 M | −37% |

Compile time was measured with the change switched off and on in one compiler, because two builds of a compiler can differ by 1% on their own.

| Compiling | Change in instructions |
| --- | ---: |
| hello world | 0.0% |
| exp4j | 0.0% |
| nbody | +0.1% |
| snakeyaml | +1.3% |

How the map is declared matters less than what the compiler knows about the object. These are instructions for one lookup with an `Integer` key.

| The map is | Before | After | Change |
| --- | ---: | ---: | ---: |
| a local variable, `Map m = new HashMap<>()` | 118 | 91 | −23% |
| a field declared as `Map` that only ever gets a `HashMap` | 147 | 91 | −38% |
| the same as a `static final` field | 150 | 100 | −33% |
| a parameter declared as `HashMap`, in a program without `LinkedHashMap` | 147 | 91 | −38% |
| a parameter declared as `Map`, in a program where `HashMap` is the only kind of map | 156 | 99 | −37% |
| a parameter declared as `Map`, in a program with another kind of map | 162 | 162 | 0% |
| a record's component or a method's result declared as `Map`, in such a program | 165 | 165 | 0% |

## What was tried and not taken

- Copying `get` to every call costs snakeyaml about 5% and exp4j about 4% more instructions to compile. These two and the next number come from separate builds.
- Running the cleanup passes over the whole program after both rounds costs snakeyaml about 9%.

## What is given up

- **A map that arrives as a `Map` parameter, from a record or as a method's result gains nothing when the program has more than one kind of map.** That is common. The call can reach several `get` methods there, so it has to choose one each time.
- The same holds for a parameter declared as `HashMap` when the program also creates a `LinkedHashMap`, or a subclass of its own with another `get`.
- `put`, `merge` and `HashSet.contains` stay as they are.

## What would reopen it

A program that compiles much slower or grows much because of the copies.
