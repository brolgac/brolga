# Known issues

What to watch for in brolgac 0.3.0, and what to do instead. [Differences from the JDK](jdk-differences.md) lists the parts of Java that are left out.

## Not working yet, or wrong

- US dollars are the only currency. `Currency.getInstance` throws `UnsupportedOperationException` for every other code, including EUR, except `XXX`, which stands for no currency. Print other amounts as a plain number beside the code (#503). For a locale without data, a currency's symbol and display name are its code.
- HTTPS and TLS sockets work on Linux only, with OpenSSL 3 or 4 on the machine where the program runs. On a Mac, send to a proxy on the same machine that adds TLS (#1179). A program can't bring its own key or trust store, and there is no TLS server (#1103).
- `HttpClient` speaks HTTP/1.1, also when a program asks for HTTP/2 (#1180). It has no `WebSocket` (#962).
- The null check is off by default. If you turn it on, many of its reports are about code that is safe, for example where a getter is tested and then called again. Keep the value in a local variable there (#1172).
- A method marked `@NoAllocation` can't look something up through `Collections.unmodifiableMap`. Use the map itself there (#1177).
- If you replace a library without rebuilding its callers, old code can still call a method made private or write a static field made final. Compile the program and its libraries against matching versions (#113).
- A `NullPointerException` from inside the class library, such as `"a".compareTo(null)`, has no message. Check the argument first if you need one. Another live thread's stack can be empty; use thread names and the deadlock report to investigate waits (#457).
- Long loops and regular expressions can delay signals and shutdown hooks. Break up the work and bound the input (#120).
- Use class files that pass JVM verification. Invalid bytecode can crash the compiler or give a wrong result (#166).
- `Math.random()` and `StrictMath.random()` share a generator. Constructing an unseeded `Random` advances it to obtain a seed. Use separate explicitly seeded instances for repeatable sequences (#232).
- Choosing a logging format conditionally can include unnecessary time-zone data or leave required data out. If it is missing, the logger warns on standard error and uses the default format. Set the format key directly and avoid zone conversions if you need predictable output (#265).
- A callback from C needs x86-64 Linux. While C runs it, no other Java thread can, and a wait that only another thread could end stops the program with a report. Don't call back from a signal handler that interrupted `malloc` or `free` (#379).
- On macOS, a move that fails because an ExFAT volume is full can leave a partial copy at the target. The source stays whole. Remove the copy yourself (#840).
- If you override `LogRecord.getSourceClassName()`, return a stable value. A getter that changes on each call can put a different source in the log than on OpenJDK.
- `StringWriter`, `PriorityQueue`, `DecimalFormat`, `ChoiceFormat` and a few other library classes differ in small ways, mostly in what they throw or accept (#647).

## Behaves differently from OpenJDK

- Threads take turns on one operating-system thread. Parallel streams run sequentially. A loop waiting for a flag can prevent the setter from running; call `Thread.onSpinWait()` or use a latch (#164). A thread that waits for a socket, a pipe or the console lets the others run. Reading and writing a file on a disk holds up all of them until it is done.
- A class-path resource whose name is computed at run time may be absent. Check build warnings and use `--resources=all` for ordinary resources; hidden resources still need an explicit reference.
- The executable passes every argument to `main`. Set a heap limit with `--max-heap` when building or `BROLGA_MAX_HEAP` when running. Without one, a container's memory limit (cgroup v2) sets it, and without that it is three quarters of the machine's memory.
- Collection order, object hashes, thread IDs, private class names and inferred log sources can differ. Sort output if order matters. Some `Math` results differ in their last digits. File-type detection depends on the host and can return null for a type OpenJDK recognises.
- Most formatting data is for English and the root locale. Missing names or patterns can throw at run time. Use ISO dates and numeric offsets. `en-US-u-rg-gbzzzz` cannot select British formatting here; use `en-GB` (#450).
- For Thai Buddhist and Minguo dates, `WeekFields.ISO.weekOfWeekBasedYear()` can give week 1 instead of 53. Convert to `LocalDate` before asking for the ISO week. Thai Buddhist parsing can reject dates outside ISO ranges. Selecting a calendar with a tag such as `th-TH-u-ca-buddhist` can throw; choose the chronology explicitly or use a JVM (#36, decision 0059).

The [complete feature table](https://github.com/brolgac/brolga/releases/download/v0.3.0/status.html) also records allowed differences in empty-object identity, blocker objects, concurrent stream modification, NaN bits, calendar text and hashes, Greek sigma case mapping and time-zone rules after 2100.
