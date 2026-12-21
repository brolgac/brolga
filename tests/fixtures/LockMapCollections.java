import java.io.*;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.*;

/**
 * Which monitor each public method of {@code Vector}, {@code Stack}, {@code Hashtable}, {@code Properties}, the synchronized wrappers and their views takes, and
 * whether its callbacks run under it: one row per method, from the JVM's lock map. Generated
 * by {@code tests/probes/lock_map/lock_map.py}.
 */
@SuppressWarnings({"unchecked", "rawtypes"})
public class LockMapCollections {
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

    static void subject0() throws InterruptedException {
        System.out.println("## Vector");
        Make make = () -> { Vector x = vector(); return new Object[] {x, x, x}; };
        Call blocker = o -> { Vector b = (Vector) o; b.indexOf(new Rec()); };
        row("add(Object)", make, blocker, x -> ((Vector) x).add((Object) new Rec()));
        row("add(int,Object)", make, blocker, x -> ((Vector) x).add(0, (Object) new Rec()));
        row("addAll(Collection)", make, blocker, x -> ((Vector) x).addAll((Collection) new RecColl()));
        row("addAll(int,Collection)", make, blocker, x -> ((Vector) x).addAll(0, (Collection) new RecColl()));
        row("addElement(Object)", make, blocker, x -> ((Vector) x).addElement((Object) new Rec()));
        row("addFirst(Object)", make, blocker, x -> ((Vector) x).addFirst((Object) new Rec()));
        row("addLast(Object)", make, blocker, x -> ((Vector) x).addLast((Object) new Rec()));
        row("capacity()", make, blocker, x -> ((Vector) x).capacity());
        row("clear()", make, blocker, x -> ((Vector) x).clear());
        row("clone()", make, blocker, x -> ((Vector) x).clone());
        row("contains(Object)", make, blocker, x -> ((Vector) x).contains((Object) new Rec()));
        row("containsAll(Collection)", make, blocker, x -> ((Vector) x).containsAll((Collection) new RecColl()));
        row("copyInto(Object[])", make, blocker, x -> ((Vector) x).copyInto(new Object[] {new Rec()}));
        row("elementAt(int)", make, blocker, x -> ((Vector) x).elementAt(0));
        row("elements()", make, blocker, x -> ((Vector) x).elements());
        row("ensureCapacity(int)", make, blocker, x -> ((Vector) x).ensureCapacity(0));
        row("equals(Object)", make, blocker, x -> ((Vector) x).equals((Object) new Rec()));
        row("firstElement()", make, blocker, x -> ((Vector) x).firstElement());
        row("forEach(Consumer)", make, blocker, x -> ((Vector) x).forEach((Consumer) v -> hook()));
        row("get(int)", make, blocker, x -> ((Vector) x).get(0));
        row("getFirst()", make, blocker, x -> ((Vector) x).getFirst());
        row("getLast()", make, blocker, x -> ((Vector) x).getLast());
        row("hashCode()", make, blocker, x -> ((Vector) x).hashCode());
        row("indexOf(Object)", make, blocker, x -> ((Vector) x).indexOf((Object) new Rec()));
        row("indexOf(Object,int)", make, blocker, x -> ((Vector) x).indexOf((Object) new Rec(), 0));
        row("insertElementAt(Object,int)", make, blocker, x -> ((Vector) x).insertElementAt((Object) new Rec(), 0));
        row("isEmpty()", make, blocker, x -> ((Vector) x).isEmpty());
        row("iterator()", make, blocker, x -> ((Vector) x).iterator());
        row("lastElement()", make, blocker, x -> ((Vector) x).lastElement());
        row("lastIndexOf(Object)", make, blocker, x -> ((Vector) x).lastIndexOf((Object) new Rec()));
        row("lastIndexOf(Object,int)", make, blocker, x -> ((Vector) x).lastIndexOf((Object) new Rec(), 0));
        row("listIterator()", make, blocker, x -> ((Vector) x).listIterator());
        row("listIterator(int)", make, blocker, x -> ((Vector) x).listIterator(0));
        row("parallelStream()", make, blocker, x -> ((Vector) x).parallelStream());
        row("remove(Object)", make, blocker, x -> ((Vector) x).remove((Object) new Rec()));
        row("remove(int)", make, blocker, x -> ((Vector) x).remove(0));
        row("removeAll(Collection)", make, blocker, x -> ((Vector) x).removeAll((Collection) new RecColl()));
        row("removeAllElements()", make, blocker, x -> ((Vector) x).removeAllElements());
        row("removeElement(Object)", make, blocker, x -> ((Vector) x).removeElement((Object) new Rec()));
        row("removeElementAt(int)", make, blocker, x -> ((Vector) x).removeElementAt(0));
        row("removeFirst()", make, blocker, x -> ((Vector) x).removeFirst());
        row("removeIf(Predicate)", make, blocker, x -> ((Vector) x).removeIf((Predicate) v -> { hook(); return false; }));
        row("removeLast()", make, blocker, x -> ((Vector) x).removeLast());
        row("replaceAll(UnaryOperator)", make, blocker, x -> ((Vector) x).replaceAll((UnaryOperator) v -> { hook(); return null; }));
        row("retainAll(Collection)", make, blocker, x -> ((Vector) x).retainAll((Collection) new RecColl()));
        row("reversed()", make, blocker, x -> ((Vector) x).reversed());
        row("set(int,Object)", make, blocker, x -> ((Vector) x).set(0, (Object) new Rec()));
        row("setElementAt(Object,int)", make, blocker, x -> ((Vector) x).setElementAt((Object) new Rec(), 0));
        row("setSize(int)", make, blocker, x -> ((Vector) x).setSize(0));
        row("size()", make, blocker, x -> ((Vector) x).size());
        row("sort(Comparator)", make, blocker, x -> ((Vector) x).sort((Comparator) (p, q) -> { hook(); return 0; }));
        row("spliterator()", make, blocker, x -> ((Vector) x).spliterator());
        row("stream()", make, blocker, x -> ((Vector) x).stream());
        row("subList(int,int)", make, blocker, x -> ((Vector) x).subList(0, 0));
        row("toArray()", make, blocker, x -> ((Vector) x).toArray());
        row("toArray(IntFunction)", make, blocker, x -> ((Vector) x).toArray((IntFunction) n -> { hook(); return null; }));
        row("toArray(Object[])", make, blocker, x -> ((Vector) x).toArray(new Object[] {new Rec()}));
        row("toString()", make, blocker, x -> ((Vector) x).toString());
        row("trimToSize()", make, blocker, x -> ((Vector) x).trimToSize());
    }

