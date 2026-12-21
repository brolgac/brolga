/**
 * {@code BenchLibrary}'s loops run inside a started thread, so the program's threads take turns
 * and its library locks are real. Same arguments and checksum.
 */
public class BenchLibraryThreads {
    public static void main(String[] args) throws InterruptedException {
        long[] result = new long[1];
        Thread t = Thread.ofVirtual().start(() -> result[0] = BenchLibrary.run(args[0], Integer.parseInt(args[1])));
        t.join();
        System.out.println(result[0]);
    }
}
