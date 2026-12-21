import java.io.*;
import java.lang.reflect.*;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.*;

/**
 * For each public method of each class that promises thread safety, on one carrier:
 * - mon: whether the call waits while another thread holds the object's monitor (self) or, for a
 *   reader or writer, its protected lock field (lock);
 * - call: whether the call waits while another thread is parked inside a callback of the same
 *   object (a yielding equals, charAt or sink write);
 * - cb: whether the call's own callbacks see the monitor held, per candidate.
 * W = waits, F = goes ahead, ? = the holder never reached a callback.
 */
public class LockMapProbe {
    static volatile boolean held, done;
    static volatile Boolean waited;
    static volatile Thread parker;
    static volatile Runnable parkAction;
    static volatile boolean recording;
    static Object[] watch = new Object[0];
    static final TreeSet<String> seen = new TreeSet<>();

    /** Every callback the probe's argument objects make comes here. */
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

    static final class Rec implements CharSequence, Comparable<Object>, Serializable {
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

    static Object defaultFor(Class<?> t) {
        if (t == boolean.class) return false;
        if (t == char.class) return 'a';
        if (t == byte.class) return (byte) 0;
        if (t == short.class) return (short) 0;
        if (t == int.class) return 0;
        if (t == long.class) return 0L;
        if (t == float.class) return 0f;
        if (t == double.class) return 0d;
        return null;
    }

    static Object arg(Class<?> t) {
        if (t.isPrimitive()) return defaultFor(t);
        if (t == String.class) return "a";
        if (t == char[].class) return new char[] {'a'};
        if (t == byte[].class) return new byte[] {97};
        if (t == int[].class) return new int[] {0};
        if (t.isArray()) {
            Object a = Array.newInstance(t.getComponentType(), 1);
            if (t.getComponentType().isAssignableFrom(Rec.class)) Array.set(a, 0, new Rec());
            return a;
        }
        if (t == PrintStream.class) return new PrintStream(new RecOut());
        if (t == PrintWriter.class) return new PrintWriter(new RecWriter());
        if (t == InputStream.class) return new RecIn();
        if (t == OutputStream.class) return new RecOut();
        if (t == Reader.class) return new RecReader();
        if (t == Writer.class) return new RecWriter();
        if (t == CharBuffer.class) return CharBuffer.allocate(8);
        if (t == Locale.class) return Locale.ROOT;
        if (t == Charset.class) return StandardCharsets.UTF_8;
        if (t == Class.class) return Object.class;
        if (t == StringBuffer.class) return new StringBuffer("a");
        if (t.isAssignableFrom(Rec.class)) return new Rec();
        if (t.isAssignableFrom(RecColl.class)) return new RecColl();
        if (t.isAssignableFrom(RecMap.class)) return new RecMap();
        if (t.isInterface()) {
            return Proxy.newProxyInstance(LockMapProbe.class.getClassLoader(), new Class<?>[] {t}, (p, m, a) -> {
                switch (m.getName()) {
                    case "equals": if (m.getParameterCount() == 1) return p == a[0]; break;
                    case "hashCode": if (m.getParameterCount() == 0) return 0; break;
                    case "toString": if (m.getParameterCount() == 0) return "proxy"; break;
                }
                hook();
                return defaultFor(m.getReturnType());
            });
        }
        return null;
    }

    /**
     * A subject: how to make one, the public type whose methods are probed, the monitor the JDK
     * documents for it (null for the object itself, or its Writer/Reader lock), and a call that
     * makes a callback.
     */
    record Subject(String name, Supplier<Object> make, Class<?> type, Function<Object, Object> owner,
            Consumer<Object> blocker) {}

