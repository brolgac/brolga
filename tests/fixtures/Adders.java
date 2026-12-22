import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.DoubleAccumulator;
import java.util.concurrent.atomic.DoubleAdder;
import java.util.concurrent.atomic.LongAccumulator;
import java.util.concurrent.atomic.LongAdder;

/**
 * {@code DoubleAdder}, {@code LongAccumulator} and {@code DoubleAccumulator}: every public
 * method, the number conversions at the ends of each type, functions that throw or that change the
 * accumulator while they run (which the API lets run again), and a function that waits while
 * another thread accumulates. Nothing depends on elapsed time.
 */
public class Adders {
    static final double[] DOUBLES = {
        0.0, -0.0, 1.0, -1.5, 2.5, 1e20, -1e20, 3e9, -3e9, 4.9e-324, Double.MAX_VALUE,
        Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY,
        2147483647.9, -2147483648.9, 9.223372036854776E18, 0.1, 0.2,
    };

    static String numbers(Number n) {
        return n + " int " + n.intValue() + " long " + n.longValue() + " float " + n.floatValue()
                + " double " + n.doubleValue() + " short " + n.shortValue() + " byte " + n.byteValue();
    }

    static void doubleAdder() {
        DoubleAdder a = new DoubleAdder();
        System.out.println("new: " + a.sum() + " " + a + " " + (a instanceof Number) + " " + (a instanceof java.io.Serializable));
        for (double x : DOUBLES) {
            DoubleAdder one = new DoubleAdder();
            one.add(x);
            System.out.println("add " + x + ": " + numbers(one));
        }
        a.add(0.1);
        a.add(0.2);
        a.add(0.3);
        System.out.println("sum of three: " + a.sum() + " " + a);
        System.out.println("sumThenReset: " + a.sumThenReset() + " then " + a.sum());
        a.add(-0.0);
        System.out.println("negative zero added to zero: " + a.sum());
        a.add(5);
        a.reset();
        System.out.println("reset: " + a.sum() + " " + (1 / a.sum()));
        a.add(Double.NaN);
        a.add(1);
        System.out.println("NaN stays: " + a.sum() + " " + a.sumThenReset() + " " + a.sum());
        a.add(Double.POSITIVE_INFINITY);
        a.add(Double.NEGATIVE_INFINITY);
        System.out.println("infinities: " + a.sum());
        a.reset();
        for (int i = 0; i < 1000; i++) {
            a.add(0.1);
        }
        System.out.println("a thousand tenths: " + a.sum());
    }

    static void longAccumulator() {
        LongAccumulator max = new LongAccumulator(Long::max, Long.MIN_VALUE);
        System.out.println("max new: " + numbers(max) + " " + max.get());
        max.accumulate(5);
        max.accumulate(3);
        max.accumulate(9);
        System.out.println("max: " + max.get() + " " + max);
        System.out.println("getThenReset: " + max.getThenReset() + " then " + max.get());
        max.accumulate(-7);
        max.reset();
        System.out.println("reset: " + max.get());

        LongAccumulator ordered = new LongAccumulator((x, y) -> x * 10 + y, 7);
        ordered.accumulate(1);
        ordered.accumulate(2);
        System.out.println("function order: " + ordered.get());
        ordered.reset();
        System.out.println("identity again: " + ordered);

        for (long v : new long[] {0, 1, -1, 255, 65535, 4294967295L, 2147483648L, Long.MAX_VALUE, Long.MIN_VALUE}) {
            LongAccumulator a = new LongAccumulator((x, y) -> y, 0);
            a.accumulate(v);
            System.out.println("value " + v + ": " + numbers(a));
        }

        LongAccumulator throwing = new LongAccumulator((x, y) -> {
            throw new IllegalStateException("no " + x + " " + y);
        }, 4);
        try {
            throwing.accumulate(1);
        } catch (IllegalStateException e) {
            System.out.println("throws " + e.getMessage() + " keeps " + throwing.get());
        }
        LongAccumulator none = new LongAccumulator(null, 3);
        System.out.println("null function: " + none.get() + " " + none);
        try {
            none.accumulate(1);
        } catch (NullPointerException e) {
            System.out.println("null function accumulate refused, keeps " + none.get());
        }

        LongAccumulator[] self = new LongAccumulator[1];
        int[] calls = {0};
        self[0] = new LongAccumulator((x, y) -> {
            if (calls[0]++ == 0) {
                self[0].accumulate(100);
            }
            return x + y;
        }, 0);
        self[0].accumulate(1);
        System.out.println("function that accumulates: " + self[0] + " calls " + calls[0]);

        // The value goes away and comes back while the function runs, so it counts as unchanged.
        LongAccumulator[] same = new LongAccumulator[1];
        int[] sameCalls = {0};
        same[0] = new LongAccumulator((x, y) -> {
            if (sameCalls[0]++ == 0) {
                same[0].accumulate(7);
                same[0].reset();
            }
            return x + y;
        }, 0);
        same[0].accumulate(1);
        System.out.println("function that puts the value back: " + same[0] + " calls " + sameCalls[0]);
    }

