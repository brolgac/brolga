"""Writes LockMapBuffer.java, LockMapCollections.java, LockMapSorted.java and LockMapStreams.java
from the JVM's lock map in lock_map_jvm.txt.

lock_map_jvm.txt is the output of LockMapProbe.java, which finds every public method by
reflection. Run it with one carrier, as the differential oracle does:

    java -Djdk.virtualThreadScheduler.parallelism=1 -Djdk.virtualThreadScheduler.maxPoolSize=1 \\
        --add-opens java.base/java.io=ALL-UNNAMED LockMapProbe.java > lock_map_jvm.txt

Compiled programs have no reflection, so each fixture makes the same calls with one explicit
lambda per method, and prints the same three facts per method:
- mon: whether the call waits while another thread holds each candidate monitor;
- call: whether it waits while another thread is parked in a callback of the same object;
- cb: which candidate monitors the call's own callbacks see held (H) or not (-), or none when it
  makes no callback.

Run from this folder: python3 lock_map.py
"""

import pathlib
import re

HERE = pathlib.Path(__file__).parent
FIXTURES = HERE.parent.parent / "fixtures"

# Methods a fixture leaves out: the bridge javac cannot call, methods the library does not provide
# (each is an unresolved-method finding, listed in the stage report), and rows whose difference
# is not about locks.
SKIP = {
    ("StringBuffer", "compareTo(Object)"),
}

ARGS = {
    "int": "0",
    "long": "0L",
    "boolean": "false",
    "char": "'a'",
    "float": "0f",
    "double": "0d",
    "String": '"a"',
    "Object": "(Object) new Rec()",
    "CharSequence": "(CharSequence) new Rec()",
    "StringBuffer": 'new StringBuffer("a")',
    "char[]": "new char[] {'a'}",
    "byte[]": "new byte[] {97}",
    "Object[]": "new Object[] {new Rec()}",
    "Collection": "(Collection) new RecColl()",
    "Map": "(Map) new RecMap()",
    "Function": "(Function) k -> { hook(); return null; }",
    "BiFunction": "(BiFunction) (k, v) -> { hook(); return null; }",
    "Consumer": "(Consumer) v -> hook()",
    "BiConsumer": "(BiConsumer) (k, v) -> hook()",
    "Predicate": "(Predicate) v -> { hook(); return false; }",
    "UnaryOperator": "(UnaryOperator) v -> { hook(); return null; }",
    "Comparator": "(Comparator) (p, q) -> { hook(); return 0; }",
    "IntFunction": "(IntFunction) n -> { hook(); return null; }",
    "PrintStream": "new PrintStream(new RecOut())",
    "PrintWriter": "new PrintWriter(new RecWriter())",
    "InputStream": "new RecIn()",
    "OutputStream": "new RecOut()",
    "Reader": "new RecReader()",
    "Writer": "new RecWriter()",
    "CharBuffer": "CharBuffer.allocate(8)",
    "Locale": "Locale.ROOT",
    "Charset": "StandardCharsets.UTF_8",
}


class Subject:
    """How a fixture makes a subject: its static type, an expression for {target, blocker target,
    candidate monitors...}, and a blocker statement on `b` that makes a callback."""

    def __init__(self, fixture, name, type_, make, blocker_type, blocker):
        self.fixture = fixture
        self.name = name
        self.type = type_
        self.make = make
        self.blocker_type = blocker_type
        self.blocker = blocker


def own(fixture, name, type_, expr, blocker, extra=""):
    """A subject whose monitor is itself, plus any extra candidates named in `extra`."""
    make = f"() -> {{ {type_} x = {expr}; return new Object[] {{x, x, x{extra}}}; }}"
    return Subject(fixture, name, type_, make, type_, blocker)


def wrapped(fixture, name, type_, inner_type, inner, outer, blocker):
    """A stream over `inner`: candidates are the stream itself and the inner object."""
    make = (f"() -> {{ {inner_type} i = {inner}; {type_} x = {outer}; "
            "return new Object[] {x, x, x, i}; }")
    return Subject(fixture, name, type_, make, type_, blocker)


