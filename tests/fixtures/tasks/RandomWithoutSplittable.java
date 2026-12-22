import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/**
 * {@code Random} and {@code LongAdder} in a program that uses neither {@code SplittableRandom}
 * nor the double adder and the accumulators: it links none of them.
 */
public class RandomWithoutSplittable {
    public static void main(String[] args) {
        Random random = new Random(5);
        LongAdder adder = new LongAdder();
        AtomicLong atomic = new AtomicLong();
        for (int i = 0; i < 100; i++) {
            long v = random.nextInt(10);
            adder.add(v);
            atomic.addAndGet(v);
        }
        System.out.println((adder.sum() == atomic.get()) + " " + random.ints(5).count());
    }
}
