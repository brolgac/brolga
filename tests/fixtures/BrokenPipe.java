import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;

/**
 * Writes to pipes, FIFOs and sockets that have no reader, as {@code MODE} says. {@code FIFO} names
 * a FIFO, and {@code HOOK} asks for a shutdown hook, with which the runtime writes another way.
 */
public class BrokenPipe {
    private static final String FIFO = System.getenv("FIFO");
    private static final BufferedReader INPUT =
            new BufferedReader(new InputStreamReader(System.in));

    interface Action {
        void run() throws IOException;
    }

    interface Opener<T> {
        T open() throws IOException;
    }

    /** Runs {@code action} and prints what came of it. */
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

    /** Opens a writer of the FIFO that has lost its only reader. */
    private static <T> T readerless(Opener<T> opener) throws IOException {
        // It holds both ends, so neither open waits.
        try (RandomAccessFile both = new RandomAccessFile(FIFO, "rw")) {
            return opener.open();
        }
    }

    private static void fileStreams() throws IOException {
        byte[] large = new byte[200_000];
        FileOutputStream file = readerless(() -> new FileOutputStream(FIFO));
        report("FileOutputStream byte", () -> file.write(1));
        report("FileOutputStream again", () -> file.write(2));
        report("FileOutputStream array", () -> file.write(new byte[] {1, 2, 3}));
        report("FileOutputStream large", () -> file.write(large));
        report("FileOutputStream empty", () -> file.write(new byte[0]));
        report("FileOutputStream flush", file::flush);
        report("FileOutputStream close", file::close);
        report("FileOutputStream closed", () -> file.write(1));

        OutputStream channel = readerless(
                () -> Files.newOutputStream(Path.of(FIFO), StandardOpenOption.WRITE));
        report("Files stream byte", () -> channel.write(1));
        report("Files stream array", () -> channel.write(new byte[] {1, 2, 3}));
        report("Files stream large", () -> channel.write(large));
        report("Files stream close", channel::close);

        BufferedOutputStream buffered = new BufferedOutputStream(
                readerless(() -> new FileOutputStream(FIFO)), 8);
        report("buffered small", () -> buffered.write(new byte[] {1, 2, 3}));
        report("buffered flush", buffered::flush);
        report("buffered past its size", () -> buffered.write(new byte[7]));
        report("buffered close", buffered::close);
        report("buffered second close", buffered::close);

        report("try-with-resources", () -> {
            try (OutputStream out = readerless(
                    () -> new BufferedOutputStream(new FileOutputStream(FIFO)))) {
                out.write(1);
                out.flush();
            }
        });
        report("Files.copy", () -> {
            Path source = Path.of(FIFO + ".source");
            Files.write(source, large);
            try (OutputStream out = readerless(() -> new FileOutputStream(FIFO))) {
                Files.copy(source, out);
            }
        });
    }

    private static void textStreams() throws IOException {
        FileWriter writer = readerless(() -> new FileWriter(FIFO));
        report("FileWriter write", () -> writer.write("text"));
        report("FileWriter flush", writer::flush);
        report("FileWriter close", writer::close);

        BufferedWriter lines = readerless(
                () -> Files.newBufferedWriter(Path.of(FIFO), StandardOpenOption.WRITE));
        report("BufferedWriter write", () -> lines.write("text"));
        report("BufferedWriter flush", lines::flush);
        report("BufferedWriter close", lines::close);

        PrintStream print = new PrintStream(readerless(() -> new FileOutputStream(FIFO)), true);
        System.out.println("PrintStream at first " + print.checkError());
        print.println("text");
        System.out.println("PrintStream after println " + print.checkError());
        print.println("more");
        print.close();
        System.out.println("PrintStream closed " + print.checkError());

        PrintWriter text = new PrintWriter(readerless(() -> new FileWriter(FIFO)));
        text.println("text");
        System.out.println("PrintWriter after println " + text.checkError());
        text.close();
    }

