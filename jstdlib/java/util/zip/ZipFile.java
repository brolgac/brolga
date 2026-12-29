package java.util.zip;

import brolga.internal.NativeFiles;
import java.io.ByteArrayInputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.io.SequenceInputStream;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * Reads the entries of a zip file by its central directory (APPNOTE.TXT 4.3.12), which is read
 * once, when the file is opened. Entry data is read from the file as it is asked for.
 */
public class ZipFile implements ZipConstants, Closeable {
    public static final int OPEN_READ = 1;
    public static final int OPEN_DELETE = 4;

    // Zip64 end of central directory record and locator (APPNOTE.TXT 4.3.14, 4.3.15).
    private static final long ZIP64_END_SIG = 0x06064b50L;
    private static final int ZIP64_END_SIZE = 56;
    private static final long ZIP64_LOCATOR_SIG = 0x07064b50L;
    private static final int ZIP64_LOCATOR_SIZE = 20;
    // The END record and the longest comment its 2-byte length allows (4.3.16).
    private static final int END_SEARCH = ENDHDR + 0xffff;

    private final String name;
    private final Charset charset;
    // Guards the file, whose position all streams share.
    private final Object lock = new Object();
    private RandomAccessFile file;          // null once closed

    private byte[] directory;               // the central directory as the file has it
    private int[] records;                  // where each header starts in directory
    private String[] names;
    private int count;
    private HashMap<String, Integer> index; // of a name that occurs twice, the last
    private String givenName;               // the entry handed out last, and its number
    private int givenNumber;
    private long prefix;                    // bytes before the archive; its offsets start after
    private byte[] comment;

    public ZipFile(String name) throws IOException {
        this(new File(name), OPEN_READ, StandardCharsets.UTF_8);
    }

    public ZipFile(File file, int mode) throws IOException {
        this(file, mode, StandardCharsets.UTF_8);
    }

    public ZipFile(File file) throws ZipException, IOException {
        this(file, OPEN_READ, StandardCharsets.UTF_8);
    }

    public ZipFile(String name, Charset charset) throws IOException {
        this(new File(name), OPEN_READ, charset);
    }

    public ZipFile(File file, Charset charset) throws IOException {
        this(file, OPEN_READ, charset);
    }

    public ZipFile(File file, int mode, Charset charset) throws IOException {
        if (mode != OPEN_READ && mode != (OPEN_READ | OPEN_DELETE)) {
            throw new IllegalArgumentException("Illegal mode: 0x" + Integer.toHexString(mode));
        }
        Objects.requireNonNull(charset, "charset");
        name = file.getPath();
        this.charset = charset;
        this.file = open(file);
        boolean read = false;
        try {
            // At once, as the documentation allows: what is open stays readable.
            if ((mode & OPEN_DELETE) != 0) {
                file.delete();
            }
            readDirectory();
            read = true;
        } finally {
            if (!read) {
                this.file.close();
            }
        }
    }

    // A file that is not there is a NoSuchFileException on the JVM, and what cannot be opened is
    // RandomAccessFile's FileNotFoundException (fixture ZipFileWalk).
    private static RandomAccessFile open(File file) throws IOException {
        String path = file.getPath();
        if (!path.isEmpty() && path.indexOf('\0') < 0) {
            int result = NativeFiles.stat(NativeFiles.path(path), 1, new long[3]);
            if (result == -NativeFiles.ENOENT || result == -NativeFiles.ENOTDIR) {
                throw new NoSuchFileException(path);
            }
        }
        return new RandomAccessFile(file, "r");
    }

    /** Where the central directory is, as an end record at {@code end} has it. */
    private record Directory(long end, long length, long offset, long entries) {}

    private void readDirectory() throws IOException {
        long fileLength = file.length();
        if (fileLength == 0) {
            throw new ZipException("zip file is empty");
        }
        byte[] tail = new byte[(int) Math.min(fileLength, END_SEARCH)];
        long tailStart = fileLength - tail.length;
        readAt(tailStart, tail, tail.length);
        for (int at = tail.length - ENDHDR; at >= 0; at--) {
            if (ZipFields.u32(tail, at) != ENDSIG) {
                continue;
            }
            Directory plain = new Directory(tailStart + at, ZipFields.u32(tail, at + ENDSIZ),
                    ZipFields.u32(tail, at + ENDOFF), ZipFields.u16(tail, at + ENDTOT));
            int commentLength = ZipFields.u16(tail, at + ENDCOM);
            int after = tail.length - at - ENDHDR;
            // A comment that reaches the end of the file makes this the record. Otherwise it
            // is one only if a central and a local header are where its own fields say (fixture
            // ZipFileWalk).
            if (commentLength != after && !headersAt(plain, fileLength)) {
                continue;
            }
            if (commentLength > after) {
                throw new EOFException();
            }
            comment = Arrays.copyOfRange(tail, at + ENDHDR, at + ENDHDR + commentLength);
            readHeaders(zip64(plain));
            return;
        }
        throw new ZipException("zip END header not found");
    }

