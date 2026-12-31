package java.util.zip;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Writes a zip archive (APPNOTE.TXT): for each entry a local header, the data and, when a size or
 * the CRC is not known beforehand, a data descriptor; then the central directory. Where the format
 * leaves a choice, the bytes are those the JVM writes (fixtures ZipWriteBytes, ZipWriteCalls).
 */
public class ZipOutputStream extends DeflaterOutputStream implements ZipConstants {
    public static final int STORED = ZipEntry.STORED;
    public static final int DEFLATED = ZipEntry.DEFLATED;

    // The version needed to extract (APPNOTE.TXT 4.4.3.2): 1.0 for a stored entry, 2.0 for a
    // deflated one, 4.5 for a record with Zip64 fields.
    private static final int STORED_VERSION = 10;
    private static final int DEFLATED_VERSION = 20;
    private static final int ZIP64_VERSION = 45;
    /** A count that stands for one in the Zip64 end record (APPNOTE.TXT 4.4.1.4). */
    private static final int COUNT_IN_ZIP64 = 0xffff;

    /**
     * An entry whose local header has been begun. The central directory reads the entry when the
     * archive is finished, so what is set on it until then shows there.
     */
    private record Written(ZipEntry entry, int flags, long offset) {}

    /** The size, compressed size and CRC-32 of an entry: what it promised, or what it got. */
    private record Amounts(long size, long compressedSize, long crc) {
        static Amounts of(ZipEntry e) {
            return new Amounts(e.size, e.compressedSize, e.crc);
        }

        /** Throws for the first amount that was got other than promised. */
        void check(Amounts got, String crcName) throws ZipException {
            checkBytes("size", size, got.size);
            checkBytes("compressed size", compressedSize, got.compressedSize);
            if (crc != got.crc) {
                throw new ZipException("invalid entry " + crcName + " (expected 0x"
                        + Long.toHexString(crc) + " but got 0x" + Long.toHexString(got.crc) + ")");
            }
        }

        private static void checkBytes(String what, long promised, long got) throws ZipException {
            if (promised != got) {
                throw new ZipException("invalid entry " + what + " (expected " + promised
                        + " but got " + got + " bytes)");
            }
        }
    }

    /**
     * The data of the open entry, in one method. The entry's own values are read when they are
     * needed, so what is set on it while it is open counts (fixture ZipWriteCalls).
     */
    private abstract sealed class Data {
        final ZipEntry entry;
        final int method;
        CRC32 crc = new CRC32();        // of the bytes taken
        long count;                     // of the bytes taken as stored data
        boolean deflating;              // the deflater has this entry's data
        boolean described;              // a data descriptor follows the data

        Data(ZipEntry entry) {
            this.entry = entry;
            method = entry.method;
        }

        /**
         * What the local header can say before the data is there; null when that is not enough,
         * and a data descriptor has to follow.
         */
        abstract Amounts ahead() throws ZipException;

        abstract void take(byte[] b, int off, int len) throws IOException;

        abstract void end() throws IOException;
    }

    private final class Stored extends Data {
        Stored(ZipEntry entry) {
            super(entry);
        }

        // One number for both sizes (APPNOTE.TXT 4.4.8, 4.4.9). It is filled in once the two agree,
        // also where something else is missing then.
        @Override
        Amounts ahead() throws ZipException {
            long size = entry.size != -1 ? entry.size : entry.compressedSize;
            if (entry.compressedSize != -1 && entry.compressedSize != size) {
                throw new ZipException("STORED entry where compressed != uncompressed size");
            }
            entry.size = size;
            entry.compressedSize = size;
            if (size == -1 || entry.crc == -1) {
                throw new ZipException("STORED entry missing size, compressed size, or crc-32");
            }
            return Amounts.of(entry);
        }

        // Refused bytes count towards the size; only bytes that went out count towards the CRC.
        @Override
        void take(byte[] b, int off, int len) throws IOException {
            count += len;
            if (count > entry.size) {
                throw new ZipException("attempt to write past end of STORED entry");
            }
            emit(b, off, len);
            crc.update(b, off, len);
        }