    static void subject1() throws InterruptedException {
        System.out.println("## Stack");
        Make make = () -> { Stack x = stack(); return new Object[] {x, x, x}; };
        Call blocker = o -> { Stack b = (Stack) o; b.indexOf(new Rec()); };
        row("add(Object)", make, blocker, x -> ((Stack) x).add((Object) new Rec()));
        row("add(int,Object)", make, blocker, x -> ((Stack) x).add(0, (Object) new Rec()));
        row("addAll(Collection)", make, blocker, x -> ((Stack) x).addAll((Collection) new RecColl()));
        row("addAll(int,Collection)", make, blocker, x -> ((Stack) x).addAll(0, (Collection) new RecColl()));
        row("addElement(Object)", make, blocker, x -> ((Stack) x).addElement((Object) new Rec()));
        row("addFirst(Object)", make, blocker, x -> ((Stack) x).addFirst((Object) new Rec()));
        row("addLast(Object)", make, blocker, x -> ((Stack) x).addLast((Object) new Rec()));
        row("capacity()", make, blocker, x -> ((Stack) x).capacity());
        row("clear()", make, blocker, x -> ((Stack) x).clear());
        row("clone()", make, blocker, x -> ((Stack) x).clone());
        row("contains(Object)", make, blocker, x -> ((Stack) x).contains((Object) new Rec()));
        row("containsAll(Collection)", make, blocker, x -> ((Stack) x).containsAll((Collection) new RecColl()));
        row("copyInto(Object[])", make, blocker, x -> ((Stack) x).copyInto(new Object[] {new Rec()}));
        row("elementAt(int)", make, blocker, x -> ((Stack) x).elementAt(0));
        row("elements()", make, blocker, x -> ((Stack) x).elements());
        row("empty()", make, blocker, x -> ((Stack) x).empty());
        row("ensureCapacity(int)", make, blocker, x -> ((Stack) x).ensureCapacity(0));
        row("equals(Object)", make, blocker, x -> ((Stack) x).equals((Object) new Rec()));
        row("firstElement()", make, blocker, x -> ((Stack) x).firstElement());
        row("forEach(Consumer)", make, blocker, x -> ((Stack) x).forEach((Consumer) v -> hook()));
        row("get(int)", make, blocker, x -> ((Stack) x).get(0));
        row("getFirst()", make, blocker, x -> ((Stack) x).getFirst());
        row("getLast()", make, blocker, x -> ((Stack) x).getLast());
        row("hashCode()", make, blocker, x -> ((Stack) x).hashCode());
        row("indexOf(Object)", make, blocker, x -> ((Stack) x).indexOf((Object) new Rec()));
        row("indexOf(Object,int)", make, blocker, x -> ((Stack) x).indexOf((Object) new Rec(), 0));
        row("insertElementAt(Object,int)", make, blocker, x -> ((Stack) x).insertElementAt((Object) new Rec(), 0));
        row("isEmpty()", make, blocker, x -> ((Stack) x).isEmpty());
        row("iterator()", make, blocker, x -> ((Stack) x).iterator());
        row("lastElement()", make, blocker, x -> ((Stack) x).lastElement());
        row("lastIndexOf(Object)", make, blocker, x -> ((Stack) x).lastIndexOf((Object) new Rec()));
        row("lastIndexOf(Object,int)", make, blocker, x -> ((Stack) x).lastIndexOf((Object) new Rec(), 0));
        row("listIterator()", make, blocker, x -> ((Stack) x).listIterator());
        row("listIterator(int)", make, blocker, x -> ((Stack) x).listIterator(0));
        row("parallelStream()", make, blocker, x -> ((Stack) x).parallelStream());
        row("peek()", make, blocker, x -> ((Stack) x).peek());
        row("pop()", make, blocker, x -> ((Stack) x).pop());
        row("push(Object)", make, blocker, x -> ((Stack) x).push((Object) new Rec()));
        row("remove(Object)", make, blocker, x -> ((Stack) x).remove((Object) new Rec()));
        row("remove(int)", make, blocker, x -> ((Stack) x).remove(0));
        row("removeAll(Collection)", make, blocker, x -> ((Stack) x).removeAll((Collection) new RecColl()));
        row("removeAllElements()", make, blocker, x -> ((Stack) x).removeAllElements());
        row("removeElement(Object)", make, blocker, x -> ((Stack) x).removeElement((Object) new Rec()));
        row("removeElementAt(int)", make, blocker, x -> ((Stack) x).removeElementAt(0));
        row("removeFirst()", make, blocker, x -> ((Stack) x).removeFirst());
        row("removeIf(Predicate)", make, blocker, x -> ((Stack) x).removeIf((Predicate) v -> { hook(); return false; }));
        row("removeLast()", make, blocker, x -> ((Stack) x).removeLast());
        row("replaceAll(UnaryOperator)", make, blocker, x -> ((Stack) x).replaceAll((UnaryOperator) v -> { hook(); return null; }));
        row("retainAll(Collection)", make, blocker, x -> ((Stack) x).retainAll((Collection) new RecColl()));
        row("reversed()", make, blocker, x -> ((Stack) x).reversed());
        row("search(Object)", make, blocker, x -> ((Stack) x).search((Object) new Rec()));
        row("set(int,Object)", make, blocker, x -> ((Stack) x).set(0, (Object) new Rec()));
        row("setElementAt(Object,int)", make, blocker, x -> ((Stack) x).setElementAt((Object) new Rec(), 0));
        row("setSize(int)", make, blocker, x -> ((Stack) x).setSize(0));
        row("size()", make, blocker, x -> ((Stack) x).size());
        row("sort(Comparator)", make, blocker, x -> ((Stack) x).sort((Comparator) (p, q) -> { hook(); return 0; }));
        row("spliterator()", make, blocker, x -> ((Stack) x).spliterator());
        row("stream()", make, blocker, x -> ((Stack) x).stream());
        row("subList(int,int)", make, blocker, x -> ((Stack) x).subList(0, 0));
        row("toArray()", make, blocker, x -> ((Stack) x).toArray());
        row("toArray(IntFunction)", make, blocker, x -> ((Stack) x).toArray((IntFunction) n -> { hook(); return null; }));
        row("toArray(Object[])", make, blocker, x -> ((Stack) x).toArray(new Object[] {new Rec()}));
        row("toString()", make, blocker, x -> ((Stack) x).toString());
        row("trimToSize()", make, blocker, x -> ((Stack) x).trimToSize());
    }

    static void subject2() throws InterruptedException {
        System.out.println("## Hashtable");
        Make make = () -> { Hashtable x = hashtable(); return new Object[] {x, x, x}; };
        Call blocker = o -> { Hashtable b = (Hashtable) o; b.get(new Rec()); };
        row("clear()", make, blocker, x -> ((Hashtable) x).clear());
        row("clone()", make, blocker, x -> ((Hashtable) x).clone());
        row("compute(Object,BiFunction)", make, blocker, x -> ((Hashtable) x).compute((Object) new Rec(), (BiFunction) (k, v) -> { hook(); return null; }));
        row("computeIfAbsent(Object,Function)", make, blocker, x -> ((Hashtable) x).computeIfAbsent((Object) new Rec(), (Function) k -> { hook(); return null; }));
        row("computeIfPresent(Object,BiFunction)", make, blocker, x -> ((Hashtable) x).computeIfPresent((Object) new Rec(), (BiFunction) (k, v) -> { hook(); return null; }));
        row("contains(Object)", make, blocker, x -> ((Hashtable) x).contains((Object) new Rec()));
        row("containsKey(Object)", make, blocker, x -> ((Hashtable) x).containsKey((Object) new Rec()));
        row("containsValue(Object)", make, blocker, x -> ((Hashtable) x).containsValue((Object) new Rec()));
        row("elements()", make, blocker, x -> ((Hashtable) x).elements());
        row("entrySet()", make, blocker, x -> ((Hashtable) x).entrySet());
        row("equals(Object)", make, blocker, x -> ((Hashtable) x).equals((Object) new Rec()));
        row("forEach(BiConsumer)", make, blocker, x -> ((Hashtable) x).forEach((BiConsumer) (k, v) -> hook()));
        row("get(Object)", make, blocker, x -> ((Hashtable) x).get((Object) new Rec()));
        row("getOrDefault(Object,Object)", make, blocker, x -> ((Hashtable) x).getOrDefault((Object) new Rec(), (Object) new Rec()));
        row("hashCode()", make, blocker, x -> ((Hashtable) x).hashCode());
        row("isEmpty()", make, blocker, x -> ((Hashtable) x).isEmpty());
        row("keySet()", make, blocker, x -> ((Hashtable) x).keySet());
        row("keys()", make, blocker, x -> ((Hashtable) x).keys());
        row("merge(Object,Object,BiFunction)", make, blocker, x -> ((Hashtable) x).merge((Object) new Rec(), (Object) new Rec(), (BiFunction) (k, v) -> { hook(); return null; }));
        row("put(Object,Object)", make, blocker, x -> ((Hashtable) x).put((Object) new Rec(), (Object) new Rec()));
        row("putAll(Map)", make, blocker, x -> ((Hashtable) x).putAll((Map) new RecMap()));
        row("putIfAbsent(Object,Object)", make, blocker, x -> ((Hashtable) x).putIfAbsent((Object) new Rec(), (Object) new Rec()));
        row("remove(Object)", make, blocker, x -> ((Hashtable) x).remove((Object) new Rec()));
        row("remove(Object,Object)", make, blocker, x -> ((Hashtable) x).remove((Object) new Rec(), (Object) new Rec()));
        row("replace(Object,Object)", make, blocker, x -> ((Hashtable) x).replace((Object) new Rec(), (Object) new Rec()));
        row("replace(Object,Object,Object)", make, blocker, x -> ((Hashtable) x).replace((Object) new Rec(), (Object) new Rec(), (Object) new Rec()));
        row("replaceAll(BiFunction)", make, blocker, x -> ((Hashtable) x).replaceAll((BiFunction) (k, v) -> { hook(); return null; }));
        row("size()", make, blocker, x -> ((Hashtable) x).size());
        row("toString()", make, blocker, x -> ((Hashtable) x).toString());
        row("values()", make, blocker, x -> ((Hashtable) x).values());
    }

