import java.io.IOException;

/**
 * A program that cannot register a shutdown hook, so it is compiled with no polls, and a signal
 * ends it from the handler. `MODE` picks what it is doing then.
 */
public class SignalsUnhooked {
    static long work;
    static boolean forever = true;

    public static void main(String[] args) throws IOException {
        String mode = System.getenv("MODE");
        System.out.println("ready");
        System.out.flush();
        switch (mode) {
            case "loop" -> {
                while (forever) {
                    work++;
                }
            }
            case "reading" -> System.out.println("read " + System.in.read());
            case "halt" -> Runtime.getRuntime().halt(12);
            default -> throw new AssertionError("unknown mode");
        }
    }
}
