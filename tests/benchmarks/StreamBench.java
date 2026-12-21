import java.util.*;
import java.util.stream.*;

/**
 * Five stream shapes, each timed against the hand-written loop that computes the same result.
 * The argument is the repetition count (default 200); each shape prints nanoseconds per
 * repetition, for two rounds. The lazy-streams measurements used the second round, median of
 * three runs, on core 2 of an i9-13900HX.
 */
public class StreamBench {
    static final class Item {
        final int weight;
        final String name;

        Item(int weight, String name) {
            this.weight = weight;
            this.name = name;
        }
    }

    // Shape 1: filter, map, collect over objects, reading a field in each lambda.
    static List<String> s1Loop(List<Item> items) {
        List<String> out = new ArrayList<>();
        for (Item i : items) {
            if (i.weight % 3 == 0) {
                out.add(i.name);
            }
        }
        return out;
    }

    static List<String> s1Stream(List<Item> items) {
        return items.stream().filter(i -> i.weight % 3 == 0).map(i -> i.name).collect(Collectors.toList());
    }

    // Shape 2: map, filter, sum over boxed integers.
    static int s2Loop(List<Integer> xs) {
        int sum = 0;
        for (Integer x : xs) {
            int y = x * 2;
            if (y % 3 == 0) {
                sum += y;
            }
        }
        return sum;
    }

    static int s2Stream(List<Integer> xs) {
        return xs.stream().map(x -> x * 2).filter(y -> y % 3 == 0).mapToInt(y -> y).sum();
    }

    // Shape 3: IntStream.range with filter, map, sum.
    static int s3Loop(int n) {
        int sum = 0;
        for (int i = 0; i < n; i++) {
            if (i % 3 == 0) {
                sum += i * i;
            }
        }
        return sum;
    }

    static int s3Stream(int n) {
        return IntStream.range(0, n).filter(i -> i % 3 == 0).map(i -> i * i).sum();
    }

    // Shape 4: filter, findFirst, with the match near the end.
    static int s4Loop(List<Integer> xs, int target) {
        for (Integer x : xs) {
            if (x == target) {
                return x;
            }
        }
        return -1;
    }

    static int s4Stream(List<Integer> xs, int target) {
        return xs.stream().filter(x -> x == target).findFirst().orElse(-1);
    }

    // Shape 5: sorted, limit.
    static List<Integer> s5Loop(List<Integer> xs) {
        List<Integer> copy = new ArrayList<>(xs);
        Collections.sort(copy);
        return new ArrayList<>(copy.subList(0, 10));
    }

    static List<Integer> s5Stream(List<Integer> xs) {
        return xs.stream().sorted().limit(10).collect(Collectors.toList());
    }

    interface Body {
        long run();
    }

    static void time(String name, int reps, Body body) {
        long check = 0;
        long start = System.nanoTime();
        for (int r = 0; r < reps; r++) {
            check += body.run();
        }
        long ns = System.nanoTime() - start;
        System.out.println(name + " " + (ns / reps) + " ns/rep check " + check);
    }

    public static void main(String[] args) {
        int n = 10_000;
        List<Item> items = new ArrayList<>();
        List<Integer> xs = new ArrayList<>();
        Random rnd = new Random(42);
        for (int i = 0; i < n; i++) {
            items.add(new Item(rnd.nextInt(1000), "n" + i));
            xs.add(rnd.nextInt(1_000_000));
        }
        int target = xs.get(n - 5);
        int reps = args.length > 0 ? Integer.parseInt(args[0]) : 200;
        for (int round = 0; round < 2; round++) {
            System.out.println("round " + round);
            time("s1 loop  ", reps, () -> s1Loop(items).size());
            time("s1 stream", reps, () -> s1Stream(items).size());
            time("s2 loop  ", reps, () -> s2Loop(xs));
            time("s2 stream", reps, () -> s2Stream(xs));
            time("s3 loop  ", reps, () -> s3Loop(n));
            time("s3 stream", reps, () -> s3Stream(n));
            time("s4 loop  ", reps, () -> s4Loop(xs, target));
            time("s4 stream", reps, () -> s4Stream(xs, target));
            time("s5 loop  ", reps / 10, () -> s5Loop(xs).get(9));
            time("s5 stream", reps / 10, () -> s5Stream(xs).get(9));
        }
    }
}
