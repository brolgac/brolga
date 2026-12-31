package brolga.internal;

import static brolga.internal.CompressionArgs.*;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.zip.Adler32;

/** GC-owned compression storage, reusable only after its Java owner has ended. */
public final class ZipCompressor {
    public static final int Z_OK = CompressionArgs.Z_OK;
    public static final int Z_STREAM_END = CompressionArgs.Z_STREAM_END;
    public static final int Z_STREAM_ERROR = CompressionArgs.Z_STREAM_ERROR;
    public static final int Z_BUF_ERROR = CompressionArgs.Z_BUF_ERROR;
    public static final int Z_FINISH = CompressionArgs.Z_FINISH;

    private static final int[] CONFIG = configuration();
    private static final Object CACHE_LOCK = new Object();
    private static WeakReference<ZipCompressor> raw;
    private static WeakReference<ZipCompressor> wrapped;

    public byte[] input;
    public byte[] output;
    public int nextIn, availIn, nextOut, availOut;
    public int adler = 1;
    public long totalIn, totalOut;
    public String msg = "stream error";

    private final int[] args = new int[ARGS_COUNT];
    private final byte[] storage;
    private final byte[] scratchOut;
    private final boolean nowrap;
    private final WeakReference<ZipCompressor> idle;
    private boolean last;
    private boolean finished;
    private boolean calledWithOutput;
    private boolean healthy = true;
    private int level, strategy;

    private static native void configure(int[] config);
    private static native int initialize(byte[] storage, int level, int strategy, boolean nowrap);
    private static native int compress(byte[] storage, byte[] input, byte[] output, int[] args, int flush);
    private static native int parameters(byte[] storage, byte[] output, int[] args, int level, int strategy);
    private static native int dictionary(byte[] storage, byte[] dictionary, int[] args, int originalLength, boolean nowrap);
    private static native int resetEngine(byte[] storage, int[] args, int level, int strategy);
    private static native int endEngine(byte[] storage);
    private static native void turn();

    private static int[] configuration() {
        int[] config = new int[CONFIG_COUNT]; configure(config); return config;
    }
    private static void giveTurn() { if (Threads.cooperative()) turn(); }

    // Large calls use an eight-millisecond budget, after clearing native borrows.
    private static long giveTurn(long deadline) {
        if (Threads.cooperative()) {
            turn();
            if (System.nanoTime() >= deadline) {
                Thread.yield();
                return System.nanoTime() + 8000000;
            }
        }
        return deadline;
    }

    public static ZipCompressor acquire(int level, int strategy, boolean nowrap) {
        ZipCompressor found;
        synchronized (CACHE_LOCK) {
            WeakReference<ZipCompressor> slot = nowrap ? raw : wrapped;
            found = slot == null ? null : slot.get();
            if (nowrap) raw = null; else wrapped = null;
        }
        if (found == null) return new ZipCompressor(level, strategy, nowrap);
        found.reset(level, strategy);
        return found;
    }

    private ZipCompressor(int level, int strategy, boolean nowrap) {
        this.nowrap = nowrap;
        this.level = level == -1 ? 6 : level;
        this.strategy = strategy;
        storage = new byte[CONFIG[STORAGE_BYTES]];
        scratchOut = new byte[CONFIG[PIECE_BYTES]];
        idle = new WeakReference<>(this);
        if (initialize(storage, level, strategy, nowrap) != Z_OK) {
            healthy = false;
            throw new InternalError("compression storage initialization failed");
        }
    }

    public void release() {
        clearReferences();
        // An exceptional call is discarded.
        if (!healthy) return;
        synchronized (CACHE_LOCK) { if (nowrap) raw = idle; else wrapped = idle; }
    }

    public void failed() { healthy = false; }

    public void clearReferences() {
        input = output = null;
    }

    public void reset() { reset(level, strategy); }

    private void reset(int level, int strategy) {
        clearReferences();
        nextIn = availIn = nextOut = availOut = 0;
        Arrays.fill(args, 0);
        boolean completed = false;
        try {
            int result;
            if (finished) result = resetEngine(storage, args, level, strategy);
            else {
                // An unfinished stream is opened anew, in the same array.
                endEngine(storage);
                result = initialize(storage, level, strategy, nowrap);
                args[ADLER] = 1;
            }
            if (result != Z_OK) throw new InternalError(msg);
            this.level = level == -1 ? 6 : level; this.strategy = strategy;
            totalIn = totalOut = 0; adler = args[ADLER]; last = finished = calledWithOutput = false;
            msg = "stream error";
            healthy = true; completed = true;
        } finally { if (!completed) healthy = false; }
    }

    public boolean pastLastBlock() { return last; }

