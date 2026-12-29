import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.attribute.FileTime;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.TimeZone;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Every order of calls on a ZipOutputStream that can go wrong, and what each leaves written. */
public class ZipWriteCalls extends ZipBytes {
    static final byte[] HELLO = "hello".getBytes(StandardCharsets.UTF_8);
    static final long HELLO_CRC = 0x3610a686L;

    /** Refuses the writes that would take it past a length, once or from then on. */
    static final class Sink extends OutputStream {
        final ByteArrayOutputStream taken = new ByteArrayOutputStream();
        int limit = -1;
        boolean once;
        int closes;
        int flushes;

        @Override
        public void write(int b) throws IOException {
            write(new byte[] {(byte) b}, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            if (limit >= 0 && taken.size() + len > limit) {
                if (once) {
                    limit = -1;
                }
                throw new IOException("sink");
            }
            taken.write(b, off, len);
        }

        @Override
        public void flush() {
            flushes++;
        }

        @Override
        public void close() {
            closes++;
        }

        String state() {
            return "size " + taken.size() + " closes " + closes + " flushes " + flushes;
        }
    }

    static Sink sink;
    static ZipOutputStream zip;

    interface Call {
        void run() throws Exception;
    }

    static void fresh() {
        sink = new Sink();
        zip = new ZipOutputStream(sink);
    }

    /** What a call does, and how much is written afterwards. */
    static void call(String what, Call call) {
        say(what, () -> {
            call.run();
            return "ok " + sink.taken.size();
        });
    }

    static ZipEntry entry(String name) {
        ZipEntry e = new ZipEntry(name);
        e.setTime(1_000_000_000_000L);
        return e;
    }

    static ZipEntry entry(String name, int method, long size, long csize, long crc) {
        ZipEntry e = entry(name);
        e.setMethod(method);
        if (size >= 0) {
            e.setSize(size);
        }
        if (csize != -1) {
            e.setCompressedSize(csize);
        }
        if (crc >= 0) {
            e.setCrc(crc);
        }
        return e;
    }

    static String values(ZipEntry e) {
        return e.getMethod() + " " + e.getSize() + " " + e.getCompressedSize() + " " + e.getCrc()
                + " " + (e.getTime() != -1);
    }

    static void written() {
        say("written", () -> {
            CRC32 crc = new CRC32();
            byte[] bytes = sink.taken.toByteArray();
            crc.update(bytes);
            return sink.state() + " " + Long.toHexString(crc.getValue()) + " "
                    + (bytes.length < 400 ? HexFormat.of().formatHex(bytes) : "");
        });
    }

    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        order();
        values();
        duplicates();
        stored();
        changedWhileOpen();
        otherMethod();
        endedDeflater();
        refusedData();
        arguments();
        lengths();
        failures();
    }

