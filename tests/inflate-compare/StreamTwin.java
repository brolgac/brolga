import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.function.IntBinaryOperator;

/**
 * The JDK's InflaterInputStream or GZIPInputStream and ours, over equal sources, driven by the
 * same calls. After every call the outcome, the protected state and the calls made on the source
 * must agree, except as {@link #damage} says.
 */
final class StreamTwin {
    /** A source that returns what it is told to, and records the calls made on it. */
    static final class Source extends InputStream {
        private final ByteArrayInputStream data;
        private final IntBinaryOperator chunk;      // (call number, asked) -> most to return
        private final int failAt;                   // the position that throws, or -1
        private final StringBuilder log = new StringBuilder();
        private int pos;
        private int calls;
        private boolean failed;

        Source(byte[] data, IntBinaryOperator chunk, int failAt) {
            this.data = new ByteArrayInputStream(data);
            this.chunk = chunk;
            this.failAt = failAt;
        }

        private void fail() throws IOException {
            if (failAt >= 0 && pos >= failAt && !failed) {
                failed = true;
                throw new IOException("the source failed");
            }
        }

        @Override
        public int read() throws IOException {
            log.append("r;");
            fail();
            int b = data.read();
            if (b >= 0) pos++;
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            log.append("r(").append(off).append(',').append(len).append(");");
            fail();
            int n = data.read(b, off, Math.min(len, chunk.applyAsInt(calls++, len)));
            if (n > 0) pos += n;
            return n;
        }

        @Override
        public int available() {
            log.append("available;");
            return data.available();
        }

        @Override
        public long skip(long n) {
            log.append("skip(").append(n).append(");");
            return data.skip(n);
        }

        @Override
        public void close() throws IOException {
            log.append("close;");
        }

        String drain() {
            String s = log.toString();
            log.setLength(0);
            return s;
        }
    }

    /** The calls the two streams have in common, and their protected state. */
    interface Subject {
        InputStream stream();

        String state();

        /** The part of the state that says how much input the stream has taken from its source. */
        String input();

        /** The checksum of what reads have returned, where the stream keeps one. */
        default long checksum() {
            return 0;
        }

        boolean finished();

        void dictionary(byte[] dictionary);
    }

    private static String inflaterState(java.util.zip.Inflater z) {
        String s = z.needsDictionary() + " " + z.finished();
        try {
            return s + " " + z.getBytesRead() + " " + z.getBytesWritten() + " " + z.getAdler();
        } catch (IllegalStateException e) {
            return s + " closed";
        }
    }

    static final class Inflating extends java.util.zip.InflaterInputStream implements Subject {
        Inflating(InputStream in, java.util.zip.Inflater inflater, int size) {
            super(in, inflater, size);
        }

        public InputStream stream() {
            return this;
        }

        public String input() {
            return "len " + len + " " + inf.getRemaining() + " " + inf.needsInput();
        }

        public boolean finished() {
            return inf.finished();
        }

        public String state() {
            return inflaterState(inf);
        }

        public void dictionary(byte[] dictionary) {
            inf.setDictionary(dictionary);
        }
    }

    static final class Gzip extends java.util.zip.GZIPInputStream implements Subject {
        Gzip(InputStream in, int size) throws IOException {
            super(in, size);
        }

        public InputStream stream() {
            return this;
        }

        public String input() {
            return "len " + len + " " + inf.getRemaining() + " " + inf.needsInput();
        }

        public long checksum() {
            return crc.getValue();
        }

        public boolean finished() {
            return inf.finished();
        }

        public String state() {
            return "eos " + eos + " " + inflaterState(inf);
        }

        public void dictionary(byte[] dictionary) {
            inf.setDictionary(dictionary);
        }
    }

    private final Source source;
    private Subject subject;
    long calls;
    long produced;
    String thrown;

    /**
     * What the inflater threw in a skip of more than 512 bytes, or null. The JDK's skip inflates
     * into at most 512 bytes and ours into more, so the last call before the damage can have filled
     * its array in one and not in the other. From then on one of the two may ask the source for
     * more where the other does not, and answer with what that read brought, and a gzip stream's
     * crc has taken in another part of the output: the status page's row on decompression lists
     * this. Everything else must still agree.
     */
    private String damage;

    private static final String ENDED = "java.io.EOFException: Unexpected end of ZLIB input stream";
    private static final String SOURCE_FAILED = "java.io.IOException: the source failed";

    /** The count of the skip that is being compared, else 0. */
    private long skipping;

    private boolean allowed(String x, String y) {
        if (damage == null || x == null || y == null) return false;
        String other = x.equals(damage) ? y : y.equals(damage) ? x : null;
        return ENDED.equals(other) || SOURCE_FAILED.equals(other);
    }

