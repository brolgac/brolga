import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;

/**
 * A program that starts no thread waits in {@code readLine} with half a line read when SIGTERM
 * arrives, and its shutdown hook reads a line from the same reader. The reader locks itself for
 * each read, so the hook waits for {@code main} to finish its line, then reads the next, and
 * never sees the half line. The hook prints "hook starts" on standard error first, which no lock
 * holds. It prints its line after {@code main} has printed, because the process ends with the
 * hook.
 */
public class HookSharedReader {
    static volatile boolean mainPrinted;

    public static void main(String[] args) throws IOException {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            System.err.println("hook starts");
            try {
                String line = in.readLine();
                while (!mainPrinted) {
                    Thread.sleep(1);
                }
                System.out.println("hook " + line);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            } catch (InterruptedException e) {
                throw new AssertionError("nothing interrupts the hook", e);
            }
        }));
        System.out.println("ready");
        System.out.flush();
        System.out.println("main " + in.readLine());
        mainPrinted = true;
    }
}
