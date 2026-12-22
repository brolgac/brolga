import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.Adler32;
import java.util.zip.CRC32;
import java.util.zip.CRC32C;
import java.util.zip.CheckedInputStream;
import java.util.zip.CheckedOutputStream;
import java.util.zip.Checksum;

/**
 * What CheckedInputStream and CheckedOutputStream ask of their stream and their checksum, in order,
 * and what they give back.
 */
public class CheckedStreams {
    static class Logged implements Checksum {
        public void update(int b) {
            System.out.println("    update(int " + b + ")");
        }

        public void update(byte[] b, int off, int len) {
            System.out.println("    update(byte[" + b.length + "], " + off + ", " + len + ")");
        }

        public long getValue() {
            return 0;
        }

        public void reset() {}
    }

    static class Source extends ByteArrayInputStream {
        boolean zero;

        Source(int length) {
            super(new byte[length]);
        }

        @Override
        public int read(byte[] b, int off, int len) {
            System.out.println("    in.read(byte[" + b.length + "], " + off + ", " + len + ")");
            return zero ? 0 : super.read(b, off, len);
        }

        @Override
        public int read() {
            System.out.println("    in.read()");
            return super.read();
        }

        @Override
        public long skip(long n) {
            System.out.println("    in.skip(" + n + ")");
            return super.skip(n);
        }
    }

    /** Returns nothing four times, then two bytes at a time, then the end. */
    static class Stutter extends InputStream {
        int calls;

        public int read() {
            return 1;
        }

        @Override
        public int read(byte[] b, int off, int len) {
            calls++;
            if (calls < 5) {
                return 0;
            }
            return calls < 8 ? Math.min(len, 2) : -1;
        }
    }

    static class Endless extends InputStream {
        int calls;

        public int read() {
            return 1;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (++calls > 3) {
                throw new IOException("stopped, asked for " + len);
            }
            return len;
        }
    }

    static class Watching extends CheckedInputStream {
        Watching(InputStream in, Checksum sum) {
            super(in, sum);
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            System.out.println("    Watching.read " + len);
            return super.read(b, off, len);
        }
    }

    static class Sink extends OutputStream {
        public void write(int b) throws IOException {
            System.out.println("    out.write(" + b + ")");
            throw new IOException("sink");
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            System.out.println("    out.write(byte[" + b.length + "], " + off + ", " + len + ")");
            if (len == 3) {
                throw new IOException("sink");
            }
        }

        @Override
        public void flush() {
            System.out.println("    out.flush");
        }

        @Override
        public void close() {
            System.out.println("    out.close");
        }
    }

    interface Action {
        void run() throws IOException;
    }

    static void attempt(String what, Action action) {
        try {
            action.run();
            System.out.println("  " + what + " ok");
        } catch (IOException e) {
            System.out.println("  " + what + " " + e.getClass().getName() + " " + e.getMessage());
        } catch (IndexOutOfBoundsException e) {
            System.out.println("  " + what + " out of bounds");
        } catch (RuntimeException e) {
            System.out.println("  " + what + " " + e.getClass().getName());
        }
    }

