package java.util.zip;

import brolga.internal.ZipCompressor;
import java.nio.ByteBuffer;
import java.nio.ReadOnlyBufferException;
import java.util.Objects;

/**
 * Compresses data into the zlib or raw deflate format. {@link ZipCompressor} does all the compressing and
 * counts the bytes. This class holds the caller's input and settings and reports the outcome as
 * the JDK does (probes DeflaterCalls and tests/deflate-compare).
 */
public class Deflater implements AutoCloseable {
    public static final int DEFLATED = 8;
    public static final int NO_COMPRESSION = 0;
    public static final int BEST_SPEED = 1;
    public static final int BEST_COMPRESSION = 9;
    public static final int DEFAULT_COMPRESSION = -1;
    public static final int FILTERED = 1;
    public static final int HUFFMAN_ONLY = 2;
    public static final int DEFAULT_STRATEGY = 0;
    public static final int NO_FLUSH = 0;
    public static final int SYNC_FLUSH = 2;
    public static final int FULL_FLUSH = 3;

    private static final ByteBuffer NO_INPUT = ByteBuffer.allocate(0);

    // Keeps one thread's call from running into another's. It is not the Deflater's own monitor:
    // the caller may hold that one, and other threads' calls still run (fixture DeflaterCalls).
    private static final class State {
        ZipCompressor stream;
        State(ZipCompressor stream) { this.stream = stream; }
    }

    private final State state;
    // What is left to compress, from position to limit: the caller's buffer, or its array wrapped.
    private ByteBuffer input = NO_INPUT;
    private int level;
    private int strategy = DEFAULT_STRATEGY;
    private boolean settingsChanged;        // the engine has yet to take over level and strategy
    private boolean finishing;
    private boolean streamFinished;         // a stream over this has begun its finish
    private boolean finished;

    public Deflater(int level, boolean nowrap) {
        if (!validLevel(level)) {
            throw new IllegalArgumentException();
        }
        this.level = level;
        state = new State(ZipCompressor.acquire(level, strategy, nowrap));
    }

    public Deflater(int level) {
        this(level, false);
    }

    public Deflater() {
        this(DEFAULT_COMPRESSION, false);
    }

    public void setInput(byte[] input, int off, int len) {
        ByteRange.check(input, off, len);
        synchronized (state) {
            this.input = ByteBuffer.wrap(input, off, len);
        }
    }

    public void setInput(byte[] input) {
        setInput(input, 0, input.length);
    }

    public void setInput(ByteBuffer input) {
        Objects.requireNonNull(input);
        synchronized (state) {
            this.input = input;
        }
    }

    public void setDictionary(byte[] dictionary, int off, int len) {
        ByteRange.check(dictionary, off, len);
        synchronized (state) {
            give(dictionary, off, len);
        }
    }

    public void setDictionary(byte[] dictionary) {
        setDictionary(dictionary, 0, dictionary.length);
    }

    public void setDictionary(ByteBuffer dictionary) {
        synchronized (state) {
            int position = dictionary.position();
            int len = dictionary.remaining();
            give(ByteBuffer.__jrtArray(dictionary), ByteBuffer.__jrtArrayOffset(dictionary) + position, len);
            // only a dictionary that was taken is consumed
            dictionary.position(position + len);
        }
    }

    private void give(byte[] array, int start, int len) {
        ZipCompressor open = open();
        if (open.setDictionary(array, start, len) != ZipCompressor.Z_OK) {
            throw new IllegalArgumentException();
        }
    }

    // A change of level or strategy is only noted here. The next deflate call hands it to the
    // engine, which may first have to compress what it holds with the old settings.

    public void setStrategy(int strategy) {
        if (strategy < DEFAULT_STRATEGY || strategy > HUFFMAN_ONLY) {
            throw new IllegalArgumentException();
        }
        synchronized (state) {
            settingsChanged |= this.strategy != strategy;
            this.strategy = strategy;
        }
    }

    public void setLevel(int level) {
        if (!validLevel(level)) {
            throw new IllegalArgumentException("invalid compression level");
        }
        synchronized (state) {
            settingsChanged |= this.level != level;
            this.level = level;
        }
    }

    private static boolean validLevel(int level) {
        return level == DEFAULT_COMPRESSION || level >= NO_COMPRESSION && level <= BEST_COMPRESSION;
    }

    public boolean needsInput() {
        synchronized (state) {
            return !input.hasRemaining();
        }
    }

