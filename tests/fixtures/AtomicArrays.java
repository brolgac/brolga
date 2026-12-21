import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicLongArray;

/**
 * AtomicIntegerArray and AtomicLongArray on one thread: every public method, the constructors'
 * copy and exceptions, bad indexes on each kind of method, and update functions that change the
 * array themselves. The documented compare-and-set loop applies a function again when its own
 * element changed while it ran, and keeps a change to another element. An implicit
 * NullPointerException prints without its message.
 */
public class AtomicArrays {
    interface Step {
        Object run() throws Exception;
    }

    static void show(String label, Step step) {
        try {
            System.out.println(label + ": " + step.run());
        } catch (Exception e) {
            boolean implicit = e instanceof NullPointerException && (e.getMessage() == null || e.getMessage().startsWith("Cannot "));
            System.out.println(label + ": " + e.getClass().getName() + (implicit ? "" : ": " + e.getMessage()));
        }
    }

    /** Overrides the one method the JDK leaves non-final. */
    static final class CountingLongArray extends AtomicLongArray {
        private static final long serialVersionUID = 1L;

        int adds;

        CountingLongArray(int length) {
            super(length);
        }

        @Override
        public long addAndGet(int i, long delta) {
            adds++;
            return super.addAndGet(i, delta);
        }
    }

    public static void main(String[] args) {
        ints();
        longs();
        intCallbacks();
        longCallbacks();
        badIndexes();
    }

    static void ints() {
        show("int new", () -> new AtomicIntegerArray(3) + " " + new AtomicIntegerArray(3).length() + " " + new AtomicIntegerArray(0) + " " + new AtomicIntegerArray(0).length());
        show("int negative length", () -> new AtomicIntegerArray(-1));
        show("int null array", () -> new AtomicIntegerArray((int[]) null));
        int[] source = {1, 2, 3};
        AtomicIntegerArray a = new AtomicIntegerArray(source);
        source[0] = 100;
        show("int copy is separate", () -> a + " " + a.length() + " " + source[0]);
        a.set(0, 9);
        show("int copy leaves source", () -> a.get(0) + " " + source[0]);
        show("int set", () -> { a.set(1, 7); a.lazySet(2, 8); return a.get(1) + " " + a.get(2) + " " + a; });
        show("int plain", () -> { a.setPlain(0, 10); return a.getPlain(0) + " " + a; });
        show("int opaque", () -> { a.setOpaque(1, 11); return a.getOpaque(1) + " " + a; });
        show("int release", () -> { a.setRelease(2, 12); return a.getAcquire(2) + " " + a; });
        show("int getAndSet", () -> a.getAndSet(0, 3) + " " + a);
        show("int compareAndSet", () -> a.compareAndSet(0, 4, 5) + " " + a.compareAndSet(0, 3, 5) + " " + a);
        @SuppressWarnings("deprecation")
        boolean weak = a.weakCompareAndSet(0, 5, 6);
        show("int weakCompareAndSet", () -> weak + " " + a);
        show("int weak forms", () -> a.weakCompareAndSetPlain(0, 6, 7) + " " + a.weakCompareAndSetVolatile(0, 7, 8) + " " + a.weakCompareAndSetAcquire(0, 0, 1) + " " + a.weakCompareAndSetRelease(0, 8, 9) + " " + a);
        show("int compareAndExchange", () -> a.compareAndExchange(0, 1, 2) + " " + a.compareAndExchange(0, 9, 10) + " " + a.compareAndExchangeAcquire(0, 10, 11) + " " + a.compareAndExchangeRelease(0, 0, 1) + " " + a);
        show("int increment", () -> a.incrementAndGet(1) + " " + a.getAndIncrement(1) + " " + a.get(1));
        show("int decrement", () -> a.decrementAndGet(1) + " " + a.getAndDecrement(1) + " " + a.get(1));
        show("int add", () -> a.addAndGet(2, 10) + " " + a.getAndAdd(2, -5) + " " + a.get(2));
        show("int update", () -> a.updateAndGet(0, x -> x * 2) + " " + a.getAndUpdate(0, x -> x + 1) + " " + a);
        show("int accumulate", () -> a.accumulateAndGet(1, 3, (x, y) -> x - y) + " " + a.getAndAccumulate(1, 40, Math::max) + " " + a);
        AtomicIntegerArray edge = new AtomicIntegerArray(new int[] {Integer.MAX_VALUE, Integer.MIN_VALUE});
        show("int overflow", () -> edge.incrementAndGet(0) + " " + edge.getAndDecrement(1) + " " + edge.addAndGet(0, -1) + " " + edge);
        show("int equality is identity", () -> new AtomicIntegerArray(1).equals(new AtomicIntegerArray(1)) + " " + a.equals(a));
        show("int null function", () -> a.updateAndGet(0, null));
        show("int null accumulator", () -> a.getAndAccumulate(0, 1, null));
        show("int after null function", () -> a);
    }