    static void subject3() throws InterruptedException {
        System.out.println("## Properties");
        Make make = () -> { Properties x = properties(); return new Object[] {x, x, x}; };
        Call blocker = o -> { Properties b = (Properties) o; b.forEach((k, v) -> hook()); };
        row("clear()", make, blocker, x -> ((Properties) x).clear());
        row("clone()", make, blocker, x -> ((Properties) x).clone());
        row("compute(Object,BiFunction)", make, blocker, x -> ((Properties) x).compute((Object) new Rec(), (BiFunction) (k, v) -> { hook(); return null; }));
        row("computeIfAbsent(Object,Function)", make, blocker, x -> ((Properties) x).computeIfAbsent((Object) new Rec(), (Function) k -> { hook(); return null; }));
        row("computeIfPresent(Object,BiFunction)", make, blocker, x -> ((Properties) x).computeIfPresent((Object) new Rec(), (BiFunction) (k, v) -> { hook(); return null; }));
        row("contains(Object)", make, blocker, x -> ((Properties) x).contains((Object) new Rec()));
        row("containsKey(Object)", make, blocker, x -> ((Properties) x).containsKey((Object) new Rec()));
        row("containsValue(Object)", make, blocker, x -> ((Properties) x).containsValue((Object) new Rec()));
        row("elements()", make, blocker, x -> ((Properties) x).elements());
        row("entrySet()", make, blocker, x -> ((Properties) x).entrySet());
        row("equals(Object)", make, blocker, x -> ((Properties) x).equals((Object) new Rec()));
        row("forEach(BiConsumer)", make, blocker, x -> ((Properties) x).forEach((BiConsumer) (k, v) -> hook()));
        row("get(Object)", make, blocker, x -> ((Properties) x).get((Object) new Rec()));
        row("getOrDefault(Object,Object)", make, blocker, x -> ((Properties) x).getOrDefault((Object) new Rec(), (Object) new Rec()));
        row("getProperty(String)", make, blocker, x -> ((Properties) x).getProperty("a"));
        row("getProperty(String,String)", make, blocker, x -> ((Properties) x).getProperty("a", "a"));
        row("hashCode()", make, blocker, x -> ((Properties) x).hashCode());
        row("isEmpty()", make, blocker, x -> ((Properties) x).isEmpty());
        row("keySet()", make, blocker, x -> ((Properties) x).keySet());
        row("keys()", make, blocker, x -> ((Properties) x).keys());
        row("list(PrintStream)", make, blocker, x -> ((Properties) x).list(new PrintStream(new RecOut())));
        row("list(PrintWriter)", make, blocker, x -> ((Properties) x).list(new PrintWriter(new RecWriter())));
        row("load(InputStream)", make, blocker, x -> ((Properties) x).load(new RecIn()));
        row("load(Reader)", make, blocker, x -> ((Properties) x).load(new RecReader()));
        row("loadFromXML(InputStream)", make, blocker, x -> ((Properties) x).loadFromXML(new RecIn()));
        row("merge(Object,Object,BiFunction)", make, blocker, x -> ((Properties) x).merge((Object) new Rec(), (Object) new Rec(), (BiFunction) (k, v) -> { hook(); return null; }));
        row("propertyNames()", make, blocker, x -> ((Properties) x).propertyNames());
        row("put(Object,Object)", make, blocker, x -> ((Properties) x).put((Object) new Rec(), (Object) new Rec()));
        row("putAll(Map)", make, blocker, x -> ((Properties) x).putAll((Map) new RecMap()));
        row("putIfAbsent(Object,Object)", make, blocker, x -> ((Properties) x).putIfAbsent((Object) new Rec(), (Object) new Rec()));
        row("remove(Object)", make, blocker, x -> ((Properties) x).remove((Object) new Rec()));
        row("remove(Object,Object)", make, blocker, x -> ((Properties) x).remove((Object) new Rec(), (Object) new Rec()));
        row("replace(Object,Object)", make, blocker, x -> ((Properties) x).replace((Object) new Rec(), (Object) new Rec()));
        row("replace(Object,Object,Object)", make, blocker, x -> ((Properties) x).replace((Object) new Rec(), (Object) new Rec(), (Object) new Rec()));
        row("replaceAll(BiFunction)", make, blocker, x -> ((Properties) x).replaceAll((BiFunction) (k, v) -> { hook(); return null; }));
        row("save(OutputStream,String)", make, blocker, x -> ((Properties) x).save(new RecOut(), "a"));
        row("setProperty(String,String)", make, blocker, x -> ((Properties) x).setProperty("a", "a"));
        row("size()", make, blocker, x -> ((Properties) x).size());
        row("store(OutputStream,String)", make, blocker, x -> ((Properties) x).store(new RecOut(), "a"));
        row("store(Writer,String)", make, blocker, x -> ((Properties) x).store(new RecWriter(), "a"));
        row("storeToXML(OutputStream,String)", make, blocker, x -> ((Properties) x).storeToXML(new RecOut(), "a"));
        row("storeToXML(OutputStream,String,Charset)", make, blocker, x -> ((Properties) x).storeToXML(new RecOut(), "a", StandardCharsets.UTF_8));
        row("storeToXML(OutputStream,String,String)", make, blocker, x -> ((Properties) x).storeToXML(new RecOut(), "a", "a"));
        row("stringPropertyNames()", make, blocker, x -> ((Properties) x).stringPropertyNames());
        row("toString()", make, blocker, x -> ((Properties) x).toString());
        row("values()", make, blocker, x -> ((Properties) x).values());
    }

