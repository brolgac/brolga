import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * An atomic's update function yields while another thread changes the value. The update is atomic,
 * so neither change is lost. Either update may land first and the API lets the function run again
 * after a failed update, so each race prints only what holds in every legal order.
 */
public class AtomicRetry {
    static volatile boolean inside;

    /** Yields many times the first time it runs in a race, so the other thread gets in. */
    static final class Pause {
        boolean done;

        void once() {
            if (!done) {
                done = true;
                inside = true;
                for (int i = 0; i < 50; i++) {
                    Thread.yield();
                }
            }
        }
    }

    static void race(String name, Consumer<Pause> slow, Runnable other, BooleanSupplier kept) throws InterruptedException {
        inside = false;
        Pause pause = new Pause();
        Thread a = Thread.ofVirtual().start(() -> slow.accept(pause));
        while (!inside) {
            Thread.yield();
        }
        Thread b = Thread.ofVirtual().start(other);
        a.join();
        b.join();
        System.out.println(name + " kept both updates: " + kept.getAsBoolean());
    }

    public static void main(String[] args) throws Exception {
        Thread.ofVirtual().start(() -> {
            try {
                AtomicInteger i = new AtomicInteger(10);
                race("int updateAndGet", p -> i.updateAndGet(v -> {
                    p.once();
                    return v * 2;
                }), i::incrementAndGet, () -> i.get() == 22 || i.get() == 21);

                AtomicLong l = new AtomicLong(5);
                race("long accumulateAndGet", p -> l.accumulateAndGet(3, (v, x) -> {
                    p.once();
                    return v + x;
                }), () -> l.addAndGet(100), () -> l.get() == 108);

                AtomicReference<String> r = new AtomicReference<>("a");
                race("reference getAndUpdate", p -> r.getAndUpdate(v -> {
                    p.once();
                    return v + "-slow";
                }), () -> r.set("b"), () -> r.get().equals("b-slow") || r.get().equals("b"));

                AtomicReferenceArray<String> arr = new AtomicReferenceArray<>(new String[] {"x", "y"});
                race("array accumulateAndGet", p -> arr.accumulateAndGet(1, "!", (v, x) -> {
                    p.once();
                    return v + x;
                }), () -> arr.updateAndGet(1, v -> v + "?"), () -> arr.get(1).length() == 3 && arr.get(0).equals("x"));

                AtomicIntegerArray ints = new AtomicIntegerArray(new int[] {10, 0});
                race("int array updateAndGet", p -> ints.updateAndGet(0, v -> {
                    p.once();
                    return v * 2;
                }), () -> {
                    ints.incrementAndGet(0);
                    ints.incrementAndGet(1);
                }, () -> (ints.get(0) == 22 || ints.get(0) == 21) && ints.get(1) == 1);

                AtomicLongArray longs = new AtomicLongArray(new long[] {5, 7});
                race("long array getAndAccumulate", p -> longs.getAndAccumulate(1, 3, (v, x) -> {
                    p.once();
                    return v + x;
                }), () -> longs.addAndGet(1, 100), () -> longs.get(1) == 110 && longs.get(0) == 5);

                AtomicInteger counter = new AtomicInteger();
                AtomicLongArray slots = new AtomicLongArray(2);
                LongAdder adder = new LongAdder();
                Thread[] threads = new Thread[4];
                for (int t = 0; t < threads.length; t++) {
                    threads[t] = Thread.ofVirtual().start(() -> {
                        for (int k = 0; k < 100; k++) {
                            counter.getAndUpdate(v -> {
                                Thread.yield();
                                return v + 1;
                            });
                            slots.getAndUpdate(k % 2, v -> {
                                Thread.yield();
                                return v + 1;
                            });
                            adder.increment();
                            Thread.yield();
                        }
                    });
                }
                for (Thread t : threads) {
                    t.join();
                }
                System.out.println("yielding increments: " + counter + " " + slots + " " + adder.sum());
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }).join();
    }
}
