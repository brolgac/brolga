import java.nio.*;
import java.util.Arrays;

/** Heap buffers: cursors, bulk transfers, byte order, views, slices, read-only, comparison. */
public class NioBuffers {
    interface Step {
        Object run() throws Exception;
    }

    static void show(String label, Step step) {
        try {
            Object result = step.run();
            if (result instanceof byte[] b) {
                result = Arrays.toString(b);
            } else if (result instanceof int[] i) {
                result = Arrays.toString(i);
            } else if (result instanceof char[] c) {
                result = Arrays.toString(c);
            }
            System.out.println(label + ": " + result);
        } catch (Exception e) {
            System.out.println(label + ": " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    static String state(Buffer b) {
        String kind = b instanceof ByteBuffer ? "ByteBuffer" : b instanceof CharBuffer ? "CharBuffer" : b instanceof ShortBuffer ? "ShortBuffer"
                : b instanceof IntBuffer ? "IntBuffer" : b instanceof LongBuffer ? "LongBuffer" : b instanceof FloatBuffer ? "FloatBuffer" : "DoubleBuffer";
        return kind + "[" + b.position() + "/" + b.limit() + "/" + b.capacity() + "]";
    }

    public static void main(String[] args) {
        cursors();
        bytes();
        order();
        views();
        slices();
        readOnly();
        compare();
        chars();
        typed();
        printedNames();
        charAtFromPosition();
        viewsOfViews();
    }

    /** Slices and copies of wide views start at the right byte and keep the byte order. */
    static void viewsOfViews() {
        for (ByteOrder o : new ByteOrder[] {ByteOrder.BIG_ENDIAN, ByteOrder.LITTLE_ENDIAN}) {
            show("view orders " + o, () -> {
                ByteBuffer b = ByteBuffer.allocate(16).order(o);
                CharBuffer c = b.asCharBuffer();
                return c.order() + " " + c.slice().order() + " " + c.duplicate().order() + " " + c.asReadOnlyBuffer().order()
                        + " " + b.asShortBuffer().order() + " " + b.asDoubleBuffer().order();
            });
            show("double slices " + o, () -> {
                ByteBuffer b = ByteBuffer.allocate(48).order(o);
                b.position(8);
                DoubleBuffer d = b.asDoubleBuffer();
                for (int i = 0; i < d.capacity(); i++) {
                    d.put(i, i + 0.5);
                }
                d.position(1);
                DoubleBuffer s = d.slice();
                DoubleBuffer s2 = s.slice(1, 2);
                DoubleBuffer r = s2.asReadOnlyBuffer();
                r.position(1);
                s2.put(1, 9.0);
                return s.get(0) + " " + s2.get(0) + " " + r.slice().get(0) + " " + s.duplicate().get(2) + " " + d.get(3)
                        + " " + b.getDouble(32);
            });
        }
    }

    static void cursors() {
        ByteBuffer b = ByteBuffer.allocate(10);
        show("allocate", () -> b + " " + b.hasArray() + " " + b.arrayOffset() + " " + b.isDirect() + " " + b.isReadOnly() + " " + b.order());
        show("position", () -> b.position(4) + " " + b.remaining() + " " + b.hasRemaining());
        show("limit", () -> b.limit(6) + " " + b.position(5).limit(3));
        show("position past limit", () -> b.position(4));
        show("position negative", () -> b.position(-1));
        show("limit past capacity", () -> b.limit(11));
        show("limit negative", () -> b.limit(-1));
        show("mark reset", () -> {
            b.clear().position(2).mark();
            b.position(5);
            return b.reset();
        });
        show("mark dropped by position", () -> {
            b.position(5).mark();
            b.position(3);
            return b.reset();
        });
        show("mark dropped by limit", () -> {
            b.clear().position(5).mark();
            b.limit(4);
            return b.reset();
        });
        show("mark kept by limit", () -> {
            b.clear().position(2).mark();
            b.limit(4).position(3);
            return b.reset();
        });
        show("flip", () -> {
            b.clear().position(7).mark();
            b.flip();
            return b + " " + b.position(1);
        });
        show("flip drops mark", () -> b.reset());
        show("rewind", () -> {
            b.clear().position(4).mark();
            b.limit(8).rewind();
            return b.toString();
        });
        show("rewind drops mark", () -> b.reset());
        show("never marked", () -> ByteBuffer.allocate(2).reset());
        show("allocate negative", () -> ByteBuffer.allocate(-1));
        show("wrap", () -> {
            ByteBuffer w = ByteBuffer.wrap(new byte[] { 1, 2, 3, 4, 5 }, 1, 3);
            return w + " " + w.arrayOffset() + " " + w.get() + " " + w.array().length;
        });
        show("wrap bad", () -> ByteBuffer.wrap(new byte[4], 3, 2));
    }

    static void bytes() {
        ByteBuffer b = ByteBuffer.allocate(8);
        show("put get", () -> {
            b.put((byte) 1).put((byte) 2).put(5, (byte) 9);
            return b + " " + b.get(5) + " " + b.get(0) + " " + b.flip() + " " + b.get() + " " + b.get();
        });
        show("underflow", () -> b.get());
        show("get index", () -> b.get(8));
        show("get negative", () -> b.get(-1));
        show("put overflow", () -> {
            b.clear().position(8);
            return b.put((byte) 1);
        });
        show("put index", () -> b.put(8, (byte) 1));
        show("bulk put", () -> {
            b.clear();
            b.put(new byte[] { 10, 20, 30, 40, 50 }, 1, 3);
            return b + " " + Arrays.toString(b.array());
        });
        show("bulk put overflow", () -> {
            b.position(6);
            return b.put(new byte[3]);
        });
        show("bulk put bounds", () -> b.put(new byte[3], 2, 2));
        show("bulk get", () -> {
            byte[] out = new byte[4];
            b.clear();
            b.get(out, 1, 3);
            return Arrays.toString(out) + " " + b;
        });
        show("bulk get underflow", () -> {
            b.position(6);
            return b.get(new byte[3]);
        });
        show("absolute bulk", () -> {
            byte[] out = new byte[3];
            b.clear().put(4, new byte[] { 7, 8, 9 }).get(3, out);
            return Arrays.toString(out) + " " + b;
        });
        show("absolute bulk bounds", () -> b.get(6, new byte[3]));
        show("put buffer", () -> {
            ByteBuffer src = ByteBuffer.wrap(new byte[] { 1, 2, 3 });
            b.clear().position(6);
            b.put(src);
            return b + " " + src;
        });
        show("put buffer overflow", () -> {
            ByteBuffer src = ByteBuffer.wrap(new byte[] { 1, 2, 3 });
            b.position(7);
            return b.put(src) + " " + src;
        });
        show("put self", () -> b.put(b));
        show("put absolute buffer", () -> {
            ByteBuffer src = ByteBuffer.wrap(new byte[] { 4, 5, 6, 7 });
            b.clear().put(1, src, 1, 2);
            return b + " " + src + " " + Arrays.toString(b.array());
        });
        show("compact", () -> {
            ByteBuffer c = ByteBuffer.wrap(new byte[] { 1, 2, 3, 4, 5, 6 });
            c.position(2).limit(5).mark();
            c.compact();
            return c + " " + Arrays.toString(c.array());
        });
        show("compact drops mark", () -> {
            ByteBuffer c = ByteBuffer.allocate(4);
            c.position(1).mark();
            c.compact();
            return c.reset();
        });
    }

    static void order() {
        ByteBuffer b = ByteBuffer.allocate(16);
        show("default order", () -> b.order() + " " + ByteOrder.BIG_ENDIAN + " " + ByteOrder.LITTLE_ENDIAN + " " + ByteOrder.nativeOrder());
        show("big", () -> {
            b.putShort((short) 0x0102).putChar('̄').putInt(0x05060708).putLong(0x090a0b0c0d0e0f10L);
            return Arrays.toString(b.array()) + " " + b;
        });
        show("big reads", () -> {
            b.flip();
            return b.getShort() + " " + (int) b.getChar() + " " + Integer.toHexString(b.getInt()) + " " + Long.toHexString(b.getLong());
        });
        show("little", () -> {
            b.clear();
            b.order(ByteOrder.LITTLE_ENDIAN).putShort((short) 0x0102).putChar('̄').putInt(0x05060708).putLong(0x090a0b0c0d0e0f10L);
            return Arrays.toString(b.array()) + " " + b.order();
        });
        show("little absolute", () -> b.getShort(0) + " " + Integer.toHexString(b.getInt(4)) + " " + Long.toHexString(b.getLong(8)) + " " + Integer.toHexString(b.getInt(1)));
        show("floats", () -> {
            b.clear();
            b.putFloat(1.5f).putDouble(-2.25).putFloat(12, Float.NaN);
            return Arrays.toString(b.array()) + " " + b.getFloat(0) + " " + b.getDouble(4) + " " + b.getFloat(12);
        });
        show("big floats", () -> {
            b.order(ByteOrder.BIG_ENDIAN).clear();
            b.putFloat(1.5f).putDouble(-2.25);
            return Arrays.toString(b.array());
        });
        show("int underflow", () -> {
            b.clear().position(14);
            return b.getInt();
        });
        show("int index", () -> b.getInt(13));
        show("long overflow", () -> {
            b.clear().position(9);
            return b.putLong(1L);
        });
        show("short index", () -> b.putShort(15, (short) 1));
        show("order kept by duplicate", () -> b.order(ByteOrder.LITTLE_ENDIAN).duplicate().order() + " " + b.slice().order() + " " + b.asReadOnlyBuffer().order());
        show("order null", () -> b.order(null).order());
    }

    static void views() {
        ByteBuffer b = ByteBuffer.allocate(20);
        for (int i = 0; i < 20; i++) {
            b.put(i, (byte) i);
        }
        show("int view", () -> {
            b.position(2);
            IntBuffer v = b.asIntBuffer();
            return state(v) + " " + v.order() + " " + Integer.toHexString(v.get(0)) + " " + v.hasArray() + " " + v.isReadOnly() + " " + v.isDirect();
        });
        show("int view little", () -> {
            b.order(ByteOrder.LITTLE_ENDIAN).position(1);
            IntBuffer v = b.asIntBuffer();
            b.order(ByteOrder.BIG_ENDIAN);
            return state(v) + " " + v.order() + " " + Integer.toHexString(v.get(0)) + " " + Integer.toHexString(v.get());
        });
        show("view writes through", () -> {
            b.clear();
            IntBuffer v = b.asIntBuffer();
            v.put(1, 0x11223344);
            b.put(0, (byte) -1);
            return Arrays.toString(Arrays.copyOf(b.array(), 8)) + " " + Integer.toHexString(v.get(0));
        });
        show("view cursors", () -> {
            b.clear();
            ShortBuffer v = b.asShortBuffer();
            v.position(3).limit(7);
            ShortBuffer s = v.slice();
            return v + " " + s + " " + s.get(0) + " " + v.duplicate() + " " + v.compact() + " " + v;
        });
        show("view array", () -> b.asLongBuffer().array());
        show("view arrayOffset", () -> b.asFloatBuffer().arrayOffset());
        show("char view", () -> {
            ByteBuffer t = ByteBuffer.wrap(new byte[] { 0, 'h', 0, 'i', 0, '!' });
            CharBuffer v = t.asCharBuffer();
            return v + " " + v.length() + " " + v.charAt(1) + " " + v.subSequence(1, 3) + " " + state(v);
        });
        show("double view", () -> {
            ByteBuffer t = ByteBuffer.allocate(16);
            DoubleBuffer v = t.asDoubleBuffer();
            v.put(2.5).put(-0.0);
            return Arrays.toString(t.array()) + " " + v.flip() + " " + v.get(1);
        });
        show("view overflow", () -> {
            IntBuffer v = ByteBuffer.allocate(8).asIntBuffer();
            v.put(1).put(2);
            return v.put(3);
        });
        show("view of read-only", () -> {
            IntBuffer v = b.asReadOnlyBuffer().asIntBuffer();
            return v.isReadOnly() + " " + v.get(0);
        });
        show("view of read-only put", () -> b.asReadOnlyBuffer().asIntBuffer().put(0, 1));
    }

    static void slices() {
        ByteBuffer b = ByteBuffer.wrap(new byte[] { 0, 1, 2, 3, 4, 5, 6, 7, 8, 9 });
        show("slice", () -> {
            b.position(3).limit(8);
            ByteBuffer s = b.slice();
            s.put(0, (byte) 33);
            return s + " " + s.arrayOffset() + " " + s.get(0) + " " + b.get(3) + " " + s.order();
        });
        show("slice index", () -> {
            ByteBuffer s = b.slice(2, 4);
            return s + " " + s.arrayOffset() + " " + s.get(0) + " " + b;
        });
        show("slice index bad", () -> b.slice(8, 3));
        show("duplicate", () -> {
            b.position(4).mark();
            ByteBuffer d = b.duplicate();
            d.position(6);
            return d + " " + d.reset() + " " + d.arrayOffset() + " " + d.order();
        });
        show("duplicate keeps order?", () -> b.order(ByteOrder.LITTLE_ENDIAN).duplicate().order() + " " + b.slice().order());
        show("slice of slice", () -> {
            b.clear();
            ByteBuffer s = b.slice(2, 6).slice(1, 3);
            return s + " " + s.arrayOffset() + " " + s.get(0);
        });
        show("alignmentOffset", () -> b.alignmentOffset(3, 1) + " " + b.slice(1, 5).alignmentOffset(0, 1));
        show("alignmentOffset unit 2", () -> b.alignmentOffset(0, 2));
        show("alignmentOffset big unit", () -> b.alignmentOffset(0, 16));
        show("alignmentOffset bad unit", () -> b.alignmentOffset(0, 3));
        show("alignmentOffset negative", () -> b.alignmentOffset(-1, 4));
        show("alignedSlice", () -> {
            b.clear().position(1).limit(9);
            return b.alignedSlice(1) + " " + b.asReadOnlyBuffer().alignedSlice(1).isReadOnly();
        });
        show("alignedSlice unit 4", () -> b.alignedSlice(4));
        show("mismatch", () -> {
            ByteBuffer x = ByteBuffer.wrap(new byte[] { 1, 2, 3, 4 });
            ByteBuffer y = ByteBuffer.wrap(new byte[] { 1, 2, 9, 4, 5 });
            return x.mismatch(y) + " " + x.mismatch(x.duplicate()) + " " + x.slice(0, 2).mismatch(y) + " " + ByteBuffer.allocate(0).mismatch(ByteBuffer.allocate(0));
        });
    }

    static void readOnly() {
        ByteBuffer b = ByteBuffer.wrap(new byte[] { 1, 2, 3, 4 });
        ByteBuffer r = b.asReadOnlyBuffer();
        show("read-only", () -> r + " " + r.isReadOnly() + " " + r.hasArray() + " " + r.get(1) + " " + r.getShort(2));
        show("read-only put", () -> r.put((byte) 1));
        show("read-only put index", () -> r.put(0, (byte) 1));
        show("read-only putInt", () -> r.putInt(0, 1));
        show("read-only array", () -> r.array());
        show("read-only arrayOffset", () -> r.arrayOffset());
        show("read-only compact", () -> r.compact());
        show("read-only bulk put", () -> r.put(new byte[0]));
        show("read-only sees writes", () -> {
            b.put(0, (byte) 42);
            return r.get(0) + " " + r.duplicate().isReadOnly() + " " + r.slice().isReadOnly() + " " + r.asReadOnlyBuffer().isReadOnly();
        });
        show("read-only char view put", () -> r.asCharBuffer().put('x'));
    }

    static void compare() {
        ByteBuffer a = ByteBuffer.wrap(new byte[] { 1, 2, 3 });
        ByteBuffer b = ByteBuffer.wrap(new byte[] { 9, 1, 2, 3 }, 1, 3);
        show("equals", () -> a.equals(b) + " " + a.equals(b.slice()) + " " + (a.hashCode() == b.hashCode()) + " " + a.compareTo(b) + " " + a.equals("x"));
        show("compare", () -> {
            ByteBuffer c = ByteBuffer.wrap(new byte[] { 1, 2, 4 });
            ByteBuffer d = ByteBuffer.wrap(new byte[] { 1, 2 });
            ByteBuffer e = ByteBuffer.wrap(new byte[] { 1, (byte) -2, 3 });
            return a.compareTo(c) + " " + c.compareTo(a) + " " + a.compareTo(d) + " " + d.compareTo(a) + " " + a.compareTo(e) + " " + a.hashCode() + " " + d.hashCode();
        });
        show("hash depends on position", () -> {
            int before = a.hashCode();
            a.position(1);
            return before + " " + a.hashCode() + " " + ByteBuffer.allocate(0).hashCode();
        });
        show("float equality", () -> {
            FloatBuffer x = FloatBuffer.wrap(new float[] { Float.NaN, 0.0f });
            FloatBuffer y = FloatBuffer.wrap(new float[] { Float.NaN, -0.0f });
            return x.equals(y) + " " + x.compareTo(y) + " " + y.compareTo(x) + " " + x.mismatch(y) + " " + (x.hashCode() == y.hashCode());
        });
        show("double equality", () -> {
            DoubleBuffer x = DoubleBuffer.wrap(new double[] { Double.NaN, 1 });
            DoubleBuffer y = DoubleBuffer.wrap(new double[] { Double.NaN, 1 });
            return x.equals(y) + " " + x.compareTo(y) + " " + x.mismatch(y) + " " + x.hashCode();
        });
        show("int hash", () -> IntBuffer.wrap(new int[] { 1, 2, 3 }).hashCode() + " " + LongBuffer.wrap(new long[] { 1L << 40, -1 }).hashCode() + " " + ShortBuffer.wrap(new short[] { -1, 7 }).hashCode()
                + " " + CharBuffer.wrap("ab").hashCode() + " " + FloatBuffer.wrap(new float[] { 1.5f }).hashCode() + " " + DoubleBuffer.wrap(new double[] { 2.5 }).hashCode());
        show("cross-order equal", () -> {
            ByteBuffer x = ByteBuffer.wrap(new byte[] { 0, 1, 0, 2 });
            ByteBuffer y = ByteBuffer.wrap(new byte[] { 1, 0, 2, 0 }).order(ByteOrder.LITTLE_ENDIAN);
            return x.asShortBuffer().equals(y.asShortBuffer()) + " " + x.asShortBuffer().compareTo(y.asShortBuffer());
        });
    }

    static void chars() {
        CharBuffer s = CharBuffer.wrap("hello world");
        show("wrap string", () -> s + " " + s.isReadOnly() + " " + s.hasArray() + " " + s.length() + " " + s.charAt(4) + " " + state(s) + " " + s.isEmpty());
        show("wrap string range", () -> {
            CharBuffer r = CharBuffer.wrap("hello world", 2, 7);
            return r + " " + state(r) + " " + r.subSequence(1, 3) + " " + state(r.subSequence(1, 3)) + " " + r.get(9);
        });
        show("string put", () -> s.put('x'));
        show("string array", () -> s.array());
        show("charAt bounds", () -> s.charAt(11));
        show("subSequence bounds", () -> s.subSequence(3, 2));
        CharBuffer c = CharBuffer.allocate(12);
        show("append", () -> {
            c.append("ab").append('c').append(null).append("wxyz", 1, 3).put("!?", 1, 2);
            return c.position() + " " + c.flip() + " " + c.length() + " " + c.remaining();
        });
        show("put string", () -> {
            c.clear();
            c.put("hello").put(new char[] { 'a', 'b' }).put(new char[] { 'x', 'y', 'z' }, 1, 1);
            return c.flip() + " " + Arrays.toString(c.array());
        });
        show("put string overflow", () -> CharBuffer.allocate(2).put("abc"));
        show("chars", () -> {
            CharBuffer w = CharBuffer.wrap("abcd");
            w.position(1);
            return Arrays.toString(w.chars().toArray());
        });
        show("getChars", () -> {
            char[] out = new char[5];
            CharBuffer w = CharBuffer.wrap("abcdef");
            w.position(1);
            w.getChars(1, 3, out, 2);
            return Arrays.toString(out) + " " + w;
        });
        show("getChars bounds", () -> {
            CharBuffer.wrap("abc").getChars(1, 4, new char[5], 0);
            return null;
        });
        show("mismatch chars", () -> CharBuffer.wrap("abcd").mismatch(CharBuffer.wrap("abxd")) + " " + CharBuffer.wrap("ab").mismatch(CharBuffer.wrap("abc")));
        show("compare chars", () -> CharBuffer.wrap("abc").compareTo(CharBuffer.wrap("abd")) + " " + CharBuffer.wrap("abc").equals(CharBuffer.wrap(new char[] { 'a', 'b', 'c' })));
        show("read", () -> {
            CharBuffer target = CharBuffer.allocate(4);
            CharBuffer src = CharBuffer.wrap("hello");
            int n = src.read(target);
            return n + " " + target.flip() + " " + src + " " + CharBuffer.wrap("").read(CharBuffer.allocate(1));
        });
        show("char order", () -> CharBuffer.allocate(1).order() + " " + CharBuffer.wrap("x").order() + " " + IntBuffer.allocate(1).order());
        show("char slice", () -> {
            CharBuffer w = CharBuffer.wrap("abcdefgh".toCharArray());
            w.position(2);
            CharBuffer sl = w.slice(1, 3);
            return sl + " " + sl.arrayOffset() + " " + w.slice() + " " + w.slice().arrayOffset() + " " + w.duplicate();
        });
        show("char compact", () -> {
            CharBuffer w = CharBuffer.wrap("abcdef".toCharArray());
            w.position(4);
            return w.compact() + " " + Arrays.toString(w.array());
        });
    }

    static void typed() {
        IntBuffer i = IntBuffer.allocate(5);
        show("int put get", () -> {
            i.put(7).put(new int[] { 1, 2, 3 }, 1, 2).put(4, 9);
            return i + " " + Arrays.toString(i.array()) + " " + i.get(1) + " " + i.flip() + " " + i.get();
        });
        show("int slice", () -> i.slice(1, 3) + " " + i.slice(1, 3).get(0) + " " + i.slice(1, 3).arrayOffset());
        show("int read-only", () -> i.asReadOnlyBuffer().put(1));
        show("int wrap", () -> {
            IntBuffer w = IntBuffer.wrap(new int[] { 5, 6, 7, 8 }, 1, 2);
            return w + " " + w.arrayOffset() + " " + w.compact() + " " + w.mismatch(IntBuffer.wrap(new int[] { 6, 7 }));
        });
        show("long", () -> {
            LongBuffer l = LongBuffer.allocate(3);
            l.put(1L).put(-2L);
            return l + " " + l.flip() + " " + l.get(1) + " " + l.duplicate() + " " + l.slice(1, 1).get(0);
        });
        show("short", () -> {
            ShortBuffer s = ShortBuffer.wrap(new short[] { 1, 2, 3 });
            return s.get(2) + " " + s.put((short) 9) + " " + Arrays.toString(s.array()) + " " + s.slice() + " " + s.asReadOnlyBuffer().isReadOnly();
        });
        show("float", () -> {
            FloatBuffer f = FloatBuffer.allocate(2);
            f.put(1.5f).put(-0.0f);
            return f + " " + f.flip().get(1) + " " + f.slice(0, 1);
        });
        show("double", () -> {
            DoubleBuffer d = DoubleBuffer.wrap(new double[] { 1, 2, 3, 4 });
            d.get(new double[2]);
            return d + " " + d.compact() + " " + Arrays.toString(d.array());
        });
        show("bulk buffer", () -> {
            IntBuffer dst = IntBuffer.allocate(4);
            dst.put(IntBuffer.wrap(new int[] { 1, 2, 3 }));
            return dst + " " + Arrays.toString(dst.array()) + " " + dst.put(IntBuffer.wrap(new int[] { 1, 2 }));
        });
    }

    static void names(String label, Buffer b) {
        System.out.println(label + " " + b + " " + b.slice() + " " + b.slice(1, 2) + " " + b.duplicate());
    }

    /** What toString prints for each kind of heap buffer and view, slices and duplicates included. */
    static void printedNames() {
        names("bytes", ByteBuffer.allocate(32));
        names("bytes wrap", ByteBuffer.wrap(new byte[16], 2, 8));
        names("bytes ro", ByteBuffer.allocate(32).asReadOnlyBuffer());
        for (ByteOrder order : new ByteOrder[] {ByteOrder.BIG_ENDIAN, ByteOrder.LITTLE_ENDIAN}) {
            ByteBuffer src = ByteBuffer.allocate(32).order(order);
            ByteBuffer ro = src.asReadOnlyBuffer().order(order);
            for (ByteBuffer from : new ByteBuffer[] {src, ro}) {
                String o = order + (from.isReadOnly() ? " ro" : "");
                names("short " + o, from.asShortBuffer());
                names("int " + o, from.asIntBuffer());
                names("long " + o, from.asLongBuffer());
                names("float " + o, from.asFloatBuffer());
                names("double " + o, from.asDoubleBuffer());
            }
            System.out.println("int " + order + " asReadOnly " + src.asIntBuffer().asReadOnlyBuffer());
            System.out.println("int " + order + " view of slice " + src.slice(4, 16).asIntBuffer());
        }
        names("heap short", ShortBuffer.allocate(4));
        names("heap int", IntBuffer.allocate(4));
        names("heap long", LongBuffer.allocate(4));
        names("heap float", FloatBuffer.allocate(4));
        names("heap double", DoubleBuffer.wrap(new double[4]));
        names("heap short ro", ShortBuffer.allocate(4).asReadOnlyBuffer());
        names("heap int ro", IntBuffer.allocate(4).asReadOnlyBuffer());
        names("heap long ro", LongBuffer.wrap(new long[4]).asReadOnlyBuffer());
        names("heap float ro", FloatBuffer.allocate(4).asReadOnlyBuffer());
        names("heap double ro", DoubleBuffer.allocate(4).asReadOnlyBuffer());
    }

    /** charAt, and what reads a CharSequence through it, counts from the position. */
    static void charAtFromPosition() {
        CharBuffer[] buffers = {
            CharBuffer.wrap("abcdef"), CharBuffer.wrap("abcdef".toCharArray()), CharBuffer.allocate(6).put("abcdef").flip(),
            ByteBuffer.allocate(12).asCharBuffer().put("abcdef").flip(),
            ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).asCharBuffer().put("abcdef").flip(),
            CharBuffer.wrap("abcdef".toCharArray()).asReadOnlyBuffer(),
            CharBuffer.wrap("xabcdef".toCharArray(), 1, 6).slice(),
            CharBuffer.wrap("xabcdefx", 1, 7),
            CharBuffer.wrap(CharBuffer.wrap("zzabcdef").position(2)),
        };
        for (int i = 0; i < buffers.length; i++) {
            CharBuffer c = buffers[i];
            c.position(1).limit(4);
            show("charAt " + i, () -> "" + c.charAt(0) + c.charAt(2) + " " + "bcd".contentEquals(c) + " "
                    + new StringBuilder().append(c) + " " + CharSequence.compare(c, "bcd") + " " + c.chars().sum()
                    + " " + c.subSequence(1, 3) + " " + c.position());
            show("charAt " + i + " past", () -> c.charAt(3));
            show("charAt " + i + " negative", () -> c.charAt(-1));
        }
        show("parseInt of a window", () -> Integer.parseInt(CharBuffer.wrap("x123x", 1, 4), 0, 3, 10));
    }
}
