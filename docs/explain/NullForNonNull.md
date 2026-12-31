# NullForNonNull

Code in one of the project's `@NullMarked` packages or classes puts a value that may be null where the declaration asks for one that isn't: as an argument, in a field or an array, or as a method's result. The message names the place and where the value came from.

If null is meant to be allowed there, write `@Nullable` at the parameter, the field or the result:

```java
@Nullable User find(String name) { ... }
```

If it isn't, test the value first, or call `Objects.requireNonNull` on it. `assert value != null` and Guava's `checkNotNull` count as tests too. `@NullUnmarked` on a method leaves the method out of the check, and so does an annotation named `Generated`.

The result of a lambda isn't compared with what its interface declares.

[NullDereference](NullDereference.md) says when a test of a field counts, which safe code is refused, which methods are left out, and how `[null-safety]` in `brolga.toml` turns the check on, as warnings or as errors, and adds runtime null checks.
