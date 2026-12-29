import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Spliterator;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Every method of ZipFile, and each shape of archive it opens. */
public class ZipFileWalk extends ZipBytes {
    static String list(byte[] bytes) throws IOException {
        try (var zip = new ZipFile(file(bytes))) {
            var s = new StringBuilder("size=" + zip.size() + " comment=" + zip.getComment());
            for (ZipEntry e : Collections.list(zip.entries())) {
                s.append(" [").append(e.getName()).append(" m=").append(e.getMethod())
                        .append(" s=").append(e.getSize()).append(" cs=")
                        .append(e.getCompressedSize()).append(" c=").append(e.getComment());
                try (InputStream in = zip.getInputStream(e)) {
                    s.append(" av=").append(in.available()).append(" ")
                            .append(new String(in.readAllBytes(), StandardCharsets.UTF_8));
                } catch (IOException x) {
                    s.append(" ").append(x.getClass().getName());
                }
                s.append("]");
            }
            return s.toString();
        }
    }

    static E stored(String name, String data) {
        E e = new E(name, data);
        e.method = 0;
        return e;
    }

    /** One entry and its end record, with the count, the length and the offset as given. */
    static byte[] ended(long countOff, long lengthOff, long offsetOff) {
        E a = new E();
        byte[] local = local(a);
        byte[] central = central(a, 0);
        return join(local, central, end(1 + countOff, central.length + lengthOff,
                local.length + offsetOff, new byte[0]));
    }

    static byte[] commented(byte[] comment) {
        E a = new E();
        byte[] local = local(a);
        byte[] central = central(a, 0);
        return join(local, central, end(1, central.length, local.length, comment));
    }

    /** Fewer rounds, and no archive of more than 65535 entries, for a build that collects at every allocation. */
    private static final boolean SMALL = System.getenv("ZIP_SMALL") != null;

    public static void main(String[] args) throws Exception {
        shapes();
        ends();
        zip64Shapes();
        opening();
        lookups();
        closing();
        streams();
        if (!SMALL) {
            many();
        }
        threads();
        crowded();
        falseEnds();
        limits();
        failedOpens();
        reused();
        closedUnread();
    }

    /** "Aa" and "BB" have one hash code, so every name made of the two has the same one. */
    static String sameHash(int n) {
        var s = new StringBuilder();
        for (int bit = 0; bit < 11; bit++) {
            s.append((n >> bit & 1) == 0 ? "Aa" : "BB");
        }
        return s.toString();
    }

    static void crowded() {
        say("one hash code, one local header", () -> {
            int count = SMALL ? 200 : 2000;
            var out = new ByteArrayOutputStream();
            var directory = new ByteArrayOutputStream();
            E first = stored(sameHash(0), "shared");
            out.writeBytes(local(first));
            for (int i = 0; i < count; i++) {
                E e = stored(sameHash(i), "shared");
                directory.writeBytes(central(e, 0));
            }
            int at = out.size();
            out.writeBytes(directory.toByteArray());
            out.writeBytes(end(count, directory.size(), at, new byte[0]));
            try (var zip = new ZipFile(file(out.toByteArray()))) {
                int found = 0;
                for (int i = 0; i < count; i++) {
                    ZipEntry e = zip.getEntry(sameHash(i));
                    if (e.getName().equals(sameHash(i)) && content(zip, e).equals("shared")) {
                        found++;
                    }
                }
                return zip.size() + " " + found + " " + zip.getEntry(sameHash(count));
            }
        });
    }

    static void falseEnds() {
        var records = new ByteArrayOutputStream();
        while (records.size() + 22 <= 0xffff) {
            records.writeBytes(end(0, 0, 0, new byte[0]));
        }
        byte[] ends = Arrays.copyOf(records.toByteArray(), 0xffff);
        say("false end records in the comment", () -> list(commented(ends)));
        say("false end records after the archive", () -> list(join(zip(new E()), ends)));
        say("false end records alone", () -> list(ends));
    }

