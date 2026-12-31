import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * What a failed call of ZipOutputStream leaves behind: nothing of an entry whose name the charset
 * lacks, and no central directory once the output has failed. The expected output is in
 * ZipWriteRefused.expected.
 */
public class ZipWriteRefused extends ZipBytes {
    static final class Sink extends OutputStream {
        final ByteArrayOutputStream taken = new ByteArrayOutputStream();
        boolean failing;
        int taking;                     // writes still taken before the failing one
        int closes;

        @Override
        public void write(int b) throws IOException {
            write(new byte[] {(byte) b}, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            if (failing && taking-- == 0) {
                failing = false;
                throw new IOException("sink");
            }
            taken.write(b, off, len);
        }

        @Override
        public void close() {
            closes++;
        }
    }

    static ZipEntry entry(String name) {
        ZipEntry e = new ZipEntry(name);
        e.setTime(1_000_000_000_000L);
        return e;
    }

    public static void main(String[] args) throws Exception {
        unencodableName();
        unencodableComment();
        failedDirectory();
        for (String place : new String[] {"header", "stored data", "data in write",
            "data in closeEntry", "descriptor", "directory", "end record"}) {
            failedAt(place);
        }
        afterFinish();
        storedAfterDeflated();
        inputLeftOver();
    }

    /** Closing an entry ends when the deflater holds input that it will never take. */
    static void inputLeftOver() throws Exception {
        class Leaving extends ZipOutputStream {
            Leaving(OutputStream out) {
                super(out);
            }

            void leaveInput() {
                def.finish();
                def.deflate(new byte[1]);
                def.setInput(new byte[] {1, 2, 3});
            }
        }
        var sink = new Sink();
        var zip = new Leaving(sink);
        zip.putNextEntry(entry("a"));
        zip.write("hello".getBytes());
        zip.leaveInput();
        step("left over: closeEntry", sink, zip::closeEntry);
    }

    /**
     * An entry that turns stored after compressed data has gone out: the next entry starts with a
     * fresh deflater, and the directory counts every byte.
     */
    static void storedAfterDeflated() throws Exception {
        var sink = new Sink();
        var zip = new ZipOutputStream(sink);
        ZipEntry first = entry("a");
        byte[] data = noise();
        zip.putNextEntry(first);
        zip.write(data);
        var crc = new CRC32();
        crc.update(data);
        first.setMethod(ZipEntry.STORED);
        first.setSize(0);
        first.setCompressedSize(0);
        first.setCrc(crc.getValue());
        say("switched: closeEntry", () -> { zip.closeEntry(); return "ok"; });
        int secondOffset = sink.taken.size();
        zip.putNextEntry(entry("b"));
        zip.write("hello".getBytes());
        say("switched: close", () -> { zip.close(); return "ok"; });
        byte[] archive = sink.taken.toByteArray();
        int directory = (int) little(archive, archive.length - 6);
        int secondCentral = directory + 47;
        if (little(archive, secondOffset) != 0x04034b50L
                || little(archive, secondCentral) != 0x02014b50L
                || little(archive, secondCentral + 42) != secondOffset) {
            throw new AssertionError("directory does not locate the next entry");
        }
        try (var read = new ZipFile(file(sink.taken.toByteArray()))) {
            say("switched: next entry", () -> new String(
                    read.getInputStream(read.getEntry("b")).readAllBytes()));
        }
    }

    static long little(byte[] bytes, int at) {
        long value = 0;
        for (int i = 0; i < 4; i++) value |= (bytes[at + i] & 255L) << (8 * i);
        return value;
    }

    /** Data that does not compress, so that a write of it reaches the output. */
    static byte[] noise() {
        byte[] data = new byte[100_000];
        int state = 1;
        for (int i = 0; i < data.length; i++) {
            state = state * 1103515245 + 12345;
            data[i] = (byte) (state >>> 24);
        }
        return data;
    }

    interface Step {
        void run() throws IOException;
    }

