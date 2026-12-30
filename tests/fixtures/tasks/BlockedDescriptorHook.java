import java.io.IOException;
import java.util.Arrays;

/**
 * {@code BlockedDescriptor} for a program with a shutdown hook, in which a waiting read or write
 * holds every thread until a shutdown begins.
 */
public class BlockedDescriptorHook {
    private static volatile boolean done;

    private static void say(String text) {
        System.err.println(text);
    }

    public static void main(String[] args) throws IOException {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> say("hook")));
        Thread ticker = new Thread(() -> {
            while (!done) {
                System.err.println("tick");
                try {
                    Thread.sleep(5);
                } catch (InterruptedException e) {
                    return;
                }
            }
        });
        ticker.setDaemon(true);
        ticker.start();
        say("waiting");
        byte[] bytes = new byte[64];
        byte[] letters = new byte[1 << 20];
        Arrays.fill(letters, (byte) 'x');
        switch (args[0]) {
            case "holds" -> {
                int n = System.in.read(bytes);
                say("read " + new String(bytes, 0, n));
                System.out.write(letters);
                System.out.flush();
                say("wrote " + System.out.checkError());
            }
            case "read" -> System.in.read(bytes);
            case "write" -> {
                System.out.write(letters);
                System.out.flush();
                say("wrote");
            }
            default -> throw new IllegalArgumentException(args[0]);
        }
        done = true;
    }
}
