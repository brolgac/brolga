import java.util.Arrays;
import java.util.Random;
import java.util.Spliterator;
import java.util.random.RandomGenerator;
import java.util.stream.BaseStream;
import java.util.stream.DoubleStream;
import java.util.stream.IntStream;
import java.util.stream.LongStream;

/**
 * The defaults a {@code RandomGenerator} gets for Gaussian and exponential values, its sized
 * streams, the equidistributed double stream, and choosing an algorithm by name. The generator is
 * our own, so its sequence is the same on every run. The values the Gaussian and exponential
 * samplers return are not compared: the fixture RandomDistributions tests their distributions.
 */
public class RandomGeneratorDefaults {
    /** SplitMix64 that counts how many longs it has handed out. */
    static final class Counting implements RandomGenerator {
        long state;
        int draws;

        Counting(long seed) {
            state = seed;
        }

        public long nextLong() {
            draws++;
            long z = (state += 0x9e3779b97f4a7c15L);
            z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
            z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
            return z ^ (z >>> 31);
        }
    }

    /** Hands out the longs it was given, then starts again from the first. */
    static class Fixed implements RandomGenerator {
        final long[] values;
        int next;

        Fixed(long... values) {
            this.values = values;
        }

        public long nextLong() {
            return values[next++ % values.length];
        }
    }

    static long mix(long hash, double value) {
        long bits = Double.doubleToRawLongBits(value);
        return (hash ^ bits) * 0x100000001b3L + (bits >>> 29);
    }

    public static void main(String[] args) {
        sampling();
        scaledGaussian();
        sizedStreams();
        overriddenGaussian();
        equiDoubles();
        equiDoubleBounds();
        chosenByName();
    }

    /** The sampling methods draw from the generator, and use nothing else. */
    static void sampling() {
        for (long seed : new long[] {1, 42, 7}) {
            Counting g = new Counting(seed);
            Counting before = new Counting(seed);
            double gaussian = g.nextGaussian();
            double exponential = g.nextExponential();
            System.out.println("draws " + (g.draws >= 2) + " " + (before.draws == 0) + " "
                    + !Double.isNaN(gaussian) + " " + (exponential >= 0));
        }
        long sameSequence = 0;
        for (long seed = 0; seed < 2000; seed++) {
            Counting a = new Counting(seed);
            Counting b = new Counting(seed);
            if (a.nextGaussian() == b.nextGaussian() && a.nextExponential() == b.nextExponential()
                    && a.draws == b.draws) {
                sameSequence++;
            }
        }
        System.out.println("a seed gives one sequence " + sameSequence);
    }

    static boolean same(double a, double b) {
        return Double.doubleToLongBits(a) == Double.doubleToLongBits(b);
    }

    static void scaledGaussian() {
        double[][] cases = {{10, 2}, {-5, 0.5}, {0, 0}, {1, Double.POSITIVE_INFINITY},
            {Double.POSITIVE_INFINITY, 1}, {3, 1e-300}, {-0.0, 1}};
        for (double[] c : cases) {
            Counting scaled = new Counting(99);
            Counting plain = new Counting(99);
            double expected = c[0] + c[1] * plain.nextGaussian();
            System.out.println("scaled " + c[0] + " " + c[1] + " "
                    + same(scaled.nextGaussian(c[0], c[1]), expected) + " " + (scaled.draws == plain.draws));
        }
        Counting g = new Counting(99);
        int before = g.draws;
        try {
            g.nextGaussian(0, -1);
        } catch (IllegalArgumentException e) {
            System.out.println("negative deviation: " + e.getMessage() + " draws=" + (g.draws - before));
        }
        try {
            g.nextGaussian(0, Double.NaN);
            System.out.println("nan deviation accepted");
        } catch (IllegalArgumentException e) {
            System.out.println("nan deviation: " + e.getMessage());
        }
    }

