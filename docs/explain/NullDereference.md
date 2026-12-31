# NullDereference

Code in one of your project's `@NullMarked` packages or classes uses a value that may be null. It calls a method on the value, reads a field or an array element through it, or unboxes it. The compiler message names the use and tells you where the value came from.

The check is off unless `brolga.toml` [turns it on](#configuration). With `level = "warn"` under `[null-safety]`, the build goes on, and the program throws a `NullPointerException` there if the value is null. With `level = "error"`, the build stops.

Expect reports about code that is safe. [When the check forgets a field test](#when-the-check-forgets-a-field-test) lists common reasons. `@NullUnmarked` on a method or class leaves it out.

Test the value against `null` first, or pass it to `Objects.requireNonNull`. The check then knows the value is not null:

```java
@Nullable String name = find(id);
if (name != null) {
    print(name.length());
}
```

When the value comes from a field and the message says something may have changed it after you tested or set it, copy the field into a local variable first. Another method or thread cannot change a local variable, so this fix always works:

```java
@Nullable Session s = this.session;
if (s != null) {
    reconnect(); // may set `this.session` to null
    s.close();
}
```

## Common patterns

### An `assert`, or a test from Guava

An `assert` counts, and so do Guava's `Preconditions.checkNotNull` and `Verify.verifyNotNull`, whose result isn't null either:

```java
// Works
assert user != null;
greet(user.name());

// Works
checkNotNull(this.session).close();

// Works
verifyNotNull(config);
config.reload();
```

Asserts are off in a build unless you turn them on. The check believes one all the same, so a wrong `assert` shows up as a `NullPointerException` where the value is used.

### A field with a call in between

After you test a `final` field, the check remembers that it is non-null for the rest of the method. For any other field, the check inspects the whole program to see whether a call between the test and the use can set that field to null, directly or through anything it calls. A call that only reads, prints, or computes keeps the test valid, while a call that can store null makes the check forget it:

```java
// Refused if `reconnect` can set `this.session` to null
if (this.session != null) {
    reconnect();
    this.session.close();
}

// Works if `log` cannot set `this.session` to null
if (this.session != null) {
    log("closing");
    this.session.close();
}
```

When the call between the test and the use can set the field to null, copy the field into a local variable before testing it, as shown at the top of this page.

In the same method, storing a possibly null value into the field also makes the check forget the test. The check also forgets the test at the start of a `synchronized` block or a `catch` block if anything in the program can set the field to null.

### A `volatile` field or code with threads

When a program uses threads or a shutdown hook, another thread's write counts for any field that another thread can set to null. If the field itself is `volatile` and another thread can set it to null, reading the field a second time can return null. Reading an unrelated `volatile` field also makes the check forget the test of such a field, because the other thread may use that flag to signal that it finished. Read the field into a local variable once:

```java
// Refused if `this.session` is `volatile` and another thread can set it to null
if (this.session != null) {
    this.session.close();
}

// Works
@Nullable Session s = this.session;
if (s != null) {
    s.close();
}
```

### A lazily set field, a getter, or a library result

Storing a value that cannot be null never makes the check forget a field test. Values that cannot be null are a `new` object, a constant, or a value your code declares non-null. Because of that, a field initialized on its first use works right after the test, and a field that nothing in the program ever sets to null keeps its test everywhere:

```java
// Works
if (this.cache == null) {
    this.cache = new Cache();
}
this.cache.clear();
```

Two calls to a getter return the same value when the method only returns a `final` field and cannot be overridden, such as a record's generated component method unless you wrote your own that does more. Testing the first call lets the check trust the second:

```java
// Works
if (user.mail() != null) {
    send(user.mail());
}
```

When you store a library method's result in a field and use that field right away, the check treats the field the same way it treats a local variable holding that result. The check allows it unless the library method is one it knows may return null, such as `Map.get`.

### A map after `containsKey`, `putIfAbsent`, or a `keySet()` loop

The check trusts `get` on a map to return a non-null value when the method just asked `containsKey` for the same key, just called `putIfAbsent` with a `new` object or a constant, or is looping over `keySet()` and reading the key from the loop:

```java
// Works when `this.cities` is a field like `Map<String, City>`
if (this.cities.containsKey(name)) {
    print(this.cities.get(name));
}
```

The check refuses this pattern when the map is in a local variable or parameter instead of a field, when the field's type allows null values or uses a raw or type-variable value type, or when a call between the check and `get` can add to or remove from any collection. That collection rule covers every collection in the program, so an unrelated call such as `println` can make the check forget the earlier test. When that happens, read `get` into a local variable and test it:

```java
// Refused if `log` can add to or remove from any collection
for (String name : this.cities.keySet()) {
    log(name);
    print(this.cities.get(name));
}

// Works
for (String name : this.cities.keySet()) {
    @Nullable City city = this.cities.get(name);
    if (city != null) {
        print(city);
    }
}
```

### A queue after `isEmpty()`

The check trusts `peek` and `poll` on a queue to return a non-null value right after `isEmpty()` returns `false`. The same field, type, and call rules apply as for maps:

```java
// Refused if `tasks` is a local variable, or if `log` can modify any collection
if (!tasks.isEmpty()) {
    log("next");
    process(tasks.poll());
}

// Works when `this.tasks` is a field like `Queue<Task>` and nothing in between modifies a collection
if (!this.tasks.isEmpty()) {
    process(this.tasks.poll());
}

// Works anywhere
@Nullable Task next = tasks.poll();
if (next != null) {
    process(next);
}
```

### A helper method that sets or checks a field

The check tracks values one method at a time, plus a few small helper methods that only test their parameter. It does not see that a helper method such as `ensureLoaded()` has set a field, that a stream's filter kept only non-null results of a getter, or that a record's constructor replaced a null. If you know that the helper has set the field, say so with `Objects.requireNonNull`. Otherwise test the field through a local variable:

```java
// Refused
ensureLoaded();
this.config.reload();

// Works
ensureLoaded();
Objects.requireNonNull(this.config).reload();
```

## Runtime null checks

The check reads your annotated code. Code without annotations can still pass null to it while the program runs. To stop such a null where it arrives, turn on runtime null checks:

```toml
[null-safety]
runtime-checks = true
```

Each method and constructor of your `@NullMarked` code then tests the parameters that may not be null before it does anything else:

```java
@NullMarked
class Greeting {
    static String of(String name) {   // of(null) throws NullPointerException: name
        return "Hello, " + name;
    }
}
```

The exception is the one that `Objects.requireNonNull(name, "name")` throws. It names the parameter when you compile with `javac -g` or `javac -parameters` (a lambda's parameter needs `javac -g`), and otherwise gives its position, such as `parameter 1`.

A JVM ignores this setting. So a program can stop with this exception here and keep running on a JVM.

## Exact rules and limits

### Which code is checked

`@NullMarked` from JSpecify marks a method, a class or a package, and `@NullUnmarked` takes the mark off again. The nearest one counts. A mark on a module, in `module-info.java`, marks every class from the same folder or jar as its `module-info.class`, unless something nearer says otherwise. A jar that has the file only under `META-INF/versions/` counts in a multi-release jar, as `java` reads it there, and not in any other jar. A `module-info.class` that can't be read has no effect.

Nothing is reported in a method, constructor or class with an annotation named `Generated`, such as `lombok.Generated`, or in the classes and lambdas written inside one. What such code declares still counts for the code that calls it, and so does what it stores in your fields. An annotation that the compiler doesn't keep in the class file, such as `javax.annotation.processing.Generated`, can't be seen.

### Which annotations count

An annotation named `Nullable` counts, from JSpecify or any other library, whether the class file keeps it for run time or not. It counts in unmarked code too. Other names, such as `NotNull` or `CheckForNull`, mean nothing to the check, and `NonNull` counts only from JSpecify.

On an array, JSpecify's `@Nullable String[]` says that the elements may be null, and `String @Nullable []` that the array may. An annotation that isn't written for types, such as `@Nullable String[]` with JSR-305's, says that the array may be null. Some annotations can stand on a declaration and on a type, and then `javac` records both readings. The check can't tell which you meant, so it says nothing of either the array or the element.

### What an `assert` and Guava's tests say

The check takes every `assert` to be on: what it says holds after it, such as both sides of `assert a != null && b != null`, the type in `assert x instanceof User`, and that `assert map.containsKey(key)` was true. An `assert` that assigns a field, or a variable declared before it, is left as written, since the assignment doesn't happen when asserts are off. So is what `putIfAbsent` puts inside one. A test inside an `assert` doesn't count for a field or a collection that a call in the same `assert` may have changed, such as `assert load() && this.user != null` where `load()` sets `user`.

`com.google.common.base.Preconditions.checkNotNull` and `com.google.common.base.Verify.verifyNotNull`, with any arguments, test their first argument and nothing else. They are told by these names, whether Guava is on the class path or not.

### When the check forgets a field test

When the compiler reports that something may have changed a field after you tested or set it, the message names the cause from this list:

- a method call
- the first use of a class
- a `synchronized` block
- a `catch` block
- a write to the field that may store null

A call makes the check forget a field test when the call can set that field to null, either itself or through anything it can reach. The check also counts these as able to set the field to null:

- every reachable method that overrides the called method
- lambdas that you pass to the library, and the `toString` and `hashCode` methods that the library calls
- the initialization of a class
- a call into C, and any method that can write more than 256 different fields (both count as setting every field to null)
- in classes checked without a `main` method, a call to a method that none of the given classes implement, because your callers may implement it; inside the library, that applies to types your classes take as a parameter or keep in a field, or a supertype of one, such as a `Consumer` passed to `forEach`

In a program with threads or a shutdown hook, a field that another thread can set to null also loses its test at:

- any call that may let another thread run, including a call that can wait (also for input or output), take a lock, start a thread, or initialize a class; in a program with a shutdown hook, every call to your own code counts
- anything that can show what another thread wrote, including reading a `volatile` field here, calling a method that reads or writes a `volatile` field, everything in `java.util.concurrent`, a `VarHandle` in any mode except `get` and `set`, the `Thread` methods `isAlive`, `isInterrupted`, `interrupted`, `getState`, `getThreadGroup`, `getUncaughtExceptionHandler`, and `getStackTrace`, and `poll`, `remove`, `enqueue`, and `isEnqueued` on references and their queues

### Exact rules for maps and queues

The check recognizes four collection patterns:

| Collection | Earlier check or loop | Trusted read |
| --- | --- | --- |
| Map | `containsKey(key)` returned `true` | `get(key)` for the same key |
| Map | `putIfAbsent(key, value)` with a `new` object or a constant | `get(key)` for the same key |
| Map | Loop over `keySet()` | `get(key)` only for the key the loop gave |
| Queue | `isEmpty()` returned `false` | `peek()` or `poll()` |

All four conditions must hold for the check to trust the read:

- The map or queue lives in a field of `this` or a `static` field, and the key (for a map) is a local variable or parameter. A collection held in a local variable or parameter does not count.
- The field's declaration states what it holds without `@Nullable` (such as `Map<String, City>`, rather than `Map<String, @Nullable City>`, a raw `Map`, or `Map<String, T>`). The check takes that declaration at its word, just as it does for what a `List` returns, so code that puts null into such a collection is not reported.
- The field is declared as `Map`, `HashMap`, `LinkedHashMap`, `TreeMap`, `SortedMap`, `NavigableMap`, `SequencedMap`, `Queue`, `Deque`, `ArrayDeque`, `PriorityQueue`, or `LinkedList`, and holds one of the library's own implementations. That holds when every write to the field stores `new HashMap<>()` or another of those classes, or `Map.of`. Otherwise, no class of yours may extend or implement the declared type, and for an interface the program (your code and the library) must not create a concurrent, blocking, synchronized, or weak collection, a `Hashtable`, or a `Properties`. A field that a `VarHandle` or a field updater can set counts as holding something else.
- Nothing between the check and the read can change any collection. That excludes any call that reaches a method which adds or removes elements, any write to the field, and any other thread that could do either. It also excludes cases where the check itself changes the field (such as a key's `hashCode` replacing the field) or where the constructor of a `putIfAbsent` value replaces the field.

The check assumes that keys and comparators behave as expected, so their `equals`, `hashCode`, and `compare` methods do not change the map. When a key mutates after insertion so that its `equals` or `hashCode` changes, or when a comparator contradicts itself, the `Map` documentation leaves the behavior open and `get` may return null even after `containsKey` returned `true`.

### Exact rules for runtime null checks

The setting works with every `level`, including `"off"`. `brolgac --settings` shows it for a program that was built with it, and `--check --throws` lists the exception.

These parameters get no runtime null check:

- the parameter of `equals(Object)`, because the documentation of `Object.equals` requires `x.equals(null)` to return `false`; declare it `@Nullable`
- the parameter of an enum's `valueOf(String)`, which throws its own exception
- any parameter in code annotated `Generated`, which the build's own check skips too
- a lambda's parameter, unless you wrote `@NonNull` on it
- any parameter of a `native` or `abstract` method, which has no body
- a parameter that the method already tests at the start of its body

For the last case, the method must begin with a run of these statements, outside any `try`:

- `if (name == null) throw …;`, also as `a == null || b == null`. Another kind of condition after `||` is fine, but ends the run.
- `Objects.requireNonNull(name)`, with no message, a literal, or a lambda as the message. The lambda may use `this`, parameters, and literals. The call can stand alone, be assigned back to the parameter, or be stored in a field of `this` or a `static` field of the class.
- A call to your own `static`, `private`, or `final` method whose whole body is such tests, followed by nothing or by the `return` of a tested parameter. Such a method can call another one, up to four deep.

In a constructor, the run can also contain `super()` of `Object`, `Record`, or `Enum`, and statements that store a parameter, a literal, or a `java.*` object created without arguments in an instance field of the class.

The added checks run in the order of the parameters, and before the tests that you wrote.

A `@NoAllocation` method that catches the exception of a runtime null check is refused, just like one that catches the exception of `Objects.requireNonNull`. Apart from that, the setting does not change whether a program builds, and `--check` without `--throws` reports the same.

### Checking without a `main` method

When you check classes without a `main` method, the compiler knows only the classes you give it:

- A field that nothing ever sets to null keeps its test everywhere only when the field is `private` and you pass its class together with every class nested in the same outermost class.
- The check assumes a map passed in by a caller is an ordinary map, even though the caller could pass a `ConcurrentHashMap` that another thread modifies.
- The check misses a callback that reaches the library inside another object, such as a `List<Listener>`.

Checking the whole program catches both of those caller cases.

### What the check does not catch

Some unsafe code passes without an error:

- The check skips any method with more than 4,096 bytecode instructions or more than 128 local variable slots.
- The check does not report values that come from code without nullness annotations.
- A method reference such as `x::length` and a pattern `switch` without `case null` count as null tests because `javac` inserts a check there, so they can still throw a `NullPointerException`.
- A field declared non-null holds null until its constructor stores to it, and an element of a new array holds null until you set it. The check believes the declaration there too.

Without `runtime-checks`, the compiled program behaves the same as on a JVM in every case. An annotation never removes a runtime null check. Only `runtime-checks = true` adds some, as described under [Runtime null checks](#runtime-null-checks).

### Configuration

In `brolga.toml`, `[null-safety]` controls the check:

- `level = "off"` is the default and skips the check.
- `level = "warn"` reports these uses and builds anyway. A build prints the first ten in full and says how many more there are; `--check` in place of `-o` lists them all, and so does the JSON report.
- `level = "error"` fails the build and lists every one.
- `packages` lists the packages to check. Without `packages`, a build checks the main class's package and the packages below it. Running `--check` without `--main` and without `packages` checks every class you give it.
- `runtime-checks = true` adds runtime null checks to the program. The default is `false`.
