package java.util.concurrent.atomic;

import java.io.Serializable;
import java.util.function.DoubleBinaryOperator;

/**
 * A running {@code double} value combined with a function, with the members and number
 * conversions the API documents.
 *
 * <p>The value is one plain field. The API lets the function run again when an update loses to
 * another thread; here that happens when the function, while it runs, lets another thread or
 * itself change the value, so every update is computed from the value it replaces. Two values are
 * the same when their bits are, so a function that turns zero into negative zero is seen to have
 * changed it.
 */
public class DoubleAccumulator extends Number implements Serializable {
    private final DoubleBinaryOperator function;
    private final double identity;
    private double value;

    public DoubleAccumulator(DoubleBinaryOperator accumulatorFunction, double identity) {
        this.function = accumulatorFunction;
        this.identity = identity;
        this.value = identity;
    }

    public void accumulate(double x) {
        while (true) {
            double old = value;
            double next = function.applyAsDouble(old, x);
            if (Double.doubleToRawLongBits(value) == Double.doubleToRawLongBits(old)) {
                value = next;
                return;
            }
        }
    }

    public double get() {
        return value;
    }

    public void reset() {
        value = identity;
    }

    public double getThenReset() {
        double old = value;
        value = identity;
        return old;
    }

    @Override
    public String toString() {
        return Double.toString(value);
    }

    @Override
    public double doubleValue() {
        return value;
    }

    @Override
    public long longValue() {
        return (long) value;
    }

    @Override
    public int intValue() {
        return (int) value;
    }

    @Override
    public float floatValue() {
        return (float) value;
    }
}
