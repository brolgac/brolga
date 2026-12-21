import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;

/**
 * The atomic classes on one thread: plain operations, compare-and-set by value or identity,
 * witness values, and update functions that change the value themselves, which the JVM's retry
 * loop applies again. An implicit NullPointerException prints without its message.
 */
public class Atomics {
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

    public static void main(String[] args) {
        AtomicInteger i = new AtomicInteger();
        show("int initial", () -> i.get() + " " + i);
        show("int incrementAndGet", () -> i.incrementAndGet() + " " + i.getAndIncrement() + " " + i.get());
        show("int decrement", () -> i.decrementAndGet() + " " + i.getAndDecrement() + " " + i.get());
        show("int add", () -> i.addAndGet(10) + " " + i.getAndAdd(5) + " " + i.get());
        show("int set", () -> { i.set(7); i.lazySet(8); i.setPlain(9); i.setOpaque(10); i.setRelease(11); return i.get() + " " + i.getPlain() + " " + i.getOpaque() + " " + i.getAcquire(); });
        show("int getAndSet", () -> i.getAndSet(3) + " " + i);
        show("int compareAndSet", () -> i.compareAndSet(4, 5) + " " + i.compareAndSet(3, 5) + " " + i);
        show("int weak", () -> i.weakCompareAndSetPlain(5, 6) + " " + i.weakCompareAndSetVolatile(6, 7) + " " + i.weakCompareAndSetAcquire(0, 1) + " " + i.weakCompareAndSetRelease(7, 8) + " " + i);
        show("int compareAndExchange", () -> i.compareAndExchange(1, 2) + " " + i.compareAndExchange(8, 9) + " " + i.compareAndExchangeAcquire(9, 10) + " " + i.compareAndExchangeRelease(0, 1) + " " + i);
        show("int overflow", () -> new AtomicInteger(Integer.MAX_VALUE).incrementAndGet());
        show("int update", () -> i.updateAndGet(x -> x * 2) + " " + i.getAndUpdate(x -> x + 1) + " " + i);
        show("int accumulate", () -> i.accumulateAndGet(3, (x, y) -> x - y) + " " + i.getAndAccumulate(4, Math::max) + " " + i);
        AtomicInteger r = new AtomicInteger(5);
        show("int update that sets", () -> r.updateAndGet(x -> { r.set(7); return x + 1; }));
        int[] calls = new int[1];
        AtomicInteger s = new AtomicInteger(5);
        show("int update that restores", () -> s.updateAndGet(x -> { calls[0]++; s.set(5); return x + 1; }) + " calls " + calls[0]);
        AtomicInteger once = new AtomicInteger(5);
        int[] onceCalls = new int[1];
        show("int update that changes once", () -> once.getAndUpdate(x -> { if (++onceCalls[0] == 1) once.set(50); return x + 1; }) + " " + once + " calls " + onceCalls[0]);
        show("int null function", () -> i.updateAndGet(null));
        show("int as Number", () -> { AtomicInteger n = new AtomicInteger(-300); return n.byteValue() + " " + n.shortValue() + " " + n.intValue() + " " + n.longValue() + " " + n.floatValue() + " " + n.doubleValue(); });
        show("int equality is identity", () -> new AtomicInteger(1).equals(new AtomicInteger(1)));

        AtomicLong l = new AtomicLong(Long.MAX_VALUE - 1);
        show("long increment", () -> l.incrementAndGet() + " " + l.incrementAndGet() + " " + l.getAndAdd(-2) + " " + l);
        show("long compareAndSet", () -> l.compareAndSet(Long.MAX_VALUE - 1, 0) + " " + l + " " + l.compareAndExchange(0, 1) + " " + l);
        show("long update", () -> l.updateAndGet(x -> x << 40) + " " + l.accumulateAndGet(3, Long::sum) + " " + l.getAndAccumulate(2, (x, y) -> x * y));
        show("long as Number", () -> l.intValue() + " " + l.longValue() + " " + l.doubleValue() + " " + l.floatValue());
        AtomicLong lr = new AtomicLong(1);
        show("long update that sets", () -> lr.getAndUpdate(x -> { lr.set(10); return x + 1; }) + " " + lr);

        AtomicBoolean b = new AtomicBoolean();
        show("boolean", () -> b.get() + " " + b + " " + b.getAndSet(true) + " " + b.compareAndSet(false, false) + " " + b.compareAndSet(true, false) + " " + b);
        show("boolean exchange", () -> b.compareAndExchange(false, true) + " " + b.compareAndExchange(false, false) + " " + b.weakCompareAndSetPlain(true, false) + " " + b);
        show("boolean plain", () -> { b.lazySet(true); b.setRelease(false); b.setOpaque(true); return b.getAcquire() + " " + b.getOpaque() + " " + b.getPlain(); });

        String a1 = new String("a");
        String a2 = new String("a");
        AtomicReference<String> ref = new AtomicReference<>(a1);
        show("reference compareAndSet is identity", () -> ref.compareAndSet(a2, "b") + " " + ref.compareAndSet(a1, "b") + " " + ref);
        show("reference exchange", () -> ref.compareAndExchange("x", "y") + " " + ref.getAndSet(null) + " " + ref + " " + ref.get());
        show("reference null initial", () -> new AtomicReference<Object>().get() + " " + new AtomicReference<>());
        show("reference update", () -> { ref.set("p"); return ref.updateAndGet(v -> v + "q") + " " + ref.getAndUpdate(v -> v + "r") + " " + ref.accumulateAndGet("s", String::concat) + " " + ref.getAndAccumulate("t", (x, y) -> y + x) + " " + ref; });
        AtomicReference<String> rr = new AtomicReference<>("a");
        show("reference update that sets", () -> rr.updateAndGet(v -> { rr.set("z"); return v + "!"; }));

        AtomicReferenceArray<String> arr = new AtomicReferenceArray<>(3);
        show("array initial", () -> arr.length() + " " + arr);
        show("array set", () -> { arr.set(1, "x"); arr.lazySet(2, "y"); return arr.get(1) + " " + arr.getAndSet(2, "z") + " " + arr; });
        show("array compareAndSet", () -> arr.compareAndSet(0, null, "w") + " " + arr.compareAndSet(0, null, "v") + " " + arr);
        show("array exchange", () -> arr.compareAndExchange(1, "x", "u") + " " + arr.compareAndExchange(1, "q", "r") + " " + arr);
        show("array update", () -> arr.updateAndGet(1, v -> v + "1") + " " + arr.getAndUpdate(2, v -> v + "2") + " " + arr.accumulateAndGet(0, "3", String::concat) + " " + arr);
        show("array accumulate null", () -> new AtomicReferenceArray<String>(1).accumulateAndGet(0, "q", (x, y) -> x + y));
        show("array index past end", () -> arr.get(3));
        show("array negative index", () -> { arr.set(-1, "n"); return arr; });
        show("array negative length", () -> new AtomicReferenceArray<String>(-1));
        show("array from null", () -> new AtomicReferenceArray<String>((String[]) null));
        show("array copies its source", () -> { String[] src = {"a", "b"}; AtomicReferenceArray<String> c = new AtomicReferenceArray<>(src); src[0] = "z"; return c; });
        show("array holds any reference", () -> { Object[] src = new String[] {"s"}; AtomicReferenceArray<Object> c = new AtomicReferenceArray<>(src); c.set(0, 42); return c; });
        show("array plain", () -> { arr.setPlain(0, "p"); arr.setOpaque(1, "o"); arr.setRelease(2, "r"); return arr.getPlain(0) + arr.getOpaque(1) + arr.getAcquire(2); });
        AtomicReferenceArray<String> ar = new AtomicReferenceArray<>(new String[] {"a"});
        show("array update that sets", () -> ar.updateAndGet(0, v -> { ar.set(0, "z"); return v + "!"; }));

        LongAdder a = new LongAdder();
        show("adder initial", () -> a + " " + a.sum() + " " + a.longValue());
        show("adder overflow", () -> { a.add(Long.MAX_VALUE); a.increment(); return a.sum(); });
        show("adder decrement", () -> { a.decrement(); return a.sum(); });
        show("adder sumThenReset", () -> a.sumThenReset() + " " + a.sum());
        show("adder as Number", () -> { a.add(0x1_8765_4321L); Number n = a; return n.byteValue() + " " + n.shortValue() + " " + n.intValue() + " " + n.longValue() + " " + n.floatValue() + " " + n.doubleValue(); });
        show("adder narrowed", () -> a.byteValue() + " " + a.shortValue() + " " + a.intValue() + " " + a.floatValue() + " " + a.doubleValue() + " " + a);
        show("adder reset", () -> { a.reset(); return a.sum() + " " + a; });
        show("adder method references", () -> { Runnable up = a::increment; LongConsumer add = a::add; up.run(); add.accept(41); LongSupplier sum = a::sum; return sum.getAsLong(); });
        show("adder equality is identity", () -> new LongAdder().equals(new LongAdder()));
    }
}
