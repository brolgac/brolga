package java.util.zip;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Reads the entries of a zip archive from a stream, one local file header after another
 * (APPNOTE.TXT 4.3.6). The central directory is not read.
 */
public class ZipInputStream extends InflaterInputStream implements ZipConstants {
    private final Charset charset;
    private final byte[] header = new byte[LOCHDR];

    /**
     * buf[pos..len] is input read from the other stream that no header or entry has used yet. A
     * deflated entry hands it to the inflater, and takes back what is left when it ends.
     */
    private int pos;

    private EntryData data;     // of the current entry; null when there is none

    public ZipInputStream(InputStream in) {
        this(in, StandardCharsets.UTF_8);
    }

    public ZipInputStream(InputStream in, Charset charset) {
        Objects.requireNonNull(in, "in is null");
        Objects.requireNonNull(charset, "charset is null");
        super(in, new Inflater(true), 512);
        ownsInflater = true;
        this.charset = charset;
    }

    protected ZipEntry createZipEntry(String name) {
        return new ZipEntry(name);
    }

    /**
     * The entry of the next local file header, or null when what comes is no such header. The
     * bytes read to find that out are gone.
     */
    public ZipEntry getNextEntry() throws IOException {
        ensureOpen();
        if (data != null) {
            closeEntry();
        }
        if (take(header, LOCHDR) < LOCHDR || ZipFields.u32(header, 0) != LOCSIG) {
            return null;
        }
        int flags = ZipFields.u16(header, LOCFLG);
        int method = ZipFields.u16(header, LOCHOW);
        byte[] rawName = takeAll(ZipFields.u16(header, LOCNAM));
        ZipEntry next = createZipEntry(decodeName(rawName, flags));
        if ((flags & ZipFields.ENCRYPTED) != 0) {
            throw new ZipException("encrypted ZIP entry not supported");
        }
        // Another method is refused when the entry is read.
        next.method = method;
        boolean described = (flags & ZipFields.DESCRIPTOR) != 0;
        if (described && method != ZipEntry.DEFLATED) {
            throw new ZipException("only DEFLATED entries can have EXT descriptor");
        }
        next.setDosTime(ZipFields.u32(header, LOCTIM));
        if (!described) {
            next.crc = ZipFields.u32(header, LOCCRC);
            next.compressedSize = ZipFields.u32(header, LOCSIZ);
            next.size = ZipFields.u32(header, LOCLEN);
        }
        boolean wide = false;
        int extraLength = ZipFields.u16(header, LOCEXT);
        if (extraLength > 0) {
            byte[] extra = takeAll(extraLength);
            next.takeExtra(extra);
            wide = takeZip64(next, extra, described);
        }
        data = switch (method) {
            case ZipEntry.STORED -> new StoredData(next);
            case ZipEntry.DEFLATED -> new DeflatedData(next, described, wide);
            default -> (b, off, length) -> {
                throw new ZipException("invalid compression method");
            };
        };
        // What available() looks at (InflaterInputStream).
        sawEnd = false;
        return next;
    }

    private String decodeName(byte[] raw, int flags) throws ZipException {
        Charset used = (flags & ZipFields.UTF8_NAMES) != 0 ? StandardCharsets.UTF_8 : charset;
        try {
            return ZipFields.decode(used.newDecoder(), raw, 0, raw.length);
        } catch (CharacterCodingException e) {
            throw new ZipException("invalid LOC header (bad entry name)");
        }
    }