    /** A sized stream of a generator that only draws longs is not sized: it draws when it is counted. */
    static void sizedStreams() {
        for (int kind = 0; kind < 6; kind++) {
            Counting s = new Counting(1);
            BaseStream<?, ?> stream = sized(s, kind);
            Spliterator<?> sp = stream.spliterator();
            System.out.println("sized " + kind + " characteristics=" + sp.characteristics() + " exact="
                    + sp.getExactSizeIfKnown() + " estimate=" + sp.estimateSize() + " draws=" + s.draws);
            Counting c = new Counting(1);
            long count = count(sized(c, kind));
            System.out.println("  count=" + count + " draws=" + c.draws);
            Counting l = new Counting(1);
            System.out.println("  limited count=" + limit(sized(l, kind), 3) + " draws=" + l.draws);
            Counting k = new Counting(1);
            System.out.println("  skipped count=" + skip(sized(k, kind), 2) + " draws=" + k.draws);
        }
        Counting lazy = new Counting(1);
        lazy.ints(5);
        lazy.longs(5, 0, 9);
        lazy.doubles(5);
        System.out.println("sized streams are lazy draws=" + lazy.draws);
        System.out.println("ints " + Arrays.toString(new Counting(5).ints(4).toArray()) + " "
                + Arrays.toString(new Counting(5).ints(4, 10, 20).toArray()));
        System.out.println("longs " + Arrays.toString(new Counting(5).longs(3).toArray()) + " "
                + Arrays.toString(new Counting(5).longs(3, -50, 50).toArray()));
        System.out.println("doubles " + Arrays.toString(new Counting(5).doubles(3).toArray()) + " "
                + Arrays.toString(new Counting(5).doubles(3, 1, 2).toArray()));
        System.out.println("unsized characteristics=" + new Counting(1).ints().spliterator().characteristics()
                + " " + new Counting(1).longs().spliterator().characteristics() + " "
                + new Counting(1).doubles().spliterator().characteristics());
        for (long size : new long[] {-1, Long.MIN_VALUE}) {
            for (int kind = 0; kind < 6; kind++) {
                try {
                    sized(new Counting(1), kind, size);
                    System.out.println("size " + size + " accepted");
                } catch (IllegalArgumentException e) {
                    System.out.println("size " + size + " kind " + kind + ": " + e.getMessage());
                }
            }
        }
        try {
            new Counting(1).ints(5, 3, 3);
        } catch (IllegalArgumentException e) {
            System.out.println("empty range: " + e.getMessage());
        }
        try {
            new Counting(1).ints(-1, 3, 3);
        } catch (IllegalArgumentException e) {
            System.out.println("negative size and empty range: " + e.getMessage());
        }
        Random random = new Random(1);
        Spliterator<?> sp = random.ints(10).spliterator();
        long before = random.nextLong();
        random = new Random(1);
        long counted = random.longs(10).count();
        System.out.println("Random is sized: exact=" + sp.getExactSizeIfKnown() + " count=" + counted
                + " next==first " + (random.nextLong() == before));
    }

    static BaseStream<?, ?> sized(RandomGenerator g, int kind) {
        return sized(g, kind, 10);
    }

    static BaseStream<?, ?> sized(RandomGenerator g, int kind, long size) {
        return switch (kind) {
            case 0 -> g.ints(size);
            case 1 -> g.ints(size, 0, 5);
            case 2 -> g.longs(size);
            case 3 -> g.longs(size, 0, 5);
            case 4 -> g.doubles(size);
            default -> g.doubles(size, 0, 1);
        };
    }

    static long count(BaseStream<?, ?> stream) {
        return stream instanceof IntStream i ? i.count()
                : stream instanceof LongStream l ? l.count() : ((DoubleStream) stream).count();
    }

    static long limit(BaseStream<?, ?> stream, long n) {
        return stream instanceof IntStream i ? i.limit(n).count()
                : stream instanceof LongStream l ? l.limit(n).count() : ((DoubleStream) stream).limit(n).count();
    }

    static long skip(BaseStream<?, ?> stream, long n) {
        return stream instanceof IntStream i ? i.skip(n).count()
                : stream instanceof LongStream l ? l.skip(n).count() : ((DoubleStream) stream).skip(n).count();
    }

