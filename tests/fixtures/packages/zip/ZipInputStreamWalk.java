import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.Inflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Every method of ZipInputStream, on each kind of local header and at each way an entry ends. */
public class ZipInputStreamWalk extends ZipBytes {
    static ZipInputStream stream(byte[] bytes) {
        return new ZipInputStream(new ByteArrayInputStream(bytes));
    }

    static String walk(ZipInputStream in) throws IOException {
        var s = new StringBuilder();
        for (ZipEntry e; (e = in.getNextEntry()) != null;) {
            s.append("[").append(e.getName()).append(" m=").append(e.getMethod()).append(" s=")
                    .append(e.getSize()).append(" cs=").append(e.getCompressedSize())
                    .append(" crc=").append(e.getCrc());
            byte[] data = in.readAllBytes();
            s.append(" got=").append(data.length).append(" sum=").append(Arrays.hashCode(data))
                    .append(" then s=").append(e.getSize()).append(" cs=")
                    .append(e.getCompressedSize()).append(" crc=").append(e.getCrc()).append("]");
        }
        return s.toString();
    }

    static String walk(byte[] bytes) throws IOException {
        return walk(stream(bytes));
    }

    /** Gives at most step bytes a call, and says when it is closed. */
    static final class Trickle extends ByteArrayInputStream {
        final int step;

        Trickle(byte[] bytes, int step) {
            super(bytes);
            this.step = step;
        }

        @Override
        public synchronized int read(byte[] b, int off, int len) {
            return super.read(b, off, Math.min(len, step));
        }

        @Override
        public void close() {
            System.out.println("  source closed");
        }
    }

    static byte[] big() {
        byte[] data = new byte[100_000];
        for (int i = 0; i < data.length; i++) {
            data[i] = (byte) (i * i >> 7);
        }
        return data;
    }

    static E stored(String name, String data) {
        E e = new E(name, data);
        e.method = 0;
        return e;
    }

    public static void main(String[] args) throws Exception {
        headers();
        calls();
        failures();
        subclasses();
        following();
        leftBehind();
        states();
        counts();
    }

    static E described(String name, boolean signature, boolean wide) {
        E e = new E(name);
        e.descriptor = true;
        e.signature = signature;
        e.wide = wide;
        if (wide) {
            e.sizeL = IN_ZIP64;
            e.localExtra = zip64(0, 0);
        }
        return e;
    }

    /** What comes after each form of data descriptor. */
    static void following() {
        for (boolean signature : new boolean[] {true, false}) {
            for (boolean wide : new boolean[] {false, true}) {
                say("after a descriptor, signed " + signature + " wide " + wide,
                        () -> walk(zip(described("a", signature, wide), new E("b", "second"),
                                described("c", signature, wide), stored("d", "fourth"))));
            }
        }
    }

    /** The next entry after one that is not read, read in part or skipped, for each kind. */
    static void leftBehind() {
        E[] kinds = {stored("stored", "0123456789".repeat(200)), entry(x -> x.data = big()),
            described("signed", true, false), described("unsigned", false, false),
            described("wide", true, true)};
        for (E kind : kinds) {
            for (int way = 0; way < 4; way++) {
                int how = way;
                say(kind.name + " left " + way, () -> {
                    var in = stream(zip(kind, new E("next", "the next one")));
                    in.getNextEntry();
                    long done = switch (how) {
                        case 1 -> in.readNBytes(5).length;
                        case 2 -> in.skip(5);
                        case 3 -> in.skip(1_000_000);
                        default -> 0;
                    };
                    int before = in.available();
                    ZipEntry next = in.getNextEntry();
                    return done + " " + before + " " + next + " " + new String(in.readAllBytes());
                });
            }
        }
    }