    static void step(String what, Sink sink, Step step) {
        say(what, () -> {
            step.run();
            return "ok " + sink.taken.size();
        });
        say("  size", sink.taken::size);
    }

    /**
     * The output fails once, at one place; then the program carries on as far as it can. No end
     * record may follow.
     */
    static void failedAt(String place) throws Exception {
        var sink = new Sink();
        var zip = new ZipOutputStream(sink);
        ZipEntry first = entry("a");
        if (place.equals("stored data")) {
            first.setMethod(ZipEntry.STORED);
            first.setSize(5);
            first.setCrc(0x3610a686L);
        }
        sink.failing = place.equals("header");
        step(place + ": put", sink, () -> zip.putNextEntry(first));
        sink.failing = place.equals("stored data") || place.equals("data in write");
        byte[] data = place.equals("data in write") ? noise() : "hello".getBytes();
        step(place + ": write", sink, () -> zip.write(data));
        sink.failing = place.equals("data in closeEntry") || place.equals("descriptor");
        sink.taking = place.equals("descriptor") ? 1 : 0;
        step(place + ": closeEntry", sink, zip::closeEntry);
        sink.failing = place.equals("directory") || place.equals("end record");
        sink.taking = place.equals("end record") ? 1 : 0;
        step(place + ": finish", sink, zip::finish);
        step(place + ": finish again", sink, zip::finish);
        step(place + ": put another", sink, () -> zip.putNextEntry(entry("b")));
        step(place + ": finish after it", sink, zip::finish);
        step(place + ": close", sink, zip::close);
        say(place + ": closes", () -> sink.closes);
        step(place + ": close again", sink, zip::close);
    }

    /** An archive that was finished stays finished when the output fails afterwards. */
    static void afterFinish() throws Exception {
        var sink = new Sink();
        var zip = new ZipOutputStream(sink);
        zip.putNextEntry(entry("a"));
        step("finished: finish", sink, zip::finish);
        sink.failing = true;
        step("finished: put", sink, () -> zip.putNextEntry(entry("b")));
        step("finished: finish again", sink, zip::finish);
        step("finished: close", sink, zip::close);
    }

    static void unencodableName() throws Exception {
        var sink = new Sink();
        var zip = new ZipOutputStream(sink, StandardCharsets.US_ASCII);
        say("put a name the charset lacks", () -> {
            zip.putNextEntry(entry("\u20ac"));
            return "ok";
        });
        say("written", sink.taken::size);
        say("write", () -> {
            zip.write(1);
            return "ok";
        });
        say("the same again", () -> {
            zip.putNextEntry(entry("\u20ac"));
            return "ok";
        });
        say("another, and close", () -> {
            zip.putNextEntry(entry("b"));
            zip.close();
            return sink.taken.size();
        });
    }

    static void unencodableComment() throws Exception {
        var sink = new Sink();
        var zip = new ZipOutputStream(sink, StandardCharsets.US_ASCII);
        ZipEntry second = entry("b");
        second.setComment("\u20ac");
        zip.putNextEntry(entry("a"));
        zip.putNextEntry(second);
        zip.closeEntry();
        for (int i = 0; i < 2; i++) {
            say("finish with a comment the charset lacks", () -> {
                zip.finish();
                return "ok";
            });
            say("written", sink.taken::size);
        }
        say("finish with another comment", () -> {
            second.setComment("fine");
            zip.finish();
            return sink.taken.size();
        });
    }

    static void failedDirectory() throws Exception {
        var sink = new Sink();
        var zip = new ZipOutputStream(sink);
        zip.putNextEntry(entry("a"));
        zip.closeEntry();
        sink.failing = true;
        for (int i = 0; i < 2; i++) {
            say("finish", () -> {
                zip.finish();
                return "ok";
            });
            say("written", sink.taken::size);
        }
        say("close", () -> {
            zip.close();
            return "ok";
        });
        say("written and closes", () -> sink.taken.size() + " " + sink.closes);
        say("close again", () -> {
            zip.close();
            return "ok";
        });
    }
}