def view(fixture, name, type_, owner_type, owner, view_expr, blocker):
    """A view whose monitor is its owner, which the blocker uses."""
    make = (f"() -> {{ {owner_type} o = {owner}; {type_} x = {view_expr}; "
            "return new Object[] {x, o, o}; }")
    return Subject(fixture, name, type_, make, owner_type, blocker)


IO = "try {{ {} }} catch (IOException e) {{ throw new UncheckedIOException(e); }}"

SUBJECTS = [
    own("LockMapBuffer", "StringBuffer", "StringBuffer", 'new StringBuffer("abc")',
        "b.append((CharSequence) new Rec());"),

    own("LockMapCollections", "Vector", "Vector", "vector()", "b.indexOf(new Rec());"),
    own("LockMapCollections", "Stack", "Stack", "stack()", "b.indexOf(new Rec());"),
    own("LockMapCollections", "Hashtable", "Hashtable", "hashtable()", "b.get(new Rec());"),
    own("LockMapCollections", "Properties", "Properties", "properties()",
        "b.forEach((k, v) -> hook());"),
    own("LockMapCollections", "synchronizedCollection", "Collection",
        'Collections.synchronizedCollection(new ArrayList<>(List.of("a", "b")))',
        "b.contains(new Rec());"),
    own("LockMapCollections", "synchronizedList", "List", "syncList()", "b.contains(new Rec());"),
    own("LockMapCollections", "synchronizedSet", "Set",
        'Collections.synchronizedSet(new HashSet<>(List.of("a", "b")))', "b.contains(new Rec());"),
    own("LockMapCollections", "synchronizedMap", "Map", "syncMap()", "b.get(new Rec());"),
    view("LockMapCollections", "synchronizedMap.keySet", "Set", "Map", "syncMap()", "o.keySet()",
         "b.get(new Rec());"),
    view("LockMapCollections", "synchronizedMap.entrySet", "Set", "Map", "syncMap()", "o.entrySet()",
         "b.get(new Rec());"),
    view("LockMapCollections", "synchronizedMap.values", "Collection", "Map", "syncMap()",
         "o.values()", "b.get(new Rec());"),
    view("LockMapCollections", "synchronizedList.subList", "List", "List", "syncList()",
         "o.subList(0, 2)", "b.contains(new Rec());"),
    view("LockMapCollections", "synchronizedList.iterator", "ListIterator", "List", "syncList()",
         "o.listIterator()", "b.contains(new Rec());"),
    view("LockMapCollections", "Hashtable.keySet", "Set", "Hashtable", "hashtable()", "o.keySet()",
         "b.get(new Rec());"),
    view("LockMapCollections", "Hashtable.entrySet", "Set", "Hashtable", "hashtable()",
         "o.entrySet()", "b.get(new Rec());"),
    view("LockMapCollections", "Hashtable.values", "Collection", "Hashtable", "hashtable()",
         "o.values()", "b.get(new Rec());"),
    view("LockMapCollections", "Hashtable.keySet.iterator", "Iterator", "Hashtable", "hashtable()",
         "o.keySet().iterator()", "b.get(new Rec());"),
    view("LockMapCollections", "Hashtable.keys", "Enumeration", "Hashtable", "hashtable()",
         "o.keys()", "b.get(new Rec());"),
    view("LockMapCollections", "Vector.iterator", "ListIterator", "Vector", "vector()",
         "o.listIterator()", "b.indexOf(new Rec());"),
    view("LockMapCollections", "Vector.subList", "List", "Vector", "vector()", "o.subList(0, 2)",
         "b.indexOf(new Rec());"),
    view("LockMapCollections", "Vector.elements", "Enumeration", "Vector", "vector()",
         "o.elements()", "b.indexOf(new Rec());"),

    own("LockMapSorted", "synchronizedSortedSet", "SortedSet", "syncSortedSet()",
        "b.contains(new Rec());"),
    own("LockMapSorted", "synchronizedNavigableSet", "NavigableSet", "syncNavigableSet()",
        "b.contains(new Rec());"),
    own("LockMapSorted", "synchronizedSortedMap", "SortedMap", "syncSortedMap()", "b.get(new Rec());"),
    own("LockMapSorted", "synchronizedNavigableMap", "NavigableMap", "syncNavigableMap()",
        "b.get(new Rec());"),
    view("LockMapSorted", "synchronizedSortedMap.subMap", "SortedMap", "SortedMap", "syncSortedMap()",
         'o.subMap("a", "z")', "b.get(new Rec());"),
    view("LockMapSorted", "synchronizedNavigableMap.headMap", "NavigableMap", "NavigableMap",
         "syncNavigableMap()", 'o.headMap("z", true)', "b.get(new Rec());"),
    view("LockMapSorted", "synchronizedNavigableMap.navigableKeySet", "NavigableSet", "NavigableMap",
         "syncNavigableMap()", "o.navigableKeySet()", "b.get(new Rec());"),
    view("LockMapSorted", "synchronizedNavigableSet.descendingSet", "NavigableSet", "NavigableSet",
         "syncNavigableSet()", "o.descendingSet()", "b.contains(new Rec());"),

    own("LockMapStreams", "PrintStream", "PrintStream", "new PrintStream(new RecOut())",
        'b.print("x");'),
    own("LockMapStreams", "PrintStream subclass", "PrintStream", "new PrintStream(new RecOut()) {}",
        'b.print("x");'),
    wrapped("LockMapStreams", "PrintWriter", "PrintWriter", "RecWriter", "new RecWriter()",
            "new PrintWriter(i)", 'b.print("x");'),
    wrapped("LockMapStreams", "BufferedWriter", "BufferedWriter", "RecWriter", "new RecWriter()",
            "new BufferedWriter(i)", IO.format('b.write("x"); b.flush();')),
    wrapped("LockMapStreams", "OutputStreamWriter", "OutputStreamWriter", "RecOut", "new RecOut()",
            "new OutputStreamWriter(i, StandardCharsets.UTF_8)", IO.format('b.write("x"); b.flush();')),
    wrapped("LockMapStreams", "BufferedReader", "BufferedReader", "RecReader", "new RecReader()",
            "new BufferedReader(i)", IO.format("b.readLine();")),
    wrapped("LockMapStreams", "InputStreamReader", "InputStreamReader", "RecIn", "new RecIn()",
            "new InputStreamReader(i, StandardCharsets.UTF_8)", IO.format("b.read();")),
    own("LockMapStreams", "BufferedInputStream", "BufferedInputStream",
        "new BufferedInputStream(new RecIn())", IO.format("b.read();")),
    own("LockMapStreams", "BufferedOutputStream", "BufferedOutputStream",
        "new BufferedOutputStream(new RecOut())", IO.format("b.write(1); b.flush();")),
]

