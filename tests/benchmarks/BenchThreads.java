import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

/**
 * The costs of threads. The arguments are the mode and a count, and it prints a checksum:
 * - {@code virtual} and {@code platform}: start and join that many threads, one at a time;
 * - {@code parked}: start that many virtual threads that park, then unpark and join them all;
 *   run it under {@code /usr/bin/time -v} for the peak resident set;
 * - {@code sleepers}: a computation of that many steps, beside 64 virtual threads that sleep a
 *   millisecond in a loop until it ends; {@code alone} runs the same computation by itself.
 */
public class BenchThreads {
    static final AtomicLong sum = new AtomicLong();
    static volatile boolean done;

    public static void main(String[] args) throws Exception {
        String mode = args[0];
        int n = Integer.parseInt(args[1]);
        switch (mode) {
            case "virtual", "platform" -> {
                for (int i = 0; i < n; i++) {
                    int k = i;
                    Runnable body = () -> sum.addAndGet(k);
                    Thread t = mode.equals("virtual")
                            ? Thread.ofVirtual().start(body)
                            : Thread.ofPlatform().start(body);
                    t.join();
                }
            }
            case "parked" -> {
                Thread[] threads = new Thread[n];
                for (int i = 0; i < n; i++) {
                    int k = i;
                    threads[i] = Thread.ofVirtual().start(() -> {
                        LockSupport.park();
                        sum.addAndGet(k);
                    });
                }
                for (Thread t : threads) {
                    LockSupport.unpark(t);
                }
                for (Thread t : threads) {
                    t.join();
                }
            }
            case "sleepers" -> {
                Thread[] sleepers = new Thread[64];
                for (int i = 0; i < sleepers.length; i++) {
                    sleepers[i] = Thread.ofVirtual().start(() -> {
                        while (!done) {
                            try {
                                Thread.sleep(1);
                            } catch (InterruptedException e) {
                                return;
                            }
                        }
                    });
                }
                compute(n);
                done = true;
                for (Thread t : sleepers) {
                    t.join();
                }
            }
            case "alone" -> compute(n);
            default -> throw new IllegalArgumentException(mode);
        }
        System.out.println(mode + " " + sum.get());
    }

    /** A computation that yields now and then, as a thread that shares the processor must. */
    static void compute(int n) {
        long x = 1;
        for (int i = 0; i < n; i++) {
            x = x * 6364136223846793005L + 1442695040888963407L;
            if ((i & 0xffff) == 0) {
                Thread.yield();
            }
        }
        sum.set(x);
    }
}
