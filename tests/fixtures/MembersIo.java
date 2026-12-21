import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.CharArrayWriter;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.FilterWriter;
import java.io.Flushable;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/** Members of java.io, and the String constructor that decodes part of an array, called by their own type. */
public class MembersIo {
    interface Action {
        Object run() throws Exception;
    }

    static void show(String label, Action action) {
        try {
            System.out.println(label + ": " + action.run());
        } catch (NullPointerException e) {
            System.out.println(label + ": NullPointerException");
        } catch (Exception e) {
            System.out.println(label + ": " + e);
        }
    }

    /** A filter that says what reaches it. */
    static class Told extends FilterInputStream {
        Told(InputStream in) {
            super(in);
        }

        InputStream inner() {
            return in;
        }

        @Override
        public int read() throws IOException {
            System.out.println("  read()");
            return super.read();
        }
    }

    /** A stream that says what reaches it and can refuse to close. */
    static class Source extends ByteArrayInputStream {
        final boolean refuses;
        int closes;

        Source(boolean refuses, int... bytes) {
            super(bytesOf(bytes));
            this.refuses = refuses;
        }

        @Override
        public int read(byte[] b, int off, int len) {
            System.out.println("  read(" + b.length + ", " + off + ", " + len + ")");
            return super.read(b, off, len);
        }

        @Override
        public void close() throws IOException {
            closes++;
            if (refuses) {
                throw new IOException("refused");
            }
        }
    }

    static class Tail extends FilterWriter {
        Tail(Writer out) {
            super(out);
        }

        Writer inner() {
            return out;
        }

        void redirect(Writer other) {
            out = other;
        }
    }

    /** A writer with only the methods a subclass must have. */
    static class Plain extends Writer {
        final StringBuilder log = new StringBuilder();

        @Override
        public void write(char[] cbuf, int off, int len) throws IOException {
            log.append('[').append(cbuf, off, len).append(']');
        }

        @Override
        public void flush() {
            log.append('F');
        }

        @Override
        public void close() {
            log.append('C');
        }
    }

