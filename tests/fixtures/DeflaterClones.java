import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.zip.*;

/** Ending any shallow copy closes the shared resource for every copy. */
public class DeflaterClones extends Deflater implements Cloneable {
    DeflaterClones(boolean raw) { super(1, raw); }
    DeflaterClones copy() throws CloneNotSupportedException { return (DeflaterClones) super.clone(); }
    static void closed(Deflater d) {
        try { d.getBytesRead(); throw new AssertionError("alias still open"); }
        catch (IllegalStateException expected) { }
        try { d.deflate(new byte[512]); throw new AssertionError("alias wrote successor data"); }
        catch (IllegalStateException expected) { }
    }
    static byte[] encode(Deflater d, byte[] data) {
        d.setInput(data); d.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] block = new byte[512];
        while (!d.finished()) out.write(block, 0, d.deflate(block));
        return out.toByteArray();
    }
    static void decode(byte[] bytes, byte[] expected, boolean raw) throws Exception {
        try (Inflater in = new Inflater(raw)) {
            in.setInput(bytes);
            byte[] plain = new byte[expected.length + 1];
            int n = in.inflate(plain);
            if (!in.finished() || n != expected.length || !Arrays.equals(expected, Arrays.copyOf(plain, n)))
                throw new AssertionError("successor content");
        }
    }
    public static void main(String[] args) throws Exception {
        for (boolean raw : new boolean[] {false, true}) for (int order = 0; order < 6; order++) {
            int[] ending = new int[][] {{0, 1, 2}, {0, 2, 1}, {1, 0, 2}, {1, 2, 0}, {2, 0, 1}, {2, 1, 0}}[order];
            int first = ending[0];
            DeflaterClones a = new DeflaterClones(raw), b = a.copy(), c = b.copy();
            Deflater[] copies = {a, b, c};
            copies[first].end();
            try (Deflater one = new Deflater(1, raw)) {
                one.setInput(new byte[] {11, 22, 33});
                byte[] prefix = new byte[512]; int prefixLength = one.deflate(prefix);
                long consumed = one.getBytesRead();
                for (int index : ending) {
                    Deflater copy = copies[index]; closed(copy); copy.finish(); copy.end(); copy.close();
                }
                try (Deflater two = new Deflater(1, raw)) {
                    byte[] second = new byte[] {42, 43, 44, 45};
                    decode(encode(two, second), second, raw);
                    if (one.getBytesRead() != consumed) throw new AssertionError("two owners shared an engine");
                    ByteArrayOutputStream firstBytes = new ByteArrayOutputStream();
                    firstBytes.write(prefix, 0, prefixLength);
                    firstBytes.write(encode(one, new byte[] {77, 88}));
                    decode(firstBytes.toByteArray(), new byte[] {11, 22, 33, 77, 88}, raw);
                    for (int last = 2; last >= 0; last--) copies[(first + last) % 3].end();
                }
            }
            System.out.println("copies closed " + raw + " " + order);
        }
    }
}