    // A fixed limit, a limit on just the first read, or the random mode's sequence.
    record Chunk(int most, int zeroEvery, long seed) implements IntBinaryOperator {
        @Override public int applyAsInt(int i, int len) {
            if (zeroEvery == -1) return most;
            if (zeroEvery == -2) return i == 0 ? most : len;
            return zeroEvery != 0 && i % zeroEvery == 0 ? 0
                    : 1 + (int) Math.floorMod(seed * (i + 1) >>> 17, (long) most);
        }
    }

    static Chunk fixed(int n) { return new Chunk(n, -1, 0); }
    static Chunk first(int n) { return new Chunk(n, -2, 0); }

    private StreamTwin(byte[] data, boolean gzip, boolean nowrap, Chunk chunk, int failAt, int size) {
        Replay.command(Replay.Op.STREAM, gzip ? 1 : 0, nowrap ? 1 : 0,
                chunk.most(), chunk.zeroEvery(), (int) (chunk.seed() >>> 32), (int) chunk.seed(), failAt, size);
        Replay.send(data);
        source = new Source(data, chunk, failAt);
        if (gzip) {
            call(() -> {
                subject = new Gzip(source, size);
                return 0;
            });
        } else {
            subject = new Inflating(source, new java.util.zip.Inflater(nowrap), size);
        }
    }

    static StreamTwin replay() throws IOException {
        var in = Replay.in;
        boolean gzip = in.readInt() != 0;
        boolean nowrap = in.readInt() != 0;
        var chunk = new Chunk(in.readInt(), in.readInt(), in.readLong());
        int failAt = in.readInt();
        int size = in.readInt();
        return new StreamTwin(Replay.receive(), gzip, nowrap, chunk, failAt, size);
    }

    static StreamTwin gzip(byte[] data, Chunk chunk, int failAt, int size) {
        return new StreamTwin(data, true, true, chunk, failAt, size);
    }

    static StreamTwin inflate(byte[] data, boolean nowrap, Chunk chunk, int failAt, int size) {
        return new StreamTwin(data, false, nowrap, chunk, failAt, size);
    }

    boolean open() { return subject != null; }

    private interface Action {
        long run() throws Exception;
    }

    private void call(Action action) {
        calls++;
        produced = -2;
        thrown = null;
        try {
            produced = action.run();
        } catch (Exception e) {
            thrown = Twin.describe(e);
        }
        String result = thrown == null ? String.valueOf(produced) : thrown;
        String expected = Replay.oracle(result);
        if (allowed(expected, thrown)) Replay.allowed++;
        else if (!expected.equals(result)) Replay.difference("stream outcome", expected, result);

        String log = source.drain();
        if (damage == null) Replay.compare("source calls", log);
        boolean met = damage == null && skipping > 512 && thrown != null
                && thrown.startsWith("java.util.zip.ZipException: ") && !subject.finished();
        if (met) damage = thrown;
        if (subject != null) {
            Replay.compare("state", subject.state());
            if (damage == null || met) Replay.compare("input", subject.input());
            if (damage == null) Replay.compare("checksum", Long.toString(subject.checksum()));
        }
    }

    void read() {
        Replay.command(Replay.Op.BYTE);
        call(() -> subject.stream().read());
    }

    void read(int length, int off, int len) {
        Replay.command(Replay.Op.READ, length, off, len);
        byte[] b = length < 0 ? null : new byte[length];
        call(() -> subject.stream().read(b, off, len));
        Replay.buffer(b, (byte) 0);
    }

    void skip(long n) {
        Replay.command(Replay.Op.SKIP, (int) (n >>> 32), (int) n);
        skipping = n;
        call(() -> subject.stream().skip(n));
        skipping = 0;
    }

    void available() {
        Replay.command(Replay.Op.AVAILABLE);
        call(() -> subject.stream().available());
    }

    void close() {
        Replay.command(Replay.Op.CLOSE);
        call(() -> {
            subject.stream().close();
            return 0;
        });
    }

    void dictionary(byte[] dictionary) {
        Replay.command(Replay.Op.STREAM_DICT);
        Replay.send(dictionary);
        call(() -> {
            subject.dictionary(dictionary);
            return 0;
        });
    }

    void marks() {
        Replay.command(Replay.Op.MARKS);
        call(() -> subject.stream().markSupported() ? 1 : 0);
        call(() -> {
            subject.stream().mark(10);
            return 0;
        });
        call(() -> {
            subject.stream().reset();
            return 0;
        });
    }

    void readAll(int size) {
        if (!open()) return;
        for (int steps = 0; ; steps++) {
            read(size, 0, size);
            if (thrown != null || produced < 0) break;
            if (steps > 20_000_000) throw new Twin.Difference("no end");
        }
        read(size, 0, size);
        available();
        close();
    }
}
