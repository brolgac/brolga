package java.util.zip;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;

/** Reading the fields of zip headers. All numbers are little-endian (APPNOTE.TXT 4.4.1.1). */
final class ZipFields {
    /** A 4-byte size or offset that stands for one in the Zip64 extra field (4.4.8, 4.4.9). */
    static final long IN_ZIP64 = 0xffffffffL;
    /** The Zip64 extended information extra field (4.5.3). */
    static final int ZIP64_TAG = 0x0001;
    /** The extended timestamp extra field (Info-ZIP extrafld.txt, "UT"). */
    static final int TIMESTAMP_TAG = 0x5455;
    /** The Zip64 end of central directory record and its locator (4.3.14, 4.3.15). */
    static final long ZIP64_END_SIG = 0x06064b50L;
    static final int ZIP64_END_SIZE = 56;
    static final long ZIP64_LOCATOR_SIG = 0x07064b50L;
    static final int ZIP64_LOCATOR_SIZE = 20;
    /** General purpose bit 0: the entry is encrypted (4.4.4). */
    static final int ENCRYPTED = 1;
    /** General purpose bit 3: sizes and CRC follow the data (4.4.4). */
    static final int DESCRIPTOR = 1 << 3;
    /** General purpose bit 11: name and comment are UTF-8 (4.4.4, appendix D). */
    static final int UTF8_NAMES = 1 << 11;

    private ZipFields() {}

    static int u16(byte[] b, int at) {
        return b[at] & 0xff | (b[at + 1] & 0xff) << 8;
    }

    static long u32(byte[] b, int at) {
        return u16(b, at) | (long) u16(b, at + 2) << 16;
    }

    static long u64(byte[] b, int at) {
        return u32(b, at) | u32(b, at + 4) << 32;
    }

    /** Decodes with a decoder that reports malformed input. */
    static String decode(CharsetDecoder decoder, byte[] b, int at, int length)
            throws CharacterCodingException {
        return decoder.decode(ByteBuffer.wrap(b, at, length)).toString();
    }
}