    static Object lockField(Object o) {
        try {
            Class<?> c = o instanceof Writer ? Writer.class : Reader.class;
            Field f = c.getDeclaredField("lock");
            f.setAccessible(true);
            return f.get(o);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    static Object[] candidates(Subject s, Object x) {
        if (s.owner != null) {
            return new Object[] {s.owner.apply(x)};
        }
        if (x instanceof Writer || x instanceof Reader) {
            Object l = lockField(x);
            return l == x ? new Object[] {x} : new Object[] {x, l};
        }
        return new Object[] {x};
    }

    static String pair(Consumer<Runnable> holder, Runnable call) throws InterruptedException {
        held = false;
        done = false;
        waited = null;
        Thread h = Thread.ofVirtual().start(() -> holder.accept(() -> {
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

    static Runnable invoker(Method m, Object x) {
        Object[] args = new Object[m.getParameterCount()];
        Class<?>[] ps = m.getParameterTypes();
        for (int i = 0; i < args.length; i++) args[i] = arg(ps[i]);
        return () -> {
            try {
                m.invoke(x, args);
            } catch (Throwable e) {
                // The outcome of the call does not matter, only whether it waited.
            }
        };
    }

    static String sig(Method m) {
        StringJoiner j = new StringJoiner(",", m.getName() + "(", ")");
        for (Class<?> p : m.getParameterTypes()) j.add(p.getSimpleName());
        return j.toString();
    }

    static void probe(Subject s) throws Exception {
        Object sample = s.make.get();
        Object[] cands = candidates(s, sample);
        String names = s.owner != null ? "owner" : cands.length == 1 ? "self" : "self,lock";
        System.out.println("## " + s.name + " (" + sample.getClass().getName() + ", mon " + names + ")");
        List<Method> methods = new ArrayList<>();
        for (Method m : s.type.getMethods()) {
            if (Modifier.isStatic(m.getModifiers()) || m.getDeclaringClass() == Object.class) continue;
            methods.add(m);
        }
        methods.sort(Comparator.comparing(LockMapProbe::sig));
        String last = null;
        for (Method m : methods) {
            String sg = sig(m);
            if (sg.equals(last)) continue; // bridge methods
            last = sg;

            Object x = s.make.get();
            Object[] c = candidates(s, x);
            watch = c;
            seen.clear();
            recording = true;
            invoker(m, x).run();
            recording = false;
            String cb = seen.isEmpty() ? "none" : String.join("/", seen);

            StringBuilder mon = new StringBuilder();
            for (int i = 0; i < cands.length; i++) {
                Object y = s.make.get();
                Object lk = candidates(s, y)[i];
                mon.append(pair(r -> { synchronized (lk) { r.run(); } }, invoker(m, y)));
            }

            Object z = s.make.get();
            String call = pair(r -> {
                parker = Thread.currentThread();
                parkAction = r;
                s.blocker.accept(z);
                parkAction = null;
                parker = null;
            }, invoker(m, z));

            System.out.println(sg + "\tmon=" + mon + "\tcall=" + call + "\tcb=" + cb);
        }
    }

    static <T> Subject sub(String name, Supplier<T> make, Consumer<T> blocker) {
        @SuppressWarnings("unchecked")
        Consumer<Object> b = o -> blocker.accept((T) o);
        Class<?> type = make.get().getClass();
        while (!Modifier.isPublic(type.getModifiers())) type = type.getSuperclass();
        return new Subject(name, make::get, type, null, b);
    }

    /** A view: the probed object is {@code view(owner)}, and the monitor is the owner. */
    static <O, V> Subject view(String name, Class<?> type, Supplier<O> owner, Function<O, V> view,
            Consumer<O> blocker) {
        Map<Object, Object> owners = new IdentityHashMap<>();
        Supplier<Object> make = () -> {
            O o = owner.get();
            Object v = view.apply(o);
            owners.put(v, o);
            return v;
        };
        @SuppressWarnings("unchecked")
        Consumer<Object> b = v -> blocker.accept((O) owners.get(v));
        return new Subject(name, make, type, owners::get, b);
    }

    static Hashtable<Object, Object> hashtable() {
        Hashtable<Object, Object> h = new Hashtable<>();
        h.put("a", "b");
        h.put("c", "d");
        return h;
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

    static Vector<Object> vector() {
        Vector<Object> v = new Vector<>();
        v.add("a");
        v.add("b");
        return v;
    }

    static List<Subject> subjects() {
        List<Subject> l = new ArrayList<>();
        l.add(sub("StringBuffer", () -> new StringBuffer("abc"), b -> b.append(new Rec())));
        l.add(sub("Vector", LockMapProbe::vector, v -> v.indexOf(new Rec())));
        l.add(sub("Stack", () -> { Stack<Object> s = new Stack<>(); s.push("a"); s.push("b"); return s; },
                v -> v.indexOf(new Rec())));
        l.add(sub("Hashtable", LockMapProbe::hashtable,
                h -> h.get(new Rec())));
        l.add(sub("Properties", () -> { Properties p = new Properties(); p.put("a", "b"); return p; },
                p -> p.forEach((k, v) -> hook())));
        l.add(new Subject("synchronizedCollection", () -> Collections.synchronizedCollection(new ArrayList<>(List.of("a", "b"))),
                Collection.class, null, c -> ((Collection<?>) c).contains(new Rec())));
        l.add(new Subject("synchronizedList", LockMapProbe::syncList, List.class, null,
                c -> ((List<?>) c).contains(new Rec())));
        l.add(new Subject("synchronizedSet", () -> Collections.synchronizedSet(new HashSet<>(List.of("a", "b"))),
                Set.class, null, c -> ((Set<?>) c).contains(new Rec())));
        l.add(new Subject("synchronizedMap", LockMapProbe::syncMap, Map.class, null,
                c -> ((Map<?, ?>) c).get(new Rec())));
        l.add(view("synchronizedMap.keySet", Set.class, LockMapProbe::syncMap, Map::keySet, m -> m.get(new Rec())));
        l.add(view("synchronizedMap.entrySet", Set.class, LockMapProbe::syncMap, Map::entrySet, m -> m.get(new Rec())));
        l.add(view("synchronizedMap.values", Collection.class, LockMapProbe::syncMap, Map::values, m -> m.get(new Rec())));
        l.add(view("synchronizedList.subList", List.class, LockMapProbe::syncList, x -> x.subList(0, 2),
                x -> x.contains(new Rec())));
        l.add(view("synchronizedList.iterator", ListIterator.class, LockMapProbe::syncList, List::listIterator,
                x -> x.contains(new Rec())));
        l.add(view("Hashtable.keySet", Set.class, LockMapProbe::hashtable, Hashtable::keySet, h -> h.get(new Rec())));
        l.add(view("Hashtable.entrySet", Set.class, LockMapProbe::hashtable, Hashtable::entrySet, h -> h.get(new Rec())));
        l.add(view("Hashtable.values", Collection.class, LockMapProbe::hashtable, Hashtable::values, h -> h.get(new Rec())));
        l.add(view("Hashtable.keySet.iterator", Iterator.class, LockMapProbe::hashtable, h -> h.keySet().iterator(),
                h -> h.get(new Rec())));
        l.add(view("Hashtable.keys", Enumeration.class, LockMapProbe::hashtable, Hashtable::keys, h -> h.get(new Rec())));
        l.add(view("Vector.iterator", ListIterator.class, LockMapProbe::vector, Vector::listIterator,
                v -> v.indexOf(new Rec())));
        l.add(view("Vector.subList", List.class, LockMapProbe::vector, v -> v.subList(0, 2), v -> v.indexOf(new Rec())));
        l.add(view("Vector.elements", Enumeration.class, LockMapProbe::vector, Vector::elements, v -> v.indexOf(new Rec())));
        l.add(new Subject("synchronizedSortedSet", LockMapProbe::syncSortedSet, SortedSet.class, null,
                c -> ((Set<?>) c).contains(new Rec())));
        l.add(new Subject("synchronizedNavigableSet", LockMapProbe::syncNavigableSet, NavigableSet.class, null,
                c -> ((Set<?>) c).contains(new Rec())));
        l.add(new Subject("synchronizedSortedMap", LockMapProbe::syncSortedMap, SortedMap.class, null,
                c -> ((Map<?, ?>) c).get(new Rec())));
        l.add(new Subject("synchronizedNavigableMap", LockMapProbe::syncNavigableMap, NavigableMap.class, null,
                c -> ((Map<?, ?>) c).get(new Rec())));
        l.add(view("synchronizedSortedMap.subMap", SortedMap.class, LockMapProbe::syncSortedMap,
                m -> m.subMap("a", "z"), m -> m.get(new Rec())));
        l.add(view("synchronizedNavigableMap.headMap", NavigableMap.class, LockMapProbe::syncNavigableMap,
                m -> m.headMap("z", true), m -> m.get(new Rec())));
        l.add(view("synchronizedNavigableMap.navigableKeySet", NavigableSet.class, LockMapProbe::syncNavigableMap,
                NavigableMap::navigableKeySet, m -> m.get(new Rec())));
        l.add(view("synchronizedNavigableSet.descendingSet", NavigableSet.class, LockMapProbe::syncNavigableSet,
                NavigableSet::descendingSet, x -> x.contains(new Rec())));
        l.add(sub("PrintStream", () -> new PrintStream(new RecOut()), p -> p.print("x")));
        l.add(sub("PrintStream subclass", () -> new PrintStream(new RecOut()) {}, p -> p.print("x")));
        l.add(sub("PrintWriter", () -> new PrintWriter(new RecWriter()), p -> p.print("x")));
        l.add(sub("BufferedWriter", () -> new BufferedWriter(new RecWriter()), w -> {
            try { w.write("x"); w.flush(); } catch (IOException e) { throw new UncheckedIOException(e); }
        }));
        l.add(sub("OutputStreamWriter", () -> new OutputStreamWriter(new RecOut(), StandardCharsets.UTF_8), w -> {
            try { w.write("x"); w.flush(); } catch (IOException e) { throw new UncheckedIOException(e); }
        }));
        l.add(sub("BufferedReader", () -> new BufferedReader(new RecReader()), r -> {
            try { r.readLine(); } catch (IOException e) { throw new UncheckedIOException(e); }
        }));
        l.add(sub("InputStreamReader", () -> new InputStreamReader(new RecIn(), StandardCharsets.UTF_8), r -> {
            try { r.read(); } catch (IOException e) { throw new UncheckedIOException(e); }
        }));
        l.add(sub("BufferedInputStream", () -> new BufferedInputStream(new RecIn()), r -> {
            try { r.read(); } catch (IOException e) { throw new UncheckedIOException(e); }
        }));
        l.add(sub("BufferedOutputStream", () -> new BufferedOutputStream(new RecOut()), w -> {
            try { w.write(1); w.flush(); } catch (IOException e) { throw new UncheckedIOException(e); }
        }));
        return l;
    }

    public static void main(String[] args) throws Exception {
        Set<String> only = new HashSet<>(Arrays.asList(args));
        Thread.ofVirtual().start(() -> {
            try {
                for (Subject s : subjects()) {
                    if (only.isEmpty() || only.contains(s.name)) probe(s);
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }).join();
    }
}
