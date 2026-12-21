/**
 * A started thread that has not run yet survives collections with no reference to it but the
 * scheduler's slot. Once a thread runs, its own stack holds it too, so main collects and refills
 * the heap before the thread's first turn. Nothing keeps what {@code start} returns, and the
 * thread's name and the array its body reads exist only through the thread.
 */
public class ThreadSlotRoot {
    static volatile boolean done;

    static void startUnheld(int n) {
        String name = "slot-" + n;
        int[] value = {n * 6};
        Thread.ofVirtual().name(name).start(() -> {
            System.out.println(Thread.currentThread().getName() + " " + value[0]);
            done = true;
        });
    }

    public static void main(String[] args) {
        startUnheld(7);
        System.gc();
        int[][] filler = new int[300][];
        for (int i = 0; i < filler.length; i++) {
            filler[i] = new int[256];
        }
        System.gc();
        while (!done) {
            Tasks.yieldNow();
        }
    }
}
