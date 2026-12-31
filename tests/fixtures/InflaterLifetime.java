import java.util.Arrays;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/** Inflater lifetime, overlapping ranges, and turns while a call owns its stream. */
public class InflaterLifetime {
    static volatile boolean stop;
    static volatile long turns;

    static byte[] pack(byte[] data, boolean raw) {
        try (Deflater d = new Deflater(1, raw)) {
            byte[] bytes = new byte[data.length + 65536];
            d.setInput(data);
            d.finish();
            int n = d.deflate(bytes);
            if (!d.finished()) throw new AssertionError("packing");
            return Arrays.copyOf(bytes, n);
        }
    }

    static void reuse(boolean raw) throws Exception {
        byte[] data = new byte[24000];
        for (int i = 0; i < data.length; i++) data[i] = (byte) (i % 173);
        byte[] packed = pack(data, raw);
        for (int room : new int[] {0, 1, 8191, 8192, 8193, data.length}) {
            try (Inflater z = new Inflater(raw)) {
                z.setInput(packed);
                byte[] out = new byte[data.length];
                int n = z.inflate(out, 0, room);
                if (!Arrays.equals(data, 0, n, out, 0, n)) throw new AssertionError("prefix");
                System.out.println(room + " " + n + " " + z.finished() + " " + z.getBytesWritten());
            }
            try (Inflater z = new Inflater(raw)) {
                // Only the first two input bytes overlap, after the decoder has consumed them.
                byte[] both = new byte[data.length + packed.length + 1];
                int start = data.length - 2;
                System.arraycopy(packed, 0, both, start, packed.length);
                z.setInput(both, start, packed.length + 1);
                int n = z.inflate(both, 0, data.length);
                if (!Arrays.equals(data, Arrays.copyOf(both, n))) throw new AssertionError("overlap");
                System.out.println(n + " " + z.finished() + " " + z.getRemaining() + " " + z.getAdler());
            }
            try (Inflater bad = new Inflater(raw)) {
                bad.setInput(new byte[] {-1, -1});
                bad.inflate(new byte[1]);
                throw new AssertionError("damage");
            } catch (DataFormatException expected) {
                System.out.println(expected.getMessage());
            }
        }
    }

    static void turns() throws Exception {
        byte[] data = new byte[32 << 20];
        byte[] packed = pack(data, false);
        Arrays.fill(data, (byte) 1);
        Thread peer = Thread.ofVirtual().start(() -> {
            while (!stop) {
                turns++;
                Thread.yield();
            }
        });
        try (Inflater z = new Inflater()) {
            while (turns == 0) Thread.yield();
            long before = turns;
            int n = 0;
            // On a busy machine the JVM's other thread can miss one call. Nothing here yields.
            for (int i = 0; i < 100 && turns == before; i++) {
                z.reset();
                z.setInput(packed);
                n = z.inflate(data);
                if (!z.finished() || n != data.length) throw new AssertionError("result");
            }
            if (turns == before) throw new AssertionError("progress");
            System.out.println(n + " " + z.getBytesWritten() + " " + z.getAdler());
        } finally {
            stop = true;
            peer.join();
        }
    }

    // Native only. The Java heap limit does not cover a JVM's external engine.
    static void pressure() throws Exception {
        Inflater[] live = new Inflater[256];
        boolean refused = false;
        try {
            for (int i = 0; i < live.length; i++) live[i] = new Inflater();
        } catch (OutOfMemoryError e) {
            refused = true;
        }
        if (!refused || live[0] == null) throw new AssertionError("heap accounting");
        Arrays.fill(live, null);
        System.gc();
        byte[] original = new byte[32768];
        new java.util.Random(1150).nextBytes(original);
        byte[] packed = pack(original, false);
        for (int i = 0; i < live.length; i++) {
            Inflater z = new Inflater();
            byte[] both = Arrays.copyOf(packed, packed.length);
            z.setInput(both);
            if (z.inflate(both, 1, original.length) != original.length || !z.finished()
                    || !Arrays.equals(original, 0, original.length, both, 1, original.length + 1)) {
                throw new AssertionError("abandoned or overlapping");
            }
        }
    }

    public static void main(String[] args) throws Exception {
        if (System.getenv("INFLATER_PRESSURE") != null) {
            pressure();
            return;
        }
        reuse(false);
        reuse(true);
        turns();
    }
}