    static void overriddenGaussian() {
        RandomGenerator g = new Fixed(12345L) {
            public double nextGaussian() {
                return 7.0;
            }
        };
        // The scaled form uses the default sampler, not the override.
        double expected = 3 + 2 * new Fixed(12345L).nextGaussian();
        System.out.println("override " + g.nextGaussian() + " " + same(g.nextGaussian(3, 2), expected));
    }

    static void equiDoubles() {
        double[][] bounds = {
            {0, 1}, {0, 1}, {0, 1}, {0, 1}, {-1, 1}, {1, 2}, {0.5, 1}, {1, 1}, {-0.0, 0.0},
            {0, Double.MIN_VALUE}, {-Double.MAX_VALUE, Double.MAX_VALUE}, {1e-300, 3e-300},
            {-3.5, 12.25}, {100, 100.5}, {0.1, 0.2}, {-1, 0}, {1.0 - 0x1.0p-53, 1.0},
        };
        boolean[][] flags = {
            {true, false}, {true, true}, {false, true}, {false, false}, {true, true}, {true, false},
            {false, true}, {true, true}, {true, true}, {true, true}, {true, true}, {false, false},
            {true, false}, {true, true}, {false, false}, {true, true}, {true, true},
        };
        for (int i = 0; i < bounds.length; i++) {
            Counting g = new Counting(1000 + i);
            double[] values = g.equiDoubles(bounds[i][0], bounds[i][1], flags[i][0], flags[i][1])
                    .limit(6).toArray();
            StringBuilder line = new StringBuilder();
            for (double v : values) {
                line.append(v).append(' ');
            }
            System.out.println("equi " + bounds[i][0] + ".." + bounds[i][1] + " " + flags[i][0] + ","
                    + flags[i][1] + " " + line + "draws=" + g.draws);
        }
        Counting g = new Counting(5);
        DoubleStream stream = g.equiDoubles(0, 1, true, false);
        System.out.println("equi lazy draws=" + g.draws + " count=" + stream.limit(100).count()
                + " draws=" + g.draws);
        long hash = 0;
        g = new Counting(6);
        for (double v : g.equiDoubles(-2, 3, true, true).limit(200_000).toArray()) {
            hash = mix(hash, v);
        }
        System.out.println("equi hash=" + hash + " draws=" + g.draws);
    }

    static void equiDoubleBounds() {
        double[][] bad = {
            {Double.NaN, 1}, {0, Double.POSITIVE_INFINITY}, {Double.NEGATIVE_INFINITY, 0}, {1, 0},
            {1, 1}, {0, 0},
        };
        boolean[][] flags = {
            {true, true}, {true, true}, {true, true}, {true, true}, {true, false}, {false, true},
        };
        for (int i = 0; i < bad.length; i++) {
            try {
                new Counting(1).equiDoubles(bad[i][0], bad[i][1], flags[i][0], flags[i][1]);
                System.out.println("equi accepted " + bad[i][0] + ".." + bad[i][1]);
            } catch (IllegalArgumentException e) {
                System.out.println("equi " + bad[i][0] + ".." + bad[i][1] + ": " + e.getMessage());
            }
        }
        try {
            new Counting(1).equiDoubles(-0.0, 0.0, false, false);
        } catch (IllegalArgumentException e) {
            System.out.println("equi empty: " + e.getMessage());
        }
    }

    static void chosenByName() {
        RandomGenerator random = RandomGenerator.of("Random");
        System.out.println("Random " + (random instanceof Random) + " " + (random.nextInt(10) < 10));
        for (String name : new String[] {"", "random", "NoSuchGenerator", "L64X128MixRandom "}) {
            try {
                RandomGenerator.of(name);
                System.out.println("of(" + name + ") returned");
            } catch (IllegalArgumentException e) {
                System.out.println("of(" + name + "): " + e.getMessage());
            }
        }
        try {
            RandomGenerator.of(null);
        } catch (NullPointerException e) {
            System.out.println("of(null) refused");
        }
    }
}