        // The compressed size is not compared again (fixture ZipWriteCalls).
        @Override
        void end() throws IOException {
            Amounts.of(entry).check(
                    new Amounts(count, entry.compressedSize, crc.getValue()), "crc-32");
        }
    }

    /** The deflater counts the bytes of deflated data. */
    private final class Deflated extends Data {
        Deflated(ZipEntry entry) {
            super(entry);
            deflating = true;
        }

        // A compressed size that was read from a header, not set, is not a promise.
        @Override
        Amounts ahead() {
            boolean known = entry.size != -1 && entry.compressedSizeSet
                    && entry.compressedSize != -1 && entry.crc != -1;
            return known ? Amounts.of(entry) : null;
        }

        @Override
        void take(byte[] b, int off, int len) throws IOException {
            ZipOutputStream.super.write(b, off, len);
            crc.update(b, off, len);
        }

        @Override
        void end() throws IOException {
            Amounts got;
            // Not the stream's finish: after a failed close the deflater, not the stream, says
            // what a write may still do.
            try {
                def.finish();
                while (!def.finished()) {
                    refuseDeadInput();
                    deflate();
                }
                got = new Amounts(def.getBytesRead(), def.getBytesWritten(), crc.getValue());
                if (described) {
                    entry.size = got.size;
                    entry.compressedSize = got.compressedSize;
                    entry.crc = got.crc;
                    emit(descriptor(entry));
                }
            } catch (IOException failure) {
                // The archive can't be finished any more (fixture ZipWriteRefused).
                endOwnDeflater();
                throw failure;
            }
            if (!described) {
                Amounts.of(entry).check(got, "CRC-32");
            }
        }
    }

    /** An entry read from an archive can name a method that can't be written. */
    private final class Refused extends Data {
        Refused(ZipEntry entry) {
            super(entry);
        }

        @Override
        Amounts ahead() throws ZipException {
            throw new ZipException("unsupported compression method");
        }

        @Override
        void take(byte[] b, int off, int len) {
            throw new AssertionError("a refused entry is never open");
        }

        @Override
        void end() {
            throw new AssertionError("a refused entry is never open");
        }
    }

    private final Charset charset;
    private final List<Written> entries = new ArrayList<>();
    private final Set<String> names = new HashSet<>();
    private Data current;                // of the open entry, or null
    private long position;              // bytes of the archive so far
    private int method = DEFLATED;
    private byte[] comment = ZipEntry.EMPTY;
    private boolean finished;
    private boolean broken;             // the output failed under a part of the archive
    private boolean closed;

    public ZipOutputStream(OutputStream out) {
        this(out, StandardCharsets.UTF_8);
    }

    public ZipOutputStream(OutputStream out, Charset charset) {
        super(out, new Deflater(Deflater.DEFAULT_COMPRESSION, true));
        ownsDeflater = true;
        this.charset = Objects.requireNonNull(charset, "charset is null");
    }

    public void setComment(String comment) {
        streamBarrier();
        byte[] bytes = comment == null ? ZipEntry.EMPTY : encode(comment);
        if (bytes.length > 0xffff) {
            throw new IllegalArgumentException("ZIP file comment too long");
        }
        this.comment = bytes;
    }

    public void setMethod(int method) {
        streamBarrier();
        if (method != STORED && method != DEFLATED) {
            throw new IllegalArgumentException("invalid compression method");
        }
        this.method = method;
    }

    public void setLevel(int level) {
        def.setLevel(level);
    }

    public void putNextEntry(ZipEntry e) throws IOException {
        closeEntry();
        Objects.requireNonNull(e);
        if (!e.hasSetTime()) {
            e.setTime(System.currentTimeMillis());
        }
        if (e.method == -1) {
            e.method = method;
        }
        Data data = dataFor(e);
        data.described = data.ahead() == null;
        if (names.contains(e.name)) {
            throw new ZipException("duplicate entry: " + e.name);
        }
        byte[] name = encode(e.name);
        int flags = (data.described ? ZipFields.DESCRIPTOR : 0)
                | (charset.equals(StandardCharsets.UTF_8) ? ZipFields.UTF8_NAMES : 0);
        var written = new Written(e, flags, position);
        names.add(e.name);
        entries.add(written);
        current = data;
        emit(localHeader(written, name));
    }

