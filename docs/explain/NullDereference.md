# NullDereference

Code in one of the project's `@NullMarked` packages or classes uses a value that may be null: it calls a method on it, reads a field or an array element through it, or unboxes it. The message names the use and where the value came from.

Test the value first, or call `Objects.requireNonNull` on it. Then the check knows that it isn't null:

```java
@Nullable String name = find(id);
if (name != null) {
    print(name.length());
}
```

**A field can change between the test and the use.** A test of a `final` field counts for good. A test of any other field counts until the next call, because the called method may set the field to null. If the message says that something may have changed the field after it was tested or set, it names what: a call, the first use of a class, a `synchronized` block, a `catch` block or a write to the field through another reference. Copy the field into a local variable:

```java
@Nullable Session s = this.session;
if (s != null) {
    log("closing");
    s.close();
}
```

A write to the same field, the start of a `synchronized` block or of a `catch` block, and the first use of a class end a field's test in the same way. A superclass of the method's own class is in use already, so using it ends nothing, unless its static initializer calls a method or touches another class's static field. The end of a `synchronized` block doesn't. A test that another method makes of a field, such as `checkNotNull(this.session)`, doesn't count, because the call ends it.

**Some safe code is refused.** The check looks at one method at a time, and at a few small helper methods that only test their parameter. It doesn't know that a queue has an element after `isEmpty()` said no, or that a record's constructor replaced a null.

**Some unsafe code isn't found.** Nothing is reported in a method with more than 4,096 bytecode instructions or 128 local variable slots, nor for a value that comes from code without annotations. `x::length` and a `switch` over a pattern without `case null` count as a test, because `javac` puts one there. They can still throw a `NullPointerException`.

The program behaves as on a JVM in any case: an annotation never removes a check at run time.

In `brolga.toml`, `level = "warn"` under `[null-safety]` reports these uses and builds anyway, and `"off"` skips the check. The default is `"error"`. A build checks the main class's package and those below it, or the ones that `packages` lists. `--check` without `--main` and without `packages` checks every class it's given.
