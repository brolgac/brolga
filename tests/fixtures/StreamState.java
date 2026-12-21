import java.util.List;
import java.util.stream.Collectors;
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

    public static void main(String[] args) {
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
