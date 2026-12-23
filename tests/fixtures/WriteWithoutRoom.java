import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * Writes more than its standard output has room for, which the test may have made non-blocking.
 * {@code MODE} picks the stream and who writes. {@code HOOK} set to {@code none} leaves the
 * shutdown hook unregistered.
 */
public class WriteWithoutRoom {
    public static void main(String[] args) throws Exception {
        String mode = System.getenv("MODE");
        if (!"none".equals(System.getenv("HOOK"))) {
            boolean writes = mode.equals("inHook") || mode.equals("signalled");
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                if (writes) {
                    write("file");
                }
                System.err.println("hook");
            }));
        }
        switch (mode) {
            case "file", "stream" -> write(mode);
            // The hook makes the write, in a shutdown that exit began.
            case "inHook" -> System.exit(5);
            // And in one that a signal began.
            case "signalled" -> {
                System.out.println("ready");
                Thread.sleep(600_000);
            }
            default -> throw new IllegalArgumentException(mode);
        }
    }

    static void write(String stream) {
        byte[] bytes = new byte[256 * 1024];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) ('a' + i % 23);
        }
        if (stream.equals("stream")) {
            System.out.write(bytes, 0, bytes.length);
            System.err.println("error " + System.out.checkError());
            return;
        }
        try {
            new FileOutputStream(FileDescriptor.out).write(bytes);
            System.err.println("wrote all");
        } catch (IOException e) {
            System.err.println("failed: " + e.getMessage());
        }
    }
}
