package java.util.zip;

import java.nio.ByteBuffer;

/** The CRC-32 of gzip and zip files (RFC 1952 section 8). */
public class CRC32 implements Checksum {
    private static final int[] TABLES = ReflectedCrc.tables(0xedb88320);

    private int crc;

    public CRC32() {}

    @Override
    public void update(int b) {
        crc = ReflectedCrc.update(TABLES, crc, b);
    }

    @Override
    public void update(byte[] b, int off, int len) {
        ByteRange.check(b, off, len);
        crc = ReflectedCrc.update(TABLES, crc, b, off, len);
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
        int start = buffer.arrayOffset() + position;
        crc = ReflectedCrc.update(TABLES, crc, buffer.array(), start, limit - position);
        buffer.position(limit);
    }

    @Override
    public void reset() {
        crc = 0;
    }

    @Override
    public long getValue() {
        return crc & 0xffffffffL;
    }
}
