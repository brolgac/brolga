/**
 * Starts more tasks than the stack pool keeps, at several depths, with collections between them.
 * Each task ends in a synchronized method and a block that yields while it holds the lock, so the
 * other tasks contend for it. {@code main} throws when a task did not end, and returns while one
 * task waits holding a lock and five more are still ready. It prints nothing, so a test can run
 * it in the test process.
 */
public class TaskJit {
    static int ended;
    static int[][] held = new int[40][];
    static final Object lock = new Object();

    public static void main(String[] args) {
        for (int i = 0; i < 40; i++) {
            int n = i;
            Tasks.start(() -> work(n));
        }
        while (Tasks.live() > 0) {
            Tasks.yieldNow();
        }
        if (ended != 40) {
            throw new IllegalStateException("ended " + ended);
        }
        Tasks.start(() -> {
            synchronized (lock) {
                Tasks.yieldNow();
                ended++;
            }
        });
        Tasks.yieldNow();
        for (int i = 0; i < 5; i++) {
            int n = i;
            Tasks.start(() -> work(n));
        }
    }

    static void work(int n) {
        down(n * 25, n);
        end();
    }

    static synchronized void end() {
        synchronized (lock) {
            Tasks.yieldNow();
            ended++;
        }
    }

    static void down(int frames, int n) {
        int[] mine = new int[8];
        mine[7] = frames;
        if (frames > 0) {
            down(frames - 1, n);
        } else {
            held[n] = new int[64];
            Tasks.yieldNow();
            if (n % 8 == 0) {
                System.gc();
            }
            Tasks.yieldNow();
        }
        if (mine[7] != frames) {
            throw new IllegalStateException("lost a frame's array");
        }
    }
}