    private Data dataFor(ZipEntry e) {
        return switch (e.method) {
            case STORED -> new Stored(e);
            case DEFLATED -> new Deflated(e);
            default -> new Refused(e);
        };
    }

    // The open entry's data, in the method the entry has now: a change while it is open counts
    // (fixture ZipWriteCalls). What has been taken so far carries over.
    private Data data() {
        if (current.method != current.entry.method) {
            Data changed = dataFor(current.entry);
            changed.crc = current.crc;
            changed.count = current.count;
            changed.deflating |= current.deflating;
            changed.described = current.described;
            current = changed;
        }
        return current;
    }

    // APPNOTE.TXT 4.3.7. With a descriptor, the CRC and the sizes are zero (4.4.4). A Zip64 field
    // in a local header holds both sizes (4.5.3).
    private byte[] localHeader(Written written, byte[] name) {
        ZipEntry e = written.entry;
        boolean described = (written.flags & ZipFields.DESCRIPTOR) != 0;
        boolean wide = !described && (isWide(e.size) || isWide(e.compressedSize));
        byte[] zip64 = wide ? zip64(e.size, e.compressedSize) : ZipEntry.EMPTY;
        byte[] times = e.timeField(false);
        byte[] others = otherFields(e.extra);
        int extraLength = zip64.length + times.length + others.length;
        byte[] b = new byte[LOCHDR + name.length + extraLength];
        put32(b, 0, (int) LOCSIG);
        put16(b, LOCVER, version(wide, e.method));
        put16(b, LOCFLG, written.flags);
        put16(b, LOCHOW, e.method);
        put32(b, LOCTIM, e.dosNumber());
        if (!described) {
            put32(b, LOCCRC, (int) e.crc);
            put32(b, LOCSIZ, narrow(wide ? ZipFields.IN_ZIP64 : e.compressedSize));
            put32(b, LOCLEN, narrow(wide ? ZipFields.IN_ZIP64 : e.size));
        }
        put16(b, LOCNAM, name.length);
        put16(b, LOCEXT, extraLength);
        int at = putField(b, LOCHDR, name);
        at = putField(b, at, zip64);
        at = putField(b, at, times);
        putField(b, at, others);
        return b;
    }

    @Override
    public synchronized void write(byte[] b, int off, int len) throws IOException {
        streamBarrier();
        ensureOpen();
        Objects.checkFromIndexSize(off, len, b.length);
        if (len == 0) {
            return;
        }
        if (current == null) {
            throw new ZipException("no current ZIP entry");
        }
        data().take(b, off, len);
    }

    public void closeEntry() throws IOException {
        streamBarrier();
        ensureOpen();
        if (current != null) {
            Data data = data();
            data.end();
            // A failed close() may have ended the deflater under an entry that is stored by now.
            if (data.deflating && !def.ended()) {
                position += def.getBytesWritten();
                def.reset();
            }
            current = null;
        }
    }

    // APPNOTE.TXT 4.3.9: 8-byte sizes when either does not fit in 4 bytes.
    private static byte[] descriptor(ZipEntry e) {
        boolean wide = isWide(e.size) || isWide(e.compressedSize);
        ByteBuffer b = record(wide ? EXTHDR + 8 : EXTHDR);
        b.putInt((int) EXTSIG);
        b.putInt((int) e.crc);
        if (wide) {
            b.putLong(e.compressedSize).putLong(e.size);
        } else {
            b.putInt((int) e.compressedSize).putInt((int) e.size);
        }
        return b.array();
    }

