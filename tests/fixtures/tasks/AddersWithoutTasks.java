import java.util.concurrent.atomic.DoubleAccumulator;
import java.util.concurrent.atomic.DoubleAdder;
import java.util.concurrent.atomic.LongAccumulator;

/**
 * A double adder and the two accumulators in a program that starts no thread: nothing in them
 * waits or asks which thread runs, so the program links none of the scheduler, and none of
 * {@code SplittableRandom}.
 */
public class AddersWithoutTasks {
    public static void main(String[] args) {
        DoubleAdder adder = new DoubleAdder();
        for (int i = 1; i <= 10; i++) {
            adder.add(i / 4.0);
        }
        LongAccumulator longest = new LongAccumulator(Long::max, Long.MIN_VALUE);
        DoubleAccumulator smallest = new DoubleAccumulator(Math::min, Double.POSITIVE_INFINITY);
        for (int i = 1; i <= 10; i++) {
            longest.accumulate(i * i);
            smallest.accumulate(1.0 / i);
        }
        System.out.println(adder + " " + longest + " " + smallest + " " + adder.intValue() + " " + longest.doubleValue());
        System.out.println(adder.sumThenReset() + " " + longest.getThenReset() + " " + smallest.getThenReset());
        System.out.println(adder + " " + longest.get() + " " + smallest.get());
    }
}
