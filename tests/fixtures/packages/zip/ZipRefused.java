import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/**
 * Negative and overflowing sizes, offsets and lengths, and what ZipFile, ZipInputStream and
 * ZipEntry do with each. The expected output is in ZipRefused.expected.
 */
public class ZipRefused extends ZipBytes {
    public static void main(String[] args) throws Exception {
        available();
        negativeSizes();
        directories();
        positions();
        if (System.getenv("ZIP_SMALL") == null) {
            lengths();
        }
    }

    static E stored(String data) {
        E e = new E("a", data);
        e.method = 0;
        return e;
    }

    /** Never below 0, and 0 once the data has ended. */
    static void available() {
        for (long size : new long[] {0, 3, 100, 0xfffffffeL}) {
            say("available with a size of " + size, () -> {
                try (var zip = new ZipFile(file(zip(entry(x -> x.sizeC = size))))) {
                    InputStream in = zip.getInputStream(zip.getEntry("a"));
                    var s = "" + in.available();
                    s += " " + in.readNBytes(10).length + " " + in.available();
                    s += " " + in.readAllBytes().length + " " + in.available();
                    return s + " " + in.read() + " " + in.available();
                }
            });
        }
    }

    /** The sizes of a stored entry say how much is read. */
    static void negativeSizes() {
        for (long[] sizes : new long[][] {{-1, -1}, {-1, 10}, {17, -1}, {-5, 17}}) {
            say("stored, zip64 sizes " + sizes[0] + " " + sizes[1], () -> {
                byte[] bytes = zip(entry(x -> {
                    x.method = 0;
                    x.sizeL = IN_ZIP64;
                    x.csizeL = IN_ZIP64;
                    x.localExtra = zip64(sizes[0], sizes[1]);
                }));
                return new ZipInputStream(new ByteArrayInputStream(bytes)).getNextEntry();
            });
        }
    }

    /** A Zip64 end record with these as the directory's length and offset. */
    static byte[] directory(Long length, Long offset) {
        E a = new E();
        byte[] local = local(a);
        byte[] central = central(a, 0);
        byte[] record = end64(1, length != null ? length : central.length,
                offset != null ? offset : local.length, local.length + central.length);
        return join(local, central, record, end(0xffff, IN_ZIP64, IN_ZIP64, new byte[0]));
    }

    static void directories() {
        for (long value : new long[] {-1, -100, Long.MIN_VALUE}) {
            say("a directory offset of " + value,
                    () -> new ZipFile(file(directory(null, value))).size());
            say("a directory length of " + value,
                    () -> new ZipFile(file(directory(value, null))).size());
        }
    }

    static void positions() {
        // The 10 bytes in front and the offset together pass 2^63.
        for (long offset : new long[] {Long.MAX_VALUE, Long.MAX_VALUE - 9}) {
            say("a local header at " + offset + " and 10", () -> {
                byte[] bytes = join(new byte[10], zip(entry(x -> {
                    x.offset = IN_ZIP64;
                    x.centralExtra = zip64(offset);
                })));
                try (var zip = new ZipFile(file(bytes))) {
                    InputStream in = zip.getInputStream(zip.getEntry("a"));
                    say("  read", () -> in.read());
                    say("  skip", () -> in.skip(3));
                    return "";
                }
            });
        }
        say("skipped past 2^63", () -> {
            byte[] bytes = zip(entry(x -> {
                x.method = 0;
                x.sizeC = IN_ZIP64;
                x.csizeC = IN_ZIP64;
                x.centralExtra = zip64(Long.MAX_VALUE, Long.MAX_VALUE);
            }));
            try (var zip = new ZipFile(file(bytes))) {
                InputStream in = zip.getInputStream(zip.getEntry("a"));
                long skipped = in.skip(Long.MAX_VALUE - 10);
                return skipped + " " + in.read() + " " + in.available();
            }
        });
        say("the file ends before the entry", () -> {
            byte[] bytes = zip(entry(x -> {
                x.method = 0;
                x.sizeC = 100_000;
                x.csizeC = 100_000;
            }));
            try (var zip = new ZipFile(file(bytes))) {
                InputStream in = zip.getInputStream(zip.getEntry("a"));
                var s = in.readAllBytes().length + " " + in.available() + " " + in.read();
                s += ", on " + in.skip(100) + " " + in.available();
                s += ", back " + in.skip(-105) + " " + in.available() + " " + in.read();
                return s;
            }
        });
    }

    /** An extra field whose length and the name's do not add up in an int. */
    static void lengths() {
        say("huge extra", () -> {
            new ZipEntry("x".repeat(65000)).setExtra(new byte[Integer.MAX_VALUE - 20]);
            return "set";
        });
    }
}
