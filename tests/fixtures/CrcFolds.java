import java.nio.ByteBuffer;
import java.util.zip.CRC32;
import java.util.zip.CRC32C;
import java.util.zip.Checksum;

/**
 * CRC32 and CRC32C over every length up to 600 at every offset below 16, through arrays and
 * buffers, and in pieces that are by turns shorter and longer than a block of 16 bytes.
 */
public class CrcFolds {
    static final int LONGEST = 600;

    static final byte[] data = new byte[1 << 18];

    static long fold(long sum, long value) {
        return sum * 1099511628211L + value;
    }

    static void arrays(Checksum sum) {
        for (int offset = 0; offset < 16; offset++) {
            long alone = 0;
            long after = 0;
            for (int length = 0; length <= LONGEST; length++) {
                sum.reset();
                sum.update(data, offset, length);
                alone = fold(alone, sum.getValue());
                // Again, from the register that the first call left.
                sum.update(data, offset, length);
                after = fold(after, sum.getValue());
            }
            System.out.println(" offset " + offset + " " + alone + " " + after);
        }
        for (int length = 4080; length <= data.length - 16; length = length * 2 + 1) {
            sum.reset();
            sum.update(data, 3, length);
            System.out.println(" length " + length + " " + sum.getValue());
        }
    }

    static long buffered(Checksum sum, ByteBuffer buffer) {
        sum.reset();
        sum.update(buffer);
        return fold(sum.getValue(), buffer.position());
    }

    static void buffers(Checksum sum) {
        long heap = 0;
        long slice = 0;
        long readOnly = 0;
        for (int offset = 0; offset < 16; offset++) {
            for (int length = 0; length <= LONGEST; length++) {
                heap = fold(heap, buffered(sum, ByteBuffer.wrap(data, offset, length)));
                slice = fold(slice, buffered(sum, ByteBuffer.wrap(data, offset, length).slice()));
                readOnly = fold(readOnly,
                        buffered(sum, ByteBuffer.wrap(data, offset, length).asReadOnlyBuffer()));
            }
        }
        System.out.println(" heap " + heap + " slice " + slice + " read-only " + readOnly);
    }

    static void pieces(Checksum sum) {
        int[] sizes = {1, 16, 15, 17, 64, 3, 600, 0, 31, 32, 63, 65, 5, 4096, 127, 2};
        for (int first = 0; first < sizes.length; first++) {
            sum.reset();
            int at = 0;
            for (int i = first; at < data.length; i++) {
                int take = Math.min(sizes[i % sizes.length], data.length - at);
                sum.update(data, at, take);
                at += take;
                if (i % 7 == 0) {
                    sum.update(i);
                }
            }
            System.out.println(" pieces from " + first + " " + sum.getValue());
        }
    }

    public static void main(String[] args) {
        int state = 1;
        for (int i = 0; i < data.length; i++) {
            state = state * 1103515245 + 12345;
            data[i] = (byte) (state >>> 16);
        }
        for (Checksum sum : new Checksum[] {new CRC32(), new CRC32C()}) {
            System.out.println(sum.getClass().getName());
            arrays(sum);
            buffers(sum);
            pieces(sum);
        }
    }
}
