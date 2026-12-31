import java.util.zip.Deflater;
import java.util.zip.Inflater;
import java.util.Arrays;

/** Abandonment, collection, task switching, and continued use after constructor allocation failure. */
public class DeflaterLifetime {
    static final byte[] INPUT = new byte[20000];

    static long compress(boolean end) throws Exception {
        Deflater d = new Deflater();
        d.setInput(INPUT);
        d.finish();
        byte[] packed = new byte[40000];
        int at = 0;
        while (!d.finished()) at += d.deflate(packed, at, packed.length - at);
        long read = d.getBytesRead();
        if (read != INPUT.length || d.getBytesWritten() != at) throw new AssertionError("counts");
        try (Inflater z = new Inflater()) {
            z.setInput(packed, 0, at);
            byte[] plain = new byte[INPUT.length + 1];
            int n = z.inflate(plain);
            if (!z.finished() || !Arrays.equals(INPUT, Arrays.copyOf(plain, n))) throw new AssertionError("readback");
        }
        if (end) d.end();
        return read;
    }

    static void pressure() throws Exception {
        Deflater[] retained = new Deflater[64];
        boolean refused = false;
        try {
            for (int i = 0; i < retained.length; i++) retained[i] = new Deflater();
        } catch (OutOfMemoryError e) {
            refused = true;
        } finally {
            for (int i = 0; i < retained.length; i++) {
                if (retained[i] != null) retained[i].end();
                retained[i] = null;
            }
        }
        System.gc();
        boolean recovered = compress(true) == INPUT.length;
        if (!refused || !recovered) throw new AssertionError("constructor heap pressure/recovery");
        System.out.println("constructor refused " + refused + " recovered " + recovered);
    }

    public static void main(String[] args) throws Exception {
        for (int i = 0; i < INPUT.length; i++) INPUT[i] = (byte) (i % 31);
        if (args.length != 0 && args[0].equals("pressure")) { pressure(); return; }
        boolean large = args.length != 0 && args[0].equals("abandon");
        boolean abandonOnly = large || args.length != 0 && args[0].equals("small");
        long total = 0;
        for (int i = 0; i < (large ? 10000 : 300); i++) {
            total += compress(false);
            if (!abandonOnly && i % 13 == 0) System.gc();
        }
        System.out.println("abandoned input " + total);
        if (abandonOnly) return;
        long[] result = new long[128];
        for (int batch = 0; batch < 8; batch++) {
            Thread[] tasks = new Thread[16];
            for (int i = 0; i < tasks.length; i++) {
                int index = batch * tasks.length + i;
                tasks[i] = Thread.ofVirtual().start(() -> {
                    try { result[index] = compress(index % 2 == 0); }
                    catch (Exception e) { throw new AssertionError(e); }
                });
            }
            for (Thread task : tasks) task.join();
        }
        total = 0;
        for (long value : result) {
            if (value != INPUT.length) throw new AssertionError("task did not compress its input");
            total += value;
        }
        System.out.println("task input " + total);
    }
}
