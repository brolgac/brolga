package java.util.zip;

import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/** An entry of a zip archive. */
public class ZipEntry implements ZipConstants, Cloneable {
    public static final int STORED = 0;
    public static final int DEFLATED = 8;

    // Name, extra field and comment share the 65,535 bytes of a central header (APPNOTE.TXT
    // 4.4.10). The documentation counts them against that; the JVM counts chars (fixture
    // ZipEntryWalk).
    private static final int ROOM = 0xffff - CENHDR;

    // NTFS extra field (APPNOTE.TXT 4.5.5) and extended timestamp (Info-ZIP extrafld.txt, "UT").
    private static final int NTFS_TAG = 0x000a;
    private static final int TIMESTAMP_TAG = 0x5455;

    // From 1601, where NTFS times start, to 1970, in microseconds.
    private static final long NTFS_EPOCH_MICROS = 11_644_473_600_000_000L;

    // The years in which a time that is set stays a local time; outside them it becomes a FileTime
    // too, which is written as an extra field. Neither range is the whole MS-DOS one, 1980 to 2107:
    // setTime stops after 2099, and setTimeLocal takes the first instant of 1980 as too early, as
    // the JVM does (fixture ZipEntryWalk).
    private static final int FIRST_YEAR = 1980;
    private static final int LAST_YEAR_OF_SET_TIME = 2099;
    private static final int LAST_YEAR_OF_SET_TIME_LOCAL = 2107;
    private static final LocalDateTime DOS_START = LocalDateTime.of(FIRST_YEAR, 1, 1, 0, 0);

    /** No MS-DOS time. Its low 32 bits are all ones, which is no date (fixture ZipEntryWalk). */
    static final long NO_TIME = -1;

    final String name;
    /**
     * The MS-DOS date and time of a header (APPNOTE.TXT 4.4.6), date in the high half, as it
     * stands there: it need not be a date. NO_TIME when local is set.
     */
    private long dosTime = NO_TIME;
    /** The time the program has set, to the millisecond; null when dosTime is what there is. */
    private LocalDateTime local;
    /**
     * A last modification time from an extra field, a FileTime or a set time out of range; it wins
     * over dosTime and local.
     */
    FileTime modified;
    private FileTime accessed;
    private FileTime created;
    long crc = -1;
    long size = -1;
    long compressedSize = -1;
    int method = -1;
    byte[] extra;
    String comment;

    public ZipEntry(String name) {
        Objects.requireNonNull(name, "name");
        if (name.length() > ROOM) {
            throw new IllegalArgumentException("entry name too long");
        }
        this.name = name;
    }

    public ZipEntry(ZipEntry e) {
        Objects.requireNonNull(e, "entry");
        name = e.name;
        dosTime = e.dosTime;
        local = e.local;
        modified = e.modified;
        accessed = e.accessed;
        created = e.created;
        crc = e.crc;
        size = e.size;
        compressedSize = e.compressedSize;
        method = e.method;
        extra = e.extra;
        comment = e.comment;
    }

    public String getName() {
        return name;
    }

    public void setTime(long time) {
        LocalDateTime at =
                LocalDateTime.ofInstant(Instant.ofEpochMilli(time), ZoneId.systemDefault());
        boolean inRange = at.getYear() >= FIRST_YEAR && at.getYear() <= LAST_YEAR_OF_SET_TIME;
        keep(at, inRange ? null : FileTime.from(time, TimeUnit.MILLISECONDS));
    }

