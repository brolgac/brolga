import java.util.Arrays;
import java.util.random.RandomGenerator;

/**
 * The distributions of the default {@code nextGaussian()} and {@code nextExponential()}.
 *
 * <p>The samplers need not return the JVM's values, only values with the documented
 * distribution, so this program prints one line per statistical check and nothing else: {@code
 * pass}, or {@code FAIL} with the statistic. The checks are the same on the JVM and here, and the
 * generator is a fixed-seed SplitMix64 written below, so each run is deterministic and cannot
 * flake. A correct sampler fails a check only when the fixed seeds happen to be unlucky, which has
 * probability {@link #FALSE_ALARM} for the whole program. The JVM passing them is the evidence
 * that they are fair.
 *
 * <p>The default sizes keep the unoptimized AddressSanitizer build inside its CPU limit. Arguments
 * of the form {@code stream=26 ks=24 forced=24} set the sizes of the three kinds of sample as
 * powers of two (stream at most 31, the other two at most 27, because those samples are sorted in
 * memory). The limits below do not depend on the size, so the false-alarm probabilities hold at
 * any size; larger samples resolve smaller errors. {@code scripts/random_run.py} runs the program
 * at large sizes.
 *
 * <p>The checks, with the probability that a correct sampler fails each:
 * <ul>
 * <li>Moments of 2^22 samples, as z-scores with {@code |z| <= 4.9} (9.6e-7 each): the normal's
 * mean, second to fourth moments, the share of positive samples and the lag-1 correlation; the
 * exponential's first three moments and lag-1 correlation.
 * <li>Tail counts over 2^22 samples, out to where the expected count is a few: the count above
 * each threshold against the exact probability, by the normal approximation to the binomial where
 * the variance is at least 400 ({@code |z| <= 4.9}) and by the exact Poisson distribution below
 * that (each side 1e-6).
 * <li>A chi-square test on fine bins of the same samples ({@code z <= 4.9} by the
 * Wilson-Hilferty approximation, about 5e-7).
 * <li>A Kolmogorov-Smirnov test of 2^20 samples against the exact CDF, {@code sqrt(n) D <= 3.0}.
 * The Dvoretzky-Kiefer-Wolfowitz inequality bounds the false alarm by 2 exp(-18) = 3e-8 for any
 * sample size.
 * <li>The slow paths. A scripted generator replaces the low byte of the first draw of each
 * sample with a byte that selects the overhang, the part of the density the 256 equal-area layers
 * leave out, so every sample takes the alias table, the wedges and the tail. The layers are
 * computed here from their definition, and the overhang's exact distribution follows from them.
 * 2^21 forced samples are tested by a chi-square on four bins per wedge, a Kolmogorov-Smirnov test
 * against the overhang's CDF, and a Kolmogorov-Smirnov test of the tail alone.
 * </ul>
 */
public class RandomDistributions {
    /** Seeds are fixed before any run and are not changed when a check fails. */
    static final long NORMAL_SEED = 20261211L;
    static final long EXPONENTIAL_SEED = 20261212L;
    static final long KS_NORMAL_SEED = 20261213L;
    static final long KS_EXPONENTIAL_SEED = 20261214L;
    static final long FORCED_NORMAL_SEED = 20261215L;
    static final long FORCED_EXPONENTIAL_SEED = 20261216L;

    /** The default sample sizes, as powers of two; the arguments below replace them. */
    static final int STREAM_BITS = 22;
    static final int KS_BITS = 20;
    static final int FORCED_BITS = 21;

    static long streamSize = 1L << STREAM_BITS;
    static int ksSize = 1 << KS_BITS;
    static int forcedSize = 1 << FORCED_BITS;

    /**
     * The chance that a correct sampler fails any of the 35 checks: ten z-tests at 9.6e-7, fifteen
     * tail counts at no more than 2e-6, four chi-square tests at 5e-7 and six Kolmogorov-Smirnov
     * tests at 3e-8 add up to 4.2e-5.
     */
    static final double FALSE_ALARM = 5e-5;

    static final double Z_LIMIT = 4.9;
    static final double KS_LIMIT = 3.0;
    static final double POISSON_LIMIT = 1e-6;

    static int failures;