    static void limits() {
        for (long count : new long[] {0, 2, 0xfffe, 0xffff}) {
            say("a count of " + count, () -> {
                E a = new E();
                byte[] local = local(a);
                byte[] central = central(a, 0);
                return list(join(local, central,
                        end(count, central.length, local.length, new byte[0])));
            });
        }
        for (long length : new long[] {0x7fffffefL, 0x7ffffff0L, 0xfffffffeL, IN_ZIP64}) {
            say("a length of " + length, () -> list(ended(0, length - central(new E(), 0).length, 0)));
        }
        say("a zip64 length of " + Long.MAX_VALUE, () -> list(archive64(
                "", 1, Long.MAX_VALUE - central(new E(), 0).length, true, 0)));
        for (long count : new long[] {Long.MAX_VALUE, Long.MIN_VALUE, -1}) {
            say("a zip64 count of " + count, () -> list(archive64("", count, 0, true, 0)));
        }
        // More entries than the 2 bytes of the count hold.
        int crowd = SMALL ? 257 : 65537;
        say(crowd + " entries", () -> {
            var out = new ByteArrayOutputStream();
            var directory = new ByteArrayOutputStream();
            for (int i = 0; i < crowd; i++) {
                E e = stored("e" + i, "");
                directory.writeBytes(central(e, out.size()));
                out.writeBytes(local(e));
            }
            int at = out.size();
            out.writeBytes(directory.toByteArray());
            out.writeBytes(end(1, directory.size(), at, new byte[0]));
            try (var zip = new ZipFile(file(out.toByteArray()))) {
                return zip.size() + " " + zip.getEntry("e" + (crowd - 1));
            }
        });
        say("stored with a larger compressed size", () -> list(zip(entry(x -> {
            x.method = 0;
            x.data = "hello".getBytes();
            x.csizeC = 25;
        }))));
    }

    static int descriptors() {
        return new File("/proc/self/fd").list().length;
    }

    static void failedOpens() throws IOException {
        int rounds = SMALL ? 200 : 2000;
        byte[] broken = zip(new E());
        broken[broken.length - 22 - 47] = 'X';
        for (byte[] bytes : new byte[][] {new byte[0], new byte[100], broken}) {
            File file = file(bytes);
            int before = descriptors();
            String last = "";
            for (int i = 0; i < rounds; i++) {
                try {
                    new ZipFile(file);
                } catch (IOException e) {
                    last = e.getMessage();
                }
            }
            System.out.println(rounds + " failed opens: " + last + " " + (descriptors() - before < 100));
        }
        File kept = file(zip(new E()));
        say("a wrong mode", () -> new ZipFile(kept, ZipFile.OPEN_DELETE));
        say("another wrong mode", () -> new ZipFile(kept, ZipFile.OPEN_DELETE | ZipFile.OPEN_READ | 2));
        say("a null charset",
                () -> new ZipFile(kept, ZipFile.OPEN_READ | ZipFile.OPEN_DELETE, null));
        System.out.println("still there " + kept.exists());
    }

    static void closedUnread() {
        say("skips of a closed stream that was not read", () -> {
            try (var zip = new ZipFile(file(zip(stored("a", "0123456789"))))) {
                InputStream in = zip.getInputStream(zip.getEntry("a"));
                in.close();
                return in.skip(-3) + " " + in.skip(3) + " " + in.available() + " " + in.read();
            }
        });
    }

    static void reused() {
        for (int method : new int[] {0, 8}) {
            say("read after another file is opened, method " + method, () -> {
                var zip = new ZipFile(file(zip(entry(x -> x.method = method))));
                InputStream in = zip.getInputStream(zip.getEntry("a"));
                in.read();
                zip.close();
                try (var other = new ZipFile(file(zip(new E("a", "another file's data"))))) {
                    say("  read", () -> in.read());
                    say("  available", () -> in.available());
                    return content(other, other.getEntry("a"));
                }
            });
        }
    }