    /** The record with the Zip64 record's values, where there is one that belongs to it. */
    private Directory zip64(Directory plain) throws IOException {
        long end = plain.end;
        if (end < ZIP64_LOCATOR_SIZE) {
            return plain;
        }
        byte[] b = new byte[ZIP64_END_SIZE];
        readAt(end - ZIP64_LOCATOR_SIZE, b, ZIP64_LOCATOR_SIZE);
        if (ZipFields.u32(b, 0) != ZIP64_LOCATOR_SIG) {
            return plain;
        }
        long record = ZipFields.u64(b, 8);
        if (record < 0 || record > end - ZIP64_LOCATOR_SIZE - ZIP64_END_SIZE) {
            return plain;
        }
        readAt(record, b, ZIP64_END_SIZE);
        if (ZipFields.u32(b, 0) != ZIP64_END_SIG) {
            return plain;
        }
        Directory wide = new Directory(
                record, ZipFields.u64(b, 40), ZipFields.u64(b, 48), ZipFields.u64(b, 32));
        // A field of the plain record either refers to the Zip64 one or agrees with it
        // (APPNOTE.TXT 4.4.1.4).
        boolean agrees = (plain.entries == 0xffff || plain.entries == wide.entries)
                && (plain.length == ZipFields.IN_ZIP64 || plain.length == wide.length)
                && (plain.offset == ZipFields.IN_ZIP64 || plain.offset == wide.offset);
        return agrees ? wide : plain;
    }

    private boolean headersAt(Directory d, long fileLength) throws IOException {
        long start = d.end - d.length;
        if (d.length < 0 || d.offset < 0 || start < 0 || start > fileLength - 4
                || start - d.offset < 0) {
            return false;
        }
        byte[] b = new byte[4];
        readAt(start, b, 4);
        if (ZipFields.u32(b, 0) != CENSIG) {
            return false;
        }
        readAt(start - d.offset, b, 4);
        return ZipFields.u32(b, 0) == LOCSIG;
    }

    private void readHeaders(Directory d) throws IOException {
        // The length is at most the bytes that are there before the end record.
        if (d.length < 0 || d.length > d.end) {
            throw new ZipException("invalid END header (bad central directory size)");
        }
        long start = d.end - d.length;
        if (d.offset < 0 || d.offset > start) {
            throw new ZipException("invalid END header (bad central directory offset)");
        }
        if (d.length > Integer.MAX_VALUE - 16) {
            throw new ZipException("invalid END header (central directory over 2 GiB)");
        }
        // The count only has to be possible; the headers themselves are counted. Without Zip64
        // it has wrapped round in an archive of more than 65,535 entries.
        if (d.entries < 0 || d.entries > d.length / CENHDR) {
            throw new ZipException("invalid END header (total entries count too large)");
        }
        prefix = start - d.offset;
        directory = new byte[(int) d.length];
        readAt(start, directory, directory.length);
        records = new int[(int) d.entries];
        names = new String[records.length];
        index = HashMap.newHashMap(records.length);
        CharsetDecoder utf8 = StandardCharsets.UTF_8.newDecoder();
        CharsetDecoder other = charset.newDecoder();
        int at = 0;
        while (at < directory.length) {
            at = readHeader(at, utf8, other);
        }
    }

