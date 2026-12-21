import java.io.*;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.*;

/**
 * Which monitor each public method of {@code StringBuffer} takes, and
 * whether its callbacks run under it: one row per method, from the JVM's lock map. Generated
 * by {@code tests/probes/lock_map/lock_map.py}.
 */
@SuppressWarnings({"unchecked", "rawtypes"})
public class LockMapBuffer {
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
        System.out.println("## StringBuffer");
        Make make = () -> { StringBuffer x = new StringBuffer("abc"); return new Object[] {x, x, x}; };
        Call blocker = o -> { StringBuffer b = (StringBuffer) o; b.append((CharSequence) new Rec()); };
        row("append(CharSequence)", make, blocker, x -> ((StringBuffer) x).append((CharSequence) new Rec()));
        row("append(CharSequence,int,int)", make, blocker, x -> ((StringBuffer) x).append((CharSequence) new Rec(), 0, 0));
        row("append(Object)", make, blocker, x -> ((StringBuffer) x).append((Object) new Rec()));
        row("append(String)", make, blocker, x -> ((StringBuffer) x).append("a"));
        row("append(StringBuffer)", make, blocker, x -> ((StringBuffer) x).append(new StringBuffer("a")));
        row("append(boolean)", make, blocker, x -> ((StringBuffer) x).append(false));
        row("append(char)", make, blocker, x -> ((StringBuffer) x).append('a'));
        row("append(char[])", make, blocker, x -> ((StringBuffer) x).append(new char[] {'a'}));
        row("append(char[],int,int)", make, blocker, x -> ((StringBuffer) x).append(new char[] {'a'}, 0, 0));
        row("append(double)", make, blocker, x -> ((StringBuffer) x).append(0d));
        row("append(float)", make, blocker, x -> ((StringBuffer) x).append(0f));
        row("append(int)", make, blocker, x -> ((StringBuffer) x).append(0));
        row("append(long)", make, blocker, x -> ((StringBuffer) x).append(0L));
        row("appendCodePoint(int)", make, blocker, x -> ((StringBuffer) x).appendCodePoint(0));
        row("capacity()", make, blocker, x -> ((StringBuffer) x).capacity());
        row("charAt(int)", make, blocker, x -> ((StringBuffer) x).charAt(0));
        row("chars()", make, blocker, x -> ((StringBuffer) x).chars());
        row("codePointAt(int)", make, blocker, x -> ((StringBuffer) x).codePointAt(0));
        row("codePointBefore(int)", make, blocker, x -> ((StringBuffer) x).codePointBefore(0));
        row("codePointCount(int,int)", make, blocker, x -> ((StringBuffer) x).codePointCount(0, 0));
        row("codePoints()", make, blocker, x -> ((StringBuffer) x).codePoints());
        row("compareTo(StringBuffer)", make, blocker, x -> ((StringBuffer) x).compareTo(new StringBuffer("a")));
        row("delete(int,int)", make, blocker, x -> ((StringBuffer) x).delete(0, 0));
        row("deleteCharAt(int)", make, blocker, x -> ((StringBuffer) x).deleteCharAt(0));
        row("ensureCapacity(int)", make, blocker, x -> ((StringBuffer) x).ensureCapacity(0));
        row("getChars(int,int,char[],int)", make, blocker, x -> ((StringBuffer) x).getChars(0, 0, new char[] {'a'}, 0));
        row("indexOf(String)", make, blocker, x -> ((StringBuffer) x).indexOf("a"));
        row("indexOf(String,int)", make, blocker, x -> ((StringBuffer) x).indexOf("a", 0));
        row("insert(int,CharSequence)", make, blocker, x -> ((StringBuffer) x).insert(0, (CharSequence) new Rec()));
        row("insert(int,CharSequence,int,int)", make, blocker, x -> ((StringBuffer) x).insert(0, (CharSequence) new Rec(), 0, 0));
        row("insert(int,Object)", make, blocker, x -> ((StringBuffer) x).insert(0, (Object) new Rec()));
        row("insert(int,String)", make, blocker, x -> ((StringBuffer) x).insert(0, "a"));
        row("insert(int,boolean)", make, blocker, x -> ((StringBuffer) x).insert(0, false));
        row("insert(int,char)", make, blocker, x -> ((StringBuffer) x).insert(0, 'a'));
        row("insert(int,char[])", make, blocker, x -> ((StringBuffer) x).insert(0, new char[] {'a'}));
        row("insert(int,char[],int,int)", make, blocker, x -> ((StringBuffer) x).insert(0, new char[] {'a'}, 0, 0));
        row("insert(int,double)", make, blocker, x -> ((StringBuffer) x).insert(0, 0d));
        row("insert(int,float)", make, blocker, x -> ((StringBuffer) x).insert(0, 0f));
        row("insert(int,int)", make, blocker, x -> ((StringBuffer) x).insert(0, 0));
        row("insert(int,long)", make, blocker, x -> ((StringBuffer) x).insert(0, 0L));
        row("isEmpty()", make, blocker, x -> ((StringBuffer) x).isEmpty());
        row("lastIndexOf(String)", make, blocker, x -> ((StringBuffer) x).lastIndexOf("a"));
        row("lastIndexOf(String,int)", make, blocker, x -> ((StringBuffer) x).lastIndexOf("a", 0));
        row("length()", make, blocker, x -> ((StringBuffer) x).length());
        row("offsetByCodePoints(int,int)", make, blocker, x -> ((StringBuffer) x).offsetByCodePoints(0, 0));
        row("repeat(CharSequence,int)", make, blocker, x -> ((StringBuffer) x).repeat((CharSequence) new Rec(), 0));
        row("repeat(int,int)", make, blocker, x -> ((StringBuffer) x).repeat(0, 0));
        row("replace(int,int,String)", make, blocker, x -> ((StringBuffer) x).replace(0, 0, "a"));
        row("reverse()", make, blocker, x -> ((StringBuffer) x).reverse());
        row("setCharAt(int,char)", make, blocker, x -> ((StringBuffer) x).setCharAt(0, 'a'));
        row("setLength(int)", make, blocker, x -> ((StringBuffer) x).setLength(0));
        row("subSequence(int,int)", make, blocker, x -> ((StringBuffer) x).subSequence(0, 0));
        row("substring(int)", make, blocker, x -> ((StringBuffer) x).substring(0));
        row("substring(int,int)", make, blocker, x -> ((StringBuffer) x).substring(0, 0));
        row("toString()", make, blocker, x -> ((StringBuffer) x).toString());
        row("trimToSize()", make, blocker, x -> ((StringBuffer) x).trimToSize());
    }

    public static void main(String[] args) throws Exception {
        Thread.ofVirtual().start(() -> {
            try {
                subject0();
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }).join();
    }
}
