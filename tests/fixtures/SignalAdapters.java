import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Method references and constructor references that a library loop calls, with no program
 * method in the loop. `MODE` picks one, and each prints `ready` before it.
 *
 * <p>A reference to a library method becomes a class the compiler makes, whose method calls
 * the library. That method has no frame of its own, so only a poll placed for it lets a signal
 * stop the loop. The modes `lambda` and `programReference` run program code in the loop, which
 * polls by itself.
 */
public class SignalAdapters {
    interface Maker {
        StringBuilder get();
    }

    interface Builder extends java.util.function.Supplier<StringBuilder>, Maker {}

    static int step(int x) {
        return x + 1;
    }

    public static void main(String[] args) {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> System.out.println("hook")));
        System.out.println("ready");
        System.out.flush();
        switch (System.getenv("MODE")) {
            case "bound" -> System.out.println(IntStream.generate("abc"::length).sum());
            // Nothing but the constructor reference runs in the loop, so no other callback can
            // deliver the signal.
            case "constructor" -> System.out.println(Stream.generate(StringBuilder::new).count());
            // The functional interface has a bridge, so the class has two interface methods.
            case "bridge" -> {
                Builder builder = StringBuilder::new;
                System.out.println(Stream.generate(builder).count());
            }
            case "unbound" ->
                    System.out.println(Stream.iterate("abc", String::trim)
                            .mapToInt(String::length)
                            .sum());
            case "static" -> System.out.println(IntStream.iterate(1, Math::abs).sum());
            case "interface" ->
                    System.out.println(Stream.iterate((CharSequence) "abc", CharSequence::toString)
                            .mapToInt(CharSequence::length)
                            .sum());
            // A list of two billion elements that takes no memory, so the loop is long. Adding to
            // the set has an effect, so the JVM cannot skip the loop either.
            case "inlined" -> java.util.Collections
                    .nCopies(Integer.MAX_VALUE, "abc")
                    .forEach(new java.util.HashSet<String>()::add);
            case "lambda" -> System.out.println(IntStream.generate(() -> "abc".length()).sum());
            case "programReference" -> System.out.println(IntStream.iterate(0, SignalAdapters::step).sum());
            default -> throw new IllegalArgumentException(System.getenv("MODE"));
        }
    }
}
