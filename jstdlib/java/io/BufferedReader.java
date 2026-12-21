package java.io;

import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Spliterator;
import java.util.stream.Stream;

/**
 * A reader that buffers another. A line ends at '\n', '\r' or "\r\n"; after a line that ends with
 * '\r', a following '\n' is skipped by whichever read comes next. Every method but {@link #lines}
 * and {@link #markSupported} holds {@code lock}, the wrapped reader, as the JVM's lock map shows.
 */
public class BufferedReader extends Reader {
    private static final int DEFAULT_SIZE = 8192;

    private Reader in;
    private char[] buf;
    private int pos;
    private int count;
    private int mark = -1;
    private int readAheadLimit;
    private boolean markInvalidated;
    private boolean afterCRAtMark;

    /** Skip a '\n' if it is the next char, because the last line ended with '\r'. */
    boolean afterCR;

    public BufferedReader(Reader in, int sz) {
        super(in);
        if (sz <= 0) {
            throw new IllegalArgumentException("Buffer size <= 0");
        }
        this.in = in;
        this.buf = new char[sz];
    }

    public BufferedReader(Reader in) {
        this(in, DEFAULT_SIZE);
    }

    private void ensureOpen() throws IOException {
        if (in == null) {
            throw new IOException("Stream closed");
        }
    }

    /**
     * Refills the buffer after it is used up, keeping the marked chars while the mark is within
     * its read-ahead limit. Returns false at end of input.
     */
    private boolean fill() throws IOException {
        int dst = 0;
        if (mark >= 0) {
            int kept = pos - mark;
            if (kept >= readAheadLimit) {
                mark = -1;
                markInvalidated = true;
            } else {
                if (readAheadLimit > buf.length) {
                    char[] larger = new char[readAheadLimit];
                    System.arraycopy(buf, mark, larger, 0, kept);
                    buf = larger;
                } else {
                    System.arraycopy(buf, mark, buf, 0, kept);
                }
                mark = 0;
                dst = kept;
            }
        }
        pos = dst;
        count = dst;
        int n;
        do {
            n = in.read(buf, dst, buf.length - dst);
        } while (n == 0);
        if (n > 0) {
            count = dst + n;
            return true;
        }
        return false;
    }

    private boolean available() throws IOException {
        return pos < count || fill();
    }

    /** Drops a '\n' that ends a "\r\n" pair whose '\r' ended the last line. */
    private boolean skipPendingLF() throws IOException {
        if (afterCR) {
            afterCR = false;
            if (!available()) {
                return false;
            }
            if (buf[pos] == '\n') {
                pos++;
            }
        }
        return available();
    }

    @Override
    public int read() throws IOException {
        synchronized (lock) {
            ensureOpen();
            if (!skipPendingLF()) {
                return -1;
            }
            return buf[pos++];
        }
    }

    @Override
    public int read(char[] cbuf, int off, int len) throws IOException {
        synchronized (lock) {
            Objects.checkFromIndexSize(off, len, cbuf.length);
            ensureOpen();
            if (len == 0) {
                return 0;
            }
            int n = readOnce(cbuf, off, len);
            if (n <= 0) {
                return n;
            }
            while (n < len && in.ready()) {
                int k = readOnce(cbuf, off + n, len - n);
                if (k <= 0) {
                    break;
                }
                n += k;
            }
            return n;
        }
    }

    private int readOnce(char[] cbuf, int off, int len) throws IOException {
        if (pos >= count && len >= buf.length && mark < 0 && !afterCR) {
            return in.read(cbuf, off, len);
        }
        if (!skipPendingLF()) {
            return -1;
        }
        int n = Math.min(len, count - pos);
        System.arraycopy(buf, pos, cbuf, off, n);
        pos += n;
        return n;
    }

    public String readLine() throws IOException {
        synchronized (lock) {
            ensureOpen();
            if (!skipPendingLF()) {
                return null;
            }
            StringBuilder line = new StringBuilder();
            while (true) {
                int start = pos;
                while (pos < count) {
                    char c = buf[pos];
                    if (c == '\n' || c == '\r') {
                        line.append(buf, start, pos - start);
                        pos++;
                        if (c == '\r') {
                            if (pos < count) {
                                if (buf[pos] == '\n') {
                                    pos++;
                                }
                            } else {
                                afterCR = true;
                            }
                        }
                        return line.toString();
                    }
                    pos++;
                }
                line.append(buf, start, pos - start);
                if (!fill()) {
                    return line.toString();
                }
            }
        }
    }

    @Override
    public long skip(long n) throws IOException {
        synchronized (lock) {
            if (n < 0L) {
                throw new IllegalArgumentException("skip value is negative");
            }
            ensureOpen();
            long left = n;
            while (left > 0) {
                if (!skipPendingLF()) {
                    break;
                }
                int k = (int) Math.min(left, count - pos);
                pos += k;
                left -= k;
            }
            return n - left;
        }
    }

    @Override
    public boolean ready() throws IOException {
        synchronized (lock) {
            ensureOpen();
            if (afterCR) {
                if (pos >= count && in.ready()) {
                    fill();
                }
                if (pos < count) {
                    afterCR = false;
                    if (buf[pos] == '\n') {
                        pos++;
                    }
                }
            }
            return pos < count || in.ready();
        }
    }

    @Override
    public boolean markSupported() {
        return true;
    }

    @Override
    public void mark(int readAheadLimit) throws IOException {
        synchronized (lock) {
            if (readAheadLimit < 0) {
                throw new IllegalArgumentException("Read-ahead limit < 0");
            }
            ensureOpen();
            this.readAheadLimit = readAheadLimit;
            this.mark = pos;
            this.markInvalidated = false;
            this.afterCRAtMark = afterCR;
        }
    }

    @Override
    public void reset() throws IOException {
        synchronized (lock) {
            ensureOpen();
            if (mark < 0) {
                throw new IOException(markInvalidated ? "Mark invalid" : "Stream not marked");
            }
            pos = mark;
            afterCR = afterCRAtMark;
        }
    }

    @Override
    public void close() throws IOException {
        synchronized (lock) {
            if (in == null) {
                return;
            }
            try {
                in.close();
            } finally {
                in = null;
                buf = null;
            }
        }
    }

    /** Reads each line when the stream asks for it. */
    public Stream<String> lines() {
        return Stream.__jrtFromIterator(() -> new Iterator<String>() {
            private String line;

            @Override
            public boolean hasNext() {
                if (line == null) {
                    try {
                        line = readLine();
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                }
                return line != null;
            }

            @Override
            public String next() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                String next = line;
                line = null;
                return next;
            }
        }, Spliterator.ORDERED | Spliterator.NONNULL);
    }
}
