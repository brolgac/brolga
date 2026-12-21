import java.util.ArrayList;
import java.util.List;

/**
 * Monitors in a program that can start threads. The arguments are the mode and the number of
 * iterations, and it prints a checksum:
 * - {@code lock} and {@code recursive}: the loops of {@code BenchLocks}, with a thread start
 *   reachable but never made;
 * - {@code handoff}: two threads take the lock in turn, each yielding while it holds it, so every
 *   entry waits and is handed the lock;
 * - {@code pingpong}: two threads alternate through {@code wait} and {@code notify};
 * - {@code timeouts}: 64 threads wait on their own monitors with a 1 ms timeout, over and over,
 *   while one thread computes and yields;
 * - {@code collect} and {@code collectheld}: allocation that keeps about 6 MB live, so the
 *   collector runs often, with no lock held and inside one thin lock held throughout.
 */
public class BenchMonitors {
    static final Object[] locks = {new Object(), new Object()};
    static long counter;
    static int turn;
    static volatile boolean done;
    static final List<Thread> started = new ArrayList<>();

    static void start(Runnable task) {
        started.add(Thread.ofVirtual().start(task));
    }

    static void lock(Object o, int n) {
        for (int i = 0; i < n; i++) {
            synchronized (o) {
                counter += i;
            }
        }
    }

    static void recursive(Object o, int n) {
        for (int i = 0; i < n; i++) {
            synchronized (o) {
                synchronized (o) {
                    counter += i;
                }
            }
        }
    }

    static void handoff(Object o, int n) {
        for (int i = 0; i < n; i++) {
            synchronized (o) {
                counter += i;
                Thread.yield();
            }
        }
    }

    static void pingpong(Object o, int n, int me) {
        for (int i = 0; i < n; i++) {
            synchronized (o) {
                while (turn != me) {
                    try {
                        o.wait();
                    } catch (InterruptedException e) {
                        throw new AssertionError(e);
                    }
                }
                turn = 1 - me;
                counter += i;
                o.notify();
            }
        }
    }

    static void collect(int n) {
        Object[] window = new Object[65536];
        for (int i = 0; i < n; i++) {
            int[] a = new int[16];
            a[i & 15] = i;
            window[i & 65535] = a;
            counter += a.length + i;
        }
    }

    static void timedWaits() {
        Object mine = new Object();
        while (!done) {
            synchronized (mine) {
                try {
                    mine.wait(1);
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
            }
        }
    }

    static void compute(int n) {
        long x = 1;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < 1000; j++) {
                x = x * 6364136223846793005L + 1442695040888963407L;
            }
            counter ^= x;
            Thread.yield();
        }
        done = true;
    }

    public static void main(String[] args) throws InterruptedException {
        int n = Integer.parseInt(args[1]);
        Object o = locks[args.length % 2];
        switch (args[0]) {
            case "lock" -> lock(o, n);
            case "recursive" -> recursive(o, n);
            case "handoff" -> {
                start(() -> handoff(o, n));
                start(() -> handoff(o, n));
            }
            case "pingpong" -> {
                start(() -> pingpong(o, n, 0));
                start(() -> pingpong(o, n, 1));
            }
            case "timeouts" -> {
                for (int t = 0; t < 64; t++) {
                    start(BenchMonitors::timedWaits);
                }
                start(() -> compute(n));
            }
            case "collect" -> collect(n);
            case "collectheld" -> {
                synchronized (o) {
                    collect(n);
                }
            }
            default -> throw new IllegalArgumentException(args[0]);
        }
        for (Thread thread : started) {
            thread.join();
        }
        System.out.println(counter);
    }
}
