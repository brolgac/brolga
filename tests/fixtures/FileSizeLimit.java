import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.List;

/**
 * Writes past a file size limit of 65536 bytes, which the test sets, as {@code MODE} says.
 * {@code DIR} names a folder to write in and {@code OUT} the file that is standard output.
 * {@code HOOK} asks for a shutdown hook, with which the runtime writes another way.
 */
public class FileSizeLimit {
    private static final int LIMIT = 65536;
    private static final byte[] LARGE = new byte[200_000];

    interface Action {
        void run() throws IOException;
    }

    private static void report(String what, Action action) {
        try {
            action.run();
            System.out.println(what + ": done");
        } catch (IOException e) {
            System.out.println(what + ": " + e);
            for (Throwable s : e.getSuppressed()) {
                System.out.println("  suppressed " + s);
            }
        } finally {
            System.out.println(what + ": finally");
        }
    }

    private static void size(Path file) throws IOException {
        System.out.println("  size " + Files.size(file));
    }

    private static void fileStreams(Path dir) throws IOException {
        Path path = dir.resolve("stream");
        FileOutputStream file = new FileOutputStream(path.toFile());
        report("FileOutputStream up to the limit", () -> file.write(new byte[LIMIT]));
        report("FileOutputStream byte", () -> file.write(1));
        report("FileOutputStream array", () -> file.write(new byte[] {1, 2, 3}));
        report("FileOutputStream empty", () -> file.write(new byte[0]));
        report("FileOutputStream close", file::close);
        size(path);
        report("FileOutputStream append", () -> {
            try (FileOutputStream more = new FileOutputStream(path.toFile(), true)) {
                more.write(1);
            }
        });
        // The part that fits is written.
        Path large = dir.resolve("large");
        report("FileOutputStream large", () -> {
            try (FileOutputStream out = new FileOutputStream(large.toFile())) {
                out.write(LARGE);
            }
        });
        size(large);
        report("BufferedOutputStream", () -> {
            try (OutputStream out = new BufferedOutputStream(
                    new FileOutputStream(dir.resolve("buffered").toFile()))) {
                for (int i = 0; i < LARGE.length; i++) {
                    out.write(i);
                }
            }
        });
        report("FileWriter", () -> {
            try (FileWriter out = new FileWriter(dir.resolve("text").toFile())) {
                out.write("x".repeat(LARGE.length));
            }
        });
        PrintStream print = new PrintStream(new FileOutputStream(dir.resolve("print").toFile()));
        print.print("x".repeat(LARGE.length));
        System.out.println("PrintStream " + print.checkError());
        print.close();
    }

    private static void randomAccess(Path dir) throws IOException {
        Path path = dir.resolve("random");
        try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "rw")) {
            report("RandomAccessFile large", () -> file.write(LARGE));
            System.out.println("  at " + file.getFilePointer());
            report("RandomAccessFile byte", () -> file.write(1));
            report("RandomAccessFile writeLong", () -> file.writeLong(1));
            report("RandomAccessFile write below the limit", () -> {
                file.seek(10);
                file.write(7);
            });
            report("RandomAccessFile write far past it", () -> {
                file.seek(1_000_000);
                file.write(7);
            });
            report("RandomAccessFile setLength past it", () -> file.setLength(LIMIT + 1));
            System.out.println("  at " + file.getFilePointer());
            size(path);
            report("RandomAccessFile setLength below it", () -> file.setLength(100));
            report("RandomAccessFile setLength to it", () -> file.setLength(LIMIT));
            size(path);
        }
    }

    private static void files(Path dir) throws IOException {
        Path written = dir.resolve("written");
        report("Files.write", () -> Files.write(written, LARGE));
        size(written);
        report("Files.write append",
                () -> Files.write(written, new byte[] {1}, StandardOpenOption.APPEND));
        Path text = dir.resolve("string");
        report("Files.writeString", () -> Files.writeString(text, "x".repeat(LARGE.length)));
        size(text);
        report("Files.write lines",
                () -> Files.write(dir.resolve("lines"), List.of("x".repeat(LARGE.length))));
        report("Files.newOutputStream", () -> {
            try (OutputStream out = Files.newOutputStream(dir.resolve("channel"))) {
                out.write(LARGE);
            }
        });
        Path streamed = dir.resolve("streamed");
        report("Files.copy from a stream",
                () -> Files.copy(new ByteArrayInputStream(LARGE), streamed));
        size(streamed);

        Path source = Path.of(System.getenv("SOURCE"));
        Path copy = dir.resolve("copy");
        try {
            Files.copy(source, copy);
            System.out.println("Files.copy: done");
        } catch (IOException e) {
            // Whether the message names the files depends on how the JVM moved the bytes.
            System.out.println("Files.copy: " + e.getMessage().endsWith("File too large")
                    + ", left " + Files.exists(copy));
        }
    }

    /** Standard output is a file that reaches its limit, and the program works on to its end. */
    private static int work() {
        char[] line = new char[99];
        Arrays.fill(line, 'x');
        int lines = 0;
        for (; lines < 2000; lines++) {
            System.out.println(line);
        }
        return lines;
    }

    public static void main(String[] args) throws IOException {
        String mode = System.getenv("MODE");
        if (System.getenv("HOOK") != null) {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                System.out.println("hook");
                System.err.println("hook, error " + System.out.checkError());
                // Only a hook gives this status, and it shows even when both streams are full.
                if (mode.equals("uncaughtBoth")) {
                    Runtime.getRuntime().halt(42);
                }
            }));
        }
        switch (mode) {
            case "files" -> {
                Path dir = Files.createTempDirectory(Path.of(System.getenv("DIR")), "run");
                fileStreams(dir);
                randomAccess(dir);
                files(dir);
            }
            case "stdout" -> {
                System.err.println("at first " + System.out.checkError());
                try {
                    System.err.println("worked " + work());
                } finally {
                    System.err.println("finally " + System.out.checkError());
                    System.err.println("size " + Files.size(Path.of(System.getenv("OUT"))));
                }
            }
            case "stdoutExit" -> {
                work();
                System.exit(3);
            }
            case "uncaught", "uncaughtBoth" -> {
                work();
                throw new IllegalStateException("after the limit");
            }
            default -> throw new AssertionError(mode);
        }
    }
}