    static void shapes() {
        say("two", () -> list(zip(new E("a"), stored("b", "stored"))));
        say("empty", () -> list(end(0, 0, 0, new byte[0])));
        say("prefix", () -> list(join("#!/bin/sh\n".getBytes(), zip(new E(), new E("b")))));
        say("descriptor", () -> list(zip(entry(x -> x.descriptor = true))));
        say("the same name twice", () -> list(zip(new E("a", "one"), new E("a", "three"))));
        say("no name", () -> list(zip(new E(""))));
        say("comments", () -> list(zip(entry(x -> x.comment = "c".getBytes()), new E("b"))));
        say("local name differs", () -> {
            byte[] b = zip(new E());
            b[30] = 'b';
            return list(b);
        });
        say("local sizes differ", () -> list(zip(entry(x -> {
            x.sizeL = 3;
            x.csizeL = 2;
            x.crcL = 9;
        }))));
        say("local extra longer", () -> list(zip(entry(x -> x.localExtra = block(9, new byte[30])))));
        say("size too small", () -> list(zip(entry(x -> x.sizeC = 3))));
        say("size too large", () -> list(zip(entry(x -> x.sizeC = 100))));
        say("compressed too small", () -> list(zip(entry(x -> x.csizeC = 3))));
        for (int short_ = 1; short_ <= 4; short_++) {
            int by = short_;
            say("compressed short by " + by, () -> list(zip(entry(x -> {
                x.data = content(1);
                x.csizeC = deflate(x.data).length - by;
            }))).length());
        }
        say("nothing to read at a wrong offset", () -> list(zip(entry(x -> {
            x.method = 0;
            x.data = new byte[0];
            x.offset = 2;
        }))));
        say("compressed too large", () -> list(zip(entry(x -> x.csizeC = 1_000_000))));
        say("stored past the end", () -> list(zip(entry(x -> {
            x.method = 0;
            x.sizeC = 100_000;
            x.csizeC = 100_000;
        }))).length());
        say("stored shorter than its size", () -> list(zip(entry(x -> {
            x.method = 0;
            x.csizeC = 5;
            x.sizeC = 100;
        }))));
        say("offset wrong", () -> list(zip(entry(x -> x.offset = 2))));
        say("offset past the end", () -> list(zip(entry(x -> x.offset = 1_000_000))));
        say("encrypted", () -> list(zip(entry(x -> x.flags |= 1))));
        say("method 12", () -> list(zip(entry(x -> x.method = 12))));
        say("encrypted and method 12", () -> list(zip(entry(x -> {
            x.flags |= 1;
            x.method = 12;
        }))));
        say("extra overrun", () -> list(zip(new E(),
                entry(x -> x.centralExtra = new byte[] {9, 0, 100, 0, 1}))));
        say("extra tiny", () -> list(zip(entry(x -> x.centralExtra = new byte[] {9, 0}))));
        say("lengths past 65535", () -> list(zip(entry(x -> {
            x.name = "a".repeat(60000);
            x.comment = new byte[10000];
        }))));
        byte[] bytes = {(byte) 0xc3, (byte) 0xa4};
        for (Charset charset : new Charset[] {StandardCharsets.UTF_8, StandardCharsets.ISO_8859_1,
            StandardCharsets.US_ASCII}) {
            for (int flag : new int[] {0, 0x800}) {
                say("charset " + charset + " flag " + flag, () -> {
                    E e = entry(x -> {
                        x.flags = flag;
                        x.rawName = bytes;
                        x.comment = bytes;
                    });
                    try (var zip = new ZipFile(file(zip(e)), charset)) {
                        ZipEntry first = zip.entries().nextElement();
                        return codes(first.getName()) + codes(first.getComment())
                                + (zip.getEntry(first.getName()) != null)
                                + (zip.getEntry("\u00e4") != null);
                    }
                });
            }
        }
        say("bad name", () -> list(zip(entry(x -> x.rawName = new byte[] {(byte) 0xff}))));
        say("bad comment", () -> list(zip(entry(x -> x.comment = new byte[] {(byte) 0xff}))));
        say("utf-16", () -> {
            E e = entry(x -> {
                x.flags = 0;
                x.rawName = new byte[] {0, 'a', 0, '/'};
            });
            try (var zip = new ZipFile(file(zip(e)), StandardCharsets.UTF_16BE)) {
                return zip.entries().nextElement() + " " + zip.getEntry("a");
            }
        });
    }