    /**
     * Writes the central directory once. Entries may still be added afterwards, as on the JVM, but
     * no directory lists them. Once the output has failed under any part of the archive, there is
     * none to finish: a directory would make what is there look whole.
     */
    @Override
    public void finish() throws IOException {
        streamBarrier();
        ensureOpen();
        if (finished) {
            return;
        }
        if (broken) {
            throw new ZipException("the archive could not be written");
        }
        if (current != null) {
            closeEntry();
        }
        // Every record is made before the first is written: one that can't be leaves the output
        // as it was.
        var records = new ArrayList<byte[]>(entries.size());
        for (Written written : entries) {
            records.add(centralHeader(written));
        }
        long start = position;
        for (byte[] record : records) {
            emit(record);
        }
        emit(end(start, position - start));
        finished = true;
    }

    // APPNOTE.TXT 4.3.12. A Zip64 field holds only what does not fit: size, compressed size and
    // offset, in that order (4.5.3).
    private byte[] centralHeader(Written written) throws ZipException {
        ZipEntry e = written.entry;
        byte[] name = encode(e.name);
        byte[] text = e.comment == null ? ZipEntry.EMPTY : encode(e.comment);
        byte[] others = otherFields(e.extra);
        byte[] times = e.timeField(true);
        byte[] zip64 = centralZip64(e, written.offset);
        int extraLength = zip64.length + times.length + others.length;
        // The documentation of finish leaves the fields that are made here out of the 65,535
        // bytes; the extra field's own length must still fit (APPNOTE.TXT 4.4.11).
        if (CENHDR + name.length + others.length + text.length > 0xffff || extraLength > 0xffff) {
            throw new ZipException("invalid CEN header (bad header size)");
        }
        int version = version(zip64.length != 0, e.method);
        byte[] b = new byte[CENHDR + name.length + extraLength + text.length];
        put32(b, 0, (int) CENSIG);
        put16(b, CENVEM, version);
        put16(b, CENVER, version);
        put16(b, CENFLG, written.flags);
        put16(b, CENHOW, e.method);
        put32(b, CENTIM, e.dosNumber());
        put32(b, CENCRC, (int) e.crc);
        put32(b, CENSIZ, narrow(e.compressedSize));
        put32(b, CENLEN, narrow(e.size));
        put16(b, CENNAM, name.length);
        put16(b, CENEXT, extraLength);
        put16(b, CENCOM, text.length);
        // Disk number and attributes stay zero.
        put32(b, CENOFF, narrow(written.offset));
        int at = putField(b, CENHDR, name);
        at = putField(b, at, zip64);
        at = putField(b, at, times);
        at = putField(b, at, others);
        putField(b, at, text);
        return b;
    }

    private static int putField(byte[] b, int at, byte[] field) {
        System.arraycopy(field, 0, b, at, field.length);
        return at + field.length;
    }

    private static void put16(byte[] b, int at, int value) {
        b[at] = (byte) value;
        b[at + 1] = (byte) (value >>> 8);
    }

    private static void put32(byte[] b, int at, int value) {
        put16(b, at, value);
        put16(b, at + 2, value >>> 16);
    }

    // The end of central directory record (APPNOTE.TXT 4.3.16), after the Zip64 end record and its
    // locator (4.3.14, 4.3.15) when a count, size or offset does not fit.
    private byte[] end(long start, long size) {
        int count = entries.size();
        boolean zip64 = count >= COUNT_IN_ZIP64 || isWide(size) || isWide(start);
        int before = zip64 ? ZipFields.ZIP64_END_SIZE + ZipFields.ZIP64_LOCATOR_SIZE : 0;
        ByteBuffer b = record(before + ENDHDR + comment.length);
        if (zip64) {
            b.putInt((int) ZipFields.ZIP64_END_SIG);
            // The record's size leaves out its signature and this field.
            b.putLong(ZipFields.ZIP64_END_SIZE - 12);
            b.putShort((short) ZIP64_VERSION).putShort((short) ZIP64_VERSION);
            b.putInt(0).putInt(0);
            b.putLong(count).putLong(count).putLong(size).putLong(start);
            b.putInt((int) ZipFields.ZIP64_LOCATOR_SIG);
            b.putInt(0).putLong(start + size).putInt(1);
        }
        b.putInt((int) ENDSIG);
        b.putShort((short) 0).putShort((short) 0);
        short shown = (short) Math.min(count, COUNT_IN_ZIP64);
        b.putShort(shown).putShort(shown);
        b.putInt(narrow(Math.min(size, ZipFields.IN_ZIP64)));
        b.putInt(narrow(Math.min(start, ZipFields.IN_ZIP64)));
        b.putShort((short) comment.length);
        b.put(comment);
        return b.array();
    }