    static byte[] bytesOf(int... values) {
        byte[] bytes = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            bytes[i] = (byte) values[i];
        }
        return bytes;
    }

    static void dataInput() throws IOException {
        DataInput in = new DataInputStream(new ByteArrayInputStream(bytesOf(0, 1, 127, 128, 255)));
        for (int i = 0; i < 5; i++) {
            show("readUnsignedByte", in::readUnsignedByte);
        }
        show("readUnsignedByte at the end", in::readUnsignedByte);
        show("the same exception", () -> {
            try {
                return in.readUnsignedByte();
            } catch (EOFException e) {
                return e.getMessage();
            }
        });
    }

    static void dataOutput() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream stream = new DataOutputStream(bytes);
        DataOutput out = stream;
        for (int value : new int[] {0, 1, 255, 256, -1, 0x12345678, Integer.MIN_VALUE}) {
            out.write(value);
        }
        Flushable flushable = stream;
        flushable.flush();
        System.out.println("DataOutput.write: " + java.util.Arrays.toString(bytes.toByteArray()) + " size " + stream.size());
    }

    static void exceptions() {
        IOException plain = new IOException();
        System.out.println(plain + " " + plain.getMessage() + " " + plain.getCause());
        IOException caused = new IOException(new IllegalStateException("inner"));
        System.out.println(caused + " | " + caused.getMessage() + " | " + caused.getCause());
        IOException uncaused = new IOException((Throwable) null);
        System.out.println(uncaused + " | " + uncaused.getMessage() + " | " + uncaused.getCause());
        show("initCause after a null cause", () -> uncaused.initCause(new Error("late")));
        show("initCause after none", () -> plain.initCause(new Error("late")).getCause());
    }

    static void filterInput() throws IOException {
        Source source = new Source(false, 1, 2, 3, 4, 5);
        FilterInputStream filter = new Told(source);
        byte[] buffer = new byte[6];
        System.out.println("read " + filter.read(buffer, 1, 3) + " " + java.util.Arrays.toString(buffer));
        System.out.println("read none " + filter.read(buffer, 6, 0));
        show("read past the end", () -> filter.read(buffer, 4, 3));
        show("read from below", () -> filter.read(buffer, -1, 3));
        show("read into null", () -> filter.read(null, 0, 1));
        System.out.println("read " + filter.read(buffer, 0, 6) + " " + java.util.Arrays.toString(buffer));
        System.out.println("read " + filter.read(buffer, 0, 6));
        filter.close();
        filter.close();
        System.out.println("closes " + source.closes + " " + (((Told) filter).inner() == source));
        Source refusing = new Source(true, 1);
        FilterInputStream refused = new Told(refusing);
        show("close", () -> {
            refused.close();
            return "closed";
        });
        System.out.println("closes " + refusing.closes);
        FilterInputStream empty = new Told(null);
        show("close of nothing", () -> {
            empty.close();
            return "closed";
        });
    }

    static void writers() throws IOException {
        Plain plain = new Plain();
        Writer writer = plain;
        char[] text = "abcdef".toCharArray();
        writer.write(text, 1, 3);
        writer.write(text, 6, 0);
        writer.write(text);
        writer.write('x');
        writer.write(0x1F600);
        writer.write("string", 2, 3);
        writer.append("sequence", 1, 4).append('c').append(null);
        Flushable flushable = writer;
        flushable.flush();
        writer.close();
        System.out.println(plain.log.toString().replace((char) 0xF600, '?'));

        for (Writer each : new Writer[] {new StringWriter(), new CharArrayWriter()}) {
            each.write(text, 2, 2);
            each.write(text, 0, 0);
            String name = each.getClass().getSimpleName();
            show(name + " past the end", () -> {
                each.write(text, 5, 2);
                return "wrote";
            });
            show(name + " from below", () -> {
                each.write(text, -1, 2);
                return "wrote";
            });
            show(name + " less than none", () -> {
                each.write(text, 2, -1);
                return "wrote";
            });
            show(name + " overflowing", () -> {
                each.write(text, 2, Integer.MAX_VALUE);
                return "wrote";
            });
            System.out.println(name + " " + each);
        }

        StringWriter first = new StringWriter();
        StringWriter second = new StringWriter();
        Tail tail = new Tail(first);
        tail.write("one");
        System.out.println(tail.inner() == first);
        tail.redirect(second);
        tail.write("two");
        tail.write(text, 4, 2);
        System.out.println(first + " " + second);
        show("a filter over nothing", () -> new Tail(null));
    }

    static void strings() {
        byte[] bytes = "xxgr\u00fc\u00df \u20ac \ud83d\ude00yy".getBytes(StandardCharsets.UTF_8);
        int end = bytes.length - 2;
        System.out.println(ascii(new String(bytes, 2, end - 2, StandardCharsets.UTF_8)));
        System.out.println(ascii(new String(bytes, 5, 4, StandardCharsets.UTF_8)));
        System.out.println(ascii(new String(bytes, 4, 3, StandardCharsets.ISO_8859_1)));
        System.out.println(ascii(new String(bytes, 4, 3, StandardCharsets.US_ASCII)));
        System.out.println(ascii(new String(bytesOf(0, 65, 0x20, 0xAC, 0xD8), 0, 5, StandardCharsets.UTF_16BE)));
        System.out.println(ascii(new String(bytesOf(0xFE, 0xFF, 0, 66, 0xD8, 0x3D, 0xDE, 0), 0, 8, StandardCharsets.UTF_16)));
        System.out.println(new String(bytes, bytes.length, 0, StandardCharsets.UTF_8).isEmpty());
        show("a string past the end", () -> new String(bytes, 10, bytes.length, StandardCharsets.UTF_8));
        show("a string from below", () -> new String(bytes, -1, 2, StandardCharsets.UTF_8));
        show("a string of less than none", () -> new String(bytes, 1, -2, StandardCharsets.UTF_8));
        show("a string in no charset", () -> new String(bytes, 0, 1, (Charset) null).length());
    }

    static String ascii(String text) {
        StringBuilder out = new StringBuilder();
        for (char c : text.toCharArray()) {
            out.append(c < 0x7F ? String.valueOf(c) : String.format("\\u%04x", (int) c));
        }
        return out.toString();
    }

    public static void main(String[] args) throws IOException {
        dataInput();
        dataOutput();
        exceptions();
        filterInput();
        writers();
        strings();
    }
}