    /** SplitMix64. {@code force} replaces the low byte of the next draw, once. */
    static final class Source implements RandomGenerator {
        long state;
        int force = -1;

        Source(long seed) {
            state = seed;
        }

        public long nextLong() {
            long z = (state += 0x9e3779b97f4a7c15L);
            z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
            z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
            z ^= z >>> 31;
            if (force >= 0) {
                z = (z & ~0xffL) | force;
                force = -1;
            }
            return z;
        }
    }

    static void check(String name, boolean ok, String detail) {
        System.out.println(name + ": " + (ok ? "pass" : "FAIL " + detail));
        if (!ok) {
            failures++;
        }
    }

    // The exact functions the checks compare with.

    /** erf by its Taylor series, for |x| below 2. */
    static double erfSeries(double x) {
        double sum = 0;
        double term = x;
        for (int n = 0; n < 80; n++) {
            sum += term / (2 * n + 1);
            term = -term * x * x / (n + 1);
        }
        return 2 / Math.sqrt(Math.PI) * sum;
    }

    /** erfc by its continued fraction, for x of 2 or more. */
    static double erfcFraction(double x) {
        double tail = x;
        for (int k = 80; k >= 1; k--) {
            tail = x + (k / 2.0) / tail;
        }
        return Math.exp(-x * x) / Math.sqrt(Math.PI) / tail;
    }

    static double erfc(double x) {
        return x < 2 ? 1 - erfSeries(x) : erfcFraction(x);
    }

    /** P(|Z| > x) for a standard normal Z, x not negative. */
    static double normalTail(double x) {
        return erfc(x / Math.sqrt(2));
    }

    static double[] lnFactorial = new double[8192];

    static {
        for (int i = 2; i < lnFactorial.length; i++) {
            lnFactorial[i] = lnFactorial[i - 1] + Math.log(i);
        }
    }

    /** The probabilities P(X <= count) and P(X >= count) for X Poisson with the given mean. */
    static double[] poisson(double mean, int count) {
        double below = 0;
        double above = 0;
        for (int k = 0; k < lnFactorial.length; k++) {
            double p = Math.exp(-mean + k * Math.log(mean) - lnFactorial[k]);
            if (k <= count) {
                below += p;
            }
            if (k >= count) {
                above += p;
            }
        }
        return new double[] {below, above};
    }

    /** Checks a count against the binomial it should come from. */
    static void checkCount(String name, long count, long n, double p) {
        double mean = n * p;
        double variance = n * p * (1 - p);
        if (variance >= 400) {
            double z = (count - mean) / Math.sqrt(variance);
            check(name, Math.abs(z) <= Z_LIMIT, "z=" + z);
        } else {
            double[] tails = poisson(mean, (int) count);
            check(name, tails[0] >= POISSON_LIMIT && tails[1] >= POISSON_LIMIT,
                    "count=" + count + " mean=" + mean);
        }
    }

    /** The standard normal deviate that a chi-square statistic with df degrees of freedom matches. */
    static double chiSquareZ(double chi, int df) {
        double a = 2.0 / (9 * df);
        return (Math.cbrt(chi / df) - (1 - a)) / Math.sqrt(a);
    }

    interface Cdf {
        double at(double x);
    }

    /**
     * sqrt(n) times the largest gap between the empirical CDF of {@code sorted} and {@code cdf},
     * measured at every 16th sample. A maximum over fewer points is never larger than the full
     * statistic, so the Dvoretzky-Kiefer-Wolfowitz bound still holds, and the exact CDF is evaluated
     * a sixteenth as often.
     */
    static double ks(double[] sorted, int n, Cdf cdf) {
        double d = 0;
        for (int i = 0; i < n; i += 16) {
            double f = cdf.at(sorted[i]);
            d = Math.max(d, Math.max((i + 1.0) / n - f, f - (double) i / n));
        }
        return d * Math.sqrt(n);
    }

    static void checkMoment(String name, double sum, long n, double expected, double variance) {
        double z = (sum / n - expected) * Math.sqrt(n / variance);
        check(name, Math.abs(z) <= Z_LIMIT, "z=" + z);
    }

    static int bits(String arg, String name, int max) {
        int bits = Integer.parseInt(arg.substring(name.length() + 1));
        if (bits < 10 || bits > max) {
            throw new IllegalArgumentException(name + " must be from 10 to " + max + ": " + arg);
        }
        return bits;
    }