    static void subject4() throws InterruptedException {
        System.out.println("## synchronizedCollection");
        Make make = () -> { Collection x = Collections.synchronizedCollection(new ArrayList<>(List.of("a", "b"))); return new Object[] {x, x, x}; };
        Call blocker = o -> { Collection b = (Collection) o; b.contains(new Rec()); };
        row("add(Object)", make, blocker, x -> ((Collection) x).add((Object) new Rec()));
        row("addAll(Collection)", make, blocker, x -> ((Collection) x).addAll((Collection) new RecColl()));
        row("clear()", make, blocker, x -> ((Collection) x).clear());
        row("contains(Object)", make, blocker, x -> ((Collection) x).contains((Object) new Rec()));
        row("containsAll(Collection)", make, blocker, x -> ((Collection) x).containsAll((Collection) new RecColl()));
        row("equals(Object)", make, blocker, x -> ((Collection) x).equals((Object) new Rec()));
        row("forEach(Consumer)", make, blocker, x -> ((Collection) x).forEach((Consumer) v -> hook()));
        row("hashCode()", make, blocker, x -> ((Collection) x).hashCode());
        row("isEmpty()", make, blocker, x -> ((Collection) x).isEmpty());
        row("iterator()", make, blocker, x -> ((Collection) x).iterator());
        row("parallelStream()", make, blocker, x -> ((Collection) x).parallelStream());
        row("remove(Object)", make, blocker, x -> ((Collection) x).remove((Object) new Rec()));
        row("removeAll(Collection)", make, blocker, x -> ((Collection) x).removeAll((Collection) new RecColl()));
        row("removeIf(Predicate)", make, blocker, x -> ((Collection) x).removeIf((Predicate) v -> { hook(); return false; }));
        row("retainAll(Collection)", make, blocker, x -> ((Collection) x).retainAll((Collection) new RecColl()));
        row("size()", make, blocker, x -> ((Collection) x).size());
        row("spliterator()", make, blocker, x -> ((Collection) x).spliterator());
        row("stream()", make, blocker, x -> ((Collection) x).stream());
        row("toArray()", make, blocker, x -> ((Collection) x).toArray());
        row("toArray(IntFunction)", make, blocker, x -> ((Collection) x).toArray((IntFunction) n -> { hook(); return null; }));
        row("toArray(Object[])", make, blocker, x -> ((Collection) x).toArray(new Object[] {new Rec()}));
    }

    static void subject5() throws InterruptedException {
        System.out.println("## synchronizedList");
        Make make = () -> { List x = syncList(); return new Object[] {x, x, x}; };
        Call blocker = o -> { List b = (List) o; b.contains(new Rec()); };
        row("add(Object)", make, blocker, x -> ((List) x).add((Object) new Rec()));
        row("add(int,Object)", make, blocker, x -> ((List) x).add(0, (Object) new Rec()));
        row("addAll(Collection)", make, blocker, x -> ((List) x).addAll((Collection) new RecColl()));
        row("addAll(int,Collection)", make, blocker, x -> ((List) x).addAll(0, (Collection) new RecColl()));
        row("addFirst(Object)", make, blocker, x -> ((List) x).addFirst((Object) new Rec()));
        row("addLast(Object)", make, blocker, x -> ((List) x).addLast((Object) new Rec()));
        row("clear()", make, blocker, x -> ((List) x).clear());
        row("contains(Object)", make, blocker, x -> ((List) x).contains((Object) new Rec()));
        row("containsAll(Collection)", make, blocker, x -> ((List) x).containsAll((Collection) new RecColl()));
        row("equals(Object)", make, blocker, x -> ((List) x).equals((Object) new Rec()));
        row("forEach(Consumer)", make, blocker, x -> ((List) x).forEach((Consumer) v -> hook()));
        row("get(int)", make, blocker, x -> ((List) x).get(0));
        row("getFirst()", make, blocker, x -> ((List) x).getFirst());
        row("getLast()", make, blocker, x -> ((List) x).getLast());
        row("hashCode()", make, blocker, x -> ((List) x).hashCode());
        row("indexOf(Object)", make, blocker, x -> ((List) x).indexOf((Object) new Rec()));
        row("isEmpty()", make, blocker, x -> ((List) x).isEmpty());
        row("iterator()", make, blocker, x -> ((List) x).iterator());
        row("lastIndexOf(Object)", make, blocker, x -> ((List) x).lastIndexOf((Object) new Rec()));
        row("listIterator()", make, blocker, x -> ((List) x).listIterator());
        row("listIterator(int)", make, blocker, x -> ((List) x).listIterator(0));
        row("parallelStream()", make, blocker, x -> ((List) x).parallelStream());
        row("remove(Object)", make, blocker, x -> ((List) x).remove((Object) new Rec()));
        row("remove(int)", make, blocker, x -> ((List) x).remove(0));
        row("removeAll(Collection)", make, blocker, x -> ((List) x).removeAll((Collection) new RecColl()));
        row("removeFirst()", make, blocker, x -> ((List) x).removeFirst());
        row("removeIf(Predicate)", make, blocker, x -> ((List) x).removeIf((Predicate) v -> { hook(); return false; }));
        row("removeLast()", make, blocker, x -> ((List) x).removeLast());
        row("replaceAll(UnaryOperator)", make, blocker, x -> ((List) x).replaceAll((UnaryOperator) v -> { hook(); return null; }));
        row("retainAll(Collection)", make, blocker, x -> ((List) x).retainAll((Collection) new RecColl()));
        row("reversed()", make, blocker, x -> ((List) x).reversed());
        row("set(int,Object)", make, blocker, x -> ((List) x).set(0, (Object) new Rec()));
        row("size()", make, blocker, x -> ((List) x).size());
        row("sort(Comparator)", make, blocker, x -> ((List) x).sort((Comparator) (p, q) -> { hook(); return 0; }));
        row("spliterator()", make, blocker, x -> ((List) x).spliterator());
        row("stream()", make, blocker, x -> ((List) x).stream());
        row("subList(int,int)", make, blocker, x -> ((List) x).subList(0, 0));
        row("toArray()", make, blocker, x -> ((List) x).toArray());
        row("toArray(IntFunction)", make, blocker, x -> ((List) x).toArray((IntFunction) n -> { hook(); return null; }));
        row("toArray(Object[])", make, blocker, x -> ((List) x).toArray(new Object[] {new Rec()}));
    }

    static void subject6() throws InterruptedException {
        System.out.println("## synchronizedSet");
        Make make = () -> { Set x = Collections.synchronizedSet(new HashSet<>(List.of("a", "b"))); return new Object[] {x, x, x}; };
        Call blocker = o -> { Set b = (Set) o; b.contains(new Rec()); };
        row("add(Object)", make, blocker, x -> ((Set) x).add((Object) new Rec()));
        row("addAll(Collection)", make, blocker, x -> ((Set) x).addAll((Collection) new RecColl()));
        row("clear()", make, blocker, x -> ((Set) x).clear());
        row("contains(Object)", make, blocker, x -> ((Set) x).contains((Object) new Rec()));
        row("containsAll(Collection)", make, blocker, x -> ((Set) x).containsAll((Collection) new RecColl()));
        row("equals(Object)", make, blocker, x -> ((Set) x).equals((Object) new Rec()));
        row("forEach(Consumer)", make, blocker, x -> ((Set) x).forEach((Consumer) v -> hook()));
        row("hashCode()", make, blocker, x -> ((Set) x).hashCode());
        row("isEmpty()", make, blocker, x -> ((Set) x).isEmpty());
        row("iterator()", make, blocker, x -> ((Set) x).iterator());
        row("parallelStream()", make, blocker, x -> ((Set) x).parallelStream());
        row("remove(Object)", make, blocker, x -> ((Set) x).remove((Object) new Rec()));
        row("removeAll(Collection)", make, blocker, x -> ((Set) x).removeAll((Collection) new RecColl()));
        row("removeIf(Predicate)", make, blocker, x -> ((Set) x).removeIf((Predicate) v -> { hook(); return false; }));
        row("retainAll(Collection)", make, blocker, x -> ((Set) x).retainAll((Collection) new RecColl()));
        row("size()", make, blocker, x -> ((Set) x).size());
        row("spliterator()", make, blocker, x -> ((Set) x).spliterator());
        row("stream()", make, blocker, x -> ((Set) x).stream());
        row("toArray()", make, blocker, x -> ((Set) x).toArray());
        row("toArray(IntFunction)", make, blocker, x -> ((Set) x).toArray((IntFunction) n -> { hook(); return null; }));
        row("toArray(Object[])", make, blocker, x -> ((Set) x).toArray(new Object[] {new Rec()}));
    }

