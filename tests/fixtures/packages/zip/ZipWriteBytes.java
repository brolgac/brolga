import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.attribute.FileTime;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** The bytes ZipOutputStream writes for each kind of entry, and what the readers make of them. */
public class ZipWriteBytes extends ZipBytes {
    static final long WHEN = 1_000_000_000_000L;
    static final byte[] HELLO = "hello".getBytes(StandardCharsets.UTF_8);
    static final long HELLO_CRC = 0x3610a686L;

    interface Body {
        void write(ZipOutputStream zip) throws Exception;
    }

    static ZipEntry entry(String name) {
        ZipEntry e = new ZipEntry(name);
        e.setTime(WHEN);
        return e;
    }

    static ZipEntry stored(String name, byte[] data) {
        ZipEntry e = entry(name);
        e.setMethod(ZipEntry.STORED);
        e.setSize(data.length);
        CRC32 crc = new CRC32();
        crc.update(data);
        e.setCrc(crc.getValue());
        return e;
    }

    static byte[] archive(Charset charset, Body body) throws Exception {
        var out = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(out, charset)) {
            body.write(zip);
        }
        return out.toByteArray();
    }

    static String hex(byte[] bytes) {
        return HexFormat.of().formatHex(bytes);
    }

    static void bytes(String what, Body body) {
        say(what, () -> hex(archive(StandardCharsets.UTF_8, body)));
    }

    /** One entry with these settings and five bytes of data. */
    static void one(String what, Consumer<ZipEntry> change) {
        bytes(what, zip -> {
            ZipEntry e = entry("a");
            change.accept(e);
            zip.putNextEntry(e);
            zip.write(HELLO);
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

    public static void main(String[] args) throws Exception {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
        kinds();
        times();
        extras();
        names();
        later();
        wide();
        copiedSizes();
        levels();
        readBack();
        many();
    }

    static void kinds() {
        bytes("nothing", zip -> {});
        one("deflated", e -> {});
        bytes("empty deflated", zip -> zip.putNextEntry(entry("a")));
        bytes("stored", zip -> {
            zip.putNextEntry(stored("a", HELLO));
            zip.write(HELLO);
        });
        bytes("stored by the stream's method", zip -> {
            zip.setMethod(ZipOutputStream.STORED);
            ZipEntry e = entry("a");
            e.setSize(0);
            e.setCrc(0);
            zip.putNextEntry(e);
        });
        bytes("an entry's method over the stream's", zip -> {
            zip.setMethod(ZipOutputStream.STORED);
            ZipEntry e = entry("a");
            e.setMethod(ZipEntry.DEFLATED);
            zip.putNextEntry(e);
            zip.write(1);
        });
        bytes("compressed size for a stored one", zip -> {
            ZipEntry e = entry("a");
            e.setMethod(ZipEntry.STORED);
            e.setCompressedSize(0);
            e.setCrc(0);
            zip.putNextEntry(e);
        });
        bytes("two", zip -> {
            zip.putNextEntry(entry("a"));
            zip.write(1);
            zip.putNextEntry(stored("b", HELLO));
            zip.write(HELLO, 0, 2);
            zip.write(HELLO, 2, 3);
            zip.closeEntry();
            zip.closeEntry();
            zip.putNextEntry(entry("c/"));
            zip.setComment("after");
        });
        // Which of the three values are known beforehand decides on the data descriptor.
        for (int known = 0; known < 8; known++) {
            int given = known;
            one("known " + known, e -> {
                if ((given & 1) != 0) {
                    e.setSize(5);
                }
                if ((given & 2) != 0) {
                    e.setCompressedSize(7);
                }
                if ((given & 4) != 0) {
                    e.setCrc(HELLO_CRC);
                }
            });
        }
        one("a compressed size set to -1", e -> {
            e.setSize(5);
            e.setCrc(HELLO_CRC);
            e.setCompressedSize(-1);
        });
        one("wrong values that a descriptor replaces", e -> {
            e.setSize(99);
            e.setCrc(99);
        });
    }

    static void times() {
        String[] locals = {"1975-05-05T05:05:05", "1980-01-01T00:00", "1980-01-01T00:00:03.999",
            "2024-03-10T02:30", "2024-11-03T01:30", "2099-12-31T23:59:59", "2101-01-01T01:01",
            "2109-01-01T01:01", "1600-01-01T00:00:00.123456789"};
        for (String s : locals) {
            one("setTimeLocal " + s, e -> e.setTimeLocal(LocalDateTime.parse(s)));
        }
        long[] millis = {0, -1, -1001, 315532800000L, 315550800000L, 1730615400000L,
            4102462799999L, 4102462800000L, 2147483647999L, 2147483648000L, -2147483648000L,
            -2147483649000L, -5_000_000_000_000L, 5_000_000_000_000L, Long.MAX_VALUE,
            Long.MIN_VALUE};
        for (long t : millis) {
            one("setTime " + t, e -> e.setTime(t));
            FileTime f = FileTime.fromMillis(t);
            one("modified " + t, e -> e.setLastModifiedTime(f));
            one("accessed " + t, e -> e.setLastAccessTime(f));
            one("created " + t, e -> e.setCreationTime(f));
        }
        one("all times", e -> {
            e.setLastModifiedTime(FileTime.fromMillis(1_111_111_111_999L));
            e.setLastAccessTime(FileTime.fromMillis(1_222_222_222_222L));
            e.setCreationTime(FileTime.from(123_456_789_012L, TimeUnit.NANOSECONDS));
        });
        one("all times past 2038", e -> {
            e.setLastModifiedTime(FileTime.fromMillis(3_000_000_000_000L));
            e.setLastAccessTime(FileTime.fromMillis(5));
            e.setCreationTime(FileTime.from(123_456_789_012L, TimeUnit.NANOSECONDS));
        });
        one("times past a long", e -> {
            e.setLastModifiedTime(FileTime.from(Long.MAX_VALUE, TimeUnit.DAYS));
            e.setLastAccessTime(FileTime.from(Long.MIN_VALUE, TimeUnit.DAYS));
        });
        one("modified in another zone", e -> {
            e.setLastModifiedTime(FileTime.fromMillis(1_100_000_000_000L));
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"));
        });
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
        one("set in another zone", e -> {
            e.setTimeLocal(LocalDateTime.parse("2000-01-01T10:00"));
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"));
        });
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
        // An entry with no time, or one from an extra field only, takes the time of writing.
        for (boolean extra : new boolean[] {false, true}) {
            say("stamped now" + (extra ? " over an extra field's" : ""), () -> {
                long before = System.currentTimeMillis();
                ZipEntry e = new ZipEntry("a");
                if (extra) {
                    e.setExtra(stamps(1, 7));
                }
                byte[] written = archive(StandardCharsets.UTF_8, zip -> zip.putNextEntry(e));
                Arrays.fill(written, 10, 14, (byte) 0);
                int central = written.length - 22 - 47 - (written[28] == 0 ? 0 : written[28]);
                Arrays.fill(written, central + 12, central + 16, (byte) 0);
                return (e.getTime() >= before) + " " + written.length + " extra " + written[28];
            });
        }
    }

    static void extras() {
        byte[][] fields = {
            {}, {9, 0, 2, 0, 7, 8}, stamps(1, 7), stamps(7, 7, 8, 9), stamps(2, 8), stamps(0),
            stamps(7), zip64(1), block(10, new byte[4]), {9, 0}, {9}, {9, 0, 100, 0},
            {9, 0, 100, 0, 1, 2}, {1, 0, 100, 0}, {0x55, 0x54, 100, 0, 1, 1, 1, 1, 1},
            join(block(9, new byte[0]), zip64(), block(9, new byte[0])),
            join(zip64(), new byte[] {9, 0, 100, 0}), join(stamps(1, 7), new byte[] {9, 0, 1, 0, 5}),
            join(ntfs(), block(9, new byte[1])),
        };
        for (byte[] field : fields) {
            one("extra " + hex(field), e -> e.setExtra(field));
            one("extra and a time " + hex(field), e -> {
                e.setExtra(field);
                e.setLastModifiedTime(FileTime.fromMillis(9000));
            });
        }
        say("the entry keeps its array", () -> {
            byte[] field = stamps(1, 7);
            ZipEntry e = entry("a");
            e.setExtra(field);
            archive(StandardCharsets.UTF_8, zip -> zip.putNextEntry(e));
            return e.getExtra() == field;
        });
        one("comment", e -> e.setComment("cc\u00e9"));
        one("empty comment", e -> e.setComment(""));
    }

    static byte[] ntfs() {
        var out = new ByteArrayOutputStream();
        number(out, 0, 4);
        number(out, 1, 2);
        number(out, 24, 2);
        for (long t : new long[] {116444736070000000L, 116444736080000000L, 116444736090000000L}) {
            number(out, t, 8);
        }
        return block(0x000a, out.toByteArray());
    }

    static void names() {
        Charset[] charsets = {StandardCharsets.UTF_8, Charset.forName("utf8"),
            StandardCharsets.ISO_8859_1, StandardCharsets.UTF_16BE};
        for (Charset charset : charsets) {
            say("names in " + charset, () -> hex(archive(charset, zip -> {
                ZipEntry e = entry("\u00e9/");
                e.setComment("\u00e8");
                zip.putNextEntry(e);
                zip.setComment("\u00ea");
            })));
        }
        for (String text : new String[] {"ascii", "a\u007f", "a\u0080", "a\ud83d\ude00", "a\ud800", "a\udc00"}) {
            say("name text " + text.length(), () -> encodedText(text, false));
            say("comment text " + text.length(), () -> encodedText(text, true));
        }
        bytes("empty name", zip -> zip.putNextEntry(entry("")));
        bytes("a comment set and unset", zip -> {
            zip.setComment("abc");
            zip.setComment(null);
        });
        say("the longest comment", () -> archive(StandardCharsets.UTF_8,
                zip -> zip.setComment("x".repeat(65535))).length);
    }

    static String encodedText(String text, boolean comment) throws Exception {
        try {
            return hex(archive(StandardCharsets.UTF_8, zip -> {
                ZipEntry e = entry(comment ? "ascii" : text);
                if (comment) {
                    e.setComment(text);
                }
                zip.putNextEntry(e);
                if (comment) {
                    zip.setComment(text);
                }
            }));
        } catch (IllegalArgumentException e) {
            // The exception's message is not specified for malformed UTF-16.
            return e.getClass().getName();
        }
    }

    /** Values set on an entry after it was begun show in the central directory. */
    static void later() {
        bytes("changed after closing", zip -> {
            ZipEntry e = entry("a");
            e.setComment("c1");
            e.setExtra(new byte[] {9, 0, 1, 0, 7});
            zip.putNextEntry(e);
            zip.write(HELLO);
            zip.closeEntry();
            e.setTime(1_200_000_000_000L);
            e.setComment("c3");
            e.setExtra(new byte[] {9, 0, 1, 0, 8});
            e.setSize(99);
            e.setCrc(99);
            e.setCompressedSize(99);
            e.setMethod(ZipEntry.STORED);
            e.setLastAccessTime(FileTime.fromMillis(7000));
        });
        say("an entry written twice", () -> {
            ZipEntry e = entry("a");
            Body body = zip -> {
                zip.putNextEntry(e);
                zip.write(HELLO);
            };
            byte[] first = archive(StandardCharsets.UTF_8, body);
            String values = e.getSize() + " " + e.getCompressedSize() + " " + e.getCrc() + " "
                    + e.getMethod();
            return values + " " + Arrays.equals(first, archive(StandardCharsets.UTF_8, body));
        });
        bytes("an overridden getter is not asked", zip -> {
            var e = new ZipEntry("a") {
                @Override
                public String getName() {
                    return "zz";
                }

                @Override
                public int getMethod() {
                    return 0;
                }

                @Override
                public long getTime() {
                    return 5;
                }

                @Override
                public byte[] getExtra() {
                    return new byte[] {9, 0, 0, 0};
                }

                @Override
                public String getComment() {
                    return "over";
                }
            };
            e.setTime(1_100_000_000_000L);
            zip.putNextEntry(e);
            zip.write(1);
        });
    }

    /** Sizes past 4 bytes, on entries that never hold that much. */
    static void wide() {
        long[] sizes = {0xfffffffeL, 0xffffffffL, 0x1_0000_0000L};
        for (long size : sizes) {
            // The local header is written by the put; the entry then can't be closed.
            for (boolean compressed : new boolean[] {false, true}) {
                say("a local header with " + size + (compressed ? " compressed" : ""), () -> {
                    var out = new ByteArrayOutputStream();
                    var zip = new ZipOutputStream(out);
                    ZipEntry e = entry("a");
                    e.setSize(compressed ? 5 : size);
                    e.setCompressedSize(compressed ? size : 5);
                    e.setCrc(1);
                    zip.putNextEntry(e);
                    return hex(out.toByteArray());
                });
            }
            bytes("a central header with " + size, zip -> {
                ZipEntry e = entry("a");
                zip.putNextEntry(e);
                zip.closeEntry();
                e.setSize(size);
                e.setExtra(new byte[] {9, 0, 1, 0, 7});
                e.setLastAccessTime(FileTime.fromMillis(5000));
                zip.putNextEntry(entry("b"));
                zip.closeEntry();
                e.setCompressedSize(size + 1);
            });
        }
    }

    /** A copy of an entry whose compressed size was set has had it set too. */
    static void copiedSizes() {
        for (boolean clone : new boolean[] {false, true}) {
            bytes("sizes set, then " + (clone ? "cloned" : "copied"), zip -> {
                ZipEntry e = entry("a");
                e.setSize(5);
                e.setCompressedSize(7);
                e.setCrc(HELLO_CRC);
                zip.putNextEntry(clone ? (ZipEntry) e.clone() : new ZipEntry(e));
                zip.write(HELLO);
            });
        }
    }

    static byte[] sample(int length) {
        byte[] data = new byte[length];
        int state = 1;
        for (int i = 0; i < length; i++) {
            state = state * 1103515245 + 12345;
            data[i] = (byte) (i % 3000 < 1500 ? "abcabd".charAt(i % 6) : state >>> 24);
        }
        return data;
    }

    static String sum(byte[] bytes) throws Exception {
        // Complete archives compare their metadata and decoded entries. The small format
        // cases above still compare the original headers and descriptors byte for byte.
        if (bytes.length >= 4 && bytes[0] == 'P' && bytes[1] == 'K') {
            CRC32 crc = new CRC32();
            long size = 0;
            int count = 0;
            try (var stream = new ZipInputStream(new ByteArrayInputStream(bytes)); var file = new ZipFile(file(bytes))) {
                for (ZipEntry entry = stream.getNextEntry(); entry != null; entry = stream.getNextEntry()) {
                    byte[] plain = stream.readAllBytes();
                    ZipEntry central = file.getEntry(entry.getName());
                    if (central == null || central.getSize() != plain.length || entry.getSize() != plain.length
                            || central.getCrc() != entry.getCrc()
                            || !Arrays.equals(file.getInputStream(central).readAllBytes(), plain)) throw new AssertionError("zip metadata/readback");
                    crc.update(entry.getName().getBytes(StandardCharsets.UTF_8));
                    crc.update(plain);
                    size += plain.length;
                    count++;
                }
                if (count != file.size()) throw new AssertionError("central count");
            }
            return count + " entries " + size + " bytes " + Long.toHexString(crc.getValue());
        }
        CRC32 crc = new CRC32(); crc.update(bytes);
        return bytes.length + " " + Long.toHexString(crc.getValue());
    }

    static String levelResult(int level, byte[] bytes) throws Exception {
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry e = in.getNextEntry();
            byte[] plain = in.readAllBytes();
            boolean stored = e.getCompressedSize() >= plain.length;
            if (stored != (level == 0)) throw new AssertionError("setLevel has no effect: " + level);
            return stored + " " + sum(bytes);
        }
    }

    static String changedLevelsResult(byte[] bytes) throws Exception {
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for (int entry = 0; entry < 3; entry++) {
                ZipEntry e = in.getNextEntry();
                if (e == null) throw new AssertionError("missing level entry");
                byte[] plain = in.readAllBytes();
                if (entry < 2 && (e.getCompressedSize() >= plain.length) != (entry == 0))
                    throw new AssertionError("level change between or inside entries lost");
            }
        }
        return sum(bytes);
    }

    static void levels() {
        byte[] data = sample(200_000);
        for (int level = -1; level <= 9; level++) {
            int l = level;
            say("level " + level, () -> levelResult(l, archive(StandardCharsets.UTF_8, zip -> {
                zip.setLevel(l);
                zip.putNextEntry(entry("a"));
                zip.write(data);
            })));
        }
        say("levels changed between and inside entries", () -> changedLevelsResult(archive(StandardCharsets.UTF_8,
                zip -> {
                    zip.putNextEntry(entry("a"));
                    zip.setLevel(Deflater.NO_COMPRESSION);
                    zip.write(data);
                    zip.putNextEntry(entry("b"));
                    zip.write(data, 0, 1000);
                    zip.setLevel(Deflater.BEST_COMPRESSION);
                    zip.write(data, 1000, data.length - 1000);
                    zip.putNextEntry(entry("c"));
                    for (int i = 0; i < 5000; i++) {
                        zip.write(data[i]);
                    }
                })));
        say("a subclass's deflate", () -> {
            int[] calls = {0};
            var out = new ByteArrayOutputStream();
            var zip = new ZipOutputStream(out) {
                @Override
                protected void deflate() throws IOException {
                    calls[0]++;
                    super.deflate();
                }

                String state() {
                    return (calls[0] > 0) + " " + def.getBytesRead() + " " + buf.length;
                }
            };
            zip.putNextEntry(entry("a"));
            zip.write(new byte[100000]);
            String first = zip.state();
            calls[0] = 0;
            zip.closeEntry();
            String second = zip.state();
            zip.putNextEntry(entry("b"));
            zip.write(5);
            calls[0] = 0;
            zip.finish();
            return first + " | " + second + " | " + zip.state();
        });
    }

    static void readBack() throws Exception {
        byte[] data = sample(100_000);
        byte[] written = archive(StandardCharsets.UTF_8, zip -> {
            zip.setComment("the archive");
            ZipEntry e = entry("deflated");
            e.setComment("first");
            e.setLastAccessTime(FileTime.fromMillis(5000));
            e.setCreationTime(FileTime.fromMillis(6000));
            zip.putNextEntry(e);
            zip.write(data);
            zip.putNextEntry(stored("stored", data));
            zip.write(data);
            ZipEntry late = new ZipEntry("late");
            late.setTimeLocal(LocalDateTime.parse("2109-02-03T04:05:06"));
            late.setExtra(new byte[] {9, 0, 1, 0, 7});
            zip.putNextEntry(late);
            zip.putNextEntry(entry("folder/"));
        });
        say("read back", () -> sum(written));
        try (var zip = new ZipFile(file(written))) {
            say("comment", zip::getComment);
            for (var it = zip.entries(); it.hasMoreElements(); ) {
                ZipEntry e = it.nextElement();
                say("file " + e, () -> describe(e) + " " + sum(zip.getInputStream(e)
                        .readAllBytes()));
            }
        }
        var in = new ZipInputStream(new ByteArrayInputStream(written));
        for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
            ZipEntry found = e;
            say("stream " + e, () -> sum(in.readAllBytes()) + " " + describe(found));
        }
        // What was read is written again, with another level.
        say("written again", () -> {
            var from = new ZipInputStream(new ByteArrayInputStream(written));
            return sum(archive(StandardCharsets.UTF_8, zip -> {
                zip.setLevel(1);
                for (ZipEntry e = from.getNextEntry(); e != null; e = from.getNextEntry()) {
                    zip.putNextEntry(e);
                    from.transferTo(zip);
                }
            }));
        });
        try (var zip = new ZipFile(file(written))) {
            say("copied from a file", () -> sum(archive(StandardCharsets.UTF_8, out -> {
                for (var it = zip.entries(); it.hasMoreElements(); ) {
                    ZipEntry e = it.nextElement();
                    if (e.getMethod() == ZipEntry.STORED) {
                        out.putNextEntry(new ZipEntry(e));
                    } else {
                        out.putNextEntry((ZipEntry) e.clone());
                    }
                    zip.getInputStream(e).transferTo(out);
                }
            })));
        }
    }

    static String describe(ZipEntry e) {
        return e.getTime() + " " + e.getTimeLocal() + " " + e.getLastModifiedTime() + " "
                + e.getLastAccessTime() + " " + e.getCreationTime() + " s=" + e.getSize() + " cs="
                + (e.getCompressedSize() >= 0) + " crc=" + e.getCrc() + " m=" + e.getMethod() + " "
                + e.getComment() + " " + Arrays.toString(e.getExtra());
    }

    /** More entries than the end record's two bytes count, and the two counts below. */
    static void many() throws Exception {
        // A collection at each allocation takes longer the more entries are kept.
        int[] counts = System.getenv("JRT_GC_STRESS") == null
                ? new int[] {65534, 65535, 65537} : new int[] {300};
        for (int count : counts) {
            byte[] written = archive(StandardCharsets.UTF_8, zip -> {
                zip.setMethod(ZipOutputStream.STORED);
                zip.setComment("many");
                for (int i = 0; i < count; i++) {
                    ZipEntry e = entry("" + i);
                    e.setSize(0);
                    e.setCrc(0);
                    zip.putNextEntry(e);
                }
            });
            say(count + " entries", () -> sum(written) + " "
                    + hex(Arrays.copyOfRange(written, written.length - 102, written.length)));
            try (var zip = new ZipFile(file(written))) {
                say("read from a file", () -> zip.size() + " " + zip.getEntry("" + (count - 1)));
            }
            say("read from a stream", () -> {
                var in = new ZipInputStream(new ByteArrayInputStream(written));
                int seen = 0;
                while (in.getNextEntry() != null) {
                    seen++;
                }
                return seen;
            });
        }
    }
}
