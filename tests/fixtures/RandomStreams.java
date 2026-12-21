import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

/** The streams of a seeded `Random`, and what `ThreadLocalRandom` promises about its values. */
public class RandomStreams {
    static void attempt(String name, Supplier<Object> run) {
        try {
            run.get();
            System.out.println(name + " returns");
        } catch (IllegalArgumentException e) {
            System.out.println(name + " refused: " + e.getMessage());
        } catch (UnsupportedOperationException e) {
            System.out.println(name + " unsupported");
        }
    }

    public static void main(String[] args) {
        seeded();
        local();
    }

    static void seeded() {
        System.out.println(new Random(42).ints(5, 0, 100).boxed().toList());
        System.out.println(new Random(42).ints(3).boxed().toList());
        System.out.println(new Random(42).ints().limit(3).boxed().toList());
        System.out.println(new Random(42).ints(-7, 7).limit(6).boxed().toList());
        System.out.println(new Random(42).longs(3).boxed().toList());
        System.out.println(new Random(42).longs().limit(3).boxed().toList());
        System.out.println(new Random(42).longs(3, -5, 5).boxed().toList());
        System.out.println(new Random(42).longs(-5, 5_000_000_000L).limit(3).boxed().toList());
        System.out.println(new Random(42).doubles(3).boxed().toList());
        System.out.println(new Random(42).doubles().limit(3).boxed().toList());
        System.out.println(new Random(42).doubles(3, 1, 2).boxed().toList());
        System.out.println(new Random(42).doubles(1, 2).limit(3).boxed().toList());
        Random r = new Random(42);
        System.out.println(r.nextInt(5, 50) + " " + r.nextLong(100) + " " + r.nextDouble(9) + " " + r.nextFloat(3));
        // Counting a sized stream draws nothing.
        System.out.println(r.ints(1000).count() + " " + r.longs(1000).count() + " " + r.doubles(1000).count());
        System.out.println(r.nextInt());
        System.out.println(r.ints(0).count() + " " + r.ints(0, 1, 2).count());
    }

    static void local() {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        System.out.println(r == ThreadLocalRandom.current());
        Random asRandom = r;
        attempt("setSeed", () -> {
            r.setSeed(1);
            return null;
        });
        attempt("setSeed as a Random", () -> {
            asRandom.setSeed(1);
            return null;
        });
        attempt("nextInt(0)", () -> r.nextInt(0));
        attempt("nextInt(-1)", () -> r.nextInt(-1));
        attempt("nextInt(5,5)", () -> r.nextInt(5, 5));
        attempt("nextLong(0)", () -> r.nextLong(0));
        attempt("nextLong(5,4)", () -> r.nextLong(5, 4));
        attempt("nextDouble(0)", () -> r.nextDouble(0));
        attempt("nextDouble(2,1)", () -> r.nextDouble(2, 1));
        attempt("nextFloat(0)", () -> r.nextFloat(0));
        attempt("ints(-1)", () -> r.ints(-1));
        attempt("ints(1,5,5)", () -> r.ints(1, 5, 5));
        attempt("ints(5,5)", () -> r.ints(5, 5));
        attempt("longs(-1)", () -> r.longs(-1));
        attempt("longs(1,5,5)", () -> r.longs(1, 5, 5));
        attempt("doubles(-1)", () -> r.doubles(-1));
        attempt("doubles(2,1)", () -> r.doubles(2, 1));

        boolean inRange = true;
        int[] faces = new int[6];
        int trues = 0;
        for (int i = 0; i < 6000; i++) {
            int die = r.nextInt(1, 7);
            faces[die - 1]++;
            inRange &= r.nextInt(10) >= 0 && r.nextInt(10) < 10;
            long big = r.nextLong(-3, 3);
            inRange &= big >= -3 && big < 3;
            double d = r.nextDouble();
            inRange &= d >= 0 && d < 1;
            double wide = r.nextDouble(5, 6);
            inRange &= wide >= 5 && wide < 6;
            float f = r.nextFloat();
            inRange &= f >= 0 && f < 1;
            if (r.nextBoolean()) {
                trues++;
            }
        }
        System.out.println(inRange);
        for (int face : faces) {
            System.out.print((face > 800 && face < 1200) + " ");
        }
        System.out.println(trues > 2700 && trues < 3300);
        System.out.println(r.ints(500, 2, 9).allMatch(v -> v >= 2 && v < 9));
        System.out.println(r.ints(5).count() + " " + r.longs(4).count() + " " + r.doubles(2).count());
        // Distinct draws show that the sequence advances.
        System.out.println(r.longs(100).distinct().count() + " " + r.ints(100).distinct().count());
        byte[] bytes = new byte[64];
        r.nextBytes(bytes);
        long nonZero = 0;
        for (byte b : bytes) {
            nonZero += b == 0 ? 0 : 1;
        }
        System.out.println(nonZero > 40);
        System.out.println(Math.abs(r.nextGaussian()) < 10);
    }
}