    static void states() {
        say("available after a read with no entry", () -> {
            var in = stream(zip(new E()));
            return in.read() + " " + in.available();
        });
        say("available after a skip with no entry", () -> {
            var in = stream(zip(new E()));
            return in.skip(3) + " " + in.available();
        });
        say("available after no entry is found", () -> {
            var in = stream(new byte[100]);
            return in.getNextEntry() + " " + in.available();
        });
        for (E bad : new E[] {entry(x -> x.flags |= 1), entry(x -> x.method = 12)}) {
            say("a second entry of method " + bad.method + " flags " + bad.flags, () -> {
                var in = stream(zip(new E("a"), bad));
                in.getNextEntry();
                say("  next", () -> in.getNextEntry());
                say("  available", () -> in.available());
                say("  read", () -> in.read());
                return "";
            });
        }
        E badCrc = described("a", true, false);
        byte[] bytes = join(local(badCrc), local(new E("b")));
        bytes[local(badCrc).length - 12] ^= 1;
        say("a failed descriptor", () -> {
            var in = stream(bytes);
            ZipEntry e = in.getNextEntry();
            for (int i = 0; i < 3; i++) {
                say("  read", () -> in.read(new byte[100]));
                say("  entry", () -> e.getSize() + " " + e.getCompressedSize() + " " + e.getCrc()
                        + " " + in.available());
            }
            return "";
        });
        byte[] cut = Arrays.copyOf(local(badCrc), local(badCrc).length - 6);
        say("a cut descriptor", () -> {
            var in = stream(cut);
            ZipEntry e = in.getNextEntry();
            for (int i = 0; i < 3; i++) {
                say("  read", () -> in.read(new byte[100]));
            }
            return e.getSize() + " " + e.getCrc() + " " + in.available();
        });
        say("a failed stored entry", () -> {
            var in = stream(zip(entry(x -> {
                x.method = 0;
                x.crcL = 1;
            })));
            in.getNextEntry();
            say("  read", () -> in.read(new byte[100]));
            return in.available();
        });
        for (int method : new int[] {0, 8}) {
            for (int what = 0; what < 3; what++) {
                int change = what;
                say("method " + method + ", entry changed " + what, () -> {
                    var in = stream(zip(entry(x -> x.method = method), new E("b")));
                    ZipEntry e = in.getNextEntry();
                    switch (change) {
                        case 0 -> e.setCrc(1);
                        case 1 -> e.setSize(3);
                        default -> e.setCompressedSize(3);
                    }
                    return new String(in.readAllBytes()) + " " + in.getNextEntry();
                });
            }
        }
        // Once the end has been passed, nothing is compared again.
        for (int method : new int[] {0, 8}) {
            say("method " + method + ", entry changed after its end", () -> {
                var in = stream(zip(entry(x -> x.method = method), new E("b")));
                ZipEntry e = in.getNextEntry();
                in.readAllBytes();
                e.setCrc(1);
                int read = in.read();
                in.closeEntry();
                return read + " " + in.available() + " " + in.getNextEntry();
            });
        }
        for (long size : new long[] {25, 40}) {
            say("stored with a compressed size of " + size + " and a size of 5", () -> {
                var in = stream(zip(entry(x -> {
                    x.method = 0;
                    x.data = "hello".getBytes();
                    x.csizeL = size;
                }), new E("b")));
                ZipEntry e = in.getNextEntry();
                return new String(in.readAllBytes()) + " " + e.getCompressedSize() + " "
                        + in.getNextEntry();
            });
        }
        for (long[] sizes : new long[][] {{-1, 10}, {17, -1}, {-5, 17}}) {
            say("deflated, zip64 sizes " + sizes[0] + " " + sizes[1], () -> walk(zip(entry(x -> {
                x.sizeL = IN_ZIP64;
                x.csizeL = IN_ZIP64;
                x.localExtra = zip64(sizes[0], sizes[1]);
            }))));
            say("descriptor of 8 with sizes " + sizes[1] + " " + sizes[0], () -> {
                byte[] whole = local(described("a", true, true));
                var out = new ByteArrayOutputStream();
                out.write(whole, 0, whole.length - 16);
                number(out, sizes[1], 8);
                number(out, sizes[0], 8);
                return walk(out.toByteArray());
            });
        }
        say("the calls of closeEntry and getNextEntry", () -> {
            var in = new ZipInputStream(new ByteArrayInputStream(
                    zip(new E("a"), stored("b", "stored data")))) {
                @Override
                public int read(byte[] b, int off, int len) throws IOException {
                    System.out.println("  read " + len);
                    return super.read(b, off, len);
                }

                @Override
                public void closeEntry() throws IOException {
                    System.out.println("  closeEntry");
                    super.closeEntry();
                }
            };
            in.getNextEntry();
            in.getNextEntry();
            in.closeEntry();
            return in.getNextEntry();
        });
    }

