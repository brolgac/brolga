import java.util.ArrayList;
import java.util.List;

/**
 * Many short-lived threads each store a large value in a long-lived thread local, far past what
 * the maximum heap could hold at once. The value of a thread that ended is not kept for the
 * instance's lifetime, and the threads that are alive keep theirs.
 */
public class ThreadLocalsEndedThreads {
    private static final int THREADS = 3000;
    private static final int BYTES = 64 * 1024;

    static final ThreadLocal<byte[]> BUFFER = new ThreadLocal<>();
    static final ThreadLocal<Integer> NUMBER = ThreadLocal.withInitial(() -> -1);

    static volatile boolean release;

    private static long use(int i) {
        byte[] bytes = new byte[BYTES];
        bytes[i % BYTES] = 1;
        BUFFER.set(bytes);
        NUMBER.set(i);
        return BUFFER.get()[i % BYTES] + NUMBER.get();
    }

    public static void main(String[] args) throws Exception {
        // Three threads stay alive across all the ones that end.
        List<Thread> alive = new ArrayList<>();
        long[] seen = new long[3];
        for (int k = 0; k < 3; k++) {
            int slot = k;
            Thread thread = new Thread(() -> {
                seen[slot] = use(1000 + slot);
                while (!release) {
                    Thread.yield();
                }
                seen[slot] += BUFFER.get()[(1000 + slot) % BYTES] + NUMBER.get();
            });
            alive.add(thread);
            thread.start();
        }

        long sum = 0;
        for (int i = 0; i < THREADS; i++) {
            int n = i;
            long[] result = new long[1];
            Thread thread = new Thread(() -> result[0] = use(n));
            thread.start();
            thread.join();
            sum += result[0];
            sum += NUMBER.get();
        }
        System.out.println("ended threads " + sum);

        release = true;
        for (Thread thread : alive) {
            thread.join();
        }
        System.out.println("alive threads " + seen[0] + " " + seen[1] + " " + seen[2]);
        System.out.println("main " + BUFFER.get() + " " + NUMBER.get());
    }
}