    /** Checks the header at {@code at}, indexes its name and returns where the next one starts. */
    private int readHeader(int at, CharsetDecoder utf8, CharsetDecoder other) throws ZipException {
        if (directory.length - at < CENHDR) {
            throw new ZipException("invalid CEN header (bad header size)");
        }
        if (ZipFields.u32(directory, at) != CENSIG) {
            throw new ZipException("invalid CEN header (bad signature)");
        }
        int flags = ZipFields.u16(directory, at + CENFLG);
        if ((flags & ZipFields.ENCRYPTED) != 0) {
            throw new ZipException("invalid CEN header (encrypted entry)");
        }
        int method = ZipFields.u16(directory, at + CENHOW);
        if (method != ZipEntry.STORED && method != ZipEntry.DEFLATED) {
            throw new ZipException("invalid CEN header (bad compression method: " + method + ")");
        }
        int nameLength = ZipFields.u16(directory, at + CENNAM);
        int extraLength = ZipFields.u16(directory, at + CENEXT);
        int commentLength = ZipFields.u16(directory, at + CENCOM);
        int total = CENHDR + nameLength + extraLength + commentLength;
        // The three lengths share 65,535 bytes with the header (APPNOTE.TXT 4.4.10).
        if (total > 0xffff || total > directory.length - at) {
            throw new ZipException("invalid CEN header (bad header size)");
        }
        checkExtra(at, at + CENHDR + nameLength, extraLength);
        CharsetDecoder decoder = (flags & ZipFields.UTF8_NAMES) != 0 ? utf8 : other;
        String entryName;
        try {
            entryName = ZipFields.decode(decoder, directory, at + CENHDR, nameLength);
            if (commentLength > 0) {
                ZipFields.decode(
                        decoder, directory, at + total - commentLength, commentLength);
            }
        } catch (CharacterCodingException e) {
            throw new ZipException("invalid CEN header (bad entry name or comment)");
        }
        if (count == records.length) {
            int room = Math.max(16, count + (count >> 1));
            records = Arrays.copyOf(records, room);
            names = Arrays.copyOf(names, room);
        }
        records[count] = at;
        names[count] = entryName;
        index.put(entryName, count);
        count++;
        return at + total;
    }

    // Each extra field must fit, and a Zip64 one holds what the header leaves to it and no more:
    // 8 bytes for a size or the offset, 4 for the disk number (APPNOTE.TXT 4.5.1, 4.5.3; the
    // JVM's messages, fixture ZipFileWalk).
    private void checkExtra(int header, int at, int length) throws ZipException {
        int referred = ZipFields.u16(directory, header + CENDSK) == 0xffff ? 4 : 0;
        for (int field : new int[] {CENLEN, CENSIZ, CENOFF}) {
            if (ZipFields.u32(directory, header + field) == ZipFields.IN_ZIP64) {
                referred += 8;
            }
        }
        if (length == 0 && referred > 0) {
            throw new ZipException("Invalid CEN header (invalid zip64 extra len size)");
        }
        int end = at + length;
        while (at + 4 <= end) {
            int tag = ZipFields.u16(directory, at);
            int size = ZipFields.u16(directory, at + 2);
            at += 4;
            if (size > end - at) {
                String hex = Integer.toHexString(tag);
                throw new ZipException("Invalid CEN header (invalid extra data field size for "
                        + "tag: 0x" + "0".repeat(4 - hex.length()) + hex + " at " + header + ")");
            }
            if (tag == ZipFields.ZIP64_TAG) {
                if (size != referred) {
                    throw new ZipException(
                            "Invalid CEN header (invalid zip64 extra data field size)");
                }
                checkZip64Values(header, at);
            }
            at += size;
        }
    }

    private void checkZip64Values(int header, int at) throws ZipException {
        for (int field : new int[] {CENLEN, CENSIZ, CENOFF}) {
            if (ZipFields.u32(directory, header + field) != ZipFields.IN_ZIP64) {
                continue;
            }
            if (ZipFields.u64(directory, at) < 0) {
                String what = field == CENLEN ? "size"
                        : field == CENSIZ ? "compressed size" : "LOC OFFSET";
                throw new ZipException("Invalid zip64 extra block " + what + " value");
            }
            at += 8;
        }
    }

    /**
     * The value of a 4-byte field of a central header, from the Zip64 extra field where the header
     * refers to it. That field has the referred values only, in the order size, compressed size,
     * offset (APPNOTE.TXT 4.5.3).
     */
    private long wideField(int header, int field) {
        long value = ZipFields.u32(directory, header + field);
        if (value != ZipFields.IN_ZIP64) {
            return value;
        }
        int skipped = 0;
        for (int earlier : new int[] {CENLEN, CENSIZ, CENOFF}) {
            if (earlier == field) {
                break;
            }
            if (ZipFields.u32(directory, header + earlier) == ZipFields.IN_ZIP64) {
                skipped += 8;
            }
        }
        int at = header + CENHDR + ZipFields.u16(directory, header + CENNAM);
        int end = at + ZipFields.u16(directory, header + CENEXT);
        while (at + 4 <= end) {
            if (ZipFields.u16(directory, at) == ZipFields.ZIP64_TAG) {
                return ZipFields.u64(directory, at + 4 + skipped);
            }
            at += 4 + ZipFields.u16(directory, at + 2);
        }
        return value;
    }

    private void readAt(long position, byte[] b, int length) throws IOException {
        file.seek(position);
        file.readFully(b, 0, length);
    }