    public static void main(String[] args) {
        for (String arg : args) {
            if (arg.startsWith("stream=")) {
                streamSize = 1L << bits(arg, "stream", 31);
            } else if (arg.startsWith("ks=")) {
                ksSize = 1 << bits(arg, "ks", 27);
            } else if (arg.startsWith("forced=")) {
                forcedSize = 1 << bits(arg, "forced", 27);
            } else {
                throw new IllegalArgumentException("unknown argument " + arg);
            }
        }
        normalStream();
        exponentialStream();
        kolmogorovNormal();
        kolmogorovExponential();
        forcedOverhang(true);
        forcedOverhang(false);
        if (failures > 0) {
            System.exit(1);
        }
    }

    // The stream checks.

    static final double[] NORMAL_THRESHOLDS = {1, 2, 3, 3.5, 4, 4.5, 5};
    static final int NORMAL_BINS = 80;
    static final double NORMAL_BIN_WIDTH = 0.05;

    static void normalStream() {
        Source g = new Source(NORMAL_SEED);
        long n = streamSize;
        double s1 = 0;
        double s2 = 0;
        double s3 = 0;
        double s4 = 0;
        double lag = 0;
        long positive = 0;
        long[] above = new long[NORMAL_THRESHOLDS.length];
        long[] bins = new long[NORMAL_BINS + 1];
        double previous = g.nextGaussian();
        for (long i = 0; i < n; i++) {
            double x = g.nextGaussian();
            double x2 = x * x;
            s1 += x;
            s2 += x2;
            s3 += x2 * x;
            s4 += x2 * x2;
            lag += previous * x;
            previous = x;
            if (x > 0) {
                positive++;
            }
            double a = Math.abs(x);
            for (int k = 0; k < above.length && a > NORMAL_THRESHOLDS[k]; k++) {
                above[k]++;
            }
            int bin = (int) (a / NORMAL_BIN_WIDTH);
            bins[Math.min(bin, NORMAL_BINS)]++;
        }
        checkMoment("normal mean", s1, n, 0, 1);
        checkMoment("normal second moment", s2, n, 1, 2);
        checkMoment("normal third moment", s3, n, 0, 15);
        checkMoment("normal fourth moment", s4, n, 3, 96);
        double zSign = (positive - n / 2.0) / Math.sqrt(n / 4.0);
        check("normal sign", Math.abs(zSign) <= Z_LIMIT, "z=" + zSign);
        double zLag = lag / Math.sqrt(n);
        check("normal lag-1 correlation", Math.abs(zLag) <= Z_LIMIT, "z=" + zLag);
        for (int k = 0; k < above.length; k++) {
            checkCount("normal beyond " + NORMAL_THRESHOLDS[k], above[k], n, normalTail(NORMAL_THRESHOLDS[k]));
        }
        double chi = 0;
        for (int b = 0; b <= NORMAL_BINS; b++) {
            double lo = b * NORMAL_BIN_WIDTH;
            double p = b == NORMAL_BINS ? normalTail(lo) : normalTail(lo) - normalTail(lo + NORMAL_BIN_WIDTH);
            double expected = n * p;
            chi += (bins[b] - expected) * (bins[b] - expected) / expected;
        }
        double z = chiSquareZ(chi, NORMAL_BINS);
        check("normal bins", z <= Z_LIMIT, "z=" + z);
    }

    static final double[] EXPONENTIAL_THRESHOLDS = {1, 2, 4, 6, 8, 10, 12, 14};
    static final int EXPONENTIAL_BINS = 120;
    static final double EXPONENTIAL_BIN_WIDTH = 0.1;