    static void subject7() throws InterruptedException {
        System.out.println("## synchronizedMap");
        Make make = () -> { Map x = syncMap(); return new Object[] {x, x, x}; };
        Call blocker = o -> { Map b = (Map) o; b.get(new Rec()); };
        row("clear()", make, blocker, x -> ((Map) x).clear());
        row("compute(Object,BiFunction)", make, blocker, x -> ((Map) x).compute((Object) new Rec(), (BiFunction) (k, v) -> { hook(); return null; }));
        row("computeIfAbsent(Object,Function)", make, blocker, x -> ((Map) x).computeIfAbsent((Object) new Rec(), (Function) k -> { hook(); return null; }));
        row("computeIfPresent(Object,BiFunction)", make, blocker, x -> ((Map) x).computeIfPresent((Object) new Rec(), (BiFunction) (k, v) -> { hook(); return null; }));
        row("containsKey(Object)", make, blocker, x -> ((Map) x).containsKey((Object) new Rec()));
        row("containsValue(Object)", make, blocker, x -> ((Map) x).containsValue((Object) new Rec()));
        row("entrySet()", make, blocker, x -> ((Map) x).entrySet());
        row("equals(Object)", make, blocker, x -> ((Map) x).equals((Object) new Rec()));
        row("forEach(BiConsumer)", make, blocker, x -> ((Map) x).forEach((BiConsumer) (k, v) -> hook()));
        row("get(Object)", make, blocker, x -> ((Map) x).get((Object) new Rec()));
        row("getOrDefault(Object,Object)", make, blocker, x -> ((Map) x).getOrDefault((Object) new Rec(), (Object) new Rec()));
        row("hashCode()", make, blocker, x -> ((Map) x).hashCode());
        row("isEmpty()", make, blocker, x -> ((Map) x).isEmpty());
        row("keySet()", make, blocker, x -> ((Map) x).keySet());
        row("merge(Object,Object,BiFunction)", make, blocker, x -> ((Map) x).merge((Object) new Rec(), (Object) new Rec(), (BiFunction) (k, v) -> { hook(); return null; }));
        row("put(Object,Object)", make, blocker, x -> ((Map) x).put((Object) new Rec(), (Object) new Rec()));
        row("putAll(Map)", make, blocker, x -> ((Map) x).putAll((Map) new RecMap()));
        row("putIfAbsent(Object,Object)", make, blocker, x -> ((Map) x).putIfAbsent((Object) new Rec(), (Object) new Rec()));
        row("remove(Object)", make, blocker, x -> ((Map) x).remove((Object) new Rec()));
        row("remove(Object,Object)", make, blocker, x -> ((Map) x).remove((Object) new Rec(), (Object) new Rec()));
        row("replace(Object,Object)", make, blocker, x -> ((Map) x).replace((Object) new Rec(), (Object) new Rec()));
        row("replace(Object,Object,Object)", make, blocker, x -> ((Map) x).replace((Object) new Rec(), (Object) new Rec(), (Object) new Rec()));
        row("replaceAll(BiFunction)", make, blocker, x -> ((Map) x).replaceAll((BiFunction) (k, v) -> { hook(); return null; }));
        row("size()", make, blocker, x -> ((Map) x).size());
        row("values()", make, blocker, x -> ((Map) x).values());
    }

    static void subject8() throws InterruptedException {
        System.out.println("## synchronizedMap.keySet");
        Make make = () -> { Map o = syncMap(); Set x = o.keySet(); return new Object[] {x, o, o}; };
        Call blocker = o -> { Map b = (Map) o; b.get(new Rec()); };
        row("add(Object)", make, blocker, x -> ((Set) x).add((Object) new Rec()));
        row("addAll(Collection)", make, blocker, x -> ((Set) x).addAll((Collection) new RecColl()));
        row("clear()", make, blocker, x -> ((Set) x).clear());
        row("contains(Object)", make, blocker, x -> ((Set) x).contains((Object) new Rec()));
        row("containsAll(Collection)", make, blocker, x -> ((Set) x).containsAll((Collection) new RecColl()));
        row("equals(Object)", make, blocker, x -> ((Set) x).equals((Object) new Rec()));
        row("forEach(Consumer)", make, blocker, x -> ((Set) x).forEach((Consumer) v -> hook()));
        row("hashCode()", make, blocker, x -> ((Set) x).hashCode());
        row("isEmpty()", make, blocker, x -> ((Set) x).isEmpty());
        row("iterator()", make, blocker, x -> ((Set) x).iterator());
        row("parallelStream()", make, blocker, x -> ((Set) x).parallelStream());
        row("remove(Object)", make, blocker, x -> ((Set) x).remove((Object) new Rec()));
        row("removeAll(Collection)", make, blocker, x -> ((Set) x).removeAll((Collection) new RecColl()));
        row("removeIf(Predicate)", make, blocker, x -> ((Set) x).removeIf((Predicate) v -> { hook(); return false; }));
        row("retainAll(Collection)", make, blocker, x -> ((Set) x).retainAll((Collection) new RecColl()));
        row("size()", make, blocker, x -> ((Set) x).size());
        row("spliterator()", make, blocker, x -> ((Set) x).spliterator());
        row("stream()", make, blocker, x -> ((Set) x).stream());
        row("toArray()", make, blocker, x -> ((Set) x).toArray());
        row("toArray(IntFunction)", make, blocker, x -> ((Set) x).toArray((IntFunction) n -> { hook(); return null; }));
        row("toArray(Object[])", make, blocker, x -> ((Set) x).toArray(new Object[] {new Rec()}));
    }

    static void subject9() throws InterruptedException {
        System.out.println("## synchronizedMap.entrySet");
        Make make = () -> { Map o = syncMap(); Set x = o.entrySet(); return new Object[] {x, o, o}; };
        Call blocker = o -> { Map b = (Map) o; b.get(new Rec()); };
        row("add(Object)", make, blocker, x -> ((Set) x).add((Object) new Rec()));
        row("addAll(Collection)", make, blocker, x -> ((Set) x).addAll((Collection) new RecColl()));
        row("clear()", make, blocker, x -> ((Set) x).clear());
        row("contains(Object)", make, blocker, x -> ((Set) x).contains((Object) new Rec()));
        row("containsAll(Collection)", make, blocker, x -> ((Set) x).containsAll((Collection) new RecColl()));
        row("equals(Object)", make, blocker, x -> ((Set) x).equals((Object) new Rec()));
        row("forEach(Consumer)", make, blocker, x -> ((Set) x).forEach((Consumer) v -> hook()));
        row("hashCode()", make, blocker, x -> ((Set) x).hashCode());
        row("isEmpty()", make, blocker, x -> ((Set) x).isEmpty());
        row("iterator()", make, blocker, x -> ((Set) x).iterator());
        row("parallelStream()", make, blocker, x -> ((Set) x).parallelStream());
        row("remove(Object)", make, blocker, x -> ((Set) x).remove((Object) new Rec()));
        row("removeAll(Collection)", make, blocker, x -> ((Set) x).removeAll((Collection) new RecColl()));
        row("removeIf(Predicate)", make, blocker, x -> ((Set) x).removeIf((Predicate) v -> { hook(); return false; }));
        row("retainAll(Collection)", make, blocker, x -> ((Set) x).retainAll((Collection) new RecColl()));
        row("size()", make, blocker, x -> ((Set) x).size());
        row("spliterator()", make, blocker, x -> ((Set) x).spliterator());
        row("stream()", make, blocker, x -> ((Set) x).stream());
        row("toArray()", make, blocker, x -> ((Set) x).toArray());
        row("toArray(IntFunction)", make, blocker, x -> ((Set) x).toArray((IntFunction) n -> { hook(); return null; }));
        row("toArray(Object[])", make, blocker, x -> ((Set) x).toArray(new Object[] {new Rec()}));
    }

