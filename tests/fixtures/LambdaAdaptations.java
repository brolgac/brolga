import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;
import java.util.function.ToLongFunction;

/**
 * Method references whose implementation types differ from the interface method's, one per
 * conversion `LambdaMetafactory` applies, with the exceptions those conversions throw.
 */
public class LambdaAdaptations {
    interface StringGet {
        String get();
    }

    interface IntOf<T> {
        int of(T t);
    }

    interface LongOf<T> {
        long of(T t);
    }

    interface CharOf<T> {
        char of(T t);
    }

    interface BoolOf<T> {
        boolean of(T t);
    }

    interface ByteToLong {
        long apply(byte b);
    }

    interface NumberGet {
        Number get();
    }

    interface ComparableGet {
        Comparable<Character> get();
    }

    @SuppressWarnings("unchecked")
    static <T> T poison() {
        return (T) Integer.valueOf(7);
    }

    @SuppressWarnings("unchecked")
    static <T> T unchecked(Object o) {
        return (T) o;
    }

    static Integer boxed(String s) {
        return s.length();
    }

    static long takesLong(long v) {
        return v * 10;
    }

    static double takesDouble(double v) {
        return v / 4;
    }

    static long takesShort(short v) {
        return v + 1L;
    }

    static Character boxedChar() {
        return 'A';
    }

    static int seven() {
        return 7;
    }

    static char letter() {
        return 'z';
    }

    static void run(String label, Supplier<Object> body) {
        try {
            System.out.println(label + " = " + body.get());
        } catch (RuntimeException e) {
            System.out.println(label + " threw " + e.getClass().getName());
        }
    }

    public static void main(String[] args) {
        // A reference return is cast to the erased return type of the implemented method.
        run("erased return keeps the value", () -> {
            Supplier<String> s = LambdaAdaptations::poison;
            Object o = s.get();
            return o.getClass().getName();
        });
        run("narrow return is cast", () -> {
            StringGet s = LambdaAdaptations::poison;
            Object o = s.get();
            return o;
        });

        // A wrapper return or argument unboxes, then widens.
        run("Integer return to long", () -> {
            ToLongFunction<String> f = LambdaAdaptations::boxed;
            return f.applyAsLong("abcd");
        });
        run("Integer return to double", () -> {
            ToDoubleFunction<String> f = LambdaAdaptations::boxed;
            return f.applyAsDouble("abc");
        });
        run("Character return to int", () -> {
            IntSupplier f = LambdaAdaptations::boxedChar;
            return f.getAsInt();
        });
        run("Integer argument to long", () -> {
            Function<Integer, Long> f = LambdaAdaptations::takesLong;
            return f.apply(5);
        });
        run("Character argument to double", () -> {
            Function<Character, Double> f = LambdaAdaptations::takesDouble;
            return f.apply('B');
        });
        run("null argument unboxed", () -> {
            Function<Integer, Long> f = LambdaAdaptations::takesLong;
            return f.apply(null);
        });

        // A primitive argument widens.
        run("byte argument to short", () -> {
            ByteToLong f = LambdaAdaptations::takesShort;
            return f.apply((byte) -3);
        });

        // A primitive return boxes to its wrapper, typed as a supertype.
        run("int return as Number", () -> {
            NumberGet f = LambdaAdaptations::seven;
            Number n = f.get();
            return n.getClass().getName() + " " + n;
        });
        run("char return as Comparable", () -> {
            ComparableGet f = LambdaAdaptations::letter;
            return f.get().compareTo('a');
        });

        // A return that is not a wrapper is cast to Number, Character or Boolean and unboxed.
        Object[] values = {7, 8L, 2.9, (short) 3, 'A', true, "s", null};
        for (Object v : values) {
            String shown = v == null ? "null" : v.getClass().getSimpleName() + " " + v;
            run("Object " + shown + " to int", () -> {
                IntOf<Object> f = LambdaAdaptations::unchecked;
                return f.of(v);
            });
            run("Object " + shown + " to long", () -> {
                LongOf<Object> f = LambdaAdaptations::unchecked;
                return f.of(v);
            });
            run("Object " + shown + " to char", () -> {
                CharOf<Object> f = LambdaAdaptations::unchecked;
                return (int) f.of(v);
            });
            run("Object " + shown + " to boolean", () -> {
                BoolOf<Object> f = LambdaAdaptations::unchecked;
                return f.of(v);
            });
        }

        // A value-returning implementation of a void method drops the value.
        List<String> list = new ArrayList<>();
        Consumer<String> add = list::add;
        add.accept("kept");
        System.out.println("void return discards: " + list);
    }
}