    static void exponentialStream() {
        Source g = new Source(EXPONENTIAL_SEED);
        long n = streamSize;
        double s1 = 0;
        double s2 = 0;
        double s3 = 0;
        double lag = 0;
        long[] above = new long[EXPONENTIAL_THRESHOLDS.length];
        long[] bins = new long[EXPONENTIAL_BINS + 1];
        double previous = g.nextExponential();
        for (long i = 0; i < n; i++) {
            double x = g.nextExponential();
            s1 += x;
            s2 += x * x;
            s3 += x * x * x;
            lag += (previous - 1) * (x - 1);
            previous = x;
            for (int k = 0; k < above.length && x > EXPONENTIAL_THRESHOLDS[k]; k++) {
                above[k]++;
            }
            bins[Math.min((int) (x / EXPONENTIAL_BIN_WIDTH), EXPONENTIAL_BINS)]++;
        }
        checkMoment("exponential mean", s1, n, 1, 1);
        checkMoment("exponential second moment", s2, n, 2, 20);
        checkMoment("exponential third moment", s3, n, 6, 684);
        double zLag = lag / Math.sqrt(n);
        check("exponential lag-1 correlation", Math.abs(zLag) <= Z_LIMIT, "z=" + zLag);
        for (int k = 0; k < above.length; k++) {
            checkCount("exponential beyond " + EXPONENTIAL_THRESHOLDS[k], above[k], n,
                    Math.exp(-EXPONENTIAL_THRESHOLDS[k]));
        }
        double chi = 0;
        for (int b = 0; b <= EXPONENTIAL_BINS; b++) {
            double lo = b * EXPONENTIAL_BIN_WIDTH;
            double p = b == EXPONENTIAL_BINS ? Math.exp(-lo)
                    : Math.exp(-lo) - Math.exp(-(lo + EXPONENTIAL_BIN_WIDTH));
            double expected = n * p;
            chi += (bins[b] - expected) * (bins[b] - expected) / expected;
        }
        double z = chiSquareZ(chi, EXPONENTIAL_BINS);
        check("exponential bins", z <= Z_LIMIT, "z=" + z);
    }

    static void kolmogorovNormal() {
        Source g = new Source(KS_NORMAL_SEED);
        double[] sample = new double[ksSize];
        for (int i = 0; i < ksSize; i++) {
            sample[i] = g.nextGaussian();
        }
        Arrays.sort(sample);
        // The CDF of a standard normal: half the mass of |Z| below x, on either side of 0.
        double d = ks(sample, ksSize, x -> x < 0 ? normalTailOneSided(-x) : 1 - normalTailOneSided(x));
        check("normal Kolmogorov-Smirnov", d <= KS_LIMIT, "sqrt(n)D=" + d);
    }

    static double normalTailOneSided(double x) {
        return normalTail(x) / 2;
    }

    static void kolmogorovExponential() {
        Source g = new Source(KS_EXPONENTIAL_SEED);
        double[] sample = new double[ksSize];
        for (int i = 0; i < ksSize; i++) {
            sample[i] = g.nextExponential();
        }
        Arrays.sort(sample);
        double d = ks(sample, ksSize, x -> -Math.expm1(-x));
        check("exponential Kolmogorov-Smirnov", d <= KS_LIMIT, "sqrt(n)D=" + d);
    }

    // The slow paths.

    interface Density {
        double at(double x);
    }

    static final double LAYER_AREA = 1.0 / 256;

    /**
     * The lengths of the layers, widest first, from the definition: the layer that spans the heights
     * from the previous layer's top to its own has area 1/256 under the density, and the length x
     * of its rectangle solves x * (density(x) - previous top) = 1/256, taking the larger root.
     * The count ends where no root exists.
     */
    static double[] layers(Density density, double start) {
        double[] lengths = new double[256];
        int count = 0;
        double previousTop = 0;
        double limit = start;
        while (true) {
            final double top = previousTop;
            Density area = x -> x * (density.at(x) - top);
            double lo = 0;
            double hi = limit;
            for (int i = 0; i < 200; i++) {
                double third = (hi - lo) / 3;
                if (area.at(lo + third) < area.at(hi - third)) {
                    lo += third;
                } else {
                    hi -= third;
                }
            }
            double peak = (lo + hi) / 2;
            if (area.at(peak) < LAYER_AREA) {
                return Arrays.copyOf(lengths, count);
            }
            lo = peak;
            hi = limit;
            for (int i = 0; i < 200; i++) {
                double mid = (lo + hi) / 2;
                if (area.at(mid) >= LAYER_AREA) {
                    lo = mid;
                } else {
                    hi = mid;
                }
            }
            lengths[count++] = (lo + hi) / 2;
            previousTop = density.at(lengths[count - 1]);
            limit = lengths[count - 1];
        }
    }

