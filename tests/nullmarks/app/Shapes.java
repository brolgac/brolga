package app;

import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.NullUnmarked;
import org.jspecify.annotations.Nullable;

public class Shapes<T> {
    public class Inner {
        public class Deeper {}

        Inner(@Nullable String maybeFirst, int count, @Nullable Object maybeLast) {}
    }

    static class Nest {
        class InNest {}
    }

    interface Shape {
        @Nullable String name(String suffix);
    }

    enum Colour {
        RED("r"),
        GREEN(null) {
            @Override
            String code() {
                return "g";
            }
        };

        final @Nullable String letter;

        Colour(@Nullable String maybeLetter) {
            letter = maybeLetter;
        }

        String code() {
            return "c";
        }
    }

    record Pair(@Nullable String maybeLeft, String right, @Nullable String[] items) {}

    record Compact(String left, @Nullable String maybeRight) {
        Compact {}
    }

    @Nullable Inner innerField;
    Shapes.@Nullable Inner qualified;
    Shapes.Inner.@Nullable Deeper deeper;
    @Nullable Nest nest;
    Nest.@Nullable InNest inNest;
    Map.@Nullable Entry<String, String> entry;
    @Nullable String[] maybeElements;
    String @Nullable [] maybeArray;
    @Nullable String[] @Nullable [] mixed;
    String[][] plain2;
    int @Nullable [] numbers;
    int[] plainNumbers;
    @Nullable Inner[] inners;
    Inner @Nullable [] maybeInners;
    Shapes<String>.@Nullable Inner stringInner;
    @Nullable T variable;
    T bare;
    T[] variables;
    @NonNull String certain = "";
    List<@Nullable String> list = List.of();
    Map<String, List<@Nullable Integer>> map = Map.of();
    List<? extends @Nullable Object> wild = List.of();
    @Nullable Function<String, String> function;
    int primitive;
    Function<String, String> fieldLambda = (@Nullable String maybeText) -> "" + maybeText;
    static Object made;

    static {
        class InClinit {
            @Nullable InClinit self;
        }
        made = new InClinit();
    }

    {
        class InInit {
            @Nullable InInit self;

            InInit(@Nullable String maybeText) {}
        }
        new InInit(null);
    }

    public Shapes() {
        class InConstructor {
            @Nullable InConstructor self;

            InConstructor(String text) {}
        }
        new InConstructor("");
    }

    <U, V extends @Nullable Object, W extends V> void generic(U u, V v, W w, T t) {}

    <U> Shapes(U u, @Nullable T maybeT) {}

    static <E extends @Nullable Comparable<E>> E comparable(E value, E[] values) {
        return value;
    }

    static class Loose<L extends @Nullable Object> {
        L value;

        L get(L given) {
            return given;
        }

        class Deep {
            L held;
        }
    }

    static class Source<S extends @Nullable Object> {
        class Taker {
            Taker(@Nullable S maybeValue, List<@Nullable S> values) {}
        }
    }

    static class Sup {
        Sup(@Nullable String maybeText, int count) {}
    }

    void run(@Nullable String maybeCaptured) {
        int number = 1;
        class Local {
            @Nullable Local self;

            Local(@Nullable String maybeFirst, String second) {
                System.out.println(maybeCaptured + number);
            }
        }
        new Local(null, "");
        BiFunction<String, String, Object> capturing =
                (String x, @Nullable String maybeY) -> maybeCaptured + number + x + maybeY;
        BiFunction<String, String, Object> onThis =
                (String x, @Nullable String maybeY) -> innerField + x + maybeY;
        Function<List<String>, Object> nested = (@Nullable List<@Nullable String> maybeList) -> {
            Function<String, Object> again = (@Nullable String maybeS) -> "" + maybeList + maybeS;
            return again;
        };
        Function<String, Object> implicit = value -> value;
        new Sup(null, 2) {};
        new Inner(null, 0, null) {};
        this.new Inner(null, 1, null) {};
    }

    static void inStatic(@Nullable Shapes<String> maybeOuter) {
        class NoCapture {
            @Nullable NoCapture self;

            NoCapture(@Nullable Shapes<String> maybeShapes, String text) {}
        }
        class Capturing {
            Capturing(@Nullable String maybeText) {
                System.out.println(maybeOuter);
            }
        }
        new NoCapture(null, "");
        new Capturing(null);
        Runnable runnable = () -> {
            class InLambda {
                @Nullable InLambda self;

                InLambda(@Nullable String maybeText) {
                    System.out.println(maybeOuter);
                }
            }
            new InLambda(null);
        };
    }

    void inInstance() {
        class Outer {
            @Nullable Outer self;

            class Member {
                @Nullable Member self;
            }
        }
    }

    @NullUnmarked
    void unmarked(String text, @Nullable String maybeText) {
        Runnable inLambda = () -> System.out.println(text);
        class InUnmarked {
            String field;

            void method(String given) {}
        }
        new Object() {
            String field;
        };
    }

    @NullUnmarked
    static class Unmarked {
        String field;
        @Nullable String maybe;
        @NonNull String certain;

        String get(String given) {
            return given;
        }

        // With both, this has neither and takes the unmarked class's.
        @NullUnmarked
        @org.jspecify.annotations.NullMarked
        static class Both {
            String field;
        }

        @org.jspecify.annotations.NullMarked
        String marked(String given) {
            Function<String, String> lambda = s -> s;
            return given;
        }
    }

    // `overloaded` has two methods whose marks differ, so its lambda takes the class's.
    @NullUnmarked
    void overloaded() {
        Runnable r = () -> {};
    }

    void overloaded(int n) {}

    abstract static class Abstract {
        abstract @Nullable Object get(@Nullable Object maybeKey);
    }

    static native @Nullable String bound(@Nullable String maybeKey, String other);
}
