package java.util.zip;

/**
 * A 32-bit CRC taken low bit first, with the register started at all ones and inverted at the end,
 * as RFC 1952 section 8 defines it. A polynomial is given with its bits reversed. Values passed in
 * and out are the finished CRC, so that of no bytes is zero.
 *
 * <p>Eight bytes are folded in at a time with one table for each (Kounavis and Berry, "Novel Table
 * Lookup-Based Algorithms for High-Performance CRC Generation", 2008).
 */
final class ReflectedCrc {
    private ReflectedCrc() {}

    /** Eight tables of 256 entries. Entry n of table k is the register for byte n and k zeros. */
    static int[] tables(int polynomial) {
        int[] tables = new int[8 * 256];
        for (int n = 0; n < 256; n++) {
            int register = n;
            for (int bit = 0; bit < 8; bit++) {
                register = (register & 1) != 0 ? polynomial ^ (register >>> 1) : register >>> 1;
            }
            tables[n] = register;
        }
        for (int i = 256; i < tables.length; i++) {
            int shorter = tables[i - 256];
            tables[i] = (shorter >>> 8) ^ tables[shorter & 0xff];
        }
        return tables;
    }

    static int update(int[] tables, int crc, int oneByte) {
        int register = ~crc;
        return ~(tables[(register ^ oneByte) & 0xff] ^ (register >>> 8));
    }

    /** The range must lie inside the array. */
    static int update(int[] tables, int crc, byte[] bytes, int offset, int length) {
        int register = ~crc;
        int end = offset + length;
        while (end - offset >= 8) {
            register ^= (bytes[offset] & 0xff)
                    | (bytes[offset + 1] & 0xff) << 8
                    | (bytes[offset + 2] & 0xff) << 16
                    | bytes[offset + 3] << 24;
            register = tables[0x700 + (register & 0xff)]
                    ^ tables[0x600 + (register >>> 8 & 0xff)]
                    ^ tables[0x500 + (register >>> 16 & 0xff)]
                    ^ tables[0x400 + (register >>> 24)]
                    ^ tables[0x300 + (bytes[offset + 4] & 0xff)]
                    ^ tables[0x200 + (bytes[offset + 5] & 0xff)]
                    ^ tables[0x100 + (bytes[offset + 6] & 0xff)]
                    ^ tables[bytes[offset + 7] & 0xff];
            offset += 8;
        }
        while (offset < end) {
            register = tables[(register ^ bytes[offset++]) & 0xff] ^ (register >>> 8);
        }
        return ~register;
    }
}
