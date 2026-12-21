import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Where Properties' store and XML methods differ from the JVM on purpose (decision
 * 0137): what the API documentation promises is kept, but not the shape of the JDK's buffers and
 * decoder. So no JVM output matches; the test holds brolga's output, and each case notes the
 * JVM's.
 */
public class PropertiesXmlDifferences {
    static Properties props;

    static String lock() {
        return props != null && Thread.holdsLock(props) ? "H" : "-";
    }

    static final class LogOut extends OutputStream {
        final List<String> calls = new ArrayList<>();
        void add(String s) { if (calls.isEmpty() || !calls.get(calls.size() - 1).equals(s)) calls.add(s); }
        @Override public void write(int b) { add(lock()); }
        @Override public void write(byte[] b, int o, int l) { add(lock()); }
        @Override public void flush() { add(lock() + "flush"); }
    }

    static final class LogWriter extends Writer {
        final List<String> calls = new ArrayList<>();
        void add(String s) { if (calls.isEmpty() || !calls.get(calls.size() - 1).equals(s)) calls.add(s); }
        @Override public void write(char[] c, int o, int l) { add(lock()); }
        @Override public void flush() { add(lock() + "flush"); }
        @Override public void close() { }
    }

    /** A stream that counts its closes, and throws from the given close, or from every one for 0. */
    static final class Closing extends ByteArrayInputStream {
        final int throwOn;
        int closes;
        Closing(byte[] data, int throwOn) { super(data); this.throwOn = throwOn; }
        @Override public void close() throws IOException {
            closes++;
            if (throwOn == 0 || closes == throwOn) throw new IOException("close " + closes);
        }
    }

    static final String D = "<!DOCTYPE properties SYSTEM \"http://java.sun.com/dtd/properties.dtd\">";