DOC = {
    "LockMapBuffer": "{@code StringBuffer}",
    "LockMapCollections": "{@code Vector}, {@code Stack}, {@code Hashtable}, {@code Properties}, the "
                          "synchronized wrappers and their views",
    "LockMapSorted": "the sorted and navigable synchronized wrappers and their views",
    "LockMapStreams": "the print, buffered and character streams",
}


def read_table():
    """Each subject's method signatures, in the probe's order."""
    table = {}
    current = None
    for line in (HERE / "lock_map_jvm.txt").read_text().splitlines():
        if line.startswith("## "):
            current = re.match(r"## (.*) \(", line).group(1)
            table[current] = []
        else:
            table[current].append(line.split("\t")[0])
    return table


def call(subject, sig):
    name, params = re.match(r"(\w+)\((.*)\)", sig).groups()
    args = ", ".join(ARGS[p] for p in params.split(",")) if params else ""
    return f"x -> (({subject.type}) x).{name}({args})"


COMMON = r'''
    static volatile boolean held, done;
    static volatile Boolean waited;
    static volatile Thread parker;
    static volatile Runnable parkAction;
    static volatile boolean recording;
    static Object[] watch = new Object[0];
    static final TreeSet<String> seen = new TreeSet<>();

    /** Every callback the argument objects make comes here. */
    static void hook() {
        if (Thread.currentThread() == parker && parkAction != null) {
            Runnable r = parkAction;
            parkAction = null;
            r.run();
        } else if (recording) {
            StringBuilder s = new StringBuilder();
            for (Object w : watch) {
                s.append(Thread.holdsLock(w) ? 'H' : '-');
            }
            seen.add(s.toString());
        }
    }

    static final class Rec implements CharSequence, Comparable<Object> {
        @Override public boolean equals(Object o) { hook(); return o instanceof Rec || "a".equals(o); }
        @Override public int hashCode() { hook(); return "a".hashCode(); }
        @Override public String toString() { hook(); return "a"; }
        @Override public int length() { hook(); return 1; }
        @Override public char charAt(int i) { hook(); return 'a'; }
        @Override public CharSequence subSequence(int s, int e) { hook(); return "a".subSequence(s, e); }
        @Override public int compareTo(Object o) { hook(); return 0; }
    }

    static final class RecColl extends AbstractList<Object> {
        @Override public Object get(int i) { hook(); return new Rec(); }
        @Override public int size() { hook(); return 1; }
        @Override public Object[] toArray() { hook(); return new Object[] {new Rec()}; }
    }

    static final class RecMap extends AbstractMap<Object, Object> {
        @Override public Set<Map.Entry<Object, Object>> entrySet() {
            hook();
            return Set.of(new AbstractMap.SimpleEntry<>(new Rec(), new Rec()));
        }
    }

    static final class RecOut extends OutputStream {
        @Override public void write(int b) { hook(); }
        @Override public void write(byte[] b, int o, int l) { hook(); }
        @Override public void flush() { hook(); }
    }

    static final class RecWriter extends Writer {
        @Override public void write(char[] c, int o, int l) { hook(); }
        @Override public void flush() { hook(); }
        @Override public void close() { hook(); }
    }

    static final byte[] INPUT = "a=b\nc=d\n".getBytes(StandardCharsets.UTF_8);

    static final class RecIn extends InputStream {
        int at;
        @Override public int read() { hook(); return at < INPUT.length ? INPUT[at++] : -1; }
        @Override public int read(byte[] b, int o, int l) {
            hook();
            if (l == 0) return 0;
            if (at >= INPUT.length) return -1;
            int n = Math.min(l, INPUT.length - at);
            System.arraycopy(INPUT, at, b, o, n);
            at += n;
            return n;
        }
    }

    static final class RecReader extends Reader {
        int at;
        @Override public int read(char[] c, int o, int l) {
            hook();
            if (l == 0) return 0;
            if (at >= INPUT.length) return -1;
            int n = Math.min(l, INPUT.length - at);
            for (int i = 0; i < n; i++) c[o + i] = (char) INPUT[at + i];
            at += n;
            return n;
        }
        @Override public void close() { hook(); }
    }

    static Vector<Object> vector() {
        Vector<Object> v = new Vector<>();
        v.add("a");
        v.add("b");
        return v;
    }

    static Stack<Object> stack() {
        Stack<Object> s = new Stack<>();
        s.push("a");
        s.push("b");
        return s;
    }

    static Hashtable<Object, Object> hashtable() {
        Hashtable<Object, Object> h = new Hashtable<>();
        h.put("a", "b");
        h.put("c", "d");
        return h;
    }

    static Properties properties() {
        Properties p = new Properties();
        p.put("a", "b");
        return p;
    }

    static List<Object> syncList() {
        return Collections.synchronizedList(new ArrayList<>(List.of("a", "b")));
    }

    static Map<Object, Object> syncMap() {
        return Collections.synchronizedMap(new HashMap<>(Map.of("a", "b", "c", "d")));
    }

    static SortedSet<Object> syncSortedSet() {
        return Collections.synchronizedSortedSet(new TreeSet<>(List.of("a", "c")));
    }

    static NavigableSet<Object> syncNavigableSet() {
        return Collections.synchronizedNavigableSet(new TreeSet<>(List.of("a", "c")));
    }

    static SortedMap<Object, Object> syncSortedMap() {
        return Collections.synchronizedSortedMap(new TreeMap<>(Map.of("a", "b", "c", "d")));
    }

    static NavigableMap<Object, Object> syncNavigableMap() {
        return Collections.synchronizedNavigableMap(new TreeMap<>(Map.of("a", "b", "c", "d")));
    }

    /** {target, blocker target, candidate monitors...} */
    interface Make {
        Object[] make();
    }

    interface Call {
        void run(Object x) throws Exception;
    }

    static Runnable quiet(Call call, Object x) {
        return () -> {
            try {
                call.run(x);
            } catch (Throwable e) {
                // Only whether the call waited matters.
            }
        };
    }

    interface Holder {
        void hold(Runnable whileHeld);
    }

    static String pair(Holder holder, Runnable call) throws InterruptedException {
        held = false;
        done = false;
        waited = null;
        Thread h = Thread.ofVirtual().start(() -> holder.hold(() -> {
            held = true;
            for (int i = 0; i < 200; i++) Thread.yield();
            waited = !done;
        }));
        while (!held && h.isAlive()) Thread.yield();
        Thread t = Thread.ofVirtual().start(() -> {
            try {
                call.run();
            } finally {
                done = true;
            }
        });
        h.join();
        t.join();
        Boolean w = waited;
        return w == null ? "?" : w ? "W" : "F";
    }

    static void row(String sig, Make make, Call blocker, Call call) throws InterruptedException {
        Object[] solo = make.make();
        watch = Arrays.copyOfRange(solo, 2, solo.length);
        seen.clear();
        recording = true;
        quiet(call, solo[0]).run();
        recording = false;
        String cb = seen.isEmpty() ? "none" : String.join("/", seen);

        StringBuilder mon = new StringBuilder();
        for (int i = 2; i < solo.length; i++) {
            Object[] y = make.make();
            Object lock = y[i];
            mon.append(pair(r -> {
                synchronized (lock) {
                    r.run();
                }
            }, quiet(call, y[0])));
        }

        Object[] z = make.make();
        String c = pair(r -> {
            parker = Thread.currentThread();
            parkAction = r;
            quiet(blocker, z[1]).run();
            parkAction = null;
            parker = null;
        }, quiet(call, z[0]));

        System.out.println(sig + "\tmon=" + mon + "\tcall=" + c + "\tcb=" + cb);
    }
'''


