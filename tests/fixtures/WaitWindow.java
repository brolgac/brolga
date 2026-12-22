import java.io.IOException;
import java.util.Arrays;

/**
 * Waits where {@code wait_window.c} raises a signal, with a shutdown hook to run. {@code MODE}
 * picks the wait. A wait that ends is followed by {@code exit(7)}, which gives the status of the
 * run when the signal before it was lost.
 */
public class WaitWindow {
    public static void main(String[] args) throws Exception {
        String mode = System.getenv("MODE");
        // A flood leaves no room on standard output for the hook.
        var hook = "flood".equals(mode) ? System.err : System.out;
        Runtime.getRuntime().addShutdownHook(new Thread(() -> hook.println("hook")));
        if (!"flood".equals(mode)) {
            System.out.println("ready");
            System.out.flush();
        }
        switch (mode) {
            case "read" -> System.in.read();
            case "sleep" -> Thread.sleep(Long.parseLong(System.getenv("SLEEP")));
            // Every thread waits for good.
            case "idle" -> Thread.currentThread().join();
            // Writes until there is no room. The line "ready" leads a whole block, so that reading
            // it frees no room in a pipe.
            case "flood" -> {
                byte[] block = new byte[4096];
                Arrays.fill(block, (byte) '.');
                System.arraycopy("ready\n".getBytes(), 0, block, 0, 6);
                System.out.write(block);
                System.out.flush();
                System.arraycopy("MARK\n\n".getBytes(), 0, block, 0, 6);
                for (;;) {
                    System.out.write(block);
                    System.out.flush();
                }
            }
            case "closed" -> {
                try {
                    System.out.println("read " + System.in.read());
                } catch (IOException e) {
                    System.out.println("failed: " + e.getMessage());
                }
                return;
            }
            default -> throw new IllegalArgumentException(mode);
        }
        System.exit(7);
    }
}