    static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (byte[] part : parts) o.writeBytes(part);
        return o.toByteArray();
    }

    static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    static String show(Object o) {
        StringBuilder s = new StringBuilder();
        for (char c : String.valueOf(o).toCharArray()) {
            s.append(c < 0x20 || c > 0x7e ? String.format("<%x>", (int) c) : "" + c);
        }
        return s.toString();
    }

    static void load(String label, byte[] doc, int throwOn) {
        Properties p = new Properties();
        p.put("pre", "x");
        Closing in = new Closing(doc, throwOn);
        String r;
        try {
            p.loadFromXML(in);
            r = "ok";
        } catch (Exception e) {
            r = e.getClass().getName();
            for (Throwable s : e.getSuppressed()) r += " (suppressed " + s.getMessage() + ")";
            if (e instanceof IOException && !(e instanceof InvalidPropertiesFormatException)) r += ": " + e.getMessage();
        }
        System.out.println(label + ": " + r + " " + show(new TreeMap<>(p)) + " closed " + in.closes);
    }

    static void load(String label, byte[] doc) {
        load(label, doc, -1);
    }

    /** Entries a and c around entry b, whose value is the given bytes. */
    static byte[] around(byte... value) {
        return concat(utf8(D + "<properties><entry key=\"a\">1</entry><entry key=\"b\">"), value,
            utf8("</entry><entry key=\"c\">3</entry></properties>"));
    }

    public static void main(String[] args) throws Exception {
        // The JVM writes into its buffer under the monitor, so a large table reaches the stream
        // with the monitor held: "- H - -flush" for each form. Here the entries are copied
        // under the monitor and written after letting go of it.
        System.out.println("== stream callbacks run outside the monitor");
        props = new Properties();
        for (int i = 0; i < 3000; i++) props.put("key" + i, "value" + i);
        LogWriter w = new LogWriter();
        props.store(w, "x".repeat(20000));
        System.out.println("store(Writer) " + w.calls);
        LogOut o = new LogOut();
        props.store(o, "x".repeat(20000));
        System.out.println("store(OutputStream) " + o.calls);
        o = new LogOut();
        props.storeToXML(o, "x".repeat(20000));
        System.out.println("storeToXML " + o.calls);
        props = null;

        // The JVM refuses a malformed four-byte sequence with UnsupportedEncodingException and
        // decodes shorter malformed ones loosely: a lone 80 is U+0080, C0 AF is "/", ED A0 80 is
        // U+D800, and C3 takes the "<" after it. Here every malformed sequence is refused, as XML
        // 1.0 (4.3.3) says, and the entries before it stay.
        System.out.println("== malformed UTF-8 is refused");
        byte[] good = utf8(D + "<properties><entry key=\"a\">1</entry></properties>");
        load("trailing byte FF", concat(good, new byte[] {(byte) 0xff}));
        load("trailing bytes F0 9F 98", concat(good, new byte[] {(byte) 0xf0, (byte) 0x9f, (byte) 0x98}));
        load("byte FF in a value", around((byte) 0xff));
        load("bytes F0 9F 98 in a value", around((byte) 0xf0, (byte) 0x9f, (byte) 0x98));
        load("bytes F4 90 80 80 in a value", around((byte) 0xf4, (byte) 0x90, (byte) 0x80, (byte) 0x80));
        load("lone byte 80", around((byte) 0x80));
        load("overlong C0 AF", around((byte) 0xc0, (byte) 0xaf));
        load("encoded surrogate ED A0 80", around((byte) 0xed, (byte) 0xa0, (byte) 0x80));
        load("C3 before <", around((byte) 0xc3));

        // The JVM decodes 512 characters at a time and drops the entries in the block that holds
        // bad bytes: with the byte F5 at 3000, 5000 and 9000 it keeps 91, 167 and 319 entries.
        // Here every entry before the bad bytes stays.
        System.out.println("== a failed load keeps the entries before the failure");
        StringBuilder many = new StringBuilder(D + "<properties>");
        for (int i = 0; i < 400; i++) many.append(String.format("<entry key=\"k%03d\">v</entry>", i));
        for (int at : new int[] {3000, 5000, 9000}) {
            byte[] doc = concat(utf8(many.toString()), utf8("</properties>"));
            doc[at] = (byte) 0xf5;
            Properties p = new Properties();
            String r;
            try {
                p.loadFromXML(new ByteArrayInputStream(doc));
                r = "ok";
            } catch (Exception e) {
                r = e.getClass().getName();
            }
            System.out.println("byte F5 at " + at + ": " + r + ", kept " + p.size());
        }

        // The JVM refuses every four-byte UTF-8 sequence with UnsupportedEncodingException
        // ("UTF-32 (or UCS-4) encoding not supported."). XML allows them, and here they are read.
        System.out.println("== a raw four-byte character is read");
        Properties emoji = new Properties();
        emoji.loadFromXML(new ByteArrayInputStream(utf8(D
            + "<properties><entry key=\"k😀\">v😀</entry></properties>")));
        for (Map.Entry<Object, Object> e : emoji.entrySet()) {
            System.out.println("key " + show(e.getKey()) + " value " + show(e.getValue()));
        }

        // The JVM closes a document it read twice, a refused one once, and leaves the stream open
        // when the declared encoding is not supported; a close that throws is lost when the
        // first close of a read document throws, and on a refused document. Here the stream is
        // closed once, after the last entry is set, and a close that fails while the document
        // failed is added to that failure as suppressed.
        System.out.println("== the stream is closed once");
        byte[] bad = utf8(D + "<properties><entry key=\"a\">1</entry><x/></properties>");
        load("read", good);
        load("refused", bad);
        load("unsupported encoding", utf8("<?xml version=\"1.0\" encoding=\"nope\"?>" + D + "<properties/>"));
        load("read, close throws", good, 0);
        load("refused, close throws", bad, 0);

        // A close that throws an unchecked exception after the read failed: the JVM lets the
        // close's IllegalStateException escape. Here the read's failure escapes, with the
        // close's exception suppressed in it.
        IOException readFailure = new IOException("read");
        InputStream failing = new InputStream() {
            int at;
            final byte[] doc = utf8(D + "<properties><entry key=\"a\">1</entry>");
            @Override public int read() throws IOException {
                if (at < doc.length) return doc[at++] & 0xff;
                throw readFailure;
            }
            @Override public void close() {
                throw new IllegalStateException("close");
            }
        };
        Properties p = new Properties();
        try {
            p.loadFromXML(failing);
            System.out.println("read fails, close throws IllegalStateException: ok");
        } catch (Throwable e) {
            System.out.println("read fails, close throws IllegalStateException: " + e
                + (e == readFailure ? " (the read's)" : "") + " suppressed " + Arrays.toString(e.getSuppressed())
                + " " + new TreeMap<>(p));
        }
    }
}
