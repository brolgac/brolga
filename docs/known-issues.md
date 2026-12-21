# Known issues

What to watch for in brolgac 0.1.0, and what to do instead. [Differences from the JDK](jdk-differences.md) lists the parts of Java that are left out.

## Not working yet, or wrong

- US dollars are the only currency. `Currency.getInstance` throws `UnsupportedOperationException` for every other code, including EUR, except `XXX`, which stands for no currency. Print other amounts as a plain number beside the code (#503). For a locale without data, a currency's symbol and display name are its code.
- If you replace a library without rebuilding its callers, old code can still call a method made private or write a static field made final. Compile the program and its libraries against matching versions (#113).
- An implicit `NullPointerException` can have a null message. Supply your own message if you need one (#40). Another live thread's stack can be empty; use thread names and the deadlock report to investigate waits (#457).
- Dropping an `InheritableThreadLocal` can keep its value alive until every thread holding it ends. Reuse the key or call `remove()` on each such thread before dropping it (#348).
- Long loops and regular expressions can delay signals and shutdown hooks. Break up the work and bound the input. Keep hook output off pipes that can fill (#120, #163).
- Use class files that pass JVM verification. Invalid bytecode can crash the compiler or give a wrong result (#166).
- `Math.random()` and `StrictMath.random()` share a generator. Constructing an unseeded `Random` advances it to obtain a seed. Use separate explicitly seeded instances for repeatable sequences (#232).
- Choosing a logging format conditionally can include unnecessary time-zone data or leave required data out. If it is missing, the logger warns on standard error and uses the default format. Set the format key directly and avoid zone conversions if you need predictable output (#265).
- `removeFirst()` and `removeLast()` on a view of an empty `Collections.unmodifiableSortedMap`, such as `sequencedKeySet()`, throw `UnsupportedOperationException` instead of `NoSuchElementException`. Check `isEmpty()` first (#510).
- If you override `LogRecord.getSourceClassName()`, return a stable value. A getter that changes on each call can put a different source in the log than on OpenJDK.

## Behaves differently from OpenJDK

- Threads take turns on one operating-system thread. Parallel streams run sequentially. A loop waiting for a flag can prevent the setter from running; call `Thread.onSpinWait()` or use a latch (#164). A blocking file or pipe call can stall all threads; use a queue between threads (#163).
- A class-path resource whose name is computed at run time may be absent. Check build warnings and use `--resources=all` for ordinary resources; hidden resources still need an explicit reference.
- The executable passes every argument to `main`. Set a heap limit with `--max-heap` when building or `BROLGA_MAX_HEAP` when running. Without one, `Runtime.maxMemory()` reports physical memory.
- Collection order, object hashes, thread IDs, private class names and inferred log sources can differ. Sort output if order matters. Some `Math` results differ in their last digits. File-type detection depends on the host and can return null for a type OpenJDK recognises.
- Most formatting data is for English and the root locale. Missing names or patterns can throw at run time. Use ISO dates and numeric offsets. Format dates separately before passing them to `String.format` or a log message. `en-US-u-rg-gbzzzz` cannot select British formatting here; use `en-GB` (#450).
- For Thai Buddhist and Minguo dates, `WeekFields.ISO.weekOfWeekBasedYear()` can give week 1 instead of 53. Convert to `LocalDate` before asking for the ISO week. Thai Buddhist parsing can reject dates outside ISO ranges. Selecting a calendar with a tag such as `th-TH-u-ca-buddhist` can throw; choose the chronology explicitly or use a JVM (#36, decision 0059).

The [complete feature table](https://github.com/brolgac/brolga/releases/download/v0.1.0/status.html) also records allowed differences in empty-object identity, blocker objects, concurrent stream modification, NaN bits, calendar text and hashes, Greek sigma case mapping and time-zone rules after 2100.