    static String codes(String s) {
        return s.chars().mapToObj(Integer::toHexString).toList().toString();
    }

    static void ends() {
        say("comment", () -> list(commented("hi \u00e9".getBytes(StandardCharsets.UTF_8))));
        say("comment not utf-8", () -> list(commented(new byte[] {(byte) 0xff})));
        say("comment then junk", () -> list(join(commented("hello".getBytes()), "xx".getBytes())));
        say("comment cut", () -> {
            byte[] b = commented("hello".getBytes());
            return list(Arrays.copyOf(b, b.length - 2));
        });
        say("an end record in the comment", () -> list(commented(end(0, 0, 0, new byte[0]))));
        byte[] good = zip(new E());
        byte[] fake = end(0, 0, 0, new byte[0]);
        say("a second end record", () -> list(join(good, fake)));
        say("a second end record and junk", () -> list(join(good, fake, new byte[1])));
        byte[] bad = fake.clone();
        bad[12] = 9;
        say("an end record with a length", () -> list(join(good, bad)));
        say("junk", () -> list(join(good, new byte[] {1, 2, 3})));
        say("much junk", () -> list(join(good, new byte[65000])));
        say("too much junk", () -> list(join(good, new byte[70000])));
        say("junk and a broken local header", () -> {
            byte[] b = join(good, new byte[1]);
            b[0] = 'X';
            return list(b);
        });
        say("a broken local header", () -> {
            byte[] b = good.clone();
            b[0] = 'X';
            return list(b);
        });
        say("empty and junk", () -> list(join(fake, new byte[1])));
        say("count high", () -> list(ended(4, 0, 0)));
        say("count low", () -> list(ended(-1, 0, 0)));
        say("length high", () -> list(ended(0, 1000, 0)));
        say("length low", () -> list(ended(0, -1, 0)));
        say("offset high", () -> list(ended(0, 0, 1)));
        say("offset low", () -> list(ended(0, 0, -1)));
        say("disk number", () -> {
            byte[] b = good.clone();
            b[b.length - 18] = 1;
            return list(b);
        });
    }

    static byte[] archive64(String prefix, long count, long lengthOff, boolean referred, int skew) {
        E a = new E();
        byte[] local = local(a);
        byte[] central = central(a, 0);
        byte[] record = end64(count, central.length + lengthOff, local.length,
                local.length + central.length + skew);
        byte[] last = referred
                ? end(0xffff, IN_ZIP64, IN_ZIP64, new byte[0])
                : end(1, central.length, local.length, new byte[0]);
        return join(prefix.getBytes(), local, central, record, last);
    }

