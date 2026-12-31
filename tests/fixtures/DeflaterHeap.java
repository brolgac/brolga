import java.util.Arrays;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/** Native-only heap charging: the JDK keeps its engine outside the Java heap. */
public class DeflaterHeap {
    static final byte[] INPUT = new byte[20000];

    static void compress(boolean close) throws Exception {
        Deflater d = new Deflater();
        d.setInput(INPUT); d.finish();
        byte[] packed = new byte[40000]; int at = 0;
        while (!d.finished()) at += d.deflate(packed, at, packed.length - at);
        if (d.getBytesRead() != INPUT.length || d.getBytesWritten() != at) throw new AssertionError("counts");
        try (Inflater z = new Inflater()) {
            z.setInput(packed, 0, at);
            byte[] plain = new byte[INPUT.length + 1]; int n = z.inflate(plain);
            if (!z.finished() || !Arrays.equals(INPUT, Arrays.copyOf(plain, n))) throw new AssertionError("readback");
        }
        if (close) d.end();
    }

    static void pressure() throws Exception {
        Deflater[] retained = new Deflater[64]; boolean refused = false;
        try {
            for (int i = 0; i < retained.length; i++) retained[i] = new Deflater();
        } catch (OutOfMemoryError e) { refused = true; }
        finally {
            for (int i = 0; i < retained.length; i++) {
                if (retained[i] != null) retained[i].end();
                retained[i] = null;
            }
        }
        if (!refused) throw new AssertionError("constructor did not charge the heap");
        System.gc(); compress(true);
        System.out.println("constructor refused and recovered");
    }

    public static void main(String[] args) throws Exception {
        for (int i = 0; i < INPUT.length; i++) INPUT[i] = (byte) (i % 31);
        if ("pressure".equals(System.getenv("DEFLATER_HEAP_MODE"))) pressure();
        else {
            for (int i = 0; i < 300; i++) compress(false);
            System.out.println("abandoned streams recovered");
        }
    }
}
