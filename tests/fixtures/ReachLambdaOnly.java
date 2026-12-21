import java.util.function.Function;
import java.util.function.IntUnaryOperator;
import java.util.function.Supplier;

// `square` is reached only through a method reference, `decorate` only from a lambda body,
// and `Counter.next` only through a bound method reference.

class Counter {
    int n;

    int next() {
        n += 3;
        return n;
    }
}

public class ReachLambdaOnly {
    static int square(int x) {
        return x * x;
    }

    static String decorate(String s, int width) {
        return "[" + s + ":" + width + "]";
    }

    static int applyTwice(IntUnaryOperator op, int x) {
        return op.applyAsInt(op.applyAsInt(x));
    }

    public static void main(String[] args) {
        System.out.println(applyTwice(ReachLambdaOnly::square, 3));
        int width = args.length + 5;
        Function<String, String> f = s -> decorate(s, width);
        System.out.println(f.apply("box"));
        Counter counter = new Counter();
        Supplier<Integer> next = counter::next;
        System.out.println(next.get() + next.get());
    }
}
