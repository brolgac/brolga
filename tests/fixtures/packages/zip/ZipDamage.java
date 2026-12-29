import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/**
 * Damaged archives: what ZipFile and ZipInputStream make of each, down to the class of what they
 * throw. With no argument, every header field zeroed, set to its largest value and cut out, and
 * each archive cut at every length. With a seed and a range of case numbers, random damage, which
 * the same numbers damage in the same way.
 */
public class ZipDamage extends ZipBytes {
    private static File scratch;

    static String digest(byte[] data) {
        CRC32 crc = new CRC32();
        crc.update(data);
        return data.length + ":" + Long.toHexString(crc.getValue());
    }

    /** At most 1 MiB, so damage that makes data grow shows as that and not as a long run. */
    static String read(InputStream in) throws IOException {
        byte[] data = in.readNBytes(1 << 20);
        return digest(data);
    }

    static String fileOutcome(byte[] bytes) throws IOException {
        try (var out = new RandomAccessFile(scratch, "rw")) {
            out.setLength(0);
            out.write(bytes);
        }
        var s = new StringBuilder();
        try (var zip = new ZipFile(scratch)) {
            s.append(zip.size());
            int seen = 0;
            for (var entries = zip.entries(); entries.hasMoreElements() && seen < 8; seen++) {
                try {
                    ZipEntry e = entries.nextElement();
                    s.append(" [").append(e.getName().hashCode()).append(' ').append(e.getSize())
                            .append(' ').append(e.getCompressedSize()).append(' ');
                    try (InputStream in = zip.getInputStream(e)) {
                        s.append(in == null ? "none" : read(in));
                    }
                } catch (Exception x) {
                    s.append(x.getClass().getSimpleName());
                }
                s.append(']');
            }
        } catch (Exception x) {
            s.append(x.getClass().getSimpleName());
        }
        return s.toString();
    }

    static String streamOutcome(byte[] bytes) {
        var s = new StringBuilder();
        try (var in = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for (int i = 0; i < 8; i++) {
                ZipEntry e = in.getNextEntry();
                if (e == null) {
                    break;
                }
                s.append('[').append(e.getName().hashCode()).append(' ').append(e.getSize())
                        .append(' ').append(read(in)).append(']');
            }
        } catch (Exception x) {
            s.append(x.getClass().getSimpleName());
        }
        return s.toString();
    }

    static void outcome(String what, byte[] bytes) throws IOException {
        System.out.println(what + " F " + fileOutcome(bytes) + " S " + streamOutcome(bytes));
    }

    /** A header's fields: where each starts and how long it is. */
    private record Field(String name, int at, int length) {}

    private static void fields(List<Field> into, String header, int at, int... lengths) {
        int offset = at;
        for (int i = 0; i < lengths.length; i++) {
            into.add(new Field(header + i, offset, lengths[i]));
            offset += lengths[i];
        }
    }

    private record Base(String name, byte[] bytes, List<Field> fields) {}

    private static E text(String name, int method, boolean descriptor) {
        E e = new E(name, "some text, some text, some text, and no more " + name);
        e.method = method;
        e.descriptor = descriptor;
        return e;
    }

    /** An archive with the positions of every field of its headers (APPNOTE.TXT 4.3). */
    private static Base base(String name, boolean zip64, E... entries) {
        var out = new ByteArrayOutputStream();
        var directory = new ByteArrayOutputStream();
        var fields = new ArrayList<Field>();
        var centralAt = new ArrayList<Integer>();
        for (E e : entries) {
            byte[] local = local(e);
            fields(fields, e.name + ".loc", out.size(), 4, 2, 2, 2, 2, 2, 4, 4, 4, 2, 2);
            int extraAt = out.size() + 30 + e.nameBytes().length;
            if (e.localExtra.length >= 4) {
                fields(fields, e.name + ".locx", extraAt, 2, 2);
                for (int at = 4; at + 8 <= e.localExtra.length; at += 8) {
                    fields(fields, e.name + ".locx" + at, extraAt + at, 8);
                }
            }
            if (e.descriptor) {
                int tail = e.wide ? 24 : 16;
                if (e.wide) {
                    fields(fields, e.name + ".dd", out.size() + local.length - tail, 4, 4, 8, 8);
                } else {
                    fields(fields, e.name + ".dd", out.size() + local.length - tail, 4, 4, 4, 4);
                }
            }
            centralAt.add(directory.size());
            directory.writeBytes(central(e, out.size()));
            out.writeBytes(local);
        }
        int start = out.size();
        for (int i = 0; i < entries.length; i++) {
            E e = entries[i];
            int at = start + centralAt.get(i);
            fields(fields, e.name + ".cen", at, 4, 2, 2, 2, 2, 2, 2, 4, 4, 4, 2, 2, 2, 2, 2, 4, 4);
            int extraAt = at + 46 + e.nameBytes().length;
            if (e.centralExtra.length >= 4) {
                fields(fields, e.name + ".cenx", extraAt, 2, 2);
                for (int x = 4; x + 8 <= e.centralExtra.length; x += 8) {
                    fields(fields, e.name + ".cenx" + x, extraAt + x, 8);
                }
            }
        }
        out.writeBytes(directory.toByteArray());
        if (zip64) {
            int record = out.size();
            out.writeBytes(end64(entries.length, directory.size(), start, record));
            fields(fields, "end64.", record, 4, 8, 2, 2, 4, 4, 8, 8, 8, 8);
            fields(fields, "locator.", record + 56, 4, 4, 8, 4);
        }
        int end = out.size();
        out.writeBytes(zip64
                ? end(0xffff, IN_ZIP64, IN_ZIP64, "a comment".getBytes())
                : end(entries.length, directory.size(), start, "a comment".getBytes()));
        fields(fields, "end.", end, 4, 2, 2, 2, 2, 4, 4, 2);
        return new Base(name, out.toByteArray(), fields);
    }