    /** Counts past 4 bytes, which an inflater of the subclass reports without the data. */
    static void counts() {
        long more = 1L << 32;
        for (boolean wide : new boolean[] {true, false}) {
            for (boolean written : new boolean[] {true, false}) {
                say("counts past 4 bytes, wide " + wide + " written " + written, () -> {
                    byte[] whole = local(described("a", true, false));
                    var out = new ByteArrayOutputStream();
                    out.write(whole, 0, whole.length - 8);
                    number(out, deflate(new E().data).length + (written ? 0 : more), wide ? 8 : 4);
                    number(out, new E().data.length + (written ? more : 0), wide ? 8 : 4);
                    var in = new ZipInputStream(new ByteArrayInputStream(out.toByteArray())) {
                        {
                            inf = new Inflater(true) {
                                @Override
                                public long getBytesRead() {
                                    return super.getBytesRead() + (written ? 0 : more);
                                }

                                @Override
                                public long getBytesWritten() {
                                    return super.getBytesWritten() + (written ? more : 0);
                                }
                            };
                        }
                    };
                    ZipEntry e = in.getNextEntry();
                    in.readAllBytes();
                    return e.getSize() + " " + e.getCompressedSize();
                });
            }
        }
    }

    static void headers() {
        String[] names = {"encrypted", "method 12", "version 99", "stored with descriptor",
            "descriptor unsigned", "descriptor with sizes unannounced", "bad crc", "bad size",
            "bad compressed size", "empty name", "bad utf-8", "stored sizes differ",
            "header says stored"};
        E[] entries = {
            entry(x -> x.flags |= 1), entry(x -> x.method = 12), new E(),
            entry(x -> {
                x.method = 0;
                x.descriptor = true;
            }),
            entry(x -> {
                x.descriptor = true;
                x.signature = false;
            }),
            entry(x -> {
                x.descriptor = true;
                x.wide = true;
            }),
            entry(x -> x.crcL = 1), entry(x -> x.sizeL = 3), entry(x -> x.csizeL = 3),
            entry(x -> x.name = ""), entry(x -> x.rawName = new byte[] {(byte) 0xff, 'a'}),
            entry(x -> {
                x.method = 0;
                x.csizeL = 17;
                x.sizeL = 5;
            }),
            entry(x -> {
                x.method = 8;
                x.descriptor = false;
            })
        };
        for (int i = 0; i < names.length; i++) {
            E e = entries[i];
            say(names[i], () -> walk(zip(e)));
        }
        byte[] data = big();
        for (int step : new int[] {1, 7, 512, 100_000}) {
            say("a source of " + step, () -> {
                E deflated = entry(x -> x.data = data);
                E described = entry(x -> {
                    x.data = data;
                    x.descriptor = true;
                });
                E kept = entry(x -> {
                    x.data = data;
                    x.method = 0;
                });
                return walk(new ZipInputStream(
                        new Trickle(zip(deflated, kept, described, kept, deflated), step)));
            });
        }
        say("zip64 both", () -> walk(zip(entry(x -> {
            x.sizeL = IN_ZIP64;
            x.csizeL = IN_ZIP64;
            x.localExtra = zip64(17, 10);
        }))));
        say("zip64 one of them", () -> walk(zip(entry(x -> {
            x.csizeL = IN_ZIP64;
            x.localExtra = zip64(17, 10);
        }))));
        say("zip64 field missing", () -> walk(zip(entry(x -> {
            x.sizeL = IN_ZIP64;
            x.csizeL = IN_ZIP64;
        }))));
        say("zip64 field short", () -> walk(zip(entry(x -> {
            x.sizeL = IN_ZIP64;
            x.csizeL = IN_ZIP64;
            x.localExtra = zip64(17);
        }))));
        say("zip64 stored", () -> walk(zip(entry(x -> {
            x.method = 0;
            x.sizeL = IN_ZIP64;
            x.csizeL = IN_ZIP64;
            x.localExtra = zip64(17, 17);
        }))));
        for (long size : new long[] {IN_ZIP64, 0}) {
            for (boolean signed : new boolean[] {true, false}) {
                say("descriptor of 8, size " + size + " signed " + signed, () -> walk(zip(entry(x -> {
                    x.descriptor = true;
                    x.wide = true;
                    x.signature = signed;
                    x.sizeL = size;
                    x.localExtra = zip64(0, 0);
                }))));
            }
        }
        for (int length : new int[] {0, 1, 8, 16}) {
            say("descriptor beside a zip64 field of " + length, () -> walk(zip(entry(x -> {
                x.descriptor = true;
                x.wide = true;
                x.sizeL = IN_ZIP64;
                x.localExtra = block(1, new byte[length]);
            }))));
        }
        for (int after = 0; after <= 5; after++) {
            int more = after;
            say("an empty zip64 field and " + after + " bytes", () -> walk(zip(entry(x -> {
                x.descriptor = true;
                x.wide = true;
                x.sizeL = IN_ZIP64;
                x.localExtra = join(block(1, new byte[0]), new byte[more]);
            }))));
        }
        say("descriptor of 4 beside a zip64 field", () -> walk(zip(entry(x -> {
            x.descriptor = true;
            x.localExtra = zip64(0, 0);
        }))));
        say("descriptor over header sizes", () -> walk(zip(entry(x -> {
            x.descriptor = true;
            x.sizeL = 5;
            x.csizeL = 6;
            x.crcL = 7;
        }))));
        say("local extra overrun", () -> walk(zip(entry(x -> x.localExtra = new byte[] {9, 0, 100, 0, 1}))));
        for (int length : new int[] {65489, 65490}) {
            say("a name of " + length, () -> stream(local(new E("a".repeat(length))))
                    .getNextEntry().getName().length());
        }
        say("empty archive", () -> walk(end(0, 0, 0, new byte[0])));
        say("no archive", () -> walk(new byte[100]));
        say("junk first", () -> {
            var in = stream(join(new byte[40], zip(new E())));
            return in.getNextEntry() + " " + in.getNextEntry();
        });
        say("after the end", () -> {
            byte[] two = zip(new E("a"), new E("b"));
            var in = stream(join(two, two));
            var s = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                s.append(in.getNextEntry()).append(' ');
            }
            return s.toString() + in.available() + " " + in.read();
        });
        charsets();
        byte[] described = local(entry(x -> x.descriptor = true));
        for (int back = 1; back <= 16; back++) {
            int cut = described.length - back;
            say("descriptor cut by " + back, () -> walk(Arrays.copyOf(described, cut)));
        }
        byte[] two = zip(new E(), stored("b", "stored data"));
        for (int cut = 0; cut <= two.length; cut++) {
            int length = cut;
            say("cut to " + cut, () -> walk(Arrays.copyOf(two, length)));
        }
    }

    static void charsets() {
        say("latin1 name", () -> new ZipInputStream(new ByteArrayInputStream(zip(entry(x -> {
            x.flags = 0;
            x.rawName = new byte[] {(byte) 0xff};
        }))), StandardCharsets.ISO_8859_1).getNextEntry().getName());
        say("the utf-8 flag wins", () -> new ZipInputStream(new ByteArrayInputStream(zip(
                entry(x -> x.rawName = new byte[] {(byte) 0xc3, (byte) 0xa4}))),
                StandardCharsets.ISO_8859_1).getNextEntry().getName());
        say("utf-16 name", () -> new ZipInputStream(new ByteArrayInputStream(zip(entry(x -> {
            x.flags = 0;
            x.rawName = new byte[] {0, 'a', 0, '/'};
        }))), StandardCharsets.UTF_16BE).getNextEntry().isDirectory());
        say("null in", () -> new ZipInputStream(null));
        say("null charset", () -> new ZipInputStream(InputStream.nullInputStream(), (Charset) null));
        say("null both", () -> new ZipInputStream(null, null));
    }

    static void calls() throws Exception {
        byte[] two = zip(new E(), stored("b", "stored data"));
        say("before the first", () -> {
            var in = stream(two);
            return in.available() + " " + in.read() + " " + in.read(new byte[3]) + " " + in.skip(3)
                    + " " + in.readAllBytes().length + " " + in.read(new byte[0]);
        });
        say("closeEntry before the first", () -> {
            var in = stream(two);
            in.closeEntry();
            return in.available() + " " + in.getNextEntry();
        });
        for (int skipped = 0; skipped < 2; skipped++) {
            int which = skipped;
            say("reading entry " + which, () -> {
                var in = stream(two);
                for (int i = 0; i < which; i++) {
                    in.getNextEntry();
                }
                ZipEntry e = in.getNextEntry();
                var s = e + " " + in.available() + " " + in.read(new byte[0]) + " " + in.read()
                        + " " + in.skip(3) + " " + in.available() + " " + in.readNBytes(100).length
                        + " " + in.available() + " " + in.read(new byte[0]) + " " + in.read() + " "
                        + in.skip(3) + " " + in.available();
                in.closeEntry();
                in.closeEntry();
                return s + " closed " + in.available() + " " + in.read() + " " + in.read(new byte[0]);
            });
        }
        say("all read but the end not seen", () -> {
            var in = stream(two);
            in.getNextEntry();
            var s = in.readNBytes(17).length + " " + in.available();
            s += " " + in.read() + " " + in.available();
            in.getNextEntry();
            s += " " + in.readNBytes(11).length + " " + in.available();
            return s + " " + in.read() + " " + in.available();
        });
        say("arguments", () -> {
            var in = stream(two);
            in.getNextEntry();
            say("  null", () -> in.read(null, 0, 0));
            say("  range", () -> in.read(new byte[2], 1, 5));
            say("  negative", () -> in.read(new byte[2], -1, 0));
            say("  skip back", () -> in.skip(-1));
            say("  skip none", () -> in.skip(0));
            say("  mark", () -> in.markSupported());
            say("  reset", () -> {
                in.reset();
                return "";
            });
            var out = new ByteArrayOutputStream();
            say("  transfer", () -> in.transferTo(out) + " " + in.transferTo(out) + " " + out);
            in.getNextEntry();
            say("  skipNBytes", () -> {
                in.skipNBytes(7);
                return new String(in.readAllBytes());
            });
            say("  skipNBytes past", () -> {
                in.skipNBytes(1);
                return "";
            });
            return "";
        });
        say("closed", () -> {
            var in = new ZipInputStream(new Trickle(two, 512));
            in.getNextEntry();
            in.close();
            in.close();
            say("  next", () -> in.getNextEntry());
            say("  closeEntry", () -> {
                in.closeEntry();
                return "";
            });
            say("  available", () -> in.available());
            say("  read", () -> in.read());
            say("  read array", () -> in.read(new byte[3]));
            say("  read none", () -> in.read(new byte[0]));
            say("  read null", () -> in.read(null, 0, 0));
            say("  skip", () -> in.skip(1));
            say("  skip none", () -> in.skip(0));
            say("  skip back", () -> in.skip(-1));
            say("  all", () -> in.readAllBytes().length);
            say("  n bytes", () -> in.readNBytes(2).length);
            return "";
        });
        say("closeEntry skips what is left", () -> {
            var in = stream(zip(entry(x -> x.data = big()), new E("b"),
                    stored("c", "cc".repeat(3000)), new E("d")));
            var s = new StringBuilder();
            for (ZipEntry e; (e = in.getNextEntry()) != null;) {
                s.append(e).append(in.read()).append(' ');
            }
            return s;
        });
        say("a folder", () -> {
            var in = stream(zip(entry(x -> {
                x.name = "d/";
                x.method = 0;
                x.data = new byte[0];
            }), new E("b")));
            ZipEntry e = in.getNextEntry();
            return e.isDirectory() + " " + in.available() + " " + in.read() + " " + in.available()
                    + " " + in.getNextEntry();
        });
    }

    /** Four reads, so what an entry answers after it has failed shows too. */
    static void reads(String what, byte[] bytes) {
        say(what, () -> {
            var in = stream(bytes);
            in.getNextEntry();
            byte[] b = new byte[100];
            for (int i = 0; i < 4; i++) {
                say("  read", () -> in.read(b));
            }
            say("  available", () -> in.available());
            return "";
        });
        // On a fresh stream, apart from the reads above.
        say(what + ", closing", () -> {
            var in = stream(bytes);
            in.getNextEntry();
            for (int i = 0; i < 2; i++) {
                say("  closeEntry", () -> {
                    in.closeEntry();
                    return "";
                });
            }
            say("  next", () -> in.getNextEntry());
            return "";
        });
    }

    static void failures() {
        reads("deflated crc", zip(entry(x -> x.crcL = 1), new E("b")));
        reads("stored crc", zip(entry(x -> {
            x.method = 0;
            x.crcL = 1;
        }), new E("b")));
        reads("empty stored crc", zip(entry(x -> {
            x.method = 0;
            x.crcL = 1;
            x.data = new byte[0];
        })));
        reads("empty deflated crc", zip(entry(x -> {
            x.crcL = 1;
            x.data = new byte[0];
        })));
        reads("size and crc", zip(entry(x -> {
            x.sizeL = 3;
            x.crcL = 1;
        })));
        reads("compressed size and crc", zip(entry(x -> {
            x.csizeL = 3;
            x.crcL = 1;
        })));
        reads("both sizes", zip(entry(x -> {
            x.csizeL = 3;
            x.sizeL = 3;
        })));
        byte[] damaged = zip(new E(), new E("b"));
        damaged[31] = (byte) 0xff;
        reads("damaged data", damaged);
        reads("method 12", zip(entry(x -> x.method = 12), new E("b")));
        for (int[] at : new int[][] {{6, 1}, {8, 12}}) {
            for (int length : new int[] {26, 28}) {
                byte[] b = zip(new E("abc"));
                b[at[0]] = (byte) at[1];
                b[length] = (byte) 200;
                say("byte " + at[0] + " and a length past the end at " + length, () -> walk(b));
            }
        }
        reads("stored cut", Arrays.copyOf(zip(stored("a", "0123456789")), 36));
    }

    static void subclasses() {
        byte[] two = zip(new E(), stored("b", "stored data"));
        say("its own entries", () -> {
            var in = new ZipInputStream(new ByteArrayInputStream(two)) {
                @Override
                protected ZipEntry createZipEntry(String name) {
                    var e = new ZipEntry(name + "!");
                    e.setComment("mine");
                    e.setSize(99);
                    e.setMethod(0);
                    e.setTime(0);
                    return e;
                }
            };
            ZipEntry e = in.getNextEntry();
            var s = e + " " + e.getComment() + " " + e.getSize() + " " + e.getMethod() + " "
                    + e.getTime() / 86_400_000 + " " + new String(in.readAllBytes());
            return s + " " + in.getNextEntry() + " " + new String(in.readAllBytes());
        });
        say("its own sizes before a descriptor", () -> {
            var in = new ZipInputStream(new ByteArrayInputStream(zip(entry(x -> x.descriptor = true)))) {
                @Override
                protected ZipEntry createZipEntry(String name) {
                    var e = new ZipEntry(name);
                    e.setSize(99);
                    e.setCrc(1);
                    e.setCompressedSize(3);
                    return e;
                }
            };
            ZipEntry e = in.getNextEntry();
            var s = e.getSize() + " " + e.getCrc();
            in.readAllBytes();
            return s + " " + e.getSize() + " " + e.getCrc() + " " + e.getCompressedSize();
        });
        say("one entry for all", () -> {
            var shared = new ZipEntry("shared");
            var in = new ZipInputStream(new ByteArrayInputStream(two)) {
                @Override
                protected ZipEntry createZipEntry(String name) {
                    return shared;
                }
            };
            var s = in.getNextEntry().getSize() + " " + in.readAllBytes().length;
            ZipEntry b = in.getNextEntry();
            return s + " " + b.getSize() + " " + b.getMethod() + " " + in.readAllBytes().length;
        });
    }
}