    public int setDictionary(byte[] array, int off, int len) {
        boolean completed = false;
        try {
            Adler32 check = new Adler32();
            for (int at = 0; at < len;) {
                int n = Math.min(CONFIG[PIECE_BYTES], len - at);
                check.update(array, off + at, n);
                at += n; giveTurn();
            }
            int window = CONFIG[WINDOW_BYTES];
            int tail = Math.min(window, len);
            byte[] history = new byte[len >= window ? 2 * window : tail];
            int start = history.length - tail;
            System.arraycopy(array, off + len - tail, history, start, tail);
            args[INPUT_OFFSET] = 0; args[INPUT_REMAINING] = history.length;
            args[ADLER] = (int) check.getValue();
            int result = dictionary(storage, history, args, len, nowrap);
            adler = args[ADLER]; last = args[LAST] != 0;
            if (result < 0 && result != Z_BUF_ERROR) healthy = false;
            completed = true; return result;
        } finally { if (!completed) healthy = false; }
    }

    private static int parameterGroup(int level) { return level == 0 ? 0 : level <= 3 ? 1 : 2; }

    public int params(int requestedLevel, int requestedStrategy) {
        int nextLevel = requestedLevel == -1 ? 6 : requestedLevel;
        boolean flush = requestedStrategy != strategy || parameterGroup(level) != parameterGroup(nextLevel);
        if (last) {
            if (flush) { healthy = false; return Z_STREAM_ERROR; }
            level = nextLevel; return Z_OK;
        }
        if (flush && calledWithOutput) {
            int result = run(false, Z_BLOCK, nextLevel, requestedStrategy);
            if (result == Z_STREAM_ERROR) return result;
            if (availIn != 0) return Z_BUF_ERROR;
        }
        int remaining = availIn, result;
        availIn = 0;
        try { result = run(true, 0, nextLevel, requestedStrategy); }
        finally { availIn = remaining; }
        if (result == Z_OK) { level = nextLevel; strategy = requestedStrategy; }
        return result;
    }

    public int deflate(int flush) { return run(false, flush, level, strategy); }

    private int run(boolean settings, int flush, int nextLevel, int nextStrategy) {
        boolean completed = false;
        try {
            boolean overlap = input == output && availIn != 0 && availOut != 0
                    && nextIn < nextOut + availOut && nextOut < nextIn + availIn;
            ArrayList<byte[]> staged = overlap ? new ArrayList<>() : null;
            int destination = nextOut;
            // Small calls finish without a turn; large calls check after each bounded input piece.
            boolean turns = availIn > 8192 || availOut > 65536;
            long deadline = 0;
            if (turns) {
                if (Threads.cooperative()) deadline = System.nanoTime() + 8000000;
            }
            int result;
            do {
                int in = Math.min(availIn, CONFIG[PIECE_BYTES]);
                int out = Math.min(availOut, CONFIG[PIECE_BYTES]);
                byte[] to = overlap ? scratchOut : output;
                args[INPUT_OFFSET] = nextIn; args[INPUT_REMAINING] = in;
                args[OUTPUT_OFFSET] = overlap ? 0 : nextOut; args[OUTPUT_REMAINING] = out;
                boolean finalPiece = in == availIn;
                result = settings ? parameters(storage, to, args, nextLevel, nextStrategy)
                        : compress(storage, input, to, args, finalPiece || last ? flush : 0);
                int consumed = in - args[INPUT_REMAINING], written = out - args[OUTPUT_REMAINING];
                // Even an empty raw NO_FLUSH call with room records a flush mode. A later
                // parameter change then gives waiting input to the old block (JVM probe).
                calledWithOutput |= !settings && out != 0;
                if (overlap && written != 0) {
                    byte[] chunk = new byte[written];
                    System.arraycopy(to, 0, chunk, 0, written); staged.add(chunk);
                }
                nextIn += consumed; availIn -= consumed;
                nextOut += written; availOut -= written;
                totalIn += consumed; totalOut += written;
                adler = args[ADLER]; last = args[LAST] != 0;
                finished |= result == Z_STREAM_END;
                if (turns && (consumed != 0 || written != 0)) deadline = giveTurn(deadline);
                if (settings && result == Z_BUF_ERROR && written != 0 && availOut != 0) continue;
                if (result != Z_OK || consumed == 0 && written == 0 || availOut == 0
                        || finalPiece && args[OUTPUT_REMAINING] != 0) break;
            } while (true);
            if (overlap) for (int i = 0; i < staged.size(); i++) {
                byte[] chunk = staged.get(i);
                System.arraycopy(chunk, 0, output, destination, chunk.length);
                destination += chunk.length; if (turns) deadline = giveTurn(deadline);
            }
            if (result < 0 && result != Z_BUF_ERROR) healthy = false;
            completed = true;
            return result;
        } finally { if (!completed) healthy = false; }
    }
}
