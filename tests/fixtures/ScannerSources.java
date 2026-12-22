import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.ReadableByteChannel;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Scanner;

/** The File, Path and channel constructors: what they throw, in which order, and how they read. */
public class ScannerSources {
    interface Op {
        Object run() throws Exception;
    }

    static String dir;

    static void probe(String label, Op op) {
        String result;
        try {
            result = String.valueOf(op.run());
        } catch (Exception e) {
            result = e.getClass().getName() + ": " + e.getMessage();
        }
        System.out.println(label + " -> " + result.replace(dir, "DIR"));
    }

    /** As {@link #probe}, for a NullPointerException whose message is the JVM's own. */
    static void refused(String label, Op op) {
        try {
            System.out.println(label + " -> " + op.run());
        } catch (Exception e) {
            System.out.println(label + " -> " + e.getClass().getName());
        }
    }

    static final class Channel implements ReadableByteChannel {
        private final String[] pieces;
        private final boolean fail;
        private int next;
        private boolean open = true;

        Channel(boolean fail, String... pieces) {
            this.fail = fail;
            this.pieces = pieces;
        }

        @Override
        public int read(ByteBuffer dst) throws IOException {
            System.out.println("    read " + next + " room " + (dst.remaining() > 0));
            if (next == pieces.length) {
                if (fail) {
                    throw new IOException("boom");
                }
                return -1;
            }
            byte[] bytes = pieces[next++].getBytes(StandardCharsets.UTF_8);
            dst.put(bytes);
            return bytes.length;
        }

        @Override
        public boolean isOpen() {
            return open;
        }

        @Override
        public void close() throws IOException {
            System.out.println("    close");
            open = false;
        }
    }

    static String all(Scanner s) {
        StringBuilder b = new StringBuilder();
        while (s.hasNext()) {
            b.append('[').append(s.next()).append(']');
        }
        return b + " io=" + s.ioException();
    }

    public static void main(String[] args) throws Exception {
        Path folder = Files.createTempDirectory("scanner");
        dir = folder.toString();
        Path file = folder.resolve("data");
        Files.writeString(file, "h\u00e9 12\nsecond line\n");
        Path missing = folder.resolve("missing");
        File f = file.toFile();

        probe("file", () -> all(new Scanner(f)));
        probe("file name", () -> all(new Scanner(f, "ISO-8859-1")));
        probe("file charset", () -> all(new Scanner(f, StandardCharsets.UTF_8)));
        probe("path", () -> all(new Scanner(file)));
        probe("path name", () -> all(new Scanner(file, "US-ASCII")));
        probe("path charset", () -> all(new Scanner(file, StandardCharsets.UTF_8)));

        probe("file missing", () -> new Scanner(missing.toFile()));
        probe("file missing name", () -> new Scanner(missing.toFile(), "UTF-8"));
        probe("file missing charset", () -> new Scanner(missing.toFile(), StandardCharsets.UTF_8));
        probe("path missing", () -> new Scanner(missing));
        probe("path missing name", () -> new Scanner(missing, "UTF-8"));
        probe("path missing charset", () -> new Scanner(missing, StandardCharsets.UTF_8));

        probe("file bad name", () -> new Scanner(f, "nope"));
        probe("file illegal name", () -> new Scanner(f, "!!"));
        probe("path bad name", () -> new Scanner(file, "nope"));
        probe("path illegal name", () -> new Scanner(file, "!!"));
        probe("file missing bad name", () -> new Scanner(missing.toFile(), "nope"));
        probe("path missing bad name", () -> new Scanner(missing, "nope"));
        probe("stream bad name", () -> new Scanner(System.in, "nope"));
        probe("channel bad name", () -> new Scanner(new Channel(false), "nope"));

        refused("file null", () -> new Scanner((File) null));
        probe("file null name", () -> new Scanner((File) null, "UTF-8"));
        probe("file null charset", () -> new Scanner((File) null, StandardCharsets.UTF_8));
        probe("file name null", () -> new Scanner(f, (String) null));
        refused("file charset null", () -> new Scanner(f, (Charset) null));
        refused("path null", () -> new Scanner((Path) null));
        probe("path null name", () -> new Scanner((Path) null, "UTF-8"));
        refused("path null charset", () -> new Scanner((Path) null, StandardCharsets.UTF_8));
        probe("path name null", () -> new Scanner(file, (String) null));
        probe("path charset null", () -> new Scanner(file, (Charset) null));
        probe("path missing name null", () -> new Scanner(missing, (String) null));
        probe("file missing name null", () -> new Scanner(missing.toFile(), (String) null));
        probe("channel null", () -> new Scanner((ReadableByteChannel) null));
        probe("channel null name", () -> new Scanner((ReadableByteChannel) null, "UTF-8"));
        probe("channel null charset", () -> new Scanner((ReadableByteChannel) null, StandardCharsets.UTF_8));
        probe("channel name null", () -> new Scanner(new Channel(false), (String) null));
        probe("channel charset null", () -> new Scanner(new Channel(false), (Charset) null));

        probe("folder file", () -> {
            Scanner s = new Scanner(folder.toFile());
            return s.hasNext() + " " + s.ioException();
        });
        probe("folder path", () -> {
            Scanner s = new Scanner(folder);
            return s.hasNext() + " " + s.ioException();
        });

        probe("channel", () -> all(new Scanner(new Channel(false, "a b", " c\u00e9", " d"))));
        probe("channel name", () -> all(new Scanner(new Channel(false, "\u00e9 b"), "ISO-8859-1")));
        probe("channel charset", () -> all(new Scanner(new Channel(false, "\u00e9 b"), StandardCharsets.UTF_8)));
        probe("channel zero", () -> all(new Scanner(new Channel(false, "a", "", "", "b c"))));
        probe("channel fail", () -> all(new Scanner(new Channel(true, "a b"))));
        probe("channel close", () -> {
            Channel c = new Channel(false, "a b");
            Scanner s = new Scanner(c);
            String first = s.next();
            s.close();
            return first + " " + c.isOpen();
        });
        probe("channel line", () -> new Scanner(new Channel(false, "ab\n", "cd")).nextLine());
        probe("channel toString", () -> new Scanner(new Channel(false, "a")).toString().contains("position=0"));
        probe("file toString", () -> {
            Scanner s = new Scanner(f);
            s.next();
            return s.toString().replaceAll("]\\[group.*", "]");
        });
        probe("closed file", () -> {
            Scanner s = new Scanner(f);
            s.close();
            s.close();
            s.next();
            return "read";
        });

        Files.delete(file);
        Files.delete(folder);
    }
}
