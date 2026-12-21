import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Threads print lines through a PrintStream, a PrintWriter and a BufferedWriter whose target
 * yields after every byte or char it takes. Each stream holds its lock for a whole print, so every
 * line arrives whole. Which thread prints first is not specified, so the lines are printed sorted.
 */
public class PrintWhole {
    /** Collects bytes, yielding after each one. */
    static final class SlowOut extends OutputStream {
        final ByteArrayOutputStream got = new ByteArrayOutputStream();

        @Override
        public void write(int b) {
            got.write(b);
            Thread.yield();
        }

        @Override
        public void write(byte[] b, int off, int len) {
            for (int i = 0; i < len; i++) {
                write(b[off + i]);
            }
        }
    }

    /** Collects chars, yielding after each one. */
    static final class SlowWriter extends Writer {
        final StringBuilder got = new StringBuilder();

        @Override
        public void write(char[] c, int off, int len) {
            for (int i = 0; i < len; i++) {
                got.append(c[off + i]);
                Thread.yield();
            }
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    }

    interface Printer {
        void print(int thread, int line) throws IOException;
    }

    static void run(String name, Printer printer, Runnable finish, Object collected) throws InterruptedException {
        List<Thread> threads = new ArrayList<>();
        for (int t = 0; t < 3; t++) {
            int id = t;
            threads.add(Thread.ofVirtual().start(() -> {
                for (int line = 0; line < 4; line++) {
                    try {
                        printer.print(id, line);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                }
            }));
        }
        for (Thread t : threads) {
            t.join();
        }
        finish.run();
        String text = collected instanceof SlowOut out ? out.got.toString(StandardCharsets.UTF_8) : collected.toString();
        List<String> lines = new ArrayList<>(Arrays.asList(text.split("\n")));
        Collections.sort(lines);
        System.out.println(name + ": " + lines.size() + " lines");
        for (String line : lines) {
            System.out.println("  " + line);
        }
    }

    static String text(int thread, int line) {
        return ("t" + thread + "-" + line + " ").repeat(3).trim();
    }

    static void all() throws InterruptedException {
        SlowOut out1 = new SlowOut();
        PrintStream ps = new PrintStream(out1, false, StandardCharsets.UTF_8);
        run("PrintStream.println(String)", (t, l) -> ps.println(text(t, l)), ps::flush, out1);

        SlowOut out2 = new SlowOut();
        PrintStream ps2 = new PrintStream(out2, false, StandardCharsets.UTF_8);
        run("PrintStream.printf", (t, l) -> ps2.printf("%s%n", text(t, l)), ps2::flush, out2);

        SlowOut out3 = new SlowOut();
        PrintStream ps3 = new PrintStream(out3, false, StandardCharsets.UTF_8);
        run("PrintStream.println(Object)", (t, l) -> ps3.println(new StringBuilder(text(t, l))), ps3::flush, out3);

        SlowWriter w1 = new SlowWriter();
        PrintWriter pw = new PrintWriter(w1);
        run("PrintWriter.println(String)", (t, l) -> pw.println(text(t, l)), pw::flush, w1.got);

        SlowWriter w2 = new SlowWriter();
        PrintWriter pw2 = new PrintWriter(w2);
        run("PrintWriter.format", (t, l) -> pw2.format("%s%n", text(t, l)), pw2::flush, w2.got);

        SlowWriter w3 = new SlowWriter();
        BufferedWriter bw = new BufferedWriter(w3, 4);
        run("BufferedWriter.write(String)", (t, l) -> bw.write(text(t, l) + "\n"), () -> {
            try {
                bw.flush();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }, w3.got);
    }

    public static void main(String[] args) throws Exception {
        Thread.ofVirtual().start(() -> {
            try {
                all();
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }).join();
    }
}
