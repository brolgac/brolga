import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.Arrays;

/**
 * Writes bytes that start with MARK, which {@code write_window.c} watches, while a shutdown hook
 * waits for them. {@code MODE} picks who writes and how the shutdown begins, and {@code TARGET}
 * the stream: standard output, or a file stream over it.
 */
public class WriteWindow {
    static volatile boolean hookStarted;
    static volatile boolean written;

    public static void main(String[] args) throws Exception {
        String mode = System.getenv("MODE");
        OutputStream out = "file".equals(System.getenv("TARGET"))
                ? new FileOutputStream("/dev/stdout")
                : System.out;
        // Written by the hook whenever it runs, so that the test can tell that it has.
        OutputStream runs = new FileOutputStream("/dev/null");
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            spin(runs);
            hookStarted = true;
            System.out.println("hook");
            // The process ends with its last hook, so the hook stays until the write is done.
            while (!written) {
                spin(runs);
                Thread.yield();
            }
            System.out.println("hook done");
        }));
        Runnable write = () -> write(out, "MARK\n".getBytes());
        Runnable writeAfterHook = () -> {
            while (!hookStarted) {
                Thread.yield();
            }
            write.run();
        };
        Runnable writeLargeAfterHook = () -> {
            while (!hookStarted) {
                Thread.yield();
            }
            write(out, large());
        };
        switch (mode) {
            // The first thread writes, and a signal finds it there.
            case "held" -> {
                System.out.println("ready");
                write.run();
            }
            // A signal begins the shutdown, and another thread writes only afterwards.
            case "later" -> {
                new Thread(writeAfterHook).start();
                System.out.println("ready");
            }
            case "exit" -> {
                new Thread(writeAfterHook).start();
                System.exit(0);
            }
            case "natural" -> {
                Thread writer = new Thread(writeAfterHook);
                writer.setDaemon(true);
                writer.start();
                return;
            }
            // A second hook writes.
            case "hookwriter" -> {
                Runtime.getRuntime().addShutdownHook(new Thread(writeAfterHook));
                System.out.println("ready");
            }
            // One write larger than a pipe takes at once, with no signal from the test.
            case "large" -> {
                write(out, large());
                return;
            }
            // And by another thread after a signal began the shutdown.
            case "largelater" -> {
                new Thread(writeLargeAfterHook).start();
                System.out.println("ready");
            }
            // The same write by a thread that stays, for a signal that finds it there.
            case "largeheld" -> {
                System.out.println("ready");
                write(out, large());
            }
            default -> throw new IllegalArgumentException(mode);
        }
        Thread.sleep(60_000);
    }

    static void spin(OutputStream runs) {
        try {
            runs.write("SPIN".getBytes());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static byte[] large() {
        byte[] bytes = new byte[3 * 4096];
        Arrays.fill(bytes, (byte) '.');
        System.arraycopy("MARK".getBytes(), 0, bytes, 0, 4);
        bytes[bytes.length - 1] = '\n';
        return bytes;
    }

    static void write(OutputStream out, byte[] bytes) {
        try {
            out.write(bytes);
            out.flush();
        } catch (IOException e) {
            System.out.println("failed: " + e.getMessage());
        }
        written = true;
    }
}