    static void subject10() throws InterruptedException {
        System.out.println("## synchronizedMap.values");
        Make make = () -> { Map o = syncMap(); Collection x = o.values(); return new Object[] {x, o, o}; };
        Call blocker = o -> { Map b = (Map) o; b.get(new Rec()); };
        row("add(Object)", make, blocker, x -> ((Collection) x).add((Object) new Rec()));
        row("addAll(Collection)", make, blocker, x -> ((Collection) x).addAll((Collection) new RecColl()));
        row("clear()", make, blocker, x -> ((Collection) x).clear());
        row("contains(Object)", make, blocker, x -> ((Collection) x).contains((Object) new Rec()));
        row("containsAll(Collection)", make, blocker, x -> ((Collection) x).containsAll((Collection) new RecColl()));
        row("equals(Object)", make, blocker, x -> ((Collection) x).equals((Object) new Rec()));
        row("forEach(Consumer)", make, blocker, x -> ((Collection) x).forEach((Consumer) v -> hook()));
        row("hashCode()", make, blocker, x -> ((Collection) x).hashCode());
        row("isEmpty()", make, blocker, x -> ((Collection) x).isEmpty());
        row("iterator()", make, blocker, x -> ((Collection) x).iterator());
        row("parallelStream()", make, blocker, x -> ((Collection) x).parallelStream());
        row("remove(Object)", make, blocker, x -> ((Collection) x).remove((Object) new Rec()));
        row("removeAll(Collection)", make, blocker, x -> ((Collection) x).removeAll((Collection) new RecColl()));
        row("removeIf(Predicate)", make, blocker, x -> ((Collection) x).removeIf((Predicate) v -> { hook(); return false; }));
        row("retainAll(Collection)", make, blocker, x -> ((Collection) x).retainAll((Collection) new RecColl()));
        row("size()", make, blocker, x -> ((Collection) x).size());
        row("spliterator()", make, blocker, x -> ((Collection) x).spliterator());
        row("stream()", make, blocker, x -> ((Collection) x).stream());
        row("toArray()", make, blocker, x -> ((Collection) x).toArray());
        row("toArray(IntFunction)", make, blocker, x -> ((Collection) x).toArray((IntFunction) n -> { hook(); return null; }));
        row("toArray(Object[])", make, blocker, x -> ((Collection) x).toArray(new Object[] {new Rec()}));
    }

    static void subject11() throws InterruptedException {
        System.out.println("## synchronizedList.subList");
        Make make = () -> { List o = syncList(); List x = o.subList(0, 2); return new Object[] {x, o, o}; };
        Call blocker = o -> { List b = (List) o; b.contains(new Rec()); };
        row("add(Object)", make, blocker, x -> ((List) x).add((Object) new Rec()));
        row("add(int,Object)", make, blocker, x -> ((List) x).add(0, (Object) new Rec()));
        row("addAll(Collection)", make, blocker, x -> ((List) x).addAll((Collection) new RecColl()));
        row("addAll(int,Collection)", make, blocker, x -> ((List) x).addAll(0, (Collection) new RecColl()));
        row("addFirst(Object)", make, blocker, x -> ((List) x).addFirst((Object) new Rec()));
        row("addLast(Object)", make, blocker, x -> ((List) x).addLast((Object) new Rec()));
        row("clear()", make, blocker, x -> ((List) x).clear());
        row("contains(Object)", make, blocker, x -> ((List) x).contains((Object) new Rec()));
        row("containsAll(Collection)", make, blocker, x -> ((List) x).containsAll((Collection) new RecColl()));
        row("equals(Object)", make, blocker, x -> ((List) x).equals((Object) new Rec()));
        row("forEach(Consumer)", make, blocker, x -> ((List) x).forEach((Consumer) v -> hook()));
        row("get(int)", make, blocker, x -> ((List) x).get(0));
        row("getFirst()", make, blocker, x -> ((List) x).getFirst());
        row("getLast()", make, blocker, x -> ((List) x).getLast());
        row("hashCode()", make, blocker, x -> ((List) x).hashCode());
        row("indexOf(Object)", make, blocker, x -> ((List) x).indexOf((Object) new Rec()));
        row("isEmpty()", make, blocker, x -> ((List) x).isEmpty());
        row("iterator()", make, blocker, x -> ((List) x).iterator());
        row("lastIndexOf(Object)", make, blocker, x -> ((List) x).lastIndexOf((Object) new Rec()));
        row("listIterator()", make, blocker, x -> ((List) x).listIterator());
        row("listIterator(int)", make, blocker, x -> ((List) x).listIterator(0));
        row("parallelStream()", make, blocker, x -> ((List) x).parallelStream());
        row("remove(Object)", make, blocker, x -> ((List) x).remove((Object) new Rec()));
        row("remove(int)", make, blocker, x -> ((List) x).remove(0));
        row("removeAll(Collection)", make, blocker, x -> ((List) x).removeAll((Collection) new RecColl()));
        row("removeFirst()", make, blocker, x -> ((List) x).removeFirst());
        row("removeIf(Predicate)", make, blocker, x -> ((List) x).removeIf((Predicate) v -> { hook(); return false; }));
        row("removeLast()", make, blocker, x -> ((List) x).removeLast());
        row("replaceAll(UnaryOperator)", make, blocker, x -> ((List) x).replaceAll((UnaryOperator) v -> { hook(); return null; }));
        row("retainAll(Collection)", make, blocker, x -> ((List) x).retainAll((Collection) new RecColl()));
        row("reversed()", make, blocker, x -> ((List) x).reversed());
        row("set(int,Object)", make, blocker, x -> ((List) x).set(0, (Object) new Rec()));
        row("size()", make, blocker, x -> ((List) x).size());
        row("sort(Comparator)", make, blocker, x -> ((List) x).sort((Comparator) (p, q) -> { hook(); return 0; }));
        row("spliterator()", make, blocker, x -> ((List) x).spliterator());
        row("stream()", make, blocker, x -> ((List) x).stream());
        row("subList(int,int)", make, blocker, x -> ((List) x).subList(0, 0));
        row("toArray()", make, blocker, x -> ((List) x).toArray());
        row("toArray(IntFunction)", make, blocker, x -> ((List) x).toArray((IntFunction) n -> { hook(); return null; }));
        row("toArray(Object[])", make, blocker, x -> ((List) x).toArray(new Object[] {new Rec()}));
    }

