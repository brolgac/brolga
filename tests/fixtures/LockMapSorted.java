import java.io.*;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.*;

/**
 * Which monitor each public method of the sorted and navigable synchronized wrappers and their views takes, and
 * whether its callbacks run under it: one row per method, from the JVM's lock map. Generated
 * by {@code tests/probes/lock_map/lock_map.py}.
 */
@SuppressWarnings({"unchecked", "rawtypes"})
public class LockMapSorted {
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
        System.out.println("## synchronizedSortedSet");
        Make make = () -> { SortedSet x = syncSortedSet(); return new Object[] {x, x, x}; };
        Call blocker = o -> { SortedSet b = (SortedSet) o; b.contains(new Rec()); };
        row("add(Object)", make, blocker, x -> ((SortedSet) x).add((Object) new Rec()));
        row("addAll(Collection)", make, blocker, x -> ((SortedSet) x).addAll((Collection) new RecColl()));
        row("addFirst(Object)", make, blocker, x -> ((SortedSet) x).addFirst((Object) new Rec()));
        row("addLast(Object)", make, blocker, x -> ((SortedSet) x).addLast((Object) new Rec()));
        row("clear()", make, blocker, x -> ((SortedSet) x).clear());
        row("comparator()", make, blocker, x -> ((SortedSet) x).comparator());
        row("contains(Object)", make, blocker, x -> ((SortedSet) x).contains((Object) new Rec()));
        row("containsAll(Collection)", make, blocker, x -> ((SortedSet) x).containsAll((Collection) new RecColl()));
        row("equals(Object)", make, blocker, x -> ((SortedSet) x).equals((Object) new Rec()));
        row("first()", make, blocker, x -> ((SortedSet) x).first());
        row("forEach(Consumer)", make, blocker, x -> ((SortedSet) x).forEach((Consumer) v -> hook()));
        row("getFirst()", make, blocker, x -> ((SortedSet) x).getFirst());
        row("getLast()", make, blocker, x -> ((SortedSet) x).getLast());
        row("hashCode()", make, blocker, x -> ((SortedSet) x).hashCode());
        row("headSet(Object)", make, blocker, x -> ((SortedSet) x).headSet((Object) new Rec()));
        row("isEmpty()", make, blocker, x -> ((SortedSet) x).isEmpty());
        row("iterator()", make, blocker, x -> ((SortedSet) x).iterator());
        row("last()", make, blocker, x -> ((SortedSet) x).last());
        row("parallelStream()", make, blocker, x -> ((SortedSet) x).parallelStream());
        row("remove(Object)", make, blocker, x -> ((SortedSet) x).remove((Object) new Rec()));
        row("removeAll(Collection)", make, blocker, x -> ((SortedSet) x).removeAll((Collection) new RecColl()));
        row("removeFirst()", make, blocker, x -> ((SortedSet) x).removeFirst());
        row("removeIf(Predicate)", make, blocker, x -> ((SortedSet) x).removeIf((Predicate) v -> { hook(); return false; }));
        row("removeLast()", make, blocker, x -> ((SortedSet) x).removeLast());
        row("retainAll(Collection)", make, blocker, x -> ((SortedSet) x).retainAll((Collection) new RecColl()));
        row("reversed()", make, blocker, x -> ((SortedSet) x).reversed());
        row("size()", make, blocker, x -> ((SortedSet) x).size());
        row("spliterator()", make, blocker, x -> ((SortedSet) x).spliterator());
        row("stream()", make, blocker, x -> ((SortedSet) x).stream());
        row("subSet(Object,Object)", make, blocker, x -> ((SortedSet) x).subSet((Object) new Rec(), (Object) new Rec()));
        row("tailSet(Object)", make, blocker, x -> ((SortedSet) x).tailSet((Object) new Rec()));
        row("toArray()", make, blocker, x -> ((SortedSet) x).toArray());
        row("toArray(IntFunction)", make, blocker, x -> ((SortedSet) x).toArray((IntFunction) n -> { hook(); return null; }));
        row("toArray(Object[])", make, blocker, x -> ((SortedSet) x).toArray(new Object[] {new Rec()}));
    }

    static void subject1() throws InterruptedException {
        System.out.println("## synchronizedNavigableSet");
        Make make = () -> { NavigableSet x = syncNavigableSet(); return new Object[] {x, x, x}; };
        Call blocker = o -> { NavigableSet b = (NavigableSet) o; b.contains(new Rec()); };
        row("add(Object)", make, blocker, x -> ((NavigableSet) x).add((Object) new Rec()));
        row("addAll(Collection)", make, blocker, x -> ((NavigableSet) x).addAll((Collection) new RecColl()));
        row("addFirst(Object)", make, blocker, x -> ((NavigableSet) x).addFirst((Object) new Rec()));
        row("addLast(Object)", make, blocker, x -> ((NavigableSet) x).addLast((Object) new Rec()));
        row("ceiling(Object)", make, blocker, x -> ((NavigableSet) x).ceiling((Object) new Rec()));
        row("clear()", make, blocker, x -> ((NavigableSet) x).clear());
        row("comparator()", make, blocker, x -> ((NavigableSet) x).comparator());
        row("contains(Object)", make, blocker, x -> ((NavigableSet) x).contains((Object) new Rec()));
        row("containsAll(Collection)", make, blocker, x -> ((NavigableSet) x).containsAll((Collection) new RecColl()));
        row("descendingIterator()", make, blocker, x -> ((NavigableSet) x).descendingIterator());
        row("descendingSet()", make, blocker, x -> ((NavigableSet) x).descendingSet());
        row("equals(Object)", make, blocker, x -> ((NavigableSet) x).equals((Object) new Rec()));
        row("first()", make, blocker, x -> ((NavigableSet) x).first());
        row("floor(Object)", make, blocker, x -> ((NavigableSet) x).floor((Object) new Rec()));
        row("forEach(Consumer)", make, blocker, x -> ((NavigableSet) x).forEach((Consumer) v -> hook()));
        row("getFirst()", make, blocker, x -> ((NavigableSet) x).getFirst());
        row("getLast()", make, blocker, x -> ((NavigableSet) x).getLast());
        row("hashCode()", make, blocker, x -> ((NavigableSet) x).hashCode());
        row("headSet(Object)", make, blocker, x -> ((NavigableSet) x).headSet((Object) new Rec()));
        row("headSet(Object,boolean)", make, blocker, x -> ((NavigableSet) x).headSet((Object) new Rec(), false));
        row("higher(Object)", make, blocker, x -> ((NavigableSet) x).higher((Object) new Rec()));
        row("isEmpty()", make, blocker, x -> ((NavigableSet) x).isEmpty());
        row("iterator()", make, blocker, x -> ((NavigableSet) x).iterator());
        row("last()", make, blocker, x -> ((NavigableSet) x).last());
        row("lower(Object)", make, blocker, x -> ((NavigableSet) x).lower((Object) new Rec()));
        row("parallelStream()", make, blocker, x -> ((NavigableSet) x).parallelStream());
        row("pollFirst()", make, blocker, x -> ((NavigableSet) x).pollFirst());
        row("pollLast()", make, blocker, x -> ((NavigableSet) x).pollLast());
        row("remove(Object)", make, blocker, x -> ((NavigableSet) x).remove((Object) new Rec()));
        row("removeAll(Collection)", make, blocker, x -> ((NavigableSet) x).removeAll((Collection) new RecColl()));
        row("removeFirst()", make, blocker, x -> ((NavigableSet) x).removeFirst());
        row("removeIf(Predicate)", make, blocker, x -> ((NavigableSet) x).removeIf((Predicate) v -> { hook(); return false; }));
        row("removeLast()", make, blocker, x -> ((NavigableSet) x).removeLast());
        row("retainAll(Collection)", make, blocker, x -> ((NavigableSet) x).retainAll((Collection) new RecColl()));
        row("reversed()", make, blocker, x -> ((NavigableSet) x).reversed());
        row("size()", make, blocker, x -> ((NavigableSet) x).size());
        row("spliterator()", make, blocker, x -> ((NavigableSet) x).spliterator());
        row("stream()", make, blocker, x -> ((NavigableSet) x).stream());
        row("subSet(Object,Object)", make, blocker, x -> ((NavigableSet) x).subSet((Object) new Rec(), (Object) new Rec()));
        row("subSet(Object,boolean,Object,boolean)", make, blocker, x -> ((NavigableSet) x).subSet((Object) new Rec(), false, (Object) new Rec(), false));
        row("tailSet(Object)", make, blocker, x -> ((NavigableSet) x).tailSet((Object) new Rec()));
        row("tailSet(Object,boolean)", make, blocker, x -> ((NavigableSet) x).tailSet((Object) new Rec(), false));
        row("toArray()", make, blocker, x -> ((NavigableSet) x).toArray());
        row("toArray(IntFunction)", make, blocker, x -> ((NavigableSet) x).toArray((IntFunction) n -> { hook(); return null; }));
        row("toArray(Object[])", make, blocker, x -> ((NavigableSet) x).toArray(new Object[] {new Rec()}));
    }

    static void subject2() throws InterruptedException {
        System.out.println("## synchronizedSortedMap");
        Make make = () -> { SortedMap x = syncSortedMap(); return new Object[] {x, x, x}; };
        Call blocker = o -> { SortedMap b = (SortedMap) o; b.get(new Rec()); };
        row("clear()", make, blocker, x -> ((SortedMap) x).clear());
        row("comparator()", make, blocker, x -> ((SortedMap) x).comparator());
        row("compute(Object,BiFunction)", make, blocker, x -> ((SortedMap) x).compute((Object) new Rec(), (BiFunction) (k, v) -> { hook(); return null; }));
        row("computeIfAbsent(Object,Function)", make, blocker, x -> ((SortedMap) x).computeIfAbsent((Object) new Rec(), (Function) k -> { hook(); return null; }));
        row("computeIfPresent(Object,BiFunction)", make, blocker, x -> ((SortedMap) x).computeIfPresent((Object) new Rec(), (BiFunction) (k, v) -> { hook(); return null; }));
        row("containsKey(Object)", make, blocker, x -> ((SortedMap) x).containsKey((Object) new Rec()));
        row("containsValue(Object)", make, blocker, x -> ((SortedMap) x).containsValue((Object) new Rec()));
        row("entrySet()", make, blocker, x -> ((SortedMap) x).entrySet());
        row("equals(Object)", make, blocker, x -> ((SortedMap) x).equals((Object) new Rec()));
        row("firstEntry()", make, blocker, x -> ((SortedMap) x).firstEntry());
        row("firstKey()", make, blocker, x -> ((SortedMap) x).firstKey());
        row("forEach(BiConsumer)", make, blocker, x -> ((SortedMap) x).forEach((BiConsumer) (k, v) -> hook()));
        row("get(Object)", make, blocker, x -> ((SortedMap) x).get((Object) new Rec()));
        row("getOrDefault(Object,Object)", make, blocker, x -> ((SortedMap) x).getOrDefault((Object) new Rec(), (Object) new Rec()));
        row("hashCode()", make, blocker, x -> ((SortedMap) x).hashCode());
        row("headMap(Object)", make, blocker, x -> ((SortedMap) x).headMap((Object) new Rec()));
        row("isEmpty()", make, blocker, x -> ((SortedMap) x).isEmpty());
        row("keySet()", make, blocker, x -> ((SortedMap) x).keySet());
        row("lastEntry()", make, blocker, x -> ((SortedMap) x).lastEntry());
        row("lastKey()", make, blocker, x -> ((SortedMap) x).lastKey());
        row("merge(Object,Object,BiFunction)", make, blocker, x -> ((SortedMap) x).merge((Object) new Rec(), (Object) new Rec(), (BiFunction) (k, v) -> { hook(); return null; }));
        row("pollFirstEntry()", make, blocker, x -> ((SortedMap) x).pollFirstEntry());
        row("pollLastEntry()", make, blocker, x -> ((SortedMap) x).pollLastEntry());
        row("put(Object,Object)", make, blocker, x -> ((SortedMap) x).put((Object) new Rec(), (Object) new Rec()));
        row("putAll(Map)", make, blocker, x -> ((SortedMap) x).putAll((Map) new RecMap()));
        row("putFirst(Object,Object)", make, blocker, x -> ((SortedMap) x).putFirst((Object) new Rec(), (Object) new Rec()));
        row("putIfAbsent(Object,Object)", make, blocker, x -> ((SortedMap) x).putIfAbsent((Object) new Rec(), (Object) new Rec()));
        row("putLast(Object,Object)", make, blocker, x -> ((SortedMap) x).putLast((Object) new Rec(), (Object) new Rec()));
        row("remove(Object)", make, blocker, x -> ((SortedMap) x).remove((Object) new Rec()));
        row("remove(Object,Object)", make, blocker, x -> ((SortedMap) x).remove((Object) new Rec(), (Object) new Rec()));
        row("replace(Object,Object)", make, blocker, x -> ((SortedMap) x).replace((Object) new Rec(), (Object) new Rec()));
        row("replace(Object,Object,Object)", make, blocker, x -> ((SortedMap) x).replace((Object) new Rec(), (Object) new Rec(), (Object) new Rec()));
        row("replaceAll(BiFunction)", make, blocker, x -> ((SortedMap) x).replaceAll((BiFunction) (k, v) -> { hook(); return null; }));
        row("reversed()", make, blocker, x -> ((SortedMap) x).reversed());
        row("sequencedEntrySet()", make, blocker, x -> ((SortedMap) x).sequencedEntrySet());
        row("sequencedKeySet()", make, blocker, x -> ((SortedMap) x).sequencedKeySet());
        row("sequencedValues()", make, blocker, x -> ((SortedMap) x).sequencedValues());
        row("size()", make, blocker, x -> ((SortedMap) x).size());
        row("subMap(Object,Object)", make, blocker, x -> ((SortedMap) x).subMap((Object) new Rec(), (Object) new Rec()));
        row("tailMap(Object)", make, blocker, x -> ((SortedMap) x).tailMap((Object) new Rec()));
        row("values()", make, blocker, x -> ((SortedMap) x).values());
    }

    static void subject3() throws InterruptedException {
        System.out.println("## synchronizedNavigableMap");
        Make make = () -> { NavigableMap x = syncNavigableMap(); return new Object[] {x, x, x}; };
        Call blocker = o -> { NavigableMap b = (NavigableMap) o; b.get(new Rec()); };
        row("ceilingEntry(Object)", make, blocker, x -> ((NavigableMap) x).ceilingEntry((Object) new Rec()));
        row("ceilingKey(Object)", make, blocker, x -> ((NavigableMap) x).ceilingKey((Object) new Rec()));
        row("clear()", make, blocker, x -> ((NavigableMap) x).clear());
        row("comparator()", make, blocker, x -> ((NavigableMap) x).comparator());
        row("compute(Object,BiFunction)", make, blocker, x -> ((NavigableMap) x).compute((Object) new Rec(), (BiFunction) (k, v) -> { hook(); return null; }));
        row("computeIfAbsent(Object,Function)", make, blocker, x -> ((NavigableMap) x).computeIfAbsent((Object) new Rec(), (Function) k -> { hook(); return null; }));
        row("computeIfPresent(Object,BiFunction)", make, blocker, x -> ((NavigableMap) x).computeIfPresent((Object) new Rec(), (BiFunction) (k, v) -> { hook(); return null; }));
        row("containsKey(Object)", make, blocker, x -> ((NavigableMap) x).containsKey((Object) new Rec()));
        row("containsValue(Object)", make, blocker, x -> ((NavigableMap) x).containsValue((Object) new Rec()));
        row("descendingKeySet()", make, blocker, x -> ((NavigableMap) x).descendingKeySet());
        row("descendingMap()", make, blocker, x -> ((NavigableMap) x).descendingMap());
        row("entrySet()", make, blocker, x -> ((NavigableMap) x).entrySet());
        row("equals(Object)", make, blocker, x -> ((NavigableMap) x).equals((Object) new Rec()));
        row("firstEntry()", make, blocker, x -> ((NavigableMap) x).firstEntry());
        row("firstKey()", make, blocker, x -> ((NavigableMap) x).firstKey());
        row("floorEntry(Object)", make, blocker, x -> ((NavigableMap) x).floorEntry((Object) new Rec()));
        row("floorKey(Object)", make, blocker, x -> ((NavigableMap) x).floorKey((Object) new Rec()));
        row("forEach(BiConsumer)", make, blocker, x -> ((NavigableMap) x).forEach((BiConsumer) (k, v) -> hook()));
        row("get(Object)", make, blocker, x -> ((NavigableMap) x).get((Object) new Rec()));
        row("getOrDefault(Object,Object)", make, blocker, x -> ((NavigableMap) x).getOrDefault((Object) new Rec(), (Object) new Rec()));
        row("hashCode()", make, blocker, x -> ((NavigableMap) x).hashCode());
        row("headMap(Object)", make, blocker, x -> ((NavigableMap) x).headMap((Object) new Rec()));
        row("headMap(Object,boolean)", make, blocker, x -> ((NavigableMap) x).headMap((Object) new Rec(), false));
        row("higherEntry(Object)", make, blocker, x -> ((NavigableMap) x).higherEntry((Object) new Rec()));
        row("higherKey(Object)", make, blocker, x -> ((NavigableMap) x).higherKey((Object) new Rec()));
        row("isEmpty()", make, blocker, x -> ((NavigableMap) x).isEmpty());
        row("keySet()", make, blocker, x -> ((NavigableMap) x).keySet());
        row("lastEntry()", make, blocker, x -> ((NavigableMap) x).lastEntry());
        row("lastKey()", make, blocker, x -> ((NavigableMap) x).lastKey());
        row("lowerEntry(Object)", make, blocker, x -> ((NavigableMap) x).lowerEntry((Object) new Rec()));
        row("lowerKey(Object)", make, blocker, x -> ((NavigableMap) x).lowerKey((Object) new Rec()));
        row("merge(Object,Object,BiFunction)", make, blocker, x -> ((NavigableMap) x).merge((Object) new Rec(), (Object) new Rec(), (BiFunction) (k, v) -> { hook(); return null; }));
        row("navigableKeySet()", make, blocker, x -> ((NavigableMap) x).navigableKeySet());
        row("pollFirstEntry()", make, blocker, x -> ((NavigableMap) x).pollFirstEntry());
        row("pollLastEntry()", make, blocker, x -> ((NavigableMap) x).pollLastEntry());
        row("put(Object,Object)", make, blocker, x -> ((NavigableMap) x).put((Object) new Rec(), (Object) new Rec()));
        row("putAll(Map)", make, blocker, x -> ((NavigableMap) x).putAll((Map) new RecMap()));
        row("putFirst(Object,Object)", make, blocker, x -> ((NavigableMap) x).putFirst((Object) new Rec(), (Object) new Rec()));
        row("putIfAbsent(Object,Object)", make, blocker, x -> ((NavigableMap) x).putIfAbsent((Object) new Rec(), (Object) new Rec()));
        row("putLast(Object,Object)", make, blocker, x -> ((NavigableMap) x).putLast((Object) new Rec(), (Object) new Rec()));
        row("remove(Object)", make, blocker, x -> ((NavigableMap) x).remove((Object) new Rec()));
        row("remove(Object,Object)", make, blocker, x -> ((NavigableMap) x).remove((Object) new Rec(), (Object) new Rec()));
        row("replace(Object,Object)", make, blocker, x -> ((NavigableMap) x).replace((Object) new Rec(), (Object) new Rec()));
        row("replace(Object,Object,Object)", make, blocker, x -> ((NavigableMap) x).replace((Object) new Rec(), (Object) new Rec(), (Object) new Rec()));
        row("replaceAll(BiFunction)", make, blocker, x -> ((NavigableMap) x).replaceAll((BiFunction) (k, v) -> { hook(); return null; }));
        row("reversed()", make, blocker, x -> ((NavigableMap) x).reversed());
        row("sequencedEntrySet()", make, blocker, x -> ((NavigableMap) x).sequencedEntrySet());
        row("sequencedKeySet()", make, blocker, x -> ((NavigableMap) x).sequencedKeySet());
        row("sequencedValues()", make, blocker, x -> ((NavigableMap) x).sequencedValues());
        row("size()", make, blocker, x -> ((NavigableMap) x).size());
        row("subMap(Object,Object)", make, blocker, x -> ((NavigableMap) x).subMap((Object) new Rec(), (Object) new Rec()));
        row("subMap(Object,boolean,Object,boolean)", make, blocker, x -> ((NavigableMap) x).subMap((Object) new Rec(), false, (Object) new Rec(), false));
        row("tailMap(Object)", make, blocker, x -> ((NavigableMap) x).tailMap((Object) new Rec()));
        row("tailMap(Object,boolean)", make, blocker, x -> ((NavigableMap) x).tailMap((Object) new Rec(), false));
        row("values()", make, blocker, x -> ((NavigableMap) x).values());
    }

    static void subject4() throws InterruptedException {
        System.out.println("## synchronizedSortedMap.subMap");
        Make make = () -> { SortedMap o = syncSortedMap(); SortedMap x = o.subMap("a", "z"); return new Object[] {x, o, o}; };
        Call blocker = o -> { SortedMap b = (SortedMap) o; b.get(new Rec()); };
        row("clear()", make, blocker, x -> ((SortedMap) x).clear());
        row("comparator()", make, blocker, x -> ((SortedMap) x).comparator());
        row("compute(Object,BiFunction)", make, blocker, x -> ((SortedMap) x).compute((Object) new Rec(), (BiFunction) (k, v) -> { hook(); return null; }));
        row("computeIfAbsent(Object,Function)", make, blocker, x -> ((SortedMap) x).computeIfAbsent((Object) new Rec(), (Function) k -> { hook(); return null; }));
        row("computeIfPresent(Object,BiFunction)", make, blocker, x -> ((SortedMap) x).computeIfPresent((Object) new Rec(), (BiFunction) (k, v) -> { hook(); return null; }));
        row("containsKey(Object)", make, blocker, x -> ((SortedMap) x).containsKey((Object) new Rec()));
        row("containsValue(Object)", make, blocker, x -> ((SortedMap) x).containsValue((Object) new Rec()));
        row("entrySet()", make, blocker, x -> ((SortedMap) x).entrySet());
        row("equals(Object)", make, blocker, x -> ((SortedMap) x).equals((Object) new Rec()));
        row("firstEntry()", make, blocker, x -> ((SortedMap) x).firstEntry());
        row("firstKey()", make, blocker, x -> ((SortedMap) x).firstKey());
        row("forEach(BiConsumer)", make, blocker, x -> ((SortedMap) x).forEach((BiConsumer) (k, v) -> hook()));
        row("get(Object)", make, blocker, x -> ((SortedMap) x).get((Object) new Rec()));
        row("getOrDefault(Object,Object)", make, blocker, x -> ((SortedMap) x).getOrDefault((Object) new Rec(), (Object) new Rec()));
        row("hashCode()", make, blocker, x -> ((SortedMap) x).hashCode());
        row("headMap(Object)", make, blocker, x -> ((SortedMap) x).headMap((Object) new Rec()));
        row("isEmpty()", make, blocker, x -> ((SortedMap) x).isEmpty());
        row("keySet()", make, blocker, x -> ((SortedMap) x).keySet());
        row("lastEntry()", make, blocker, x -> ((SortedMap) x).lastEntry());
        row("lastKey()", make, blocker, x -> ((SortedMap) x).lastKey());
        row("merge(Object,Object,BiFunction)", make, blocker, x -> ((SortedMap) x).merge((Object) new Rec(), (Object) new Rec(), (BiFunction) (k, v) -> { hook(); return null; }));
        row("pollFirstEntry()", make, blocker, x -> ((SortedMap) x).pollFirstEntry());
        row("pollLastEntry()", make, blocker, x -> ((SortedMap) x).pollLastEntry());
        row("put(Object,Object)", make, blocker, x -> ((SortedMap) x).put((Object) new Rec(), (Object) new Rec()));
        row("putAll(Map)", make, blocker, x -> ((SortedMap) x).putAll((Map) new RecMap()));
        row("putFirst(Object,Object)", make, blocker, x -> ((SortedMap) x).putFirst((Object) new Rec(), (Object) new Rec()));
        row("putIfAbsent(Object,Object)", make, blocker, x -> ((SortedMap) x).putIfAbsent((Object) new Rec(), (Object) new Rec()));
        row("putLast(Object,Object)", make, blocker, x -> ((SortedMap) x).putLast((Object) new Rec(), (Object) new Rec()));
        row("remove(Object)", make, blocker, x -> ((SortedMap) x).remove((Object) new Rec()));
        row("remove(Object,Object)", make, blocker, x -> ((SortedMap) x).remove((Object) new Rec(), (Object) new Rec()));
        row("replace(Object,Object)", make, blocker, x -> ((SortedMap) x).replace((Object) new Rec(), (Object) new Rec()));
        row("replace(Object,Object,Object)", make, blocker, x -> ((SortedMap) x).replace((Object) new Rec(), (Object) new Rec(), (Object) new Rec()));
        row("replaceAll(BiFunction)", make, blocker, x -> ((SortedMap) x).replaceAll((BiFunction) (k, v) -> { hook(); return null; }));
        row("reversed()", make, blocker, x -> ((SortedMap) x).reversed());
        row("sequencedEntrySet()", make, blocker, x -> ((SortedMap) x).sequencedEntrySet());
        row("sequencedKeySet()", make, blocker, x -> ((SortedMap) x).sequencedKeySet());
        row("sequencedValues()", make, blocker, x -> ((SortedMap) x).sequencedValues());
        row("size()", make, blocker, x -> ((SortedMap) x).size());
        row("subMap(Object,Object)", make, blocker, x -> ((SortedMap) x).subMap((Object) new Rec(), (Object) new Rec()));
        row("tailMap(Object)", make, blocker, x -> ((SortedMap) x).tailMap((Object) new Rec()));
        row("values()", make, blocker, x -> ((SortedMap) x).values());
    }

    static void subject5() throws InterruptedException {
        System.out.println("## synchronizedNavigableMap.headMap");
        Make make = () -> { NavigableMap o = syncNavigableMap(); NavigableMap x = o.headMap("z", true); return new Object[] {x, o, o}; };
        Call blocker = o -> { NavigableMap b = (NavigableMap) o; b.get(new Rec()); };
        row("ceilingEntry(Object)", make, blocker, x -> ((NavigableMap) x).ceilingEntry((Object) new Rec()));
        row("ceilingKey(Object)", make, blocker, x -> ((NavigableMap) x).ceilingKey((Object) new Rec()));
        row("clear()", make, blocker, x -> ((NavigableMap) x).clear());
        row("comparator()", make, blocker, x -> ((NavigableMap) x).comparator());
        row("compute(Object,BiFunction)", make, blocker, x -> ((NavigableMap) x).compute((Object) new Rec(), (BiFunction) (k, v) -> { hook(); return null; }));
        row("computeIfAbsent(Object,Function)", make, blocker, x -> ((NavigableMap) x).computeIfAbsent((Object) new Rec(), (Function) k -> { hook(); return null; }));
        row("computeIfPresent(Object,BiFunction)", make, blocker, x -> ((NavigableMap) x).computeIfPresent((Object) new Rec(), (BiFunction) (k, v) -> { hook(); return null; }));
        row("containsKey(Object)", make, blocker, x -> ((NavigableMap) x).containsKey((Object) new Rec()));
        row("containsValue(Object)", make, blocker, x -> ((NavigableMap) x).containsValue((Object) new Rec()));
        row("descendingKeySet()", make, blocker, x -> ((NavigableMap) x).descendingKeySet());
        row("descendingMap()", make, blocker, x -> ((NavigableMap) x).descendingMap());
        row("entrySet()", make, blocker, x -> ((NavigableMap) x).entrySet());
        row("equals(Object)", make, blocker, x -> ((NavigableMap) x).equals((Object) new Rec()));
        row("firstEntry()", make, blocker, x -> ((NavigableMap) x).firstEntry());
        row("firstKey()", make, blocker, x -> ((NavigableMap) x).firstKey());
        row("floorEntry(Object)", make, blocker, x -> ((NavigableMap) x).floorEntry((Object) new Rec()));
        row("floorKey(Object)", make, blocker, x -> ((NavigableMap) x).floorKey((Object) new Rec()));
        row("forEach(BiConsumer)", make, blocker, x -> ((NavigableMap) x).forEach((BiConsumer) (k, v) -> hook()));
        row("get(Object)", make, blocker, x -> ((NavigableMap) x).get((Object) new Rec()));
        row("getOrDefault(Object,Object)", make, blocker, x -> ((NavigableMap) x).getOrDefault((Object) new Rec(), (Object) new Rec()));
        row("hashCode()", make, blocker, x -> ((NavigableMap) x).hashCode());
        row("headMap(Object)", make, blocker, x -> ((NavigableMap) x).headMap((Object) new Rec()));
        row("headMap(Object,boolean)", make, blocker, x -> ((NavigableMap) x).headMap((Object) new Rec(), false));
        row("higherEntry(Object)", make, blocker, x -> ((NavigableMap) x).higherEntry((Object) new Rec()));
        row("higherKey(Object)", make, blocker, x -> ((NavigableMap) x).higherKey((Object) new Rec()));
        row("isEmpty()", make, blocker, x -> ((NavigableMap) x).isEmpty());
        row("keySet()", make, blocker, x -> ((NavigableMap) x).keySet());
        row("lastEntry()", make, blocker, x -> ((NavigableMap) x).lastEntry());
        row("lastKey()", make, blocker, x -> ((NavigableMap) x).lastKey());
        row("lowerEntry(Object)", make, blocker, x -> ((NavigableMap) x).lowerEntry((Object) new Rec()));
        row("lowerKey(Object)", make, blocker, x -> ((NavigableMap) x).lowerKey((Object) new Rec()));
        row("merge(Object,Object,BiFunction)", make, blocker, x -> ((NavigableMap) x).merge((Object) new Rec(), (Object) new Rec(), (BiFunction) (k, v) -> { hook(); return null; }));
        row("navigableKeySet()", make, blocker, x -> ((NavigableMap) x).navigableKeySet());
        row("pollFirstEntry()", make, blocker, x -> ((NavigableMap) x).pollFirstEntry());
        row("pollLastEntry()", make, blocker, x -> ((NavigableMap) x).pollLastEntry());
        row("put(Object,Object)", make, blocker, x -> ((NavigableMap) x).put((Object) new Rec(), (Object) new Rec()));
        row("putAll(Map)", make, blocker, x -> ((NavigableMap) x).putAll((Map) new RecMap()));
        row("putFirst(Object,Object)", make, blocker, x -> ((NavigableMap) x).putFirst((Object) new Rec(), (Object) new Rec()));
        row("putIfAbsent(Object,Object)", make, blocker, x -> ((NavigableMap) x).putIfAbsent((Object) new Rec(), (Object) new Rec()));
        row("putLast(Object,Object)", make, blocker, x -> ((NavigableMap) x).putLast((Object) new Rec(), (Object) new Rec()));
        row("remove(Object)", make, blocker, x -> ((NavigableMap) x).remove((Object) new Rec()));
        row("remove(Object,Object)", make, blocker, x -> ((NavigableMap) x).remove((Object) new Rec(), (Object) new Rec()));
        row("replace(Object,Object)", make, blocker, x -> ((NavigableMap) x).replace((Object) new Rec(), (Object) new Rec()));
        row("replace(Object,Object,Object)", make, blocker, x -> ((NavigableMap) x).replace((Object) new Rec(), (Object) new Rec(), (Object) new Rec()));
        row("replaceAll(BiFunction)", make, blocker, x -> ((NavigableMap) x).replaceAll((BiFunction) (k, v) -> { hook(); return null; }));
        row("reversed()", make, blocker, x -> ((NavigableMap) x).reversed());
        row("sequencedEntrySet()", make, blocker, x -> ((NavigableMap) x).sequencedEntrySet());
        row("sequencedKeySet()", make, blocker, x -> ((NavigableMap) x).sequencedKeySet());
        row("sequencedValues()", make, blocker, x -> ((NavigableMap) x).sequencedValues());
        row("size()", make, blocker, x -> ((NavigableMap) x).size());
        row("subMap(Object,Object)", make, blocker, x -> ((NavigableMap) x).subMap((Object) new Rec(), (Object) new Rec()));
        row("subMap(Object,boolean,Object,boolean)", make, blocker, x -> ((NavigableMap) x).subMap((Object) new Rec(), false, (Object) new Rec(), false));
        row("tailMap(Object)", make, blocker, x -> ((NavigableMap) x).tailMap((Object) new Rec()));
        row("tailMap(Object,boolean)", make, blocker, x -> ((NavigableMap) x).tailMap((Object) new Rec(), false));
        row("values()", make, blocker, x -> ((NavigableMap) x).values());
    }

    static void subject6() throws InterruptedException {
        System.out.println("## synchronizedNavigableMap.navigableKeySet");
        Make make = () -> { NavigableMap o = syncNavigableMap(); NavigableSet x = o.navigableKeySet(); return new Object[] {x, o, o}; };
        Call blocker = o -> { NavigableMap b = (NavigableMap) o; b.get(new Rec()); };
        row("add(Object)", make, blocker, x -> ((NavigableSet) x).add((Object) new Rec()));
        row("addAll(Collection)", make, blocker, x -> ((NavigableSet) x).addAll((Collection) new RecColl()));
        row("addFirst(Object)", make, blocker, x -> ((NavigableSet) x).addFirst((Object) new Rec()));
        row("addLast(Object)", make, blocker, x -> ((NavigableSet) x).addLast((Object) new Rec()));
        row("ceiling(Object)", make, blocker, x -> ((NavigableSet) x).ceiling((Object) new Rec()));
        row("clear()", make, blocker, x -> ((NavigableSet) x).clear());
        row("comparator()", make, blocker, x -> ((NavigableSet) x).comparator());
        row("contains(Object)", make, blocker, x -> ((NavigableSet) x).contains((Object) new Rec()));
        row("containsAll(Collection)", make, blocker, x -> ((NavigableSet) x).containsAll((Collection) new RecColl()));
        row("descendingIterator()", make, blocker, x -> ((NavigableSet) x).descendingIterator());
        row("descendingSet()", make, blocker, x -> ((NavigableSet) x).descendingSet());
        row("equals(Object)", make, blocker, x -> ((NavigableSet) x).equals((Object) new Rec()));
        row("first()", make, blocker, x -> ((NavigableSet) x).first());
        row("floor(Object)", make, blocker, x -> ((NavigableSet) x).floor((Object) new Rec()));
        row("forEach(Consumer)", make, blocker, x -> ((NavigableSet) x).forEach((Consumer) v -> hook()));
        row("getFirst()", make, blocker, x -> ((NavigableSet) x).getFirst());
        row("getLast()", make, blocker, x -> ((NavigableSet) x).getLast());
        row("hashCode()", make, blocker, x -> ((NavigableSet) x).hashCode());
        row("headSet(Object)", make, blocker, x -> ((NavigableSet) x).headSet((Object) new Rec()));
        row("headSet(Object,boolean)", make, blocker, x -> ((NavigableSet) x).headSet((Object) new Rec(), false));
        row("higher(Object)", make, blocker, x -> ((NavigableSet) x).higher((Object) new Rec()));
        row("isEmpty()", make, blocker, x -> ((NavigableSet) x).isEmpty());
        row("iterator()", make, blocker, x -> ((NavigableSet) x).iterator());
        row("last()", make, blocker, x -> ((NavigableSet) x).last());
        row("lower(Object)", make, blocker, x -> ((NavigableSet) x).lower((Object) new Rec()));
        row("parallelStream()", make, blocker, x -> ((NavigableSet) x).parallelStream());
        row("pollFirst()", make, blocker, x -> ((NavigableSet) x).pollFirst());
        row("pollLast()", make, blocker, x -> ((NavigableSet) x).pollLast());
        row("remove(Object)", make, blocker, x -> ((NavigableSet) x).remove((Object) new Rec()));
        row("removeAll(Collection)", make, blocker, x -> ((NavigableSet) x).removeAll((Collection) new RecColl()));
        row("removeFirst()", make, blocker, x -> ((NavigableSet) x).removeFirst());
        row("removeIf(Predicate)", make, blocker, x -> ((NavigableSet) x).removeIf((Predicate) v -> { hook(); return false; }));
        row("removeLast()", make, blocker, x -> ((NavigableSet) x).removeLast());
        row("retainAll(Collection)", make, blocker, x -> ((NavigableSet) x).retainAll((Collection) new RecColl()));
        row("reversed()", make, blocker, x -> ((NavigableSet) x).reversed());
        row("size()", make, blocker, x -> ((NavigableSet) x).size());
        row("spliterator()", make, blocker, x -> ((NavigableSet) x).spliterator());
        row("stream()", make, blocker, x -> ((NavigableSet) x).stream());
        row("subSet(Object,Object)", make, blocker, x -> ((NavigableSet) x).subSet((Object) new Rec(), (Object) new Rec()));
        row("subSet(Object,boolean,Object,boolean)", make, blocker, x -> ((NavigableSet) x).subSet((Object) new Rec(), false, (Object) new Rec(), false));
        row("tailSet(Object)", make, blocker, x -> ((NavigableSet) x).tailSet((Object) new Rec()));
        row("tailSet(Object,boolean)", make, blocker, x -> ((NavigableSet) x).tailSet((Object) new Rec(), false));
        row("toArray()", make, blocker, x -> ((NavigableSet) x).toArray());
        row("toArray(IntFunction)", make, blocker, x -> ((NavigableSet) x).toArray((IntFunction) n -> { hook(); return null; }));
        row("toArray(Object[])", make, blocker, x -> ((NavigableSet) x).toArray(new Object[] {new Rec()}));
    }

    static void subject7() throws InterruptedException {
        System.out.println("## synchronizedNavigableSet.descendingSet");
        Make make = () -> { NavigableSet o = syncNavigableSet(); NavigableSet x = o.descendingSet(); return new Object[] {x, o, o}; };
        Call blocker = o -> { NavigableSet b = (NavigableSet) o; b.contains(new Rec()); };
        row("add(Object)", make, blocker, x -> ((NavigableSet) x).add((Object) new Rec()));
        row("addAll(Collection)", make, blocker, x -> ((NavigableSet) x).addAll((Collection) new RecColl()));
        row("addFirst(Object)", make, blocker, x -> ((NavigableSet) x).addFirst((Object) new Rec()));
        row("addLast(Object)", make, blocker, x -> ((NavigableSet) x).addLast((Object) new Rec()));
        row("ceiling(Object)", make, blocker, x -> ((NavigableSet) x).ceiling((Object) new Rec()));
        row("clear()", make, blocker, x -> ((NavigableSet) x).clear());
        row("comparator()", make, blocker, x -> ((NavigableSet) x).comparator());
        row("contains(Object)", make, blocker, x -> ((NavigableSet) x).contains((Object) new Rec()));
        row("containsAll(Collection)", make, blocker, x -> ((NavigableSet) x).containsAll((Collection) new RecColl()));
        row("descendingIterator()", make, blocker, x -> ((NavigableSet) x).descendingIterator());
        row("descendingSet()", make, blocker, x -> ((NavigableSet) x).descendingSet());
        row("equals(Object)", make, blocker, x -> ((NavigableSet) x).equals((Object) new Rec()));
        row("first()", make, blocker, x -> ((NavigableSet) x).first());
        row("floor(Object)", make, blocker, x -> ((NavigableSet) x).floor((Object) new Rec()));
        row("forEach(Consumer)", make, blocker, x -> ((NavigableSet) x).forEach((Consumer) v -> hook()));
        row("getFirst()", make, blocker, x -> ((NavigableSet) x).getFirst());
        row("getLast()", make, blocker, x -> ((NavigableSet) x).getLast());
        row("hashCode()", make, blocker, x -> ((NavigableSet) x).hashCode());
        row("headSet(Object)", make, blocker, x -> ((NavigableSet) x).headSet((Object) new Rec()));
        row("headSet(Object,boolean)", make, blocker, x -> ((NavigableSet) x).headSet((Object) new Rec(), false));
        row("higher(Object)", make, blocker, x -> ((NavigableSet) x).higher((Object) new Rec()));
        row("isEmpty()", make, blocker, x -> ((NavigableSet) x).isEmpty());
        row("iterator()", make, blocker, x -> ((NavigableSet) x).iterator());
        row("last()", make, blocker, x -> ((NavigableSet) x).last());
        row("lower(Object)", make, blocker, x -> ((NavigableSet) x).lower((Object) new Rec()));
        row("parallelStream()", make, blocker, x -> ((NavigableSet) x).parallelStream());
        row("pollFirst()", make, blocker, x -> ((NavigableSet) x).pollFirst());
        row("pollLast()", make, blocker, x -> ((NavigableSet) x).pollLast());
        row("remove(Object)", make, blocker, x -> ((NavigableSet) x).remove((Object) new Rec()));
        row("removeAll(Collection)", make, blocker, x -> ((NavigableSet) x).removeAll((Collection) new RecColl()));
        row("removeFirst()", make, blocker, x -> ((NavigableSet) x).removeFirst());
        row("removeIf(Predicate)", make, blocker, x -> ((NavigableSet) x).removeIf((Predicate) v -> { hook(); return false; }));
        row("removeLast()", make, blocker, x -> ((NavigableSet) x).removeLast());
        row("retainAll(Collection)", make, blocker, x -> ((NavigableSet) x).retainAll((Collection) new RecColl()));
        row("reversed()", make, blocker, x -> ((NavigableSet) x).reversed());
        row("size()", make, blocker, x -> ((NavigableSet) x).size());
        row("spliterator()", make, blocker, x -> ((NavigableSet) x).spliterator());
        row("stream()", make, blocker, x -> ((NavigableSet) x).stream());
        row("subSet(Object,Object)", make, blocker, x -> ((NavigableSet) x).subSet((Object) new Rec(), (Object) new Rec()));
        row("subSet(Object,boolean,Object,boolean)", make, blocker, x -> ((NavigableSet) x).subSet((Object) new Rec(), false, (Object) new Rec(), false));
        row("tailSet(Object)", make, blocker, x -> ((NavigableSet) x).tailSet((Object) new Rec()));
        row("tailSet(Object,boolean)", make, blocker, x -> ((NavigableSet) x).tailSet((Object) new Rec(), false));
        row("toArray()", make, blocker, x -> ((NavigableSet) x).toArray());
        row("toArray(IntFunction)", make, blocker, x -> ((NavigableSet) x).toArray((IntFunction) n -> { hook(); return null; }));
        row("toArray(Object[])", make, blocker, x -> ((NavigableSet) x).toArray(new Object[] {new Rec()}));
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
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }).join();
    }
}
