// A program class whose name the first synthesized lambda class of `LambdaClassNames` would
// take, beside method references and lambdas. The program class must keep its own initializer.
// `Lambda0` beside them is the ordinary case: a class with a different name.

import java.util.function.IntSupplier;

public class LambdaClassNames {
    static class $Lambda$0 {
        static {
            System.out.println("user $Lambda$0 init");
        }

        int value() {
            return 7;
        }
    }

    static class Lambda0 {
        static {
            System.out.println("user Lambda0 init");
        }

        int value() {
            return 9;
        }
    }

    static void body() {
        System.out.println("body");
    }

    public static void main(String[] args) {
        Runnable r = LambdaClassNames::body;
        r.run();
        int base = args.length;
        IntSupplier s = () -> base + 1;
        System.out.println("supplier " + s.getAsInt());
        System.out.println("before new");
        System.out.println(new $Lambda$0().value());
        System.out.println(new Lambda0().value());
        Runnable again = LambdaClassNames::body;
        again.run();
    }
}