    static void subject12() throws InterruptedException {
        System.out.println("## synchronizedList.iterator");
        Make make = () -> { List o = syncList(); ListIterator x = o.listIterator(); return new Object[] {x, o, o}; };
        Call blocker = o -> { List b = (List) o; b.contains(new Rec()); };
        row("add(Object)", make, blocker, x -> ((ListIterator) x).add((Object) new Rec()));
        row("forEachRemaining(Consumer)", make, blocker, x -> ((ListIterator) x).forEachRemaining((Consumer) v -> hook()));
        row("hasNext()", make, blocker, x -> ((ListIterator) x).hasNext());
        row("hasPrevious()", make, blocker, x -> ((ListIterator) x).hasPrevious());
        row("next()", make, blocker, x -> ((ListIterator) x).next());
        row("nextIndex()", make, blocker, x -> ((ListIterator) x).nextIndex());
        row("previous()", make, blocker, x -> ((ListIterator) x).previous());
        row("previousIndex()", make, blocker, x -> ((ListIterator) x).previousIndex());
        row("remove()", make, blocker, x -> ((ListIterator) x).remove());
        row("set(Object)", make, blocker, x -> ((ListIterator) x).set((Object) new Rec()));
    }

    static void subject13() throws InterruptedException {
        System.out.println("## Hashtable.keySet");
        Make make = () -> { Hashtable o = hashtable(); Set x = o.keySet(); return new Object[] {x, o, o}; };
        Call blocker = o -> { Hashtable b = (Hashtable) o; b.get(new Rec()); };
        row("add(Object)", make, blocker, x -> ((Set) x).add((Object) new Rec()));
        row("addAll(Collection)", make, blocker, x -> ((Set) x).addAll((Collection) new RecColl()));
        row("clear()", make, blocker, x -> ((Set) x).clear());
        row("contains(Object)", make, blocker, x -> ((Set) x).contains((Object) new Rec()));
        row("containsAll(Collection)", make, blocker, x -> ((Set) x).containsAll((Collection) new RecColl()));
        row("equals(Object)", make, blocker, x -> ((Set) x).equals((Object) new Rec()));
        row("forEach(Consumer)", make, blocker, x -> ((Set) x).forEach((Consumer) v -> hook()));
        row("hashCode()", make, blocker, x -> ((Set) x).hashCode());
        row("isEmpty()", make, blocker, x -> ((Set) x).isEmpty());
        row("iterator()", make, blocker, x -> ((Set) x).iterator());
        row("parallelStream()", make, blocker, x -> ((Set) x).parallelStream());
        row("remove(Object)", make, blocker, x -> ((Set) x).remove((Object) new Rec()));
        row("removeAll(Collection)", make, blocker, x -> ((Set) x).removeAll((Collection) new RecColl()));
        row("removeIf(Predicate)", make, blocker, x -> ((Set) x).removeIf((Predicate) v -> { hook(); return false; }));
        row("retainAll(Collection)", make, blocker, x -> ((Set) x).retainAll((Collection) new RecColl()));
        row("size()", make, blocker, x -> ((Set) x).size());
        row("spliterator()", make, blocker, x -> ((Set) x).spliterator());
        row("stream()", make, blocker, x -> ((Set) x).stream());
        row("toArray()", make, blocker, x -> ((Set) x).toArray());
        row("toArray(IntFunction)", make, blocker, x -> ((Set) x).toArray((IntFunction) n -> { hook(); return null; }));
        row("toArray(Object[])", make, blocker, x -> ((Set) x).toArray(new Object[] {new Rec()}));
    }

    static void subject14() throws InterruptedException {
        System.out.println("## Hashtable.entrySet");
        Make make = () -> { Hashtable o = hashtable(); Set x = o.entrySet(); return new Object[] {x, o, o}; };
        Call blocker = o -> { Hashtable b = (Hashtable) o; b.get(new Rec()); };
        row("add(Object)", make, blocker, x -> ((Set) x).add((Object) new Rec()));
        row("addAll(Collection)", make, blocker, x -> ((Set) x).addAll((Collection) new RecColl()));
        row("clear()", make, blocker, x -> ((Set) x).clear());
        row("contains(Object)", make, blocker, x -> ((Set) x).contains((Object) new Rec()));
        row("containsAll(Collection)", make, blocker, x -> ((Set) x).containsAll((Collection) new RecColl()));
        row("equals(Object)", make, blocker, x -> ((Set) x).equals((Object) new Rec()));
        row("forEach(Consumer)", make, blocker, x -> ((Set) x).forEach((Consumer) v -> hook()));
        row("hashCode()", make, blocker, x -> ((Set) x).hashCode());
        row("isEmpty()", make, blocker, x -> ((Set) x).isEmpty());
        row("iterator()", make, blocker, x -> ((Set) x).iterator());
        row("parallelStream()", make, blocker, x -> ((Set) x).parallelStream());
        row("remove(Object)", make, blocker, x -> ((Set) x).remove((Object) new Rec()));
        row("removeAll(Collection)", make, blocker, x -> ((Set) x).removeAll((Collection) new RecColl()));
        row("removeIf(Predicate)", make, blocker, x -> ((Set) x).removeIf((Predicate) v -> { hook(); return false; }));
        row("retainAll(Collection)", make, blocker, x -> ((Set) x).retainAll((Collection) new RecColl()));
        row("size()", make, blocker, x -> ((Set) x).size());
        row("spliterator()", make, blocker, x -> ((Set) x).spliterator());
        row("stream()", make, blocker, x -> ((Set) x).stream());
        row("toArray()", make, blocker, x -> ((Set) x).toArray());
        row("toArray(IntFunction)", make, blocker, x -> ((Set) x).toArray((IntFunction) n -> { hook(); return null; }));
        row("toArray(Object[])", make, blocker, x -> ((Set) x).toArray(new Object[] {new Rec()}));
    }

    static void subject15() throws InterruptedException {
        System.out.println("## Hashtable.values");
        Make make = () -> { Hashtable o = hashtable(); Collection x = o.values(); return new Object[] {x, o, o}; };
        Call blocker = o -> { Hashtable b = (Hashtable) o; b.get(new Rec()); };
        row("add(Object)", make, blocker, x -> ((Collection) x).add((Object) new Rec()));
        row("addAll(Collection)", make, blocker, x -> ((Collection) x).addAll((Collection) new RecColl()));
        row("clear()", make, blocker, x -> ((Collection) x).clear());
        row("contains(Object)", make, blocker, x -> ((Collection) x).contains((Object) new Rec()));
        row("containsAll(Collection)", make, blocker, x -> ((Collection) x).containsAll((Collection) new RecColl()));
        row("equals(Object)", make, blocker, x -> ((Collection) x).equals((Object) new Rec()));
        row("forEach(Consumer)", make, blocker, x -> ((Collection) x).forEach((Consumer) v -> hook()));
        row("hashCode()", make, blocker, x -> ((Collection) x).hashCode());
        row("isEmpty()", make, blocker, x -> ((Collection) x).isEmpty());
        row("iterator()", make, blocker, x -> ((Collection) x).iterator());
        row("parallelStream()", make, blocker, x -> ((Collection) x).parallelStream());
        row("remove(Object)", make, blocker, x -> ((Collection) x).remove((Object) new Rec()));
        row("removeAll(Collection)", make, blocker, x -> ((Collection) x).removeAll((Collection) new RecColl()));
        row("removeIf(Predicate)", make, blocker, x -> ((Collection) x).removeIf((Predicate) v -> { hook(); return false; }));
        row("retainAll(Collection)", make, blocker, x -> ((Collection) x).retainAll((Collection) new RecColl()));
        row("size()", make, blocker, x -> ((Collection) x).size());
        row("spliterator()", make, blocker, x -> ((Collection) x).spliterator());
        row("stream()", make, blocker, x -> ((Collection) x).stream());
        row("toArray()", make, blocker, x -> ((Collection) x).toArray());
        row("toArray(IntFunction)", make, blocker, x -> ((Collection) x).toArray((IntFunction) n -> { hook(); return null; }));
        row("toArray(Object[])", make, blocker, x -> ((Collection) x).toArray(new Object[] {new Rec()}));
    }