    private void ensureOpen() {
        if (file == null) {
            throw new IllegalStateException("zip file closed");
        }
    }

    private ZipEntry entry(int number) {
        int at = records[number];
        ZipEntry entry = new ZipEntry(names[number]);
        entry.method = ZipFields.u16(directory, at + CENHOW);
        entry.setDosTime(ZipFields.u32(directory, at + CENTIM));
        entry.crc = ZipFields.u32(directory, at + CENCRC);
        entry.size = wideField(at, CENLEN);
        entry.compressedSize = wideField(at, CENSIZ);
        int extraAt = at + CENHDR + ZipFields.u16(directory, at + CENNAM);
        int extraLength = ZipFields.u16(directory, at + CENEXT);
        if (extraLength > 0) {
            entry.takeExtra(Arrays.copyOfRange(directory, extraAt, extraAt + extraLength));
        }
        int commentLength = ZipFields.u16(directory, at + CENCOM);
        if (commentLength > 0) {
            boolean utf8 = (ZipFields.u16(directory, at + CENFLG) & ZipFields.UTF8_NAMES) != 0;
            entry.comment = new String(directory, extraAt + extraLength, commentLength,
                    utf8 ? StandardCharsets.UTF_8 : charset);
        }
        givenName = names[number];
        givenNumber = number;
        return entry;
    }

    public String getComment() {
        synchronized (lock) {
            ensureOpen();
            if (comment.length == 0) {
                return null;
            }
            try {
                return ZipFields.decode(charset.newDecoder(), comment, 0, comment.length);
            } catch (CharacterCodingException e) {
                return null;
            }
        }
    }

    public ZipEntry getEntry(String name) {
        Objects.requireNonNull(name, "name");
        synchronized (lock) {
            ensureOpen();
            Integer number = index.get(name);
            // A folder is found by its name without the slash too.
            if (number == null && !name.isEmpty() && !name.endsWith("/")) {
                number = index.get(name + "/");
            }
            return number == null ? null : entry(number);
        }
    }

    public InputStream getInputStream(ZipEntry entry) throws IOException {
        Objects.requireNonNull(entry, "entry");
        synchronized (lock) {
            ensureOpen();
            // Of entries with one name, the one handed out last is read if it has this name,
            // and the last in the directory otherwise (fixture ZipFileWalk).
            String wanted = entry.getName();
            Integer number = wanted.equals(givenName)
                    ? Integer.valueOf(givenNumber)
                    : index.get(wanted);
            if (number == null) {
                return null;
            }
            int at = records[number];
            long compressed = wideField(at, CENSIZ);
            EntryData stored = new EntryData(wideField(at, CENOFF), compressed);
            return ZipFields.u16(directory, at + CENHOW) == ZipEntry.STORED
                    ? stored
                    : new InflatedData(stored, compressed, wideField(at, CENLEN));
        }
    }

    public String getName() {
        return name;
    }

    @Override
    public String toString() {
        return new File(name).getName() + "@"
                + Integer.toHexString(System.identityHashCode(this));
    }

    public Enumeration<? extends ZipEntry> entries() {
        synchronized (lock) {
            ensureOpen();
            return new Entries(count);
        }
    }

    public Stream<? extends ZipEntry> stream() {
        synchronized (lock) {
            ensureOpen();
            // The characteristics the JVM reports, which leave the size out (fixture ZipFileWalk).
            Spliterator<ZipEntry> spliterator = new Spliterators.AbstractSpliterator<>(count,
                    Spliterator.ORDERED | Spliterator.DISTINCT | Spliterator.IMMUTABLE
                            | Spliterator.NONNULL) {
                private final Entries entries = new Entries(count);

                @Override
                public boolean tryAdvance(Consumer<? super ZipEntry> action) {
                    synchronized (lock) {
                        ensureOpen();
                    }
                    if (!entries.hasNext()) {
                        return false;
                    }
                    action.accept(entries.next());
                    return true;
                }
            };
            return StreamSupport.stream(spliterator, false);
        }
    }

    public int size() {
        synchronized (lock) {
            ensureOpen();
            return count;
        }
    }

    @Override
    public void close() throws IOException {
        synchronized (lock) {
            if (file == null) {
                return;
            }
            RandomAccessFile open = file;
            file = null;
            directory = null;
            records = null;
            names = null;
            index = null;
            open.close();
        }
    }

    private boolean isClosed() {
        synchronized (lock) {
            return file == null;
        }
    }

    /** The entries in the order of the central directory. */
    private final class Entries implements Enumeration<ZipEntry>, Iterator<ZipEntry> {
        private final int end;
        private int next;