    public void finish() {
        synchronized (state) {
            finishing = true;
        }
    }

    public boolean finished() {
        synchronized (state) {
            return finished;
        }
    }

    public int deflate(byte[] output, int off, int len) {
        return deflate(output, off, len, NO_FLUSH);
    }

    public int deflate(byte[] output) {
        return deflate(output, 0, output.length, NO_FLUSH);
    }

    public int deflate(ByteBuffer output) {
        return deflate(output, NO_FLUSH);
    }

    public int deflate(byte[] output, int off, int len, int flush) {
        ByteRange.check(output, off, len);
        checkFlush(flush);
        synchronized (state) {
            return run(output, off, len, flush);
        }
    }

    public int deflate(ByteBuffer output, int flush) {
        if (output.isReadOnly()) {
            throw new ReadOnlyBufferException();
        }
        checkFlush(flush);
        synchronized (state) {
            int position = output.position();
            int len = output.remaining();
            int written = run(ByteBuffer.__jrtArray(output),
                    ByteBuffer.__jrtArrayOffset(output) + position, len, flush);
            output.position(position + written);
            return written;
        }
    }

    private static void checkFlush(int flush) {
        if (flush != NO_FLUSH && flush != SYNC_FLUSH && flush != FULL_FLUSH) {
            throw new IllegalArgumentException();
        }
    }

    /**
     * One call of zlib: of deflateParams when the settings have changed, else of deflate. Only a
     * deflateParams that succeeds takes the change over, and one that compresses nothing more.
     */
    private int run(byte[] array, int off, int len, int flush) {
        ZipCompressor open = open();
        ByteBuffer from = input;
        open.input = ByteBuffer.__jrtArray(from);
        open.nextIn = ByteBuffer.__jrtArrayOffset(from) + from.position();
        open.availIn = from.remaining();
        open.output = array;
        open.nextOut = off;
        open.availOut = len;

        boolean settings = settingsChanged;
        boolean completed = false;
        try {
            int result = settings ? open.params(level, strategy)
                    : open.deflate(finishing ? ZipCompressor.Z_FINISH : flush);
            int consumed = from.remaining() - open.availIn;
            int written = len - open.availOut;
            if (result == ZipCompressor.Z_STREAM_ERROR) throw new InternalError(open.msg);
            if (settings) settingsChanged = result != ZipCompressor.Z_OK;
            else if (result == ZipCompressor.Z_STREAM_END) finished = true;
            from.position(from.position() + consumed);
            completed = true;
            return written;
        } finally {
            open.clearReferences();
            if (!completed) open.failed();
        }
    }

    public int getAdler() {
        synchronized (state) {
            return open().adler;
        }
    }

    public int getTotalIn() {
        return (int) getBytesRead();
    }

    public long getBytesRead() {
        synchronized (state) {
            return open().totalIn;
        }
    }

    public int getTotalOut() {
        return (int) getBytesWritten();
    }

    public long getBytesWritten() {
        synchronized (state) {
            return open().totalOut;
        }
    }

    public void reset() {
        synchronized (state) {
            open().reset();
            input = NO_INPUT;
            finishing = false;
            streamFinished = false;
            finished = false;
        }
    }

    public void end() {
        synchronized (state) {
            // a second call leaves alone what was set since the first
            if (state.stream != null) {
                ZipCompressor ended = state.stream;
                state.stream = null;
                input = NO_INPUT;
                ended.release();
            }
        }
    }

    public void close() {
        end();
    }

    /** Whether end() was called. */
    boolean ended() {
        synchronized (state) {
            return state.stream == null;
        }
    }

    /** A stream over this compressor begins to finish it. A reset undoes that. */
    void streamFinishes() {
        synchronized (state) {
            streamFinished = true;
        }
    }

    /** Whether a stream may no longer write: it began to finish, or the last block has begun. */
    boolean closedToStreams() {
        synchronized (state) {
            return streamFinished || state.stream != null && state.stream.pastLastBlock();
        }
    }

    /** Whether there is input that no deflate call would ever take. */
    boolean holdsDeadInput() {
        synchronized (state) {
            return state.stream != null && !finished && state.stream.pastLastBlock() && input.hasRemaining();
        }
    }

    private ZipCompressor open() {
        if (state.stream == null) {
            throw new IllegalStateException("Deflater has been closed");
        }
        return state.stream;
    }
}
