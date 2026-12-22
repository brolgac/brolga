package java.util.zip;

import java.nio.ByteBuffer;

/** The Adler-32 checksum of zlib streams (RFC 1950 sections 2.2 and 9). */
public class Adler32 implements Checksum {
    private static final int MODULUS = 65521;

    // The longest run n for which both sums stay within an int before they are reduced. The second
    // one reaches at most (n + 1) * 65520 + 255 * n * (n + 1) / 2.
    private static final int RUN = 3854;

    // The second sum is the high half and the first the low half.
    private int value = 1;

    public Adler32() {}

    @Override
    public void update(int b) {
        int first = ((value & 0xffff) + (b & 0xff)) % MODULUS;
        int second = ((value >>> 16) + first) % MODULUS;
        value = second << 16 | first;
    }

    @Override
    public void update(byte[] b, int off, int len) {
        ByteRange.check(b, off, len);
        value = sum(value, b, off, len);
    }

    @Override
    public void update(ByteBuffer buffer) {
        // A buffer with no array to read goes through update(byte[], int, int), overrides included.
        if (!buffer.hasArray()) {
            Checksum.super.update(buffer);
            return;
        }
        int position = buffer.position();
        int limit = buffer.limit();
        value = sum(value, buffer.array(), buffer.arrayOffset() + position, limit - position);
        buffer.position(limit);
    }

    @Override
    public void reset() {
        value = 1;
    }

    @Override
    public long getValue() {
        return value & 0xffffffffL;
    }

    private static int sum(int value, byte[] bytes, int offset, int length) {
        int first = value & 0xffff;
        int second = value >>> 16;
        int end = offset + length;
        while (offset < end) {
            int stop = offset + Math.min(end - offset, RUN);
            // Eight bytes a turn run markedly faster here than one.
            while (stop - offset >= 8) {
                first += bytes[offset] & 0xff;
                second += first;
                first += bytes[offset + 1] & 0xff;
                second += first;
                first += bytes[offset + 2] & 0xff;
                second += first;
                first += bytes[offset + 3] & 0xff;
                second += first;
                first += bytes[offset + 4] & 0xff;
                second += first;
                first += bytes[offset + 5] & 0xff;
                second += first;
                first += bytes[offset + 6] & 0xff;
                second += first;
                first += bytes[offset + 7] & 0xff;
                second += first;
                offset += 8;
            }
            while (offset < stop) {
                first += bytes[offset++] & 0xff;
                second += first;
            }
            first %= MODULUS;
            second %= MODULUS;
        }
        return second << 16 | first;
    }
}