    static void doubleAccumulator() {
        DoubleAccumulator sum = new DoubleAccumulator(Double::sum, 0.0);
        System.out.println("new: " + numbers(sum) + " " + sum.get());
        sum.accumulate(0.1);
        sum.accumulate(0.2);
        sum.accumulate(0.3);
        System.out.println("sum: " + sum.get() + " " + sum);
        System.out.println("getThenReset: " + sum.getThenReset() + " then " + sum.get());
        sum.accumulate(-0.0);
        System.out.println("negative zero: " + sum.get());
        DoubleAccumulator max = new DoubleAccumulator(Double::max, Double.NEGATIVE_INFINITY);
        System.out.println("max new: " + max);
        max.accumulate(2.5);
        max.accumulate(-1);
        max.accumulate(Double.NaN);
        max.accumulate(7);
        System.out.println("max with NaN: " + max.get());
        max.reset();
        System.out.println("reset: " + max.get());
        for (double x : DOUBLES) {
            DoubleAccumulator one = new DoubleAccumulator((a, b) -> b, 1.0);
            one.accumulate(x);
            System.out.println("value " + x + ": " + numbers(one));
        }
        DoubleAccumulator throwing = new DoubleAccumulator((x, y) -> {
            throw new IllegalStateException("no " + x + " " + y);
        }, 4.5);
        try {
            throwing.accumulate(1);
        } catch (IllegalStateException e) {
            System.out.println("throws " + e.getMessage() + " keeps " + throwing.get());
        }
        try {
            new DoubleAccumulator(null, 3).accumulate(1);
        } catch (NullPointerException e) {
            System.out.println("null function accumulate refused");
        }

        DoubleAccumulator[] self = new DoubleAccumulator[1];
        int[] calls = {0};
        self[0] = new DoubleAccumulator((x, y) -> {
            if (calls[0]++ == 0) {
                self[0].accumulate(100);
            }
            return x + y;
        }, 0);
        self[0].accumulate(1);
        System.out.println("function that accumulates: " + self[0] + " calls " + calls[0]);

        // The value is compared by its bits: a function that turns 0.0 into -0.0 changed it, and
        // one that stores NaN and gets the same NaN back did not.
        DoubleAccumulator[] zero = new DoubleAccumulator[1];
        int[] zeroCalls = {0};
        zero[0] = new DoubleAccumulator((x, y) -> {
            if (zeroCalls[0]++ == 0) {
                zero[0].accumulate(-1);
                zero[0].reset();
                zero[0].accumulate(0.0);
            }
            return x + y;
        }, 0.0);
        zero[0].accumulate(1);
        System.out.println("function that puts the same value back: " + zero[0] + " calls " + zeroCalls[0]);
        DoubleAccumulator[] sign = new DoubleAccumulator[1];
        int[] signCalls = {0};
        sign[0] = new DoubleAccumulator((x, y) -> {
            if (signCalls[0]++ == 0) {
                sign[0].reset();
                sign[0].accumulate(-0.0);
            }
            return y;
        }, 0.0);
        sign[0].accumulate(3);
        System.out.println("function that turns zero negative: " + sign[0] + " calls " + signCalls[0]);
        DoubleAccumulator[] nan = new DoubleAccumulator[1];
        int[] nanCalls = {0};
        nan[0] = new DoubleAccumulator((x, y) -> {
            if (nanCalls[0]++ == 0) {
                nan[0].reset();
                nan[0].accumulate(Double.NaN);
                nan[0].reset();
            }
            return y;
        }, Double.NaN);
        nan[0].accumulate(3);
        System.out.println("function that puts NaN back: " + nan[0] + " calls " + nanCalls[0]);
    }

    /** A function waits for a latch; main accumulates meanwhile, so the waiting update is computed again. */
    static void waiting() throws InterruptedException {
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch go = new CountDownLatch(1);
        int[] calls = {0};
        LongAccumulator sum = new LongAccumulator((x, y) -> {
            if (calls[0]++ == 0) {
                inside.countDown();
                try {
                    go.await();
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
            }
            return x + y;
        }, 0);
        Thread t = new Thread(() -> sum.accumulate(1));
        t.start();
        inside.await();
        sum.accumulate(10);
        go.countDown();
        t.join();
        System.out.println("long accumulate that waited: " + sum + " calls " + calls[0]);

        CountDownLatch inside2 = new CountDownLatch(1);
        CountDownLatch go2 = new CountDownLatch(1);
        int[] calls2 = {0};
        DoubleAccumulator dsum = new DoubleAccumulator((x, y) -> {
            if (calls2[0]++ == 0) {
                inside2.countDown();
                try {
                    go2.await();
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
            }
            return x + y;
        }, 0.0);
        Thread u = new Thread(() -> dsum.accumulate(0.5));
        u.start();
        inside2.await();
        dsum.accumulate(0.25);
        go2.countDown();
        u.join();
        System.out.println("double accumulate that waited: " + dsum + " calls " + calls2[0]);

        // Many threads add, and switching only at waits loses no update.
        DoubleAdder adder = new DoubleAdder();
        LongAdder longs = new LongAdder();
        LongAccumulator count = new LongAccumulator(Long::sum, 0);
        Thread[] threads = new Thread[8];
        for (int i = 0; i < threads.length; i++) {
            threads[i] = new Thread(() -> {
                for (int j = 0; j < 1000; j++) {
                    adder.add(0.5);
                    longs.increment();
                    count.accumulate(2);
                    if (j % 100 == 0) {
                        Thread.yield();
                    }
                }
            });
            threads[i].start();
        }
        for (Thread th : threads) {
            th.join();
        }
        System.out.println("eight threads: " + adder.sum() + " " + longs.sum() + " " + count.get());
    }

    public static void main(String[] args) throws InterruptedException {
        doubleAdder();
        longAccumulator();
        doubleAccumulator();
        waiting();
    }
}