    /** A stream whose FIFO gets a new reader works again, and sends what it still holds. */
    private static void newReader() throws IOException {
        BufferedOutputStream out = new BufferedOutputStream(
                readerless(() -> new FileOutputStream(FIFO)));
        PrintStream print = new PrintStream(out, true);
        print.println("lost or held");
        System.out.println("error " + print.checkError());
        try (RandomAccessFile reader = new RandomAccessFile(FIFO, "rw")) {
            print.println("after");
            print.write('!');
            print.flush();
            byte[] bytes = new byte[64];
            int count = reader.read(bytes);
            System.out.println("read " + Arrays.toString(Arrays.copyOf(bytes, count)));
            System.out.println("error " + print.checkError());
        }
    }

    /** Waits for the test to close the pipe's reader. */
    private static void awaitClosed() throws IOException {
        System.out.println("ready");
        if (!"closed".equals(INPUT.readLine())) {
            throw new AssertionError("the test says when it has closed the pipe");
        }
    }

    private static int work() {
        int sum = 0;
        for (int i = 0; i < 1000; i++) {
            System.out.println("line " + i);
            sum += i;
        }
        return sum;
    }

    public static void main(String[] args) throws IOException {
        String mode = System.getenv("MODE");
        if (System.getenv("HOOK") != null) {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                System.out.println("hook");
                System.err.println("hook, error " + System.out.checkError());
                // Only a hook gives this status, and it shows even when both streams are closed.
                if (mode.startsWith("both")) {
                    Runtime.getRuntime().halt(42);
                }
            }));
        }
        switch (mode) {
            case "files" -> fileStreams();
            case "text" -> textStreams();
            case "newReader" -> newReader();
            // Standard output loses its reader, and the program works on to its end.
            case "stdout" -> {
                System.err.println("at first " + System.out.checkError());
                awaitClosed();
                try {
                    System.err.println("worked " + work());
                } finally {
                    System.err.println("finally " + System.out.checkError());
                }
            }
            case "stdoutExit" -> {
                awaitClosed();
                work();
                System.exit(3);
            }
            case "stdoutUncaught" -> {
                awaitClosed();
                work();
                throw new IllegalStateException("after the pipe closed");
            }
            // Standard error has lost its reader too.
            case "both" -> {
                awaitClosed();
                work();
                System.err.println("lost");
            }
            case "bothUncaught" -> {
                awaitClosed();
                throw new IllegalStateException("lost");
            }
            // The reader leaves while a write waits for room.
            case "leaving" -> {
                byte[] large = new byte[1_000_000];
                System.out.println("ready");
                System.out.write(large, 0, large.length);
                System.err.println("error " + System.out.checkError());
            }
            case "leavingFile" ->
                report("Files.write", () -> Files.write(Path.of(FIFO), new byte[1_000_000]));
            case "leavingString" ->
                report("Files.writeString",
                        () -> Files.writeString(Path.of(FIFO), "x".repeat(1_000_000)));
            // A handled signal gets its default action back in a program this one would start, and
            // an ignored one stays ignored there.
            case "disposition" -> {
                for (String line : Files.readAllLines(Path.of("/proc/self/status"))) {
                    if (line.startsWith("SigIgn:") || line.startsWith("SigCgt:")) {
                        long signals = Long.parseUnsignedLong(line.substring(7).trim(), 16);
                        System.out.println(line.substring(0, 7) + " SIGPIPE " + (signals >>> 12 & 1)
                                + " SIGXFSZ " + (signals >>> 24 & 1));
                    }
                }
            }
            // SIGPIPE and SIGXFSZ from another process change nothing, whatever the program does.
            case "signalledAtRead" -> {
                System.out.println("ready");
                System.out.println("read " + INPUT.readLine());
            }
            case "signalledAtSleep" -> {
                System.out.println("ready");
                long start = System.nanoTime();
                try {
                    Thread.sleep(700);
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
                System.out.println("slept " + (System.nanoTime() - start >= 700_000_000L));
            }
            case "signalledAtLoop" -> {
                System.out.println("ready");
                long start = System.nanoTime();
                long steps = 0;
                while (System.nanoTime() - start < 700_000_000L) {
                    steps++;
                }
                System.out.println("looped " + (steps > 0));
            }
            case "signalledAtWrite" -> {
                byte[] large = new byte[1_000_000];
                Arrays.fill(large, (byte) 'x');
                System.out.println("ready");
                System.out.write(large, 0, large.length);
                System.out.println();
                System.out.println("error " + System.out.checkError());
            }
            default -> throw new AssertionError(mode);
        }
    }
}
