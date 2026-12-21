import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.Random;
import java.util.random.RandomGenerator;

/** java.util.Random's documented generator, its bounded variants, and Collections.shuffle. */
public class RandomSequences {
    interface Step {
        Object run();
    }

    static void show(String label, Step step) {
        try {
            System.out.println(label + ": " + step.run());
        } catch (RuntimeException e) {
            System.out.println(label + ": " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    static void bigIntegers(long[] seeds) {
        int[] lengths = {0, 1, 2, 7, 8, 9, 12, 16, 31, 32, 33, 63, 64, 65, 80, 127, 128, 129, 521};
        for (long seed : seeds) {
            Random r = new Random(seed);
            StringBuilder sb = new StringBuilder("big integers " + seed + ":");
            for (int bits : lengths) {
                sb.append(' ').append(new BigInteger(bits, r).toString(16));
            }
            System.out.println(sb.append(" next=").append(r.nextInt()));
        }
        Random counting = new Random() {
            @Override
            public void nextBytes(byte[] bytes) {
                System.out.println("nextBytes " + bytes.length);
                for (int i = 0; i < bytes.length; i++) {
                    bytes[i] = (byte) (0xA1 + i);
                }
            }
        };
        for (int bits : new int[] {0, 1, 9, 33, 65}) {
            System.out.println("big integer from bytes " + bits + ": " + new BigInteger(bits, counting).toString(16));
        }
        show("big integer negative length", () -> new BigInteger(-1, new Random(1)));
    }

    /** Ranges whose width overflows, ordinary ones beside them, and what each form refuses. */
    static void wideRanges() {
        double max = Double.MAX_VALUE;
        float fmax = Float.MAX_VALUE;
        double[][] ranges = {{-max, max}, {-max, max / 2}, {-max / 2, max}, {-1e308, 1e308}, {-max, 1e300}, {-9e307, 9e307}, {-1, 1}};
        float[][] floats = {{-fmax, fmax}, {-fmax, fmax / 2}, {-fmax / 2, fmax}, {-3e38f, 3e38f}, {-fmax, 1e30f}, {-1.7e38f, 1.7e38f}, {-1, 1}};
        long[] draws = {0L, -1L, Long.MIN_VALUE, Long.MAX_VALUE, 0x123456789abcdef0L, 0xfedcba9876543210L};
        for (int i = 0; i < ranges.length; i++) {
            double[] d = ranges[i];
            float[] f = floats[i];
            Random r = new Random(7);
            StringBuilder doubles = new StringBuilder("wide double " + i + ":");
            StringBuilder singles = new StringBuilder("wide float " + i + ":");
            for (int n = 0; n < 4; n++) {
                doubles.append(' ').append(r.nextDouble(d[0], d[1]));
                singles.append(' ').append(r.nextFloat(f[0], f[1]));
            }
            for (long draw : draws) {
                RandomGenerator fixed = () -> draw;
                doubles.append(' ').append(fixed.nextDouble(d[0], d[1]));
                singles.append(' ').append(fixed.nextFloat(f[0], f[1]));
            }
            System.out.println(doubles);
            System.out.println(singles);
        }
        double[][] refused = {{Double.NEGATIVE_INFINITY, 0}, {0, Double.POSITIVE_INFINITY}, {Double.NaN, 1}, {0, Double.NaN}, {1, 1}, {max, -max}};
        for (double[] d : refused) {
            show("double range " + d[0] + " " + d[1], () -> new Random(1).nextDouble(d[0], d[1]));
            show("float range " + d[0] + " " + d[1], () -> new Random(1).nextFloat((float) d[0], (float) d[1]));
        }
    }

    public static void main(String[] args) {
        wideRanges();
        long[] seeds = {0L, 1L, 42L, -1L, 0x5DEECE66DL, Long.MIN_VALUE, 123456789012345L};
        for (long seed : seeds) {
            Random r = new Random(seed);
            StringBuilder sb = new StringBuilder("seed " + seed + ":");
            sb.append(" int=").append(r.nextInt());
            sb.append(" long=").append(r.nextLong());
            sb.append(" bool=").append(r.nextBoolean());
            sb.append(" float=").append(r.nextFloat());
            sb.append(" double=").append(r.nextDouble());
            sb.append(" gauss=").append(r.nextGaussian()).append(',').append(r.nextGaussian());
            byte[] bytes = new byte[7];
            r.nextBytes(bytes);
            sb.append(" bytes=").append(Arrays.toString(bytes));
            System.out.println(sb);
        }

        Random r = new Random(7);
        int[] bounds = {1, 2, 3, 7, 16, 100, 1 << 30, (1 << 30) + 1, Integer.MAX_VALUE};
        for (int bound : bounds) {
            StringBuilder sb = new StringBuilder("nextInt(" + bound + "):");
            for (int i = 0; i < 6; i++) {
                sb.append(' ').append(r.nextInt(bound));
            }
            System.out.println(sb);
        }

        int[][] intRanges = {{0, 10}, {-5, 5}, {3, 4}, {0, 1 << 20}, {Integer.MIN_VALUE, Integer.MAX_VALUE},
                {-1000000000, 2000000000}, {Integer.MIN_VALUE, 0}};
        for (int[] range : intRanges) {
            StringBuilder sb = new StringBuilder("nextInt(" + range[0] + "," + range[1] + "):");
            for (int i = 0; i < 6; i++) {
                sb.append(' ').append(r.nextInt(range[0], range[1]));
            }
            System.out.println(sb);
        }

        long[] longBounds = {1L, 10L, 1L << 40, (1L << 40) + 3, Long.MAX_VALUE};
        for (long bound : longBounds) {
            StringBuilder sb = new StringBuilder("nextLong(" + bound + "):");
            for (int i = 0; i < 5; i++) {
                sb.append(' ').append(r.nextLong(bound));
            }
            System.out.println(sb);
        }
        long[][] longRanges = {{-10L, 10L}, {Long.MIN_VALUE, Long.MAX_VALUE}, {0L, 1L << 62},
                {-(1L << 62), 3L << 61}};
        for (long[] range : longRanges) {
            StringBuilder sb = new StringBuilder("nextLong(" + range[0] + "," + range[1] + "):");
            for (int i = 0; i < 5; i++) {
                sb.append(' ').append(r.nextLong(range[0], range[1]));
            }
            System.out.println(sb);
        }

        StringBuilder doubles = new StringBuilder("doubles:");
        for (int i = 0; i < 4; i++) {
            doubles.append(' ').append(r.nextDouble(10.0)).append(' ').append(r.nextDouble(-3.0, 2.5));
        }
        System.out.println(doubles);
        StringBuilder floats = new StringBuilder("floats:");
        for (int i = 0; i < 4; i++) {
            floats.append(' ').append(r.nextFloat(10.0f)).append(' ').append(r.nextFloat(-3.0f, 2.5f));
        }
        System.out.println(floats);

        Random reseeded = new Random(99);
        reseeded.nextGaussian();
        reseeded.setSeed(99);
        System.out.println("setSeed clears the stored gaussian: " + reseeded.nextGaussian() + " "
                + new Random(99).nextGaussian());

        show("nextInt(0)", () -> r.nextInt(0));
        show("nextInt(-1)", () -> r.nextInt(-1));
        show("nextInt(5, 5)", () -> r.nextInt(5, 5));
        show("nextLong(0)", () -> r.nextLong(0));
        show("nextLong(3, 1)", () -> r.nextLong(3, 1));
        show("nextDouble(0)", () -> r.nextDouble(0.0));
        show("nextDouble(NaN)", () -> r.nextDouble(Double.NaN));
        show("nextDouble(1, 1)", () -> r.nextDouble(1.0, 1.0));
        show("nextFloat(-1)", () -> r.nextFloat(-1f));
        show("nextGaussian(0, -1)", () -> r.nextGaussian(0.0, -1.0));

        RandomGenerator wrapped = new Random(5);
        Random from = Random.from(wrapped);
        System.out.println("from: " + from.nextInt(100) + " " + new Random(5).nextInt(100));
        show("from setSeed", () -> {
            from.setSeed(1);
            return "set";
        });
        System.out.println("from of a Random is the same object: " + (Random.from(r) == r));

        List<Integer> list = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            list.add(i);
        }
        Collections.shuffle(list, new Random(3));
        System.out.println("shuffle array list: " + list);
        List<Integer> linked = new LinkedList<>();
        for (int i = 0; i < 12; i++) {
            linked.add(i);
        }
        Collections.shuffle(linked, new Random(3));
        System.out.println("shuffle linked list: " + linked);
        List<String> words = new ArrayList<>(List.of("a", "b", "c", "d", "e"));
        Collections.shuffle(words, (RandomGenerator) new Random(11));
        System.out.println("shuffle with a generator: " + words);
        List<Integer> unseeded = new ArrayList<>(list);
        Collections.shuffle(unseeded);
        Collections.sort(unseeded);
        System.out.println("unseeded shuffle keeps the elements: " + unseeded);

        Random unseededRandom = new Random();
        int x = unseededRandom.nextInt(10);
        System.out.println("unseeded in range: " + (x >= 0 && x < 10));

        bigIntegers(seeds);
    }
}
