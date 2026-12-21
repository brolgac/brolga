import java.util.Random;
import java.util.function.DoubleBinaryOperator;
import java.util.function.DoubleUnaryOperator;

/**
 * Times the twelve fdlibm-backed StrictMath functions, for comparing builds before and after the
 * port. Each function runs over 2^16 seeded inputs in its main range, ROUNDS times; the line
 * printed per function is the fastest round's time per call in nanoseconds, plus a checksum so
 * no call can be skipped.
 *
 * Usage: StrictMathBench [ROUNDS]
 */
public class StrictMathBench {
    static final int SIZE = 1 << 16;
    static int rounds;

    static double[] inputs(String name, double lo, double hi) {
        Random r = new Random(name.hashCode());
        double[] xs = new double[SIZE];
        for (int i = 0; i < SIZE; i++) xs[i] = lo + (hi - lo) * r.nextDouble();
        return xs;
    }

    static void report(String name, long best, double sum) {
        System.out.printf("%-6s %7.2f ns/call  checksum %x%n", name, best / (double) SIZE, Double.doubleToLongBits(sum));
    }

    static void unary(String name, double lo, double hi, DoubleUnaryOperator f) {
        double[] xs = inputs(name, lo, hi);
        long best = Long.MAX_VALUE;
        double sum = 0;
        for (int k = 0; k < rounds; k++) {
            long t = System.nanoTime();
            for (double x : xs) sum += f.applyAsDouble(x);
            best = Math.min(best, System.nanoTime() - t);
        }
        report(name, best, sum);
    }

    static void binary(String name, double lo, double hi, DoubleBinaryOperator f) {
        double[] xs = inputs(name, lo, hi), ys = inputs(name + "y", lo, hi);
        long best = Long.MAX_VALUE;
        double sum = 0;
        for (int k = 0; k < rounds; k++) {
            long t = System.nanoTime();
            for (int i = 0; i < SIZE; i++) sum += f.applyAsDouble(xs[i], ys[i]);
            best = Math.min(best, System.nanoTime() - t);
        }
        report(name, best, sum);
    }

    public static void main(String[] args) {
        rounds = args.length > 0 ? Integer.parseInt(args[0]) : 50;
        unary("sin", -10, 10, StrictMath::sin);
        unary("cos", -10, 10, StrictMath::cos);
        unary("tan", -10, 10, StrictMath::tan);
        unary("log", 0, 1000, StrictMath::log);
        unary("log10", 0, 1000, StrictMath::log10);
        unary("log1p", -0.5, 1000, StrictMath::log1p);
        unary("sinh", -20, 20, StrictMath::sinh);
        unary("cosh", -20, 20, StrictMath::cosh);
        unary("tanh", -5, 5, StrictMath::tanh);
        unary("cbrt", -1000, 1000, StrictMath::cbrt);
        binary("atan2", -10, 10, StrictMath::atan2);
        binary("hypot", -1000, 1000, StrictMath::hypot);
    }
}