    static void order() {
        fresh();
        call("closeEntry with none", () -> zip.closeEntry());
        call("write with none", () -> zip.write(1));
        call("empty write with none", () -> zip.write(new byte[0]));
        call("write of null", () -> zip.write(null, 0, 0));
        call("write out of range", () -> zip.write(new byte[1], 1, 1));
        call("write of a negative length", () -> zip.write(new byte[1], 0, -1));
        call("put null", () -> zip.putNextEntry(null));
        call("put a", () -> zip.putNextEntry(entry("a")));
        call("empty write", () -> zip.write(new byte[0]));
        call("put a again", () -> zip.putNextEntry(entry("a")));
        call("write after the refusal", () -> zip.write(1));
        ZipEntry unsized = new ZipEntry("s");
        unsized.setMethod(ZipEntry.STORED);
        call("put stored without sizes", () -> zip.putNextEntry(unsized));
        say("what it got", () -> values(unsized));
        ZipEntry duplicate = new ZipEntry("a");
        call("put a duplicate with nothing set", () -> zip.putNextEntry(duplicate));
        say("what it got", () -> values(duplicate));
        call("put s", () -> zip.putNextEntry(entry("s")));
        call("flush", () -> zip.flush());
        call("finish", () -> zip.finish());
        call("finish again", () -> zip.finish());
        call("put after finish", () -> zip.putNextEntry(entry("c")));
        call("write after finish", () -> zip.write(1));
        call("closeEntry after finish", () -> zip.closeEntry());
        call("duplicate after finish", () -> zip.putNextEntry(entry("a")));
        call("setComment after finish", () -> zip.setComment("x"));
        call("close", () -> zip.close());
        call("close again", () -> zip.close());
        call("finish after close", () -> zip.finish());
        call("put after close", () -> zip.putNextEntry(entry("d")));
        call("put null after close", () -> zip.putNextEntry(null));
        call("write after close", () -> zip.write(1));
        call("empty write after close", () -> zip.write(new byte[0]));
        call("write out of range after close", () -> zip.write(new byte[1], 1, 1));
        call("closeEntry after close", () -> zip.closeEntry());
        call("setLevel after close", () -> zip.setLevel(1));
        call("setMethod after close", () -> zip.setMethod(0));
        call("flush after close", () -> zip.flush());
        written();
        fresh();
        call("close with nothing put", () -> zip.close());
        call("put", () -> zip.putNextEntry(entry("a")));
        fresh();
        call("close with an entry open", () -> {
            zip.putNextEntry(entry("a"));
            zip.write(HELLO);
            zip.close();
        });
        written();
        // A close that threw leaves the stream open to calls, until close is called again.
        fresh();
        call("put a wrong size", () -> zip.putNextEntry(entry("a", 0, 3, -1, 1)));
        call("close that throws", () -> zip.close());
        call("finish then", () -> zip.finish());
        call("put then", () -> zip.putNextEntry(entry("b")));
        call("write then", () -> zip.write(1));
        call("closeEntry then", () -> zip.closeEntry());
        call("close again", () -> zip.close());
        call("put after that", () -> zip.putNextEntry(entry("b")));
        fresh();
        call("put a deflated wrong size", () -> zip.putNextEntry(entry("a", 8, 3, 3, 1)));
        call("close that throws", () -> zip.close());
        call("finish then", () -> zip.finish());
        call("put then", () -> zip.putNextEntry(entry("b")));
        call("write then", () -> zip.write(1));
        call("closeEntry then", () -> zip.closeEntry());
        call("close again", () -> zip.close());
        call("put after that", () -> zip.putNextEntry(entry("b")));
    }

    /** The values that are checked when the entry is closed, each wrong in turn. */
    static void values() {
        long[][] wrong = {
            {8, 6, 7, HELLO_CRC}, {8, 5, 9, HELLO_CRC}, {8, 5, 7, 1}, {8, 6, 9, 1},
            {0, 6, 6, HELLO_CRC}, {0, 3, -1, HELLO_CRC}, {0, 5, -1, 1}, {0, -1, 9, HELLO_CRC},
            {0, 6, 5, HELLO_CRC}, {0, 5, -5, HELLO_CRC}, {0, -1, -1, HELLO_CRC}, {0, 5, -1, -1},
            {0, 6, 5, -1},
            {8, 6, -1, 1}, {8, -1, 9, -1},
        };
        for (long[] w : wrong) {
            String what = Arrays.toString(w);
            fresh();
            ZipEntry e = entry("a", (int) w[0], w[1], w[2], w[3]);
            call(what + " put", () -> zip.putNextEntry(e));
            call(what + " write", () -> zip.write(HELLO));
            call(what + " closeEntry", () -> zip.closeEntry());
            say(what + " values", () -> values(e));
            call(what + " closeEntry again", () -> zip.closeEntry());
            call(what + " write more", () -> zip.write(new byte[0]));
            call(what + " put the next", () -> zip.putNextEntry(entry("b")));
            call(what + " finish", () -> zip.finish());
            call(what + " close", () -> zip.close());
            call(what + " close again", () -> zip.close());
            written();
        }
    }

    /** A name that is there already, on an entry that is refused for something else too. */
    static void duplicates() {
        for (long[] w : new long[][] {{0, 6, 5, 1}, {0, -1, -1, -1}, {0, 5, -1, HELLO_CRC}, {8, 6, 7, 1}}) {
            fresh();
            call("put a", () -> zip.putNextEntry(entry("a")));
            ZipEntry again = entry("a", (int) w[0], w[1], w[2], w[3]);
            call("again with " + Arrays.toString(w), () -> zip.putNextEntry(again));
            say("what it got", () -> values(again));
        }
        fresh();
        var asked = new StringBuilder();
        ZipEntry logged = new ZipEntry("l") {
            @Override
            public void setTime(long time) {
                asked.append(" setTime with method ").append(super.getMethod());
                super.setTime(0);
            }

            @Override
            public void setMethod(int method) {
                asked.append(" setMethod");
                super.setMethod(method);
            }

            @Override
            public String getName() {
                asked.append(" getName");
                return super.getName();
            }
        };
        call("put an entry that logs its calls", () -> zip.putNextEntry(logged));
        System.out.println("asked:" + asked);
    }

