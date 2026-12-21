import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;
import java.util.function.Predicate;

public class LambdasAndConcat {
    record Box(String tag) {}

    static final class Prefixer {
        private final String pre;

        Prefixer(String pre) {
            this.pre = pre;
        }

        String applyPrefix(String s) {
            return pre + s;
        }
    }

    static final class Exploding {
        @Override
        public String toString() {
            throw new IllegalStateException("boom-toString");
        }
    }

    static int square(int x) {
        return x * x;
    }

    static int applyTwice(IntUnaryOperator op, int x) {
        return op.applyAsInt(op.applyAsInt(x));
    }

    static int countMatching(int[] nums, IntPredicate pred) {
        int c = 0;
        for (int i = 0; i < nums.length; i++) {
            if (pred.test(nums[i])) {
                c++;
            }
        }
        return c;
    }

    static void formatNumbers(float f, double d) {
        System.out.println(f + " " + d);
        System.out.println(d + " " + f);
        System.out.println("float=" + f + ", double=" + d);
        System.out.println("double=" + d + ", float=" + f);
        // A recipe constant comes before the first dynamic operand here.
        System.out.println("\001" + f + "\002" + d);
        String units = "\ud800" + d + "\u0000" + f;
        System.out.println(units.length() + " " + (int) units.charAt(0));
    }

    public static void main(String[] args) {
        formatNumbers(0.125f, -0.0);
        formatNumbers(Float.NEGATIVE_INFINITY, Double.NaN);
        formatNumbers(Float.NaN, Double.POSITIVE_INFINITY);
        // Non-capturing & capturing lambdas
        IntUnaryOperator inc = x -> x + 1;
        System.out.println(applyTwice(inc, 10));

        int factor = 3;
        String label = "val=";
        Function<Integer, String> fmt = n -> label + (n * factor);
        System.gc();
        System.out.println(fmt.apply(7));

        // Method references: static, bound instance, unbound instance, constructor
        IntUnaryOperator sq = LambdasAndConcat::square;
        System.out.println(applyTwice(sq, 3));

        Prefixer pref = new Prefixer(">>");
        Function<String, String> boundRef = pref::applyPrefix;
        System.out.println(boundRef.apply("ok"));

        Function<String, Integer> strLen = String::length;
        System.out.println(strLen.apply("abcdef"));

        Function<String, Box> makeBox = Box::new;
        System.out.println(makeBox.apply("packed"));

        BiFunction<Integer, Integer, Integer> addBoxed = (a, b) -> a + b;
        System.out.println(addBoxed.apply(19, 23));

        // Default interface combinators
        Function<Integer, Integer> times2 = x -> x * 2;
        Function<Integer, Integer> plus5 = x -> x + 5;
        System.out.println(times2.andThen(plus5).apply(6));
        System.out.println(times2.compose(plus5).apply(6));

        Predicate<String> startsA = s -> s.startsWith("a");
        Predicate<String> endsZ = s -> s.endsWith("z");
        Predicate<String> both = startsA.and(endsZ);
        Predicate<String> either = startsA.or(endsZ);
        System.out.println(both.test("abcz"));
        System.out.println(both.test("abc"));
        System.out.println(either.test("xyz"));
        System.out.println(startsA.negate().test("xyz"));

        int[] nums = {1, 2, 3, 4, 5, 6, 7, 8};
        System.out.println(countMatching(nums, x -> (x & 1) == 0));

        // StringConcatFactory with all types + null + record + String helpers
        Object nil = null;
        String mixed = "i=" + 42 + ",l=" + 10000000000L + ",b=" + true + ",c=" + 'Z'
                + ",f=" + 1.5f + ",d=" + 2.25 + ",n=" + nil + ",r=" + new Box("b");
        System.out.println(mixed);

        String path = "/api/v1/upload";
        System.out.println(path.isEmpty());
        System.out.println("".isEmpty());
        System.out.println(path.startsWith("/api/"));
        System.out.println(path.endsWith("upload"));
        System.out.println(path.indexOf('/'));
        System.out.println(path.indexOf("v1"));
        System.out.println(path.indexOf("missing"));
        System.out.println(path.substring(5));
        System.out.println(path.substring(1, 4));

        // Exception inside toString during StringConcat caught by local try/catch
        try {
            String s = "prefix:" + new Exploding();
            System.out.println(s);
        } catch (IllegalStateException ex) {
            System.out.println("caught:" + ex.getMessage());
        }
    }
}
