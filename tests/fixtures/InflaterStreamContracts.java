import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.DeflaterInputStream;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;
import java.util.zip.InflaterOutputStream;


/** Decoder contracts retained from DeflaterStreams with fixed JVM-produced input. */
public class InflaterStreamContracts {
    static final StringBuilder log = new StringBuilder();
    static final byte[] TEXT = "to be or not to be, that is the question to be asked".getBytes();

    static String take() {
        String s = log.toString();
        log.setLength(0);
        return s;
    }

    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) {
            s.append(Character.forDigit(x >> 4 & 15, 16)).append(Character.forDigit(x & 15, 16));
        }
        if (s.length() <= 160) return s.toString();
        CRC32 c = new CRC32();
        c.update(b);
        return b.length + " bytes, crc " + Long.toHexString(c.getValue());
    }

    static byte[] noise(int n) {
        byte[] b = new byte[n];
        int x = 7;
        for (int i = 0; i < n; i++) {
            x = x * 1103515245 + 12345;
            b[i] = (byte) (x >>> 16);
        }
        return b;
    }

    interface Call {
        Object run() throws Exception;
    }

    static void call(String name, Call c) {
        String result;
        try {
            result = String.valueOf(c.run());
        } catch (NullPointerException e) {
            result = "NullPointerException";
        } catch (Exception e) {
            result = e.getClass().getName() + ": " + e.getMessage();
            for (Throwable s : e.getSuppressed()) result += " suppressing " + s.getMessage();
        }
        System.out.println(name + " -> " + result + " | " + take());
    }

    static void run(String name, Action a) {
        call(name, () -> {
            a.run();
            return "ok";
        });
    }

    interface Action {
        void run() throws Exception;
    }

    /** A compressor that logs each call that reaches it. */
    static final class Sink extends OutputStream {
        final ByteArrayOutputStream data = new ByteArrayOutputStream();
        int failWrites;
        boolean failFlush;
        boolean failClose;
        boolean unchecked;

        private void fail(String what) throws IOException {
            if (unchecked) throw new IllegalStateException(what);
            throw new IOException(what);
        }

        @Override
        public void write(int b) throws IOException {
            log.append(" W(int)");
            if (failWrites > 0) {
                failWrites--;
                fail("write failed");
            }
            data.write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            log.append(" W(").append(off).append(',').append(len).append(')');
            if (failWrites > 0) {
                failWrites--;
                fail("write failed");
            }
            data.write(b, off, len);
        }

        @Override
        public void flush() throws IOException {
            log.append(" F");
            if (failFlush) fail("flush failed");
        }

        @Override
        public void close() throws IOException {
            log.append(" C");
            if (failClose) fail("close failed");
        }

        String content() {
            return hex(data.toByteArray());
        }
    }

    /** The stream with its protected parts in reach. */
    static class LoggedInflater extends Inflater {
        @Override
        public void setInput(byte[] b, int off, int len) {
            log.append(" setInput(").append(off).append(',').append(len).append(')');
            super.setInput(b, off, len);
        }

        @Override
        public int inflate(byte[] b, int off, int len) throws DataFormatException {
            int n = super.inflate(b, off, len);
            log.append(" inflate(").append(off).append(',').append(len).append(")=").append(n);
            return n;
        }

        @Override
        public boolean finished() {
            boolean r = super.finished();
            log.append(r ? " finished" : " !finished");
            return r;
        }

        @Override
        public boolean needsInput() {
            boolean r = super.needsInput();
            log.append(r ? " needsInput" : " !needsInput");
            return r;
        }

        @Override
        public boolean needsDictionary() {
            boolean r = super.needsDictionary();
            log.append(r ? " needsDictionary" : " !needsDictionary");
            return r;
        }

        @Override
        public void end() {
            log.append(" end");
            super.end();
        }
    }

    /** A stream whose nth write, and whose close, fail as told: 1 an IOException, 2 unchecked. */
    static void inflatingCalls() throws IOException {
        System.out.println("== inflating, calls on the decompressor");
        byte[] z = packed(TEXT, false, null);
        byte[] long_ = java.util.Arrays.copyOf(packed(new byte[3000], false, null), 5000);
        Sink s = new Sink();
        Out o = new Out(s, new LoggedInflater(), 16);
        run("part", () -> o.write(z, 0, 30));
        run("nothing", () -> o.write(z, 0, 0));
        run("flush", o::flush);
        run("finish", o::finish);
        run("rest", () -> o.write(z, 30, z.length - 30));
        run("after the end", () -> o.write(z, 0, 3));
        run("again", () -> o.write(z, 0, 3));
        run("flush", o::flush);
        run("close", o::close);
        Sink t = new Sink();
        Out p = new Out(t, new LoggedInflater(), 4096);
        run("with more behind the end", () -> p.write(long_));
        Sink u = new Sink();
        u.failWrites = 1;
        Out q = new Out(u, new LoggedInflater(), 16);
        run("write fails", () -> q.write(z, 0, 30));
        run("next", () -> q.write(z, 30, z.length - 30));
        System.out.println(u.content());
        // a flush while the decompressor waits for its dictionary writes nothing
        byte[] words = "to be or not".getBytes();
        Out waiting = new Out(new Sink(), new LoggedInflater(), 16);
        run("needs a dictionary", () -> waiting.write(packed(TEXT, false, words), 0, 20));
        run("flush", waiting::flush);
        Out unknown = new Out(new Sink(), new Inflater() {
            @Override
            public int inflate(byte[] b, int off, int len) throws DataFormatException {
                throw new DataFormatException();
            }
        }, 8);
        run("no message", () -> unknown.write(z, 0, 5));
        run("no message, flush", unknown::flush);
    }
    // Fixed streams generated by StreamOracle on OpenJDK 25. Decoder call counts remain exact.
    static final String[] ENCODED = {
        "789c2bc957484a55c82f52c8cb2f5128017174144a32124b14328b8174aa4261696a7149667e1e444e21b1383b350500d84c122b",
        "789cedc13101000000c2a0f54f6d0d0fa000008077030bb80001",
        "edc1010d000000c2a0f74f6d0f0714000000f06e",
        "78bb1aeb043d2b41622b80393a0a251989250a99c5403a55a1b034b5b824333f0f22a790589c9d9a0200d84c122b",
    };
    static byte[] packed(byte[] data, boolean raw, byte[] dictionary) {
        int which = dictionary != null ? 3 : raw ? 2 : data.length == 3000 ? 1 : 0;
        byte[] expected = which == 1 ? new byte[3000] : which == 2 ? new byte[4096] : TEXT;
        if (!java.util.Arrays.equals(data, expected) || raw != (which == 2)
                || dictionary != null && !java.util.Arrays.equals(dictionary, "to be or not".getBytes())) {
            throw new AssertionError("unknown decoder fixture");
        }
        return java.util.HexFormat.of().parseHex(ENCODED[which]);
    }
    static final class Out extends InflaterOutputStream {
        Out(OutputStream out, Inflater inf, int size) {
            super(out, inf, size);
        }

        Out(OutputStream out) {
            super(out);
        }

        Inflater decompressor() {
            return inf;
        }

        int size() {
            return buf.length;
        }
    }

    static String state(Inflater z) {
        try {
            return "in " + z.getBytesRead() + " out " + z.getBytesWritten() + " left " + z.getRemaining()
                    + " dictionary " + z.needsDictionary() + " finished " + z.finished();
        } catch (IllegalStateException e) {
            return "ended";
        }
    }

    static void inflaterOutput(int size, int piece) {
        System.out.println("== inflating size " + size + " piece " + piece);
        byte[] z = packed(TEXT, false, null);
        Sink s = new Sink();
        Inflater inf = new Inflater();
        Out out = new Out(s, inf, size);
        run("write nothing", () -> out.write(z, 0, 0));
        for (int at = 0; at < z.length; at += piece) {
            int from = at;
            run("write", () -> out.write(z, from, Math.min(piece, z.length - from)));
            System.out.println(state(inf));
        }
        run("write more", () -> out.write(z, 0, 3));
        run("write(int) more", () -> out.write(1));
        run("write nothing", () -> out.write(z, 0, 0));
        System.out.println(state(inf));
        run("flush", out::flush);
        run("finish", out::finish);
        run("finish again", out::finish);
        run("write after finish", () -> out.write(z, 0, 3));
        run("flush after finish", out::flush);
        run("close", out::close);
        System.out.println(s.content());
        run("close again", out::close);
        run("write closed", () -> out.write(z, 0, 3));
        run("write nothing closed", () -> out.write(z, 0, 0));
        run("write null closed", () -> out.write(null, 0, 0));
        run("write bad closed", () -> out.write(z, -1, 1));
        run("write(int) closed", () -> out.write(1));
        run("flush closed", out::flush);
        run("finish closed", out::finish);
        System.out.println(state(inf));
    }

    static void inflaterOutputRest() throws IOException {
        System.out.println("== inflating, other calls");
        byte[] z = packed(TEXT, false, null);
        Sink s = new Sink();
        Out own = new Out(s);
        call("size", own::size);
        run("write null", () -> own.write(null, 0, 1));
        run("write off -1", () -> own.write(z, -1, 1));
        run("write len -1", () -> own.write(z, 0, -1));
        run("write too long", () -> own.write(z, 1, z.length));
        run("write(int) each", () -> {
            for (byte x : z) own.write(x);
            take();
        });
        run("close", own::close);
        System.out.println(s.content() + " " + state(own.decompressor()));

        Out damaged = new Out(new Sink(), new Inflater(), 16);
        run("damaged", () -> damaged.write(new byte[] {1, 2, 3, 4}));
        System.out.println(state(damaged.decompressor()));
        run("again", () -> damaged.write(z));
        run("flush", damaged::flush);
        run("finish", damaged::finish);
        run("close", damaged::close);

        byte[] late = z.clone();
        late[late.length - 1] ^= 1;
        Sink t = new Sink();
        Out check = new Out(t, new Inflater(), 16);
        run("bad check value", () -> check.write(late));
        System.out.println(t.content());
        run("close", check::close);

        byte[] words = "to be or not".getBytes();
        byte[] dictionary = packed(TEXT, false, words);
        Sink u = new Sink();
        Inflater inf = new Inflater();
        Out needs = new Out(u, inf, 16);
        run("needs a dictionary", () -> needs.write(dictionary));
        System.out.println(state(inf));
        run("write again", () -> needs.write(dictionary, 6, 4));
        System.out.println(state(inf));
        inf.setDictionary(words);
        run("flush", needs::flush);
        System.out.println(state(inf) + " " + u.content());
        run("write rest", () -> needs.write(dictionary, 6, dictionary.length - 6));
        run("close", needs::close);
        System.out.println(u.content());

        // short of the end: what has come out is out, and close does not complain
        Sink v = new Sink();
        Out cut = new Out(v, new Inflater(), 8);
        run("cut", () -> cut.write(z, 0, z.length - 8));
        run("flush", cut::flush);
        run("finish", cut::finish);
        run("write after", () -> cut.write(z, z.length - 8, 8));
        run("close", cut::close);
        System.out.println(v.content());

        // input that fills the buffer exactly, byte after byte of output
        byte[] zeros = packed(new byte[4096], true, null);
        for (int size : new int[] {1, 16, 4096}) {
            Sink w = new Sink();
            Out exact = new Out(w, new Inflater(true), size);
            run("zeros " + size, () -> {
                exact.write(zeros);
                take();
                exact.flush();
                take();
                exact.close();
                take();
            });
            System.out.println(w.content());
        }

        for (boolean ownIt : new boolean[] {true, false}) {
            for (boolean unchecked : new boolean[] {false, true}) {
                Sink w = new Sink();
                w.unchecked = unchecked;
                Out o = ownIt ? new Out(w) : new Out(w, new Inflater(), 16);
                w.failWrites = 1;
                run("write failing " + ownIt, () -> o.write(z));
                System.out.println(state(o.decompressor()));
                run("write on", () -> o.write(z, 0, 0));
                w.failWrites = 1;
                run("flush failing", o::flush);
                w.failFlush = true;
                run("flush, stream's flush failing", o::flush);
                w.failFlush = false;
                w.failWrites = 1;
                run("finish failing", o::finish);
                w.failWrites = 1;
                run("close failing", o::close);
                System.out.println(state(o.decompressor()));
                run("write after", () -> o.write(z, 0, 0));
                w.failClose = true;
                run("close, close failing", o::close);
                run("write after", () -> o.write(z, 0, 0));
                w.failClose = false;
                run("close", o::close);
                System.out.println(w.content());
            }
        }

        Inflater ended = new Inflater();
        ended.end();
        Out e = new Out(new Sink(), ended, 16);
        run("ended decompressor", () -> e.write(z));
        run("nothing", () -> e.write(z, 0, 0));
        run("flush", e::flush);
        run("finish", e::finish);
        run("close", e::close);
    }

    public static void main(String[] args) throws Exception {
        inflatingCalls();
        inflaterOutput(512, 1000); inflaterOutput(4, 7); inflaterOutput(1, 1);
        inflaterOutputRest();
    }
}