    static void stored() {
        fresh();
        call("put", () -> zip.putNextEntry(entry("a", 0, 3, -1, 1)));
        call("two bytes", () -> zip.write(new byte[2]));
        call("two more", () -> zip.write(new byte[2]));
        call("one more", () -> zip.write(1));
        call("closeEntry", () -> zip.closeEntry());
        written();
        // The method is read from the entry at each call.
        for (int from : new int[] {0, 8}) {
            fresh();
            ZipEntry e = entry("a", from, 5, -1, HELLO_CRC);
            call("put with method " + from, () -> zip.putNextEntry(e));
            e.setMethod(8 - from);
            call("write", () -> zip.write(HELLO));
            call("close", () -> zip.close());
            written();
        }
    }

    /** What was taken before a change of method still counts after it. */
    static void changedWhileOpen() {
        // The compressed size of a stored entry is not compared when it is closed.
        fresh();
        ZipEntry plain = entry("a", 0, 5, -1, HELLO_CRC);
        call("put stored", () -> zip.putNextEntry(plain));
        call("write", () -> zip.write(HELLO));
        plain.setCompressedSize(99);
        call("closeEntry with another compressed size", () -> zip.closeEntry());
        // Stored bytes and the CRC carry over to deflated and back.
        fresh();
        ZipEntry e = entry("a", 0, 10, -1, 1);
        call("put stored", () -> zip.putNextEntry(e));
        call("write", () -> zip.write(HELLO));
        e.setMethod(ZipEntry.DEFLATED);
        call("write deflated", () -> zip.write(HELLO));
        e.setMethod(ZipEntry.STORED);
        call("closeEntry stored again", () -> zip.closeEntry());
        call("write stored", () -> zip.write(HELLO));
        call("closeEntry", () -> zip.closeEntry());
        // The need for a descriptor is settled by the put.
        fresh();
        ZipEntry late = entry("a");
        call("put deflated", () -> zip.putNextEntry(late));
        call("write", () -> zip.write(HELLO));
        late.setMethod(ZipEntry.STORED);
        call("closeEntry stored", () -> zip.closeEntry());
        late.setMethod(ZipEntry.DEFLATED);
        call("closeEntry deflated", () -> zip.closeEntry());
        say("values", () -> values(late));
        written();
    }

    /** An entry read from an archive can name a method that can't be written. */
    static void otherMethod() {
        fresh();
        say("put method 12", () -> {
            byte[] archive = zip(ZipBytes.entry(x -> x.method = 12));
            ZipEntry e = new ZipInputStream(new ByteArrayInputStream(archive)).getNextEntry();
            try {
                zip.putNextEntry(e);
                return "ok";
            } finally {
                say("  values", () -> values(e));
            }
        });
        call("write", () -> zip.write(1));
        call("put the same name", () -> zip.putNextEntry(entry("a")));
        call("finish", () -> zip.finish());
        written();
    }

    /** A close() that threw has ended the deflater, and the stream still takes calls. */
    static void endedDeflater() {
        fresh();
        ZipEntry short3 = entry("a", 0, 3, -1, 1);
        call("put a wrong size", () -> zip.putNextEntry(short3));
        call("close that throws", () -> zip.close());
        short3.setSize(0);
        short3.setCrc(0);
        call("closeEntry", () -> zip.closeEntry());
        ZipEntry deflated = entry("b");
        call("put deflated", () -> zip.putNextEntry(entry("c")));
        call("closeEntry of it", () -> zip.closeEntry());
        call("write after that", () -> zip.write(1));
        fresh();
        ZipEntry wrong = entry("a", 8, 3, 3, 1);
        call("put deflated, wrong", () -> zip.putNextEntry(wrong));
        call("close that throws", () -> zip.close());
        wrong.setMethod(ZipEntry.STORED);
        wrong.setSize(0);
        wrong.setCrc(0);
        call("closeEntry stored", () -> zip.closeEntry());
        call("put the next", () -> zip.putNextEntry(deflated));
        call("closeEntry of it", () -> zip.closeEntry());
        call("write to it", () -> zip.write(1));
    }

    /** Data that a write refuses is not part of the CRC. */
    static void refusedData() {
        fresh();
        ZipEntry e = entry("a", 8, 6, 7, HELLO_CRC);
        call("put", () -> zip.putNextEntry(e));
        call("write", () -> zip.write(HELLO));
        call("closeEntry", () -> zip.closeEntry());
        call("write more", () -> zip.write(HELLO));
        e.setSize(5);
        call("closeEntry with the size put right", () -> zip.closeEntry());
    }