    @Override
    public void close() throws IOException {
        super.close();
        // Not after a close that threw: later calls then fail for their own reasons, until close
        // is called again (fixture ZipWriteCalls).
        closed = true;
    }

    private void ensureOpen() throws IOException {
        if (closed) {
            throw new IOException("Stream closed");
        }
    }

    private void emit(byte[] bytes) throws IOException {
        emit(bytes, 0, bytes.length);
    }

    private void emit(byte[] bytes, int off, int length) throws IOException {
        try {
            out.write(bytes, off, length);
        } catch (Throwable failure) {
            broken = true;
            throw failure;
        }
        position += length;
    }

    /** Where the compressed data goes out, both while it is written and when an entry closes. */
    @Override
    protected void deflate() throws IOException {
        try {
            super.deflate();
        } catch (Throwable failure) {
            broken = true;
            throw failure;
        }
    }

    /** The bytes of a name or comment; IllegalArgumentException when the charset lacks them. */
    private byte[] encode(String text) {
        if (charset == StandardCharsets.UTF_8) {
            int length = text.length();
            int at = 0;
            while (at < length && text.charAt(at) < 0x80) {
                at++;
            }
            if (at == length) {
                byte[] bytes = new byte[length];
                for (int i = 0; i < length; i++) {
                    bytes[i] = (byte) text.charAt(i);
                }
                return bytes;
            }
        }
        try {
            ByteBuffer encoded = charset.newEncoder().encode(CharBuffer.wrap(text));
            var bytes = new byte[encoded.remaining()];
            encoded.get(bytes);
            return bytes;
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException(e);
        }
    }

    private static int version(boolean zip64, int method) {
        if (zip64) {
            return ZIP64_VERSION;
        }
        return method == STORED ? STORED_VERSION : DEFLATED_VERSION;
    }

    private static boolean isWide(long value) {
        return value >= ZipFields.IN_ZIP64;
    }

    private static int narrow(long value) {
        return isWide(value) ? (int) ZipFields.IN_ZIP64 : (int) value;
    }

    private static ByteBuffer record(int length) {
        return ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static byte[] centralZip64(ZipEntry e, long offset) {
        if (!isWide(e.size) && !isWide(e.compressedSize) && !isWide(offset)) {
            return ZipEntry.EMPTY;
        }
        long[] values = new long[3];
        int count = 0;
        if (isWide(e.size)) {
            values[count++] = e.size;
        }
        if (isWide(e.compressedSize)) {
            values[count++] = e.compressedSize;
        }
        if (isWide(offset)) {
            values[count++] = offset;
        }
        return zip64(Arrays.copyOf(values, count));
    }

    private static byte[] zip64(long... values) {
        ByteBuffer b = record(4 + 8 * values.length);
        b.putShort((short) ZipFields.ZIP64_TAG).putShort((short) (8 * values.length));
        for (long value : values) {
            b.putLong(value);
        }
        return b.array();
    }

    /**
     * The entry's extra field without its Zip64 and extended timestamp blocks, which are written
     * from the entry's own values. What does not form a block stays (fixture ZipWriteBytes).
     */
    private static byte[] otherFields(byte[] extra) {
        if (extra == null) {
            return ZipEntry.EMPTY;
        }
        var kept = record(extra.length);
        int at = 0;
        while (at + 4 <= extra.length) {
            int tag = ZipFields.u16(extra, at);
            int length = ZipFields.u16(extra, at + 2);
            if (length > extra.length - at - 4) {
                break;
            }
            if (tag != ZipFields.ZIP64_TAG && tag != ZipFields.TIMESTAMP_TAG) {
                kept.put(extra, at, 4 + length);
            }
            at += 4 + length;
        }
        kept.put(extra, at, extra.length - at);
        return Arrays.copyOf(kept.array(), kept.position());
    }
}