    static void zip64Shapes() {
        say("zip64", () -> list(archive64("", 1, 0, true, 0)));
        say("zip64 unreferred", () -> list(archive64("", 1, 0, false, 0)));
        say("zip64 after a prefix", () -> list(archive64("junk", 1, 0, true, 0)));
        say("zip64 length wrong", () -> list(archive64("", 1, 7, true, 0)));
        say("zip64 locator wrong", () -> list(archive64("", 1, 0, true, 3)));
        say("zip64 count wrong", () -> list(archive64("", 9, 0, true, 0)));
        say("zip64 disagrees", () -> list(archive64("", 1, 7, false, 0)));
        say("zip64 count disagrees", () -> list(archive64("", 9, 0, false, 0)));
        say("zip64 sizes", () -> list(zip(entry(x -> {
            x.sizeC = IN_ZIP64;
            x.csizeC = IN_ZIP64;
            x.centralExtra = zip64(17, 10);
        }))));
        say("zip64 size", () -> list(zip(entry(x -> {
            x.sizeC = IN_ZIP64;
            x.centralExtra = join(block(9, new byte[3]), zip64(17), zip64(17));
        }))));
        say("zip64 offset", () -> list(zip(entry(x -> {
            x.offset = IN_ZIP64;
            x.centralExtra = zip64(0);
        }))));
        say("zip64 offset and size", () -> list(zip(entry(x -> {
            x.offset = IN_ZIP64;
            x.sizeC = IN_ZIP64;
            x.centralExtra = zip64(17, 0);
        }))));
        say("zip64 all", () -> list(zip(entry(x -> {
            x.offset = IN_ZIP64;
            x.sizeC = IN_ZIP64;
            x.csizeC = IN_ZIP64;
            x.centralExtra = zip64(17, 10, 0);
        }))));
        say("referred without a field", () -> list(zip(entry(x -> x.sizeC = IN_ZIP64))));
        say("referred beside another field", () -> list(zip(entry(x -> {
            x.sizeC = IN_ZIP64;
            x.centralExtra = block(9, new byte[0]);
        }))));
        for (int length : new int[] {0, 4, 8, 16, 24, 28}) {
            say("unreferred field of " + length,
                    () -> list(zip(entry(x -> x.centralExtra = block(1, new byte[length])))));
        }
        for (int disk : new int[] {0, 0xfffe, 0xffff}) {
            for (int length : new int[] {-1, 0, 4, 8, 12}) {
                say("disk " + disk + " zip64 field " + length, () -> {
                    E e = new E();
                    if (length >= 0) {
                        e.centralExtra = block(1, new byte[length]);
                    }
                    byte[] local = local(e);
                    byte[] central = central(e, 0);
                    central[34] = (byte) disk;
                    central[35] = (byte) (disk >> 8);
                    return list(join(local, central,
                            end(1, central.length, local.length, new byte[0])));
                });
            }
        }
        say("negative size", () -> list(zip(entry(x -> {
            x.sizeC = IN_ZIP64;
            x.centralExtra = zip64(-1);
        }))));
        say("negative compressed size", () -> list(zip(entry(x -> {
            x.sizeC = IN_ZIP64;
            x.csizeC = IN_ZIP64;
            x.centralExtra = zip64(5, -1);
        }))));
        say("negative offset", () -> list(zip(entry(x -> {
            x.offset = IN_ZIP64;
            x.centralExtra = zip64(-1);
        }))));
        say("huge offset", () -> list(zip(entry(x -> {
            x.offset = IN_ZIP64;
            x.centralExtra = zip64(Long.MAX_VALUE);
        }))));
        say("huge sizes", () -> list(zip(entry(x -> {
            x.sizeC = IN_ZIP64;
            x.csizeC = IN_ZIP64;
            x.centralExtra = zip64(Long.MAX_VALUE, Long.MAX_VALUE);
        }))));
    }