    static void arguments() {
        fresh();
        say("null out", () -> new ZipOutputStream(null));
        say("null charset", () -> new ZipOutputStream(new Sink(), null));
        for (int level : new int[] {-2, -1, 0, 9, 10}) {
            call("level " + level, () -> zip.setLevel(level));
        }
        for (int method : new int[] {-1, 0, 8, 9}) {
            call("method " + method, () -> zip.setMethod(method));
        }
        call("comment null", () -> zip.setComment(null));
        for (String s : new String[] {"x".repeat(65535), "x".repeat(65536), "\u00e9".repeat(32768),
            "\u00e9".repeat(32767)}) {
            call("comment of " + s.length() + " " + s.charAt(0), () -> zip.setComment(s));
        }
        say("comment with half a pair", () -> {
            try {
                zip.setComment("\ud800");
                return "ok";
            } catch (IllegalArgumentException e) {
                return "IllegalArgumentException";
            }
        });
        Sink plain = new Sink();
        ZipOutputStream ascii = new ZipOutputStream(plain, StandardCharsets.US_ASCII);
        say("zip comment the charset lacks", () -> {
            ascii.setComment("\u20ac");
            return "ok";
        });
        ZipEntry commented = entry("u");
        commented.setComment("\u20ac");
        sink = plain;
        call("put first", () -> ascii.putNextEntry(entry("first")));
        call("put with a comment the charset lacks", () -> ascii.putNextEntry(commented));
        call("closeEntry", () -> ascii.closeEntry());
        say("finish", () -> {
            try {
                ascii.finish();
                return "ok";
            } catch (IllegalArgumentException e) {
                return e.getMessage();
            }
        });
    }

    static void lengths() {
        // Name, extra field and comment with the 46 bytes of a central header.
        int[][] cases = {{65489, 0, 0}, {65490, 0, 0}, {65536, 0, 0}, {100, 65389, 0},
            {100, 65390, 0}, {1, 64000, 741}, {1, 64000, 742}};
        for (int[] c : cases) {
            String what = "name " + c[0] + " extra " + c[1] + " comment " + c[2];
            fresh();
            ZipEntry e = entry("\u00e9".repeat(c[0] / 2) + "n".repeat(c[0] % 2));
            call(what + " put", () -> {
                if (c[1] > 0) {
                    e.setExtra(new byte[c[1]]);
                }
                zip.putNextEntry(e);
            });
            call(what + " closeEntry", () -> {
                // Set after the local header: the comment's bytes count, not its chars.
                e.setComment("\u00e9".repeat(c[2] / 2) + "c".repeat(c[2] % 2));
                zip.closeEntry();
            });
            call(what + " finish", () -> zip.finish());
        }
        fresh();
        call("a time field beside the longest extra field", () -> {
            ZipEntry e = entry("a");
            e.setExtra(new byte[65485]);
            e.setLastModifiedTime(FileTime.fromMillis(0));
            zip.putNextEntry(e);
            zip.finish();
        });
    }

    /**
     * The output fails at chosen places, once or from then on. What finish and close do after a
     * failure before the directory is in ZipWriteRefused: the JVM writes a directory then.
     */
    static void failures() {
        // In the local header, before the data, in the data, before and in the descriptor.
        for (int limit : new int[] {0, 31, 38, 54}) {
            for (boolean once : new boolean[] {true, false}) {
                String what = "limit " + limit + (once ? " once" : " always");
                fresh();
                sink.limit = limit;
                sink.once = once;
                call(what + " put", () -> zip.putNextEntry(entry("a")));
                call(what + " write", () -> zip.write(HELLO));
                call(what + " closeEntry", () -> zip.closeEntry());
                if (limit == 54) {
                    call(what + " close", () -> zip.close());
                    call(what + " close again", () -> zip.close());
                    call(what + " write after", () -> zip.write(1));
                    written();
                }
            }
        }
        // A stored entry.
        for (int limit : new int[] {31, 36}) {
            fresh();
            call("stored put", () -> zip.putNextEntry(entry("a", 0, 5, -1, HELLO_CRC)));
            sink.limit = limit;
            sink.once = true;
            call("stored write", () -> {
                zip.write(HELLO);
                zip.closeEntry();
            });
        }
    }
}
