import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.DoubleStream;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import java.util.stream.Stream;

/** A stream refuses any operation after a terminal operation, after linking, or after close. */
public class StreamState {
    interface Action {
        Object run();
    }

    static void check(String label, Action action) {
        try {
            System.out.println(label + " -> " + action.run());
        } catch (RuntimeException e) {
            System.out.println(label + " !! " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    /** A null predicate is refused first and leaves the stream usable. */
    static void matchRefusals() {
        Stream<String> s = Stream.of("x");
        check("anyMatch null", () -> s.anyMatch(null));
        check("anyMatch after null", () -> s.anyMatch(v -> true));
        check("allMatch null on used", () -> s.allMatch(null));
        Stream<String> source = Stream.of("x");
        Stream<String> derived = source.map(v -> v);
        source.close();
        check("noneMatch null on closed source", () -> derived.noneMatch(null));
        check("noneMatch on closed source", () -> derived.noneMatch(v -> true));
        IntStream ints = IntStream.of(1);
        check("int allMatch null", () -> ints.allMatch(null));
        check("int allMatch after null", () -> ints.allMatch(v -> false));
        LongStream longs = LongStream.of(1);
        check("long noneMatch null", () -> longs.noneMatch(null));
        check("long noneMatch after null", () -> longs.noneMatch(v -> false));
        DoubleStream doubles = DoubleStream.of(1);
        check("double anyMatch null", () -> doubles.anyMatch(null));
        check("double anyMatch after null", () -> doubles.anyMatch(v -> false));
        Stream<String> thrown = Stream.of("x").onClose(() -> System.out.println("closed"));
        check("predicate throws", () -> thrown.anyMatch(v -> {
            throw new ArithmeticException("in predicate");
        }));
        check("after throw", () -> thrown.anyMatch(v -> true));
        thrown.close();
    }

    /** concat is parallel when either input is, as the inputs are when it is called. */
    static void concatMode() {
        for (int m = 0; m < 4; m++) {
            Stream<String> a = (m & 1) != 0 ? Stream.of("a").parallel() : Stream.of("a");
            Stream<String> b = (m & 2) != 0 ? Stream.of("b").parallel() : Stream.of("b");
            Stream<String> c = Stream.concat(a, b);
            System.out.println("concat " + m + " " + c.isParallel() + " " + c.sequential().isParallel() + " "
                    + c.parallel().isParallel() + " " + c.toList());
            IntStream i = IntStream.concat((m & 1) != 0 ? IntStream.of(1).parallel() : IntStream.of(1),
                    (m & 2) != 0 ? IntStream.of(2).parallel() : IntStream.of(2));
            LongStream l = LongStream.concat((m & 1) != 0 ? LongStream.of(1).parallel() : LongStream.of(1),
                    (m & 2) != 0 ? LongStream.of(2).parallel() : LongStream.of(2));
            DoubleStream d = DoubleStream.concat((m & 1) != 0 ? DoubleStream.of(1).parallel() : DoubleStream.of(1),
                    (m & 2) != 0 ? DoubleStream.of(2).parallel() : DoubleStream.of(2));
            System.out.println("primitive concat " + m + " " + i.isParallel() + " " + l.isParallel() + " "
                    + d.isParallel() + " " + i.sum() + " " + l.sum() + " " + d.sum());
        }
        Stream<String> a = Stream.of("a");
        Stream<String> b = Stream.of("b").parallel();
        Stream<String> c = Stream.concat(a, b);
        b.sequential();
        a.parallel();
        System.out.println("inputs changed later " + c.isParallel());
        c.sequential();
        System.out.println("inputs after result changed " + a.isParallel() + " " + b.isParallel());
    }

    public static void main(String[] args) {
        matchRefusals();
        concatMode();
        Stream<String> closed = Stream.of("a", "b");
        closed.close();
        closed.close();
        check("count after close", closed::count);
        check("filter after close", () -> closed.filter(s -> true));

        Stream<String> counted = Stream.of("a", "b");
        check("first count", counted::count);
        check("second count", counted::count);
        check("toList after count", counted::toList);
        counted.close();

        Stream<String> linked = Stream.of("a", "b");
        Stream<String> mapped = linked.map(String::toUpperCase);
        check("source after map", linked::count);
        check("mapped", mapped::toList);
        check("sorted then reuse", () -> {
            Stream<String> s = List.of("b", "a").stream();
            s.sorted();
            return s.findFirst();
        });
        check("collect twice", () -> {
            Stream<String> s = Stream.of("x");
            s.collect(Collectors.toList());
            return s.collect(Collectors.toList());
        });
        check("anyMatch then forEach", () -> {
            Stream<String> s = Stream.of("x");
            s.anyMatch(v -> true);
            s.forEach(v -> { });
            return "done";
        });
        check("closed then allMatch", () -> {
            Stream<String> s = Stream.of("x");
            s.close();
            return s.allMatch(v -> true);
        });
        check("noneMatch twice", () -> {
            Stream<String> s = Stream.of("x");
            s.noneMatch(v -> true);
            return s.noneMatch(v -> true);
        });

        // Closing the source ends the pipeline; closing a later stage does not.
        check("close source, count mapped", () -> {
            Stream<String> source = Stream.of("a", "b");
            Stream<String> derived = source.map(v -> v);
            source.close();
            return derived.count();
        });
        check("close source, collect two stages on", () -> {
            Stream<String> source = List.of("a", "b").stream();
            Stream<String> derived = source.map(v -> v).filter(v -> true).sorted();
            source.close();
            return derived.collect(Collectors.toList());
        });
        check("close mapped, count filtered", () -> {
            Stream<String> mid = Stream.of("a", "b").map(v -> v);
            Stream<String> last = mid.filter(v -> true);
            mid.close();
            return last.count();
        });
        check("close source after derived ran", () -> {
            Stream<String> source = Stream.of("a");
            Stream<String> derived = source.map(v -> v);
            derived.count();
            source.close();
            return "closed";
        });

        // A rejected null argument leaves the stream usable, except for forEach.
        String[] operations = {"map", "filter", "anyMatch", "allMatch", "noneMatch", "collect", "forEach"};
        for (String operation : operations) {
            check(operation + " null, then count", () -> {
                Stream<String> s = Stream.of("a");
                try {
                    switch (operation) {
                        case "map" -> s.map(null);
                        case "filter" -> s.filter(null);
                        case "anyMatch" -> s.anyMatch(null);
                        case "allMatch" -> s.allMatch(null);
                        case "noneMatch" -> s.noneMatch(null);
                        case "collect" -> s.collect(null);
                        default -> s.forEach(null);
                    }
                } catch (NullPointerException e) {
                    System.out.println("  " + operation + " rejected null");
                }
                return s.count();
            });
        }
    }
}
