import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;

/** Writes zip archives byte by byte, with every header field open to a lie (APPNOTE.TXT 4.3). */
public class ZipBytes {
    public static final long IN_ZIP64 = 0xffffffffL;

    protected ZipBytes() {}

    /** One entry. A field ending in L goes to the local header, one ending in C to the central. */
    public static final class E {
        public String name = "a";
        public byte[] rawName;
        public byte[] data = "hello hello hello".getBytes(StandardCharsets.UTF_8);
        public int method = 8;
        public int flags = 0x800;
        public int time = 0x6000;
        public int date = 0x5a8f;
        public boolean descriptor;
        public boolean signature = true;
        public boolean wide;
        public byte[] localExtra = {};
        public byte[] centralExtra = {};
        public byte[] comment = {};
        public long crcL = -1, csizeL = -1, sizeL = -1;
        public long crcC = -1, csizeC = -1, sizeC = -1, offset = -1;

        public E() {}

        public E(String name) {
            this.name = name;
        }

        public E(String name, String data) {
            this.name = name;
            this.data = data.getBytes(StandardCharsets.UTF_8);
        }

        byte[] nameBytes() {
            return rawName != null ? rawName : name.getBytes(StandardCharsets.UTF_8);
        }
    }

    public static E entry(java.util.function.Consumer<E> change) {
        E e = new E();
        change.accept(e);
        return e;
    }

    public static void number(ByteArrayOutputStream out, long value, int bytes) {
        for (int i = 0; i < bytes; i++) {
            out.write((int) (value >>> 8 * i));
        }
    }

    /** Fixed raw stored blocks (RFC 1951), independent of the compressor under test. */
    public static byte[] deflate(byte[] data) {
        var out = new ByteArrayOutputStream();
        int at = 0;
        do {
            int count = Math.min(65535, data.length - at);
            out.write(at + count == data.length ? 1 : 0);
            number(out, count, 2);
            number(out, ~count, 2);
            out.write(data, at, count);
            at += count;
        } while (at < data.length);
        return out.toByteArray();
    }

    private static long crc(byte[] data) {
        CRC32 crc = new CRC32();
        crc.update(data);
        return crc.getValue();
    }

    private static long or(long lie, long truth) {
        return lie >= 0 ? lie : truth;
    }

    public static byte[] local(E e) {
        var out = new ByteArrayOutputStream();
        byte[] name = e.nameBytes();
        byte[] body = e.method == 8 ? deflate(e.data) : e.data;
        long crc = crc(e.data);
        number(out, 0x04034b50, 4);
        number(out, 20, 2);
        number(out, e.flags | (e.descriptor ? 8 : 0), 2);
        number(out, e.method, 2);
        number(out, e.time, 2);
        number(out, e.date, 2);
        number(out, or(e.crcL, e.descriptor ? 0 : crc), 4);
        number(out, or(e.csizeL, e.descriptor ? 0 : body.length), 4);
        number(out, or(e.sizeL, e.descriptor ? 0 : e.data.length), 4);
        number(out, name.length, 2);
        number(out, e.localExtra.length, 2);
        out.writeBytes(name);
        out.writeBytes(e.localExtra);
        out.writeBytes(body);
        if (e.descriptor) {
            if (e.signature) {
                number(out, 0x08074b50, 4);
            }
            number(out, crc, 4);
            number(out, body.length, e.wide ? 8 : 4);
            number(out, e.data.length, e.wide ? 8 : 4);
        }
        return out.toByteArray();
    }

    public static byte[] central(E e, long at) {
        var out = new ByteArrayOutputStream();
        byte[] name = e.nameBytes();
        byte[] body = e.method == 8 ? deflate(e.data) : e.data;
        number(out, 0x02014b50, 4);
        number(out, 0x031e, 2);
        number(out, 20, 2);
        number(out, e.flags | (e.descriptor ? 8 : 0), 2);
        number(out, e.method, 2);
        number(out, e.time, 2);
        number(out, e.date, 2);
        number(out, or(e.crcC, crc(e.data)), 4);
        number(out, or(e.csizeC, body.length), 4);
        number(out, or(e.sizeC, e.data.length), 4);
        number(out, name.length, 2);
        number(out, e.centralExtra.length, 2);
        number(out, e.comment.length, 2);
        number(out, 0, 8);
        number(out, or(e.offset, at), 4);
        out.writeBytes(name);
        out.writeBytes(e.centralExtra);
        out.writeBytes(e.comment);
        return out.toByteArray();
    }

    public static byte[] end(long count, long length, long offset, byte[] comment) {
        var out = new ByteArrayOutputStream();
        number(out, 0x06054b50, 4);
        number(out, 0, 4);
        number(out, count, 2);
        number(out, count, 2);
        number(out, length, 4);
        number(out, offset, 4);
        number(out, comment.length, 2);
        out.writeBytes(comment);
        return out.toByteArray();
    }

    /** The Zip64 end record and its locator (4.3.14, 4.3.15). */
    public static byte[] end64(long count, long length, long offset, long recordAt) {
        var out = new ByteArrayOutputStream();
        number(out, 0x06064b50, 4);
        number(out, 44, 8);
        number(out, 45, 2);
        number(out, 45, 2);
        number(out, 0, 8);
        number(out, count, 8);
        number(out, count, 8);
        number(out, length, 8);
        number(out, offset, 8);
        number(out, 0x07064b50, 4);
        number(out, 0, 4);
        number(out, recordAt, 8);
        number(out, 1, 4);
        return out.toByteArray();
    }

    /** An extra field block (4.5.1). */
    public static byte[] block(int tag, byte[] body) {
        var out = new ByteArrayOutputStream();
        number(out, tag, 2);
        number(out, body.length, 2);
        out.writeBytes(body);
        return out.toByteArray();
    }

    public static byte[] zip64(long... values) {
        var out = new ByteArrayOutputStream();
        for (long value : values) {
            number(out, value, 8);
        }
        return block(1, out.toByteArray());
    }

    public static byte[] join(byte[]... parts) {
        var out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    public static byte[] zip(E... entries) {
        var out = new ByteArrayOutputStream();
        var directory = new ByteArrayOutputStream();
        for (E e : entries) {
            directory.writeBytes(central(e, out.size()));
            out.writeBytes(local(e));
        }
        int at = out.size();
        out.writeBytes(directory.toByteArray());
        out.writeBytes(end(entries.length, directory.size(), at, new byte[0]));
        return out.toByteArray();
    }

    public static File file(byte[] bytes) throws IOException {
        File file = File.createTempFile("zip", ".zip");
        file.deleteOnExit();
        try (var out = new FileOutputStream(file)) {
            out.write(bytes);
        }
        return file;
    }

    public interface Run {
        Object run() throws Throwable;
    }

    /** Prints what a call gives, or what it throws. An NPE's message is the JVM's own. */
    public static void say(String what, Run run) {
        String result;
        try {
            result = String.valueOf(run.run());
        } catch (NullPointerException e) {
            result = "NullPointerException";
        } catch (Throwable e) {
            result = e.getClass().getName() + ": " + e.getMessage();
        }
        System.out.println(what + " -> " + result);
    }
}