    static void opening() throws IOException {
        File good = file(zip(new E()));
        say("a folder", () -> new ZipFile(System.getProperty("java.io.tmpdir")));
        say("missing", () -> new ZipFile("/nonexistent"));
        // The class alone: the message has the temporary file's name.
        say("through a file", () -> {
            try {
                return new ZipFile(good.getPath() + "/x");
            } catch (IOException e) {
                return e.getClass().getName();
            }
        });
        say("empty path", () -> new ZipFile(""));
        say("no length", () -> new ZipFile("/dev/null"));
        say("null name", () -> new ZipFile((String) null));
        say("null file", () -> new ZipFile((File) null));
        say("null charset", () -> new ZipFile("/nonexistent", null));
        say("null name and charset", () -> new ZipFile((String) null, null));
        for (int mode : new int[] {0, 2, 4, 7, 9}) {
            say("mode " + mode, () -> new ZipFile(new File("/nonexistent"), mode));
        }
        say("mode before charset", () -> new ZipFile(new File("/nonexistent"), 9, null));
        say("mode before file", () -> new ZipFile((File) null, 7));
        say("all constructors", () -> new ZipFile(good.getPath()).size() + new ZipFile(good).size()
                + new ZipFile(good, ZipFile.OPEN_READ).size()
                + new ZipFile(good.getPath(), StandardCharsets.UTF_8).size()
                + new ZipFile(good, StandardCharsets.UTF_8).size()
                + new ZipFile(good, ZipFile.OPEN_READ, StandardCharsets.UTF_8).size());
        say("names", () -> {
            try (var out = new FileOutputStream("zip-walk-relative.zip")) {
                out.write(zip(new E()));
            }
            new File("zip-walk-relative.zip").deleteOnExit();
            var zip = new ZipFile("./zip-walk-relative.zip");
            return zip.getName() + " " + zip.toString().startsWith("zip-walk-relative.zip@");
        });
        say("deleted", () -> {
            File doomed = file(zip(new E()));
            var zip = new ZipFile(doomed, ZipFile.OPEN_READ | ZipFile.OPEN_DELETE);
            var s = doomed.exists() + " "
                    + new String(zip.getInputStream(zip.getEntry("a")).readAllBytes());
            zip.close();
            return s + " " + doomed.exists();
        });
        say("deleted though no archive", () -> {
            File doomed = file(new byte[] {1, 2, 3});
            try {
                new ZipFile(doomed, ZipFile.OPEN_READ | ZipFile.OPEN_DELETE);
            } catch (IOException e) {
                return e.getMessage() + " " + doomed.exists();
            }
            return "";
        });
        say("size after the file is gone", () -> {
            File gone = file(zip(new E()));
            var zip = new ZipFile(gone);
            gone.delete();
            return zip.size() + " " + zip.getInputStream(zip.getEntry("a")).readAllBytes().length;
        });
    }

    static String content(ZipFile zip, ZipEntry e) throws IOException {
        return new String(zip.getInputStream(e).readAllBytes(), StandardCharsets.UTF_8);
    }

    /** The one byte 03 is a whole empty deflate stream only when a byte follows it. */
    static void lastByte() throws IOException {
        E a = new E("e", "");
        a.csizeL = 1;
        a.csizeC = 1;
        say("an empty entry of one byte", () -> list(zip(a)));
    }

    /** Which of the entries with one name is read depends on what was handed out last. */
    static void sameName() throws IOException {
        try (var zip = new ZipFile(file(zip(new E("a", "1"), new E("a", "22"), new E("b"),
                new E("a", "333"))))) {
            var entries = zip.entries();
            ZipEntry first = entries.nextElement();
            say("the first", () -> content(zip, first) + content(zip, new ZipEntry("a")));
            ZipEntry second = entries.nextElement();
            say("after the second", () -> content(zip, first) + content(zip, second));
            entries.nextElement();
            say("after another name", () -> content(zip, first) + content(zip, new ZipEntry("a")));
            zip.entries().nextElement();
            say("after the first again", () -> content(zip, new ZipEntry(first)));
            say("after getEntry", () -> {
                zip.getEntry("a");
                return content(zip, first);
            });
            say("after the stream", () -> {
                zip.stream().findFirst();
                return content(zip, new ZipEntry("a"));
            });
        }
    }

