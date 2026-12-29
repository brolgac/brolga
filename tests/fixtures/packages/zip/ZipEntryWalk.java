import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.attribute.FileTime;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/** Every public member of ZipEntry, and the times that the headers and extra fields carry. */
public class ZipEntryWalk extends ZipBytes {
    static String get(Run run) {
        try {
            return String.valueOf(run.run());
        } catch (Throwable e) {
            return e.getClass().getSimpleName();
        }
    }

    static String times(ZipEntry e) {
        return "t=" + e.getTime() + " local=" + get(e::getTimeLocal)
                + " m=" + get(e::getLastModifiedTime) + " a=" + e.getLastAccessTime()
                + " c=" + e.getCreationTime();
    }

    static String all(ZipEntry e) {
        return e.getName() + " " + times(e) + " s=" + e.getSize() + " cs=" + e.getCompressedSize()
                + " crc=" + e.getCrc() + " m=" + e.getMethod() + " comment=" + e.getComment()
                + " extra=" + Arrays.toString(e.getExtra()) + " dir=" + e.isDirectory();
    }

    static ZipEntry q() {
        return new ZipEntry("q");
    }

    static final class Sub extends ZipEntry {
        Sub() {
            super("sub");
        }
    }

    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
        say("fresh", () -> "s=" + q().getSize() + " cs=" + q().getCompressedSize() + " crc="
                + q().getCrc() + " m=" + q().getMethod() + " " + q().getComment() + " "
                + q().getExtra() + " " + times(q()));
        setters();
        lengths();
        copies();
        clock();
        fields();
        halfHour();
        ranges();
        headers();
        replaced();
    }

    /**
     * Where a set time becomes a FileTime too: only a time that stayed local moves with the zone.
     */
    static void ranges() {
        String[] locals = {"1979-12-31T23:59:59.999", "1980-01-01T00:00",
            "1980-01-01T00:00:00.000999999", "1980-01-01T00:00:00.001", "2099-12-31T23:59:59.999",
            "2100-01-01T00:00", "2107-12-31T23:59:59.999999999", "2108-01-01T00:00:00.123456789",
            "1600-01-01T00:00:00.123456789"};
        for (String zone : new String[] {"Pacific/Kiritimati", "Pacific/Pago_Pago"}) {
            for (String s : locals) {
                say(zone + " keeps " + s, () -> {
                    TimeZone.setDefault(TimeZone.getTimeZone(zone));
                    LocalDateTime time = LocalDateTime.parse(s);
                    ZipEntry local = q();
                    local.setTimeLocal(time);
                    ZipEntry epoch = q();
                    epoch.setTime(time.atZone(ZoneId.of(zone)).toInstant().toEpochMilli());
                    TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"));
                    return times(local) + " | " + times(epoch) + " | " + times(new ZipEntry(local))
                            + " | " + times((ZipEntry) epoch.clone());
                });
            }
        }
    }

    static ZipEntry read(int date, int time, java.util.function.Consumer<ZipEntry> before)
            throws Exception {
        byte[] bytes = zip(entry(y -> {
            y.date = date;
            y.time = time;
        }));
        var in = new ZipInputStream(new ByteArrayInputStream(bytes)) {
            @Override
            protected ZipEntry createZipEntry(String name) {
                ZipEntry e = new ZipEntry(name);
                before.accept(e);
                return e;
            }
        };
        return in.getNextEntry();
    }

    /** Header times that a zone skips or repeats, and a header over a time already set. */
    static void headers() {
        int[][] dos = {{22634, 5056}, {22883, 3008}, {22875, 3008}, {22854, 4576}, {22663, 3488},
            // Fields that are no date and roll over into a skipped or repeated time.
            {13661, 3006}, {22883, 2016}, {22882, 52416}, {22883, 3006}, {22875, 3006},
            {22663, 3486}, {22634, 2016}};
        for (String zone : new String[] {"America/New_York", "Europe/London",
            "Australia/Lord_Howe"}) {
            for (int[] d : dos) {
                say(zone + " header " + d[0] + " " + d[1], () -> {
                    TimeZone.setDefault(TimeZone.getTimeZone(zone));
                    ZipEntry e = read(d[0], d[1], y -> {});
                    return times(e) + " | " + times(new ZipEntry(e)) + " | "
                            + times((ZipEntry) e.clone());
                });
            }
        }
        for (String s : new String[] {"2000-06-01T00:00", "1900-01-01T00:00"}) {
            say("header after setTimeLocal " + s, () -> times(
                    read(22693, 0, e -> e.setTimeLocal(LocalDateTime.parse(s)))));
            say("header after setTime " + s, () -> times(read(22693, 0,
                    e -> e.setTime(LocalDateTime.parse(s).toInstant(ZoneOffset.UTC)
                            .toEpochMilli()))));
        }
        say("set after a header", () -> {
            ZipEntry e = read(22693, 0, y -> {});
            e.setTime(2000000000000L);
            String first = times(e);
            e.setTimeLocal(LocalDateTime.parse("2001-01-01T01:01:01"));
            return first + " | " + times(e);
        });
    }

    /** What a set time takes the place of, and what getLastModifiedTime asks. */
    static void replaced() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
        say("extra then setTime", () -> {
            ZipEntry e = q();
            e.setExtra(stamps(1, 7));
            e.setTime(2000000000000L);
            return times(e) + " " + Arrays.toString(e.getExtra());
        });
        say("extra then setTimeLocal", () -> {
            ZipEntry e = q();
            e.setExtra(stamps(1, 7));
            e.setTimeLocal(LocalDateTime.parse("2001-01-01T01:01:01"));
            return times(e);
        });
        say("setTime then extra", () -> {
            ZipEntry e = q();
            e.setTime(2000000000000L);
            e.setExtra(stamps(1, 7));
            return times(e);
        });
        say("an overridden getTime", () -> {
            var e = new ZipEntry("a") {
                @Override
                public long getTime() {
                    return 5;
                }
            };
            String unset = String.valueOf(e.getLastModifiedTime());
            e.setTime(2000000000000L);
            return unset + " " + e.getLastModifiedTime();
        });
    }

    /** A zone that is not a whole number of hours from UTC. */
    static void halfHour() {
        for (String zone : new String[] {"Asia/Kolkata", "America/St_Johns"}) {
            TimeZone.setDefault(TimeZone.getTimeZone(zone));
            clock();
            fields();
        }
    }

    static void setters() {
        say("null name", () -> new ZipEntry((String) null));
        say("null entry", () -> new ZipEntry((ZipEntry) null));
        say("name", () -> q().getName() + q() + (q().hashCode() == "q".hashCode()));
        say("equals", () -> q().equals(q()));
        say("folders", () -> new ZipEntry("").isDirectory() + " " + new ZipEntry("/").isDirectory()
                + new ZipEntry("a\\").isDirectory());
        for (long v : new long[] {-5, -1, 0, 0xffffffffL, 0x100000000L, Long.MAX_VALUE}) {
            say("size " + v, () -> {
                ZipEntry e = q();
                e.setSize(v);
                return e.getSize();
            });
            say("csize " + v, () -> {
                ZipEntry e = q();
                e.setCompressedSize(v);
                return e.getCompressedSize();
            });
            say("crc " + v, () -> {
                ZipEntry e = q();
                e.setCrc(v);
                return e.getCrc();
            });
        }
        for (int v : new int[] {-1, 0, 8, 9, 12}) {
            say("method " + v, () -> {
                ZipEntry e = q();
                e.setMethod(v);
                return e.getMethod();
            });
        }
    }

    static void lengths() {
        for (int n : new int[] {65489, 65490, 65536}) {
            say("name of " + n, () -> new ZipEntry("x".repeat(n)).getName().length());
        }
        say("name of two-byte chars", () -> new ZipEntry("\u00e4".repeat(40000)).getName().length());
        for (int n : new int[] {65488, 65489}) {
            say("comment of " + n, () -> {
                ZipEntry e = q();
                e.setComment("x".repeat(n));
                return e.getComment().length();
            });
            say("extra of " + n, () -> {
                ZipEntry e = q();
                e.setExtra(new byte[n]);
                return e.getExtra().length;
            });
        }
        say("comment then extra", () -> {
            ZipEntry e = q();
            e.setComment("x".repeat(40000));
            e.setExtra(new byte[40000]);
            return 0;
        });
        say("extra then comment", () -> {
            ZipEntry e = q();
            e.setExtra(new byte[40000]);
            e.setComment("x".repeat(40000));
            return 0;
        });
        say("comment unset", () -> {
            ZipEntry e = q();
            e.setComment("a");
            e.setComment(null);
            return e.getComment();
        });
    }

    static void copies() {
        say("copies", () -> {
            ZipEntry e = q();
            byte[] extra = {9, 0, 0, 0};
            e.setExtra(extra);
            e.setLastAccessTime(FileTime.fromMillis(5));
            e.setCreationTime(FileTime.fromMillis(6));
            e.setTime(2000000000000L);
            e.setComment("c");
            e.setSize(1);
            e.setCrc(2);
            e.setMethod(8);
            e.setCompressedSize(3);
            ZipEntry copy = new ZipEntry(e);
            ZipEntry clone = (ZipEntry) e.clone();
            return all(copy) + " | " + all(clone) + " | " + (e.getExtra() == extra) + " "
                    + (copy.getExtra() == extra) + " " + (clone.getExtra() == extra) + " "
                    + (clone != e);
        });
        say("clone of a subclass", () -> new Sub().clone().getClass().getSimpleName());
    }

    static void clock() {
        long[] instants = {0, -1, 1, 1000000000123L, 315532799999L, 315532800000L, 315550799000L,
            1710055800000L, 1730611800000L, 1730615400000L, 4354819199000L, 4354837200000L,
            -5000000000000L, Long.MAX_VALUE, Long.MIN_VALUE};
        for (long t : instants) {
            say("setTime " + t, () -> {
                ZipEntry e = q();
                e.setTime(t);
                return times(e);
            });
        }
        String[] locals = {"2000-01-02T03:04:05.123456789", "1979-12-31T23:59:59",
            "1980-01-01T00:00:01.5", "2107-12-31T23:59:59.999", "2108-01-01T00:00",
            "1600-05-05T05:05", "2024-03-10T02:30", "2024-11-03T01:30", "+999999999-01-01T00:00"};
        for (String s : locals) {
            say("setTimeLocal " + s, () -> {
                ZipEntry e = q();
                e.setTimeLocal(LocalDateTime.parse(s));
                return times(e);
            });
        }
        say("setTimeLocal null", () -> {
            q().setTimeLocal(null);
            return 0;
        });
        FileTime[] files = {FileTime.fromMillis(1000000000123L),
            FileTime.from(1000000000123456789L, TimeUnit.NANOSECONDS), FileTime.fromMillis(-1),
            FileTime.from(Long.MAX_VALUE, TimeUnit.DAYS)};
        for (FileTime f : files) {
            say("modified " + f, () -> {
                ZipEntry e = q();
                return (e.setLastModifiedTime(f) == e) + " " + times(e);
            });
            say("accessed and created " + f, () -> {
                ZipEntry e = q();
                e.setTime(0);
                return (e.setLastAccessTime(f) == e) + " " + (e.setCreationTime(f) == e) + " "
                        + times(e);
            });
        }
        say("modified null", () -> q().setLastModifiedTime(null));
        say("accessed null", () -> q().setLastAccessTime(null));
        say("created null", () -> q().setCreationTime(null));
        say("the last setter wins", () -> {
            ZipEntry e = q();
            e.setLastModifiedTime(FileTime.fromMillis(1000000000123L));
            e.setTime(2000000000000L);
            String first = times(e);
            e.setLastModifiedTime(FileTime.fromMillis(1000000000123L));
            String second = times(e);
            e.setTimeLocal(LocalDateTime.parse("2001-01-01T01:01:01"));
            return first + " | " + second + " | " + times(e);
        });
        say("another zone", () -> {
            ZipEntry e = q();
            e.setTimeLocal(LocalDateTime.parse("2000-01-01T00:00"));
            long before = e.getTime();
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
            String after = before + " " + e.getTime() + " " + e.getTimeLocal();
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
            return after;
        });
    }

    static byte[] stamps(int flags, int... seconds) {
        var out = new ByteArrayOutputStream();
        out.write(flags);
        for (int s : seconds) {
            number(out, s, 4);
        }
        return block(0x5455, out.toByteArray());
    }

    static byte[] ntfs(int attribute, int size, long... ticks) {
        var out = new ByteArrayOutputStream();
        number(out, 0, 4);
        number(out, attribute, 2);
        number(out, size, 2);
        for (long t : ticks) {
            number(out, t, 8);
        }
        return block(0x000a, out.toByteArray());
    }

    static long windows(long seconds) {
        return (seconds + 11644473600L) * 10_000_000;
    }

    /** One extra field, set, read from a local header and read from a central one. */
    static void extra(String what, byte[] x) {
        say(what + " set", () -> {
            ZipEntry e = q();
            e.setExtra(x);
            return times(e) + " " + e.getSize();
        });
        say(what + " local", () -> {
            var in = new ZipInputStream(new ByteArrayInputStream(zip(entry(y -> y.localExtra = x))));
            return all(in.getNextEntry());
        });
        say(what + " central", () -> {
            try (var zip = new ZipFile(file(zip(entry(y -> {
                y.centralExtra = x;
                y.localExtra = stamps(1, 5);
            }))))) {
                return all(zip.getEntry("a"));
            }
        });
    }

    static void fields() {
        long w1 = windows(1000000), w2 = windows(2000000), w3 = windows(3000000);
        extra("stamp", stamps(1, 1000000));
        extra("three stamps", stamps(7, 1000000, 2000000, 3000000));
        extra("flags for three, one stamp", stamps(7, 1000000));
        extra("access only", stamps(2, 2000000));
        extra("access and creation", stamps(6, 2000000, 3000000));
        extra("negative stamp", stamps(1, -5));
        extra("empty stamp field", block(0x5455, new byte[0]));
        extra("flags only", stamps(1));
        extra("ntfs", ntfs(1, 24, w1, w2, w3));
        extra("ntfs odd ticks", ntfs(1, 24, windows(1) + 15, Long.MIN_VALUE, Long.MAX_VALUE));
        extra("ntfs extremes", ntfs(1, 24, Long.MIN_VALUE, 0, -1));
        extra("ntfs other attribute", ntfs(2, 24, w1, w2, w3));
        extra("ntfs short attribute", ntfs(1, 16, w1, w2));
        extra("old unix", block(0x5855, new byte[] {1, 0, 0, 0, 2, 0, 0, 0}));
        extra("ntfs then stamp", join(ntfs(1, 24, w1, w2, w3), stamps(1, 7)));
        extra("stamp then ntfs", join(stamps(1, 7), ntfs(1, 24, w1, w2, w3)));
        extra("tiny", new byte[] {9, 0});
        for (int[] dos : new int[][] {{0, 0}, {0x21, 0}, {0x5a00, 0}, {0x5be0, 0}, {0xffff, 0xffff},
            {0x5a8f, 0xffff}, {0, 0x6000}, {0x5a8f, 0x1f}}) {
            say("dos " + dos[0] + " " + dos[1], () -> {
                try (var zip = new ZipFile(file(zip(entry(y -> {
                    y.date = dos[0];
                    y.time = dos[1];
                }))))) {
                    return all(zip.getEntry("a"));
                }
            });
        }
        say("an overrun stops the walk", () -> {
            ZipEntry e = q();
            e.setExtra(join(new byte[] {9, 0, 100, 0}, stamps(1, 7)));
            return times(e);
        });
        say("unset extra keeps the times", () -> {
            ZipEntry e = q();
            e.setExtra(stamps(7, 5, 6, 7));
            e.setExtra(null);
            return times(e) + " " + e.getExtra();
        });
        say("sizes are not taken", () -> {
            ZipEntry e = q();
            e.setSize(IN_ZIP64);
            e.setExtra(zip64(100, 50));
            return e.getSize() + " " + e.getCompressedSize();
        });
    }
}