        Entries(int end) {
            this.end = end;
        }

        @Override
        public boolean hasMoreElements() {
            return next < end;
        }

        @Override
        public boolean hasNext() {
            return hasMoreElements();
        }

        @Override
        public ZipEntry nextElement() {
            synchronized (lock) {
                ensureOpen();
                if (next >= end) {
                    throw new NoSuchElementException();
                }
                return entry(next++);
            }
        }

        @Override
        public ZipEntry next() {
            return nextElement();
        }

        @Override
        public Iterator<ZipEntry> asIterator() {
            return this;
        }
    }

    /** The bytes of one entry as the file holds them. It ends early where the file does. */
    private final class EntryData extends InputStream {
        private final long length;
        private final long header;      // the offset the central header gives
        private long start = -1;        // of the data, once the local header has been read
        private long left;
        private boolean closed;
        private boolean cutShort;   // a read has found the file to end before the entry does

        EntryData(long header, long length) {
            this.header = header;
            this.length = length;
            left = length;
        }

        // The local header is read when the data is first wanted, as on the JVM (fixture
        // ZipFileWalk). Its name and extra field may differ in length from the central ones.
        private void locate() throws IOException {
            if (start >= 0) {
                return;
            }
            // A position that is past the file or that the system refuses fails here.
            long at = prefix + header;
            // Past 2^63, and so past the end of the file.
            if (at < 0) {
                throw new EOFException();
            }
            byte[] b = new byte[LOCHDR];
            readAt(at, b, LOCHDR);
            if (ZipFields.u32(b, 0) != LOCSIG) {
                throw new ZipException("ZipFile invalid LOC header (bad signature)");
            }
            start = at + LOCHDR + ZipFields.u16(b, LOCNAM) + ZipFields.u16(b, LOCEXT);
        }

        private void ensureZipOpen() throws ZipException {
            if (file == null) {
                throw new ZipException("ZipFile closed");
            }
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) == 1 ? one[0] & 0xff : -1;
        }

        // As on the JVM, the length asked for is cut to what is left before the range is checked.
        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            synchronized (lock) {
                ensureZipOpen();
                if (closed) {
                    return -1;
                }
                locate();
                if (left == 0) {
                    return -1;
                }
                int wanted = (int) Math.min(len, left);
                if (wanted <= 0) {
                    return 0;
                }
                // A position past 2^63 is past the end of the file.
                long position = start + (length - left);
                if (position < 0) {
                    cutShort = true;
                    return -1;
                }
                file.seek(position);
                int count = file.read(b, off, wanted);
                if (count > 0) {
                    left -= count;
                } else if (count < 0) {
                    cutShort = true;
                }
                return count;
            }
        }

        // A negative count moves back, as far as the start of the entry (fixture ZipFileWalk).
        @Override
        public long skip(long n) throws IOException {
            synchronized (lock) {
                ensureZipOpen();
                // A closed stream has nothing ahead, and reports a move back without reading
                // the file (fixture ZipFileWalk).
                if (closed) {
                    return Math.max(left - length, Math.min(n, 0));
                }
                locate();
                long count = Math.max(left - length, Math.min(n, left));
                left -= count;
                // Back from where the file ended, there may be bytes again.
                if (count < 0) {
                    cutShort = false;
                }
                return count;
            }
        }

        @Override
        public int available() {
            synchronized (lock) {
                return file == null || closed || cutShort
                        ? 0
                        : (int) Math.min(left, Integer.MAX_VALUE);
            }
        }

        @Override
        public void close() {
            synchronized (lock) {
                closed = true;
            }
        }
    }

    /** A deflated entry, decompressed. */
    private final class InflatedData extends InflaterInputStream {
        private final long size;
        private boolean done;

        InflatedData(InputStream data, long compressed, long size) {
            // The page of Inflater asks for one byte more after raw deflate data.
            super(new SequenceInputStream(data, new ByteArrayInputStream(new byte[1])),
                    new Inflater(true), (int) Math.max(64, Math.min(compressed, 8192)));
            ownsInflater = true;
            this.size = size;
        }

        @Override
        void ensureOpen() throws IOException {
            super.ensureOpen();
            if (isClosed()) {
                throw new IOException("Stream closed");
            }
        }

        // What the entry's size says is left, and 0 once the data has ended or has given more.
        @Override
        public int available() {
            if (done || isClosed() || inf.finished()) {
                return 0;
            }
            return Math.clamp(size - inf.getBytesWritten(), 0, Integer.MAX_VALUE);
        }

        @Override
        public void close() throws IOException {
            super.close();
            done = true;
        }
    }
}