    static void lookups() throws IOException {
        sameName();
        lastByte();
        try (var zip = new ZipFile(file(zip(new E("d/"), new E("f", "plain"), new E("f/"),
                new E("g/"), new E("g"), new E("/"), new E("b", "one"), new E("b", "three"))))) {
            for (String name : new String[] {"d", "d/", "f", "f/", "g", "g/", "b", "B", "", "/", "d//"}) {
                say("entry " + name, () -> {
                    ZipEntry e = zip.getEntry(name);
                    return e == null ? null : e.getName() + " " + e.getSize();
                });
                say("stream " + name, () -> {
                    InputStream in = zip.getInputStream(new ZipEntry(name));
                    return in == null ? null : new String(in.readAllBytes());
                });
            }
            say("a fresh entry each time", () -> zip.getEntry("b") != zip.getEntry("b"));
            say("null entry", () -> zip.getEntry(null));
            say("null stream", () -> zip.getInputStream(null));
            say("enumeration", () -> {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                var iterator = entries.asIterator();
                var s = new StringBuilder("" + (iterator == entries));
                while (entries.hasMoreElements()) {
                    s.append(' ').append(entries.nextElement());
                }
                say("  past the end", entries::nextElement);
                return s;
            });
            say("stream", () -> zip.stream().map(ZipEntry::getName).toList() + " " + zip.stream().count()
                    + " " + zip.stream().peek(e -> System.out.print(".")).count());
            say("characteristics", () -> {
                Spliterator<? extends ZipEntry> split = zip.stream().spliterator();
                return split.characteristics() + " " + split.estimateSize();
            });
            say("parallel", () -> zip.stream().parallel().map(ZipEntry::getName).toList());
        }
    }

    static void closing() throws IOException {
        for (int method : new int[] {0, 8}) {
            System.out.println("method " + method);
            var zip = new ZipFile(file(zip(entry(x -> x.method = method))));
            ZipEntry entry = zip.getEntry("a");
            InputStream in = zip.getInputStream(entry);
            var entries = zip.entries();
            var stream = zip.stream();
            say("first", () -> in.read());
            zip.close();
            zip.close();
            say("size", () -> zip.size());
            say("entry", () -> zip.getEntry("a"));
            say("null entry", () -> zip.getEntry(null));
            say("stream of entry", () -> zip.getInputStream(entry));
            say("stream of null", () -> zip.getInputStream(null));
            say("entries", () -> zip.entries());
            say("stream", () -> zip.stream());
            say("old stream", () -> stream.count());
            say("old entries have more", () -> entries.hasMoreElements());
            say("old entries next", () -> entries.nextElement());
            say("comment", () -> zip.getComment());
            say("name", () -> zip.getName() != null);
            say("read", () -> in.read());
            say("read array", () -> in.read(new byte[3]));
            say("read none", () -> in.read(new byte[0]));
            say("available", () -> in.available());
            say("all", () -> in.readAllBytes().length);
            // Only for a deflated entry: a stored one's skip is compared while the file is open.
            if (method == 8) {
                say("skip", () -> in.skip(1));
            }
            say("close", () -> {
                in.close();
                return "";
            });
        }
    }

    static void streams() throws IOException {
        for (int method : new int[] {0, 8}) {
            System.out.println("method " + method);
            try (var zip = new ZipFile(file(zip(entry(x -> x.method = method))))) {
                InputStream in = zip.getInputStream(zip.getEntry("a"));
                say("calls", () -> in.markSupported() + " " + in.available() + " " + in.read() + " "
                        + in.available() + " " + in.skip(5) + " " + in.available() + " "
                        + in.read(new byte[0]) + " " + in.skip(1000) + " " + in.available() + " "
                        + in.read() + " " + in.read(new byte[0]));
                say("skip back", () -> in.skip(-1));
                say("after it", () -> in.available());
                say("reset", () -> {
                    in.reset();
                    return "";
                });
                say("null", () -> in.read(null, 0, 0));
                say("range", () -> in.read(new byte[2], 1, 5));
                in.close();
                in.close();
                say("closed read", () -> in.read());
                say("closed read none", () -> in.read(new byte[0]));
                say("closed available", () -> in.available());
                say("closed skip", () -> in.skip(1));
                say("closed skip none", () -> in.skip(0));
                say("closed skip back", () -> in.skip(-1));
                InputStream again = zip.getInputStream(zip.getEntry("a"));
                say("skip back first", () -> again.skip(-100));
                say("skip all", () -> again.skip(Long.MAX_VALUE));
                InputStream third = zip.getInputStream(zip.getEntry("a"));
                say("null of length 1", () -> third.read(null, 0, 1));
                say("more than the array", () -> third.read(new byte[2], 0, 5));
                say("negative length", () -> third.read(new byte[2], 0, -1));
                say("negative offset", () -> third.read(new byte[2], -1, 1));
                say("transfer", () -> third.transferTo(new ByteArrayOutputStream()));
            }
        }
    }

