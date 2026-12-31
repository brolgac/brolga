package brolga.internal;

import static brolga.internal.CompressionArgs.*;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/** Only private arrays cross the native boundary during inflate. */
public final class InflateEngine {
    private static final int STORAGE = storageBytes();
    private static final EngineCache<InflateEngine> CACHE = new EngineCache<>();

    private final WeakReference<InflateEngine> idle = new WeakReference<>(this);
    private final byte[] storage = new byte[STORAGE];
    private final byte[] input = new byte[INFLATE_PIECE];
    private final byte[] output = new byte[INFLATE_PIECE];
    private final int[] args = new int[ARGS_COUNT];
    private final boolean raw;
    public int adler;
    public int consumed;
    public int written;

    private static native int storageBytes();
    private static native int initialize(byte[] storage, boolean raw);
    private static native int resetEngine(byte[] storage);
    private static native int expand(byte[] storage, byte[] input, byte[] output, int[] args);
    private static native int dictionary(byte[] storage, byte[] dictionary, int offset, int length);
    private static native int message(byte[] storage, byte[] output);

    private InflateEngine(boolean raw) {
        this.raw = raw;
        if (initialize(storage, raw) != Z_OK) throw new InternalError("inflater initialization failed");
        adler = raw ? 0 : 1;
    }

    public static InflateEngine acquire(boolean raw) {
        InflateEngine engine = CACHE.take(raw);
        if (engine == null) return new InflateEngine(raw);
        engine.reset();
        return engine;
    }

    public void release() { CACHE.put(raw, idle); }

    public void reset() {
        if (resetEngine(storage) != Z_OK) throw new InternalError("inflater reset failed");
        // InflaterCalls observes zero for raw streams, including after a reset.
        adler = raw ? 0 : 1;
    }

    public String message() {
        int n = message(storage, output);
        return n == 0 ? null : new String(output, 0, n, StandardCharsets.US_ASCII);
    }

    public int setDictionary(byte[] bytes, int offset, int length) {
        Objects.checkFromIndexSize(offset, length, bytes.length);
        return dictionary(storage, bytes, offset, length);
    }

    public int inflate(byte[] from, int start, int size, byte[] to, int off, int len) {
        consumed = written = 0;
        boolean turns = size > input.length || len > output.length;
        long deadline = turns ? EngineCache.deadline() : 0;
        // A later piece must still see its original input if this call overwrites it.
        if (from == to && size != 0 && len != 0 && start < off + len && off < start + size) {
            byte[] snapshot = new byte[size];
            for (int i = 0; i < size;) {
                int n = Math.min(input.length, size - i);
                System.arraycopy(from, start + i, snapshot, i, n);
                i += n;
                if (i < size) deadline = EngineCache.giveTurn(deadline);
            }
            from = snapshot;
            start = 0;
        }
        for (;;) {
            int in = Math.min(size - consumed, input.length);
            int out = Math.min(len - written, output.length);
            System.arraycopy(from, start + consumed, input, 0, in);
            args[INPUT_REMAINING] = in;
            args[OUTPUT_REMAINING] = out;
            int result = expand(storage, input, output, args);
            int used = in - args[INPUT_REMAINING];
            int made = out - args[OUTPUT_REMAINING];
            // A vector store can change bytes beyond the returned count. Twin compares them too.
            System.arraycopy(output, 0, to, off + written, made);
            consumed += used;
            written += made;
            if (!raw) adler = args[ADLER];
            if (result != Z_OK || used == 0 && made == 0) return result;
            // A full output may still leave a trailer to consume, even with no more room.
            boolean moreInput = used == in && consumed < size;
            boolean moreOutput = made == out && written < len;
            if (!moreInput && !moreOutput) return result;
            deadline = EngineCache.giveTurn(deadline);
        }
    }
}