    static void subject16() throws InterruptedException {
        System.out.println("## Hashtable.keySet.iterator");
        Make make = () -> { Hashtable o = hashtable(); Iterator x = o.keySet().iterator(); return new Object[] {x, o, o}; };
        Call blocker = o -> { Hashtable b = (Hashtable) o; b.get(new Rec()); };
        row("forEachRemaining(Consumer)", make, blocker, x -> ((Iterator) x).forEachRemaining((Consumer) v -> hook()));
        row("hasNext()", make, blocker, x -> ((Iterator) x).hasNext());
        row("next()", make, blocker, x -> ((Iterator) x).next());
        row("remove()", make, blocker, x -> ((Iterator) x).remove());
    }

    static void subject17() throws InterruptedException {
        System.out.println("## Hashtable.keys");
        Make make = () -> { Hashtable o = hashtable(); Enumeration x = o.keys(); return new Object[] {x, o, o}; };
        Call blocker = o -> { Hashtable b = (Hashtable) o; b.get(new Rec()); };
        row("asIterator()", make, blocker, x -> ((Enumeration) x).asIterator());
        row("hasMoreElements()", make, blocker, x -> ((Enumeration) x).hasMoreElements());
        row("nextElement()", make, blocker, x -> ((Enumeration) x).nextElement());
    }

    static void subject18() throws InterruptedException {
        System.out.println("## Vector.iterator");
        Make make = () -> { Vector o = vector(); ListIterator x = o.listIterator(); return new Object[] {x, o, o}; };
        Call blocker = o -> { Vector b = (Vector) o; b.indexOf(new Rec()); };
        row("add(Object)", make, blocker, x -> ((ListIterator) x).add((Object) new Rec()));
        row("forEachRemaining(Consumer)", make, blocker, x -> ((ListIterator) x).forEachRemaining((Consumer) v -> hook()));
        row("hasNext()", make, blocker, x -> ((ListIterator) x).hasNext());
        row("hasPrevious()", make, blocker, x -> ((ListIterator) x).hasPrevious());
        row("next()", make, blocker, x -> ((ListIterator) x).next());
        row("nextIndex()", make, blocker, x -> ((ListIterator) x).nextIndex());
        row("previous()", make, blocker, x -> ((ListIterator) x).previous());
        row("previousIndex()", make, blocker, x -> ((ListIterator) x).previousIndex());
        row("remove()", make, blocker, x -> ((ListIterator) x).remove());
        row("set(Object)", make, blocker, x -> ((ListIterator) x).set((Object) new Rec()));
    }

    static void subject19() throws InterruptedException {
        System.out.println("## Vector.subList");
        Make make = () -> { Vector o = vector(); List x = o.subList(0, 2); return new Object[] {x, o, o}; };
        Call blocker = o -> { Vector b = (Vector) o; b.indexOf(new Rec()); };
        row("add(Object)", make, blocker, x -> ((List) x).add((Object) new Rec()));
        row("add(int,Object)", make, blocker, x -> ((List) x).add(0, (Object) new Rec()));
        row("addAll(Collection)", make, blocker, x -> ((List) x).addAll((Collection) new RecColl()));
        row("addAll(int,Collection)", make, blocker, x -> ((List) x).addAll(0, (Collection) new RecColl()));
        row("addFirst(Object)", make, blocker, x -> ((List) x).addFirst((Object) new Rec()));
        row("addLast(Object)", make, blocker, x -> ((List) x).addLast((Object) new Rec()));
        row("clear()", make, blocker, x -> ((List) x).clear());
        row("contains(Object)", make, blocker, x -> ((List) x).contains((Object) new Rec()));
        row("containsAll(Collection)", make, blocker, x -> ((List) x).containsAll((Collection) new RecColl()));
        row("equals(Object)", make, blocker, x -> ((List) x).equals((Object) new Rec()));
        row("forEach(Consumer)", make, blocker, x -> ((List) x).forEach((Consumer) v -> hook()));
        row("get(int)", make, blocker, x -> ((List) x).get(0));
        row("getFirst()", make, blocker, x -> ((List) x).getFirst());
        row("getLast()", make, blocker, x -> ((List) x).getLast());
        row("hashCode()", make, blocker, x -> ((List) x).hashCode());
        row("indexOf(Object)", make, blocker, x -> ((List) x).indexOf((Object) new Rec()));
        row("isEmpty()", make, blocker, x -> ((List) x).isEmpty());
        row("iterator()", make, blocker, x -> ((List) x).iterator());
        row("lastIndexOf(Object)", make, blocker, x -> ((List) x).lastIndexOf((Object) new Rec()));
        row("listIterator()", make, blocker, x -> ((List) x).listIterator());
        row("listIterator(int)", make, blocker, x -> ((List) x).listIterator(0));
        row("parallelStream()", make, blocker, x -> ((List) x).parallelStream());
        row("remove(Object)", make, blocker, x -> ((List) x).remove((Object) new Rec()));
        row("remove(int)", make, blocker, x -> ((List) x).remove(0));
        row("removeAll(Collection)", make, blocker, x -> ((List) x).removeAll((Collection) new RecColl()));
        row("removeFirst()", make, blocker, x -> ((List) x).removeFirst());
        row("removeIf(Predicate)", make, blocker, x -> ((List) x).removeIf((Predicate) v -> { hook(); return false; }));
        row("removeLast()", make, blocker, x -> ((List) x).removeLast());
        row("replaceAll(UnaryOperator)", make, blocker, x -> ((List) x).replaceAll((UnaryOperator) v -> { hook(); return null; }));
        row("retainAll(Collection)", make, blocker, x -> ((List) x).retainAll((Collection) new RecColl()));
        row("reversed()", make, blocker, x -> ((List) x).reversed());
        row("set(int,Object)", make, blocker, x -> ((List) x).set(0, (Object) new Rec()));
        row("size()", make, blocker, x -> ((List) x).size());
        row("sort(Comparator)", make, blocker, x -> ((List) x).sort((Comparator) (p, q) -> { hook(); return 0; }));
        row("spliterator()", make, blocker, x -> ((List) x).spliterator());
        row("stream()", make, blocker, x -> ((List) x).stream());
        row("subList(int,int)", make, blocker, x -> ((List) x).subList(0, 0));
        row("toArray()", make, blocker, x -> ((List) x).toArray());
        row("toArray(IntFunction)", make, blocker, x -> ((List) x).toArray((IntFunction) n -> { hook(); return null; }));
        row("toArray(Object[])", make, blocker, x -> ((List) x).toArray(new Object[] {new Rec()}));
    }

    static void subject20() throws InterruptedException {
        System.out.println("## Vector.elements");
        Make make = () -> { Vector o = vector(); Enumeration x = o.elements(); return new Object[] {x, o, o}; };
        Call blocker = o -> { Vector b = (Vector) o; b.indexOf(new Rec()); };
        row("asIterator()", make, blocker, x -> ((Enumeration) x).asIterator());
        row("hasMoreElements()", make, blocker, x -> ((Enumeration) x).hasMoreElements());
        row("nextElement()", make, blocker, x -> ((Enumeration) x).nextElement());
    }

    public static void main(String[] args) throws Exception {
        Thread.ofVirtual().start(() -> {
            try {
                subject0();
                subject1();
                subject2();
                subject3();
                subject4();
                subject5();
                subject6();
                subject7();
                subject8();
                subject9();
                subject10();
                subject11();
                subject12();
                subject13();
                subject14();
                subject15();
                subject16();
                subject17();
                subject18();
                subject19();
                subject20();
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }).join();
    }
}
