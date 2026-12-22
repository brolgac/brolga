import java.io.BufferedReader;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.IOError;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.Scanner;

/**
 * Reads its standard input, which the test may have made non-blocking, until it ends or fails.
 * {@code MODE} picks the reader and who reads. {@code HOOK} set to {@code none} leaves the
 * shutdown hook unregistered.
 */
public class NonBlockingRead {
    public static void main(String[] args) throws Exception {
        String mode = System.getenv("MODE");
        if (!"none".equals(System.getenv("HOOK"))) {
            boolean reads = mode.equals("inHook") || mode.equals("signalled");
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                if (reads) {
                    read("file");
                }
                System.err.println("hook");
            }));
        }
        switch (mode) {
            case "file", "stream", "reader", "scanner", "console" -> read(mode);
            // The hook makes the read, in a shutdown that exit began.
            case "inHook" -> System.exit(5);
            // And in one that a signal began.
            case "signalled" -> {
                System.out.println("ready");
                Thread.sleep(600_000);
            }
            default -> throw new IllegalArgumentException(mode);
        }
    }

    static void read(String reader) {
        System.err.println("reading");
        try {
            switch (reader) {
                case "file" -> bytes(new FileInputStream(FileDescriptor.in));
                case "stream" -> bytes(System.in);
                case "reader" -> {
                    var lines = new BufferedReader(new InputStreamReader(System.in));
                    for (String line; (line = lines.readLine()) != null; ) {
                        System.err.println("line " + line);
                    }
                }
                case "scanner" -> {
                    var scanner = new Scanner(System.in);
                    while (scanner.hasNextLine()) {
                        System.err.println("line " + scanner.nextLine());
                    }
                    IOException failure = scanner.ioException();
                    System.err.println("io " + (failure == null ? "none" : failure.getMessage()));
                }
                case "console" -> {
                    for (String line; (line = System.console().readLine()) != null; ) {
                        System.err.println("line " + line);
                    }
                }
                default -> throw new IllegalArgumentException(reader);
            }
            System.err.println("end");
        } catch (IOException e) {
            System.err.println("failed: " + e.getMessage());
        } catch (IOError e) {
            System.err.println("error: " + e.getCause().getMessage());
        }
    }

    static void bytes(InputStream in) throws IOException {
        byte[] buffer = new byte[64];
        for (int n; (n = in.read(buffer)) >= 0; ) {
            System.err.println("read " + new String(buffer, 0, n).replace("\n", "\\n"));
        }
    }
}
