import java.util.*;
import java.util.function.*;

/**
 * Methods whose results the compiler treats as non-null, by proof or from its list of natives, and
 * the library methods that once stood on a hand list, each called with the inputs most likely to
 * make it return null. Every case prints whether the result was a null reference or what it threw.
 */
public class NonnullReturns {
    enum Color { RED }

    static void check(String label, Supplier<Object> call) {
        try {
            Object r = call.get();
            System.out.println(label + " -> " + (r == null ? "null" : "non-null"));
        } catch (RuntimeException e) {
            System.out.println(label + " -> " + e.getClass().getSimpleName());
        }
    }

    public static void main(String[] args) {
        String empty = args.length > 5 ? "x" : "";
        check("valueOf(int)", () -> String.valueOf(Integer.MIN_VALUE));
        check("valueOf(long)", () -> String.valueOf(Long.MIN_VALUE));
        check("valueOf(float)", () -> String.valueOf(Float.NaN));
        check("valueOf(double)", () -> String.valueOf(-0.0));
        check("valueOf(boolean)", () -> String.valueOf(false));
        check("valueOf(char)", () -> String.valueOf('\0'));
        check("concat", () -> empty.concat(empty));
        check("concat(null)", () -> empty.concat(null));
        check("substring(int)", () -> empty.substring(0));
        check("substring(int,int)", () -> "abc".substring(1, 1));
        check("trim", () -> "   ".trim());
        check("toLowerCase", () -> empty.toLowerCase(Locale.ROOT));
        check("toLowerCase(null)", () -> "A".toLowerCase(null));
        check("replace", () -> empty.replace('a', 'b'));
        check("split", () -> empty.split(",", 0));
        check("split(trailing)", () -> ",,,".split(",", 0));
        check("chars", () -> empty.chars());
        check("Enum.name", () -> Color.RED.name());
        check("Integer.valueOf", () -> Integer.valueOf(0));
        check("Long.valueOf", () -> Long.valueOf(0));
        check("Boolean.valueOf", () -> Boolean.valueOf(false));
        check("Float.valueOf", () -> Float.valueOf(Float.NaN));
        check("Double.valueOf", () -> Double.valueOf(Double.NaN));
        check("Optional.empty", () -> Optional.empty());
        check("Optional.of(null)", () -> Optional.of(null));
        check("Optional.ofNullable(null)", () -> Optional.ofNullable(null));
        check("filter(false)", () -> Optional.of(1).filter(x -> false));
        check("map(->null)", () -> Optional.of(1).map(x -> null));
        check("flatMap(->null)", () -> Optional.of(1).flatMap(x -> null));
        check("flatMap(empty)", () -> Optional.empty().flatMap(x -> null));
        check("or(->null)", () -> Optional.empty().or(() -> null));
        check("or(present)", () -> Optional.of(1).or(() -> null));
        check("Arrays.stream(empty)", () -> Arrays.stream(new Object[0]));
        check("Set.of", () -> Set.of("a", "b"));
        check("Set.of(dup)", () -> Set.of("a", "a"));
    }
}
