import java.util.ArrayDeque;
import java.util.Arrays;

/**
 * {@code wait}, {@code notify} and {@code notifyAll} between tasks, and what they throw. A
 * consumer waits for each item a producer queues, a waiter wakes only once its condition holds,
 * a timed wait with nothing else to run returns, and every call made without the monitor
 * throws {@code IllegalMonitorStateException} after the argument checks. Output follows causal
 * order only.
 */
public class TaskWaitNotify {
    static final Object queueLock = new Object();
    static final ArrayDeque<Integer> queue = new ArrayDeque<>();
    static final Object gate = new Object();
    static boolean open;
    static int opened;

    interface Body {
        void run() throws Exception;
    }

    static void attempt(String what, Body body) {
        try {
            body.run();
            System.out.println(what + ": ok");
        } catch (Exception e) {
            System.out.println(what + ": " + e);
        }
    }

    public static void main(String[] args) throws Exception {
        int[] consumed = new int[1];
        Tasks.start(() -> {
            for (int i = 0; i < 5; i++) {
                int item;
                synchronized (queueLock) {
                    while (queue.isEmpty()) {
                        try {
                            queueLock.wait();
                        } catch (InterruptedException e) {
                            throw new AssertionError(e);
                        }
                    }
                    item = queue.removeFirst();
                }
                consumed[0] += item;
            }
        });
        Tasks.start(() -> {
            for (int i = 1; i <= 5; i++) {
                synchronized (queueLock) {
                    queue.addLast(i);
                    queueLock.notify();
                }
                Tasks.yieldNow();
            }
        });
        for (int t = 0; t < 3; t++) {
            Tasks.start(() -> {
                synchronized (gate) {
                    while (!open) {
                        try {
                            gate.wait();
                        } catch (InterruptedException e) {
                            throw new AssertionError(e);
                        }
                    }
                    opened++;
                }
            });
        }
        Tasks.yieldNow();
        synchronized (gate) {
            gate.notifyAll();
        }
        Tasks.yieldNow();
        synchronized (gate) {
            System.out.println("before open " + opened);
            open = true;
            gate.notifyAll();
        }
        await();
        System.out.println("consumed " + consumed[0] + ", opened " + opened);

        // A waiter keeps an object only in its locals while main collects and refills the heap.
        int[] seen = new int[1];
        Tasks.start(() -> {
            int[] mine = new int[256];
            Arrays.fill(mine, 3);
            synchronized (gate) {
                open = false;
                while (!open) {
                    try {
                        gate.wait();
                    } catch (InterruptedException e) {
                        throw new AssertionError(e);
                    }
                }
            }
            seen[0] = Arrays.stream(mine).sum();
        });
        Tasks.yieldNow();
        System.gc();
        int[][] filler = new int[300][];
        for (int i = 0; i < filler.length; i++) {
            filler[i] = new int[256];
            Arrays.fill(filler[i], 9);
        }
        synchronized (gate) {
            open = true;
            gate.notify();
            System.gc();
        }
        await();
        System.out.println("waiter kept " + seen[0] + " of " + 3 * 256);

        Object o = new Object();
        synchronized (o) {
            long start = System.nanoTime();
            o.wait(20);
            System.out.println("timed wait returned after 20 ms: "
                    + (System.nanoTime() - start >= 20_000_000L) + ", holds " + Thread.holdsLock(o));
            o.wait(0, 500);
            System.out.println("sub-millisecond wait returned");
        }
        attempt("notify unowned", o::notify);
        attempt("notifyAll unowned", o::notifyAll);
        attempt("wait unowned", o::wait);
        attempt("wait(0, 5) unowned", () -> o.wait(0, 5));
        attempt("wait(-1) unowned", () -> o.wait(-1));
        attempt("wait(-1, 5)", () -> o.wait(-1, 5));
        attempt("wait(0, -5) unowned", () -> o.wait(0, -5));
        attempt("wait(0, 1000000)", () -> o.wait(0, 1_000_000));
        attempt("holdsLock(null)", () -> Thread.holdsLock(null));
        synchronized (o) {
            attempt("notify owned", o::notify);
            attempt("notifyAll owned", o::notifyAll);
            attempt("wait(-1) owned", () -> o.wait(-1));
        }
        System.out.println("holds after " + Thread.holdsLock(o));
    }

    static void await() {
        while (Tasks.live() > 0) {
            Tasks.yieldNow();
        }
    }
}