    static byte[] content(int which) {
        byte[] data = new byte[20_000 + which * 997];
        for (int i = 0; i < data.length; i++) {
            data[i] = (byte) ((i * (which + 3)) >> 5);
        }
        return data;
    }

    static void many() throws IOException {
        // More entries than the 2-byte count of the end record holds, so it wraps round.
        int count = 70_000;
        var out = new ByteArrayOutputStream();
        var directory = new ByteArrayOutputStream();
        for (int i = 0; i < count; i++) {
            E e = stored("e" + i, "" + i);
            directory.writeBytes(central(e, out.size()));
            out.writeBytes(local(e));
        }
        byte[] data = out.toByteArray();
        byte[] central = directory.toByteArray();
        for (boolean wide : new boolean[] {false, true}) {
            byte[] last = wide
                    ? join(end64(count, central.length, data.length, data.length + central.length),
                            end(0xffff, central.length, data.length, new byte[0]))
                    : end(count & 0xffff, central.length, data.length, new byte[0]);
            try (var zip = new ZipFile(file(join(data, central, last)))) {
                say("many " + wide, () -> zip.size() + " "
                        + new String(zip.getInputStream(zip.getEntry("e69999")).readAllBytes()) + " "
                        + zip.stream().mapToLong(ZipEntry::getSize).sum());
            }
        }
    }

    static void threads() throws Exception {
        var entries = new E[6];
        for (int i = 0; i < entries.length; i++) {
            entries[i] = new E("n" + i);
            entries[i].data = content(i);
            entries[i].method = i % 2 == 0 ? 8 : 0;
        }
        try (var zip = new ZipFile(file(zip(entries)))) {
            // In turns.
            var open = new ArrayList<InputStream>();
            var read = new ArrayList<ByteArrayOutputStream>();
            for (int i = 0; i < entries.length; i++) {
                open.add(zip.getInputStream(zip.getEntry("n" + i)));
                read.add(new ByteArrayOutputStream());
            }
            byte[] chunk = new byte[333];
            for (boolean more = true; more;) {
                more = false;
                for (int i = 0; i < entries.length; i++) {
                    int n = open.get(i).read(chunk);
                    if (n != -1) {
                        read.get(i).write(chunk, 0, n);
                        more = true;
                    }
                }
            }
            for (int i = 0; i < entries.length; i++) {
                System.out.println("turns " + i + " " + Arrays.equals(read.get(i).toByteArray(), content(i)));
            }
            var same = new boolean[8];
            var workers = new Thread[same.length];
            for (int t = 0; t < workers.length; t++) {
                int n = t;
                workers[t] = new Thread(() -> {
                    boolean all = true;
                    for (int round = 0; round < 20; round++) {
                        int which = (n + round) % entries.length;
                        try (InputStream in = zip.getInputStream(zip.getEntry("n" + which))) {
                            var out = new ByteArrayOutputStream();
                            byte[] b = new byte[1000];
                            for (int got; (got = in.read(b)) != -1;) {
                                out.write(b, 0, got);
                                Thread.yield();
                            }
                            all &= Arrays.equals(out.toByteArray(), content(which));
                        } catch (IOException e) {
                            throw new AssertionError(e);
                        }
                    }
                    same[n] = all;
                });
                workers[t].start();
            }
            for (var worker : workers) {
                worker.join();
            }
            System.out.println("threads " + Arrays.toString(same));
        }
    }
}
