import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.zip.Adler32;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/** Native overlap contract; the JVM control uses separate output storage to derive the oracle. */
public class DeflaterOverlap {
    static byte[] data(int n) {
        byte[] result = new byte[n]; int x = 1123;
        for (int i = 0; i < n; i++) { x = x * 1664525 + 1013904223; result[i] = (byte) (i % 7 == 0 ? x >>> 24 : i % 31); }
        return result;
    }
    static void check(byte[] packed, byte[] plain, boolean raw) throws Exception {
        try (Inflater z = new Inflater(raw)) {
            z.setInput(packed); ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] piece = new byte[113];
            while (!z.finished()) {
                int n = z.inflate(piece); out.write(piece, 0, n);
                if (n == 0 && !z.finished()) throw new AssertionError("readback stalled");
            }
            if (z.getRemaining() != 0 || !Arrays.equals(out.toByteArray(), plain)) throw new AssertionError("snapshot payload");
        }
    }
    static void run(boolean control, boolean raw, int length, int room, int kind, int shift) throws Exception {
        byte[] shared = new byte[length + 1024]; System.arraycopy(data(length), 0, shared, 13, length);
        byte[] output = control ? new byte[shared.length] : shared;
        ByteBuffer from = ByteBuffer.wrap(shared, 13, length).slice();
        if (kind == 2) from = from.asReadOnlyBuffer();
        ByteBuffer to = ByteBuffer.wrap(output);
        ByteArrayOutputStream expected = new ByteArrayOutputStream(), packed = new ByteArrayOutputStream();
        try (Deflater d = new Deflater(6, raw)) {
            if (kind == 0) d.setInput(shared, 13, length); else d.setInput(from);
            d.finish();
            int calls = 0;
            while (!d.finished()) {
                if (++calls > 100000) throw new AssertionError("no finish");
                byte[] before = shared.clone();
                int start = 13 + (int) d.getBytesRead();
                int off = Math.min(output.length - room, start + shift);
                long read = d.getBytesRead(), written = d.getBytesWritten();
                int n;
                if (kind == 0) n = d.deflate(output, off, room);
                else { to.clear().limit(off + room).position(off); n = d.deflate(to); if (to.position() != off + n) throw new AssertionError("output position"); }
                int consumed = (int) (d.getBytesRead() - read);
                expected.write(before, start, consumed); packed.write(output, off, n);
                if (n != d.getBytesWritten() - written) throw new AssertionError("output count");
                if (kind != 0 && from.position() != d.getBytesRead()) throw new AssertionError("input position");
            }
            check(packed.toByteArray(), expected.toByteArray(), raw);
            Adler32 sum = new Adler32(); sum.update(expected.toByteArray());
            if (!raw && d.getAdler() != (int) sum.getValue()) throw new AssertionError("snapshot adler");
            System.out.println(raw + " " + length + " " + room + " " + kind + " " + shift + " "
                    + d.getBytesRead() + " snapshot payload/adler/counts agree");
        }
    }
    static void oneBuffer(boolean control, boolean raw) throws Exception {
        byte[] plain = data(9000);
        ByteBuffer from = ByteBuffer.wrap(plain.clone());
        ByteBuffer to = control ? ByteBuffer.allocate(9000) : from;
        try (Deflater d = new Deflater(6, raw)) {
            d.setInput(from); d.finish(); int n = d.deflate(to);
            if (!d.finished() || d.getBytesRead() != plain.length || to.position() != n) throw new AssertionError("one-buffer counts");
            byte[] packed = new byte[n]; to.get(0, packed); check(packed, plain, raw);
            Adler32 adler = new Adler32(); adler.update(plain);
            if (!raw && d.getAdler() != (int) adler.getValue()) throw new AssertionError("one-buffer adler");
            System.out.println("one buffer " + raw + " snapshot agrees");
        }
    }
    public static void main(String[] args) throws Exception {
        boolean control = args.length != 0;
        for (boolean raw : new boolean[] {false, true}) {
            for (int length : new int[] {29, 9000, 131072}) for (int kind = 0; kind < 3; kind++) {
                for (int shift : new int[] {-7, 0, 37}) {
                    run(control, raw, length, 7, kind, shift);
                    run(control, raw, length, Math.min(512, length + 128), kind, shift);
                }
            }
            oneBuffer(control, raw);
        }
    }
}
