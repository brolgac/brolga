package java.util.concurrent.atomic;

import java.io.Serializable;

/**
 * A running {@code long} sum, with the members and number conversions the API documents.
 *
 * <p>The sum is one plain field. Each update is atomic because threads take turns and switch only
 * in blocking calls and callbacks.
 */
public class LongAdder extends Number implements Serializable {
    private long sum;

    public LongAdder() {
    }

    public void add(long x) {
        sum += x;
    }

    public void increment() {
        sum++;
    }

    public void decrement() {
        sum--;
    }

    public long sum() {
        return sum;
    }

    public void reset() {
        sum = 0;
    }

    public long sumThenReset() {
        long old = sum;
        sum = 0;
        return old;
    }

    @Override
    public String toString() {
        return Long.toString(sum);
    }

    @Override
    public long longValue() {
        return sum;
    }

    @Override
    public int intValue() {
        return (int) sum;
    }

    @Override
    public float floatValue() {
        return sum;
    }

    @Override
    public double doubleValue() {
        return sum;
    }
}
