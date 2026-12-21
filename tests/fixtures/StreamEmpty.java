import java.util.*;
import java.util.function.*;
import java.util.stream.*;

/**
 * Stream.empty: a new single-use stream each call.
 */
public class StreamEmpty {
    static void p(String label, Object v) { System.out.println(label + " " + v); }

    static void t(String label, Runnable r) {
        try { r.run(); System.out.println(label + " ok"); }
        catch (RuntimeException e) { System.out.println(label + " " + e.getClass().getName()); }
    }

    public static void main(String[] a) {
        p("empty count", Stream.empty().count());
        p("empty toList size", Stream.empty().toList().size());
        p("empty toList is of()", (Object) Stream.empty().toList() == (Object) List.of());
        p("empty findFirst", Stream.empty().findFirst().isPresent());
        p("empty same", Stream.empty() == Stream.empty());
        Stream<String> e = Stream.empty();
        e.count();
        t("empty reuse", () -> e.count());
        p("empty filter map count", Stream.<String>empty().filter(s -> true).map(String::length).count());
        p("empty collect toUnmodifiableList is of()", (Object) Stream.<String>empty().collect(Collectors.toUnmodifiableList()) == (Object) List.of());
    }
}
