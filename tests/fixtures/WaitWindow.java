import java.io.IOException;
import java.util.Arrays;

/**
 * Waits where {@code wait_window.c} raises a signal, with a shutdown hook to run. {@code MODE}
 * picks the wait. A wait that ends is one that the signal reached as it ended. If the wait did not
 * begin the shutdown, the program then says so and halts with status 3.
 */
public class WaitWindow {
    public static void main(String[] args) throws Exception {
        String mode = System.getenv("MODE");
        // A flood leaves no room on standard output for the hook.
        var hook = "flood".equals(mode) ? System.err : System.out;
        var registered = new Thread(() -> hook.println("hook"));
        Runtime.getRuntime().addShutdownHook(registered);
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
        // One turn for other threads starts the hook of a shutdown that has begun. Neither this
        // nor the thread's state looks for a signal, so a signal the wait missed stays unseen.
        Thread.yield();
        if (registered.getState() == Thread.State.NEW) {
            // The halt acts on a signal that is still pending, so its status alone shows nothing.
            System.err.println("missed");
            Runtime.getRuntime().halt(3);
        }
        System.exit(7);
    }
}