    private static Base[] bases() {
        E extra = text("x", 8, false);
        extra.localExtra = block(0x5455, new byte[] {1, 1, 2, 3, 4});
        extra.centralExtra = extra.localExtra;
        extra.comment = "about x".getBytes();
        E wide = text("w", 8, false);
        wide.sizeL = wide.csizeL = wide.sizeC = wide.csizeC = IN_ZIP64;
        long length = wide.data.length;
        long packed = deflate(wide.data).length;
        wide.localExtra = zip64(length, packed);
        wide.centralExtra = zip64(length, packed);
        E described = text("d", 8, true);
        described.wide = true;
        described.sizeL = described.csizeL = IN_ZIP64;
        described.localExtra = zip64(0, 0);
        return new Base[] {
            base("plain", false, text("s", 0, false), text("f", 8, false), text("g", 8, true), extra),
            base("zip64", true, wide, described, text("t", 0, false)),
        };
    }

    private static byte[] with(byte[] bytes, Field field, int value) {
        byte[] damaged = bytes.clone();
        Arrays.fill(damaged, field.at, field.at + field.length, (byte) value);
        return damaged;
    }

    private static void everyField() throws IOException {
        for (Base base : bases()) {
            outcome(base.name + " whole", base.bytes);
            for (Field f : base.fields) {
                String what = base.name + " " + f.name;
                // Zeroing this size would leave a Zip64 field for the compressed size alone, which
                // is outside what this comparison covers.
                if (!f.name.equals("w.cen9")) {
                    outcome(what + " zero", with(base.bytes, f, 0));
                }
                // All ones here is a negative offset of the central directory, which is refused
                // when the file is opened (fixture ZipRefused).
                if (!f.name.equals("end64.9")) {
                    outcome(what + " max", with(base.bytes, f, 0xff));
                }
                byte[] short1 = new byte[base.bytes.length - f.length];
                System.arraycopy(base.bytes, 0, short1, 0, f.at);
                System.arraycopy(base.bytes, f.at + f.length, short1, f.at,
                        short1.length - f.at);
                outcome(what + " cut out", short1);
            }
            for (int length = 0; length < base.bytes.length; length++) {
                outcome(base.name + " length " + length, Arrays.copyOf(base.bytes, length));
            }
        }
    }

    private static byte[] damage(byte[] bytes, Random random) {
        byte[] damaged = bytes.clone();
        for (int times = 1 + random.nextInt(4); times > 0 && damaged.length > 8; times--) {
            int at = random.nextInt(damaged.length - 4);
            switch (random.nextInt(8)) {
                case 0 -> damaged[at] ^= (byte) (1 << random.nextInt(8));
                case 1 -> damaged[at] = (byte) random.nextInt(256);
                case 2 -> Arrays.fill(damaged, at, at + 4, (byte) 0xff);
                case 3 -> Arrays.fill(damaged, at, at + 2, (byte) 0);
                case 4 -> damaged[at] += (byte) (random.nextBoolean() ? 1 : -1);
                case 5 -> {
                    int from = random.nextInt(damaged.length - 4);
                    System.arraycopy(damaged, from, damaged, at, 4);
                }
                case 6 -> {
                    byte[] shorter = new byte[damaged.length - 1 - random.nextInt(4)];
                    int kept = Math.min(at, shorter.length);
                    System.arraycopy(damaged, 0, shorter, 0, kept);
                    System.arraycopy(damaged, damaged.length - (shorter.length - kept), shorter,
                            kept, shorter.length - kept);
                    damaged = shorter;
                }
                default -> {
                    byte[] longer = new byte[damaged.length + 1 + random.nextInt(4)];
                    System.arraycopy(damaged, 0, longer, 0, at);
                    System.arraycopy(damaged, at, longer, longer.length - (damaged.length - at),
                            damaged.length - at);
                    damaged = longer;
                }
            }
        }
        return damaged;
    }

    public static void main(String[] args) throws IOException {
        scratch = File.createTempFile("zip", ".zip");
        scratch.deleteOnExit();
        if (args.length == 0) {
            everyField();
            return;
        }
        long seed = Long.parseLong(args[0]);
        long to = Long.parseLong(args[2]);
        Base[] bases = bases();
        for (long n = Long.parseLong(args[1]); n < to; n++) {
            var random = new Random(seed * 1_000_003 + n);
            Base base = bases[random.nextInt(bases.length)];
            outcome(base.name + " case " + n, damage(base.bytes, random));
        }
    }
}