    /**
     * Takes the sizes that the header leaves to the Zip64 field, which holds both in a local
     * header (APPNOTE.TXT 4.5.3). Tells whether a data descriptor then has 8-byte sizes (4.3.9.2);
     * the JVM asks for a header that says so too (fixture ZipInputStreamWalk). A stored entry's
     * sizes say how much is read, so a negative one is refused here; those of a deflated entry
     * are compared when it ends.
     */
    private boolean takeZip64(ZipEntry next, byte[] extra, boolean described) throws ZipException {
        if (ZipFields.u32(header, LOCSIZ) != ZipFields.IN_ZIP64
                && ZipFields.u32(header, LOCLEN) != ZipFields.IN_ZIP64) {
            return false;
        }
        int at = 0;
        while (at + 4 <= extra.length) {
            int length = ZipFields.u16(extra, at + 2);
            if (length > extra.length - at - 4) {
                break;
            }
            if (ZipFields.u16(extra, at) == ZipFields.ZIP64_TAG) {
                if (!described && length >= 16) {
                    next.size = ZipFields.u64(extra, at + 4);
                    next.compressedSize = ZipFields.u64(extra, at + 12);
                    if (next.method == ZipEntry.STORED) {
                        if (next.size < 0) {
                            throw new ZipException("Invalid zip64 extra block size value");
                        }
                        if (next.compressedSize < 0) {
                            throw new ZipException(
                                    "Invalid zip64 extra block compressed size value");
                        }
                    }
                }
                // An empty field at the very end of the extra data says nothing.
                return at + 4 < extra.length;
            }
            at += 4 + length;
        }
        return false;
    }

    public void closeEntry() throws IOException {
        ensureOpen();
        if (data != null) {
            // In pieces of 512 bytes through read, which a subclass sees, as on the JVM.
            byte[] scratch = new byte[512];
            while (read(scratch, 0, scratch.length) != -1) {
                // what is left of the entry is not wanted
            }
            data = null;
        }
        sawEnd = true;
    }

    // 0 once the end has been met: by a read that returned -1, a skip that fell short or
    // closeEntry().
    @Override
    public int available() throws IOException {
        ensureOpen();
        return sawEnd ? 0 : 1;
    }

    @Override
    public int read(byte[] b, int off, int length) throws IOException {
        ensureOpen();
        Objects.requireNonNull(b);
        Objects.checkFromIndexSize(off, length, b.length);
        if (length == 0) {
            return 0;
        }
        if (data == null) {
            return -1;
        }
        int count = data.read(b, off, length);
        if (count == -1) {
            data = null;
            sawEnd = true;
        }
        return count;
    }

    /** The data of one entry, from its first byte to the check at its end. */
    private interface EntryData {
        /** Reads into a range that is not empty, or returns -1 at the end of the entry. */
        int read(byte[] b, int off, int length) throws IOException;
    }

    /** As many bytes as the entry's size says, as they are. */
    private final class StoredData implements EntryData {
        private final ZipEntry entry;
        private final CRC32 crc = new CRC32();
        private long left;

        StoredData(ZipEntry entry) {
            this.entry = entry;
            left = entry.size;
        }

        @Override
        public int read(byte[] b, int off, int length) throws IOException {
            if (left <= 0) {
                return -1;
            }
            int count = takeSome(b, off, (int) Math.min(length, left));
            if (count == -1) {
                throw new ZipException("unexpected EOF");
            }
            crc.update(b, off, count);
            left -= count;
            if (left == 0) {
                // The sizes of a stored entry are not compared, only the CRC.
                Sums expected = Sums.of(entry);
                check(expected,
                        new Sums(crc.getValue(), expected.compressedSize, expected.size));
            }
            return count;
        }
    }

    /** A raw deflate stream, and the data descriptor after it where the header announces one. */
    private final class DeflatedData implements EntryData {
        private final ZipEntry entry;
        private final boolean described;
        private final boolean wide;
        private final CRC32 crc = new CRC32();
        private boolean handedBack;     // the input the inflater did not use
        private boolean descriptorRead;

        DeflatedData(ZipEntry entry, boolean described, boolean wide) {
            this.entry = entry;
            this.described = described;
            this.wide = wide;
            inf.reset();
            if (len > pos) {
                inf.setInput(buf, pos, len - pos);
            }
        }

