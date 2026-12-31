package java.util.zip;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

/**
 * Reads the compressed form of the data in another stream. Which calls reach the compressor and
 * that stream, and in which order, is pinned by fixture DeflaterStreams. Input that the
 * compressor will never take ends in an IOException (fixture DeflaterStreamsEnded).
 */
public class DeflaterInputStream extends FilterInputStream {
    // No source or override runs while built-in compression holds this.
    private final Object streamLock = new Object();

    private static final int DEFAULT_SIZE = 512;
    private static final int SKIP_SIZE = 512;

    protected final Deflater def;
    protected final byte[] buf;     // input read from the other stream

    private boolean ownsDeflater;   // close() ends a compressor that the stream made itself
    private boolean closed;
    private boolean sawEnd;         // a read has given -1, which only available() remembers

    public DeflaterInputStream(InputStream in, Deflater defl, int bufLen) {
        super(in);
        Objects.requireNonNull(in);
        Objects.requireNonNull(defl);
        if (bufLen <= 0) {
            throw new IllegalArgumentException("Buffer size < 1");
        }
        def = defl;
        buf = new byte[bufLen];
    }

    public DeflaterInputStream(InputStream in, Deflater defl) {
        this(in, defl, DEFAULT_SIZE);
    }

    public DeflaterInputStream(InputStream in) {
        this(in, new Deflater());
        ownsDeflater = true;
    }

    @Override
    public int read() throws IOException {
        var one = new byte[1];
        return read(one, 0, 1) == -1 ? -1 : one[0] & 0xff;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        streamBarrier();
        ensureOpen();
        // The message and the order of the checks: fixture DeflaterStreams.
        Objects.requireNonNull(b, "Null buffer for read");
        Objects.checkFromIndexSize(off, len, b.length);
        if (len == 0) {
            return 0;
        }
        int got = 0;
        while (got < len) {
            int count = compress(b, off + got, len - got);
            if (count < 0) {
                break;
            }
            got += count;
        }
        if (got > 0) {
            return got;
        }
        if (def.holdsDeadInput()) {
            throw new IOException("read beyond end of stream");
        }
        sawEnd = true;
        return -1;
    }

    /**
     * Makes the next compressed bytes: input for the compressor if it wants some, then one step
     * into the range. Gives their number, which may be 0, or -1 when no more can be made.
     */
    private int compress(byte[] b, int off, int len) throws IOException {
        if (def.finished()) {
            return -1;
        }
        if (def.needsInput()) {
            fill();
        }
        int count;
        boolean stuck;
        Deflater compressor = def;
        if (compressor.getClass() == Deflater.class) {
            synchronized (streamLock) {
                count = compressor.deflate(b, off, len);
                stuck = count == 0 && compressor.holdsDeadInput();
            }
        } else {
            count = compressor.deflate(b, off, len);
            stuck = count == 0 && compressor.holdsDeadInput();
        }
        return stuck ? -1 : count;
    }

    /** One read of the other stream for the compressor. Its end asks the compressor to finish. */
    private void fill() throws IOException {
        int count = in.read(buf, 0, buf.length);
        if (count < 0) {
            def.finish();
        } else if (count > 0) {
            def.setInput(buf, 0, count);
        }
    }

    @Override
    public long skip(long n) throws IOException {
        streamBarrier();
        if (n < 0) {
            throw new IllegalArgumentException("negative skip length");
        }
        ensureOpen();
        // The implementation note's limit for one call.
        long wanted = Math.min(n, Integer.MAX_VALUE);
        var unwanted = new byte[SKIP_SIZE];
        long skipped = 0;
        while (skipped < wanted) {
            int count = read(unwanted, 0, (int) Math.min(wanted - skipped, SKIP_SIZE));
            if (count == -1) {
                break;
            }
            skipped += count;
        }
        return skipped;
    }

    @Override
    public int available() throws IOException {
        streamBarrier();
        ensureOpen();
        return sawEnd ? 0 : 1;
    }

    /** The stream counts as closed from the start, also when closing the other stream fails. */
    @Override
    public void close() throws IOException {
        streamBarrier();
        if (closed) {
            return;
        }
        closed = true;
        if (ownsDeflater) {
            def.end();
        }
        in.close();
    }

    @Override
    public boolean markSupported() {
        return false;
    }

    @Override
    public void mark(int limit) {}

    @Override
    public void reset() throws IOException {
        throw new IOException("mark/reset not supported");
    }

    private void streamBarrier() {
        synchronized (streamLock) { }
    }

    private void ensureOpen() throws IOException {
        if (closed) {
            throw new IOException("Stream closed");
        }
    }
}
