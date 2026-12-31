import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.util.HexFormat;

/** Stream contracts and payloads, independent of compressed lengths and encoder call counts. */
public class DeflaterStreamPayloads {
    static final byte[] DATA = data();
    static byte[] data() {
        byte[] result = new byte[20000];
        int x = 934;
        for (int i = 0; i < result.length; i++) {
            x = x * 1103515245 + 12345;
            result[i] = (byte) (i % 5 == 0 ? x >>> 16 : i % 31);
        }
        return result;
    }
    interface Call { Object run() throws Throwable; }
    static void call(String name, Call action) {
        Object value;
        try { value = action.run(); }
        catch (NullPointerException e) { value = "NullPointerException"; }
        catch (Throwable e) {
            String message = e.getClass().getName() + ": " + e.getMessage();
            for (Throwable s : e.getSuppressed()) message += " suppressing " + s.getClass().getName() + ": " + s.getMessage();
            value = message;
        }
        System.out.println(name + " -> " + value);
    }
    static void equal(byte[] actual, byte[] expected) {
        if (!Arrays.equals(actual, expected)) throw new AssertionError("payload");
    }
    static byte[] inflate(byte[] packed, boolean raw) throws Exception {
        try (Inflater z = new Inflater(raw)) {
            z.setInput(packed);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] bytes = new byte[117];
            while (!z.finished()) {
                int n = z.inflate(bytes); out.write(bytes, 0, n);
                if (n == 0 && !z.finished()) throw new AssertionError("incomplete stream");
            }
            if (z.getRemaining() != 0) throw new AssertionError("trailing bytes");
            return out.toByteArray();
        }
    }
    static void prefix(byte[] packed, byte[] plain, boolean raw, int off) throws Exception {
        try (Inflater z = new Inflater(raw)) {
            z.setInput(packed, off, packed.length - off);
            byte[] bytes = new byte[plain.length + 1];
            int n = z.inflate(bytes);
            equal(Arrays.copyOf(bytes, n), plain);
        }
    }
    static final class Out extends DeflaterOutputStream {
        int calls;
        Out(OutputStream out, Deflater d, int size, boolean sync) { super(out, d, size, sync); }
        Out(OutputStream out) { super(out); }
        Deflater engine() { return def; }
        int size() { return buf.length; }
        @Override protected void deflate() throws IOException { calls++; super.deflate(); }
    }
    static void constructors() {
        call("out null", () -> new DeflaterOutputStream(null));
        call("out null sync", () -> new DeflaterOutputStream(null, true));
        call("out null given", () -> new DeflaterOutputStream(null, new Deflater()));
        call("out null zero", () -> new DeflaterOutputStream(null, new Deflater(), 0));
        call("out null engine zero", () -> new DeflaterOutputStream(new ByteArrayOutputStream(), null, 0));
        call("out null engine", () -> new DeflaterOutputStream(new ByteArrayOutputStream(), null));
        call("out size zero", () -> new DeflaterOutputStream(new ByteArrayOutputStream(), new Deflater(), 0));
        call("out size negative", () -> new DeflaterOutputStream(new ByteArrayOutputStream(), new Deflater(), -1, true));
        call("gzip null", () -> new GZIPOutputStream(null));
        call("gzip null zero", () -> new GZIPOutputStream(null, 0, true));
        call("gzip size zero", () -> new GZIPOutputStream(new ByteArrayOutputStream(), 0));
        call("gzip size negative", () -> new GZIPOutputStream(new ByteArrayOutputStream(), -1, true));
        call("input null", () -> new DeflaterInputStream(null));
        call("input null zero", () -> new DeflaterInputStream(null, new Deflater(), 0));
        call("input null engine", () -> new DeflaterInputStream(InputStream.nullInputStream(), null));
        call("input size zero", () -> new DeflaterInputStream(InputStream.nullInputStream(), new Deflater(), 0));
        call("inflating null", () -> new InflaterOutputStream(null));
        call("inflating null zero", () -> new InflaterOutputStream(null, new Inflater(), 0));
        call("inflating null engine", () -> new InflaterOutputStream(new ByteArrayOutputStream(), null));
        call("inflating size zero", () -> new InflaterOutputStream(new ByteArrayOutputStream(), new Inflater(), 0));
    }
    static void output() throws Exception {
        for (int size : new int[] {1, 7, 512}) for (boolean sync : new boolean[] {false, true}) {
            for (int level : new int[] {0, 1, 6, 9}) for (boolean raw : new boolean[] {false, true}) {
                ByteArrayOutputStream packed = new ByteArrayOutputStream();
                try (Deflater d = new Deflater(level, raw)) {
                    Out stream = new Out(packed, d, size, sync);
                    if (stream.size() != size || stream.engine() != d) throw new AssertionError("protected constructor fields");
                    for (int i = 0; i < 17; i++) stream.write(DATA[i]);
                    stream.write(DATA, 17, 1983);
                    stream.flush();
                    if (sync) prefix(packed.toByteArray(), Arrays.copyOf(DATA, 2000), raw, 0);
                    stream.write(DATA, 2000, DATA.length - 2000);
                    stream.finish(); stream.finish();
                    if (d.getBytesRead() != DATA.length || d.getBytesWritten() != packed.size() || !d.finished() || !d.needsInput()) throw new AssertionError("output counts");
                    equal(inflate(packed.toByteArray(), raw), DATA);
                    System.out.println("output " + size + " " + sync + " " + level + " " + raw + " " + (stream.calls > 0));
                    call("write finished", () -> { stream.write(0); return "ok"; });
                    call("write empty finished", () -> { stream.write(DATA, 0, 0); return "ok"; });
                    stream.close(); stream.close();
                    System.out.println("caller owns compressor " + d.getBytesRead());
                }
            }
        }
        for (int overload = 0; overload < 5; overload++) {
            ByteArrayOutputStream packed = new ByteArrayOutputStream();
            OutputStream stream = switch (overload) {
                case 0 -> new DeflaterOutputStream(packed);
                case 1 -> new DeflaterOutputStream(packed, true);
                case 2 -> new DeflaterOutputStream(packed, new Deflater());
                case 3 -> new DeflaterOutputStream(packed, new Deflater(), true);
                default -> new DeflaterOutputStream(packed, new Deflater(), 19);
            };
            stream.write(DATA); stream.close(); equal(inflate(packed.toByteArray(), false), DATA);
        }
        Out owned = new Out(new ByteArrayOutputStream());
        System.out.println("default size " + owned.size());
        owned.write(DATA); owned.finish();
        System.out.println("owned still open after finish " + owned.engine().getBytesRead());
        owned.close();
        call("owned ended", () -> owned.engine().getBytesRead());
    }
    static void gzip() throws Exception {
        for (int size : new int[] {1, 7, 512}) for (boolean sync : new boolean[] {false, true}) {
            ByteArrayOutputStream packed = new ByteArrayOutputStream();
            GZIPOutputStream stream = new GZIPOutputStream(packed, size, sync);
            for (int i = 0; i < 17; i++) stream.write(DATA[i]);
            stream.write(DATA, 17, 1983); stream.flush();
            if (sync) prefix(packed.toByteArray(), Arrays.copyOf(DATA, 2000), true, 10);
            stream.write(DATA, 2000, DATA.length - 2000); stream.finish(); stream.finish();
            byte[] bytes = packed.toByteArray();
            try (GZIPInputStream input = new GZIPInputStream(new ByteArrayInputStream(bytes))) { equal(input.readAllBytes(), DATA); }
            // Headers and trailers still compare byte for byte with OpenJDK.
            System.out.println("gzip " + size + " " + sync + " " + HexFormat.of().formatHex(bytes, 0, 10)
                    + " " + HexFormat.of().formatHex(bytes, bytes.length - 8, bytes.length));
            call("gzip finished", () -> { stream.write(1); return "ok"; });
            stream.close(); stream.close();
        }
        for (int overload = 0; overload < 3; overload++) {
            ByteArrayOutputStream packed = new ByteArrayOutputStream();
            GZIPOutputStream stream = switch (overload) {
                case 0 -> new GZIPOutputStream(packed);
                case 1 -> new GZIPOutputStream(packed, true);
                default -> new GZIPOutputStream(packed, 19);
            };
            stream.write(DATA); stream.close();
            try (GZIPInputStream input = new GZIPInputStream(new ByteArrayInputStream(packed.toByteArray()))) {
                equal(input.readAllBytes(), DATA);
            }
        }
    }

    static void delegation() throws Exception {
        StringBuilder calls = new StringBuilder();
        ByteArrayOutputStream packed = new ByteArrayOutputStream();
        try (Deflater d = new Deflater()) {
            DeflaterOutputStream stream = new DeflaterOutputStream(packed, d, 7, true) {
                @Override public void write(byte[] bytes, int off, int len) throws IOException {
                    calls.append("write ").append(off).append(' ').append(len).append(';');
                    super.write(bytes, off, len);
                }
                @Override public void finish() throws IOException { calls.append("finish;"); super.finish(); }
                @Override public void flush() throws IOException { calls.append("flush;"); super.flush(); }
            };
            stream.write(DATA[0]); stream.write(DATA, 1, DATA.length - 1);
            stream.flush(); stream.close(); stream.close();
            equal(inflate(packed.toByteArray(), false), DATA);
            System.out.println("delegation " + calls);
        }
        class Late extends Deflater {
            int calls;
            @Override public int deflate(byte[] bytes, int off, int len, int flush) {
                return calls++ == 0 ? 0 : super.deflate(bytes, off, len, flush);
            }
        }
        packed.reset();
        try (Late d = new Late()) {
            DeflaterOutputStream stream = new DeflaterOutputStream(packed, d, 1);
            stream.write(DATA); stream.finish();
            equal(inflate(packed.toByteArray(), false), DATA);
            if (d.calls < 2) throw new AssertionError("zero output stopped the stream");
            stream.close();
            System.out.println("zero first output recovered");
        }
        for (int size : new int[] {1, 5, 6, 512}) for (boolean sync : new boolean[] {false, true}) {
            packed.reset();
            try (Deflater d = new Deflater()) {
                DeflaterOutputStream a = new DeflaterOutputStream(packed, d, size, sync);
                DeflaterOutputStream b = new DeflaterOutputStream(packed, d, size, sync);
                a.write(DATA, 0, 13); b.write(DATA, 13, DATA.length - 13);
                a.flush(); b.flush(); a.finish(); b.finish();
                equal(inflate(packed.toByteArray(), false), DATA);
                call("shared finished write", () -> { b.write(8); return "ok"; });
                d.reset(); packed.reset(); b.write(DATA); b.finish();
                equal(inflate(packed.toByteArray(), false), DATA);
                a.close(); b.close();
                System.out.println("shared reset " + size + " " + sync + " " + d.getBytesRead());
            }
        }
        packed.reset();
        try (Deflater d = new Deflater()) {
            DeflaterOutputStream output = new DeflaterOutputStream(packed, d, 16);
            output.write(DATA, 0, 9);
            DeflaterInputStream input = new DeflaterInputStream(new ByteArrayInputStream(DATA), d, 16);
            packed.write(input.readAllBytes()); output.finish();
            byte[] expected = new byte[DATA.length + 9];
            System.arraycopy(DATA, 0, expected, 0, 9);
            System.arraycopy(DATA, 0, expected, 9, DATA.length);
            equal(inflate(packed.toByteArray(), false), expected);
            input.close(); output.close();
            System.out.println("shared reading and writing " + d.getBytesRead());
        }
    }
    static void input() throws Exception {
        for (int size : new int[] {1, 7, 512}) for (int level : new int[] {0, 1, 6, 9}) {
            try (Deflater d = new Deflater(level)) {
                DeflaterInputStream stream = new DeflaterInputStream(new ByteArrayInputStream(DATA), d, size);
                ByteArrayOutputStream packed = new ByteArrayOutputStream();
                packed.write(stream.read());
                byte[] part = new byte[113];
                for (int n; (n = stream.read(part, 3, 100)) != -1;) packed.write(part, 3, n);
                equal(inflate(packed.toByteArray(), false), DATA);
                System.out.println("input " + size + " " + level + " " + stream.available() + " " + stream.read()
                        + " " + (d.getBytesRead() == DATA.length && d.getBytesWritten() == packed.size()));
                call("input mark supported", stream::markSupported);
                stream.mark(1);
                call("input reset", () -> { stream.reset(); return "ok"; });
                call("input negative skip", () -> stream.skip(-1));
                call("input zero skip", () -> stream.skip(0));
                stream.close(); stream.close();
                call("input closed read", stream::read);
                call("input closed available", stream::available);
                call("input closed empty", () -> stream.read(part, 0, 0));
                call("input closed null", () -> stream.read(null, -1, 1));
                call("input closed skip", () -> stream.skip(0));
                System.out.println("caller keeps input compressor " + d.getBytesRead());
            }
        }
        try (DeflaterInputStream stream = new DeflaterInputStream(new ByteArrayInputStream(DATA))) { equal(inflate(stream.readAllBytes(), false), DATA); }
        try (Deflater d = new Deflater(); DeflaterInputStream stream = new DeflaterInputStream(new ByteArrayInputStream(DATA), d)) { equal(inflate(stream.readAllBytes(), false), DATA); }
        // The skip implementation must dispatch to a subclass's read and obey its short reads.
        class Skip extends DeflaterInputStream {
            int left = 10000;
            Skip() { super(InputStream.nullInputStream()); }
            @Override public int read(byte[] b, int off, int len) { int n = Math.min(left, Math.min(len, 3)); left -= n; return n == 0 ? -1 : n; }
        }
        try (Skip stream = new Skip()) {
            System.out.println("skip " + stream.skip(7) + " " + stream.skip(Long.MAX_VALUE) + " " + stream.left);
        }
        class Captured extends DeflaterInputStream {
            final ByteArrayOutputStream captured = new ByteArrayOutputStream();
            Captured() { super(new ByteArrayInputStream(DATA)); }
            @Override public int read(byte[] bytes, int off, int len) throws IOException {
                int n = super.read(bytes, off, len);
                if (n > 0) captured.write(bytes, off, n);
                return n;
            }
        }
        try (Captured stream = new Captured()) {
            long skipped = stream.skip(7);
            if (skipped != 7 || stream.captured.size() != skipped) throw new AssertionError("compressed skip count");
            stream.readAllBytes();
            equal(inflate(stream.captured.toByteArray(), false), DATA);
            System.out.println("compressed skip " + skipped + " eof " + stream.skip(Long.MAX_VALUE));
        }
        class Source extends FilterInputStream {
            int empty = 3, closes;
            boolean fail = true;
            Source() { super(new ByteArrayInputStream(DATA)); }
            @Override public int read(byte[] bytes, int off, int len) throws IOException {
                if (fail) { fail = false; throw new IOException("source"); }
                if (empty-- > 0) return 0;
                return super.read(bytes, off, Math.min(5, len));
            }
            @Override public void close() throws IOException { closes++; throw new IOException("source close"); }
        }
        Source source = new Source();
        try (Deflater d = new Deflater()) {
            DeflaterInputStream stream = new DeflaterInputStream(source, d, 16);
            call("input source failure", stream::read);
            equal(inflate(stream.readAllBytes(), false), DATA);
            call("input source close failure", () -> { stream.close(); return "ok"; });
            call("input source close again", () -> { stream.close(); return "ok"; });
            System.out.println("source closes " + source.closes + " caller compressor " + d.getBytesRead());
        }
    }
    static byte[] packed() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (DeflaterOutputStream stream = new DeflaterOutputStream(out)) { stream.write(DATA); }
        return out.toByteArray();
    }
    static void inflating() throws Exception {
        byte[] packed = packed();
        for (int size : new int[] {1, 7, 512}) {
            ByteArrayOutputStream plain = new ByteArrayOutputStream();
            try (Inflater d = new Inflater()) {
                InflaterOutputStream stream = new InflaterOutputStream(plain, d, size);
                for (int i = 0; i < 13; i++) stream.write(packed[i]);
                for (int at = 13; at < packed.length; at += 17) stream.write(packed, at, Math.min(17, packed.length - at));
                stream.flush(); stream.finish(); stream.finish();
                equal(plain.toByteArray(), DATA);
                System.out.println("inflate " + size + " " + (d.getBytesRead() == packed.length) + " " + d.getBytesWritten() + " " + d.finished());
                stream.close(); stream.close();
                call("inflate closed write", () -> { stream.write(packed); return "ok"; });
                call("inflate closed flush", () -> { stream.flush(); return "ok"; });
                call("inflate closed finish", () -> { stream.finish(); return "ok"; });
            }
        }
        for (boolean given : new boolean[] {false, true}) {
            ByteArrayOutputStream plain = new ByteArrayOutputStream();
            InflaterOutputStream stream = given ? new InflaterOutputStream(plain, new Inflater()) : new InflaterOutputStream(plain);
            stream.write(packed); stream.finish(); equal(plain.toByteArray(), DATA); stream.close();
        }
    }
    static final class Sink extends OutputStream {
        int write, flush, close, closes;
        static void fail(int kind, String message) throws IOException {
            if (kind == 1) throw new IOException(message);
            if (kind == 2) throw new IllegalStateException(message);
            if (kind == 3) throw new AssertionError(message);
        }
        @Override public void write(int b) throws IOException { fail(write, "write"); }
        @Override public void write(byte[] b, int off, int len) throws IOException { fail(write, "write"); }
        @Override public void flush() throws IOException { fail(flush, "flush"); }
        @Override public void close() throws IOException { closes++; fail(close, "close"); }
    }
    static void errors() throws Exception {
        for (int kind = 0; kind < 3; kind++) for (int failure = 1; failure <= 3; failure++) {
            Sink below = new Sink();
            OutputStream stream = switch (kind) {
                case 0 -> new DeflaterOutputStream(below, true);
                case 1 -> new GZIPOutputStream(below, true);
                default -> new InflaterOutputStream(below);
            };
            stream.write(kind == 2 ? packed() : DATA);
            below.flush = failure;
            call("flush failure " + kind + " " + failure, () -> { stream.flush(); return "ok"; });
            below.flush = 0;
            if (kind != 2) {
                below.write = failure;
                call("sync write failure " + kind + " " + failure, () -> { stream.flush(); return "ok"; });
                below.write = 0;
            }
            stream.close();
            System.out.println("flush failure closed below " + below.closes);
        }
        for (int kind = 0; kind < 3; kind++) {
            for (int write = 0; write <= (kind == 2 ? 0 : 3); write++) for (int close = 0; close <= 3; close++) {
                Sink below = new Sink();
                OutputStream stream = switch (kind) {
                    case 0 -> new DeflaterOutputStream(below);
                    case 1 -> new GZIPOutputStream(below);
                    default -> new InflaterOutputStream(below);
                };
                if (kind != 2) stream.write(DATA);
                below.write = write; below.close = close;
                call("close " + kind + " " + write + " " + close, () -> { stream.close(); return "ok"; });
                System.out.println("closed below " + below.closes);
                call("close again", () -> { stream.close(); return "ok"; });
                if (write == 0) call("write after close", () -> { stream.write(DATA, 0, 0); return "ok"; });
            }
        }
        for (int write = 1; write <= 3; write++) for (int close = 0; close <= 3; close++) {
            Sink below = new Sink();
            InflaterOutputStream stream = new InflaterOutputStream(below, new Inflater(), 16);
            below.write = write;
            byte[] packed = packed();
            call("inflate write failure " + write, () -> { stream.write(packed); return "ok"; });
            below.close = close;
            call("inflate close failure " + write + " " + close, () -> { stream.close(); return "ok"; });
            System.out.println("inflate closes below " + below.closes);
        }
        for (OutputStream stream : new OutputStream[] {
                new DeflaterOutputStream(new ByteArrayOutputStream()), new GZIPOutputStream(new ByteArrayOutputStream()),
                new InflaterOutputStream(new ByteArrayOutputStream())}) {
            for (int round = 0; round < 2; round++) {
                call("null and invalid", () -> { stream.write(null, -1, 1); return "ok"; });
                call("negative offset", () -> { stream.write(DATA, -1, 1); return "ok"; });
                call("negative length", () -> { stream.write(DATA, 0, -1); return "ok"; });
                call("large range", () -> { stream.write(DATA, DATA.length, 1); return "ok"; });
                call("empty range", () -> { stream.write(DATA, 0, 0); return "ok"; });
                stream.close();
            }
        }
        DeflaterInputStream in = new DeflaterInputStream(new ByteArrayInputStream(DATA));
        call("input null", () -> in.read(null, 0, 1));
        call("input negative", () -> in.read(new byte[2], -1, 1));
        call("input long", () -> in.read(new byte[2], 1, 2));
        call("input empty", () -> in.read(new byte[0], 0, 0));
        in.close();
    }
    public static void main(String[] args) throws Exception {
        constructors(); output(); gzip(); delegation(); input(); inflating(); errors();
    }
}
