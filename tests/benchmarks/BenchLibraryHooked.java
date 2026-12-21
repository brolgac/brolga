/**
 * {@code BenchLibrary}'s loops in a program that registers a shutdown hook that does nothing and
 * starts no thread. Such a program runs as tasks, so its library locks are real and its loops
 * poll for signals. Same arguments and checksum.
 */
public class BenchLibraryHooked {
    public static void main(String[] args) {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {}));
        System.out.println(BenchLibrary.run(args[0], Integer.parseInt(args[1])));
    }
}
