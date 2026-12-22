import java.util.List;
import java.util.SplittableRandom;

/**
 * A splittable generator, its splits and its streams in a program that starts no thread: nothing
 * in them waits or asks which thread runs, so the program links none of the scheduler, and none
 * of the adders. The output holds no generated value, since the sequence for a seed is not
 * fixed.
 */
public class SplittableRandomWithoutTasks {
    public static void main(String[] args) {
        SplittableRandom random = new SplittableRandom(42);
        SplittableRandom child = random.split();
        List<SplittableRandom> children = random.splits(3).map(g -> (SplittableRandom) g).toList();
        int inRange = 0;
        for (int i = 0; i < 1000; i++) {
            int v = child.nextInt(10, 20);
            inRange += v >= 10 && v < 20 ? 1 : 0;
        }
        long big = random.longs(100, 5, 6).sum();
        double mean = children.get(0).doubles(1000).average().orElseThrow();
        System.out.println(inRange + " " + big + " " + children.size() + " " + (mean > 0.4 && mean < 0.6)
                + " " + random.ints(7).count() + " " + new SplittableRandom().nextInt(1));
    }
}
