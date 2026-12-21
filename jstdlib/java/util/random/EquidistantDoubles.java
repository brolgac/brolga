package java.util.random;

/**
 * The values of {@link RandomGenerator#equiDoubles}: every multiple of one power of two that
 * lies in an interval, each equally likely. The step is the smallest power of two for which all
 * those multiples are doubles, so the multiples are {@code (first + i) * step} for {@code i} from
 * 0 below {@code count}.
 */
final class EquidistantDoubles {
    private static final int SMALLEST_STEP_EXPONENT = -1074;
    private static final long MANTISSA_BITS = 0x000fffffffffffffL;

    private final double step;
    private final long first;
    private final long count;

    private EquidistantDoubles(double step, long first, long count) {
        this.step = step;
        this.first = first;
        this.count = count;
    }

    static EquidistantDoubles between(double left, double right, boolean leftIncluded,
            boolean rightIncluded) {
        if (!(Math.abs(left) <= Double.MAX_VALUE) || !(Math.abs(right) <= Double.MAX_VALUE)) {
            throw emptyOrInfinite();
        }
        double step = Math.scalb(1.0, stepExponent(Math.max(Math.abs(left), Math.abs(right))));
        long first = firstMultiple(left, leftIncluded, step);
        long last = lastMultiple(right, rightIncluded, step);
        long count = last - first + 1;
        if (count <= 0) {
            throw emptyOrInfinite();
        }
        return new EquidistantDoubles(step, first, count);
    }

    double next(RandomGenerator generator) {
        return (double) (first + generator.nextLong(count)) * step;
    }

    /**
     * The index of the first multiple of {@code step} inside the interval. The quotient is exact
     * unless it is too small to represent, which leaves only its sign.
     */
    private static long firstMultiple(double left, boolean included, double step) {
        double quotient = left / step;
        if (quotient == 0.0 && left != 0.0) {
            return left > 0 ? 1 : 0;
        }
        long index = (long) Math.ceil(quotient);
        return !included && index == quotient ? index + 1 : index;
    }

    /** The index of the last multiple of {@code step} inside the interval. */
    private static long lastMultiple(double right, boolean included, double step) {
        double quotient = right / step;
        if (quotient == 0.0 && right != 0.0) {
            return right > 0 ? 0 : -1;
        }
        long index = (long) Math.floor(quotient);
        return !included && index == quotient ? index - 1 : index;
    }

    /**
     * The exponent of the step for an interval whose end farthest from zero has magnitude
     * {@code largest}. A double has 53 significant bits, so a multiple below {@code largest}'s
     * power of two is exact down to two to the power of that exponent minus 52, or minus 53 when
     * {@code largest} is itself the power of two (the interval then reaches no further above it).
     */
    private static int stepExponent(double largest) {
        if (largest == 0.0) {
            return SMALLEST_STEP_EXPONENT;
        }
        boolean power = (Double.doubleToRawLongBits(largest) & MANTISSA_BITS) == 0;
        return Math.max(SMALLEST_STEP_EXPONENT, Math.getExponent(largest) - (power ? 53 : 52));
    }

    private static IllegalArgumentException emptyOrInfinite() {
        return new IllegalArgumentException(
                "the boundaries must be finite and the interval must not be empty");
    }
}