        @Override
        public int read(byte[] b, int off, int length) throws IOException {
            int count = ZipInputStream.super.read(b, off, length);
            if (count == -1) {
                // Not the end for available() until the check has passed.
                sawEnd = false;
                finish();
            } else {
                crc.update(b, off, count);
            }
            return count;
        }

        // Comes again when a read follows a failed check; the descriptor is taken once.
        private void finish() throws IOException {
            if (!handedBack) {
                pos = len - inf.getRemaining();
                handedBack = true;
            }
            if (described && !descriptorRead) {
                // 8-byte sizes also where a count does not fit in 4 bytes (APPNOTE.TXT 4.3.9.2).
                Sums sums = descriptor(wide
                        || inf.getBytesRead() > ZipFields.IN_ZIP64
                        || inf.getBytesWritten() > ZipFields.IN_ZIP64);
                entry.crc = sums.crc;
                entry.compressedSize = sums.compressedSize;
                entry.size = sums.size;
                descriptorRead = true;
            }
            check(Sums.of(entry),
                    new Sums(crc.getValue(), inf.getBytesRead(), inf.getBytesWritten()));
        }
    }

    /** What an entry's data should add up to, or what it does. */
    private record Sums(long crc, long compressedSize, long size) {
        static Sums of(ZipEntry entry) {
            return new Sums(entry.crc, entry.compressedSize, entry.size);
        }
    }

    // The order and the texts are those of fixture ZipInputStreamWalk.
    private static void check(Sums expected, Sums found) throws ZipException {
        if (expected.size != found.size) {
            throw new ZipException("invalid entry size (expected " + expected.size
                    + " but got " + found.size + " bytes)");
        }
        if (expected.compressedSize != found.compressedSize) {
            throw new ZipException("invalid entry compressed size (expected "
                    + expected.compressedSize + " but got " + found.compressedSize + " bytes)");
        }
        if (expected.crc != found.crc) {
            throw new ZipException("invalid entry CRC (expected 0x"
                    + Long.toHexString(expected.crc) + " but got 0x"
                    + Long.toHexString(found.crc) + ")");
        }
    }

    /** A data descriptor, whose signature may be left out (APPNOTE.TXT 4.3.9). */
    private Sums descriptor(boolean wide) throws IOException {
        long crc = ZipFields.u32(takeAll(4), 0);
        if (crc == EXTSIG) {
            crc = ZipFields.u32(takeAll(4), 0);
        }
        int width = wide ? 8 : 4;
        byte[] sizes = takeAll(2 * width);
        return wide
                ? new Sums(crc, ZipFields.u64(sizes, 0), ZipFields.u64(sizes, width))
                : new Sums(crc, ZipFields.u32(sizes, 0), ZipFields.u32(sizes, width));
    }

    /**
     * The input that is left in buf and then, for what that leaves of the range, one read of the
     * other stream (fixture ZipStoredReads).
     */
    private int takeSome(byte[] b, int off, int length) throws IOException {
        int count = Math.max(0, Math.min(length, len - pos));
        if (count == 0) {
            return in.read(b, off, length);
        }
        System.arraycopy(buf, pos, b, off, count);
        pos += count;
        if (count < length) {
            count += Math.max(0, in.read(b, off + count, length - count));
        }
        return count;
    }

    /** Fills the start of b with count bytes, or with as many as there are before the end. */
    private int take(byte[] b, int count) throws IOException {
        int have = Math.max(0, Math.min(count, len - pos));
        if (have > 0) {
            System.arraycopy(buf, pos, b, 0, have);
            pos += have;
        }
        while (have < count) {
            int read = in.read(b, have, count - have);
            if (read == -1) {
                break;
            }
            have += read;
        }
        return have;
    }

    // A count comes from a 2-byte field, so the array is never larger than 64 KiB.
    private byte[] takeAll(int count) throws IOException {
        byte[] b = new byte[count];
        if (take(b, count) < count) {
            throw new EOFException();
        }
        return b;
    }

    @Override
    public void close() throws IOException {
        super.close();
    }
}