def fixture(name, subjects, table):
    out = []
    w = out.append
    w("import java.io.*;")
    w("import java.nio.CharBuffer;")
    w("import java.nio.charset.StandardCharsets;")
    w("import java.util.*;")
    w("import java.util.function.*;")
    w("")
    w("/**")
    w(f" * Which monitor each public method of {DOC[name]} takes, and")
    w(" * whether its callbacks run under it: one row per method, from the JVM's lock map. Generated")
    w(" * by {@code tests/probes/lock_map/lock_map.py}.")
    w(" */")
    w('@SuppressWarnings({"unchecked", "rawtypes"})')
    w(f"public class {name} {{")
    out.extend(COMMON.strip("\n").split("\n"))
    for n, s in enumerate(subjects):
        w("")
        w(f"    static void subject{n}() throws InterruptedException {{")
        w(f'        System.out.println("## {s.name}");')
        w(f"        Make make = {s.make};")
        w(f"        Call blocker = o -> {{ {s.blocker_type} b = ({s.blocker_type}) o; {s.blocker} }};")
        for sig in table[s.name]:
            if (s.name, sig) in SKIP:
                continue
            w(f'        row("{sig}", make, blocker, {call(s, sig)});')
        w("    }")
    w("")
    w("    public static void main(String[] args) throws Exception {")
    w("        Thread.ofVirtual().start(() -> {")
    w("            try {")
    for n in range(len(subjects)):
        w(f"                subject{n}();")
    w("            } catch (InterruptedException e) {")
    w("                throw new RuntimeException(e);")
    w("            }")
    w("        }).join();")
    w("    }")
    w("}")
    (FIXTURES / f"{name}.java").write_text("\n".join(out) + "\n")


def main():
    table = read_table()
    for name in DOC:
        fixture(name, [s for s in SUBJECTS if s.fixture == name], table)


main()
