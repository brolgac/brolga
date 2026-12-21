import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/**
 * SIGTERM with a hook registered, in a program whose threads run as tasks, while library code
 * runs. Main prints "ready" and the test then sends the signal. The mode is the first argument:
 * - {@code map}: main grows a {@code ConcurrentHashMap} of three million entries while a worker
 *   sleeps, and the hook counts the keys it finds;
 * - {@code atomic}: main updates an {@code AtomicLong} through a function and counts each update
 *   after it returns, and the hook compares the two;
 * - {@code lock}: main holds a {@code ReentrantLock} that three workers queue for, and the hook
 *   compares the queue's length with the threads it reports queued;
 * - {@code compute}: main's compute function spins for good, and the hook's write to the same key
 *   waits for the computation for good.
 */
public class SignalLibraryTasks {
    static final int FULL = 3 << 18;

    static volatile boolean forever = true;
    static long work;
    static final ConcurrentHashMap<Integer, Integer> map = new ConcurrentHashMap<>();
    static final AtomicLong counter = new AtomicLong();
    static long counted;
    static final ReentrantLock lock = new ReentrantLock();
    static final Thread[] workers = new Thread[3];

    public static void main(String[] args) throws Exception {
        String mode = args[0];
        Runtime.getRuntime().addShutdownHook(new Thread(() -> hook(mode), "hook"));
        switch (mode) {
            case "map" -> {
                Thread sleeper = new Thread(SignalLibraryTasks::sleep, "sleeper");
                sleeper.setDaemon(true);
                sleeper.start();
                for (int i = 0; i < FULL; i++) {
                    map.put(key(i), i);
                }
                ready();
                map.put(key(FULL), FULL);
                spin();
            }
            case "atomic" -> {
                startEmpty();
                ready();
                while (forever) {
                    counter.getAndUpdate(v -> v + 1);
                    counted++;
                }
            }
            case "lock" -> {
                lock.lock();
                for (int i = 0; i < workers.length; i++) {
                    workers[i] = new Thread(SignalLibraryTasks::takeLock, "worker" + i);
                    workers[i].start();
                }
                // The workers queue while main sleeps.
                Thread.sleep(10);
                ready();
                spin();
            }
            case "compute" -> {
                startEmpty();
                map.compute(1, (k, v) -> {
                    ready();
                    spin();
                    return 1;
                });
            }
            default -> throw new IllegalArgumentException(mode);
        }
    }

    static void hook(String mode) {
        switch (mode) {
            case "map" -> {
                int found = 0;
                for (int i = 0; i < FULL; i++) {
                    Integer value = map.get(key(i));
                    if (value != null && value == i) {
                        found++;
                    }
                }
                System.out.println("hook found " + found + " of " + FULL);
            }
            case "atomic" -> System.out.println("hook updates match " + (counter.get() == counted));
            case "lock" -> {
                int queued = 0;
                for (Thread worker : workers) {
                    if (lock.hasQueuedThread(worker)) {
                        queued++;
                    }
                }
                System.out.println("hook queued " + queued + " of " + lock.getQueueLength());
            }
            case "compute" -> {
                System.out.println("hook writes");
                map.put(1, 2);
                System.out.println("hook wrote");
            }
            default -> throw new IllegalArgumentException(mode);
        }
    }

    /** Starts a thread that ends at once, so the program runs its threads as tasks. */
    static void startEmpty() throws InterruptedException {
        Thread empty = new Thread(() -> { });
        empty.start();
        empty.join();
    }

    static void takeLock() {
        lock.lock();
        try {
            work++;
        } finally {
            lock.unlock();
        }
    }

    static void sleep() {
        try {
            Thread.sleep(600_000);
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    static void spin() {
        while (forever) {
            work++;
        }
    }

    /**
     * Keys in pairs, put one after the other. A pair shares a bin until the map has 2^21 bins,
     * which split it: the odd key's hash differs in bit 20, and in bit 4 so that `h ^ (h >>> 16)`
     * still matches below bit 20.
     */
    static int key(int i) {
        return (i >> 1) ^ ((i & 1) * 0x100010);
    }

    static void ready() {
        System.out.println("ready");
    }
}