    public long getTime() {
        if (modified != null) {
            return modified.toMillis();
        }
        if (local == null && dosTime == NO_TIME) {
            return -1;
        }
        LocalDateTime at = local != null ? local : rolledOver(dosTime);
        return at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    public void setTimeLocal(LocalDateTime time) {
        LocalDateTime at = time.truncatedTo(ChronoUnit.MILLIS);
        boolean inRange = at.isAfter(DOS_START) && at.getYear() <= LAST_YEAR_OF_SET_TIME_LOCAL;
        // The FileTime keeps the nanoseconds (fixture ZipEntryWalk).
        keep(at, inRange ? null : FileTime.from(time.atZone(ZoneId.systemDefault()).toInstant()));
    }

    public LocalDateTime getTimeLocal() {
        if (modified != null) {
            return LocalDateTime.ofInstant(modified.toInstant(), ZoneId.systemDefault());
        }
        if (local != null) {
            return local;
        }
        // Throws DateTimeException for fields that are no date, NO_TIME's among them.
        return LocalDateTime.of(year(dosTime), month(dosTime), day(dosTime), hour(dosTime),
                minute(dosTime), second(dosTime));
    }

    /** Takes a header's MS-DOS number in place of a time that was set. */
    void setDosTime(long number) {
        dosTime = number;
        local = null;
    }

    private void keep(LocalDateTime at, FileTime outOfRange) {
        dosTime = NO_TIME;
        local = at;
        modified = outOfRange;
    }

    /**
     * The time of a number whose fields may be out of their ranges: each counts on from the start
     * of the year, so month 0 is December of the year before (fixture ZipEntryWalk).
     */
    private static LocalDateTime rolledOver(long number) {
        return LocalDateTime.of(year(number), 1, 1, 0, 0)
                .plusMonths(month(number) - 1)
                .plusDays(day(number) - 1)
                .plusHours(hour(number))
                .plusMinutes(minute(number))
                .plusSeconds(second(number));
    }

    // The fields of an MS-DOS date and time, from the high bits down: 7 of years since 1980, 4 of
    // month, 5 of day, 5 of hour, 6 of minute and 5 of two-second steps.
    private static int year(long number) {
        return (int) (number >>> 25 & 0x7f) + FIRST_YEAR;
    }

    private static int month(long number) {
        return (int) (number >>> 21 & 0xf);
    }

    private static int day(long number) {
        return (int) (number >>> 16 & 0x1f);
    }

    private static int hour(long number) {
        return (int) (number >>> 11 & 0x1f);
    }

    private static int minute(long number) {
        return (int) (number >>> 5 & 0x3f);
    }

    private static int second(long number) {
        return (int) (number & 0x1f) * 2;
    }

    public ZipEntry setLastModifiedTime(FileTime time) {
        modified = Objects.requireNonNull(time, "lastModifiedTime");
        return this;
    }

    public FileTime getLastModifiedTime() {
        if (modified != null) {
            return modified;
        }
        if (local == null && dosTime == NO_TIME) {
            return null;
        }
        return FileTime.from(getTime(), TimeUnit.MILLISECONDS);
    }

    public ZipEntry setLastAccessTime(FileTime time) {
        accessed = Objects.requireNonNull(time, "lastAccessTime");
        return this;
    }

    public FileTime getLastAccessTime() {
        return accessed;
    }

    public ZipEntry setCreationTime(FileTime time) {
        created = Objects.requireNonNull(time, "creationTime");
        return this;
    }

    public FileTime getCreationTime() {
        return created;
    }

    public void setSize(long size) {
        if (size < 0) {
            throw new IllegalArgumentException("invalid entry size");
        }
        this.size = size;
    }

    public long getSize() {
        return size;
    }

    public long getCompressedSize() {
        return compressedSize;
    }

    public void setCompressedSize(long csize) {
        compressedSize = csize;
    }

    public void setCrc(long crc) {
        if (crc < 0 || crc > 0xffffffffL) {
            throw new IllegalArgumentException("invalid entry crc-32");
        }
        this.crc = crc;
    }

    public long getCrc() {
        return crc;
    }

    public void setMethod(int method) {
        if (method != STORED && method != DEFLATED) {
            throw new IllegalArgumentException("invalid compression method");
        }
        this.method = method;
    }

    public int getMethod() {
        return method;
    }

    public void setExtra(byte[] extra) {
        if (extra != null && extra.length > ROOM - name.length() - length(comment)) {
            throw new IllegalArgumentException("invalid extra field length");
        }
        takeExtra(extra);
    }

    public byte[] getExtra() {
        return extra;
    }

    public void setComment(String comment) {
        int taken = name.length() + (extra == null ? 0 : extra.length);
        if (comment != null && comment.length() > ROOM - taken) {
            throw new IllegalArgumentException("entry comment too long");
        }
        this.comment = comment;
    }

    public String getComment() {
        return comment;
    }

    private static int length(String s) {
        return s == null ? 0 : s.length();
    }

    /**
     * Keeps the array and takes the times its fields hold; a later field wins. A field that runs
     * past the end stops the walk (fixture ZipEntryWalk).
     */
    void takeExtra(byte[] data) {
        extra = data;
        if (data == null) {
            return;
        }
        int at = 0;
        while (at + 4 <= data.length) {
            int tag = ZipFields.u16(data, at);
            int length = ZipFields.u16(data, at + 2);
            at += 4;
            if (length > data.length - at) {
                return;
            }
            if (tag == NTFS_TAG) {
                takeNtfs(data, at, length);
            } else if (tag == TIMESTAMP_TAG) {
                takeTimestamps(data, at, length);
            }
            at += length;
        }
    }

    // 4 reserved bytes, then attribute 1 of 24 bytes: modification, access and creation time.
    private void takeNtfs(byte[] data, int at, int length) {
        if (length < 32 || ZipFields.u16(data, at + 4) != 1 || ZipFields.u16(data, at + 6) != 24) {
            return;
        }
        FileTime time = ntfsTime(data, at + 8);
        if (time != null) {
            modified = time;
        }
        time = ntfsTime(data, at + 16);
        if (time != null) {
            accessed = time;
        }
        time = ntfsTime(data, at + 24);
        if (time != null) {
            created = time;
        }
    }

    // Tenths of a microsecond since 1601 (extrafld.txt, the NTFS field), read as signed, as the JVM
    // reads them. The smallest value gives no time (fixture ZipEntryWalk).
    private static FileTime ntfsTime(byte[] data, int at) {
        long ticks = ZipFields.u64(data, at);
        return ticks == Long.MIN_VALUE
                ? null
                : FileTime.from(ticks / 10 - NTFS_EPOCH_MICROS, TimeUnit.MICROSECONDS);
    }

    // A flag byte, then for each of its low three bits a signed 4-byte count of seconds since
    // 1970 (extrafld.txt, "UT"). A central header carries the first time only, whatever the flags say.
    private void takeTimestamps(byte[] data, int at, int length) {
        if (length == 0) {
            return;
        }
        int flags = data[at];
        int next = 1;
        for (int which = 0; which < 3; which++) {
            if ((flags & 1 << which) == 0 || next + 4 > length) {
                continue;
            }
            FileTime time =
                    FileTime.from((int) ZipFields.u32(data, at + next), TimeUnit.SECONDS);
            next += 4;
            switch (which) {
                case 0 -> modified = time;
                case 1 -> accessed = time;
                default -> created = time;
            }
        }
    }

    public boolean isDirectory() {
        return name.endsWith("/");
    }

    @Override
    public String toString() {
        return name;
    }

    @Override
    public int hashCode() {
        return name.hashCode();
    }

    @Override
    public Object clone() {
        try {
            ZipEntry copy = (ZipEntry) super.clone();
            if (extra != null) {
                copy.extra = extra.clone();
            }
            return copy;
        } catch (CloneNotSupportedException e) {
            throw new InternalError(e);
        }
    }
}
