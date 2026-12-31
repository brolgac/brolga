import java.io.ByteArrayOutputStream;
import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Random;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/** An ended engine belongs to at most one new owner, with no state from its old owner. */
public class DeflaterReuse {
    static volatile Deflater endedOwner;
    static final byte[] DATA = new byte[12000];
    static { new Random(1123).nextBytes(DATA); }

    static byte[] encode(Deflater d, int strategy) {
        d.setStrategy(strategy);
        d.setInput(DATA);
        d.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] piece = new byte[19000];
        while (!d.finished()) out.write(piece, 0, d.deflate(piece));
        if (!d.needsInput() || d.getBytesRead() != DATA.length || d.getBytesWritten() != out.size())
            throw new AssertionError("new owner counts");
        return out.toByteArray();
    }

    static void prior(Deflater d, int state, int firstLevel) {
        byte[] plain = new byte[4096], room = new byte[19000];
        switch (state) {
            case 0 -> { }
            case 1 -> d.setInput(plain);
            case 2 -> { d.setInput(plain, 0, 2048); d.deflate(room); }
            case 3, 4, 5 -> {
                d.setInput(plain);
                d.deflate(room, 0, room.length, new int[] {0, 2, 3}[state - 3]);
            }
            case 6 -> { d.setInput(plain); d.finish(); d.deflate(new byte[1]); }
            case 7 -> { d.setLevel(0); d.setStrategy(1); }
            case 8 -> d.setDictionary(DATA);
            case 9, 10 -> {
                d.setInput(plain); d.finish();
                while (!d.finished()) d.deflate(room);
                if (state == 9) {
                    d.setStrategy(2); d.setLevel(firstLevel == 0 ? 9 : 0);
                    boolean failed = false;
                    try { d.deflate(room); } catch (InternalError expected) { failed = true; }
                    if (!failed) throw new AssertionError("completed parameter change succeeded");
                }
            }
            default -> throw new AssertionError("state");
        }
    }

    static void decode(byte[] encoded, boolean raw) throws Exception {
        try (Inflater in = new Inflater(raw)) {
            in.setInput(encoded);
            byte[] plain = new byte[DATA.length + 1];
            int count = 0;
            while (!in.finished()) {
                int n = in.inflate(plain, count, plain.length - count);
                if (n == 0 && !in.finished()) throw new AssertionError("decode stalled");
                count += n;
            }
            if (count != DATA.length || !Arrays.equals(DATA, Arrays.copyOf(plain, count)))
                throw new AssertionError("decoded data");
        }
    }

    static void check(boolean raw, int state, int firstLevel, int firstStrategy,
            int level, int strategy, boolean reset) throws Exception {
        Deflater old = new Deflater(firstLevel, raw);
        old.setStrategy(firstStrategy);
        // Install the strategy for predecessors that actually compress.
        if (state >= 2 && state != 7) old.deflate(new byte[0]);
        prior(old, state, firstLevel);
        Deflater reused;
        if (reset) {
            old.setLevel(level); old.setStrategy(strategy); old.reset(); reused = old;
        } else {
            old.end(); old.end(); old.close(); reused = new Deflater(level, raw);
        }
        try (Deflater candidate = reused;
             // The first acquisition emptied the slot and remains live. This engine is new.
             Deflater fresh = new Deflater(level, raw)) {
            if (candidate.getAdler() != 1 || candidate.getBytesRead() != 0 || candidate.getBytesWritten() != 0
                    || candidate.finished() || !candidate.needsInput()) throw new AssertionError("old state");
            byte[] actual = encode(candidate, strategy), expected = encode(fresh, strategy);
            decode(actual, raw); decode(expected, raw);
            if (!Arrays.equals(actual, expected))
                throw new AssertionError("encoding " + raw + " " + state + " " + firstLevel + " "
                        + firstStrategy + " " + level + " " + strategy + " reset=" + reset);
            if (!reset) {
                try { old.deflate(new byte[9]); throw new AssertionError("old owner revived"); }
                catch (IllegalStateException expectedClosed) { }
            }
        }
    }

    static void callers() {
        System.gc();
        byte[] bytes = DATA.clone();
        ByteBuffer input = ByteBuffer.wrap(bytes).asReadOnlyBuffer();
        byte[] output = new byte[19000];
        WeakReference<byte[]> a = new WeakReference<>(bytes);
        WeakReference<ByteBuffer> b = new WeakReference<>(input);
        WeakReference<byte[]> c = new WeakReference<>(output);
        Deflater old = new Deflater();
        old.setInput(input); old.deflate(output); old.end();
        endedOwner = old;
        // Keep the acquired engine alive while collecting the previous caller's objects.
        try (Deflater next = new Deflater()) {
            bytes = null; input = null; output = null;
            System.gc(); System.gc();
            if (a.get() != null || b.get() != null || c.get() != null) throw new AssertionError("caller retained");
            encode(next, 0);
            try { endedOwner.getBytesRead(); throw new AssertionError("ended owner reopened"); }
            catch (IllegalStateException expected) { }
            endedOwner = null;
        }
    }

    public static void main(String[] args) throws Exception {
        for (boolean raw : new boolean[] {false, true}) for (int state = 0; state < 11; state++) {
            for (boolean reset : new boolean[] {false, true})
                for (int level = -1; level <= 9; level++) for (int strategy = 0; strategy <= 2; strategy++) {
                    check(raw, state, level, strategy, 6, 0, reset);
                    check(raw, state, 6, 0, level, strategy, reset);
                }
            System.out.println("reused and reset " + raw + " " + state);
        }
        callers();
        Throwable[] failures = new Throwable[2];
        Thread[] workers = new Thread[2];
        for (int i = 0; i < workers.length; i++) {
            final int worker = i;
            workers[i] = Thread.ofVirtual().start(() -> {
                try {
                    for (int turn = 0; turn < 20; turn++) check(turn % 2 == 0, (turn + worker) % 11, turn % 10, turn % 3, 6, 0, false);
                } catch (Throwable t) { failures[worker] = t; }
            });
        }
        for (Thread worker : workers) worker.join();
        for (Throwable failure : failures) if (failure != null) throw new AssertionError(failure);
        System.out.println("callers released; concurrent owners independent");
    }
}