    static void longs() {
        show("long new", () -> new AtomicLongArray(2) + " " + new AtomicLongArray(2).length() + " " + new AtomicLongArray(0));
        show("long negative length", () -> new AtomicLongArray(Integer.MIN_VALUE));
        show("long null array", () -> new AtomicLongArray((long[]) null));
        long[] source = {Long.MAX_VALUE - 1, 5, -1};
        AtomicLongArray a = new AtomicLongArray(source);
        source[1] = 0;
        show("long copy is separate", () -> a + " " + a.length());
        show("long increment", () -> a.incrementAndGet(0) + " " + a.incrementAndGet(0) + " " + a.getAndAdd(0, -2) + " " + a.getAndIncrement(2) + " " + a);
        show("long decrement", () -> a.decrementAndGet(2) + " " + a.getAndDecrement(2) + " " + a.addAndGet(1, 1L << 40) + " " + a);
        show("long set", () -> { a.set(0, 1); a.lazySet(1, 2); a.setPlain(2, 3); return a.get(0) + " " + a.getPlain(1) + " " + a.getOpaque(2) + " " + a; });
        show("long release", () -> { a.setOpaque(0, 4); a.setRelease(1, 5); return a.getAcquire(0) + " " + a.getAcquire(1) + " " + a; });
        show("long getAndSet", () -> a.getAndSet(2, Long.MIN_VALUE) + " " + a);
        show("long compareAndSet", () -> a.compareAndSet(2, 0, 1) + " " + a.compareAndSet(2, Long.MIN_VALUE, 6) + " " + a);
        @SuppressWarnings("deprecation")
        boolean weak = a.weakCompareAndSet(2, 6, 7);
        show("long weakCompareAndSet", () -> weak + " " + a);
        show("long weak forms", () -> a.weakCompareAndSetPlain(2, 7, 8) + " " + a.weakCompareAndSetVolatile(2, 8, 9) + " " + a.weakCompareAndSetAcquire(2, 0, 1) + " " + a.weakCompareAndSetRelease(2, 9, 10) + " " + a);
        show("long compareAndExchange", () -> a.compareAndExchange(2, 1, 2) + " " + a.compareAndExchange(2, 10, 11) + " " + a.compareAndExchangeAcquire(2, 11, 12) + " " + a.compareAndExchangeRelease(2, 0, 1) + " " + a);
        show("long update", () -> a.updateAndGet(0, x -> x << 40) + " " + a.getAndUpdate(0, x -> -x) + " " + a);
        show("long accumulate", () -> a.accumulateAndGet(1, 3, Long::sum) + " " + a.getAndAccumulate(1, 2, (x, y) -> x * y) + " " + a);
        show("long overflow", () -> new AtomicLongArray(new long[] {Long.MIN_VALUE}).decrementAndGet(0));
        show("long null function", () -> a.getAndUpdate(1, null));
        show("long null accumulator", () -> a.accumulateAndGet(1, 1, null));
        CountingLongArray counting = new CountingLongArray(1);
        AtomicLongArray asBase = counting;
        show("long addAndGet override", () -> asBase.addAndGet(0, 5) + " " + asBase.getAndAdd(0, 1) + " " + counting + " adds " + counting.adds);
    }

