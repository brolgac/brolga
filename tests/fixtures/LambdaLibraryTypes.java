import java.io.Serializable;
import java.lang.constant.Constable;
import java.lang.constant.ConstantDesc;
import java.lang.reflect.Type;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.nio.file.Watchable;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.InstantSource;
import java.time.temporal.ChronoUnit;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.ToIntFunction;
import java.util.stream.Stream;

/**
 * Method references that pass a value to a supertype the JDK declares: supertypes of library
 * enums and records, and supertypes the library does not have at all.
 */
public class LambdaLibraryTypes {
    enum Color {
        RED,
        GREEN {}
    }

    record Pair(int a, String b) {}

    static final class Token implements Type {
        @Override
        public String toString() {
            return "token";
        }
    }

    interface ConstableSource {
        Constable get();
    }

    static String text() {
        return "returned";
    }

    static void constable(Constable c) {
        System.out.println("constable " + c);
    }

    static void constantDesc(ConstantDesc c) {
        System.out.println("constantDesc " + c);
    }

    static void type(Type t) {
        System.out.println("type " + t);
    }

    static void serializable(Serializable s) {
        System.out.println("serializable " + s);
    }

    static void runnable(Runnable r) {
        System.out.println("runnable " + r);
    }

    static void instantSource(InstantSource s) {
        System.out.println("instantSource " + (s != null));
    }

    static void watchable(Watchable w) {
        System.out.println("watchable " + w);
    }

    static <E extends Enum<E>> void enums(E first, E second) {
        System.out.println(Stream.of(first, second).map(Enum::ordinal).toList());
        System.out.println(Stream.of(first, second).map(Enum::name).toList());
        System.out.println(Stream.of(first).map(Enum::getDeclaringClass).toList());
    }

    public static void main(String[] args) {
        System.out.println(Stream.of(Thread.State.NEW).map(Enum::ordinal).toList());
        System.out.println(Stream.of(Thread.State.values()).map(Enum::name).toList());
        System.out.println(Thread.State.valueOf("BLOCKED").compareTo(Thread.State.NEW));
        System.out.println(Stream.<Thread.State>empty().map(Enum::ordinal).toList());
        enums(Thread.State.RUNNABLE, Thread.State.WAITING);
        enums(DayOfWeek.FRIDAY, DayOfWeek.MONDAY);
        enums(RoundingMode.UP, RoundingMode.HALF_EVEN);
        enums(ChronoUnit.DAYS, ChronoUnit.WEEKS);
        enums(Color.GREEN, Color.RED);
        System.out.println(Stream.of(new Pair(1, "x")).map(Record::toString).toList());
        ToIntFunction<StringBuilder> length = CharSequence::length;
        System.out.println(length.applyAsInt(new StringBuilder("abc")));

        Consumer<String> string = LambdaLibraryTypes::constable;
        string.accept("string");
        Consumer<Thread.State> state = LambdaLibraryTypes::constable;
        state.accept(Thread.State.TIMED_WAITING);
        Consumer<DayOfWeek> day = LambdaLibraryTypes::constable;
        day.accept(DayOfWeek.SUNDAY);
        IntConsumer boxedInt = LambdaLibraryTypes::constable;
        boxedInt.accept(7);
        DoubleConsumer boxedDouble = LambdaLibraryTypes::constantDesc;
        boxedDouble.accept(1.5);
        Consumer<Integer> integer = LambdaLibraryTypes::constantDesc;
        integer.accept(8);
        Consumer<Token> token = LambdaLibraryTypes::type;
        token.accept(new Token());
        Consumer<Class<?>> classType = LambdaLibraryTypes::type;
        classType.accept(String.class);
        Consumer<Color> color = LambdaLibraryTypes::serializable;
        color.accept(Color.RED);
        IntConsumer boxedSerializable = LambdaLibraryTypes::serializable;
        boxedSerializable.accept(9);
        Consumer<Thread> thread = LambdaLibraryTypes::runnable;
        thread.accept(null);
        Consumer<Clock> clock = LambdaLibraryTypes::instantSource;
        clock.accept(Clock.systemUTC());
        Consumer<Path> path = LambdaLibraryTypes::watchable;
        path.accept(Path.of("a"));
        ConstableSource source = LambdaLibraryTypes::text;
        System.out.println(source.get());
        Function<Color, Object> same = LambdaLibraryTypes::identity;
        System.out.println(same.apply(Color.GREEN));
    }

    static Constable identity(Constable c) {
        return c;
    }
}
