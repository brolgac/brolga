package java.util.concurrent.atomic;

import java.io.Serializable;

/**
 * A running {@code double} sum, with the members and number conversions the API documents.
 *
 * <p>The sum is one plain field that starts at positive zero, so it is the sum of the added values
 * in the order of the calls. Each update is atomic because threads take turns and switch only in
 * blocking calls and callbacks, and none of these methods calls into program code.
 */
public class DoubleAdder extends Number implements Serializable {
    private double sum;

    public DoubleAdder() {
    }

    public void add(double x) {
        sum += x;
    }

    public double sum() {
        return sum;
    }

    public void reset() {
        sum = 0.0;
    }

    public double sumThenReset() {
        double old = sum;
        sum = 0.0;
        return old;
    }

    @Override
    public String toString() {
        return Double.toString(sum);
    }

    @Override
    public double doubleValue() {
        return sum;
    }

    @Override
    public long longValue() {
        return (long) sum;
    }

    @Override
    public int intValue() {
        return (int) sum;
    }

    @Override
    public float floatValue() {
        return (float) sum;
    }
}
