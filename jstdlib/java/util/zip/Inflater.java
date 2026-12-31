package java.util.zip;

import brolga.internal.InflateEngine;
import java.nio.ByteBuffer;
import java.nio.ReadOnlyBufferException;
import java.util.Objects;
import static brolga.internal.CompressionArgs.*;

/**
 * Decompresses data in the zlib or raw deflate format. {@link InflateEngine} does all the decoding. This
 * class holds the caller's input, counts bytes and reports the outcome as the JDK does.
 */
public class Inflater implements AutoCloseable {
    private static final byte[] NO_INPUT = new byte[0];

    // Calls exclude each other without holding the Inflater's own monitor, which is the caller's.
    private final Object lock = new Object();

    private InflateEngine stream;           // null once ended
    private byte[] input = NO_INPUT;        // the caller's array, read in place
    private ByteBuffer view;                // refilling between calls changes the input range
    private int inputStart;
    private int remaining;
    private boolean finished;
    private boolean needDictionary;
    private boolean outputFilled;           // the last call used all the room it was given
    private long bytesRead;
    private long bytesWritten;

    public Inflater(boolean nowrap) {
        stream = InflateEngine.acquire(nowrap);
    }

    public Inflater() {
        this(false);
    }

    public void setInput(byte[] input, int off, int len) {
        ByteRange.check(input, off, len);
        synchronized (lock) {
            view = null;
            this.input = input;
            inputStart = off;
            remaining = len;
        }
    }

    public void setInput(byte[] input) {
        setInput(input, 0, input.length);
    }

    public void setInput(ByteBuffer input) {
        Objects.requireNonNull(input);
        synchronized (lock) {
            this.input = ByteBuffer.__jrtArray(input);
            view = input;
        }
    }

    public void setDictionary(byte[] dictionary, int off, int len) {
        ByteRange.check(dictionary, off, len);
        synchronized (lock) {
            installDictionary(dictionary, off, len);
        }
    }

    public void setDictionary(byte[] dictionary) {
        setDictionary(dictionary, 0, dictionary.length);
    }

    public void setDictionary(ByteBuffer dictionary) {
        synchronized (lock) {
            int start = ByteBuffer.__jrtArrayOffset(dictionary) + dictionary.position();
            installDictionary(ByteBuffer.__jrtArray(dictionary), start, dictionary.remaining());
            dictionary.position(dictionary.limit());
        }
    }

    private void installDictionary(byte[] dictionary, int off, int len) {
        InflateEngine engine = open();
        if (engine.setDictionary(dictionary, off, len) != Z_OK) {
            throw new IllegalArgumentException(engine.message());
        }
        needDictionary = false;
    }

    // Wait for a call that gave another thread a turn. Streams do this before they
    // inspect their own fields, without holding a monitor across I/O or user code.
    final void awaitInflate() {
        synchronized (lock) { }
    }

    public int getRemaining() {
        synchronized (lock) {
            return view == null ? remaining : view.remaining();
        }
    }

    public boolean needsInput() {
        synchronized (lock) {
            return view == null ? remaining == 0 : !view.hasRemaining();
        }
    }

    public boolean needsDictionary() {
        synchronized (lock) {
            return needDictionary;
        }
    }

    public boolean finished() {
        synchronized (lock) {
            return finished;
        }
    }

    public int inflate(byte[] output, int off, int len) throws DataFormatException {
        ByteRange.check(output, off, len);
        synchronized (lock) {
            return expand(output, off, len, null, 0);
        }
    }

    public int inflate(ByteBuffer output) throws DataFormatException {
        if (output.isReadOnly()) throw new ReadOnlyBufferException();
        synchronized (lock) {
            int position = output.position();
            return expand(ByteBuffer.__jrtArray(output), ByteBuffer.__jrtArrayOffset(output) + position,
                    output.remaining(), output, position);
        }
    }

    private int expand(byte[] output, int off, int len, ByteBuffer destination, int destinationStart)
            throws DataFormatException {
        InflateEngine open = open();
        int position = 0;
        if (view != null) {
            position = view.position();
            inputStart = ByteBuffer.__jrtArrayOffset(view) + position;
            remaining = view.remaining();
        }
        int result = open.inflate(input, inputStart, remaining, output, off, len);

        // Counts include the bytes processed before a DataFormatException.
        int written = open.written;
        bytesRead += open.consumed;
        bytesWritten += written;
        inputStart += open.consumed;
        remaining -= open.consumed;
        if (view != null) view.position(position + open.consumed);
        if (destination != null) destination.position(destinationStart + written);

        switch (result) {
            case Z_STREAM_END:
                finished = true;
                outputFilled = false;
                return written;
            case Z_NEED_DICT:
                needDictionary = true;
                outputFilled = written == len;
                return written;
            case Z_OK:
            case Z_BUF_ERROR:
                outputFilled = written == len;
                return written;
            case Z_DATA_ERROR:
                throw new DataFormatException(open.message());
            default:
                throw new IllegalStateException("inflate returned " + result);
        }
    }

    /**
     * Whether more output may be waiting that needs no further input: zlib.h asks for another call
     * after one that left no room. A call that reaches the end of the stream clears this. A call
     * that throws leaves it, and so does {@link #reset} (probe InflaterStreamState).
     */
    boolean mayHaveOutput() {
        synchronized (lock) {
            return outputFilled;
        }
    }

    public int inflate(byte[] output) throws DataFormatException {
        return inflate(output, 0, output.length);
    }

    public int getAdler() {
        synchronized (lock) {
            return open().adler;
        }
    }

    public int getTotalIn() {
        return (int) getBytesRead();
    }

    public long getBytesRead() {
        synchronized (lock) {
            open();
            return bytesRead;
        }
    }

    public int getTotalOut() {
        return (int) getBytesWritten();
    }

    public long getBytesWritten() {
        synchronized (lock) {
            open();
            return bytesWritten;
        }
    }

    public void reset() {
        synchronized (lock) {
            open().reset();
            input = NO_INPUT;
            view = null;
            inputStart = 0;
            remaining = 0;
            finished = false;
            needDictionary = false;
            bytesRead = 0;
            bytesWritten = 0;
        }
    }

    public void end() {
        synchronized (lock) {
            // a second call leaves alone what was set since the first
            if (stream != null) {
                InflateEngine ended = stream;
                stream = null;
                ended.release();
                input = NO_INPUT;
                view = null;
                remaining = 0;
            }
        }
    }

    public void close() {
        end();
    }

    private InflateEngine open() {
        if (stream == null) {
            throw new IllegalStateException("Inflater has been closed");
        }
        return stream;
    }
}
