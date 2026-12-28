import java.util.ArrayList;
import java.util.List;

public class Reuse {
    static long sink;

    static long down(int depth, boolean collect, long[] carried) {
        long a = depth * 31L, b = a ^ 0x55, c = b + depth;
        Object held = new long[] {a, b, c};
        if (depth == 0) {
            if (collect) {
                List<byte[]> junk = new ArrayList<>();
                for (int i = 0; i < 200; i++) {
                    junk.add(new byte[10_000]);
                }
                System.gc();
                sink += junk.size();
            }
            try {
                throw new IllegalStateException("bottom");
            } catch (IllegalStateException e) {
                return e.getStackTrace().length > 5 ? 1 : -1000;
            }
        }
        long below = down(depth - 1, collect, carried);
        long[] mine = (long[]) held;
        return below + (mine[0] == a && mine[1] == b && mine[2] == c ? 1 : -1_000_000);
    }

    static int overflow(int depth) {
        try {
            return overflow(depth + 1) + 1;
        } catch (StackOverflowError e) {
            return 0;
        }
    }

    static void run(String name, Runnable body) throws InterruptedException {
        Thread t = new Thread(body, name);
        t.start();
        t.join();
    }

    public static void main(String[] args) throws InterruptedException {
        for (int round = 0; round < 6; round++) {
            int r = round;
            // Shallow first, so the next task finds a stack used only near its top.
            run("shallow" + r, () -> System.out.println("shallow " + r + ": " + down(10, true, null)));
            // Deeper than the first 32 KB of a stack that an ended task left.
            run("deep" + r, () -> System.out.println("deep " + r + ": " + down(1500 + 300 * r, true, null)));
            run("unwound" + r, () -> {
                try {
                    thrower(2500);
                } catch (RuntimeException e) {
                    System.out.println("unwound " + r + ": " + e.getMessage());
                }
            });
        }
        run("overflow", () -> System.out.println("overflow recovered: " + (overflow(0) > 1000)));
        run("after", () -> System.out.println("after overflow: " + down(2500, true, null)));
        // Many live tasks at once, each deep, collected while suspended.
        List<Thread> all = new ArrayList<>();
        long[] sums = new long[8];
        for (int i = 0; i < 8; i++) {
            int n = i;
            Thread t = new Thread(() -> sums[n] = parked(1000 + 200 * n));
            all.add(t);
            t.start();
        }
        System.gc();
        for (Thread t : all) {
            t.join();
        }
        System.out.println("parked: " + java.util.Arrays.toString(sums));
    }

    static void thrower(int depth) {
        Object held = new int[] {depth};
        if (depth == 0) {
            System.gc();
            throw new RuntimeException("from the bottom");
        }
        thrower(depth - 1);
        sink += ((int[]) held)[0];
    }

    static long parked(int depth) {
        Object held = new long[] {depth};
        if (depth == 0) {
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                return -1;
            }
            System.gc();
            return 0;
        }
        return parked(depth - 1) + ((long[]) held)[0];
    }
}
