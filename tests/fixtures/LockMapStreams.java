import java.io.*;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.*;

/**
 * Which monitor each public method of the print, buffered and character streams takes, and
 * whether its callbacks run under it: one row per method, from the JVM's lock map. Generated
 * by {@code tests/probes/lock_map/lock_map.py}.
 */
@SuppressWarnings({"unchecked", "rawtypes"})
public class LockMapStreams {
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
        System.out.println("## PrintStream");
        Make make = () -> { PrintStream x = new PrintStream(new RecOut()); return new Object[] {x, x, x}; };
        Call blocker = o -> { PrintStream b = (PrintStream) o; b.print("x"); };
        row("append(CharSequence)", make, blocker, x -> ((PrintStream) x).append((CharSequence) new Rec()));
        row("append(CharSequence,int,int)", make, blocker, x -> ((PrintStream) x).append((CharSequence) new Rec(), 0, 0));
        row("append(char)", make, blocker, x -> ((PrintStream) x).append('a'));
        row("charset()", make, blocker, x -> ((PrintStream) x).charset());
        row("checkError()", make, blocker, x -> ((PrintStream) x).checkError());
        row("close()", make, blocker, x -> ((PrintStream) x).close());
        row("flush()", make, blocker, x -> ((PrintStream) x).flush());
        row("format(Locale,String,Object[])", make, blocker, x -> ((PrintStream) x).format(Locale.ROOT, "a", new Object[] {new Rec()}));
        row("format(String,Object[])", make, blocker, x -> ((PrintStream) x).format("a", new Object[] {new Rec()}));
        row("print(Object)", make, blocker, x -> ((PrintStream) x).print((Object) new Rec()));
        row("print(String)", make, blocker, x -> ((PrintStream) x).print("a"));
        row("print(boolean)", make, blocker, x -> ((PrintStream) x).print(false));
        row("print(char)", make, blocker, x -> ((PrintStream) x).print('a'));
        row("print(char[])", make, blocker, x -> ((PrintStream) x).print(new char[] {'a'}));
        row("print(double)", make, blocker, x -> ((PrintStream) x).print(0d));
        row("print(float)", make, blocker, x -> ((PrintStream) x).print(0f));
        row("print(int)", make, blocker, x -> ((PrintStream) x).print(0));
        row("print(long)", make, blocker, x -> ((PrintStream) x).print(0L));
        row("printf(Locale,String,Object[])", make, blocker, x -> ((PrintStream) x).printf(Locale.ROOT, "a", new Object[] {new Rec()}));
        row("printf(String,Object[])", make, blocker, x -> ((PrintStream) x).printf("a", new Object[] {new Rec()}));
        row("println()", make, blocker, x -> ((PrintStream) x).println());
        row("println(Object)", make, blocker, x -> ((PrintStream) x).println((Object) new Rec()));
        row("println(String)", make, blocker, x -> ((PrintStream) x).println("a"));
        row("println(boolean)", make, blocker, x -> ((PrintStream) x).println(false));
        row("println(char)", make, blocker, x -> ((PrintStream) x).println('a'));
        row("println(char[])", make, blocker, x -> ((PrintStream) x).println(new char[] {'a'}));
        row("println(double)", make, blocker, x -> ((PrintStream) x).println(0d));
        row("println(float)", make, blocker, x -> ((PrintStream) x).println(0f));
        row("println(int)", make, blocker, x -> ((PrintStream) x).println(0));
        row("println(long)", make, blocker, x -> ((PrintStream) x).println(0L));
        row("write(byte[])", make, blocker, x -> ((PrintStream) x).write(new byte[] {97}));
        row("write(byte[],int,int)", make, blocker, x -> ((PrintStream) x).write(new byte[] {97}, 0, 0));
        row("write(int)", make, blocker, x -> ((PrintStream) x).write(0));
        row("writeBytes(byte[])", make, blocker, x -> ((PrintStream) x).writeBytes(new byte[] {97}));
    }

    static void subject1() throws InterruptedException {
        System.out.println("## PrintStream subclass");
        Make make = () -> { PrintStream x = new PrintStream(new RecOut()) {}; return new Object[] {x, x, x}; };
        Call blocker = o -> { PrintStream b = (PrintStream) o; b.print("x"); };
        row("append(CharSequence)", make, blocker, x -> ((PrintStream) x).append((CharSequence) new Rec()));
        row("append(CharSequence,int,int)", make, blocker, x -> ((PrintStream) x).append((CharSequence) new Rec(), 0, 0));
        row("append(char)", make, blocker, x -> ((PrintStream) x).append('a'));
        row("charset()", make, blocker, x -> ((PrintStream) x).charset());
        row("checkError()", make, blocker, x -> ((PrintStream) x).checkError());
        row("close()", make, blocker, x -> ((PrintStream) x).close());
        row("flush()", make, blocker, x -> ((PrintStream) x).flush());
        row("format(Locale,String,Object[])", make, blocker, x -> ((PrintStream) x).format(Locale.ROOT, "a", new Object[] {new Rec()}));
        row("format(String,Object[])", make, blocker, x -> ((PrintStream) x).format("a", new Object[] {new Rec()}));
        row("print(Object)", make, blocker, x -> ((PrintStream) x).print((Object) new Rec()));
        row("print(String)", make, blocker, x -> ((PrintStream) x).print("a"));
        row("print(boolean)", make, blocker, x -> ((PrintStream) x).print(false));
        row("print(char)", make, blocker, x -> ((PrintStream) x).print('a'));
        row("print(char[])", make, blocker, x -> ((PrintStream) x).print(new char[] {'a'}));
        row("print(double)", make, blocker, x -> ((PrintStream) x).print(0d));
        row("print(float)", make, blocker, x -> ((PrintStream) x).print(0f));
        row("print(int)", make, blocker, x -> ((PrintStream) x).print(0));
        row("print(long)", make, blocker, x -> ((PrintStream) x).print(0L));
        row("printf(Locale,String,Object[])", make, blocker, x -> ((PrintStream) x).printf(Locale.ROOT, "a", new Object[] {new Rec()}));
        row("printf(String,Object[])", make, blocker, x -> ((PrintStream) x).printf("a", new Object[] {new Rec()}));
        row("println()", make, blocker, x -> ((PrintStream) x).println());
        row("println(Object)", make, blocker, x -> ((PrintStream) x).println((Object) new Rec()));
        row("println(String)", make, blocker, x -> ((PrintStream) x).println("a"));
        row("println(boolean)", make, blocker, x -> ((PrintStream) x).println(false));
        row("println(char)", make, blocker, x -> ((PrintStream) x).println('a'));
        row("println(char[])", make, blocker, x -> ((PrintStream) x).println(new char[] {'a'}));
        row("println(double)", make, blocker, x -> ((PrintStream) x).println(0d));
        row("println(float)", make, blocker, x -> ((PrintStream) x).println(0f));
        row("println(int)", make, blocker, x -> ((PrintStream) x).println(0));
        row("println(long)", make, blocker, x -> ((PrintStream) x).println(0L));
        row("write(byte[])", make, blocker, x -> ((PrintStream) x).write(new byte[] {97}));
        row("write(byte[],int,int)", make, blocker, x -> ((PrintStream) x).write(new byte[] {97}, 0, 0));
        row("write(int)", make, blocker, x -> ((PrintStream) x).write(0));
        row("writeBytes(byte[])", make, blocker, x -> ((PrintStream) x).writeBytes(new byte[] {97}));
    }

    static void subject2() throws InterruptedException {
        System.out.println("## PrintWriter");
        Make make = () -> { RecWriter i = new RecWriter(); PrintWriter x = new PrintWriter(i); return new Object[] {x, x, x, i}; };
        Call blocker = o -> { PrintWriter b = (PrintWriter) o; b.print("x"); };
        row("append(CharSequence)", make, blocker, x -> ((PrintWriter) x).append((CharSequence) new Rec()));
        row("append(CharSequence,int,int)", make, blocker, x -> ((PrintWriter) x).append((CharSequence) new Rec(), 0, 0));
        row("append(char)", make, blocker, x -> ((PrintWriter) x).append('a'));
        row("checkError()", make, blocker, x -> ((PrintWriter) x).checkError());
        row("close()", make, blocker, x -> ((PrintWriter) x).close());
        row("flush()", make, blocker, x -> ((PrintWriter) x).flush());
        row("format(Locale,String,Object[])", make, blocker, x -> ((PrintWriter) x).format(Locale.ROOT, "a", new Object[] {new Rec()}));
        row("format(String,Object[])", make, blocker, x -> ((PrintWriter) x).format("a", new Object[] {new Rec()}));
        row("print(Object)", make, blocker, x -> ((PrintWriter) x).print((Object) new Rec()));
        row("print(String)", make, blocker, x -> ((PrintWriter) x).print("a"));
        row("print(boolean)", make, blocker, x -> ((PrintWriter) x).print(false));
        row("print(char)", make, blocker, x -> ((PrintWriter) x).print('a'));
        row("print(char[])", make, blocker, x -> ((PrintWriter) x).print(new char[] {'a'}));
        row("print(double)", make, blocker, x -> ((PrintWriter) x).print(0d));
        row("print(float)", make, blocker, x -> ((PrintWriter) x).print(0f));
        row("print(int)", make, blocker, x -> ((PrintWriter) x).print(0));
        row("print(long)", make, blocker, x -> ((PrintWriter) x).print(0L));
        row("printf(Locale,String,Object[])", make, blocker, x -> ((PrintWriter) x).printf(Locale.ROOT, "a", new Object[] {new Rec()}));
        row("printf(String,Object[])", make, blocker, x -> ((PrintWriter) x).printf("a", new Object[] {new Rec()}));
        row("println()", make, blocker, x -> ((PrintWriter) x).println());
        row("println(Object)", make, blocker, x -> ((PrintWriter) x).println((Object) new Rec()));
        row("println(String)", make, blocker, x -> ((PrintWriter) x).println("a"));
        row("println(boolean)", make, blocker, x -> ((PrintWriter) x).println(false));
        row("println(char)", make, blocker, x -> ((PrintWriter) x).println('a'));
        row("println(char[])", make, blocker, x -> ((PrintWriter) x).println(new char[] {'a'}));
        row("println(double)", make, blocker, x -> ((PrintWriter) x).println(0d));
        row("println(float)", make, blocker, x -> ((PrintWriter) x).println(0f));
        row("println(int)", make, blocker, x -> ((PrintWriter) x).println(0));
        row("println(long)", make, blocker, x -> ((PrintWriter) x).println(0L));
        row("write(String)", make, blocker, x -> ((PrintWriter) x).write("a"));
        row("write(String,int,int)", make, blocker, x -> ((PrintWriter) x).write("a", 0, 0));
        row("write(char[])", make, blocker, x -> ((PrintWriter) x).write(new char[] {'a'}));
        row("write(char[],int,int)", make, blocker, x -> ((PrintWriter) x).write(new char[] {'a'}, 0, 0));
        row("write(int)", make, blocker, x -> ((PrintWriter) x).write(0));
    }

    static void subject3() throws InterruptedException {
        System.out.println("## BufferedWriter");
        Make make = () -> { RecWriter i = new RecWriter(); BufferedWriter x = new BufferedWriter(i); return new Object[] {x, x, x, i}; };
        Call blocker = o -> { BufferedWriter b = (BufferedWriter) o; try { b.write("x"); b.flush(); } catch (IOException e) { throw new UncheckedIOException(e); } };
        row("append(CharSequence)", make, blocker, x -> ((BufferedWriter) x).append((CharSequence) new Rec()));
        row("append(CharSequence,int,int)", make, blocker, x -> ((BufferedWriter) x).append((CharSequence) new Rec(), 0, 0));
        row("append(char)", make, blocker, x -> ((BufferedWriter) x).append('a'));
        row("close()", make, blocker, x -> ((BufferedWriter) x).close());
        row("flush()", make, blocker, x -> ((BufferedWriter) x).flush());
        row("newLine()", make, blocker, x -> ((BufferedWriter) x).newLine());
        row("write(String)", make, blocker, x -> ((BufferedWriter) x).write("a"));
        row("write(String,int,int)", make, blocker, x -> ((BufferedWriter) x).write("a", 0, 0));
        row("write(char[])", make, blocker, x -> ((BufferedWriter) x).write(new char[] {'a'}));
        row("write(char[],int,int)", make, blocker, x -> ((BufferedWriter) x).write(new char[] {'a'}, 0, 0));
        row("write(int)", make, blocker, x -> ((BufferedWriter) x).write(0));
    }

    static void subject4() throws InterruptedException {
        System.out.println("## OutputStreamWriter");
        Make make = () -> { RecOut i = new RecOut(); OutputStreamWriter x = new OutputStreamWriter(i, StandardCharsets.UTF_8); return new Object[] {x, x, x, i}; };
        Call blocker = o -> { OutputStreamWriter b = (OutputStreamWriter) o; try { b.write("x"); b.flush(); } catch (IOException e) { throw new UncheckedIOException(e); } };
        row("append(CharSequence)", make, blocker, x -> ((OutputStreamWriter) x).append((CharSequence) new Rec()));
        row("append(CharSequence,int,int)", make, blocker, x -> ((OutputStreamWriter) x).append((CharSequence) new Rec(), 0, 0));
        row("append(char)", make, blocker, x -> ((OutputStreamWriter) x).append('a'));
        row("close()", make, blocker, x -> ((OutputStreamWriter) x).close());
        row("flush()", make, blocker, x -> ((OutputStreamWriter) x).flush());
        row("getEncoding()", make, blocker, x -> ((OutputStreamWriter) x).getEncoding());
        row("write(String)", make, blocker, x -> ((OutputStreamWriter) x).write("a"));
        row("write(String,int,int)", make, blocker, x -> ((OutputStreamWriter) x).write("a", 0, 0));
        row("write(char[])", make, blocker, x -> ((OutputStreamWriter) x).write(new char[] {'a'}));
        row("write(char[],int,int)", make, blocker, x -> ((OutputStreamWriter) x).write(new char[] {'a'}, 0, 0));
        row("write(int)", make, blocker, x -> ((OutputStreamWriter) x).write(0));
    }

    static void subject5() throws InterruptedException {
        System.out.println("## BufferedReader");
        Make make = () -> { RecReader i = new RecReader(); BufferedReader x = new BufferedReader(i); return new Object[] {x, x, x, i}; };
        Call blocker = o -> { BufferedReader b = (BufferedReader) o; try { b.readLine(); } catch (IOException e) { throw new UncheckedIOException(e); } };
        row("close()", make, blocker, x -> ((BufferedReader) x).close());
        row("lines()", make, blocker, x -> ((BufferedReader) x).lines());
        row("mark(int)", make, blocker, x -> ((BufferedReader) x).mark(0));
        row("markSupported()", make, blocker, x -> ((BufferedReader) x).markSupported());
        row("read()", make, blocker, x -> ((BufferedReader) x).read());
        row("read(CharBuffer)", make, blocker, x -> ((BufferedReader) x).read(CharBuffer.allocate(8)));
        row("read(char[])", make, blocker, x -> ((BufferedReader) x).read(new char[] {'a'}));
        row("read(char[],int,int)", make, blocker, x -> ((BufferedReader) x).read(new char[] {'a'}, 0, 0));
        row("readAllAsString()", make, blocker, x -> ((BufferedReader) x).readAllAsString());
        row("readAllLines()", make, blocker, x -> ((BufferedReader) x).readAllLines());
        row("readLine()", make, blocker, x -> ((BufferedReader) x).readLine());
        row("ready()", make, blocker, x -> ((BufferedReader) x).ready());
        row("reset()", make, blocker, x -> ((BufferedReader) x).reset());
        row("skip(long)", make, blocker, x -> ((BufferedReader) x).skip(0L));
        row("transferTo(Writer)", make, blocker, x -> ((BufferedReader) x).transferTo(new RecWriter()));
    }

    static void subject6() throws InterruptedException {
        System.out.println("## InputStreamReader");
        Make make = () -> { RecIn i = new RecIn(); InputStreamReader x = new InputStreamReader(i, StandardCharsets.UTF_8); return new Object[] {x, x, x, i}; };
        Call blocker = o -> { InputStreamReader b = (InputStreamReader) o; try { b.read(); } catch (IOException e) { throw new UncheckedIOException(e); } };
        row("close()", make, blocker, x -> ((InputStreamReader) x).close());
        row("getEncoding()", make, blocker, x -> ((InputStreamReader) x).getEncoding());
        row("mark(int)", make, blocker, x -> ((InputStreamReader) x).mark(0));
        row("markSupported()", make, blocker, x -> ((InputStreamReader) x).markSupported());
        row("read()", make, blocker, x -> ((InputStreamReader) x).read());
        row("read(CharBuffer)", make, blocker, x -> ((InputStreamReader) x).read(CharBuffer.allocate(8)));
        row("read(char[])", make, blocker, x -> ((InputStreamReader) x).read(new char[] {'a'}));
        row("read(char[],int,int)", make, blocker, x -> ((InputStreamReader) x).read(new char[] {'a'}, 0, 0));
        row("readAllAsString()", make, blocker, x -> ((InputStreamReader) x).readAllAsString());
        row("readAllLines()", make, blocker, x -> ((InputStreamReader) x).readAllLines());
        row("ready()", make, blocker, x -> ((InputStreamReader) x).ready());
        row("reset()", make, blocker, x -> ((InputStreamReader) x).reset());
        row("skip(long)", make, blocker, x -> ((InputStreamReader) x).skip(0L));
        row("transferTo(Writer)", make, blocker, x -> ((InputStreamReader) x).transferTo(new RecWriter()));
    }

    static void subject7() throws InterruptedException {
        System.out.println("## BufferedInputStream");
        Make make = () -> { BufferedInputStream x = new BufferedInputStream(new RecIn()); return new Object[] {x, x, x}; };
        Call blocker = o -> { BufferedInputStream b = (BufferedInputStream) o; try { b.read(); } catch (IOException e) { throw new UncheckedIOException(e); } };
        row("available()", make, blocker, x -> ((BufferedInputStream) x).available());
        row("close()", make, blocker, x -> ((BufferedInputStream) x).close());
        row("mark(int)", make, blocker, x -> ((BufferedInputStream) x).mark(0));
        row("markSupported()", make, blocker, x -> ((BufferedInputStream) x).markSupported());
        row("read()", make, blocker, x -> ((BufferedInputStream) x).read());
        row("read(byte[])", make, blocker, x -> ((BufferedInputStream) x).read(new byte[] {97}));
        row("read(byte[],int,int)", make, blocker, x -> ((BufferedInputStream) x).read(new byte[] {97}, 0, 0));
        row("readAllBytes()", make, blocker, x -> ((BufferedInputStream) x).readAllBytes());
        row("readNBytes(byte[],int,int)", make, blocker, x -> ((BufferedInputStream) x).readNBytes(new byte[] {97}, 0, 0));
        row("readNBytes(int)", make, blocker, x -> ((BufferedInputStream) x).readNBytes(0));
        row("reset()", make, blocker, x -> ((BufferedInputStream) x).reset());
        row("skip(long)", make, blocker, x -> ((BufferedInputStream) x).skip(0L));
        row("skipNBytes(long)", make, blocker, x -> ((BufferedInputStream) x).skipNBytes(0L));
        row("transferTo(OutputStream)", make, blocker, x -> ((BufferedInputStream) x).transferTo(new RecOut()));
    }

    static void subject8() throws InterruptedException {
        System.out.println("## BufferedOutputStream");
        Make make = () -> { BufferedOutputStream x = new BufferedOutputStream(new RecOut()); return new Object[] {x, x, x}; };
        Call blocker = o -> { BufferedOutputStream b = (BufferedOutputStream) o; try { b.write(1); b.flush(); } catch (IOException e) { throw new UncheckedIOException(e); } };
        row("close()", make, blocker, x -> ((BufferedOutputStream) x).close());
        row("flush()", make, blocker, x -> ((BufferedOutputStream) x).flush());
        row("write(byte[])", make, blocker, x -> ((BufferedOutputStream) x).write(new byte[] {97}));
        row("write(byte[],int,int)", make, blocker, x -> ((BufferedOutputStream) x).write(new byte[] {97}, 0, 0));
        row("write(int)", make, blocker, x -> ((BufferedOutputStream) x).write(0));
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
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }).join();
    }
}
