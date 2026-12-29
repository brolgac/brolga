import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.zip.CRC32;
import java.util.zip.ZipInputStream;

/**
 * What one read of a stored entry gives after a deflated one, where the inflater has input left
 * over, and what it asks of the stream underneath.
 */
public class ZipStoredReads extends ZipBytes {
    static final StringBuilder asked = new StringBuilder();

    /** Gives at most so many bytes to a read, and notes each read. */
    static final class Source extends ByteArrayInputStream {
        final int most;

        Source(byte[] bytes, int most) {
            super(bytes);
            this.most = most;
        }

        @Override
        public synchronized int read(byte[] b, int off, int len) {
            int count = super.read(b, off, Math.min(len, most));
            asked.append('[').append(len).append('>').append(count).append(']');
            return count;
        }
    }

    static byte[] data(int length) {
        byte[] data = new byte[length];
        for (int i = 0; i < length; i++) {
            data[i] = (byte) (i * 7);
        }
        return data;
    }

    public static void main(String[] args) throws Exception {
        // 471 bytes are left over when the source gives all it is asked for.
        int[] lengths = {0, 1, 100, 470, 471, 472, 983, 2000, 20000};
        for (int most : new int[] {1 << 20, 100, 7}) {
            for (int length : lengths) {
                for (boolean wrong : new boolean[] {false, true}) {
                    for (int ask : new int[] {1 << 14, 300}) {
                        read(most, length, wrong, ask, -1);
                    }
                }
            }
            // The source ends inside the entry: within the leftover, and past it.
            read(most, 471, false, 1 << 14, 512);
            read(most, 2000, false, 1 << 14, 700);
        }
    }

    static void read(int most, int length, boolean wrong, int ask, int cut) {
        byte[] bytes = zip(entry(e -> {}), entry(e -> {
            e.name = "b";
            e.method = 0;
            e.data = data(length);
            e.crcL = wrong ? 1 : -1;
        }));
        byte[] given = cut < 0 ? bytes : Arrays.copyOf(bytes, cut);
        String what = "at most " + most + ", " + length + " by " + ask
                + (wrong ? ", wrong CRC" : "") + (cut < 0 ? "" : ", cut at " + cut);
        say(what, () -> {
            var in = new ZipInputStream(new Source(given, most));
            in.getNextEntry();
            in.readAllBytes();
            in.getNextEntry();
            asked.setLength(0);
            var out = new StringBuilder();
            var sum = new CRC32();
            byte[] b = new byte[ask + 2];
            try {
                // The first reads say how the two sources are joined.
                for (int i = 0, n; (n = in.read(b, 1, ask)) >= 0; i++) {
                    sum.update(b, 1, n);
                    if (i < 8) {
                        out.append(n).append(asked).append(' ');
                    }
                    asked.setLength(0);
                }
                out.append("end");
            } catch (IOException e) {
                out.append(e.getMessage()).append(asked);
            }
            return out + " " + Long.toHexString(sum.getValue());
        });
    }
}
