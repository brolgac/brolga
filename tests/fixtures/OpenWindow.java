import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;

/** Registers a shutdown hook, then opens the file that {@code OPEN_WINDOW_PATH} names. */
public class OpenWindow {
    public static void main(String[] args) throws IOException {
        String path = System.getenv("OPEN_WINDOW_PATH");
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            System.out.println("hook ran");
            // The shim records this open, which orders what came before the hooks.
            try {
                new FileInputStream(path + ".after").close();
            } catch (IOException e) {
                // Most cases make no such file.
            }
        }));
        System.out.println("ready");
        try (FileInputStream in = new FileInputStream(path)) {
            System.out.println("read " + in.read());
        } catch (FileNotFoundException e) {
            System.out.println("not found: " + e.getMessage());
        }
    }
}
