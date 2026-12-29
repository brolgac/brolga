package java.util.zip;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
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

    // NTFS extra field (APPNOTE.TXT 4.5.5).
    private static final int NTFS_TAG = 0x000a;

    // From 1601, where NTFS times start, to 1970, in microseconds.
    private static final long NTFS_EPOCH_MICROS = 11_644_473_600_000_000L;

    // The years in which a time that is set stays a local time; outside them it becomes a FileTime
    // too, which is written as an extra field. Neither range is the whole MS-DOS one, 1980 to 2107:
    // setTime stops after 2099, and setTimeLocal takes the first instant of 1980 as too early, as
    // the JVM does (fixture ZipEntryWalk).
    private static final int FIRST_YEAR = 1980;
    private static final int LAST_YEAR_OF_SET_TIME = 2099;
    private static final int LAST_YEAR_OF_SET_TIME_LOCAL = 2107;

    // The widths in bits of the fields of an MS-DOS date and time (APPNOTE.TXT 4.4.6), from the
    // high bits down: years since 1980, month, day, hour, minute and two-second steps.
    private static final int[] DOS_WIDTHS = {7, 4, 5, 5, 6, 5};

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
    /** Whether the program set compressedSize, which a header's value does not count as. */
    boolean compressedSizeSet;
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
        compressedSizeSet = e.compressedSizeSet;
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
        ZonedDateTime zoned = at.atZone(ZoneId.systemDefault());
        // A number whose fields are no date takes the later of the two times that a repeated
        // hour gives, a date the earlier one (fixture ZipEntryWalk).
        // Rolling over changes the number of a time whose fields were no date.
        if (local == null && pack(at) != (int) dosTime) {
            zoned = zoned.withLaterOffsetAtOverlap();
        }
        return zoned.toInstant().toEpochMilli();
    }

    public void setTimeLocal(LocalDateTime time) {
        LocalDateTime at = time.truncatedTo(ChronoUnit.MILLIS);
        // Not a constant of the class: every program with an entry would then hold java.time.
        boolean inRange = at.isAfter(LocalDateTime.of(FIRST_YEAR, 1, 1, 0, 0))
                && at.getYear() <= LAST_YEAR_OF_SET_TIME_LOCAL;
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
        int[] f = fields(dosTime);
        return LocalDateTime.of(f[0], f[1], f[2], f[3], f[4], f[5]);
    }

    /** Takes a header's MS-DOS number in place of a time that was set. */
    void setDosTime(long number) {
        dosTime = number;
        local = null;
    }

    private void keep(LocalDateTime at, FileTime time) {
        dosTime = NO_TIME;
        local = at;
        modified = time;
    }

    /** Whether there is an MS-DOS time to write: one from a header, or one the program set. */
    boolean hasSetTime() {
        return local != null || dosTime != NO_TIME;
    }

    /**
     * The MS-DOS number to write, when hasSetTime(): a header's as it stands, else that of the
     * local time. A year before 1980 gives the first day of 1980, and one past 2107 loses its
     * high bits (fixture ZipWriteBytes).
     */
    int dosNumber() {
        if (local == null) {
            return (int) dosTime;
        }
        return pack(local.getYear() < FIRST_YEAR
                ? LocalDateTime.of(FIRST_YEAR, 1, 1, 0, 0)
                : local);
    }

    /**
     * The extra field block for the times that are not in the MS-DOS number, empty when there are
     * none: the extended timestamp (extrafld.txt, "UT"), whose central form has the modification
     * time only, or, when a time is past its signed 4 bytes, the NTFS field, which is the same in
     * both headers (APPNOTE.TXT 4.5.5).
     */
    byte[] timeField(boolean central) {
        FileTime[] times = {modified, accessed, created};
        int flags = 0;
        boolean late = false;
        for (int which = 0; which < 3; which++) {
            if (times[which] != null) {
                flags |= 1 << which;
                late |= times[which].to(TimeUnit.SECONDS) > Integer.MAX_VALUE;
            }
        }
        if (flags == 0) {
            return new byte[0];
        }
        if (late) {
            ByteBuffer b = ByteBuffer.allocate(36).order(ByteOrder.LITTLE_ENDIAN);
            b.putShort((short) NTFS_TAG).putShort((short) 32);
            // Reserved, then attribute 1 with its size.
            b.putInt(0).putShort((short) 1).putShort((short) 24);
            for (FileTime time : times) {
                b.putLong(time == null
                        ? Long.MIN_VALUE
                        : (time.to(TimeUnit.MICROSECONDS) + NTFS_EPOCH_MICROS) * 10);
            }
            return b.array();
        }
        int written = central ? flags & 1 : flags;
        int length = 1 + 4 * Integer.bitCount(written);
        ByteBuffer b = ByteBuffer.allocate(4 + length).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort((short) ZipFields.TIMESTAMP_TAG).putShort((short) length).put((byte) flags);
        for (int which = 0; which < 3; which++) {
            if ((written & 1 << which) != 0) {
                b.putInt((int) times[which].to(TimeUnit.SECONDS));
            }
        }
        return b.array();
    }

    /**
     * The time of a number whose fields may be out of their ranges: each counts on from the start
     * of the year, so month 0 is December of the year before (fixture ZipEntryWalk).
     */
    private static LocalDateTime rolledOver(long number) {
        int[] f = fields(number);
        return LocalDateTime.of(f[0], 1, 1, 0, 0)
                .plusMonths(f[1] - 1)
                .plusDays(f[2] - 1)
                .plusHours(f[3])
                .plusMinutes(f[4])
                .plusSeconds(f[5]);
    }

    /** The MS-DOS number of a time; a year past the width of its field loses its high bits. */
    private static int pack(LocalDateTime at) {
        int[] values = {at.getYear() - FIRST_YEAR, at.getMonthValue(), at.getDayOfMonth(),
            at.getHour(), at.getMinute(), at.getSecond() / 2};
        int number = 0;
        for (int i = 0; i < DOS_WIDTHS.length; i++) {
            number = number << DOS_WIDTHS[i] | values[i];
        }
        return number;
    }

    /** The year, month, day, hour, minute and second that an MS-DOS number holds. */
    private static int[] fields(long number) {
        var values = new int[DOS_WIDTHS.length];
        for (int i = DOS_WIDTHS.length - 1; i >= 0; i--) {
            values[i] = (int) number & (1 << DOS_WIDTHS[i]) - 1;
            number >>>= DOS_WIDTHS[i];
        }
        values[0] += FIRST_YEAR;
        values[5] *= 2;
        return values;
    }

    public ZipEntry setLastModifiedTime(FileTime time) {
        Objects.requireNonNull(time, "lastModifiedTime");
        // The MS-DOS date that gets written is that of this call, in this zone, unlike that of a
        // time from an extra field (fixture ZipWriteBytes).
        keep(LocalDateTime.ofInstant(
                Instant.ofEpochMilli(time.toMillis()), ZoneId.systemDefault()), time);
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
        compressedSizeSet = true;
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
            } else if (tag == ZipFields.TIMESTAMP_TAG) {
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