    static void forcedOverhang(boolean normal) {
        String name = normal ? "normal" : "exponential";
        Density density = normal ? x -> Math.sqrt(2 / Math.PI) * Math.exp(-x * x / 2) : x -> Math.exp(-x);
        double[] lengths = layers(density, normal ? 12 : 40);
        int expectedLayers = normal ? 253 : 252;
        check(name + " layers", lengths.length == expectedLayers, "count=" + lengths.length);
        // The tail of the whole density, and the overhang's tail above x.
        Cdf tail = normal ? RandomDistributions::normalTail : x -> Math.exp(-x);
        double mass = 1 - lengths.length * LAYER_AREA;
        Cdf overhangAbove = x -> {
            double rectangles = 0;
            for (double length : lengths) {
                rectangles += LAYER_AREA * Math.max(0, 1 - x / length);
            }
            return (tail.at(x) - rectangles) / mass;
        };
        Source g = new Source(normal ? FORCED_NORMAL_SEED : FORCED_EXPONENTIAL_SEED);
        int firstSlow = lengths.length;
        double[] sample = new double[forcedSize];
        for (int i = 0; i < forcedSize; i++) {
            g.force = firstSlow + i % (256 - firstSlow);
            sample[i] = Math.abs(normal ? g.nextGaussian() : g.nextExponential());
        }
        // Bins: the cap below the last layer in eight parts, each wedge in four, and the tail past
        // the first layer. A wedge holds under 1/250 of the overhang, so the parts also show a
        // wedge whose points follow the wrong shape.
        double[] edges = new double[lengths.length + 1];
        edges[0] = 0;
        for (int i = 0; i < lengths.length; i++) {
            edges[i + 1] = lengths[lengths.length - 1 - i];
        }
        double[] cuts = new double[8 + 4 * (lengths.length - 1) + 1];
        int cut = 0;
        for (int i = 0; i < lengths.length; i++) {
            int parts = i == 0 ? 8 : 4;
            for (int k = 0; k < parts; k++) {
                cuts[cut++] = edges[i] + (edges[i + 1] - edges[i]) * k / parts;
            }
        }
        cuts[cut++] = edges[lengths.length];
        long[] counts = new long[cuts.length + 1];
        for (double x : sample) {
            int lo = 0;
            int hi = cuts.length;
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (x < cuts[mid]) {
                    hi = mid;
                } else {
                    lo = mid + 1;
                }
            }
            counts[lo]++;
        }
        // counts[b] holds the samples from cuts[b - 1] up to cuts[b]; the first bin starts at 0 and
        // the last, the tail, has no end. Neighbouring bins merge until each expects 200 samples.
        double chi = 0;
        int bins = 0;
        double expectedSum = 0;
        long countSum = 0;
        for (int b = 0; b <= cuts.length; b++) {
            double from = b == 0 ? 0 : cuts[b - 1];
            double p = overhangAbove.at(from) - (b == cuts.length ? 0 : overhangAbove.at(cuts[b]));
            expectedSum += forcedSize * p;
            countSum += counts[b];
            if (expectedSum >= 200 || b == cuts.length) {
                chi += (countSum - expectedSum) * (countSum - expectedSum) / expectedSum;
                bins++;
                expectedSum = 0;
                countSum = 0;
            }
        }
        double z = chiSquareZ(chi, bins - 1);
        check(name + " overhang bins", z <= Z_LIMIT, "z=" + z + " bins=" + bins);
        Arrays.sort(sample);
        double d = ks(sample, forcedSize, x -> 1 - overhangAbove.at(x));
        check(name + " overhang Kolmogorov-Smirnov", d <= KS_LIMIT, "sqrt(n)D=" + d);
        // Past the widest layer's length only the tail piece produces samples.
        double edge = lengths[0];
        int from = Arrays.binarySearch(sample, edge);
        from = from < 0 ? -from - 1 : from;
        double[] beyond = Arrays.copyOfRange(sample, from, forcedSize);
        double base = tail.at(edge);
        double dTail = ks(beyond, beyond.length, x -> 1 - tail.at(x) / base);
        check(name + " tail Kolmogorov-Smirnov", dTail <= KS_LIMIT, "sqrt(n)D=" + dTail + " n=" + beyond.length);
    }
}