    static void intCallbacks() {
        AtomicIntegerArray a = new AtomicIntegerArray(3);
        int[] calls = new int[1];
        show("int function changes its element once", () -> a.getAndUpdate(1, v -> {
            if (++calls[0] == 1) {
                a.set(1, 50);
            }
            return v + 1;
        }) + " " + a + " calls " + calls[0]);
        calls[0] = 0;
        show("int function changes another element", () -> a.updateAndGet(0, v -> {
            calls[0]++;
            a.set(2, a.get(2) + 10);
            return v + 1;
        }) + " " + a + " calls " + calls[0]);
        calls[0] = 0;
        show("int function writes back the same value", () -> a.updateAndGet(0, v -> {
            calls[0]++;
            a.set(0, v);
            return v + 1;
        }) + " " + a + " calls " + calls[0]);
        calls[0] = 0;
        show("int function changes and restores", () -> a.accumulateAndGet(0, 5, (v, x) -> {
            calls[0]++;
            a.set(0, -1);
            a.set(0, v);
            return v + x;
        }) + " " + a + " calls " + calls[0]);
        calls[0] = 0;
        show("int accumulator increments its element twice", () -> a.getAndAccumulate(2, 100, (v, x) -> {
            if (++calls[0] <= 2) {
                a.incrementAndGet(2);
            }
            return v + x;
        }) + " " + a + " calls " + calls[0]);
        calls[0] = 0;
        show("int nested update of the same element", () -> a.updateAndGet(1, v -> {
            if (++calls[0] == 1) {
                a.updateAndGet(1, w -> w * 10);
            }
            return v + 1;
        }) + " " + a + " calls " + calls[0]);
        calls[0] = 0;
        show("int function throws after a write", () -> a.updateAndGet(0, v -> {
            calls[0]++;
            a.set(0, 99);
            a.set(2, 98);
            throw new IllegalStateException("from the function");
        }));
        show("int after the throw", () -> a + " calls " + calls[0]);
    }

    static void longCallbacks() {
        AtomicLongArray a = new AtomicLongArray(new long[] {1, 2});
        int[] calls = new int[1];
        show("long function changes its element once", () -> a.updateAndGet(0, v -> {
            if (++calls[0] == 1) {
                a.addAndGet(0, 1000);
            }
            return v * 3;
        }) + " " + a + " calls " + calls[0]);
        calls[0] = 0;
        show("long accumulator changes another element", () -> a.getAndAccumulate(1, 7, (v, x) -> {
            calls[0]++;
            a.getAndIncrement(0);
            return v * x;
        }) + " " + a + " calls " + calls[0]);
        calls[0] = 0;
        show("long compareAndSet inside the function", () -> a.accumulateAndGet(1, 1, (v, x) -> {
            calls[0]++;
            boolean won = a.compareAndSet(1, 14, 20);
            return won ? -1 : v + x;
        }) + " " + a + " calls " + calls[0]);
        calls[0] = 0;
        show("long function throws", () -> a.getAndUpdate(1, v -> {
            calls[0]++;
            a.set(1, 0);
            throw new ArithmeticException("from the function");
        }));
        show("long after the throw", () -> a + " calls " + calls[0]);
    }

    static void badIndexes() {
        AtomicIntegerArray a = new AtomicIntegerArray(new int[] {1, 2, 3});
        AtomicLongArray l = new AtomicLongArray(new long[] {1, 2, 3});
        int[] calls = new int[1];
        for (int i : new int[] {-1, 3, Integer.MIN_VALUE}) {
            show("int get " + i, () -> a.get(i));
            show("int set " + i, () -> { a.set(i, 0); return a; });
            show("int getAcquire " + i, () -> a.getAcquire(i));
            show("int setRelease " + i, () -> { a.setRelease(i, 0); return a; });
            show("int getAndSet " + i, () -> a.getAndSet(i, 0));
            show("int compareAndSet " + i, () -> a.compareAndSet(i, 1, 0));
            show("int compareAndExchange " + i, () -> a.compareAndExchange(i, 1, 0));
            show("int incrementAndGet " + i, () -> a.incrementAndGet(i));
            show("int getAndAdd " + i, () -> a.getAndAdd(i, 1));
            show("int getAndUpdate " + i, () -> a.getAndUpdate(i, v -> { calls[0]++; return v; }));
            show("int accumulateAndGet " + i, () -> a.accumulateAndGet(i, 1, (v, x) -> { calls[0]++; return v; }));
            show("int null function " + i, () -> a.updateAndGet(i, null));
            show("long get " + i, () -> l.get(i));
            show("long lazySet " + i, () -> { l.lazySet(i, 0); return l; });
            show("long weakCompareAndSetPlain " + i, () -> l.weakCompareAndSetPlain(i, 1, 0));
            show("long decrementAndGet " + i, () -> l.decrementAndGet(i));
            show("long addAndGet " + i, () -> l.addAndGet(i, 1));
            show("long updateAndGet " + i, () -> l.updateAndGet(i, v -> { calls[0]++; return v; }));
            show("long getAndAccumulate " + i, () -> l.getAndAccumulate(i, 1, (v, x) -> { calls[0]++; return v; }));
            show("long null accumulator " + i, () -> l.getAndAccumulate(i, 1, null));
        }
        show("bad indexes left", () -> a + " " + l + " functions called " + calls[0]);
        show("empty get", () -> new AtomicIntegerArray(0).get(0));
        show("empty long set", () -> { new AtomicLongArray(0).set(0, 1); return null; });
    }
}