    static void input() throws IOException {
        System.out.println("input");
        CheckedInputStream in = new CheckedInputStream(new Source(10000), new Logged());
        System.out.println("  read " + in.read());
        System.out.println("  read(b) " + in.read(new byte[4]));
        System.out.println("  read(b, 1, 2) " + in.read(new byte[4], 1, 2));
        System.out.println("  read(b, 0, 0) " + in.read(new byte[4], 0, 0));
        System.out.println("  skip(1300) " + in.skip(1300));
        System.out.println("  skip(0) " + in.skip(0));
        System.out.println("  skip(-3) " + in.skip(-3));
        System.out.println("  skip(Long.MIN_VALUE) " + in.skip(Long.MIN_VALUE));
        System.out.println("  skip past the end " + in.skip(100000));
        System.out.println("  skip at the end " + in.skip(3));
        System.out.println("  read at the end " + in.read() + " " + in.read(new byte[4]));
        System.out.println("  checksum " + (in.getChecksum() instanceof Logged));
        System.out.println("  markSupported " + in.markSupported() + " available " + in.available());
        attempt("read(null)", () -> in.read(null, 0, 0));
        attempt("read(b, -1, 0)", () -> in.read(new byte[4], -1, 0));
        attempt("close", in::close);

        Source empty = new Source(10);
        empty.zero = true;
        System.out.println("  a read of nothing " + new CheckedInputStream(empty, new Logged()).read(new byte[4]));
        System.out.println("  skip over empty reads " + new CheckedInputStream(new Stutter(), new CRC32()).skip(100));
        attempt("skip(Long.MAX_VALUE)", () -> new CheckedInputStream(new Endless(), new CRC32()).skip(Long.MAX_VALUE));
        attempt("skip(2^32)", () -> new CheckedInputStream(new Endless(), new Adler32()).skip(1L << 32));
        CheckedInputStream watching = new Watching(new ByteArrayInputStream(new byte[2000]), new CRC32());
        System.out.println("  skip(700) " + watching.skip(700));
        System.out.println("  read(b) " + watching.read(new byte[3]));
        System.out.println("  value " + Long.toHexString(watching.getChecksum().getValue()));

        attempt("null stream", () -> new CheckedInputStream(null, new CRC32()));
        attempt("null checksum", () -> new CheckedInputStream(new Source(1), null));
        attempt("read, null checksum", () -> new CheckedInputStream(new Source(1), null).read());
        attempt("read at the end, null checksum", () -> new CheckedInputStream(new Source(0), null).read());
        attempt("read(b) at the end, null checksum",
                () -> new CheckedInputStream(new Source(0), null).read(new byte[2]));
    }

    static void wholeStreams() throws IOException {
        byte[] data = new byte[100000];
        for (int i = 0; i < data.length; i++) {
            data[i] = (byte) (i * 7 + i / 1000);
        }
        CheckedInputStream all = new CheckedInputStream(new ByteArrayInputStream(data), new CRC32());
        System.out.println("readAllBytes " + all.readAllBytes().length + " " + Long.toHexString(all.getChecksum().getValue()));
        CheckedInputStream moved = new CheckedInputStream(new ByteArrayInputStream(data), new CRC32C());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        CheckedOutputStream out = new CheckedOutputStream(bytes, new Adler32());
        System.out.println("transferTo " + moved.transferTo(out));
        System.out.println("  " + Long.toHexString(moved.getChecksum().getValue()) + " "
                + Long.toHexString(out.getChecksum().getValue()) + " " + bytes.size());
        CheckedInputStream skipped = new CheckedInputStream(new ByteArrayInputStream(data), new CRC32());
        skipped.skipNBytes(54321);
        System.out.println("skipNBytes " + Long.toHexString(skipped.getChecksum().getValue()));
    }

    static void output() throws IOException {
        System.out.println("output");
        CheckedOutputStream out = new CheckedOutputStream(new Sink(), new Logged());
        attempt("write(7), failing sink", () -> out.write(7));
        attempt("write(b, 0, 3), failing sink", () -> out.write(new byte[3], 0, 3));
        attempt("write(b)", () -> out.write(new byte[4]));
        attempt("write(b, 1, 2)", () -> out.write(new byte[4], 1, 2));
        attempt("write(null)", () -> out.write((byte[]) null));
        attempt("write(b, -1, 0)", () -> out.write(new byte[4], -1, 0));
        attempt("write(b, 0, 9)", () -> out.write(new byte[4], 0, 9));
        attempt("flush", out::flush);
        attempt("close", out::close);
        System.out.println("  checksum " + (out.getChecksum() instanceof Logged));

        CheckedOutputStream real = new CheckedOutputStream(new ByteArrayOutputStream(), new CRC32());
        attempt("past the array", () -> real.write(new byte[4], 0, 9));
        attempt("null array", () -> real.write(null, 0, 0));
        real.write(65);
        real.write(new byte[] {66, 67});
        System.out.println("  value " + Long.toHexString(real.getChecksum().getValue()));

        attempt("null stream", () -> new CheckedOutputStream(null, new CRC32()));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        attempt("null checksum", () -> new CheckedOutputStream(bytes, null));
        attempt("write, null checksum", () -> new CheckedOutputStream(bytes, null).write(1));
        System.out.println("  the stream got " + bytes.size());
    }

    public static void main(String[] args) throws IOException {
        input();
        wholeStreams();
        output();
    }
}
