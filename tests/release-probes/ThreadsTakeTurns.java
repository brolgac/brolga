// Whether a second thread runs while main computes.
public class ThreadsTakeTurns {
    static volatile boolean otherRan;

    public static void main(String[] args) throws Exception {
        Thread other = new Thread(() -> otherRan = true);
        other.start();
        long end = System.nanoTime() + 2_000_000_000L;
        while (!otherRan && System.nanoTime() < end) {
        }
        System.out.println("the other thread ran while main computed: " + otherRan);
        other.join();
    }
}
