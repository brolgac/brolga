import java.util.ArrayList;
import java.util.List;
import java.util.function.IntUnaryOperator;

/** Loops that call a method on an interface object, which stays the same, changes, is null, or fails. */
public class ReceiverInLoops {
    interface Step { int apply(int x); }
    static final class Twice implements Step {
        int calls;
        @Override public int apply(int x) { calls++; return x * 2; }
    }
    interface Reader { int next(); }
    // The only class of its interface.
    static final class Limited implements Reader {
        int left;
        Limited(int left) { this.left = left; }
        @Override public int next() {
            if (left == 0) throw new IllegalStateException("empty");
            return left--;
        }
    }

    static final List<String> LOG = new ArrayList<>();

    static long same(Step step, int n) {
        long total = 0;
        for (int i = 0; i < n; i++) total += step.apply(i);
        return total;
    }

    // What the loop did before the call that fails has to have happened.
    static int logged(Step step, int n) {
        int i = 0;
        while (i < n) {
            LOG.add("round " + i);
            i += step.apply(1);
        }
        return i;
    }

    static int until(Reader reader, int[] seen) {
        int rounds = 0;
        while (true) {
            int value = reader.next();
            seen[0] += value;
            rounds++;
            if (value == 3) break;
        }
        return rounds * 1000 + seen[0];
    }

    // The value of the last round is used behind the loop.
    static int last(Reader reader, int n) {
        int value = -1;
        for (int i = 0; i < n; i++) value = reader.next();
        return value;
    }

    static int changing(Step first, Step second, int n) {
        int total = 0;
        Step step = first;
        for (int i = 0; i < n; i++) {
            total += step.apply(i);
            step = i % 2 == 0 ? second : first;
        }
        return total;
    }

    static int nested(Step step, int n) {
        int total = 0;
        for (int i = 0; i < n; i++) {
            for (int j = i; j < n; j++) {
                if (j % 3 == 0) continue;
                total += step.apply(j);
            }
        }
        return total;
    }

    static int sometimes(Step step, int n) {
        int total = 0;
        for (int i = 0; i < n; i++) if (i % 4 == 3) total += step.apply(i);
        return total;
    }

    static int caught(Reader reader, int n) {
        int failed = 0;
        for (int i = 0; i < n; i++) {
            try {
                failed += reader.next() * 100;
            } catch (IllegalStateException e) {
                failed++;
            }
        }
        return failed;
    }

    static int several(IntUnaryOperator op, int n) {
        int total = 0;
        for (int i = 0; i < n; i++) total += op.applyAsInt(i);
        return total;
    }

    static String attempt(Runnable r) {
        try {
            r.run();
            return "fine";
        } catch (RuntimeException e) {
            return e.getClass().getSimpleName();
        }
    }

    public static void main(String[] args) {
        Twice twice = new Twice();
        long sum = 0;
        for (int k = 0; k < 3; k++) {
            sum += same(twice, 100) + same(twice, 0) + same(null, 0) + nested(twice, 12) + sometimes(twice, 20) + sometimes(null, 3) + changing(twice, new Twice(), 9);
            sum += until(new Limited(9), new int[1]) + last(new Limited(5), 4) + last(null, 0) + caught(new Limited(3), 5);
            sum += several(x -> x + 1, 5) + several(x -> x * x, 5);
        }
        System.out.println(sum + " " + twice.calls + " " + logged(twice, 5));
        System.out.println(attempt(() -> same(null, 1)) + " " + attempt(() -> logged(null, 3)) + " " + attempt(() -> sometimes(null, 4)) + " " + attempt(() -> changing(twice, null, 2)));
        int[] seen = new int[1];
        System.out.println(attempt(() -> until(new Limited(2), seen)) + " " + seen[0] + " " + attempt(() -> last(new Limited(2), 3)));
        System.out.println(LOG);
    }
}
