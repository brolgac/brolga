import java.util.random.RandomGenerator;

/**
 * Times the default Gaussian and exponential samplers of a {@code RandomGenerator} against the
 * simple alternatives: Marsaglia's polar method, and inversion of a uniform. Each mode prints a
 * checksum of the samples, so a run that did different work shows. The generator is SplitMix64.
 *
 * <p>usage: RandomSamplerBench gaussian|polar|exponential|inversion [samples]
 */
public class RandomSamplerBench {
    static final class Source implements RandomGenerator {
        long state = 20261211L;

        public long nextLong() {
            long z = (state += 0x9e3779b97f4a7c15L);
            z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
            z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
            return z ^ (z >>> 31);
        }
    }

    /** One normal sample from the polar method; the second value of each pair is not kept. */
    static double polar(RandomGenerator g) {
        double v1;
        double v2;
        double s;
        do {
            v1 = 2 * g.nextDouble() - 1;
            v2 = 2 * g.nextDouble() - 1;
            s = v1 * v1 + v2 * v2;
        } while (s >= 1 || s == 0);
        return v1 * StrictMath.sqrt(-2 * StrictMath.log(s) / s);
    }

    static double inversion(RandomGenerator g) {
        return -Math.log(1 - g.nextDouble());
    }

    static double sum;
    static double squares;
    static long hash;

    static void add(double x) {
        sum += x;
        squares += x * x;
        hash = hash * 31 + Double.doubleToRawLongBits(x);
    }

    public static void main(String[] args) {
        String mode = args[0];
        long n = args.length > 1 ? Long.parseLong(args[1]) : 200_000_000L;
        Source g = new Source();
        switch (mode) {
            case "gaussian" -> {
                for (long i = 0; i < n; i++) {
                    add(g.nextGaussian());
                }
            }
            case "polar" -> {
                for (long i = 0; i < n; i++) {
                    add(polar(g));
                }
            }
            case "exponential" -> {
                for (long i = 0; i < n; i++) {
                    add(g.nextExponential());
                }
            }
            case "inversion" -> {
                for (long i = 0; i < n; i++) {
                    add(inversion(g));
                }
            }
            default -> throw new IllegalArgumentException(mode);
        }
        System.out.println(mode + " mean=" + sum / n + " second moment=" + squares / n + " hash=" + hash);
    }
}
