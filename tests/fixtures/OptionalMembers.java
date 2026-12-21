import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Optional's members against the JVM: messages, text, which calls check a null function when
 * empty, results that must not be null, identity of the empty instance, stream and
 * ifPresentOrElse, and the primitive optionals' messages, stream and equality. A
 * NullPointerException prints without its message, because the JVM's message for an
 * implicit one names the parameter.
 */
public class OptionalMembers {
    interface Call {
        Object run();
    }

    static void show(String label, Call c) {
        try {
            System.out.println(label + ": " + c.run());
        } catch (NullPointerException e) {
            System.out.println(label + ": NullPointerException");
        } catch (RuntimeException e) {
            System.out.println(label + ": " + e.getClass().getName() + " " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        Optional<String> some = Optional.of("v");
        Optional<String> none = Optional.empty();

        show("get empty", none::get);
        show("orElseThrow empty", none::orElseThrow);
        show("toString present", some::toString);
        show("toString empty", none::toString);
        show("toString number", () -> Optional.of(42).toString());

        show("filter null, empty", () -> none.filter(null));
        show("filter null, present", () -> some.filter(null));
        show("map null, empty", () -> none.map(null));
        show("map null, present", () -> some.map(null));
        show("flatMap null, empty", () -> none.flatMap(null));
        show("flatMap null, present", () -> some.flatMap(null));
        show("flatMap gives null", () -> some.flatMap(s -> null));
        show("or null, empty", () -> none.or(null));
        show("or null, present", () -> some.or(null));
        show("or gives null", () -> none.or(() -> null));
        show("ifPresent null, empty", () -> { none.ifPresent(null); return "ran"; });
        show("ifPresent null, present", () -> { some.ifPresent(null); return "ran"; });
        show("orElseGet null, present", () -> some.orElseGet(null));
        show("orElseGet null, empty", () -> none.orElseGet(null));

        StringBuilder log = new StringBuilder();
        some.ifPresentOrElse(s -> log.append("action ").append(s), () -> log.append("empty"));
        none.ifPresentOrElse(s -> log.append(" action ").append(s), () -> log.append(" empty"));
        System.out.println("ifPresentOrElse: " + log);
        show("ifPresentOrElse null action, present", () -> { some.ifPresentOrElse(null, () -> { }); return "ran"; });
        show("ifPresentOrElse null action, empty", () -> { none.ifPresentOrElse(null, () -> { }); return "ran"; });
        show("ifPresentOrElse null empty action, present", () -> { some.ifPresentOrElse(s -> { }, null); return "ran"; });
        show("ifPresentOrElse null empty action, empty", () -> { none.ifPresentOrElse(s -> { }, null); return "ran"; });

        System.out.println("stream present: " + some.stream().collect(Collectors.toList()));
        System.out.println("stream empty: " + none.stream().count());

        Function<String, Integer> toNull = s -> null;
        Predicate<String> no = s -> false;
        Supplier<Optional<String>> other = () -> Optional.of("w");
        System.out.println("empty is shared: " + (Optional.empty() == Optional.empty()));
        System.out.println("ofNullable(null) is empty(): " + (Optional.ofNullable(null) == Optional.empty()));
        System.out.println("map to null is empty(): " + ((Object) some.map(toNull) == Optional.empty()));
        System.out.println("filter false is empty(): " + ((Object) some.filter(no) == Optional.empty()));
        System.out.println("map on empty is empty(): " + ((Object) none.map(String::length) == Optional.empty()));
        System.out.println("or on present is itself: " + (some.or(other) == some));
        System.out.println("filter true is itself: " + (some.filter(s -> true) == some));
        System.out.println("equals: " + some.equals(Optional.of("v")) + " " + none.equals(Optional.ofNullable(null))
                + " " + some.equals("v") + " " + some.equals(none));
        System.out.println("hashCode: " + some.hashCode() + " " + none.hashCode());

        show("OptionalInt get empty", () -> OptionalInt.empty().getAsInt());
        show("OptionalLong get empty", () -> OptionalLong.empty().getAsLong());
        show("OptionalDouble get empty", () -> OptionalDouble.empty().getAsDouble());
        show("OptionalInt orElseThrow empty", () -> OptionalInt.empty().orElseThrow());
        show("OptionalLong orElseThrow empty", () -> OptionalLong.empty().orElseThrow());
        show("OptionalDouble orElseThrow empty", () -> OptionalDouble.empty().orElseThrow());
        System.out.println("OptionalInt stream: " + OptionalInt.of(3).stream().sum() + " "
                + OptionalInt.empty().stream().count());
        System.out.println("OptionalLong stream: " + OptionalLong.of(1L << 40).stream().sum() + " "
                + OptionalLong.empty().stream().count());
        System.out.println("OptionalDouble stream: " + OptionalDouble.of(1.5).stream().sum() + " "
                + OptionalDouble.empty().stream().count());
        System.out.println("OptionalDouble equals: " + OptionalDouble.of(Double.NaN).equals(OptionalDouble.of(Double.NaN))
                + " " + OptionalDouble.of(0.0).equals(OptionalDouble.of(-0.0))
                + " " + OptionalDouble.of(-0.0).equals(OptionalDouble.of(-0.0))
                + " " + OptionalDouble.of(1.5).equals(OptionalDouble.of(1.5))
                + " " + OptionalDouble.of(0.0).equals(OptionalDouble.empty())
                + " " + OptionalDouble.empty().equals(OptionalDouble.empty())
                + " " + OptionalDouble.of(1.5).equals(1.5));
        System.out.println("OptionalInt and OptionalLong equals: " + OptionalInt.of(4).equals(OptionalInt.of(4))
                + " " + OptionalInt.of(0).equals(OptionalInt.empty())
                + " " + OptionalLong.of(4L).equals(OptionalLong.of(4L))
                + " " + OptionalLong.of(0L).equals(OptionalLong.empty()));

        try {
            none.get();
        } catch (NoSuchElementException e) {
            System.out.println("get empty throws NoSuchElementException: " + (e.getCause() == null));
        }
    }
}
