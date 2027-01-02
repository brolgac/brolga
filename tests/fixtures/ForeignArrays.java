import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import static java.lang.foreign.ValueLayout.*;

// Segments over arrays: every accessor on every kind of array, and every method whose answer
// depends on the kind of the segment.
public class ForeignArrays {
    interface Action { Object run() throws Throwable; }

    static void t(String name, Action action) {
        try {
            System.out.println(name + " = " + mask(String.valueOf(action.run())));
        } catch (Throwable e) {
            System.out.println(name + " ! " + e.getClass().getName() + ": " + mask(String.valueOf(e.getMessage())));
        }
    }

    static void v(String name, Runnable r) {
        t(name, () -> { r.run(); return "ok"; });
    }

    /** Hash codes after an '@' and long addresses differ from run to run. */
    static String mask(String s) {
        var out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean at = c == '@';
            if (at || s.startsWith("0x", i)) {
                int from = i + (at ? 1 : 2);
                int end = from;
                while (end < s.length() && Character.digit(s.charAt(end), 16) >= 0) {
                    end++;
                }
                out.append(s, i, from).append(at || end - from >= 6 ? "?" : s.substring(from, end));
                i = end - 1;
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    /** An array of 24 bytes, or as near as its elements come, with a pattern in it. */
    static Object array(String kind) {
        return switch (kind) {
            case "byte" -> {
                var a = new byte[24];
                for (int i = 0; i < a.length; i++) a[i] = (byte) (i * 37 + 1);
                yield a;
            }
            case "char" -> {
                var a = new char[12];
                for (int i = 0; i < a.length; i++) a[i] = (char) (i * 4099 + 65);
                yield a;
            }
            case "short" -> {
                var a = new short[12];
                for (int i = 0; i < a.length; i++) a[i] = (short) (i * -1234 + 5);
                yield a;
            }
            case "int" -> {
                var a = new int[6];
                for (int i = 0; i < a.length; i++) a[i] = i * 0x01020304 - 7;
                yield a;
            }
            case "float" -> {
                var a = new float[6];
                for (int i = 0; i < a.length; i++) a[i] = i * 1.5f - 2;
                yield a;
            }
            case "long" -> {
                var a = new long[3];
                for (int i = 0; i < a.length; i++) a[i] = i * 0x0102030405060708L - 9;
                yield a;
            }
            default -> {
                var a = new double[3];
                for (int i = 0; i < a.length; i++) a[i] = i * 2.25 - 1;
                yield a;
            }
        };
    }

    static final String[] KINDS = {"byte", "char", "short", "int", "float", "long", "double"};

    static MemorySegment over(Object array) {
        return switch (array) {
            case byte[] a -> MemorySegment.ofArray(a);
            case char[] a -> MemorySegment.ofArray(a);
            case short[] a -> MemorySegment.ofArray(a);
            case int[] a -> MemorySegment.ofArray(a);
            case float[] a -> MemorySegment.ofArray(a);
            case long[] a -> MemorySegment.ofArray(a);
            case double[] a -> MemorySegment.ofArray(a);
            default -> throw new AssertionError();
        };
    }

    static String text(Object array) {
        return switch (array) {
            case byte[] a -> Arrays.toString(a);
            case char[] a -> {
                var codes = new int[a.length];
                for (int i = 0; i < a.length; i++) codes[i] = a[i];
                yield Arrays.toString(codes);
            }
            case short[] a -> Arrays.toString(a);
            case int[] a -> Arrays.toString(a);
            case float[] a -> Arrays.toString(a);
            case long[] a -> Arrays.toString(a);
            case double[] a -> Arrays.toString(a);
            default -> throw new AssertionError();
        };
    }

    static final String[] NAMES = {"boolean", "byte", "char", "short", "int", "long", "float", "double", "address"};

    static ValueLayout layout(String name) {
        return switch (name) {
            case "boolean" -> JAVA_BOOLEAN;
            case "byte" -> JAVA_BYTE;
            case "char" -> JAVA_CHAR;
            case "short" -> JAVA_SHORT;
            case "int" -> JAVA_INT;
            case "long" -> JAVA_LONG;
            case "float" -> JAVA_FLOAT;
            case "double" -> JAVA_DOUBLE;
            default -> ADDRESS;
        };
    }

    static Object get(MemorySegment s, ValueLayout layout, long at, boolean index) {
        return switch (layout) {
            case OfBoolean l -> index ? s.getAtIndex(l, at) : s.get(l, at);
            case OfByte l -> index ? s.getAtIndex(l, at) : s.get(l, at);
            case OfChar l -> (int) (index ? s.getAtIndex(l, at) : s.get(l, at));
            case OfShort l -> index ? s.getAtIndex(l, at) : s.get(l, at);
            case OfInt l -> index ? s.getAtIndex(l, at) : s.get(l, at);
            case OfLong l -> index ? s.getAtIndex(l, at) : s.get(l, at);
            case OfFloat l -> index ? s.getAtIndex(l, at) : s.get(l, at);
            case OfDouble l -> index ? s.getAtIndex(l, at) : s.get(l, at);
            case AddressLayout l -> index ? s.getAtIndex(l, at) : s.get(l, at);
        };
    }

    static void set(MemorySegment s, ValueLayout layout, long at, boolean index) {
        switch (layout) {
            case OfBoolean l -> { if (index) s.setAtIndex(l, at, true); else s.set(l, at, true); }
            case OfByte l -> { if (index) s.setAtIndex(l, at, (byte) -3); else s.set(l, at, (byte) -3); }
            case OfChar l -> { if (index) s.setAtIndex(l, at, '\u1234'); else s.set(l, at, '\u1234'); }
            case OfShort l -> { if (index) s.setAtIndex(l, at, (short) 0x5678); else s.set(l, at, (short) 0x5678); }
            case OfInt l -> { if (index) s.setAtIndex(l, at, 0x11223344); else s.set(l, at, 0x11223344); }
            case OfLong l -> {
                if (index) s.setAtIndex(l, at, 0x1122334455667788L); else s.set(l, at, 0x1122334455667788L);
            }
            case OfFloat l -> { if (index) s.setAtIndex(l, at, 1.25f); else s.set(l, at, 1.25f); }
            case OfDouble l -> { if (index) s.setAtIndex(l, at, 6.5); else s.set(l, at, 6.5); }
            case AddressLayout l -> {
                var value = MemorySegment.ofAddress(0x0807060504030201L);
                if (index) s.setAtIndex(l, at, value); else s.set(l, at, value);
            }
        }
    }

    static void accessors() {
        ByteOrder other = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN
                ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN;
        for (var kind : KINDS) {
            for (var name : NAMES) {
                for (boolean unaligned : new boolean[] {false, true}) {
                    for (boolean swapped : new boolean[] {false, true}) {
                        ValueLayout layout = layout(name);
                        if (unaligned) layout = layout.withByteAlignment(1);
                        if (swapped) layout = layout.withOrder(other);
                        var id = kind + " " + name + (unaligned ? " unaligned" : "") + (swapped ? " swapped" : "");
                        walk(id, kind, layout);
                    }
                }
            }
        }
    }

    static void walk(String id, String kind, ValueLayout layout) {
        Object a = array(kind);
        var s = over(a);
        long size = layout.byteSize();
        long last = s.byteSize() - size;
        var chosen = layout;
        for (long at : new long[] {0, 1, 2, 4, last - 1, last, last + 1, -1}) {
            t(id + " get " + at, () -> get(s, chosen, at, false));
            v(id + " set " + at, () -> set(s, chosen, at, false));
        }
        long count = s.byteSize() / size;
        for (long i : new long[] {0, 1, count - 1, count, -1}) {
            t(id + " getAtIndex " + i, () -> get(s, chosen, i, true));
            v(id + " setAtIndex " + i, () -> set(s, chosen, i, true));
        }
        System.out.println(id + " after " + text(a));
        var sliced = s.asSlice(1, s.byteSize() - 2);
        t(id + " slice get 1", () -> get(sliced, chosen, 1, false));
        v(id + " slice set 3", () -> set(sliced, chosen, 3, false));
        var fixed = s.asReadOnly();
        t(id + " read-only get 0", () -> get(fixed, chosen, 0, false));
        v(id + " read-only set 0", () -> set(fixed, chosen, 0, false));
        System.out.println(id + " after slice " + text(a));
    }

    static void views(String kind) {
        Object a = array(kind);
        var s = over(a);
        t(kind + " text", () -> s);
        t(kind + " slice text", () -> s.asSlice(3, 2));
        t(kind + " read-only text", () -> s.asReadOnly().asSlice(1));
        t(kind + " size", () -> s.byteSize() + " " + s.address() + " " + s.asSlice(5).address() + " "
                + s.asSlice(2).asSlice(3).address());
        t(kind + " kind", () -> s.isNative() + " " + s.isReadOnly() + " " + s.asReadOnly().isReadOnly() + " "
                + s.isMapped() + " " + s.isAccessibleBy(Thread.currentThread()) + " " + s.isAccessibleBy(new Thread()));
        t(kind + " heapBase", () -> (s.heapBase().orElseThrow() == a) + " " + (s.asSlice(2).heapBase().get() == a)
                + " " + s.asReadOnly().heapBase());
        var line = new StringBuilder();
        for (long off = 0; off <= 8; off++) {
            line.append(s.asSlice(off).maxByteAlignment()).append(' ');
        }
        System.out.println(kind + " maxByteAlignment " + line);
        for (long align : new long[] {1, 2, 4, 8, 16, 3, 0, -2}) {
            for (long off : new long[] {0, 2, 4, 8}) {
                t(kind + " asSlice " + off + " aligned " + align, () -> s.asSlice(off, 4, align).byteSize());
            }
        }
        t(kind + " asSlice layout", () -> s.asSlice(0, JAVA_LONG).byteSize());
        t(kind + " asSlice long layout", () -> s.asSlice(8, MemoryLayout.sequenceLayout(2, JAVA_INT)).byteSize());
        t(kind + " asSlice oob", () -> s.asSlice(25));
        t(kind + " asSlice oob size", () -> s.asSlice(20, 8));
        var scope = s.scope();
        t(kind + " scope", () -> scope.isAlive() + " " + scope.equals(scope) + " " + scope.equals(over(a).scope())
                + " " + scope.equals(s.asSlice(2).asReadOnly().scope()) + " " + scope.equals(over(array(kind)).scope())
                + " " + scope.equals(Arena.global().scope()) + " " + Arena.global().scope().equals(scope)
                + " " + (scope.hashCode() == over(a).scope().hashCode()));
        t(kind + " equals", () -> s.equals(over(a)) + " " + s.equals(over(array(kind))) + " " + s.equals(s.asSlice(0, 2))
                + " " + s.equals(s.asSlice(2)) + " " + s.asSlice(2).equals(over(a).asSlice(2)) + " "
                + s.equals(s.asReadOnly()) + " " + s.equals(MemorySegment.NULL) + " " + MemorySegment.NULL.equals(s)
                + " " + s.equals(MemorySegment.ofAddress(0)) + " " + s.equals(a));
        t(kind + " hashCode", () -> (s.hashCode() == over(a).hashCode()) + " "
                + (s.asSlice(4).hashCode() == over(a).asSlice(4).hashCode()) + " " + (s.hashCode() == s.asSlice(1).hashCode()));
        t(kind + " reinterpret", () -> s.reinterpret(4));
        t(kind + " reinterpret negative", () -> s.reinterpret(-4));
        try (var arena = Arena.ofConfined()) {
            var shut = Arena.ofConfined();
            shut.close();
            t(kind + " reinterpret arena", () -> s.reinterpret(arena, null));
            t(kind + " reinterpret both", () -> s.reinterpret(3, arena, null));
            t(kind + " reinterpret negative both", () -> s.reinterpret(-3, arena, null));
            t(kind + " reinterpret shut", () -> s.reinterpret(shut, null));
            t(kind + " reinterpret shut both", () -> s.reinterpret(2, shut, null));
        }
        v(kind + " force", s::force);
        v(kind + " load", s::load);
        v(kind + " unload", s::unload);
        t(kind + " isLoaded", s::isLoaded);
        System.out.println(kind + " fill " + (s.asSlice(1, 7).fill((byte) 0x41) == null));
        System.out.println(kind + " filled " + text(a));
        v(kind + " fill read-only", () -> s.asReadOnly().fill((byte) 1));
        v(kind + " fill nothing", () -> s.asSlice(3, 0).fill((byte) 1));
        System.out.println(kind + " still " + text(a));
    }

    static void overlaps() {
        var bytes = new byte[10];
        var s = MemorySegment.ofArray(bytes);
        var other = MemorySegment.ofArray(new byte[10]);
        try (var arena = Arena.ofConfined()) {
            var n = arena.allocate(10);
            // Every pair where the other segment does not start later and end earlier: there the
            // two halves of the answer come from the same segment.
            long[][] pairs = {{0, 10, 0, 10}, {2, 3, 0, 10}, {0, 6, 4, 6}, {4, 6, 0, 6}, {1, 4, 3, 4}, {0, 10, 8, 2},
                    {3, 3, 5, 3}, {2, 0, 0, 10}, {0, 10, 0, 0}, {0, 10, 10, 0}, {10, 0, 0, 10}, {0, 0, 0, 10},
                    {2, 3, 2, 0}, {2, 0, 2, 3}, {2, 0, 2, 0}, {5, 0, 0, 3}, {0, 3, 5, 0}, {0, 4, 4, 4}, {4, 4, 0, 4}};
            for (var p : pairs) {
                var name = Arrays.toString(p);
                t("overlap heap " + name, () -> s.asSlice(p[0], p[1]).asOverlappingSlice(s.asSlice(p[2], p[3]))
                        .map(x -> x.address() + " " + x.byteSize() + " " + x.isNative()).orElse("none"));
                t("overlap native " + name, () -> n.asSlice(p[0], p[1]).asOverlappingSlice(n.asSlice(p[2], p[3]))
                        .map(x -> (x.address() - n.address()) + " " + x.byteSize()).orElse("none"));
            }
            t("overlap other array", () -> s.asOverlappingSlice(other));
            t("overlap kinds", () -> s.asOverlappingSlice(n) + " " + n.asOverlappingSlice(s));
            t("overlap read-only", () -> s.asReadOnly().asOverlappingSlice(s).get().isReadOnly() + " "
                    + s.asOverlappingSlice(s.asReadOnly()).get().isReadOnly());
        }
        t("overlap null", () -> s.asOverlappingSlice(null));
        var gone = Arena.ofConfined();
        var dead = gone.allocate(4);
        gone.close();
        t("overlap closed", () -> dead.asOverlappingSlice(dead).isPresent());
        t("force closed", () -> { dead.force(); return 1; });
        t("isLoaded closed", dead::isLoaded);
        v("load closed", dead::load);
        v("unload closed", dead::unload);
        t("isMapped closed", dead::isMapped);
        t("native alignment", () -> MemorySegment.NULL.maxByteAlignment() + " "
                + MemorySegment.ofAddress(24).maxByteAlignment() + " " + MemorySegment.ofAddress(64).maxByteAlignment()
                + " " + MemorySegment.ofAddress(Long.MIN_VALUE).maxByteAlignment());
        t("native heapBase", () -> MemorySegment.NULL.heapBase() + " " + dead.heapBase() + " " + dead.isMapped());
    }

    static void nulls() {
        t("ofArray byte null", () -> MemorySegment.ofArray((byte[]) null));
        t("ofArray char null", () -> MemorySegment.ofArray((char[]) null));
        t("ofArray short null", () -> MemorySegment.ofArray((short[]) null));
        t("ofArray int null", () -> MemorySegment.ofArray((int[]) null));
        t("ofArray float null", () -> MemorySegment.ofArray((float[]) null));
        t("ofArray long null", () -> MemorySegment.ofArray((long[]) null));
        t("ofArray double null", () -> MemorySegment.ofArray((double[]) null));
        for (var empty : new Object[] {new byte[0], new long[0]}) {
            var s = over(empty);
            t("empty", () -> s.byteSize() + " " + s.address() + " " + s.maxByteAlignment());
            t("empty get", () -> s.get(JAVA_BYTE, 0));
            t("empty mismatch", () -> s.mismatch(over(empty)));
        }
    }

    /** Fresh segments of 16 bytes over each kind, and one of native memory, with their text. */
    static Object[] sixteen(Arena arena) {
        var a = new byte[16];
        var c = new char[8];
        var i = new int[4];
        var l = new long[2];
        for (int k = 0; k < 16; k++) a[k] = (byte) (k + 1);
        for (int k = 0; k < 8; k++) c[k] = (char) (0x2100 + k);
        for (int k = 0; k < 4; k++) i[k] = 0x31323334 + k;
        for (int k = 0; k < 2; k++) l[k] = 0x4142434445464748L + k;
        var n = arena.allocate(16, 8);
        for (int k = 0; k < 16; k++) n.set(JAVA_BYTE, k, (byte) (k + 101));
        return new Object[] {a, c, i, l, n};
    }

    static final String[] SIXTEEN = {"byte[]", "char[]", "int[]", "long[]", "native"};

    static MemorySegment segment(Object what) {
        return what instanceof MemorySegment s ? s : over(what);
    }

    static String bytes(Object what) {
        return Arrays.toString(segment(what).toArray(JAVA_BYTE));
    }

    static void copies() {
        ByteOrder other = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN
                ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN;
        for (int from = 0; from < SIXTEEN.length; from++) {
            for (int to = 0; to < SIXTEEN.length; to++) {
                try (var arena = Arena.ofConfined()) {
                    var all = sixteen(arena);
                    var source = segment(all[from]);
                    var target = segment(all[to]);
                    var id = "copy " + SIXTEEN[from] + " to " + SIXTEEN[to];
                    v(id, () -> MemorySegment.copy(source, 1, target, 3, 9));
                    System.out.println(id + " " + bytes(all[to]));
                    v(id + " copyFrom", () -> target.asSlice(2).copyFrom(source.asSlice(8, 5)));
                    System.out.println(id + " " + bytes(all[to]));
                    for (var layout : new ValueLayout[] {JAVA_BYTE, JAVA_SHORT, JAVA_CHAR, JAVA_INT, JAVA_LONG,
                            JAVA_INT_UNALIGNED, JAVA_SHORT.withOrder(other), JAVA_LONG_UNALIGNED.withOrder(other)}) {
                        var el = id + " elements " + layout.byteSize() + " " + layout.byteAlignment()
                                + " " + (layout.order() == other);
                        v(el, () -> MemorySegment.copy(source, layout, 0, target, layout.withOrder(ByteOrder.nativeOrder()),
                                8, 8 / layout.byteSize()));
                        System.out.println(el + " " + bytes(all[to]));
                    }
                    t(id + " mismatch", () -> source.mismatch(target));
                    t(id + " mismatch ranges", () -> MemorySegment.mismatch(source, 3, 9, target, 2, 11));
                    t(id + " mismatch whole", () -> {
                        target.copyFrom(source);
                        return source.mismatch(target) + " " + source.asSlice(2).mismatch(target.asSlice(2, 4));
                    });
                } catch (RuntimeException e) {
                    System.out.println("copy " + e);
                }
            }
        }
    }

    /** Copies where the two ranges are in one array, both ways around. */
    static void overlappingCopies() {
        ByteOrder other = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN
                ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN;
        for (var kind : KINDS) {
            for (long[] p : new long[][] {{0, 8}, {8, 0}, {0, 16}, {4, 4}}) {
                var a = array(kind);
                var s = over(a);
                var id = "overlapping " + kind + " " + p[0] + " to " + p[1];
                v(id, () -> MemorySegment.copy(s, p[0], over(a), p[1], 8));
                System.out.println(id + " " + text(a));
                v(id + " swapped", () -> MemorySegment.copy(s, JAVA_SHORT_UNALIGNED, p[0], s,
                        JAVA_SHORT_UNALIGNED.withOrder(other), p[1], 4));
                System.out.println(id + " " + text(a));
                v(id + " copyFrom", () -> s.asSlice(p[1], 8).copyFrom(s.asSlice(p[0], 8)));
                System.out.println(id + " " + text(a));
                t(id + " mismatch", () -> MemorySegment.mismatch(s, p[0], p[0] + 8, s, p[1], p[1] + 8));
            }
        }
        var ints = new int[] {1, 2, 3, 4, 5, 6};
        var s = MemorySegment.ofArray(ints);
        v("array to itself", () -> MemorySegment.copy(ints, 0, s, JAVA_INT, 4, 5));
        System.out.println(Arrays.toString(ints));
        v("itself to array", () -> MemorySegment.copy(s, JAVA_INT, 0, ints, 2, 4));
        System.out.println(Arrays.toString(ints));
        v("itself to array swapped", () -> MemorySegment.copy(s, JAVA_INT.withOrder(other), 4, ints, 0, 3));
        System.out.println(Arrays.toString(ints));
    }

    static void arrayCopies() {
        try (var arena = Arena.ofConfined()) {
            for (var kind : KINDS) {
                var all = sixteen(arena);
                var from = array(kind);
                var layout = layout(kind);
                for (int i = 0; i < all.length; i++) {
                    var s = segment(all[i]);
                    var id = "array " + kind + " and " + SIXTEEN[i];
                    var held = all[i];
                    v(id + " in", () -> MemorySegment.copy(from, 1, s, layout, 0, 2));
                    v(id + " in unaligned", () -> MemorySegment.copy(from, 0, s, layout.withByteAlignment(1), 3, 1));
                    System.out.println(id + " " + bytes(held));
                    var into = array(kind);
                    v(id + " out", () -> MemorySegment.copy(s, layout, 8, into, 1, 1));
                    System.out.println(id + " " + text(into));
                }
            }
        }
    }

    static void conversions() {
        for (var kind : KINDS) {
            var a = array(kind);
            var s = over(a);
            t(kind + " toArray byte", () -> Arrays.toString(s.toArray(JAVA_BYTE)));
            t(kind + " toArray short", () -> Arrays.toString(s.toArray(JAVA_SHORT)));
            t(kind + " toArray char", () -> s.toArray(JAVA_CHAR).length);
            t(kind + " toArray int", () -> Arrays.toString(s.toArray(JAVA_INT)));
            t(kind + " toArray long", () -> Arrays.toString(s.toArray(JAVA_LONG)));
            t(kind + " toArray float", () -> s.toArray(JAVA_FLOAT).length);
            t(kind + " toArray double", () -> s.toArray(JAVA_DOUBLE_UNALIGNED).length);
            t(kind + " toArray odd", () -> s.asSlice(0, 3).toArray(JAVA_INT));
            t(kind + " toArray read-only", () -> s.asReadOnly().toArray(JAVA_BYTE).length);
        }
    }

    static void strings() {
        Charset[] charsets = {StandardCharsets.UTF_8, StandardCharsets.ISO_8859_1, StandardCharsets.US_ASCII,
                StandardCharsets.UTF_16LE, StandardCharsets.UTF_16BE, StandardCharsets.UTF_32LE};
        for (var kind : KINDS) {
            for (var charset : charsets) {
                var a = array(kind);
                var s = over(a);
                var id = "string " + kind + " " + charset;
                v(id + " set", () -> s.setString(1, "h\u00e9llo", charset));
                t(id + " get", () -> s.getString(1, charset));
                v(id + " set at 0", () -> s.setString(0, "ab", charset));
                t(id + " get at 0", () -> s.getString(0, charset));
                v(id + " set long", () -> s.setString(16, "abcdefghij", charset));
                t(id + " get unterminated", () -> s.asSlice(16).getString(0, charset).length());
                t(id + " get oob", () -> s.getString(25, charset));
                v(id + " set read-only", () -> s.asReadOnly().setString(0, "x", charset));
                System.out.println(id + " " + text(a));
            }
        }
        var chars = new char[8];
        var s = MemorySegment.ofArray(chars);
        v("default charset set", () -> s.setString(0, "plain"));
        t("default charset get", () -> s.getString(0));
    }

    static void addresses() {
        var longs = new long[] {0x1000, 0x2001, 0, 0};
        var heap = MemorySegment.ofArray(longs);
        try (var arena = Arena.ofConfined()) {
            var n = arena.allocate(16, 8);
            v("store heap", () -> n.set(ADDRESS, 0, heap));
            v("store heap read-only", () -> n.asReadOnly().set(ADDRESS, 0, heap));
            v("store heap out of bounds", () -> n.set(ADDRESS, 100, heap));
            v("store heap misaligned", () -> n.set(ADDRESS, 1, heap));
            v("store heap into heap", () -> heap.set(ADDRESS, 0, heap));
            v("store heap at index", () -> n.setAtIndex(ADDRESS, 0, heap.asSlice(0, 0)));
            v("store read-only heap", () -> n.set(ADDRESS, 0, heap.asReadOnly()));
            v("store null", () -> n.set(ADDRESS, 0, null));
            v("store into heap", () -> heap.set(ADDRESS, 16, MemorySegment.ofAddress(77)));
            t("loaded from heap", () -> heap.get(ADDRESS, 0) + " " + heap.getAtIndex(ADDRESS, 2));
            t("loaded with target", () -> heap.get(ADDRESS.withTargetLayout(JAVA_INT), 0));
            t("loaded misaligned target", () -> heap.get(ADDRESS.withTargetLayout(JAVA_INT), 8));
            t("allocated from heap value", () -> arena.allocateFrom(ADDRESS, heap));
            v("copy address layouts", () -> MemorySegment.copy(heap, ADDRESS, 0, n, ADDRESS, 0, 2));
            t("copied", () -> n.getAtIndex(JAVA_LONG, 0) + " " + n.getAtIndex(JAVA_LONG, 1));
        }
        System.out.println(Arrays.toString(longs));
    }

    static final Linker LINKER = Linker.nativeLinker();

    static MethodHandle link(String name, FunctionDescriptor signature, Linker.Option... options) {
        return LINKER.downcallHandle(LINKER.defaultLookup().findOrThrow(name), signature, options);
    }

    /** What C takes of a heap segment, and what a call refuses of one. */
    static void calls() {
        var text = new byte[] {'h', 'e', 'a', 'p', 0, 0, 0, 0};
        var heap = MemorySegment.ofArray(text);
        var strlen = FunctionDescriptor.of(JAVA_LONG, ADDRESS);
        var normal = link("strlen", strlen);
        var refusing = link("strlen", strlen, Linker.Option.critical(false));
        var allowing = link("strlen", strlen, Linker.Option.critical(true));
        t("strlen normal", () -> (long) normal.invokeExact(heap));
        t("strlen critical(false)", () -> (long) refusing.invokeExact(heap));
        t("strlen critical(true)", () -> (long) allowing.invokeExact(heap));
        t("strlen slice", () -> (long) allowing.invokeExact(heap.asSlice(1)));
        t("strlen read-only", () -> (long) allowing.invokeExact(heap.asReadOnly()));

        var memset = link("memset", FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT, JAVA_LONG),
                Linker.Option.critical(true));
        var chars = new char[] {'a', 'b', 'c'};
        t("memset chars", () -> {
            MemorySegment back = (MemorySegment) memset.invokeExact(
                    MemorySegment.ofArray(chars).asSlice(2), 0x41, 2L);
            return back.isNative() + " " + Arrays.toString(chars);
        });

        // A struct of one int, which C takes by value.
        var address = MemoryLayout.structLayout(JAVA_INT);
        var ntoa = link("inet_ntoa", FunctionDescriptor.of(ADDRESS.withTargetLayout(
                MemoryLayout.sequenceLayout(16, JAVA_BYTE)), address));
        var four = MemorySegment.ofArray(new int[] {0x04030201});
        t("struct argument from heap", () -> ((MemorySegment) ntoa.invokeExact(four)).getString(0));

        var close = link("close", FunctionDescriptor.of(JAVA_INT, JAVA_INT),
                Linker.Option.captureCallState("errno"));
        var close2 = link("close", FunctionDescriptor.of(JAVA_INT, JAVA_INT),
                Linker.Option.captureCallState("errno"), Linker.Option.critical(true));
        var state = new int[64];
        t("errno into heap", () -> (int) close.invokeExact(MemorySegment.ofArray(state), -1));
        t("errno into heap, critical", () -> {
            int result = (int) close2.invokeExact(MemorySegment.ofArray(state), -1);
            return result + " " + Arrays.stream(state).anyMatch(x -> x != 0);
        });
    }

    /** Bytes 0 to 23 of an array of each kind, and of native memory on a multiple of 16. */
    static MemorySegment placed(String kind, Arena arena) {
        return kind.equals("native") ? arena.allocate(24, 16) : over(array(kind));
    }

    /** One letter for each offset from 0 to 16, then the first refusal in full. */
    static void offsets(String id, java.util.function.LongFunction<Object> access) {
        var line = new StringBuilder();
        String first = null;
        for (long at = 0; at <= 16; at++) {
            try {
                access.apply(at);
                line.append('y');
            } catch (RuntimeException e) {
                line.append(e instanceof IllegalArgumentException ? 'a'
                        : e instanceof IndexOutOfBoundsException ? 'b' : '?');
                if (first == null) first = e.getClass().getName() + ": " + mask(e.getMessage());
            }
        }
        System.out.println(id + " " + line + (first == null ? "" : " " + first));
    }

    /** Each alignment at each offset, in every call that asks whether a place is aligned. */
    static void alignments() {
        for (var kind : new String[] {"byte", "char", "short", "int", "float", "long", "double", "native"}) {
            for (long align : new long[] {1, 2, 4, 8, 16}) {
                try (var arena = Arena.ofConfined()) {
                    var s = placed(kind, arena);
                    var id = "aligned " + kind + " " + align;
                    for (var name : NAMES) {
                        var layout = (ValueLayout) layout(name).withByteAlignment(align);
                        offsets(id + " get " + name, at -> get(s, layout, at, false));
                        offsets(id + " set " + name, at -> { set(s, layout, at, false); return null; });
                        offsets(id + " slice get " + name, at -> get(s.asSlice(1).asReadOnly(), layout, at, false));
                        long size = layout.byteSize();
                        // Here the offset is an index, and a layout coarser than its size is refused first.
                        offsets(id + " getAtIndex " + name, i -> get(s.asSlice(2), layout, i, true));
                        offsets(id + " setAtIndex " + name, i -> { set(s.asSlice(4), layout, i, true); return null; });
                        if (align <= size && (name.equals("boolean") || name.equals("address"))) {
                            var to = placed("long", arena);
                            offsets(id + " copy from " + name, at -> {
                                MemorySegment.copy(s, layout, at, to, layout.withByteAlignment(1), 0, 1);
                                return null;
                            });
                            offsets(id + " copy to " + name, at -> {
                                MemorySegment.copy(to, layout.withByteAlignment(1), 0, s, layout, at, 1);
                                return null;
                            });
                        }
                        if (align <= size && !name.equals("boolean") && !name.equals("address")) {
                            var to = placed("long", arena);
                            offsets(id + " copy from " + name, at -> {
                                MemorySegment.copy(s, layout, at, to, layout.withByteAlignment(1), 0, 1);
                                return null;
                            });
                            offsets(id + " copy to " + name, at -> {
                                MemorySegment.copy(to, layout.withByteAlignment(1), 0, s, layout, at, 1);
                                return null;
                            });
                            var into = array(name);
                            offsets(id + " copy out " + name, at -> {
                                MemorySegment.copy(s, layout, at, into, 0, 1);
                                return null;
                            });
                            offsets(id + " copy in " + name, at -> {
                                MemorySegment.copy(into, 0, s, layout, at, 1);
                                return null;
                            });
                            offsets(id + " toArray " + name, at -> toArray(s.asSlice(at, size), layout));
                        }
                    }
                    offsets(id + " asSlice", at -> s.asSlice(at, 4, align));
                    offsets(id + " asSlice nothing", at -> s.asSlice(at, 0, align));
                    offsets(id + " asSlice layout", at -> s.asSlice(at, JAVA_BYTE.withByteAlignment(align)));
                    offsets(id + " maxByteAlignment", at -> {
                        if (s.asSlice(at).maxByteAlignment() < align) throw new IllegalArgumentException("less");
                        return null;
                    });
                }
            }
        }
    }

    static Object toArray(MemorySegment s, ValueLayout layout) {
        return switch (layout) {
            case OfByte l -> s.toArray(l);
            case OfChar l -> s.toArray(l);
            case OfShort l -> s.toArray(l);
            case OfInt l -> s.toArray(l);
            case OfLong l -> s.toArray(l);
            case OfFloat l -> s.toArray(l);
            case OfDouble l -> s.toArray(l);
            default -> throw new AssertionError();
        };
    }

    /** C's state needs a multiple of 4, which only some arrays can give. */
    static void capturedStates() {
        var handle = link("strlen", FunctionDescriptor.of(JAVA_LONG, ADDRESS),
                Linker.Option.captureCallState("errno"), Linker.Option.critical(true));
        var text = MemorySegment.ofArray(new byte[] {'a', 0});
        for (var kind : KINDS) {
            var state = over(array(kind));
            for (long at = 0; at <= 8; at++) {
                var from = state.asSlice(at);
                t("state " + kind + " " + at, () -> (long) handle.invokeExact(from, text));
            }
        }
    }

    /** One call that breaks two or more rules, so that the answer shows which is checked first. */
    static void broken(String id, MemorySegment s, MemorySegment other) {
        var odd = JAVA_INT.withByteAlignment(8);
        // The range, the power of two and the alignment.
        for (long[] p : new long[][] {{25, 4, 3}, {-1, 4, 3}, {0, -1, 3}, {0, 25, 3}, {1, 40, 8}, {1, -1, 8},
                {25, 4, 8}, {-1, 4, 8}, {21, 4, 16}, {25, 0, 0}, {1, 4, 3}}) {
            t(id + " asSlice " + Arrays.toString(p), () -> s.asSlice(p[0], p[1], p[2]));
        }
        for (long at : new long[] {-1, 21, 23, 25, Long.MIN_VALUE + 1, Long.MAX_VALUE}) {
            t(id + " asSlice layout " + at, () -> s.asSlice(at, JAVA_INT));
            t(id + " asSlice coarse layout " + at, () -> s.asSlice(at, odd));
            for (var layout : new ValueLayout[] {JAVA_INT, odd, JAVA_LONG, ADDRESS}) {
                var name = id + " " + layout + " " + at;
                t(name + " get", () -> get(s, layout, at, false));
                v(name + " set", () -> set(s, layout, at, false));
                v(name + " set read-only", () -> set(s.asReadOnly(), layout, at, false));
                t(name + " getAtIndex", () -> get(s, layout, at, true));
                v(name + " setAtIndex", () -> set(s, layout, at, true));
                v(name + " setAtIndex read-only", () -> set(s.asReadOnly(), layout, at, true));
            }
        }
        // An index inside and outside a slice that starts on an odd place.
        for (long i : new long[] {-1, 0, 6}) {
            t(id + " odd slice getAtIndex " + i, () -> get(s.asSlice(1), JAVA_INT, i, true));
            v(id + " odd slice setAtIndex " + i, () -> set(s.asSlice(1), JAVA_INT, i, true));
            v(id + " odd read-only slice setAtIndex " + i, () -> set(s.asSlice(1).asReadOnly(), JAVA_INT, i, true));
        }
        var array = new int[2];
        for (long at : new long[] {-1, 1, 23, 25}) {
            for (var layout : new ValueLayout.OfInt[] {JAVA_INT, JAVA_INT.withByteAlignment(8)}) {
                var name = id + " " + layout + " copy " + at;
                v(name + " from", () -> MemorySegment.copy(s, layout, at, other, JAVA_INT_UNALIGNED, 0, 1));
                v(name + " to", () -> MemorySegment.copy(other, JAVA_INT_UNALIGNED, 0, s, layout, at, 1));
                v(name + " to read-only",
                        () -> MemorySegment.copy(other, JAVA_INT_UNALIGNED, 0, s.asReadOnly(), layout, at, 1));
                v(name + " both", () -> MemorySegment.copy(s, layout, at, s.asReadOnly(), layout, at, 1));
                v(name + " from, other outside",
                        () -> MemorySegment.copy(s, layout, at, other, JAVA_INT_UNALIGNED, 100, 1));
                v(name + " to, other outside",
                        () -> MemorySegment.copy(other, JAVA_INT_UNALIGNED, 100, s, layout, at, 1));
                v(name + " out", () -> MemorySegment.copy(s, layout, at, array, 0, 1));
                v(name + " out past the array", () -> MemorySegment.copy(s, layout, at, array, 2, 1));
                v(name + " in", () -> MemorySegment.copy(array, 0, s, layout, at, 1));
                v(name + " in past the array", () -> MemorySegment.copy(array, 2, s, layout, at, 1));
                v(name + " in read-only", () -> MemorySegment.copy(array, 0, s.asReadOnly(), layout, at, 1));
            }
        }
        t(id + " toArray odd size and place", () -> s.asSlice(1, 7).toArray(JAVA_INT));
    }

    static void twoRules() {
        try (var arena = Arena.ofConfined()) {
            var other = arena.allocate(24, 16);
            for (var kind : new String[] {"byte", "short", "int", "long", "native"}) {
                broken("two " + kind, placed(kind, arena), other);
            }
        }
        var handle = link("strlen", FunctionDescriptor.of(JAVA_LONG, ADDRESS),
                Linker.Option.captureCallState("errno"), Linker.Option.critical(true));
        var text = MemorySegment.ofArray(new byte[] {'a', 0});
        for (var kind : new String[] {"byte", "int"}) {
            var state = over(array(kind));
            t("two state " + kind, () -> (long) handle.invokeExact(state.asSlice(1, 2), text));
            t("two state read-only " + kind, () -> (long) handle.invokeExact(state.asSlice(1).asReadOnly(), text));
        }
    }

    public static void main(String[] args) {
        alignments();
        twoRules();
        capturedStates();
        accessors();
        for (var kind : KINDS) {
            views(kind);
        }
        overlaps();
        nulls();
        copies();
        overlappingCopies();
        arrayCopies();
        conversions();
        strings();
        addresses();
        calls();
    }
}
